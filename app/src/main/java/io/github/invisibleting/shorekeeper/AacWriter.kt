package io.github.invisibleting.shorekeeper

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Audio PCM de 16 bits leído de un WAV. */
class Pcm(val data: ByteArray, val rate: Int, val channels: Int)

/** Lee un WAV (busca los bloques «fmt » y «data»). Solo PCM de 16 bits. */
fun readWav(bytes: ByteArray): Pcm {
    val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    require(bytes.size > 12 && String(bytes, 0, 4) == "RIFF") { "WAV no válido" }
    var pos = 12
    var rate = 22050; var ch = 1; var bits = 16
    var data: ByteArray? = null
    while (pos + 8 <= bytes.size) {
        val id = String(bytes, pos, 4)
        var size = b.getInt(pos + 4)
        if (size < 0 || pos + 8 + size > bytes.size) size = bytes.size - pos - 8   // algunos motores dejan el tamaño en 0
        when (id) {
            "fmt " -> { ch = b.getShort(pos + 10).toInt(); rate = b.getInt(pos + 12); bits = b.getShort(pos + 22).toInt() }
            "data" -> { data = bytes.copyOfRange(pos + 8, pos + 8 + size); break }
        }
        pos += 8 + size + (size and 1)
    }
    require(bits == 16) { "WAV de $bits bits no soportado" }
    return Pcm(data ?: ByteArray(0), rate, ch.coerceAtLeast(1))
}

/** Codifica PCM a AAC dentro de un archivo .m4a, por partes (sin tener todo el capítulo en memoria). */
class AacWriter(out: File, private val rate: Int, private val channels: Int) {
    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var started = false
    private var samples = 0L

    init {
        val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels)
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        f.setInteger(MediaFormat.KEY_BIT_RATE, 64_000 * channels)
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    fun write(pcm: ByteArray) {
        var off = 0
        while (off < pcm.size) {
            val idx = codec.dequeueInputBuffer(10_000)
            if (idx < 0) { drain(false); continue }
            val buf = codec.getInputBuffer(idx)!!
            buf.clear()
            val n = minOf(buf.remaining(), pcm.size - off) and 0x7FFFFFFE
            buf.put(pcm, off, n)
            val pts = samples * 1_000_000L / rate
            codec.queueInputBuffer(idx, 0, n, pts, 0)
            samples += n / (2 * channels)
            off += n
            drain(false)
        }
    }

    /** Silencio corto entre partes. */
    fun silence(ms: Int) = write(ByteArray((rate * ms / 1000) * 2 * channels))

    fun finish() {
        try {
            var idx = codec.dequeueInputBuffer(10_000)
            while (idx < 0) { drain(false); idx = codec.dequeueInputBuffer(10_000) }
            codec.queueInputBuffer(idx, 0, 0, samples * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
        } finally {
            try { codec.stop() } catch (_: Exception) { }
            codec.release()
            try { if (started) muxer.stop() } catch (_: Exception) { }
            muxer.release()
        }
    }

    private fun drain(eos: Boolean) {
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, 10_000)
            when {
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat); muxer.start(); started = true
                }
                idx >= 0 -> {
                    val out = codec.getOutputBuffer(idx)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && started) {
                        out.position(info.offset); out.limit(info.offset + info.size)
                        muxer.writeSampleData(track, out, info)
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                else -> if (!eos) return      // INFO_TRY_AGAIN_LATER: sin más salida por ahora
            }
        }
    }
}

/** Voz del teléfono escrita a archivo WAV (synthesizeToFile), con su propia instancia. */
class SystemTtsFile(private val ctx: android.content.Context) {
    private var tts: android.speech.tts.TextToSpeech? = null
    private val pending = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CancellableContinuation<Unit>>()
    private var seq = 0

    suspend fun open() {
        val ready = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val t = android.speech.tts.TextToSpeech(ctx) { ready.complete(it == android.speech.tts.TextToSpeech.SUCCESS) }
        t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { id?.let { pending.remove(it)?.let { c -> if (c.isActive) c.resumeWith(Result.success(Unit)) } } }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { fail(id, "TTS") }
            override fun onError(id: String?, code: Int) { fail(id, "TTS $code") }
        })
        tts = t
        val ok = kotlinx.coroutines.withTimeoutOrNull(10_000) { ready.await() } ?: false
        if (!ok) { close(); error(L("La voz del teléfono no está disponible", "Phone voice unavailable")) }
        t.setLanguage(java.util.Locale.forLanguageTag(Prefs.ttsVoice.substringBefore('-').ifBlank { Prefs.targetLang }))
        t.setSpeechRate(Prefs.ttsRate)
        t.setPitch((1f + Prefs.ttsPitch / 100f).coerceIn(0.5f, 1.5f))
    }

    private fun fail(id: String?, msg: String) {
        id?.let { pending.remove(it)?.let { c -> if (c.isActive) c.resumeWith(Result.failure(IllegalStateException(msg))) } }
    }

    /** Devuelve el WAV de [text]. */
    suspend fun synth(text: String, tmp: File): ByteArray {
        val t = tts ?: error("TTS")
        val id = "f${seq++}"
        tmp.delete()
        timed(120_000, L("La voz del teléfono no respondió", "Phone voice didn't respond")) {
            kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                pending[id] = cont
                if (t.synthesizeToFile(text, android.os.Bundle(), tmp, id) != android.speech.tts.TextToSpeech.SUCCESS) {
                    pending.remove(id); cont.resumeWith(Result.failure(IllegalStateException("synthesizeToFile")))
                }
                cont.invokeOnCancellation { pending.remove(id); try { t.stop() } catch (_: Exception) { } }
            }
        }
        return tmp.readBytes()
    }

    fun close() { try { tts?.shutdown() } catch (_: Exception) { }; tts = null }
}
