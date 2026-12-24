package io.github.invisibleting.shorekeeper

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Palabra dicha por la voz: momento (ms) y texto. */
data class WordMark(val ms: Long, val text: String)

class EdgeAudio(val mp3: ByteArray, val words: List<WordMark>)

data class Voice(val id: String, val locale: String, val gender: String, val name: String)

/**
 * Voces neurales de Microsoft Edge («Leer en voz alta»). Es un servicio público pero no oficial:
 * si deja de responder, Shorekeeper sigue con la voz del teléfono.
 */
object EdgeTts {
    private const val TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val CHROMIUM = "143.0.3650.75"
    private const val GEC_VERSION = "2-$CHROMIUM"
    private const val BASE = "speech.platform.bing.com/consumer/speech/synthesize/readaloud"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
    private val muid = UUID.randomUUID().toString().replace("-", "").uppercase()

    /** Voces de respaldo si no se puede descargar la lista. */
    val FALLBACK = listOf(
        Voice("es-MX-DaliaNeural", "es-MX", "F", "Dalia (México)"), Voice("es-MX-JorgeNeural", "es-MX", "M", "Jorge (México)"),
        Voice("es-US-PalomaNeural", "es-US", "F", "Paloma (EE. UU.)"), Voice("es-US-AlonsoNeural", "es-US", "M", "Alonso (EE. UU.)"),
        Voice("es-ES-ElviraNeural", "es-ES", "F", "Elvira (España)"), Voice("es-ES-AlvaroNeural", "es-ES", "M", "Álvaro (España)"),
        Voice("es-AR-ElenaNeural", "es-AR", "F", "Elena (Argentina)"), Voice("es-CO-SalomeNeural", "es-CO", "F", "Salomé (Colombia)"),
        Voice("es-GT-MartaNeural", "es-GT", "F", "Marta (Guatemala)"), Voice("es-GT-AndresNeural", "es-GT", "M", "Andrés (Guatemala)"),
        Voice("en-US-AriaNeural", "en-US", "F", "Aria (US)"), Voice("en-US-GuyNeural", "en-US", "M", "Guy (US)"),
        Voice("en-US-JennyNeural", "en-US", "F", "Jenny (US)"), Voice("en-GB-SoniaNeural", "en-GB", "F", "Sonia (UK)"),
        Voice("pt-BR-FranciscaNeural", "pt-BR", "F", "Francisca (Brasil)"), Voice("fr-FR-DeniseNeural", "fr-FR", "F", "Denise (France)"),
        Voice("ja-JP-NanamiNeural", "ja-JP", "F", "Nanami (日本)"), Voice("ko-KR-SunHiNeural", "ko-KR", "F", "SunHi (한국)"),
        Voice("zh-CN-XiaoxiaoNeural", "zh-CN", "F", "Xiaoxiao (中国)"), Voice("zh-CN-YunxiNeural", "zh-CN", "M", "Yunxi (中国)"),
    )

    @Volatile var voices: List<Voice> = FALLBACK

    /** Token Sec-MS-GEC v2 (ver EdgeGec.java), con corrección de reloj. */
    private fun gec(): String = EdgeGec.now()

    /** Si el servidor responde 403, ajusta la hora con su fecha (el reloj del teléfono puede ir desfasado). */
    private fun adjustClock(response: Response?): Boolean {
        val date = response?.header("Date") ?: return false
        val server = try {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(date)?.time
        } catch (e: Exception) { null } ?: return false
        EdgeGec.skewSeconds += (server - System.currentTimeMillis()) / 1000.0 - EdgeGec.skewSeconds
        return true
    }

    private fun stamp(): String = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    private fun longName(id: String): String {
        val parts = id.split('-')
        if (parts.size < 3) return id
        return "Microsoft Server Speech Text to Speech Voice (${parts[0]}-${parts[1]}, ${parts.drop(2).joinToString("-")})"
    }

