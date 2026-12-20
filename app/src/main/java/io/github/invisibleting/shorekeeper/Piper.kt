package io.github.invisibleting.shorekeeper

import androidx.compose.runtime.mutableStateMapOf
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** Una voz Piper descargable (funciona sin internet una vez descargada). */
data class PiperVoice(val id: String, val name: String, val lang: String, val mb: Int, val gender: String = "")

/** Audio generado: WAV listo para reproducir y su duración. */
class PcmAudio(val wav: ByteArray, val ms: Long)

/**
 * Voces Piper con sherpa-onnx, dentro de Shorekeeper y sin internet.
 * Las voces se descargan una vez desde los modelos públicos de sherpa-onnx.
 */
object Piper {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

    val VOICES = listOf(
        PiperVoice("vits-piper-es_MX-claude-high", "Claude (México)", "es", 64, "F"),
        PiperVoice("vits-piper-es_MX-ald-medium", "Ald (México)", "es", 64, "M"),
        PiperVoice("vits-piper-es_AR-daniela-high", "Daniela (Argentina)", "es", 64, "F"),
        PiperVoice("vits-piper-es_ES-davefx-medium", "Davefx (España)", "es", 64, "M"),
        PiperVoice("vits-piper-es_ES-sharvard-medium", "Sharvard (España, 2 voces)", "es", 64, ""),
        PiperVoice("vits-piper-es_ES-carlfm-x_low", "Carlfm (España, ligera)", "es", 28, "M"),
        PiperVoice("vits-piper-en_US-lessac-medium", "Lessac (US)", "en", 64, "M"),
        PiperVoice("vits-piper-en_US-amy-low", "Amy (US, light)", "en", 64, "F"),
        PiperVoice("vits-piper-en_GB-alba-medium", "Alba (UK)", "en", 64, "F"),
        PiperVoice("vits-piper-pt_BR-faber-medium", "Faber (Brasil)", "pt", 64, "M"),
        PiperVoice("vits-piper-fr_FR-siwis-medium", "Siwis (France)", "fr", 64, "F"),
    )

    /** Avance de las descargas (id → 0..1). */
    val downloading = mutableStateMapOf<String, Float>()

    private val root: File get() = File(App.ctx.filesDir, "piper").apply { mkdirs() }
    private val lock = Mutex()
    private var loadedId = ""
    private var tts: OfflineTts? = null
    private var phonemizerReady = false
    private var lang = ""

    fun dir(id: String) = File(root, id)
    fun installed(id: String): Boolean = dir(id).listFiles()?.any { it.name.endsWith(".onnx") } == true
    fun installedVoices(): List<PiperVoice> = VOICES.filter { installed(it.id) }

    fun delete(id: String) {
        if (id == loadedId) { tts?.release(); tts = null; loadedId = "" }
        dir(id).deleteRecursively()
    }

    /** Muestra oficial de la voz (de rhasspy/piper-voices), para escucharla antes de descargarla. */
    fun sampleUrl(v: PiperVoice): String {
        val rest = v.id.removePrefix("vits-piper-")            // es_MX-claude-high
        val locale = rest.substringBefore('-')                  // es_MX
        val quality = rest.substringAfterLast('-')              // high / x_low
        val name = rest.removePrefix("$locale-").removeSuffix("-$quality")
        return "https://huggingface.co/rhasspy/piper-voices/resolve/main/${locale.substringBefore('_')}/$locale/$name/$quality/samples/speaker_0.mp3"
    }

    private var sample: android.media.MediaPlayer? = null
    val playingSample = androidx.compose.runtime.mutableStateOf("")

    fun stopSample() {
        sample?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        sample = null; playingSample.value = ""
    }

    /** Reproduce la muestra (se escucha por internet, sin descargar la voz). */
    fun playSample(v: PiperVoice, onError: (String) -> Unit) {
        val wasThis = playingSample.value == v.id
        stopSample()
        if (wasThis) return
        val mp = android.media.MediaPlayer()
        sample = mp; playingSample.value = v.id
        try {
            mp.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(sampleUrl(v))
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener { stopSample() }
            mp.setOnErrorListener { _, w, e -> stopSample(); onError("$w/$e"); true }
            mp.prepareAsync()
        } catch (e: Exception) { stopSample(); onError(e.message ?: "error") }
    }

    /** -1 = en cola. */
    private val queue = Mutex()

    /**
     * Descarga una voz en segundo plano (con notificación), una a la vez y reanudando si se corta.
     * Después la descomprime (.tar.bz2) sin los datos de espeak, que ya vienen en la app.
     */
    fun download(v: PiperVoice, onDone: () -> Unit): Task {
        downloading[v.id] = -1f
        return Work.launch(L("Descargando voz: ", "Downloading voice: ") + v.name) { t ->
            try {
                queue.withLock { downloadNow(v, t) }
                kotlinx.coroutines.withContext(Dispatchers.Main) { onDone() }
                L("Voz lista: ", "Voice ready: ") + v.name
            } finally { downloading.remove(v.id) }
        }
    }

