package io.github.invisibleting.shorekeeper

import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Un servicio de IA configurado por el usuario (su clave se guarda solo en el teléfono). */
data class AiProvider(
    val id: String,
    val name: String,
    val kind: String,          // "gemini" | "openai" (API compatible con OpenAI)
    val baseUrl: String,
    val model: String,
    val key: String = "",
    val enabled: Boolean = false,
    val keyUrl: String = "",
)

/**
 * Traducción con IA en cadena: se prueba cada IA activa en el orden elegido; si una se detiene
 * (límite de uso, clave inválida, sin respuesta), sigue la siguiente. Si todas fallan, continúa
 * el traductor clásico (Google → Microsoft → ML Kit en el teléfono).
 */
object AiTranslator {
    val PRESETS = listOf(
        AiProvider("gemini", "Google Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash",
            keyUrl = "https://aistudio.google.com/apikey"),
        AiProvider("groq", "Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile",
            keyUrl = "https://console.groq.com/keys"),
        AiProvider("openrouter", "OpenRouter", "openai", "https://openrouter.ai/api/v1", "deepseek/deepseek-chat-v3-0324:free",
            keyUrl = "https://openrouter.ai/keys"),
        AiProvider("mistral", "Mistral", "openai", "https://api.mistral.ai/v1", "mistral-small-latest",
            keyUrl = "https://console.mistral.ai/api-keys"),
        AiProvider("deepseek", "DeepSeek", "openai", "https://api.deepseek.com", "deepseek-chat",
            keyUrl = "https://platform.deepseek.com/api_keys"),
        AiProvider("custom", L("Personalizado (compatible con OpenAI)", "Custom (OpenAI-compatible)"), "openai", "https://", ""),
    )

    val providers = mutableStateListOf<AiProvider>()

    private val KEY_PATTERNS = listOf(
        Regex("x-goog-api-key\\s*[:=]\\s*['\"]?([A-Za-z0-9._\\-]{20,})"),
        Regex("Bearer\\s+([A-Za-z0-9._\\-]{20,})"),
        Regex("[?&]key=([A-Za-z0-9._\\-]{20,})"),
        Regex("(AIza[0-9A-Za-z_\\-]{20,}|AQ\\.[0-9A-Za-z_\\-.]{20,}|gsk_[0-9A-Za-z]{20,}|sk-or-v1-[0-9a-f]{20,}|sk-[0-9A-Za-z_\\-]{20,})"),
    )

    /**
     * Saca la clave de lo que se pegó: acepta la clave sola o un ejemplo completo (curl, código…)
     * que la contenga. Quita espacios y saltos de línea.
     */
    fun cleanKey(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        for (r in KEY_PATTERNS) r.find(t)?.let { return it.groupValues[1].trim('\'', '"') }
        return t.split(Regex("\\s+")).firstOrNull { it.length >= 16 }?.trim('\'', '"') ?: t.filterNot { it.isWhitespace() }
    }

    /** Oculta cualquier clave dentro de un texto (para informes y notificaciones). */
    fun mask(text: String): String {
        var out = text
        providers.forEach { if (it.key.length >= 8) out = out.replace(it.key, "•••") }
        for (r in KEY_PATTERNS) out = r.replace(out) { m -> m.value.replace(m.groupValues[1], m.groupValues[1].take(4) + "•••") }
        return out
    }

    /** id → momento hasta el que esa IA descansa (por límite o error). */
    private val cooldown = ConcurrentHashMap<String, Long>()
    private val reason = ConcurrentHashMap<String, String>()

    /** Texto para las notificaciones: con qué IA se traduce y qué ha pasado. */
    @Volatile var status = ""
    @Volatile var lastSwitch = ""
    @Volatile var lastSwitchAt = 0L

    private val http by lazy {
        Http.client.newBuilder().callTimeout(150, TimeUnit.SECONDS).readTimeout(150, TimeUnit.SECONDS).build()
    }

    fun load() {
        providers.clear()
        val saved = try { JSONArray(Secrets.get("aiProviders", "[]")) } catch (e: Exception) { JSONArray() }
        val byId = HashMap<String, JSONObject>()
        val order = ArrayList<String>()
        for (i in 0 until saved.length()) saved.optJSONObject(i)?.let { byId[it.optString("id")] = it; order += it.optString("id") }
        PRESETS.forEach { if (it.id !in order) order += it.id }
        for (id in order) {
            val p = PRESETS.firstOrNull { it.id == id } ?: continue
            val o = byId[id]
            providers += if (o == null) p else p.copy(
                key = cleanKey(o.optString("key")), enabled = o.optBoolean("enabled"),
                model = o.optString("model").ifBlank { p.model },
                baseUrl = if (id == "custom") o.optString("baseUrl").ifBlank { p.baseUrl } else p.baseUrl,
            )
        }
    }

