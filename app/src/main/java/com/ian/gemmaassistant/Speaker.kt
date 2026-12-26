package com.ian.gemmaassistant

import android.app.Application
import android.media.MediaPlayer
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class Speaker(app: Application) : AndroidViewModel(app) {
    private val dir = File(app.filesDir, "rvc").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("rvc", 0)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val engine = RvcEngine()
    private val loaded = mutableSetOf<String>()
    private var player: MediaPlayer? = null
    private var ready = false
    private var job: Job? = null
    private val tts = TextToSpeech(app) { ready = it == TextToSpeech.SUCCESS }

    var status by mutableStateOf(""); private set
    var rate by mutableStateOf(prefs.getInt("rate", 40000)); private set
    var pitch by mutableStateOf(prefs.getInt("pitch", 0)); private set
    var useRvc by mutableStateOf(prefs.getBoolean("use", true)); private set
    fun chooseRvc(v: Boolean) { stop(); useRvc = v; prefs.edit().putBoolean("use", v).apply() }
    fun deleteModels() = viewModelScope.launch(worker) {
        listOf("voice", "hubert", "rmvpe").forEach { File(dir, "$it.onnx").delete() }
        loaded.clear(); version++
        status = "Model RVC dihapus"
    }
    var version by mutableStateOf(0); private set

    fun has(name: String) = File(dir, "$name.onnx").exists()
    fun chooseRate(v: Int) { rate = v; prefs.edit().putInt("rate", v).apply() }
    fun choosePitch(v: Int) { pitch = v; prefs.edit().putInt("pitch", v).apply() }

    fun import(name: String, uri: Uri) = viewModelScope.launch(worker) {
        status = "Menyalin $name…"
        status = try {
            val tmp = File(dir, "$name.tmp")
            getApplication<Application>().contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            check(tmp.renameTo(File(dir, "$name.onnx")))
            loaded.remove(name); version++
            "$name tersimpan"
        } catch (e: Exception) { "Gagal impor: ${e.message}" }
    }

    fun stop() {
        job?.cancel(); tts.stop(); player?.release(); player = null; status = ""
    }

    fun speak(markdown: String) {
        stop()
        if (!ready) { status = "TTS Android belum siap"; return }
        val text = markdown.replace(Regex("```[\\s\\S]*?```"), " ").replace(Regex("<[^>]+>|[*_#`|>]"), "").take(1500)
        val source = File(dir, "tts.wav")
        tts.language = Locale("id", "ID")
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { status = "TTS gagal" }
            override fun onDone(id: String?) {
                viewModelScope.launch {
                    job = launch {
                        try {
                            val out = if (useRvc && has("voice") && has("hubert")) withContext(worker) { convert(source) } else source
                            player = MediaPlayer().apply {
                                setDataSource(out.path); prepare()
                                setOnCompletionListener { status = "" }
                                start()
                            }
                            status = "Membacakan…"
                        } catch (e: CancellationException) { throw e }
                        catch (e: Throwable) { status = "Gagal: ${e.message}" }
                    }
                }
            }
        })
        status = "Menyiapkan suara…"
        tts.synthesizeToFile(text, null, source, "${System.nanoTime()}")
    }

    private fun convert(source: File): File {
        status = "Mengubah suara (RVC)…"
        if ("voice" !in loaded) { engine.loadSynth(File(dir, "voice.onnx")); loaded += "voice" }
        if ("hubert" !in loaded) { engine.loadHubert(File(dir, "hubert.onnx")); loaded += "hubert" }
        if (has("rmvpe") && "rmvpe" !in loaded) { engine.loadRmvpe(File(dir, "rmvpe.onnx")); loaded += "rmvpe" }
        engine.f0Method = if (has("rmvpe")) F0Method.RMVPE else F0Method.YIN
        val pcm = AudioUtils.readWav(source)
        val a = engine.analyze(AudioUtils.resample(pcm.samples, pcm.sampleRate, 16000))
        val out = engine.synthesize(a, a.f0, pitch)
        AudioFx.limitPeak(out)
        return File(dir, "out.wav").also { AudioUtils.writeWav(it, out, rate) }
    }

    override fun onCleared() { stop(); tts.shutdown(); engine.close(); worker.close() }
}
