package io.github.invisibleting.shorekeeper

import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray

/**
 * Motores: Google (endpoint no oficial, client=gtx), Microsoft, IA o el teléfono (ML Kit, sin internet).
 * ML Kit solo se usa si se elige o si está encendido «Si fallan, usar el traductor del teléfono».
 */
object Translator {
    private const val CHUNK = 5000

    /** Entrada principal. [engine]: google · edge · ai · phone. [phone] = usar ML Kit si los demás fallan. */
    suspend fun translate(paragraphs: List<String>, src: String, tgt: String, engine: String = Prefs.translator, phone: Boolean = Prefs.phoneBackup): List<String> =
        if (engine == "pagina") (if (guessLang(paragraphs.joinToString(" ")) == tgt.substringBefore('-')) paragraphs else PageTranslator.translate(paragraphs, tgt))
        else if (engine == "auto") translateAuto(paragraphs, src, tgt, phone)
        else if (engine == "ai" && AiTranslator.active().isNotEmpty()) AiTranslator.translate(paragraphs, src, tgt) { translateClassic(it, src, tgt, engine, phone) }
        else translateClassic(paragraphs, src, tgt, engine, phone)

    // ── Modo automático: empieza con los traductores web o con la IA y cambia al otro en cuanto uno se traba ──

    /** true = ahora traduce la IA; null = aún no empieza (toma «Empezar con» de Ajustes). Se queda donde funciona. */
    @Volatile private var autoOnAi: Boolean? = null
    @Volatile var autoNote = ""
    @Volatile var autoNoteAt = 0L
    fun resetAuto() { autoOnAi = null }
    /** Para las notificaciones: si el modo automático va con la IA en este momento. */
    fun autoOnWeb() = autoOnAi == false

    private fun autoSwitch(toAi: Boolean, why: String) {
        autoOnAi = toAi
        autoNote = (if (toAi) L("Ahora con IA — ", "Now with AI — ") else L("Ahora con Google / Microsoft — ", "Now with Google / Microsoft — ")) + why
        autoNoteAt = System.currentTimeMillis()
        ErrorLog.note("Traducción automática", autoNote)
    }

