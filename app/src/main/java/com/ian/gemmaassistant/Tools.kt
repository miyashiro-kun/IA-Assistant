package com.ian.gemmaassistant

import android.content.Context
import androidx.javascriptengine.JavaScriptSandbox
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class Tools(private val ctx: Context, private val root: File, private val save: (String) -> Unit, private val python: (String) -> String) : ToolSet {
    @Tool(description = "Run Python code, returns printed output. The user must approve it")
    fun runPython(@ToolParam(description = "Python code") code: String): String = python(code)

    @Tool(description = "Replace one exact piece of text in a file. Read the file first")
    fun editFile(
        @ToolParam(description = "File path") path: String,
        @ToolParam(description = "Exact existing text, must be unique") oldText: String,
        @ToolParam(description = "Replacement text") newText: String
    ): String = runCatching {
        val f = safe(path)
        val s = f.readText()
        val i = s.indexOf(oldText)
        require(oldText.isNotEmpty() && i >= 0) { "teks lama tidak ditemukan" }
        require(s.indexOf(oldText, i + 1) < 0) { "teks lama muncul lebih dari sekali" }
        f.writeText(s.replaceRange(i, i + oldText.length, newText))
        "Berhasil diubah"
    }.getOrElse { "Error: ${it.message}" }

    @Tool(description = "List classes and functions with line numbers in a file")
    fun outline(@ToolParam(description = "File path") path: String): String = runCatching {
        val def = Regex("^\\s*(?:[\\w@]+\\s+)*(class|interface|object|fun|def|function|fn|struct|enum|impl)\\s")
        safe(path).readLines().mapIndexedNotNull { i, l -> if (def.containsMatchIn(l)) "${i + 1}: ${l.trim().take(120)}" else null }
            .take(80).joinToString("\n")
    }.getOrElse { "Error: ${it.message}" }

    @Tool(description = "Save a fact about the user for future chats, only when the user asks")
    fun remember(@ToolParam(description = "Short fact") fact: String): String { save(fact); return "Tersimpan" }

    @Tool(description = "Write a result file that the user can export")
    fun writeFile(
        @ToolParam(description = "Relative file path") path: String,
        @ToolParam(description = "Full file content") content: String
    ): String = runCatching {
        val f = safe(path)
        f.parentFile?.mkdirs()
        f.writeText(content.take(200_000))
        "Tersimpan: $path"
    }.getOrElse { "Error: ${it.message}" }

    private fun safe(path: String) = File(root, path).canonicalFile.also {
        require(it.path.startsWith(root.canonicalPath + File.separator)) { "Path ditolak" }
    }
    private fun files() = root.walk().filter { it.isFile }

    @Tool(description = "List files uploaded to this chat")
    fun listFiles(): String = files().take(200).joinToString("\n") { it.relativeTo(root).path }

    @Tool(description = "Search text in uploaded files")
    fun searchCode(@ToolParam(description = "Text to find") query: String): String =
        files().flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                if (l.contains(query, true)) "${f.relativeTo(root).path}:${i + 1}: ${l.take(160)}" else null
            }
        }.take(30).joinToString("\n")

    @Tool(description = "Read up to 80 lines of a file")
    fun readFile(
        @ToolParam(description = "File path") path: String,
        @ToolParam(description = "First line, starting at 1") start: Int
    ): String = runCatching {
        safe(path).readLines().drop(maxOf(start - 1, 0)).take(80).joinToString("\n").take(6000)
    }.getOrElse { "Error: ${it.message}" }

    @Tool(description = "Run JavaScript in a sandbox and return the value of the last expression as text")
    fun runJs(@ToolParam(description = "JavaScript code") code: String): String = runCatching {
        JavaScriptSandbox.createConnectedInstanceAsync(ctx).get(5, TimeUnit.SECONDS).use { box ->
            box.createIsolate().use { it.evaluateJavaScriptAsync("String(eval(${org.json.JSONObject.quote(code)}))").get(5, TimeUnit.SECONDS) }
        }.take(4000)
    }.getOrElse { "Error: ${it.message ?: "waktu habis"}" }
}

fun unzip(input: java.io.InputStream, dir: File) {
    var total = 0L
    var count = 0
    val buf = ByteArray(8192)
    ZipInputStream(input).use { zip ->
        generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { e ->
            if (Regex("(^|/)(build|node_modules|\\.git)/").containsMatchIn(e.name)) return@forEach
            val out = File(dir, e.name).canonicalFile
            require(out.path.startsWith(dir.canonicalPath + File.separator)) { "ZIP tidak aman" }
            require(++count <= 500) { "Terlalu banyak file" }
            out.parentFile?.mkdirs()
            out.outputStream().use { o ->
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= 20_000_000) { "Isi ZIP terlalu besar" }
                    o.write(buf, 0, n)
                }
            }
        }
    }
}
