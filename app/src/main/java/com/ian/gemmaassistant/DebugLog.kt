package com.ian.gemmaassistant

import java.io.File

// ambil baris error beserta kode yang dirujuk
fun focusLog(log: String, ws: File): String {
    val lines = log.lines()
    val mark = Regex("error|exception|^e:|failed|caused by|panic|traceback|File \"", RegexOption.IGNORE_CASE)
    val keep = sortedSetOf<Int>()
    lines.forEachIndexed { i, l -> if (mark.containsMatchIn(l)) keep.addAll((i - 1)..(i + 2)) }
    val picked = keep.filter { it in lines.indices }.map { lines[it] }.ifEmpty { lines.takeLast(40) }
        .joinToString("\n").take(3000)
    val ref = Regex("([\\w-]+\\.(?:kts|kt|java|py|js|rs|xml))(?::|\", line )(\\d+)")
    val code = ref.findAll(picked).map { it.groupValues[1] to (it.groupValues[2].toIntOrNull() ?: 1) }
        .distinct().take(3).mapNotNull { (name, n) ->
            val f = ws.walk().firstOrNull { it.name == name } ?: return@mapNotNull null
            val from = maxOf(n - 6, 0)
            "${f.relativeTo(ws).path}:\n" + f.readLines().drop(from).take(11)
                .mapIndexed { i, l -> "${from + i + 1}| $l" }.joinToString("\n")
        }.joinToString("\n\n")
    return "Cari penyebab dan perbaiki error ini. Ubah file dengan editFile.\n\n```\n$picked\n```" +
        if (code.isEmpty()) "" else "\n\n```\n$code\n```"
}
