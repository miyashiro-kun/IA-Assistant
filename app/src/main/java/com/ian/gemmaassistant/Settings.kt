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
fun SettingsDialog(vm: ChatViewModel, speaker: Speaker, onImportGemma: () -> Unit, onClose: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var slot by remember { mutableStateOf("voice") }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let { speaker.import(slot, it) } }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Tutup") } },
        title = { Text("Pengaturan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (vm.downloading) TextButton({ vm.cancelDownload() }) { Text("Batalkan unduhan") }
                else Row {
                    listOf("E2B" to "2,6 GB", "E4B" to "3,7 GB").forEach { (id, size) ->
                        TextButton({ vm.downloadModel(id) }, enabled = !vm.busy) { Text("Unduh $id ($size)") }
                    }
                }
                Text(vm.status)
                TextButton(onImportGemma, enabled = !vm.busy) { Text("Impor model Gemma") }
                Row {
                    Text("Pakai GPU", Modifier.weight(1f))
                    Switch(vm.gpu, { vm.chooseGpu(it) }, enabled = !vm.busy)
                }
                Row {
                    Text("Izinkan Python (selalu minta persetujuan)", Modifier.weight(1f))
                    Switch(vm.allowPython, { vm.choosePython(it) })
                }
                OutlinedTextField(vm.memory, { vm.editMemory(it) }, label = { Text("Ingatan antar-chat") }, enabled = !vm.busy, maxLines = 6)
                TextButton({ vm.editMemory("") }) { Text("Hapus semua ingatan") }
                HorizontalDivider()
                Row {
                    Text("Pakai suara RVC", Modifier.weight(1f))
                    Switch(speaker.useRvc, { speaker.chooseRvc(it) })
                }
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
                TextButton({ if (confirm) speaker.deleteModels(); confirm = !confirm }) {
                    Text(if (confirm) "Ketuk lagi untuk menghapus" else "Hapus model RVC")
                }
                Text(speaker.status)
            }
        })
}