    private suspend fun downloadNow(v: PiperVoice, t: Task) = withContext(Dispatchers.IO) {
        val part = File(root, v.id + ".tar.bz2.part")
        val client = Http.client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        var total = -1L
        var attempt = 0
        while (true) {
            val have = if (part.exists()) part.length() else 0L
            if (total > 0 && have >= total) break
            try {
                val b = Request.Builder().url(BASE + v.id + ".tar.bz2").header("User-Agent", Http.UA)
                if (have > 0) b.header("Range", "bytes=$have-")
                client.newCall(b.build()).execute().use { r ->
                    if (r.code == 416) { total = have; return@use }
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    val append = r.code == 206
                    val len = r.body!!.contentLength()
                    total = if (append) have + len else len
                    var done = if (append) have else 0L
                    java.io.FileOutputStream(part, append).use { out ->
                        r.body!!.byteStream().use { inp ->
                            val buf = ByteArray(64 * 1024)
                            var last = 0L
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n); done += n
                                val now = System.currentTimeMillis()
                                if (now - last > 400) {
                                    last = now
                                    val p = if (total > 0) done.toFloat() / total else 0f
                                    downloading[v.id] = p
                                    Work.report(t, "${done / 1_048_576} / ${(total / 1_048_576).coerceAtLeast(1)} MB" +
                                        (if (attempt > 0) "\n↻ " + L("Reanudada tras un corte ($attempt)", "Resumed after a drop ($attempt)") else ""), p * 0.95f)
                                }
                            }
                        }
                    }
                }
                if (total <= 0 || part.length() >= total) break
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                attempt++
                if (attempt > 8) throw e
                Work.report(t, "↻ " + L("Se cortó la conexión; reintentando en ${attempt * 3} s (${e.message?.take(50)})",
                    "Connection dropped; retrying in ${attempt * 3} s"), downloading[v.id]?.coerceAtLeast(0f) ?: 0f)
                kotlinx.coroutines.delay(attempt * 3000L)
            }
        }
        Work.report(t, L("Descomprimiendo…", "Extracting…"), 0.97f)
        val tmp = File(root, v.id + ".partial").apply { deleteRecursively(); mkdirs() }
        try {
            TarArchiveInputStream(BZip2CompressorInputStream(part.inputStream().buffered())).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.substringAfter('/')
                    if (name.contains("espeak-ng-data") || name.isBlank() || name.contains("..")) continue
                    val f = File(tmp, name)
                    f.parentFile?.mkdirs()
                    f.outputStream().use { out -> tar.copyTo(out) }
                }
            }
            require(tmp.listFiles()?.any { it.name.endsWith(".onnx") } == true) { L("La voz descargada está incompleta", "Downloaded voice is incomplete") }
            dir(v.id).deleteRecursively()
            if (!tmp.renameTo(dir(v.id))) { tmp.copyRecursively(dir(v.id), true); tmp.deleteRecursively() }
            part.delete()
        } catch (e: Exception) {
            tmp.deleteRecursively()
            part.delete()          // archivo dañado: la próxima vez se baja de nuevo
            throw e
        }
    }

    private fun load(id: String): OfflineTts {
        if (id == loadedId) tts?.let { return it }
        tts?.release(); tts = null
        val d = dir(id)
        val model = d.listFiles()?.firstOrNull { it.name.endsWith(".onnx") } ?: error(L("La voz Piper no está descargada", "Piper voice not downloaded"))
        if (!phonemizerReady) { piperPhonemizeInitialize(App.ctx); phonemizerReady = true }
        val cfg = OfflineTtsConfig(model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = model.absolutePath, tokens = File(d, "tokens.txt").absolutePath),
            numThreads = 2, debug = false, provider = "cpu",
        ))
        val t = OfflineTts(config = cfg)
        tts = t; loadedId = id
        lang = t.lang().ifBlank { if (id.contains("-es_")) "es" else if (id.contains("-pt_")) "pt-br" else if (id.contains("-fr_")) "fr" else "en-us" }
        return t
    }

    /** Genera la voz de [text]. speed: 1 = normal. Devuelve WAV 16 bits. */
    suspend fun synth(id: String, text: String, speed: Float, speaker: Int = 0): PcmAudio = withContext(Dispatchers.Default) {
        lock.withLock {
            val t = load(id)
            val ph = piperPhonemizeText(text, lang) ?: error(L("No se pudo convertir el texto", "Could not phonemize text"))
            val codes = try { Array(ph.numSentences) { ph.getPhonemes(it) } } finally { ph.close() }
            val audio = t.generateWithConfig("", GenerationConfig(speed = speed.coerceIn(0.5f, 3f), sid = speaker, phonemeCodepoints = codes))
            val rate = audio.sampleRate
            val samples = audio.samples
            PcmAudio(wav(samples, rate), samples.size * 1000L / rate.coerceAtLeast(1))
        }
    }

    private fun wav(samples: FloatArray, rate: Int): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) data.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        val out = ByteArrayOutputStream(44 + samples.size * 2)
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt(36 + samples.size * 2); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(rate); h.putInt(rate * 2); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(samples.size * 2)
        out.write(h.array()); out.write(data.array())
        return out.toByteArray()
    }
}
