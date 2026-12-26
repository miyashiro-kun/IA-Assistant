package com.ian.gemmaassistant

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt

@Composable
fun SettingsDialog(speaker: Speaker, onImportGemma: () -> Unit, onClose: () -> Unit) {
    var slot by remember { mutableStateOf("voice") }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let { speaker.import(slot, it) } }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Tutup") } },
        title = { Text("Pengaturan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onImportGemma) { Text("Impor model Gemma") }
                HorizontalDivider()
                speaker.version // gambar ulang setelah impor
                listOf("voice" to "Model suara RVC", "hubert" to "HuBERT / ContentVec", "rmvpe" to "RMVPE (opsional)").forEach { (id, label) ->
                    TextButton({ slot = id; pick.launch(arrayOf("*/*")) }) {
                        Text("Impor $label" + if (speaker.has(id)) " ✓" else "")
                    }
                }
                Text("Sample rate model")
                Row {
                    listOf(32000, 40000, 48000).forEach {
                        FilterChip(speaker.rate == it, { speaker.chooseRate(it) }, { Text("${it / 1000}k") })
                    }
                }
                Text("Pitch: ${speaker.pitch}")
                Slider(speaker.pitch.toFloat(), { speaker.choosePitch(it.roundToInt()) }, valueRange = -12f..12f)
                Text(speaker.status)
            }
        })
}
