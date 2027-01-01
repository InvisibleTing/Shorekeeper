package io.github.invisibleting.shorekeeper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Una frase dentro de un párrafo: [start, end) en el texto del párrafo. */
data class Utt(val para: Int, val start: Int, val end: Int)

private val ABBR = setOf("sr", "sra", "srta", "sres", "dr", "dra", "prof", "profa", "lic", "ing", "gral", "mr", "mrs", "ms", "st")
private val ABBR_NUM = setOf("no", "nro", "núm", "num", "nº", "n°", "vol", "cap", "pág", "pag", "art", "fig", "ep", "lv", "nv")

/** ¿El punto en [i] es de una abreviatura («Sr. Luo», «No. 4») y no el final de la frase? */
private fun isAbbr(t: String, i: Int): Boolean {
    if (t[i] != '.') return false
    var a = i
    while (a > 0 && (t[a - 1].isLetter() || t[a - 1] == 'º' || t[a - 1] == '°')) a--
    if (a == i) return false
    var n = i + 1
    while (n < t.length && t[n].isWhitespace()) n++
    if (n == i + 1 || n >= t.length) return false
    val w = t.substring(a, i).lowercase()
    return (w in ABBR && t[n].isLetter()) || (w in ABBR_NUM && t[n].isDigit())
}

/** Divide los párrafos en frases (para leer y resaltar frase por frase). */
fun splitUnits(paras: List<String>): List<Utt> {
    val ends = ".!?。！？…"
    val closers = ".!?。！？…\"'”’」』)]）»"
    val out = ArrayList<Utt>()
    paras.forEachIndexed { p, text ->
        if (text.startsWith(IMG) || text.none { it.isLetterOrDigit() }) return@forEachIndexed
        val local = ArrayList<Utt>()
        fun add(a0: Int, b: Int) {
            var a = a0
            while (a < b && text[a].isWhitespace()) a++
            if (b > a && text.substring(a, b).any { it.isLetterOrDigit() }) local += Utt(p, a, b)
        }
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c in ends && !isAbbr(text, i)) {
                var j = i + 1
                while (j < text.length && text[j] in closers) j++
                if (j >= text.length || text[j].isWhitespace() || c in "。！？") { add(start, j); start = j; i = j; continue }
            } else if (i - start > 260 && c in ",;，；:") { add(start, i + 1); start = i + 1 }
            i++
        }
        if (start < text.length) add(start, text.length)
        // Frases muy cortas («…», «¡Ah!») se unen a la siguiente.
        var k = 0
        while (k < local.size) {
            val u = local[k]
            if (k + 1 < local.size && u.end - u.start < 12) { local[k + 1] = Utt(p, u.start, local[k + 1].end); local.removeAt(k) } else k++
        }
        out += local
    }
    return out
}

/**
 * Lectura en voz alta: frase por frase, con resaltado de la palabra que se dice.
 * Motor «edge» (voces neurales de Microsoft, con internet) o «system» (voz del teléfono).
 * Si Edge falla, sigue solo con la voz del teléfono.
 */
object Speech {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var active by mutableStateOf(false); private set
    var playing by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var novelKey by mutableStateOf(""); private set
    var novelTitle by mutableStateOf(""); private set
    var chapter by mutableIntStateOf(-1); private set
    var chapterName by mutableStateOf(""); private set
    var paras by mutableStateOf<List<String>>(emptyList()); private set
    var units by mutableStateOf<List<Utt>>(emptyList()); private set
    var idx by mutableIntStateOf(0); private set
    var wordStart by mutableIntStateOf(-1); private set
    var wordEnd by mutableIntStateOf(-1); private set
    var status by mutableStateOf(""); private set
    var sleepAt by mutableLongStateOf(0L)
    var sleepEndChapter by mutableStateOf(false)
    var translated = false; private set

