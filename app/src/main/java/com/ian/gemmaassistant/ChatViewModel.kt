package com.ian.gemmaassistant

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.media.MediaMetadataRetriever
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Msg(val user: Boolean, val text: String)
data class Chat(val id: Long, val messages: List<Msg> = emptyList(), val name: String = "") {
    val title get() = if (name.isNotBlank()) name else messages.firstOrNull()?.text?.take(32) ?: "Chat baru"
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val dir = app.filesDir
    private val history = File(dir, "history.json")
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    private val prefs = app.getSharedPreferences("app", 0)
    private val memoryFile = File(dir, "memory.txt")
    private var image: String? = null
    // "custom" = model hasil impor (nama file lama tetap dipakai)
    private fun modelFile(id: String) = File(dir, if (id == "custom") "model.litertlm" else "model-$id.litertlm")
    private fun scan() = listOf("E2B", "E4B", "custom").filter { modelFile(it).exists() }.toSet()
    var installed by mutableStateOf(scan()); private set
    var activeModel by mutableStateOf(prefs.getString("model", "custom") ?: "custom"); private set
    private val model get() = modelFile(activeModel)
    private var lastPicture: String? = null
    private var stopped = false
    private var download: Job? = null
    var generating by mutableStateOf(false); private set
    var downloading by mutableStateOf(false); private set

    var allowPython by mutableStateOf(prefs.getBoolean("python", false)); private set
    var approval by mutableStateOf<Pair<String, CompletableFuture<Boolean>>?>(null); private set
    var debugMode by mutableStateOf(false)
    fun choosePython(v: Boolean) { allowPython = v; prefs.edit().putBoolean("python", v).apply() }
    fun answer(ok: Boolean) { approval?.second?.complete(ok); approval = null }

    // dipanggil dari thread alat, menunggu persetujuan pengguna
    private fun python(code: String, ws: File): String = runCatching {
        if (!allowPython) return "Python dimatikan di Pengaturan"
        val ok = CompletableFuture<Boolean>()
        approval = code to ok
        if (!ok.get(2, TimeUnit.MINUTES)) return "Ditolak pengguna"
        if (!Python.isStarted()) Python.start(AndroidPlatform(getApplication()))
        Python.getInstance().getModule("runner").callAttr("run", code, ws.path).toString()
    }.getOrElse { approval = null; "Error: ${it.message}" }

    var replying by mutableStateOf(false); private set
    fun stop() {
        answer(false)
        if (busy) stopped = true
        if (generating) conversation?.cancelProcess()
    }
    fun rename(name: String) {
        if (busy) return
        current = current.copy(name = name.trim())
        chats = chats.map { if (it.id == current.id) current else it }
        save()
    }
    // hapus pesan mulai dari index, kembalikan teksnya untuk diedit
    fun rewind(index: Int): String {
        if (busy) return ""
        val text = current.messages[index].text
        reset(); update(current.messages.take(index)); save()
        return text
    }
    fun regenerate() {
        val i = current.messages.indexOfLast { it.user }
        if (busy || i < 0 || !model.exists()) return
        val picture = lastPicture
        val text = rewind(i)
        image = picture
        send(text)
    }

    fun downloadModel(variant: String) {
        if (busy) return
        downloading = true
        task("Menghubungi server…") {
            try {
                withContext(Dispatchers.IO) {
                    download = coroutineContext.job
                    val file = "gemma-4-$variant-it"
                    val part = File(dir, "$variant.part")
                    val have = part.length()
                    val c = URL("https://huggingface.co/litert-community/$file-litert-lm/resolve/main/$file.litertlm")
                        .openConnection() as HttpURLConnection
                    c.connectTimeout = 30_000
                    c.readTimeout = 30_000
                    c.setRequestProperty("Accept-Encoding", "identity")
                    if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                    try {
                        if (c.responseCode == 416) { part.delete(); error("File sebagian rusak, tekan Unduh lagi") }
                        check(c.responseCode == 200 || c.responseCode == 206) { "HTTP ${c.responseCode}" }
                        val resume = c.responseCode == 206
                        var done = if (resume) have else 0L
                        val total = done + c.contentLengthLong
                        check(c.contentLengthLong > 0 && dir.usableSpace > c.contentLengthLong) { "Ruang penyimpanan kurang" }
                        c.inputStream.use { input ->
                            FileOutputStream(part, resume).use { out ->
                                val buf = ByteArray(1 shl 16)
                                var shown = -1L
                                while (true) {
                                    ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    val percent = done * 100 / total
                                    if (percent != shown) {
                                        shown = percent
                                        withContext(Dispatchers.Main) { status = "Mengunduh $variant: $percent%" }
                                    }
                                }
                            }
                        }
                        check(done == total) { "Unduhan terputus, tekan Unduh lagi" }
                    } finally { c.disconnect() }
                    check(part.renameTo(modelFile(variant))) { "Gagal menyimpan model" }
                }
                activate(variant); warmUp()
            } finally { downloading = false }
        }
    }
    fun cancelDownload() { download?.cancel() }

