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

    var chats by mutableStateOf(load()); private set
    var current by mutableStateOf(chats.firstOrNull() ?: Chat(System.currentTimeMillis())); private set
    var busy by mutableStateOf(false); private set
    var status by mutableStateOf(if (model.exists()) "Siap (offline)" else "Impor model dulu"); private set

    fun open(chat: Chat) {
        if (busy) return
        conversation?.close(); conversation = null
        current = chat
    }
    fun newChat() = open(Chat(System.currentTimeMillis()))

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
            add(Msg(true, text))
            var answer = ""
            add(Msg(false, "…"))
            try {
                withContext(Dispatchers.IO) {
                    chat.sendMessageAsync(text).collect {
                        answer += it.toString()
                        withContext(Dispatchers.Main) { replaceLast(answer) }
                    }
                }
            } finally { save() }
        }
    }

    private fun start(): Conversation {
        val app = getApplication<Application>()
        val e = engine ?: Engine(EngineConfig(modelPath = model.path, backend = Backend.CPU(), cacheDir = app.cacheDir.path))
            .also { it.initialize(); engine = it }
        val ws = File(dir, "ws/${current.id}").apply { mkdirs() }
        return e.createConversation(ConversationConfig(
            systemInstruction = Contents.of("Kamu asisten pemecah masalah. Jawab dalam bahasa pengguna. Pakai alat untuk menghitung dan membaca file."),
            // hanya 20 pesan terakhir agar muat di konteks
            initialMessages = current.messages.takeLast(20).map { if (it.user) Message.user(it.text) else Message.model(it.text) },
            tools = listOf(tool(Tools(app, ws)))
        ))
    }

    private fun add(m: Msg) { update(current.messages + m) }
    private fun replaceLast(t: String) { update(current.messages.dropLast(1) + Msg(false, t)) }
    private fun update(list: List<Msg>) {
        current = current.copy(messages = list)
        chats = listOf(current) + chats.filter { it.id != current.id }
        save()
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