    val current: Utt? get() = units.getOrNull(idx)
    val currentText: String get() = current?.let { u -> paras.getOrNull(u.para)?.substring(u.start, u.end) }.orEmpty()

    private var job: Job? = null
    private var fallback = false
    private var edgeFails = 0
    private var sysFails = 0
    /** Se pausó por una llamada u otro sonido corto: sigue sola al terminar. */
    private var resumeOnGain = false

    // ── Voz del teléfono ──
    private var tts: TextToSpeech? = null
    private var ttsReady = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, CancellableContinuation<Unit>>()
    private var sysOffset = 0
    private var seq = 0

    // ── Edge ──
    private var player: MediaPlayer? = null
    private val edgeCache = HashMap<Int, Deferred<EdgeAudio>>()
    private var edgeSig = ""

    private fun ctx() = App.ctx

    val engineInUse: String get() = when {
        fallback -> "system"
        Prefs.ttsEngine == "edge" -> "edge"
        Prefs.ttsEngine == "piper" && Piper.installed(Prefs.piperVoice) -> "piper"
        else -> "system"
    }

    // ── API pública ──

    /** Empieza a leer el capítulo [ch] desde el párrafo [fromPara]. Si [paragraphs] es null, se carga. */
    fun play(n: LibNovel, ch: Int, paragraphs: List<String>?, fromPara: Int, translated: Boolean) {
        job?.cancel()
        stopAudio()
        fallback = false; edgeFails = 0; sysFails = 0; status = ""
        this.translated = translated
        novelKey = n.key; novelTitle = n.title
        Prefs.setString("lastListen", n.key); Prefs.setString("lastListenAt", System.currentTimeMillis().toString())
        active = true; playing = true
        ReadingWidget.refresh()
        job = scope.launch {
            try {
                loadChapter(n, ch, paragraphs, fromPara)
                loop()
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun pause() {
        resumeOnGain = false
        halt()
        abandonFocus()          // al continuar se vuelve a pedir, para no sonar encima de otra app
    }

    /** La lectura se cortó por un error: se suelta todo, para no dejar el teléfono despierto sin sonar nada. */
    private fun failed(e: Exception) {
        status = L("No se pudo leer: ", "Couldn't read: ") + (e.message ?: e.javaClass.simpleName)
        ErrorLog.record("Lectura en voz alta", e)
        resumeOnGain = false; playing = false
        stopAudio(); probe?.cancel()
        Awake.release("voz"); abandonFocus()
        SpeechService.update()
    }

    /** Con la voz del teléfono de reemplazo, se pregunta de vez en cuando si Edge ya responde, sin cortar la lectura. */
    private var probe: Job? = null
    private fun watchEdge() {
        probe?.cancel()
        if (Prefs.ttsEngine != "edge") return
        probe = scope.launch {
            var wait = 45_000L
            while (fallback && active) {
                delay(wait); wait = (wait * 3 / 2).coerceAtMost(300_000L)
                if (!playing) continue
                try { withContext(Dispatchers.IO) { EdgeTts.synth("Hola", Prefs.ttsVoice, 1f, 0, 50, words = false) } }
                catch (e: CancellationException) { throw e } catch (e: Exception) { continue }
                synchronized(edgeCache) { edgeCache.values.forEach { it.cancel() }; edgeCache.clear() }
                fallback = false; edgeFails = 0; status = ""
            }
        }
    }

    private fun halt() {
        job?.cancel(); job = null
        stopAudio()
        playing = false
        Awake.release("voz")
        SpeechService.update()
    }

    fun resume() {
        if (!active || units.isEmpty()) return
        runFrom(idx)
    }

    fun toggle() = if (playing) pause() else resume()

    fun stop() {
        job?.cancel(); job = null
        stopAudio()
        playing = false; active = false; wordStart = -1; wordEnd = -1
        sleepAt = 0L; sleepEndChapter = false; resumeOnGain = false; probe?.cancel()
        Awake.release("voz")
        abandonFocus()
        SpeechService.stop(ctx())
        ReadingWidget.refresh()
    }

    /** Frase siguiente/anterior. */
    fun skip(delta: Int) {
        if (!active || units.isEmpty()) return
        val target = (idx + delta).coerceIn(0, units.size - 1)
        if (playing) runFrom(target) else { idx = target; wordStart = -1; SpeechService.update() }
    }

    /** Cambió lo que la voz se salta: se vuelve a repartir el capítulo sin perder el lugar. */
    fun refilter() {
        if (!active || paras.isEmpty()) return
        val at = current
        units = VoiceFilter.units(paras, splitUnits(paras))
        idx = if (at == null) 0 else units.indexOfFirst { it.para > at.para || it.para == at.para && it.end > at.start }.coerceAtLeast(0)
        settingsChanged()
    }

    /** Cambiaron los nombres corregidos: el capítulo se vuelve a leer del disco desde el mismo párrafo. */
    fun renamed(key: String) {
        if (!active || novelKey != key) return
        val n = Library.get(key) ?: return
        if (playing) play(n, chapter, null, current?.para ?: 0, translated) else stop()
    }

    /** Ir a una frase concreta (barra de avance del audiolibro). */
    fun seek(i: Int) = skip(i - idx)

    /** Empezar en un párrafo concreto del capítulo actual (tocar un párrafo en el lector). */
    fun fromParagraph(p: Int) {
        val i = units.indexOfFirst { it.para >= p }
        if (i >= 0) { if (playing) runFrom(i) else { idx = i; wordStart = -1 } }
    }

    fun chapterSkip(delta: Int) {
        val n = Library.get(novelKey) ?: return
        val target = chapter + delta
        if (target !in Library.chapters(novelKey).indices) return
        job?.cancel(); stopAudio()
        playing = true
        job = scope.launch {
            try { loadChapter(n, target, null, 0); loop() }
            catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
        }
    }

    /** Ajustes de voz cambiados: se vuelve a sintetizar desde la frase actual. */
    fun settingsChanged() {
        synchronized(edgeCache) { edgeCache.values.forEach { it.cancel() }; edgeCache.clear() }
        synchronized(piperCache) { piperCache.values.forEach { it.cancel() }; piperCache.clear() }
        fallback = false; edgeFails = 0
        if (playing) runFrom(idx)
    }

    fun setSleep(minutes: Int) {
        sleepEndChapter = minutes == -1
        sleepAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
    }

    // ── Bucle de lectura ──

    private fun runFrom(i: Int) {
        job?.cancel()
        stopAudio()
        idx = i.coerceIn(0, (units.size - 1).coerceAtLeast(0))
        playing = true
        job = scope.launch {
            try { loop() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
        }
    }

    private suspend fun loadChapter(n: LibNovel, ch: Int, given: List<String>?, fromPara: Int) {
        loading = true
        try {
            val chs = Library.chapters(n.key)
            val c = chs[ch]
            val list = given ?: withContext(Dispatchers.IO) {
                Names.of(n.key).fix(run {
                val raw = fetchChapter(n, c.path, save = n.inLibrary)
                if (!translated) raw else {
                    Library.loadTranslation(n.key, c.path, Prefs.targetLang, raw)
                        ?: Translator.translate(raw.filter { !it.startsWith(IMG) }, "auto", Prefs.targetLang).also {
                            if (n.inLibrary) Library.saveTranslation(n.key, c.path, Prefs.targetLang, it)
                        }
                }
                })
            }
            synchronized(edgeCache) { edgeCache.values.forEach { it.cancel() }; edgeCache.clear() }
            synchronized(piperCache) { piperCache.values.forEach { it.cancel() }; piperCache.clear() }
            paras = list
            units = VoiceFilter.units(list, splitUnits(list))
            chapter = ch
            chapterName = c.name
            idx = units.indexOfFirst { it.para >= fromPara }.coerceAtLeast(0)
            wordStart = -1; wordEnd = -1
            Library.setProgress(n.key, ch, fromPara)
            Library.touchHistory(n.key)
        } finally { loading = false }
    }

    private suspend fun loop() {
        requestFocus()
        Awake.hold("voz")
        SpeechService.start(ctx())
        while (currentCoroutineActive()) {
            if (idx >= units.size) {
                if (!advanceChapter()) { pause(); return }
                continue
            }
            if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                sleepAt = 0L; status = L("Temporizador: lectura detenida", "Sleep timer: stopped")
                pause(); return
            }
            val u = units[idx]
            wordStart = -1; wordEnd = -1
            SpeechService.update()
            if (u.end - u.start > 0) {
                try {
                    speak(idx, u)
                    sysFails = 0
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (engineInUse != "system") {
                        edgeFails++
                        ErrorLog.note(if (engineInUse == "edge") "Voz Edge" else "Voz Piper", e.message ?: "")
                        if (edgeFails >= 2) {
                            fallback = true
                            status = (if (engineInUse == "edge") L("Edge no responde", "Edge not responding") else L("Piper falló", "Piper failed")) +
                                L(": usando la voz del teléfono", ": using phone voice")
                            watchEdge()
                        }
                        continue   // reintenta la misma frase
                    } else {
                        status = L("La voz del teléfono falló: ", "Phone voice failed: ") + e.message
                        ErrorLog.note("Voz del teléfono", e.message ?: "")
                        sysFails++
                        // Si no hay voz que funcione, se detiene aquí: antes pasaba frases en silencio y marcaba capítulos como leídos.
                        if (sysFails >= 4) { sysFails = 0; pause(); return }
                        delay(500)
                        if (sysFails % 2 == 1) continue      // un reintento de la misma frase
                    }
                }
            }
            if (Prefs.ttsPause > 0) delay(Prefs.ttsPause.toLong())
            // Progreso de lectura: el lector abrirá en este párrafo.
            if (idx % 4 == 0) Library.setProgress(novelKey, chapter, u.para)
            idx++
        }
    }

    private suspend fun currentCoroutineActive(): Boolean = kotlin.coroutines.coroutineContext.isActive

    private suspend fun advanceChapter(): Boolean {
        val n = Library.get(novelKey) ?: return false
        Library.setRead(novelKey, listOf(chapter), true)
        if (sleepEndChapter) {
            sleepEndChapter = false
            status = L("Fin del capítulo: lectura detenida", "End of chapter: stopped")
            return false
        }
        if (!Prefs.ttsContinue) return false
        if (chapter + 1 >= Library.chapters(novelKey).size) {
            // Se acabó esta parte: si tienes la siguiente, la voz sigue con ella (y la pantalla también).
            val p = withContext(Dispatchers.IO) { Parts.next(novelKey) } ?: return false
            val old = novelKey; val at = p.lastChapter.coerceAtLeast(0)
            loadChapter(p, at, null, 0)
            novelKey = p.key; novelTitle = p.title
            Prefs.setString("lastListen", p.key); Prefs.setString("lastListenAt", System.currentTimeMillis().toString())
            for (i in Nav.stack.indices) when (val s = Nav.stack[i]) {
                is Screen.Player -> if (s.key == old) Nav.stack[i] = Screen.Player(p.key)
                is Screen.Reader -> if (s.key == old) Nav.stack[i] = Screen.Reader(p.key, at)
                else -> {}
            }
            return true
        }
        loadChapter(n, chapter + 1, null, 0)
        return true
    }

    private suspend fun speak(i: Int, u: Utt) {
        val text = VoiceFilter.mask(paras[u.para].substring(u.start, u.end))
        val t0 = System.currentTimeMillis()
        try {
            when (engineInUse) {
                "edge" -> speakEdge(i, u, text)
                "piper" -> speakPiper(i, u, text)
                else -> speakSystem(u, text)
            }
        } finally { Stats.addListen(novelKey, System.currentTimeMillis() - t0) }
    }

    // ── Edge ──

    private fun sig() = "${Prefs.ttsVoice}|${Prefs.ttsRate}|${Prefs.ttsPitch}|${Prefs.ttsVolume}"

    private fun edgeFor(i: Int): Deferred<EdgeAudio>? {
        val u = units.getOrNull(i) ?: return null
        val s = sig()
        synchronized(edgeCache) {
            if (s != edgeSig) { edgeCache.values.forEach { it.cancel() }; edgeCache.clear(); edgeSig = s }
            edgeCache[i]?.let { return it }
            val text = VoiceFilter.mask(paras[u.para].substring(u.start, u.end))
            val d = scope.async(Dispatchers.IO) { EdgeTts.synth(text, Prefs.ttsVoice, Prefs.ttsRate, Prefs.ttsPitch, Prefs.ttsVolume) }
            edgeCache[i] = d
            // Limpia lo ya leído.
            edgeCache.keys.filter { it < i - 2 }.forEach { edgeCache.remove(it)?.cancel() }
            return d
        }
    }

    private suspend fun speakEdge(i: Int, u: Utt, text: String) {
        val d = edgeFor(i) ?: return
        val audio = try { d.await() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            synchronized(edgeCache) { edgeCache.remove(i) }
            throw e
        }
        edgeFails = 0
        if (status.startsWith("Edge")) status = ""
        edgeFor(i + 1); edgeFor(i + 2)              // las siguientes frases se preparan mientras suena esta
        val f = File(ctx().cacheDir, "voz_${i % 4}.mp3")
        withContext(Dispatchers.IO) { f.writeBytes(audio.mp3) }
        // Posición de cada palabra dentro de la frase.
        val marks = ArrayList<Triple<Long, Int, Int>>()
        var from = 0
        for (w in audio.words) {
            if (w.text.isBlank()) continue
            val at = text.indexOf(w.text, from, ignoreCase = true)
            if (at >= 0) { marks += Triple(w.ms, at, at + w.text.length); from = at + w.text.length }
        }
        coroutineScopeWithTracker(f, u, marks)
    }

    // ── Piper (sin internet) ──
    private val piperCache = HashMap<Int, Deferred<PcmAudio>>()
    private var piperSig = ""

    private fun piperFor(i: Int): Deferred<PcmAudio>? {
        val u = units.getOrNull(i) ?: return null
        val s = "${Prefs.piperVoice}|${Prefs.ttsRate}|$chapter"
        synchronized(piperCache) {
            if (s != piperSig) { piperCache.values.forEach { it.cancel() }; piperCache.clear(); piperSig = s }
            piperCache[i]?.let { return it }
            val text = VoiceFilter.mask(paras[u.para].substring(u.start, u.end))
            val d = scope.async(Dispatchers.Default) { Piper.synth(Prefs.piperVoice, text, Prefs.ttsRate) }
            piperCache[i] = d
            piperCache.keys.filter { it < i - 2 }.forEach { piperCache.remove(it)?.cancel() }
            return d
        }
    }

    private suspend fun speakPiper(i: Int, u: Utt, text: String) {
        val d = piperFor(i) ?: return
        val audio = try { d.await() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            synchronized(piperCache) { piperCache.remove(i) }; throw e
        }
        edgeFails = 0
        piperFor(i + 1); piperFor(i + 2)           // al generar a 1×, conviene ir más adelantado
        val f = File(ctx().cacheDir, "voz_${i % 4}.wav")
        withContext(Dispatchers.IO) { f.writeBytes(audio.wav) }
        // Piper no indica las palabras: se reparten en el tiempo según su posición en la frase.
        val marks = Regex("\\S+").findAll(text).map { m ->
            Triple(audio.ms * m.range.first / text.length.coerceAtLeast(1), m.range.first, m.range.last + 1)
        }.toList()
        coroutineScopeWithTracker(f, u, marks, pitch = 1f + Prefs.ttsPitch / 100f, volume = Prefs.ttsVolume / 100f)
    }

    private suspend fun coroutineScopeWithTracker(f: File, u: Utt, marks: List<Triple<Long, Int, Int>>, pitch: Float = 1f, volume: Float = 1f) {
        val tracker = scope.launch {
            while (isActive) {
                val mp = player
                if (mp != null) {
                    val pos = try { mp.currentPosition.toLong() } catch (e: Exception) { -1L }
                    val m = marks.lastOrNull { it.first <= pos + 60 }
                    if (m != null) { wordStart = u.start + m.second; wordEnd = u.start + m.third }
                }
                delay(50)
            }
        }
        try { playFile(f, pitch, volume) } finally { tracker.cancel() }
    }

    private suspend fun playFile(f: File, pitch: Float = 1f, volume: Float = 1f) = suspendCancellableCoroutine<Unit> { cont ->
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(f.path)
            // Se libera al terminar: antes quedaba un reproductor abierto por cada frase.
            fun free() { if (player === mp) player = null; try { mp.release() } catch (_: Exception) { } }
            mp.setWakeMode(ctx(), android.os.PowerManager.PARTIAL_WAKE_LOCK)
            mp.setOnCompletionListener { free(); if (cont.isActive) cont.resume(Unit) }
            mp.setOnErrorListener { _, what, extra ->
                free()
                if (cont.isActive) cont.resumeWithException(IllegalStateException("MediaPlayer $what/$extra")); true
            }
            mp.prepare()
            if (volume < 0.999f) mp.setVolume(volume, volume)
            if (pitch < 0.99f || pitch > 1.01f) try { mp.playbackParams = mp.playbackParams.setPitch(pitch.coerceIn(0.5f, 2f)) } catch (_: Exception) { }
            mp.start()
        } catch (e: Exception) {
            if (player === mp) player = null
            try { mp.release() } catch (_: Exception) { }
            if (cont.isActive) cont.resumeWithException(e)
        }
        cont.invokeOnCancellation { scope.launch { if (player === mp) stopAudio() } }
    }

    private fun stopAudio() {
        player?.let { p -> try { p.stop() } catch (_: Exception) { }; try { p.release() } catch (_: Exception) { } }
        player = null
        try { tts?.stop() } catch (_: Exception) { }
        pending.values.forEach { if (it.isActive) it.cancel() }
        pending.clear()
    }

    // ── Voz del teléfono ──

    private suspend fun ensureTts(): TextToSpeech {
        tts?.let { if (ttsReady.isCompleted) return it }
        if (tts == null) {
            ttsReady = CompletableDeferred()
            tts = TextToSpeech(ctx()) { st -> ttsReady.complete(st == TextToSpeech.SUCCESS) }
            tts!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { id?.let { pending.remove(it)?.let { c -> if (c.isActive) c.resume(Unit) } } }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { id?.let { pending.remove(it)?.let { c -> if (c.isActive) c.resumeWithException(IllegalStateException("TTS")) } } }
                override fun onError(id: String?, code: Int) { id?.let { pending.remove(it)?.let { c -> if (c.isActive) c.resumeWithException(IllegalStateException("TTS $code")) } } }
                override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) {
                    scope.launch { wordStart = sysOffset + start; wordEnd = sysOffset + end }
                }
            })
        }
        val ok = withTimeoutOrNull(10_000) { ttsReady.await() } ?: false
        if (!ok) {
            try { tts?.shutdown() } catch (_: Exception) { }
            tts = null                  // la próxima vez se intenta arrancar de nuevo
            error(L("La voz del teléfono no está disponible", "Phone voice unavailable"))
        }
        return tts!!
    }

    private suspend fun speakSystem(u: Utt, text: String) {
        val t = ensureTts()
        t.setLanguage(Locale.forLanguageTag(Prefs.ttsVoice.substringBefore('-').ifBlank { Prefs.targetLang }))
        t.setSpeechRate(Prefs.ttsRate)
        t.setPitch((1f + Prefs.ttsPitch / 100f).coerceIn(0.5f, 1.5f))
        sysOffset = u.start
        val id = "u${seq++}"
        suspendCancellableCoroutine<Unit> { cont ->
            pending[id] = cont
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Prefs.ttsVolume / 100f) }
            if (t.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) {
                pending.remove(id); if (cont.isActive) cont.resumeWithException(IllegalStateException("speak"))
            }
            cont.invokeOnCancellation { try { t.stop() } catch (_: Exception) { } }
        }
    }

    /** Escuchar una voz de Edge concreta (botón ▶ de la lista): tono y velocidad normales, para compararlas bien. */
    fun previewVoice(voiceId: String, text: String) {
        scope.launch {
            try {
                val a = EdgeTts.synth(text, voiceId, 1f, 0, Prefs.ttsVolume, words = false)
                val f = File(ctx().cacheDir, "voz_prueba.mp3"); withContext(Dispatchers.IO) { f.writeBytes(a.mp3) }
                if (!playing) playFile(f)
            } catch (e: Exception) { toast(ctx(), L("No se pudo probar la voz: ", "Voice test failed: ") + e.message) }
        }
    }

    /** Frase de prueba. plain = tono y velocidad normales, para oír la voz tal como es (▶ de la lista). */
    fun preview(text: String, plain: Boolean = false) {
        val rate = if (plain) 1f else Prefs.ttsRate
        val pitch = if (plain) 0 else Prefs.ttsPitch
        scope.launch {
            try {
                if (Prefs.ttsEngine == "piper" && Piper.installed(Prefs.piperVoice)) {
                    val a = Piper.synth(Prefs.piperVoice, text, rate)
                    val f = File(ctx().cacheDir, "voz_prueba.wav"); withContext(Dispatchers.IO) { f.writeBytes(a.wav) }
                    if (!playing) playFile(f, 1f + pitch / 100f, Prefs.ttsVolume / 100f)
                } else if (Prefs.ttsEngine == "edge") {
                    val a = EdgeTts.synth(text, Prefs.ttsVoice, Prefs.ttsRate, Prefs.ttsPitch, Prefs.ttsVolume, words = false)
                    val f = File(ctx().cacheDir, "voz_prueba.mp3"); withContext(Dispatchers.IO) { f.writeBytes(a.mp3) }
                    if (!playing) playFile(f)
                } else {
                    val t = ensureTts()
                    t.setLanguage(Locale.forLanguageTag(Prefs.ttsVoice.substringBefore('-')))
                    t.setSpeechRate(Prefs.ttsRate); t.setPitch((1f + Prefs.ttsPitch / 100f).coerceIn(0.5f, 1.5f))
                    t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "prueba")
                }
            } catch (e: Exception) { toast(ctx(), L("No se pudo probar la voz: ", "Voice test failed: ") + e.message) }
        }
    }

    // ── Foco de audio ──

    private var focus: AudioFocusRequest? = null

    private fun requestFocus() {
        if (focus != null) return
        val am = ctx().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { change ->
                scope.launch {
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS -> if (playing) pause() else { resumeOnGain = false; abandonFocus() }
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing) { halt(); resumeOnGain = true }
                        AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) { resumeOnGain = false; if (active && !playing) resume() }
                    }
                }
            }.build()
        am.requestAudioFocus(req)
        focus = req
    }

    private fun abandonFocus() {
        focus?.let { (ctx().getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(it) }
        focus = null
    }
}

