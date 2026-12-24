package io.github.invisibleting.shorekeeper

import androidx.compose.runtime.mutableStateMapOf
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

/**
 * Una voz descargable que funciona sin internet una vez descargada.
 * Varias voces pueden venir en el mismo paquete ([pkg]); [sid] elige la voz dentro del paquete.
 * kind: "piper" (VITS), "supertonic" o "kokoro".
 */
data class PiperVoice(
    val id: String, val name: String, val lang: String, val mb: Int, val gender: String = "",
    val pkg: String = id, val kind: String = "piper", val sid: Int = 0, val group: String = "Piper",
)

/** Audio generado: WAV listo para reproducir y su duración. */
class PcmAudio(val wav: ByteArray, val ms: Long)

/**
 * Voces Piper con sherpa-onnx, dentro de Shorekeeper y sin internet.
 * Las voces se descargan una vez desde los modelos públicos de sherpa-onnx.
 */
object Piper {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
    /** Supertonic 3 (Supertone, licencia OpenRAIL-M): un paquete con 10 voces y 31 idiomas. */
    const val SUPERTONIC = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
    /** Kokoro v1.0 (hexgrad, Apache-2.0): un paquete con 53 voces; en español Dora y Alex. Modelo completo: el comprimido (int8) sonaba con un pitido. */
    const val KOKORO = "kokoro-multi-lang-v1_0"
    private const val KOKORO_OLD = "kokoro-int8-multi-lang-v1_0"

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
        PiperVoice("supertonic-F1", "Supertonic · Mujer 1", "es", 123, "F", pkg = SUPERTONIC, kind = "supertonic", sid = 0, group = "Supertonic 3"),
        PiperVoice("supertonic-F2", "Supertonic · Mujer 2", "es", 123, "F", pkg = SUPERTONIC, kind = "supertonic", sid = 1, group = "Supertonic 3"),
        PiperVoice("supertonic-F3", "Supertonic · Mujer 3", "es", 123, "F", pkg = SUPERTONIC, kind = "supertonic", sid = 2, group = "Supertonic 3"),
        PiperVoice("supertonic-F4", "Supertonic · Mujer 4", "es", 123, "F", pkg = SUPERTONIC, kind = "supertonic", sid = 3, group = "Supertonic 3"),
        PiperVoice("supertonic-F5", "Supertonic · Mujer 5", "es", 123, "F", pkg = SUPERTONIC, kind = "supertonic", sid = 4, group = "Supertonic 3"),
        PiperVoice("supertonic-M1", "Supertonic · Hombre 1", "es", 123, "M", pkg = SUPERTONIC, kind = "supertonic", sid = 5, group = "Supertonic 3"),
        PiperVoice("supertonic-M2", "Supertonic · Hombre 2", "es", 123, "M", pkg = SUPERTONIC, kind = "supertonic", sid = 6, group = "Supertonic 3"),
        PiperVoice("supertonic-M3", "Supertonic · Hombre 3", "es", 123, "M", pkg = SUPERTONIC, kind = "supertonic", sid = 7, group = "Supertonic 3"),
        PiperVoice("supertonic-M4", "Supertonic · Hombre 4", "es", 123, "M", pkg = SUPERTONIC, kind = "supertonic", sid = 8, group = "Supertonic 3"),
        PiperVoice("supertonic-M5", "Supertonic · Hombre 5", "es", 123, "M", pkg = SUPERTONIC, kind = "supertonic", sid = 9, group = "Supertonic 3"),
        PiperVoice("kokoro-ef_dora", "Kokoro · Dora", "es", 334, "F", pkg = KOKORO, kind = "kokoro", sid = 28, group = "Kokoro"),
        PiperVoice("kokoro-em_alex", "Kokoro · Alex", "es", 334, "M", pkg = KOKORO, kind = "kokoro", sid = 29, group = "Kokoro"),
    )

    /** Avance de las descargas (id → 0..1). */
    val downloading = mutableStateMapOf<String, Float>()

    private val root: File get() = File(App.ctx.filesDir, "piper").apply { mkdirs() }
    private val lock = Mutex()

    /** Borra el Kokoro comprimido de versiones anteriores, que ya no se usa (libera unos 130 MB). */
    fun cleanOld() {
        Work.scope.launch(Dispatchers.IO) {
            try {
                File(root, KOKORO_OLD).deleteRecursively()
                File(root, "$KOKORO_OLD.partial").deleteRecursively()
                File(root, "$KOKORO_OLD.tar.bz2.part").delete()
            } catch (_: Exception) { }
        }
    }

    private var loadedId = ""
    private var tts: OfflineTts? = null
    private var phonemizerReady = false
    private var lang = ""

    fun voice(id: String): PiperVoice? = VOICES.firstOrNull { it.id == id }
    private fun pkgOf(id: String): String = voice(id)?.pkg ?: id
    fun dir(id: String) = File(root, pkgOf(id))
    fun installed(id: String): Boolean = dir(id).listFiles()?.any { it.name.endsWith(".onnx") } == true
    /** Avance de la descarga del paquete de esta voz (null = no se está descargando). */
    fun progress(v: PiperVoice): Float? = downloading[v.pkg]
    fun installedVoices(): List<PiperVoice> = VOICES.filter { installed(it.id) }

    /** Sube cuando se borra o se instala una voz, para refrescar la lista. */
    val changes = androidx.compose.runtime.mutableIntStateOf(0)

    /** Borra la voz. Espera a que acabe la frase que se esté generando: soltarla a la mitad cerraba la app. */
    fun delete(id: String, onDone: () -> Unit) {
        Work.scope.launch {
            lock.withLock {
                if (loadedId.isNotEmpty() && pkgOf(loadedId) == pkgOf(id)) { tts?.release(); tts = null; loadedId = "" }
                dir(id).deleteRecursively()
            }
            withContext(Dispatchers.Main) { changes.intValue++; onDone() }
        }
    }

    /** Muestra oficial de la voz (de rhasspy/piper-voices), para escucharla antes de descargarla. */
    fun sampleUrl(v: PiperVoice): String? {
        if (v.kind != "piper") return null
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
            mp.setDataSource(sampleUrl(v) ?: error(L("Esta voz no tiene muestra", "No sample for this voice")))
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
        val label = if (v.pkg == v.id) v.name else v.group
        Jobs.unfinished().filter { it.kind == "voice" && voice(it.args.optString("voice"))?.pkg == v.pkg }.forEach { Jobs.remove(it.id) }
        return run(Jobs.create("voice", L("Descargando voz: ", "Downloading voice: ") + label, org.json.JSONObject().put("voice", v.id)), v, onDone)
    }

    fun run(j: SavedJob, v: PiperVoice, onDone: () -> Unit): Task {
        downloading[v.pkg] = -1f
        val label = if (v.pkg == v.id) v.name else v.group
        return Work.launch(j.title, j) { t ->
            try {
                queue.withLock { if (!installed(v.id)) downloadNow(v, t) }
                kotlinx.coroutines.withContext(Dispatchers.Main) { changes.intValue++; onDone() }
                L("Voz lista: ", "Voice ready: ") + label
            } finally { downloading.remove(v.pkg) }
        }
    }

    private suspend fun downloadNow(v: PiperVoice, t: Task) = withContext(Dispatchers.IO) {
        val part = File(root, v.pkg + ".tar.bz2.part")
        // Hace falta sitio para la descarga y para el modelo ya descomprimido.
        val need = v.mb * 22L / 10 + 50 - (if (part.exists()) part.length() / 1_048_576 else 0L)
        val free = root.usableSpace / 1_048_576
        require(free >= need) { L("Falta espacio: se necesitan unos $need MB libres y hay $free MB", "Not enough space: about $need MB needed, $free MB free") }
        val client = Http.client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        var total = -1L
        var attempt = 0
        while (true) {
            val have = if (part.exists()) part.length() else 0L
            if (total > 0 && have >= total) break
            try {
                val b = Request.Builder().url(BASE + v.pkg + ".tar.bz2").header("User-Agent", Http.UA)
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
                                    downloading[v.pkg] = p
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
                    "Connection dropped; retrying in ${attempt * 3} s"), downloading[v.pkg]?.coerceAtLeast(0f) ?: 0f)
                kotlinx.coroutines.delay(attempt * 3000L)
            }
        }
        Work.report(t, L("Descomprimiendo…", "Extracting…"), 0.97f)
        val tmp = File(root, v.pkg + ".partial").apply { deleteRecursively(); mkdirs() }
        try {
            TarArchiveInputStream(BZip2CompressorInputStream(part.inputStream().buffered())).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.substringAfter('/')
                    // espeak ya viene en la app; los diccionarios de chino de Kokoro no hacen falta.
                    if (name.contains("espeak-ng-data") || name.startsWith("dict/") || name.startsWith("lexicon-") || name.endsWith(".fst") || name.isBlank() || name.contains("..")) continue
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
        if (id == loadedId || (loadedId.isNotEmpty() && pkgOf(id) == pkgOf(loadedId))) tts?.let { loadedId = id; return it }
        tts?.release(); tts = null
        val d = dir(id)
        val files = d.listFiles().orEmpty()
        fun f(name: String) = File(d, name).absolutePath
        fun find(part: String) = (files.firstOrNull { it.name.startsWith(part) && it.name.endsWith(".onnx") }
            ?: error(L("Falta un archivo de la voz ($part). Bórrala y descárgala de nuevo.", "Voice file missing ($part). Delete and download it again."))).absolutePath
        val model = files.firstOrNull { it.name.endsWith(".onnx") } ?: error(L("La voz no está descargada", "Voice not downloaded"))
        val kind = voice(id)?.kind ?: "piper"
        if (kind != "supertonic" && !phonemizerReady) { piperPhonemizeInitialize(App.ctx); phonemizerReady = true }
        val mc = when (kind) {
            "supertonic" -> OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = find("duration_predictor"), textEncoder = find("text_encoder"),
                    vectorEstimator = find("vector_estimator"), vocoder = find("vocoder"),
                    ttsJson = f("tts.json"), unicodeIndexer = f("unicode_indexer.bin"), voiceStyle = f("voice.bin"),
                ), numThreads = 4, debug = false, provider = "cpu")
            "kokoro" -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(model = model.absolutePath, voices = f("voices.bin"), tokens = f("tokens.txt")),
                numThreads = 4, debug = false, provider = "cpu")
            else -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = model.absolutePath, tokens = f("tokens.txt")),
                numThreads = 2, debug = false, provider = "cpu")
        }
        val cfg = OfflineTtsConfig(model = mc)
        val t = OfflineTts(config = cfg)
        tts = t; loadedId = id
        lang = if (kind != "piper") "es" else t.lang().ifBlank { if (id.contains("-es_")) "es" else if (id.contains("-pt_")) "pt-br" else if (id.contains("-fr_")) "fr" else "en-us" }
        return t
    }

    /** Genera la voz de [text]. speed: 1 = normal. Devuelve WAV 16 bits. */
    suspend fun synth(id: String, text: String, speed: Float, speaker: Int = 0): PcmAudio = withContext(Dispatchers.Default) {
        lock.withLock {
            val v = voice(id)
            val pkgLoaded = loadedId.isNotEmpty() && pkgOf(loadedId) == pkgOf(id)
            if (pkgLoaded) loadedId = id      // misma voz cargada: solo cambia el hablante
            val t = load(id)
            val sid = if (v != null && v.kind != "piper") v.sid else speaker
            val sp = speed.coerceIn(0.5f, 3f)
            val audio = if (v?.kind == "supertonic") {
                val lg = textLang(text)
                t.generateWithConfig(text, GenerationConfig(speed = sp.coerceAtMost(1f), sid = sid, numSteps = 8, extra = mapOf("lang" to lg)))
            } else {
                val ph = piperPhonemizeText(text, lang) ?: error(L("No se pudo convertir el texto", "Could not phonemize text"))
                val codes = try { Array(ph.numSentences) { ph.getPhonemes(it) } } finally { ph.close() }
                t.generateWithConfig("", GenerationConfig(speed = sp, sid = sid, phonemeCodepoints = codes))
            }
            val rate = audio.sampleRate
            // Supertonic se come las frases cortas si se le pide ir rápido: se genera a 1× y se acelera aquí.
            val clean = VoiceAudio.trim(audio.samples, rate)
            val samples = if (clean.isEmpty()) audio.samples
                else if (v?.kind == "supertonic" && sp > 1f) VoiceAudio.stretch(clean, rate, sp) else clean
            PcmAudio(wav(samples, rate), samples.size * 1000L / rate.coerceAtLeast(1))
        }
    }

    private val SUPERTONIC_LANGS = setOf("en", "ko", "ja", "ar", "bg", "cs", "da", "de", "el", "es", "et", "fi", "fr", "hi", "hr", "hu", "id",
        "it", "lt", "lv", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sv", "tr", "uk", "vi")
    private val EN = setOf("the", "and", "of", "to", "was", "he", "she", "his", "her", "that", "with", "you", "it", "is", "in", "i", "for", "not", "had")
    private val ES = setOf("que", "de", "la", "el", "los", "las", "una", "un", "por", "con", "se", "no", "su", "para", "como", "y", "en", "lo", "era")

    /** Idioma en que se lee la frase: el de destino, salvo que el texto esté claramente en otro (al escuchar el original). */
    private fun textLang(text: String): String {
        val target = Prefs.targetLang.substringBefore('-').lowercase().takeIf { it in SUPERTONIC_LANGS } ?: "es"
        val script = when {
            text.any { it in '\u3040'..'\u30ff' } -> "ja"
            text.any { it in '\uac00'..'\ud7af' } -> "ko"
            text.any { it in '\u0400'..'\u04ff' } -> if (target == "uk" || target == "bg") target else "ru"
            else -> ""
        }
        if (script.isNotEmpty()) return script
        val w = text.lowercase().split(Regex("[^\\p{L}]+"))
        val en = w.count { it in EN }; val es = w.count { it in ES }
        return when { en >= 2 && en > es * 2 -> "en"; es >= 2 && es > en * 2 -> "es"; else -> target }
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
