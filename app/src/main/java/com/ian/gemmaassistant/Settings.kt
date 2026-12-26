package com.ian.gemmaassistant

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
private fun Section(title: String, icon: String, tint: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color.White).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = .14f)), contentAlignment = Alignment.Center) { Text(icon) }
            Text(title, style = MaterialTheme.typography.titleMedium, color = tint)
        }
        content()
    }
}

@Composable
private fun Toggle(title: String, hint: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Switch(value, onChange, enabled = enabled)
    }
}

@Composable
fun SettingsScreen(vm: ChatViewModel, speaker: Speaker, onImportGemma: () -> Unit, onClose: () -> Unit) {
    var toDelete by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var slot by remember { mutableStateOf("voice") }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let { speaker.import(slot, it) } }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Backdrop).statusBarsPadding()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            RoundButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
            Text("Pengaturan", style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Section("Model Gemma", "✨", Violet) {
                listOf("E2B" to "2,6 GB, lebih ringan", "E4B" to "3,7 GB, lebih pintar", "custom" to "Dari file").forEach { (id, info) ->
                    val has = id in vm.installed
                    val active = has && vm.activeModel == id
                    if (id != "custom" || has) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (active) Color(0xFFE6DAFC) else Lilac).padding(14.dp)) {
                        Text(if (id == "custom") "Model impor" else "Gemma 4 $id", style = MaterialTheme.typography.titleSmall)
                        Text(if (active) "$info, sedang dipakai" else info, style = MaterialTheme.typography.bodySmall, color = Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!has) Button({ vm.downloadModel(id) }, enabled = !vm.busy) { Text("Unduh") }
                            else {
                                if (!active) Button({ vm.useModel(id) }, enabled = !vm.busy) { Text("Pakai") }
                                TextButton({ if (toDelete == id) { vm.deleteModel(id); toDelete = "" } else toDelete = id }, enabled = !vm.busy) {
                                    Text(if (toDelete == id) "Ketuk lagi untuk menghapus" else "Hapus")
                                }
                            }
                        }
                    }
                }
                if (vm.downloading) {
                    val p = vm.status.substringAfterLast(' ').removeSuffix("%").toIntOrNull()
                    if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator({ p / 100f }, Modifier.fillMaxWidth())
                    TextButton({ vm.cancelDownload() }) { Text("Batalkan unduhan") }
                }
                Text(vm.status, style = MaterialTheme.typography.bodySmall, color = Muted)
                OutlinedButton(onImportGemma, Modifier.fillMaxWidth(), enabled = !vm.busy) { Text("Impor file .litertlm") }
            }
            Section("Kinerja dan izin", "⚡", Indigo) {
                Toggle("Pakai GPU", "Kembali ke CPU jika gagal", vm.gpu, !vm.busy) { vm.chooseGpu(it) }
                Toggle("Izinkan Python", "Selalu minta persetujuan dulu", vm.allowPython) { vm.choosePython(it) }
            }
            Section("Ingatan antar-chat", "🧠", Pink) {
                OutlinedTextField(vm.memory, { vm.editMemory(it) }, Modifier.fillMaxWidth(), enabled = !vm.busy,
                    placeholder = { Text("Hal yang perlu diingat asisten") }, minLines = 2, maxLines = 6, shape = RoundedCornerShape(16.dp))
                TextButton({ vm.editMemory("") }, enabled = !vm.busy) { Text("Hapus semua ingatan") }
            }
            Section("Suara", "🎧", Violet) {
                Toggle("Pakai suara RVC", "Ubah suara bacaan", speaker.useRvc) { speaker.chooseRvc(it) }
                speaker.version // gambar ulang setelah impor
                listOf("voice" to "model suara RVC", "hubert" to "HuBERT / ContentVec", "rmvpe" to "RMVPE (opsional)").forEach { (id, label) ->
                    OutlinedButton({ slot = id; pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) {
                        Text("Impor $label" + if (speaker.has(id)) " ✓" else "")
                    }
                }
                Text("Sample rate model")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(32000, 40000, 48000).forEach {
                        FilterChip(speaker.rate == it, { speaker.chooseRate(it) }, { Text("${it / 1000}k") })
                    }
                }
                Text("Pitch: ${speaker.pitch}")
                Slider(speaker.pitch.toFloat(), { speaker.choosePitch(it.roundToInt()) }, valueRange = -12f..12f)
                TextButton({ if (confirm) speaker.deleteModels(); confirm = !confirm }) {
                    Text(if (confirm) "Ketuk lagi untuk menghapus" else "Hapus model RVC")
                }
                if (speaker.status.isNotEmpty()) Text(speaker.status, color = Muted)
            }
        }
    }
}