/** Servicio en primer plano con controles en la notificación y en la pantalla de bloqueo. */
class SpeechService : Service() {
    companion object {
        private const val CH = "lectura_voz"
        private const val ID = 81
        const val ACT_TOGGLE = "sk.toggle"
        const val ACT_NEXT = "sk.next"
        const val ACT_PREV = "sk.prev"
        const val ACT_STOP = "sk.stop"
        @Volatile private var instance: SpeechService? = null

        fun start(c: Context) {
            if (instance == null) try { ContextCompat.startForegroundService(c, Intent(c, SpeechService::class.java)) } catch (e: Exception) { ErrorLog.record("SpeechService", e) }
            else update()
        }
        fun update() { instance?.refresh(); ReadingWidget.refresh() }
        /** Ya se mostró en primer plano. Antes de eso no se puede detener: Android cerraría la app. */
        @Volatile private var shown = false
        fun stop(c: Context) { if (shown) try { c.stopService(Intent(c, SpeechService::class.java)) } catch (_: Exception) { } }
    }

    private lateinit var session: MediaSessionCompat
    private val art by lazy { try { BitmapFactory.decodeResource(resources, R.drawable.ic_launcher_art) } catch (e: Exception) { null } }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Al desconectar los audífonos se pausa, para que no siga por el altavoz. */
    private val noisy = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && Speech.playing) Speech.pause() }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        try { ContextCompat.registerReceiver(this, noisy, android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED) }
        catch (e: Exception) { ErrorLog.note("Audífonos", e.message ?: "") }
        session = MediaSessionCompat(this, "Shorekeeper").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = Speech.resume()
                override fun onPause() = Speech.pause()
                override fun onSkipToNext() = Speech.skip(1)
                override fun onSkipToPrevious() = Speech.skip(-1)
                override fun onStop() = Speech.stop()
            })
            isActive = true
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(NotificationChannel(CH, L("Lectura en voz alta", "Read aloud"), NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_TOGGLE -> Speech.toggle()
            ACT_NEXT -> Speech.skip(1)
            ACT_PREV -> Speech.skip(-1)
            ACT_STOP -> { Speech.stop(); return START_NOT_STICKY }
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(ID, build())
            shown = true
        } catch (e: Exception) { ErrorLog.record("SpeechService.start", e); stopSelf() }
        if (!Speech.active) stopSelf()         // se detuvo mientras el servicio arrancaba
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null; shown = false
        try { unregisterReceiver(noisy) } catch (_: Exception) { }
        session.release()
        super.onDestroy()
    }

    private fun action(act: String, icon: Int, title: String) = NotificationCompat.Action(icon, title,
        PendingIntent.getService(this, act.hashCode(), Intent(this, SpeechService::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE))

    private fun build(): android.app.Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).putExtra("openPlayer", true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val playing = Speech.playing
        session.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, Speech.chapterName)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, Speech.novelTitle)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Shorekeeper")
            .apply { art?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ART, it) } }
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, Speech.units.size.toLong() * 1000L)
            .build())
        session.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_STOP)
            .setState(if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED, Speech.idx * 1000L, if (playing) 1f else 0f)
            .build())
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat_wave)
            .setLargeIcon(art)
            .setContentTitle(Speech.chapterName.ifBlank { "Shorekeeper" })
            .setContentText(Speech.novelTitle)
            .setSubText(Speech.status.ifBlank { null })
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(action(ACT_PREV, R.drawable.ic_n_prev, L("Anterior", "Previous")))
            .addAction(action(ACT_TOGGLE, if (playing) R.drawable.ic_n_pause else R.drawable.ic_n_play, if (playing) L("Pausa", "Pause") else L("Leer", "Play")))
            .addAction(action(ACT_NEXT, R.drawable.ic_n_next, L("Siguiente", "Next")))
            .addAction(action(ACT_STOP, R.drawable.ic_n_stop, L("Detener", "Stop")))
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    fun refresh() {
        try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID, build()) } catch (_: Exception) { }
    }
}
