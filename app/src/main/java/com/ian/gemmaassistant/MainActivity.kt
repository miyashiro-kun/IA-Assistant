package com.ian.gemmaassistant

import android.Manifest
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import java.io.File
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.location.LocationManagerCompat
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import android.os.Bundle
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.ui.platform.LocalView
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
        val bar = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bar, bar)
        setContent { MaterialTheme(colorScheme = Colors) { ChatScreen(vm, speaker) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, speaker: Speaker) {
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
    // layar tetap menyala selama unduhan
    val view = LocalView.current
    LaunchedEffect(vm.downloading) { view.keepScreenOn = vm.downloading }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.lastIndex) }
    // ikuti jawaban yang sedang ditulis
    // berhenti mengikuti kalau pengguna menggulir ke atas
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress) { if (!list.isScrollInProgress) follow = !list.canScrollForward }
    LaunchedEffect(messages.size) { follow = true }
    LaunchedEffect(messages.lastOrNull()?.text) { if (follow && vm.generating && messages.isNotEmpty()) list.scrollToItem(messages.lastIndex, 100_000) }

    val ctx = LocalContext.current
    var voice by remember { mutableStateOf(false) }
    val speech = rememberLauncherForActivityResult(StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) vm.send(said)
    }
    fun listen() {
        try {
            speaker.stop()
            speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID"))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "Pengenal suara tidak tersedia", Toast.LENGTH_SHORT).show()
        }
    }

    var menu by remember { mutableStateOf(false) }
    val turn by animateFloatAsState(if (menu) 45f else 0f, label = "plus")
    fun cameraUri() = FileProvider.getUriForFile(ctx, "com.ian.gemmaassistant.files", File(ctx.cacheDir, "camera.jpg"))
    fun note(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()
    val camera = rememberLauncherForActivityResult(TakePicture()) { ok -> if (ok) vm.attach(cameraUri()) }
    val music = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::attachMusic) }
    fun sendLocation() {
        val manager = ctx.getSystemService(LocationManager::class.java)
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) }
        if (provider == null) { note("Nyalakan lokasi di HP dulu"); return }
        note("Mencari lokasi…")
        try {
            LocationManagerCompat.getCurrentLocation(manager, provider, null as CancellationSignal?, ContextCompat.getMainExecutor(ctx)) { p: Location? ->
                if (p == null) note("Lokasi belum ditemukan")
                else if (vm.busy) note("Tunggu jawaban selesai, lalu coba lagi")
                else vm.addNote("Lokasi saya: ${p.latitude}, ${p.longitude}\nhttps://maps.google.com/?q=${p.latitude},${p.longitude}")
            }
        } catch (e: SecurityException) { note("Izin lokasi ditolak") }
    }
    val location = rememberLauncherForActivityResult(RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) sendLocation() else note("Izin lokasi ditolak")
    }
    val attachments = listOf<Triple<String, String, () -> Unit>>(
        Triple("📄", "Dokumen") { attach.launch(types.filter { it != "image/*" }.toTypedArray()) },
        Triple("🖼️", "Gambar") { attach.launch(arrayOf("image/*")) },
        Triple("🎵", "Musik") { music.launch(arrayOf("audio/*")) },
        Triple("📷", "Kamera") { try { camera.launch(cameraUri()) } catch (e: ActivityNotFoundException) { note("Kamera tidak tersedia") } },
        Triple("📍", "Lokasi") { location.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    )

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

    AnimatedContent(if (settings) 1 else if (voice) 2 else 0, Modifier.background(Backdrop), label = "layar",
        transitionSpec = {
            if (targetState != 0) (slideInHorizontally { it } + fadeIn()) togetherWith fadeOut()
            else fadeIn() togetherWith (slideOutHorizontally { it } + fadeOut())
        }) { screen ->
    if (screen == 1) SettingsScreen(vm, speaker, { model.launch(arrayOf("*/*")) }) { settings = false }
    else if (screen == 2) VoiceScreen(vm, speaker, { listen() }) { speaker.stop(); voice = false }
    else ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        AppDrawer(vm,
            onOpen = { vm.open(it); scope.launch { drawer.close() } },
            onNew = { vm.newChat(); scope.launch { drawer.close() } },
            onSettings = { settings = true; scope.launch { drawer.close() } },
            onRename = { newName = vm.current.title },
            onDelete = { deleting = true },
            onExport = { export.launch("hasil.zip") })
    }) {
        Scaffold(
            modifier = Modifier.background(Backdrop),
            containerColor = Color.Transparent,
            topBar = {
                Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Riwayat") }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("IA Assistant", style = MaterialTheme.typography.titleMedium)
                        Text(speaker.status.ifEmpty { vm.status }, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1)
                    }
                    RoundButton({ settings = true }) { Icon(Icons.Default.Settings, "Pengaturan") }
                }
            },
            bottomBar = {
                Column(Modifier.navigationBarsPadding().imePadding().padding(12.dp)) {
                    if (vm.installed.isEmpty()) Button({ settings = true }, Modifier.fillMaxWidth()) {
                        Text(if (vm.downloading) "Lihat unduhan" else "Unduh model Gemma")
                    }
                    AnimatedVisibility(vm.replying, Modifier.align(Alignment.CenterHorizontally)) {
                        Button({ vm.stop() }, Modifier.padding(bottom = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = Ink)) {
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(Color.White))
                            Spacer(Modifier.width(10.dp))
                            Text("Hentikan jawaban")
                        }
                    }
                    Column(Modifier.clip(RoundedCornerShape(28.dp)).background(Color.White).padding(8.dp)) {
                        AnimatedVisibility(menu, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                attachments.forEach { (icon, label, open) ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(Modifier.size(48.dp).bounce(!vm.busy, RoundedCornerShape(16.dp), Lilac) { menu = false; open() },
                                            contentAlignment = Alignment.Center) { Text(icon) }
                                        Text(label, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        TextField(input, { input = it }, Modifier.fillMaxWidth(), placeholder = { Text("Tanya apa saja…") }, maxLines = 5,
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RoundButton({ menu = !menu }, enabled = !vm.busy) { Icon(Icons.Default.Add, "Lampirkan", Modifier.rotate(turn)) }
                            FilterChip(vm.debugMode, { vm.debugMode = !vm.debugMode }, { Text("Debug log") })
                            Spacer(Modifier.weight(1f))
                            RoundButton({ voice = true }) { Text("🎤") }
                            AnimatedContent(vm.replying, transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "kirim") { working ->
                                if (working) RoundButton({ vm.stop() }, dark = true) { Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(Color.White)) }
                                else RoundButton({ if (vm.send(input.trim())) { input = ""; menu = false } }, enabled = !vm.busy && input.isNotBlank(), dark = true) {
                                    Icon(Icons.AutoMirrored.Filled.Send, "Kirim")
                                }
                            }
                        }
                    }
                }
            }
        ) { pad ->
            AnimatedContent(messages.isEmpty(), label = "isi",
                transitionSpec = { (slideInVertically(tween(450)) { it / 2 } + fadeIn(tween(450))) togetherWith (slideOutVertically(tween(450)) { -it } + fadeOut(tween(300))) }) { empty ->
            if (empty) Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Orb(Modifier.size(96.dp), vm.busy)
                Text("Halo!", style = MaterialTheme.typography.headlineMedium, color = Muted)
                Text("Ada yang bisa dibantu?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionCard("✨", "Kejutkan saya", "Ide atau cerita kreatif", Violet, Modifier.weight(1f)) { input = "Beri saya satu ide cerita yang mengejutkan." }
                    ActionCard("🖼️", "Analisis gambar", "Tanya tentang sebuah foto", Pink, Modifier.weight(1f)) { if (!vm.busy) attach.launch(arrayOf("image/*")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionCard("📄", "Ringkas", "Dokumen PDF atau Word", Indigo, Modifier.weight(1f)) { if (!vm.busy) { input = "Ringkas dokumen yang saya unggah."; attach.launch(types) } }
                    ActionCard("🛠️", "Cari bug", "Periksa log error", Violet, Modifier.weight(1f)) { vm.debugMode = true; input = "Cari penyebab error ini:\n" }
                }
            }
            else LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), state = list,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(messages) { i, m ->
                    if (m.user) Column(Modifier.animateItem().fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        Text(m.text, Modifier.padding(start = 48.dp).clip(RoundedCornerShape(22.dp, 6.dp, 22.dp, 22.dp)).background(Ink).padding(14.dp), color = Color.White)
                        TextButton({ input = vm.rewind(i) }, enabled = !vm.busy) { Text("Edit") }
                    } else Row(Modifier.animateItem(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Orb(Modifier.size(28.dp), vm.generating && i == messages.lastIndex)
                        Column(Modifier.weight(1f)) {
                            Box(Modifier.clip(RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp)).background(Color.White).padding(14.dp)) { Markdown(m.text) }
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
    }
    }
}

private val types = arrayOf("application/zip", "text/*", "application/json", "application/octet-stream", "image/*", "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document")

@Composable
fun VoiceScreen(vm: ChatViewModel, speaker: Speaker, onMic: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Color.White).systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Bicara dengan asisten", style = MaterialTheme.typography.titleMedium)
        Text(speaker.status.ifEmpty { vm.status }, style = MaterialTheme.typography.labelMedium, color = Muted)
        Orb(Modifier.size(240.dp), vm.busy || speaker.status.isNotEmpty())
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            val last = vm.current.messages.lastOrNull()
            if (last == null) Text("Ketuk mikrofon, lalu bicara.", color = Muted) else Markdown(last.text)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            RoundButton({ vm.current.messages.lastOrNull { !it.user }?.let { speaker.speak(it.text) } }, enabled = !vm.busy) { Icon(Icons.Default.PlayArrow, "Bacakan") }
            RoundButton(onMic, enabled = !vm.busy, dark = true) { Text("🎤") }
            RoundButton(onClose) { Icon(Icons.Default.Close, "Tutup") }
        }
    }
}
