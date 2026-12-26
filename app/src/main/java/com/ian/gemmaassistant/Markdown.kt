package com.ian.gemmaassistant

import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import android.widget.TextView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.html.HtmlPlugin

@Composable
fun Markdown(source: String) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    var saving by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        uri?.let { u -> ctx.contentResolver.openOutputStream(u)?.use { it.write(saving.toByteArray()) } }
    }
    var preview by remember { mutableStateOf<String?>(null) }
    val markwon = remember {
        Markwon.builder(ctx).usePlugin(HtmlPlugin.create()).usePlugin(TablePlugin.create(ctx))
            .usePlugin(StrikethroughPlugin.create()).build()
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // bagian ganjil adalah blok kode
        source.split("```").forEachIndexed { i, part ->
            if (i % 2 == 0) {
                if (part.isNotBlank()) AndroidView(
                    factory = { TextView(it).apply { setTextIsSelectable(true); textSize = 16f } },
                    update = { it.setTextColor(color); markwon.setMarkdown(it, part.trim()) })
            } else {
                val lang = part.substringBefore('\n').trim()
                val code = part.substringAfter('\n', "").trimEnd()
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row {
                            Text(lang.ifEmpty { "kode" }, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            if (lang.equals("html", true)) TextButton({ preview = code }) { Text("Pratinjau") }
                            TextButton({ saving = code; save.launch("kode.${lang.ifEmpty { "txt" }}") }) { Text("Simpan") }
                            TextButton({ clipboard.setText(AnnotatedString(code)) }) { Text("Salin") }
                        }
                        Text(code, Modifier.horizontalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, softWrap = false)
                    }
                }
            }
        }
    }
    preview?.let { html ->
        AlertDialog(
            onDismissRequest = { preview = null },
            confirmButton = { TextButton({ preview = null }) { Text("Tutup") } },
            text = {
                // JavaScript mati dan file lokal diblokir
                AndroidView(modifier = Modifier.fillMaxWidth().height(400.dp), factory = {
                    WebView(it).apply {
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.blockNetworkLoads = true
                        loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                    }
                })
            })
    }
}