    fun save() {
        val arr = JSONArray()
        providers.forEach {
            arr.put(JSONObject().put("id", it.id).put("key", it.key).put("enabled", it.enabled).put("model", it.model).put("baseUrl", it.baseUrl))
        }
        Secrets.set("aiProviders", arr.toString())
    }

    fun update(p0: AiProvider) {
        val p = p0.copy(key = cleanKey(p0.key))
        val i = providers.indexOfFirst { it.id == p.id }
        if (i >= 0) providers[i] = p
        cooldown.remove(p.id); reason.remove(p.id)
        save()
    }

    fun move(id: String, delta: Int) {
        val i = providers.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in providers.indices) return
        val p = providers.removeAt(i); providers.add(j, p)
        save()
    }

    fun active(): List<AiProvider> = providers.filter { it.enabled && it.key.isNotBlank() && it.model.isNotBlank() }

    fun ready(): Boolean = (Prefs.translator == "ai" || (Prefs.translator == "auto" && "ai" in Prefs.autoEngines)) && active().isNotEmpty()

    /** Estado de cada IA para mostrar en Ajustes. */
    fun stateOf(id: String): String {
        val until = cooldown[id] ?: 0L
        val left = (until - System.currentTimeMillis()) / 1000
        return if (left > 0) (reason[id] ?: L("En pausa", "Paused")) + L(" · vuelve en ", " · back in ") + fmtTime(left * 1000) else ""
    }

    private fun langLabel(code: String) = when (code) {
        "es" -> "Spanish (neutral Latin American Spanish)"; "en" -> "English"; "pt" -> "Brazilian Portuguese"; "fr" -> "French"
        "it" -> "Italian"; "de" -> "German"; "ja" -> "Japanese"; "ko" -> "Korean"; "zh" -> "Simplified Chinese"; "ru" -> "Russian"
        "id" -> "Indonesian"; "vi" -> "Vietnamese"; else -> code
    }

    private fun prompt(tgt: String) = """You are a professional literary translator of web novels.
Translate the user's text into ${langLabel(tgt)}. Keep the tone, names and honorifics consistent; translate idioms naturally.
The text is split into numbered paragraphs, each starting with a marker like [[1]].
Return EVERY paragraph with its same marker, in the same order, one per line. Output only the translation: no notes, no explanations."""

    private class AiError(val code: Int, msg: String) : Exception(msg)

    private fun call(p: AiProvider, system: String, user: String): String {
        val json = "application/json".toMediaType()
        val req = if (p.kind == "gemini") {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
                .put("generationConfig", JSONObject().put("temperature", 0.3))
            Request.Builder().url("${p.baseUrl.trimEnd('/')}/models/${p.model}:generateContent")
                .header("x-goog-api-key", p.key).post(body.toString().toRequestBody(json)).build()
        } else {
            val body = JSONObject().put("model", p.model).put("temperature", 0.3)
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", user)))
            Request.Builder().url("${p.baseUrl.trimEnd('/')}/chat/completions")
                .header("Authorization", "Bearer ${p.key}")
                .header("HTTP-Referer", "https://github.com/${Updater.REPO}").header("X-Title", "Shorekeeper")
                .post(body.toString().toRequestBody(json)).build()
        }
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (e: Exception) { null }
                throw AiError(r.code, "HTTP ${r.code}" + (msg?.let { ": " + it.take(120) } ?: ""))
            }
            val o = JSONObject(text)
            val out = if (p.kind == "gemini") {
                val parts = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                (0 until (parts?.length() ?: 0)).joinToString("") { parts!!.optJSONObject(it)?.optString("text").orEmpty() }
            } else {
                o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
            }
            if (out.isBlank()) throw AiError(0, L("respuesta vacía", "empty answer"))
            return out
        }
    }

    /** Lista los modelos que la clave puede usar. */
    fun listModels(p: AiProvider): List<String> {
        val req = if (p.kind == "gemini")
            Request.Builder().url("${p.baseUrl.trimEnd('/')}/models?pageSize=200").header("x-goog-api-key", p.key).build()
        else Request.Builder().url("${p.baseUrl.trimEnd('/')}/models").header("Authorization", "Bearer ${p.key}").build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw AiError(r.code, "HTTP ${r.code}")
            val o = JSONObject(text)
            val out = ArrayList<String>()
            if (p.kind == "gemini") {
                val arr = o.optJSONArray("models") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                    if (methods.contains("generateContent")) out += m.optString("name").removePrefix("models/")
                }
            } else {
                val arr = o.optJSONArray("data") ?: JSONArray()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }?.let { out += it }
            }
            return out.filterNot { id -> BAD.any { id.contains(it, true) } }
        }
    }

    private val BAD = listOf("embed", "whisper", "tts", "audio", "image", "vision", "guard", "moderation", "transcribe", "realtime", "search", "aqa", "veo", "imagen", "learnlm", "robotics", "computer-use", "live")

    /** Elige el mejor modelo de la lista para traducir (rápido, bueno y gratuito si se puede). */
    fun bestModel(p: AiProvider, models: List<String>): String? {
        if (models.isEmpty()) return null
        val prefs = when (p.id) {
            "gemini" -> listOf("flash", "pro")
            "groq" -> listOf("llama-3.3-70b", "llama-4-maverick", "gpt-oss-120b", "kimi", "qwen", "llama-4-scout", "70b", "llama")
            "openrouter" -> listOf("deepseek-chat", "deepseek-v3", "gemini", "llama-3.3-70b", "qwen", "llama")
            "mistral" -> listOf("mistral-small-latest", "mistral-medium-latest", "mistral-large-latest", "small")
            "deepseek" -> listOf("deepseek-chat")
            else -> listOf("chat", "instruct")
        }
        fun score(id: String): Int {
            var sc = 0
            prefs.forEachIndexed { i, k -> if (id.contains(k, true)) sc = maxOf(sc, 100 - i * 10) }
            if (p.id == "openrouter" && id.endsWith(":free")) sc += 50
            if (id.contains("lite", true) || id.contains("preview", true) || id.contains("exp", true)) sc -= 15
            if (id.contains("thinking", true) || id.contains("reason", true) || id.contains("r1", true)) sc -= 30
            Regex("(\\d+)\\.(\\d+)").find(id)?.let { sc += (it.groupValues[1].toIntOrNull() ?: 0) * 2 }   // versiones más nuevas
            return sc
        }
        return models.maxByOrNull { score(it) }
    }

    /** Si el modelo ya no existe, busca otro y lo guarda. Devuelve el proveedor actualizado o null. */
    private fun repairModel(p: AiProvider): AiProvider? = try {
        val m = bestModel(p, listModels(p))
        if (m != null && m != p.model) {
            val np = p.copy(model = m)
            val i = providers.indexOfFirst { it.id == p.id }
            if (i >= 0) providers[i] = np
            save()
            lastSwitch = L("${p.name}: el modelo «${p.model}» ya no existe; cambiado a «$m»", "${p.name}: model \"${p.model}\" is gone; switched to \"$m\"")
            lastSwitchAt = System.currentTimeMillis()
            np
        } else null
    } catch (e: Exception) { null }

    private val MARK = Regex("^\\s*\\[\\[(\\d+)]]\\s?")

    /** Devuelve los párrafos traducidos en el mismo orden, o null si la respuesta no cuadra. */
    private fun parse(answer: String, count: Int): List<String>? {
        val out = arrayOfNulls<StringBuilder>(count)
        var cur = -1
        for (line in answer.replace("\r", "").lines()) {
            val m = MARK.find(line)
            if (m != null) {
                cur = (m.groupValues[1].toIntOrNull() ?: 0) - 1
                if (cur in 0 until count) out[cur] = StringBuilder(line.substring(m.range.last + 1).trim())
            } else if (cur in 0 until count && line.isNotBlank()) out[cur]?.append(' ')?.append(line.trim())
        }
        val res = out.map { it?.toString()?.trim().orEmpty() }
        val missing = res.count { it.isBlank() }
        return if (missing == 0 || (count > 4 && missing <= count / 10)) res else null
    }

    private fun chunks(paragraphs: List<String>): List<List<String>> {
        val out = ArrayList<List<String>>()
        var cur = ArrayList<String>(); var size = 0
        for (p in paragraphs) {
            if (cur.isNotEmpty() && (size + p.length > 4000 || cur.size >= 60)) { out += cur; cur = ArrayList(); size = 0 }
            cur += p; size += p.length
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    private fun pause(p: AiProvider, e: Exception) {
        val code = (e as? AiError)?.code ?: -1
        val (ms, why) = when {
            code == 429 -> 65_000L to L("Límite de uso alcanzado", "Usage limit reached")
            code == 401 || code == 403 -> 30 * 60_000L to L("Clave inválida o sin permiso", "Invalid key or no access")
            code == 400 || code == 404 -> 10 * 60_000L to L("Modelo o petición no válidos", "Invalid model or request")
            code == 402 -> 60 * 60_000L to L("Sin saldo", "No credit")
            code >= 500 -> 30_000L to L("El servicio falló", "Service error")
            code == 0 -> 0L to L("Respuesta incompleta", "Incomplete answer")
            else -> 20_000L to L("Sin respuesta", "No response")
        }
        if (ms > 0) cooldown[p.id] = System.currentTimeMillis() + ms
        reason[p.id] = why
        lastSwitch = mask("${p.name}: $why (${e.message?.lineSequence()?.firstOrNull()?.take(80)})")
        lastSwitchAt = System.currentTimeMillis()
        ErrorLog.note("IA ${p.name}", mask((e.message ?: why).lineSequence().first().take(200)))
    }

    /** Traduce un trozo con la primera IA disponible; null si ninguna pudo. */
    private fun translateChunk(chunk: List<String>, tgt: String): List<String>? {
        val user = chunk.mapIndexed { i, s -> "[[${i + 1}]] ${s.replace('\n', ' ')}" }.joinToString("\n")
        for (p0 in active()) {
            if ((cooldown[p0.id] ?: 0L) > System.currentTimeMillis()) continue
            var p = p0
            status = L("Traduciendo con ", "Translating with ") + p.name + " (" + p.model + ")"
            try {
                val res = try { parse(call(p, prompt(tgt), user), chunk.size) } catch (e: AiError) {
                    // Modelo retirado o inexistente: se busca uno nuevo y se reintenta una vez.
                    if (e.code == 404 || (e.code == 400 && (e.message ?: "").contains("model", true))) {
                        p = repairModel(p) ?: throw e
                        status = L("Traduciendo con ", "Translating with ") + p.name + " (" + p.model + ")"
                        parse(call(p, prompt(tgt), user), chunk.size)
                    } else throw e
                }
                if (res != null) return res
                pause(p, AiError(0, L("no devolvió todos los párrafos", "didn't return every paragraph")))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { pause(p, e) }
        }
        return null
    }

    /**
     * Traduce con IA; lo que ninguna IA pueda hacer se traduce con el método clásico.
     * Así una traducción nunca se queda a medias.
     */
    suspend fun translate(paragraphs: List<String>, src: String, tgt: String, classic: suspend (List<String>) -> List<String>): List<String> =
        withContext(Dispatchers.IO) {
            val out = ArrayList<String>()
            for (c in chunks(paragraphs)) {
                val r = translateChunk(c, tgt)
                if (r != null) out += r.mapIndexed { i, t ->
                    // La IA se saltó un párrafo: se traduce aparte para no perder texto.
                    if (t.isNotBlank() || c[i].isBlank()) t
                    else try { classic(listOf(c[i])).joinToString(" ").ifBlank { c[i] } }
                        catch (e: CancellationException) { throw e } catch (e: Exception) { c[i] }
                }
                else {
                    status = L("Todas las IA en pausa: usando Google / Microsoft", "All AIs paused: using Google / Microsoft")
                    out += classic(c)
                }
            }
            out
        }

    /**
     * Para el modo automático: traduce con IA desde el principio y se detiene en cuanto todas las IA
     * están en pausa. Devuelve solo lo que alcanzó a traducir (puede ser menos que [paragraphs]).
     */
    suspend fun translatePrefix(paragraphs: List<String>, tgt: String, classic: suspend (List<String>) -> List<String>): List<String> =
        withContext(Dispatchers.IO) {
            val out = ArrayList<String>()
            for (c in chunks(paragraphs)) {
                val r = translateChunk(c, tgt) ?: break
                out += r.mapIndexed { i, t ->
                    if (t.isNotBlank() || c[i].isBlank()) t
                    else try { classic(listOf(c[i])).joinToString(" ").ifBlank { c[i] } }
                        catch (e: CancellationException) { throw e } catch (e: Exception) { c[i] }
                }
            }
            out
        }

    /** Prueba una IA con una frase corta (botón «Probar» en Ajustes). */
    /** Devuelve (resultado, modelo que funcionó). Si el modelo no existe, elige otro automáticamente. */
    suspend fun test(p0: AiProvider): Pair<String, String> = withContext(Dispatchers.IO) {
        val p = p0.copy(key = cleanKey(p0.key))
        val sample = "[[1]] The moonlight fell softly on the quiet shore."
        try {
            val r = parse(call(p, prompt(Prefs.targetLang), sample), 1)
            cooldown.remove(p.id); reason.remove(p.id)
            ("✓ " + (r?.firstOrNull() ?: L("respondió, pero en otro formato", "answered in another format"))) to p.model
        } catch (e: AiError) {
            if (e.code == 404 || e.code == 400) {
                val m = try { bestModel(p, listModels(p)) } catch (e2: Exception) { null }
                if (m != null && m != p.model) {
                    try {
                        val r = parse(call(p.copy(model = m), prompt(Prefs.targetLang), sample), 1)
                        return@withContext ("✓ " + L("Modelo cambiado a «$m»: ", "Model changed to \"$m\": ") + (r?.firstOrNull() ?: "")) to m
                    } catch (e3: Exception) { return@withContext ("✗ " + mask(e3.message ?: "error")) to p.model }
                }
            }
            ("✗ " + mask(e.message ?: "error")) to p.model
        } catch (e: Exception) { ("✗ " + mask(e.message ?: "error")) to p.model }
    }
}
