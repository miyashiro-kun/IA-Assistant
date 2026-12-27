package com.ian.gemmaassistant

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun AppDrawer(vm: ChatViewModel, onOpen: (Chat) -> Unit, onNew: () -> Unit, onSettings: () -> Unit,
              onRename: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit) {
    var search by remember { mutableStateOf("") }
    val shown = vm.chats.filter { c -> c.title.contains(search, true) || c.messages.any { it.text.contains(search, true) } }
    ModalDrawerSheet(Modifier.width(320.dp), drawerContainerColor = Color(0xFFF7F4FD)) {
        Column(Modifier.fillMaxHeight().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // kepala bergradasi
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2B1650), Violet, Pink))).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Orb(Modifier.size(48.dp), vm.busy)
                Column {
                    Text("IA Assistant", style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Text(if (vm.activeModel in vm.installed) "Offline · ${if (vm.activeModel == "custom") "model impor" else "Gemma 4 " + vm.activeModel}" else "Belum ada model",
                        style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .8f))
                }
            }
            Box(Modifier.fillMaxWidth().bounce(!vm.busy, RoundedCornerShape(18.dp), Ink, onNew).padding(14.dp), contentAlignment = Alignment.Center) {
                Text("＋  Chat baru", color = Color.White, style = MaterialTheme.typography.titleSmall)
            }
            TextField(search, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("Cari chat") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Violet) }, shape = RoundedCornerShape(18.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shown.isEmpty()) item { Text(if (search.isBlank()) "Belum ada riwayat." else "Tidak ditemukan.", Modifier.padding(8.dp), color = Muted) }
                items(shown, key = { it.id }) { c ->
                    val selected = c.id == vm.current.id
                    Column(Modifier.animateItem().fillMaxWidth().animateContentSize()
                        .bounce(!vm.busy, RoundedCornerShape(18.dp), if (selected) Color(0xFFE6DAFC) else Color.White) { onOpen(c) }
                        .padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(width = 4.dp, height = 34.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) Violet else Color(0xFFD8CCF0)))
                            Column {
                                Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text("${c.messages.size} pesan", style = MaterialTheme.typography.labelSmall, color = Muted)
                            }
                        }
                        if (selected) Row {
                            IconButton(onRename, enabled = !vm.busy) { Icon(Icons.Default.Edit, "Ganti nama", tint = Violet) }
                            IconButton(onExport, enabled = !vm.busy) { Icon(Icons.Default.Share, "Ekspor file (ZIP)", tint = Indigo) }
                            IconButton(onDelete, enabled = !vm.busy) { Icon(Icons.Default.Delete, "Hapus", tint = Pink) }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).bounce(true, RoundedCornerShape(18.dp), Color.White, onSettings).padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Settings, null, tint = Violet)
                Text("Pengaturan")
            }
        }
    }
}