    /** Descarga la lista completa de voces (cientos, en todos los idiomas). */
    suspend fun loadVoices(): List<Voice> = withContext(Dispatchers.IO) {
        val url = "https://$BASE/voices/list?trustedclienttoken=$TOKEN&Sec-MS-GEC=${gec()}&Sec-MS-GEC-Version=$GEC_VERSION"
        val req = Request.Builder().url(url).header("User-Agent", UA)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold").build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("Voces HTTP ${r.code}")
            val arr = JSONArray(r.body!!.string())
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val short = o.optString("ShortName")
                Voice(short, o.optString("Locale"), if (o.optString("Gender") == "Female") "F" else "M",
                    short.substringAfterLast('-').removeSuffix("Neural").removeSuffix("Multilingual") + " (" + o.optString("Locale") + ")")
            }.filter { it.id.isNotBlank() }
            if (list.isNotEmpty()) voices = list
            list
        }
    }

    /**
     * Sintetiza [text] y devuelve el MP3 y las marcas de cada palabra.
     * rate: 1.0 = normal · pitch: −50..50 (Hz) · volume: 0..100.
     */
    suspend fun synth(text: String, voice: String, rate: Float, pitch: Int, volume: Int, words: Boolean = true): EdgeAudio =
        withContext(Dispatchers.IO) {
            synthOnce(text, voice, rate, pitch, volume, words, retry = true)
        }

    private suspend fun synthOnce(text: String, voice: String, rate: Float, pitch: Int, volume: Int, words: Boolean, retry: Boolean): EdgeAudio {
            val url = "wss://$BASE/edge/v1?TrustedClientToken=$TOKEN&Sec-MS-GEC=${gec()}&Sec-MS-GEC-Version=$GEC_VERSION" +
                "&ConnectionId=${UUID.randomUUID().toString().replace("-", "")}"
            val req = Request.Builder().url(url)
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header("User-Agent", UA).header("Pragma", "no-cache").header("Cache-Control", "no-cache")
                .header("Accept-Language", "en-US,en;q=0.9").header("Accept-Encoding", "gzip, deflate, br, zstd")
                .header("Cookie", "muid=$muid;")
                .build()
            val audio = ByteArrayOutputStream()
            val marks = ArrayList<WordMark>()
            val done = CompletableDeferred<Unit>()
            var failResponse: Response? = null
            val ratePct = ((rate - 1f) * 100f).toInt().coerceIn(-50, 200)
            val ws = Http.client.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val ts = stamp()
                    webSocket.send("X-Timestamp:$ts\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                        "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\"," +
                        "\"wordBoundaryEnabled\":\"$words\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n")
                    val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                        "<voice name='${longName(voice)}'><prosody pitch='${if (pitch >= 0) "+" else ""}${pitch}Hz' " +
                        "rate='${if (ratePct >= 0) "+" else ""}$ratePct%' volume='${volume - 100}%'>${esc(text)}</prosody></voice></speak>"
                    webSocket.send("X-RequestId:${UUID.randomUUID().toString().replace("-", "")}\r\nContent-Type:application/ssml+xml\r\n" +
                        "X-Timestamp:${ts}Z\r\nPath:ssml\r\n\r\n$ssml")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val head = text.substringBefore("\r\n\r\n")
                    when {
                        head.contains("Path:turn.end") -> { webSocket.close(1000, null); done.complete(Unit) }
                        head.contains("Path:audio.metadata") -> try {
                            val arr = JSONObject(text.substringAfter("\r\n\r\n")).optJSONArray("Metadata") ?: JSONArray()
                            for (i in 0 until arr.length()) {
                                val m = arr.getJSONObject(i)
                                if (m.optString("Type") != "WordBoundary") continue
                                val d = m.getJSONObject("Data")
                                marks += WordMark(d.optLong("Offset") / 10_000L, d.optJSONObject("text")?.optString("Text").orEmpty())
                            }
                        } catch (_: Exception) { }
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val b = bytes.toByteArray()
                    if (b.size < 2) return
                    val hl = ((b[0].toInt() and 0xff) shl 8) or (b[1].toInt() and 0xff)
                    if (2 + hl > b.size) return
                    val head = String(b, 2, hl, Charsets.UTF_8)
                    if (head.contains("Path:audio")) synchronized(audio) { audio.write(b, 2 + hl, b.size - 2 - hl) }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    failResponse = response
                    done.completeExceptionally(IllegalStateException("Edge: " + (response?.code?.let { "HTTP $it" } ?: t.message)))
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { done.complete(Unit) }
            })
            try { timed(15_000L + text.length * 20L, "Edge: " + L("sin respuesta", "no response")) { done.await() } }
            catch (e: IllegalStateException) {
                // 403: casi siempre es el reloj; se corrige con la hora del servidor y se intenta una vez más.
                if (retry && failResponse?.code == 403 && adjustClock(failResponse)) {
                    ws.cancel()
                    return synthOnce(text, voice, rate, pitch, volume, words, retry = false)
                }
                throw e
            } finally { ws.cancel() }
            val bytes = synchronized(audio) { audio.toByteArray() }
            if (bytes.isEmpty()) error(L("Edge no devolvió audio", "Edge returned no audio"))
            return EdgeAudio(bytes, marks)
    }
}
