package com.ian.gemmaassistant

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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Msg(val user: Boolean, val text: String)
data class Chat(val id: Long, val messages: List<Msg> = emptyList()) {
    val title get() = messages.firstOrNull()?.text?.take(32) ?: "Chat baru"
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val dir = app.filesDir
    private val model = File(dir, "model.litertlm")
    private val history = File(dir, "history.json")
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    private val prefs = app.getSharedPreferences("app", 0)
    private val memoryFile = File(dir, "memory.txt")
    private var image: String? = null
    var gpu by mutableStateOf(prefs.getBoolean("gpu", false)); private set
    var memory by mutableStateOf(if (memoryFile.exists()) memoryFile.readText() else ""); private set

    private fun reset() { conversation?.close(); conversation = null }
    fun chooseGpu(v: Boolean) {
        if (busy) return
        reset(); engine?.close(); engine = null
        gpu = v; prefs.edit().putBoolean("gpu", v).apply()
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
    var status by mutableStateOf(if (model.exists()) "Siap (offline)" else "Impor model dulu"); private set

    fun open(chat: Chat) {
        if (busy) return
        reset(); image = null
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
            status = try { block(); "Siap (offline)" }
            catch (e: Exception) { "Error: ${e.message}" }
            busy = false
        }
    }

    fun importModel(uri: Uri) = task("Menyalin model…") {
        withContext(Dispatchers.IO) {
            conversation?.close(); conversation = null
            engine?.close(); engine = null
            val tmp = File(dir, "model.tmp")
            getApplication<Application>().contentResolver.openInputStream(uri)!!.use { i ->
                tmp.outputStream().use { i.copyTo(it) }
            }
            check(tmp.renameTo(model)) { "Gagal menyimpan model" }
        }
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

    fun send(text: String) {
        if (!model.exists()) { status = "Impor model dulu"; return }
        task("Berpikir…") {
            val chat = conversation ?: withContext(Dispatchers.IO) { start() }.also { conversation = it }
            val picture = image
            image = null
            add(Msg(true, text))
            var answer = ""
            add(Msg(false, "…"))
            try {
                withContext(Dispatchers.IO) {
                    val request = if (picture == null) Contents.of(text) else Contents.of(Content.ImageFile(picture), Content.Text(text))
                    chat.sendMessageAsync(request).collect {
                        answer += it.toString()
                        withContext(Dispatchers.Main) { replaceLast(answer) }
                    }
                }
            } finally { save() }
        }
    }

    private fun start(): Conversation {
        val app = getApplication<Application>()
        fun load(b: Backend) = Engine(EngineConfig(modelPath = model.path, backend = b, visionBackend = b, cacheDir = app.cacheDir.path))
            .also { try { it.initialize() } catch (x: Exception) { it.close(); throw x } }
        // kalau GPU gagal, pakai CPU
        val e = engine ?: (if (gpu) runCatching { load(Backend.GPU()) }.getOrNull() ?: load(Backend.CPU()) else load(Backend.CPU()))
            .also { engine = it }
        val ws = File(dir, "ws/${current.id}").apply { mkdirs() }
        return e.createConversation(ConversationConfig(
            systemInstruction = Contents.of("Kamu asisten pemecah masalah. Jawab dalam bahasa pengguna. Pakai alat untuk menghitung dan membaca file, dan writeFile untuk menyimpan hasil perbaikan. Panggil remember hanya jika pengguna meminta diingat.\nCatatan tentang pengguna:\n$memory"),
            // hanya 20 pesan terakhir agar muat di konteks
            initialMessages = current.messages.takeLast(20).map { if (it.user) Message.user(it.text) else Message.model(it.text) },
            tools = listOf(tool(Tools(app, ws, ::remember)))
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
            JSONObject().put("id", c.id).put("m", JSONArray(c.messages.map { JSONObject().put("u", it.user).put("t", it.text) }))
        })
        history.writeText(all.toString())
    }
    private fun load(): List<Chat> = runCatching {
        val a = JSONArray(history.readText())
        List(a.length()) { i ->
            val c = a.getJSONObject(i)
            val m = c.getJSONArray("m")
            Chat(c.getLong("id"), List(m.length()) { m.getJSONObject(it).run { Msg(getBoolean("u"), getString("t")) } })
        }
    }.getOrDefault(emptyList())

    override fun onCleared() { conversation?.close(); engine?.close() }
}