    var gpu by mutableStateOf(prefs.getBoolean("gpu", false)); private set
    var memory by mutableStateOf(if (memoryFile.exists()) memoryFile.readText() else ""); private set

    private fun reset() { conversation?.close(); conversation = null }
    fun chooseGpu(v: Boolean) {
        if (busy) return
        unload()
        gpu = v; prefs.edit().putBoolean("gpu", v).apply()
        warmUp()
    }
    fun editMemory(t: String) {
        if (busy) return
        memory = t.take(2000); memoryFile.writeText(memory); reset()
    }
    private fun remember(fact: String) {
        memory = (memory + "\n" + fact).trim().take(2000); memoryFile.writeText(memory)
    }
    fun export(uri: Uri) = task("Mengekspor…") {
        val ws = File(dir, "ws/${current.id}")
        withContext(Dispatchers.IO) {
            ZipOutputStream(getApplication<Application>().contentResolver.openOutputStream(uri)!!).use { zip ->
                ws.walk().filter { it.isFile }.forEach {
                    zip.putNextEntry(ZipEntry(it.relativeTo(ws).invariantSeparatorsPath))
                    it.inputStream().use { i -> i.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    var chats by mutableStateOf(load()); private set
    var current by mutableStateOf(chats.firstOrNull() ?: Chat(System.currentTimeMillis())); private set
    var busy by mutableStateOf(false); private set
    var status by mutableStateOf(readyText()); private set

    private fun readyText() = if (model.exists()) "Siap (offline)" else "Unduh atau impor model dulu"

    private fun unload() { reset(); closeEngine() }
    private fun activate(id: String) {
        unload()
        activeModel = id
        prefs.edit().putString("model", id).apply()
        installed = scan()
    }
    fun useModel(id: String) {
        if (busy || !modelFile(id).exists()) return
        activate(id); status = readyText(); warmUp()
    }
    fun deleteModel(id: String) {
        if (busy) return
        if (id == activeModel) unload()
        modelFile(id).delete()
        installed = scan()
        if (id == activeModel) activate(installed.firstOrNull() ?: "custom")
        status = readyText()
    }

    fun open(chat: Chat) {
        if (busy) return
        reset(); image = null; lastPicture = null
        current = chat
    }
    fun newChat() = open(Chat(System.currentTimeMillis()))

    fun deleteCurrent() {
        if (busy) return
        val id = current.id
        File(dir, "ws/$id").deleteRecursively()
        chats = chats.filter { it.id != id }
        save()
        open(chats.firstOrNull() ?: Chat(System.currentTimeMillis()))
    }

    private fun task(label: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true; status = label
        viewModelScope.launch {
            status = try { block(); readyText() }
            catch (e: CancellationException) { "Dibatalkan" }
            catch (e: Exception) { "Error: ${e.message}" }
            busy = false
        }
    }

    fun importModel(uri: Uri) = task("Menyalin model…") {
        withContext(Dispatchers.IO) {
            withContext(Dispatchers.Main) { unload() }
            val tmp = File(dir, "model.tmp")
            getApplication<Application>().contentResolver.openInputStream(uri)!!.use { i ->
                tmp.outputStream().use { i.copyTo(it) }
            }
            check(tmp.renameTo(modelFile("custom"))) { "Gagal menyimpan model" }
        }
        activate("custom"); warmUp()
    }

    fun attach(uri: Uri) = task("Membaca file…") {
        val app = getApplication<Application>()
        val name = withContext(Dispatchers.IO) {
            val n = app.contentResolver.query(uri, null, null, null, null)?.use {
                it.moveToFirst()
                it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
            } ?: "file.txt"
            val ws = File(dir, "ws/${current.id}").apply { mkdirs() }
            app.contentResolver.openInputStream(uri)!!.use { input ->
                if (n.endsWith(".zip", true)) unzip(input, ws)
                else if (n.endsWith(".pdf", true) || n.endsWith(".docx", true))
                    File(ws, File(n).name + ".txt").writeText(extractText(app, n, input))
                else if (app.contentResolver.getType(uri)?.startsWith("image/") == true)
                    image = saveImage(app, uri, ws)
                else File(ws, File(n).name).outputStream().use { input.copyTo(it) }
            }
            n
        }
        add(Msg(true, "Saya mengunggah $name"))
        conversation?.close(); conversation = null
    }

    fun send(input: String): Boolean {
        if (busy) return false
        val text = if (debugMode) focusLog(input, File(dir, "ws/${current.id}")) else input
        if (!model.exists()) { status = readyText(); return false }
        task("Berpikir…") {
            // riwayat diambil sebelum pesan baru ditambahkan
            val past = current.messages.filterNot { it.text == "…" || "⚠️" in it.text }
            val picture = image
            image = null
            lastPicture = picture
            stopped = false
            replying = true
            add(Msg(true, text))
            add(Msg(false, if (engine == null) "_Memuat model, pertama kali bisa beberapa menit…_" else "_Berpikir…_"))
            var answer = ""
            try {
                val chat = conversation ?: withContext(Dispatchers.IO) { start(past) }.also { conversation = it }
                replaceLast("_Berpikir…_")
                generating = !stopped
                if (!stopped) withContext(Dispatchers.IO) {
                    val request = if (picture == null) Contents.of(text) else Contents.of(Content.ImageFile(picture), Content.Text(text))
                    chat.sendMessageAsync(request).collect {
                        answer += it.toString()
                        withContext(Dispatchers.Main) { replaceLast(answer) }
                    }
                }
                if (answer.isBlank() && !stopped) replaceLast("⚠️ Model tidak mengirim jawaban. Coba kirim lagi.")
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (!stopped) {
                    reset()
                    replaceLast("$answer\n\n⚠️ Gagal: ${e.message}".trim())
                    throw Exception(e.message)
                }
            } finally {
                generating = false
                replying = false
                if (stopped) { reset(); replaceLast("$answer\n\n_(dihentikan)_") }
                save()
            }
        }
        return true
    }

    // lampiran berupa teks: lokasi atau info musik
    fun addNote(text: String) {
        if (busy) return
        add(Msg(true, text)); reset()
    }
    fun attachMusic(uri: Uri) = task("Membaca musik…") {
        val info = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(getApplication<Application>(), uri)
                fun tag(k: Int) = r.extractMetadata(k) ?: "tidak diketahui"
                val sec = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000
                "Saya melampirkan musik.\nJudul: ${tag(MediaMetadataRetriever.METADATA_KEY_TITLE)}\nArtis: ${tag(MediaMetadataRetriever.METADATA_KEY_ARTIST)}\nDurasi: $sec detik"
            } finally { r.release() }
        }
        add(Msg(true, info)); reset()
    }

    private val engineLock = Mutex()
    private var backendName = ""

    private suspend fun ensureEngine(): Engine = engineLock.withLock {
        engine ?: withContext(Dispatchers.IO) {
            val cache = File(dir, "engine-cache").apply { mkdirs() } // tidak ikut terhapus saat cache dibersihkan
            fun load(b: Backend) = Engine(EngineConfig(modelPath = model.path, backend = b, visionBackend = b, cacheDir = cache.path))
                .also { try { it.initialize() } catch (x: Exception) { it.close(); throw x } }
            // penanda: kalau aplikasi mati saat memuat, jangan muat otomatis lagi
            prefs.edit().putBoolean("loading", true).commit()
            try {
                // kalau GPU gagal, pakai CPU
                val fast = if (gpu) runCatching { load(Backend.GPU()) }.getOrNull() else null
                backendName = if (fast != null) "GPU" else "CPU"
                fast ?: load(Backend.CPU())
            } finally {
                prefs.edit().putBoolean("loading", false).apply()
            }
        }.also { engine = it }
    }

    // muat model di latar belakang begitu aplikasi dibuka
    private fun warmUp() {
        if (!model.exists()) return
        viewModelScope.launch {
            if (!busy) status = "Menyiapkan model…"
            val result = try { ensureEngine(); "Siap ($backendName)" }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { "Gagal memuat model: ${e.message}" }
            if (!busy) status = result
        }
    }

    private fun closeEngine() {
        viewModelScope.launch { engineLock.withLock { engine?.close(); engine = null } }
    }

    private suspend fun start(past: List<Msg>): Conversation {
        val app = getApplication<Application>()
        val e = ensureEngine()
        val ws = File(dir, "ws/${current.id}").apply { mkdirs() }
        return e.createConversation(ConversationConfig(
            systemInstruction = Contents.of("Kamu asisten pemecah masalah. Jawab dalam bahasa pengguna. Pakai alat untuk menghitung dan membaca file, dan writeFile untuk menyimpan hasil perbaikan. Panggil remember hanya jika pengguna meminta diingat.\nCatatan tentang pengguna:\n$memory"),
            // hanya 20 pesan terakhir agar muat di konteks
            initialMessages = past.takeLast(10).map { if (it.user) Message.user(it.text) else Message.model(it.text) },
            tools = listOf(tool(Tools(app, ws, ::remember) { python(it, ws) }))
        ))
    }

    private fun add(m: Msg) { update(current.messages + m); save() }
    private fun replaceLast(t: String) { update(current.messages.dropLast(1) + Msg(false, t)) }
    private fun update(list: List<Msg>) {
        current = current.copy(messages = list)
        chats = listOf(current) + chats.filter { it.id != current.id }
    }

    private fun save() {
        val all = JSONArray(chats.map { c ->
            JSONObject().put("id", c.id).put("n", c.name).put("m", JSONArray(c.messages.map { JSONObject().put("u", it.user).put("t", it.text) }))
        })
        history.writeText(all.toString())
    }
    private fun load(): List<Chat> = runCatching {
        val a = JSONArray(history.readText())
        List(a.length()) { i ->
            val c = a.getJSONObject(i)
            val m = c.getJSONArray("m")
            Chat(c.getLong("id"), List(m.length()) { m.getJSONObject(it).run { Msg(getBoolean("u"), getString("t")) } }, c.optString("n"))
        }
    }.getOrDefault(emptyList())

    override fun onCleared() { conversation?.close(); engine?.close() }

    init {
        if (prefs.getBoolean("loading", false)) prefs.edit().putBoolean("loading", false).apply()
        else warmUp()
    }
}