    private suspend fun translateAuto(paragraphs: List<String>, src: String, tgt: String, phone: Boolean): List<String> {
        val set = Prefs.autoEngines
        val web = setOf("google", "edge").intersect(set)
        val first = if ("google" in web || web.isEmpty()) "google" else "edge"
        val aiOk = "ai" in set && AiTranslator.active().isNotEmpty()
        if (!aiOk) return translateClassic(paragraphs, src, tgt, first, phone, web.ifEmpty { setOf("google", "edge") })
        if (web.isEmpty()) return AiTranslator.translate(paragraphs, src, tgt) { translateClassic(it, src, tgt, "google", phone) }
        if (autoOnAi == null) autoOnAi = Prefs.autoStart == "ai"
        val out = ArrayList<String>()
        for (c in chunk(paragraphs)) {
            var rest: List<String> = c; var flips = 0
            while (rest.isNotEmpty()) {
                if (flips >= 2) {
                    // Los dos se trabaron en este trozo: se espera a la web con sus reintentos normales (y el teléfono, si está encendido).
                    out += translateClassic(rest, src, tgt, first, phone, web); break
                }
                if (autoOnAi == true) {
                    val got = AiTranslator.translatePrefix(rest, tgt) { translateClassic(it, src, tgt, first, phone, web) }
                    out += got; rest = rest.drop(got.size)
                    if (rest.isNotEmpty()) { autoSwitch(false, L("las IA llegaron a su límite", "the AIs hit their limit")); flips++ }
                } else {
                    try { out += webQuick(rest, src, tgt, first, web); rest = emptyList() }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        if (offline(e)) throw java.io.IOException(L("no hay internet", "no internet connection"), e)
                        autoSwitch(true, L("Google / Microsoft se bloquearon", "Google / Microsoft got blocked")); flips++
                    }
                }
            }
        }
        return out
    }

    /** Un solo intento con los traductores web elegidos; si están en pausa por límite, falla al momento para pasar a la IA. */
    private suspend fun webQuick(chunk: List<String>, src: String, tgt: String, engine: String, allow: Set<String>): List<String> {
        if (cooldownUntil > System.currentTimeMillis()) throw java.io.IOException(L("Google en pausa por límite", "Google paused by rate limit"))
        return googleWithRetry(chunk.joinToString("\n"), src, tgt, engine, allow, attempts = 1).split("\n").filter { it.isNotBlank() }
    }

    private fun offline(e: Throwable) = generateSequence(e) { it.cause }.take(5).any { it is java.net.UnknownHostException }

    private suspend fun onPhone(chunk: List<String>, src: String, tgt: String): List<String> =
        timed(300_000, L("El traductor del teléfono no respondió", "On-device translator didn't respond")) { translateLocal(chunk, src, tgt) }

    suspend fun translateClassic(paragraphs: List<String>, src: String, tgt: String, engine: String = Prefs.translator, phone: Boolean = Prefs.phoneBackup,
                                 allow: Set<String> = setOf("google", "edge")): List<String> {
        if (engine == "phone") return chunk(paragraphs).flatMap { onPhone(it, src, tgt) }
        val out = mutableListOf<String>()
        for (chunk in chunk(paragraphs)) {
            val text = chunk.joinToString("\n")
            val result: List<String> = try {
                googleWithRetry(text, src, tgt, engine, allow).split("\n").filter { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!phone && offline(e)) throw java.io.IOException(L("no hay internet", "no internet connection"), e)
                if (!phone) throw java.io.IOException(L("Google y Microsoft no respondieron: ", "Google and Microsoft didn't answer: ") + (e.message ?: ""), e)
                // Respaldo en el teléfono. Si tampoco puede, se avisa del error: antes se devolvía el
                // original y quedaba guardado como si estuviera traducido.
                lastLocalAt = System.currentTimeMillis()
                try {
                    onPhone(chunk, src, tgt)
                } catch (e2: CancellationException) { throw e2 } catch (e2: Exception) {
                    throw java.io.IOException(L("Ningún traductor respondió: ", "No translator answered: ") + (e.message ?: ""), e2)
                }
            }
            out += result
        }
        return out
    }

    /**
     * Solo Google, sin ML Kit: si falla lanza error para que quien llama lo reintente
     * más tarde (el respaldo palabra por palabra era lo que hacía todo tan lento).
     */
    suspend fun translateStrict(paragraphs: List<String>, src: String, tgt: String): List<String> {
        // Los trozos de un mismo capítulo se piden a la vez (antes uno tras otro).
        return coroutineScope {
            chunk(paragraphs).map { c ->
                async { googleWithRetry(c.joinToString("\n"), src, tgt, "google").split("\n").filter { it.isNotBlank() } }
            }.awaitAll().flatten()
        }
    }

    // ── Traducción en el teléfono (ML Kit): sin límites ni bloqueos; descarga el idioma la primera vez ──
    private val clients = java.util.concurrent.ConcurrentHashMap<String, com.google.mlkit.nl.translate.Translator>()
    private val ready = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun guessLang(sample: String): String {
        var hang = 0; var kana = 0; var han = 0; var cyr = 0; var ara = 0; var thai = 0; var n = 0
        for (c in sample.take(800)) {
            n++
            when (Character.UnicodeScript.of(c.code)) {
                Character.UnicodeScript.HANGUL -> hang++
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana++
                Character.UnicodeScript.HAN -> han++
                Character.UnicodeScript.CYRILLIC -> cyr++
                Character.UnicodeScript.ARABIC -> ara++
                Character.UnicodeScript.THAI -> thai++
                else -> {}
            }
        }
        val th = (n / 6).coerceAtLeast(3)
        return when {
            hang >= th -> "ko"; kana >= 3 -> "ja"; han >= th -> "zh"; cyr >= th -> "ru"
            ara >= th -> "ar"; thai >= th -> "th"; else -> guessLatin(sample)
        }
    }

    /** Idiomas con letras latinas: se reconocen por sus palabras más comunes. Con la duda, inglés. */
    private val COMMON = mapOf(
        "en" to "the and of to was he she his her that with you it is for not had they",
        "es" to "el la los las que y en una con por se su del como pero más está era",
        "pt" to "o os as que e em uma com por não seu ele ela do da mas está era você",
        "fr" to "le les des et une dans est pas que il elle avec pour sur ne ce était vous",
        "it" to "il lo gli che e di una con per non è sono suo era ma della nel questo",
        "de" to "der die das und ist nicht ein eine mit er sie es war auf den zu ich",
        "id" to "yang dan di itu dengan untuk tidak ini dari dia akan pada aku kamu adalah",
        "tr" to "ve bir bu da de için ne o ile çok gibi ama değil sonra daha",
        "vi" to "là và của không có một người đã trong cho được với này hắn cô",
        "pl" to "i w nie się na że jest do to z był jak ale po jego",
    ).mapValues { it.value.split(' ').toSet() }

    private fun guessLatin(sample: String): String {
        val words = sample.take(4000).lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        val scores = COMMON.mapValues { (_, set) -> words.count { it in set } }
        val best = scores.maxByOrNull { it.value } ?: return "en"
        return if (best.value > (scores["en"] ?: 0) && best.value >= 2) best.key else "en"
    }

    suspend fun translateLocal(paragraphs: List<String>, src: String, tgt: String): List<String> {
        val sTag = (if (src == "auto") guessLang(paragraphs.joinToString(" ")) else src).substringBefore('-')
        val tTag = tgt.substringBefore('-')
        if (sTag == tTag) return paragraphs
        val s = TranslateLanguage.fromLanguageTag(sTag) ?: error("Idioma no disponible sin conexión: $sTag")
        val t = TranslateLanguage.fromLanguageTag(tTag) ?: error("Idioma no disponible sin conexión: $tTag")
        val key = "$s>$t"
        val client = clients.getOrPut(key) {
            Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(s).setTargetLanguage(t).build())
        }
        if (key !in ready) {
            client.downloadModelIfNeeded().await()
            ready += key
        }
        return paragraphs.map { p ->
            if (p.isBlank()) p else {
                val r = client.translate(p).await()
                // ML Kit a veces devuelve títulos cortos sin traducir: se reintenta como oración.
                if (r == p && p.length in 8..200 && p.any { it.isLetter() }) {
                    val r2 = runCatching { client.translate(p.trimEnd('.') + ".").await().trimEnd('.') }.getOrDefault(p)
                    if (r2.isNotBlank()) r2 else r
                } else r
            }
        }
    }

    private fun chunk(paragraphs: List<String>): List<List<String>> {
        val chunks = mutableListOf<MutableList<String>>()
        var cur = mutableListOf<String>()
        var size = 0
        for (p in paragraphs) {
            if (size + p.length > CHUNK && cur.isNotEmpty()) {
                chunks += cur; cur = mutableListOf(); size = 0
            }
            cur += p; size += p.length + 1
        }
        if (cur.isNotEmpty()) chunks += cur
        return chunks
    }

    /** Máximo de peticiones a Google al mismo tiempo (sumando todos los capítulos). */
    private val gate = kotlinx.coroutines.sync.Semaphore(3)
    /** Si Google rechaza una petición, todas esperan este momento antes de volver a pedir. */
    @Volatile private var cooldownUntil = 0L
    @Volatile private var backoff = 0L
    @Volatile private var useAlt = false

    /** Microsoft se deja de intentar tras 3 fallos seguidos; esto le da otra oportunidad. */
    fun resetEdge() { edgeFails = 0; edgeError = "" }
    @Volatile var lastError = ""
    /** Para explicar esperas al usuario: reintentos y uso del traductor del teléfono. */
    @Volatile var retries = 0
    @Volatile var lastLocalAt = 0L
    fun waitSeconds(): Int = ((cooldownUntil - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
    @Volatile var edgeError = ""
    @Volatile private var edgeToken: String? = null
    @Volatile private var edgeFails = 0

    private fun msLang(c: String) = when (c) {
        "zh-CN", "zh" -> "zh-Hans"; "zh-TW" -> "zh-Hant"; "iw" -> "he"; "jw" -> "jv"; else -> c
    }

    private suspend fun edge(text: String, src: String, tgt: String): String = withContext(Dispatchers.IO) {
        suspend fun token(force: Boolean): String {
            if (!force) edgeToken?.let { return it }
            Http.client.newCall(Request.Builder().url("https://edge.microsoft.com/translate/auth")
                .header("User-Agent", Http.UA).build()).execute().use {
                if (!it.isSuccessful) error("Edge auth HTTP ${it.code}")
                return it.body!!.string().trim().also { t -> edgeToken = t }
            }
        }
        val u = "https://api-edge.cognitive.microsofttranslator.com/translate".toHttpUrl().newBuilder()
            .addQueryParameter("to", msLang(tgt)).addQueryParameter("api-version", "3.0")
        if (src != "auto") u.addQueryParameter("from", msLang(src))
        val body = org.json.JSONArray().put(org.json.JSONObject().put("Text", text)).toString()
        var tk = try { token(false) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return@withContext bing(text, src, tgt)
        }
        repeat(2) { attempt ->
            val req = Request.Builder().url(u.build()).header("User-Agent", Http.UA)
                .header("Authorization", "Bearer $tk")
                .post(body.toRequestBody("application/json".toMediaType())).build()
            Http.client.newCall(req).execute().use {
                if (it.code == 401 && attempt == 0) { tk = token(true); return@repeat }
                if (!it.isSuccessful) error("Edge HTTP ${it.code}")
                return@withContext JSONArray(it.body!!.string()).getJSONObject(0)
                    .getJSONArray("translations").getJSONObject(0).getString("text")
            }
        }
        error("Edge: sin respuesta")
    }


    // ---- Traductor web de Bing (misma tecnología que Edge; sirve si la autenticación de Edge falla) ----
    @Volatile private var bingKey: Triple<String, String, String>? = null   // key, token, IG
    @Volatile private var bingAt = 0L
    private fun bingParams(force: Boolean): Triple<String, String, String> {
        val c = bingKey
        if (!force && c != null && System.currentTimeMillis() - bingAt < 20 * 60_000L) return c
        val html = Http.client.newCall(Request.Builder().url("https://www.bing.com/translator")
            .header("User-Agent", Http.UA).build()).execute().use {
            if (!it.isSuccessful) error("Bing página HTTP ${it.code}")
            it.body!!.string()
        }
        val ab = Regex("params_AbusePreventionHelper\\s*=\\s*\\[\\s*(\\d+)\\s*,\\s*\"([^\"]+)\"").find(html)
            ?: error("Bing: sin clave")
        val ig = Regex("IG:\\s*\"([0-9A-Fa-f]+)\"").find(html)?.groupValues?.get(1) ?: error("Bing: sin IG")
        return Triple(ab.groupValues[1], ab.groupValues[2], ig).also { bingKey = it; bingAt = System.currentTimeMillis() }
    }
    private fun bingPieces(text: String): List<String> {
        val out = mutableListOf<String>()
        for (line in text.split("\n")) {
            var s = line
            while (s.length > 900) {
                var cut = s.lastIndexOf(' ', 900); if (cut < 300) cut = 900
                out += s.substring(0, cut); s = s.substring(cut).trimStart()
            }
            out += s
        }
        return out
    }
    private fun bing(text: String, src: String, tgt: String): String {
        val pieces = bingPieces(text)
        val res = ArrayList<String>()
        var i = 0
        while (i < pieces.size) {
            // junta líneas hasta ~900 caracteres por petición
            val sb = StringBuilder(pieces[i]); var n = 1
            while (i + n < pieces.size && sb.length + pieces[i + n].length + 1 <= 900) { sb.append('\n').append(pieces[i + n]); n++ }
            val chunk = sb.toString()
            val piece = if (chunk.isBlank()) chunk else bingOne(chunk, src, tgt)
            res += piece
            i += n
        }
        return res.joinToString("\n")
    }
    private fun bingOne(text: String, src: String, tgt: String): String {
        var force = false
        repeat(2) {
            val (key, token, ig) = bingParams(force)
            val url = "https://www.bing.com/ttranslatev3?isVertical=1&IG=$ig&IID=translator.5024.1"
            val body = FormBody.Builder()
                .add("fromLang", if (src == "auto") "auto-detect" else msLang(src))
                .add("text", text).add("to", msLang(tgt))
                .add("token", token).add("key", key).build()
            val req = Request.Builder().url(url).header("User-Agent", Http.UA)
                .header("Referer", "https://www.bing.com/translator").post(body).build()
            val raw = Http.client.newCall(req).execute().use {
                if (it.code == 429) error("Bing HTTP 429")
                if (!it.isSuccessful) error("Bing HTTP ${it.code}")
                it.body!!.string()
            }
            try {
                return JSONArray(raw).getJSONObject(0).getJSONArray("translations").getJSONObject(0).getString("text")
            } catch (e: Exception) {
                // token vencido: se pide uno nuevo y se reintenta una vez
                force = true
            }
        }
        error("Bing: respuesta inválida")
    }

    /** Google y Microsoft se respaldan entre sí: si el elegido falla, se prueba el otro al momento. */
    private suspend fun provide(text: String, src: String, tgt: String, engine: String, allow: Set<String> = setOf("google", "edge")): String {
        if ("google" !in allow) return edge(text, src, tgt).also { edgeFails = 0; edgeError = "" }
        if ("edge" !in allow) return google(text, src, tgt)
        val edgeFirst = engine == "edge"
        var first: Exception? = null
        if (edgeFirst && edgeFails < 3) {
            try { return edge(text, src, tgt).also { edgeFails = 0; edgeError = "" } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { edgeFails++; edgeError = "${e.javaClass.simpleName}: ${e.message}"; first = e }
        }
        try { return google(text, src, tgt) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (first == null) first = e }
        if (!edgeFirst) {
            try { return edge(text, src, tgt).also { edgeFails = 0; edgeError = "" } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { edgeFails++; edgeError = "${e.javaClass.simpleName}: ${e.message}" }
        }
        throw first ?: IllegalStateException("Google y Microsoft fallaron")
    }

    private fun retryable(e: Exception): Boolean {
        val m = e.message ?: return true
        val code = Regex("HTTP (\\d{3})").find(m)?.groupValues?.get(1)?.toIntOrNull() ?: return true
        return code == 429 || code >= 500
    }

    private suspend fun googleWithRetry(text: String, src: String, tgt: String, engine: String, allow: Set<String> = setOf("google", "edge"), attempts: Int = 4): String {
        var last: Exception? = null
        for (attempt in 0 until attempts) {
            try {
                val wait = cooldownUntil - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                return gate.withPermit { provide(text, src, tgt, engine, allow) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                lastError = "${e.javaClass.simpleName}: ${e.message}"
                retries++
                // Un error que no se arregla esperando (405, 400…) no se reintenta: pasa al siguiente respaldo.
                if (!retryable(e)) break
                val pause = 2000L * (attempt + 1)
                if (e.message?.contains("429") == true) {
                    backoff = if (backoff == 0L) 20_000L else minOf(backoff * 2, 120_000L)
                    cooldownUntil = maxOf(cooldownUntil, System.currentTimeMillis() + backoff)
                    useAlt = !useAlt
                } else cooldownUntil = maxOf(cooldownUntil, System.currentTimeMillis() + pause / 2)
                if (attempt == attempts - 1) break
                delay(pause)
            }
        }
        throw last ?: IllegalStateException("Fallo de traducción")
    }

    /** Google dejó de aceptar POST en algunos casos (HTTP 405): entonces se piden trozos cortos por GET. */
    @Volatile private var postBroken = false

    private fun googleRequest(text: String, src: String, tgt: String, useGet: Boolean, alt: Boolean): String {
        val url = (if (alt) "https://translate.google.com/translate_a/single" else "https://translate.googleapis.com/translate_a/single").toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx")
            .addQueryParameter("sl", src)
            .addQueryParameter("tl", tgt)
            .addQueryParameter("dt", "t")
            .apply { if (useGet) addQueryParameter("q", text) }
            .build()
        val req = Request.Builder().url(url)
            .header("User-Agent", Http.UA)
            .apply { if (useGet) get() else post(FormBody.Builder().add("q", text).build()) }
            .build()
        Http.client.newCall(req).execute().use {
            if (!it.isSuccessful) error("Google HTTP ${it.code}")
            val arr = JSONArray(it.body!!.string()).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until arr.length()) sb.append(arr.getJSONArray(i).optString(0, ""))
            return sb.toString()
        }
    }

    private fun shortPieces(text: String, max: Int = 1500): List<String> {
        val out = ArrayList<String>(); val cur = StringBuilder()
        for (line in text.split("\n")) {
            if (cur.isNotEmpty() && cur.length + line.length + 1 > max) { out += cur.toString(); cur.setLength(0) }
            if (line.length > max) { line.chunked(max).forEach { out += it }; continue }
            if (cur.isNotEmpty()) cur.append('\n')
            cur.append(line)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private suspend fun google(text: String, src: String, tgt: String): String =
        withContext(Dispatchers.IO) {
            val r = if (!postBroken && text.length > 1500) {
                try { googleRequest(text, src, tgt, useGet = false, alt = false) }
                catch (e: IllegalStateException) {
                    if (e.message?.contains("405") == true || e.message?.contains("411") == true) {
                        postBroken = true
                        shortPieces(text).joinToString("\n") { googleRequest(it, src, tgt, useGet = true, alt = useAlt) }
                    } else throw e
                }
            } else shortPieces(text).joinToString("\n") { googleRequest(it, src, tgt, useGet = true, alt = useAlt) }
            backoff = 0L
            r
        }
}
