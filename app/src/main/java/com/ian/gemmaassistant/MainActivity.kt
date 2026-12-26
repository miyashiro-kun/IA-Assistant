package com.ian.gemmaassistant

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontFamily

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    private val speaker: Speaker by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val ctx = LocalContext.current
            val colors = if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(ctx) else lightColorScheme()
            MaterialTheme(colorScheme = colors) { ChatScreen(vm, speaker) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, speaker: Speaker) {
    var search by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    val attach = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::attach) }
    val model = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::importModel) }
    val export = rememberLauncherForActivityResult(CreateDocument("application/zip")) { it?.let(vm::export) }
    val messages = vm.current.messages
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.lastIndex) }

    if (settings) SettingsDialog(vm, speaker, { model.launch(arrayOf("*/*")) }) { settings = false }

    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Hapus chat ini?") },
        confirmButton = { TextButton({ speaker.stop(); vm.deleteCurrent(); deleting = false }) { Text("Hapus") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Batal") } })

    newName?.let { name ->
        AlertDialog(
            onDismissRequest = { newName = null },
            title = { Text("Nama chat") },
            text = { OutlinedTextField(name, { newName = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.rename(name); newName = null }) { Text("Simpan") } },
            dismissButton = { TextButton({ newName = null }) { Text("Batal") } })
    }

    vm.approval?.let { (code, _) ->
        AlertDialog(
            onDismissRequest = { vm.answer(false) },
            title = { Text("Jalankan kode Python ini?") },
            text = { Text(code, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) },
            confirmButton = { TextButton({ vm.answer(true) }) { Text("Jalankan") } },
            dismissButton = { TextButton({ vm.answer(false) }) { Text("Tolak") } })
    }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            TextButton(onClick = { vm.newChat(); scope.launch { drawer.close() } }) { Text("Chat baru") }
            TextButton(onClick = { settings = true }) { Text("Pengaturan") }
            TextButton(onClick = { deleting = true }, enabled = !vm.busy) { Text("Hapus chat ini") }
            TextButton(onClick = { export.launch("hasil.zip") }, enabled = !vm.busy) { Text("Ekspor file chat (ZIP)") }
            HorizontalDivider()
            TextButton(onClick = { newName = vm.current.title }, enabled = !vm.busy) { Text("Ganti nama chat ini") }
            OutlinedTextField(search, { search = it }, Modifier.padding(horizontal = 12.dp), label = { Text("Cari chat") }, singleLine = true)
            LazyColumn {
                items(vm.chats.filter { c -> c.title.contains(search, true) || c.messages.any { it.text.contains(search, true) } }, key = { it.id }) { c ->
                    NavigationDrawerItem(label = { Text(c.title, maxLines = 1) }, selected = c.id == vm.current.id,
                        onClick = { vm.open(c); scope.launch { drawer.close() } })
                }
            }
        }
    }) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("IA Assistant"); Text(speaker.status.ifEmpty { vm.status }, style = MaterialTheme.typography.labelSmall) } },
                    navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Riwayat") } })
            },
            bottomBar = {
                Column(Modifier.navigationBarsPadding().imePadding().padding(8.dp)) {
                FilterChip(vm.debugMode, { vm.debugMode = !vm.debugMode }, { Text("Mode debug log") })
                Row {
                    IconButton(onClick = { attach.launch(arrayOf("application/zip", "text/*", "application/json", "application/octet-stream", "image/*", "application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document")) }, enabled = !vm.busy) {
                        Icon(Icons.Default.Add, "Unggah file")
                    }
                    OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Tulis masalah Anda…") }, maxLines = 5)
                    if (vm.generating) TextButton({ vm.stop() }) { Text("Stop") }
                    else IconButton(onClick = { vm.send(input.trim()); input = "" }, enabled = !vm.busy && input.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Kirim")
                    }
                }
                }
            }
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), state = list,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(messages) { i, m ->
                    if (m.user) Column {
                        Card { Text(m.text, Modifier.padding(12.dp)) }
                        TextButton({ input = vm.rewind(i) }, enabled = !vm.busy) { Text("Edit") }
                    } else Column {
                        Markdown(m.text)
                        Row {
                            TextButton({ speaker.speak(m.text) }, enabled = !vm.busy) { Text("Bacakan") }
                            TextButton({ speaker.stop() }) { Text("Stop suara") }
                            if (i == messages.lastIndex) TextButton({ vm.regenerate() }, enabled = !vm.busy) { Text("Buat ulang") }
                        }
                    }
                }
            }
        }
    }
}
