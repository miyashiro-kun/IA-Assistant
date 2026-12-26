package com.ian.gemmaassistant

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val ctx = LocalContext.current
            val colors = if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(ctx) else lightColorScheme()
            MaterialTheme(colorScheme = colors) { ChatScreen(vm) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    val attach = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::attach) }
    val model = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::importModel) }
    val messages = vm.current.messages
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.lastIndex) }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            TextButton(onClick = { vm.newChat(); scope.launch { drawer.close() } }) { Text("Chat baru") }
            TextButton(onClick = { model.launch(arrayOf("*/*")) }) { Text("Impor model") }
            HorizontalDivider()
            LazyColumn {
                items(vm.chats, key = { it.id }) { c ->
                    NavigationDrawerItem(label = { Text(c.title, maxLines = 1) }, selected = c.id == vm.current.id,
                        onClick = { vm.open(c); scope.launch { drawer.close() } })
                }
            }
        }
    }) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("IA Assistant"); Text(vm.status, style = MaterialTheme.typography.labelSmall) } },
                    navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Riwayat") } })
            },
            bottomBar = {
                Row(Modifier.navigationBarsPadding().imePadding().padding(8.dp)) {
                    IconButton(onClick = { attach.launch(arrayOf("application/zip", "text/*", "application/json", "application/octet-stream")) }, enabled = !vm.busy) {
                        Icon(Icons.Default.Add, "Unggah file")
                    }
                    OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Tulis masalah Anda…") }, maxLines = 5)
                    IconButton(onClick = { vm.send(input.trim()); input = "" }, enabled = !vm.busy && input.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Kirim")
                    }
                }
            }
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), state = list,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(messages) { m ->
                    if (m.user) Card { Text(m.text, Modifier.padding(12.dp)) } else Markdown(m.text)
                }
            }
        }
    }
}
