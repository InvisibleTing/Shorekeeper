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
        val saved = try { JSONArray(Prefs.getString("aiProviders", "[]")) } catch (e: Exception) { JSONArray() }
        val byId = HashMap<String, JSONObject>()
        val order = ArrayList<String>()
        for (i in 0 until saved.length()) saved.optJSONObject(i)?.let { byId[it.optString("id")] = it; order += it.optString("id") }
        PRESETS.forEach { if (it.id !in order) order += it.id }
        for (id in order) {
            val p = PRESETS.firstOrNull { it.id == id } ?: continue
            val o = byId[id]
            providers += if (o == null) p else p.copy(
                key = o.optString("key"), enabled = o.optBoolean("enabled"),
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
        Prefs.setString("aiProviders", arr.toString())
    }

    fun update(p: AiProvider) {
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

    fun ready(): Boolean = Prefs.translator == "ai" && active().isNotEmpty()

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
        lastSwitch = "${p.name}: $why (${e.message?.take(80)})"
        lastSwitchAt = System.currentTimeMillis()
        ErrorLog.note("IA ${p.name}", e.message ?: why)
    }

    /** Traduce un trozo con la primera IA disponible; null si ninguna pudo. */
    private fun translateChunk(chunk: List<String>, tgt: String): List<String>? {
        val user = chunk.mapIndexed { i, s -> "[[${i + 1}]] ${s.replace('\n', ' ')}" }.joinToString("\n")
        for (p in active()) {
            if ((cooldown[p.id] ?: 0L) > System.currentTimeMillis()) continue
            status = L("Traduciendo con ", "Translating with ") + p.name
            try {
                val res = parse(call(p, prompt(tgt), user), chunk.size)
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
                if (r != null) out += r
                else {
                    status = L("Todas las IA en pausa: usando Google / Microsoft", "All AIs paused: using Google / Microsoft")
                    out += classic(c)
                }
            }
            out
        }

    /** Prueba una IA con una frase corta (botón «Probar» en Ajustes). */
    suspend fun test(p: AiProvider): String = withContext(Dispatchers.IO) {
        try {
            val r = parse(call(p, prompt(Prefs.targetLang), "[[1]] The moonlight fell softly on the quiet shore."), 1)
            cooldown.remove(p.id); reason.remove(p.id)
            "✓ " + (r?.firstOrNull() ?: L("respondió, pero en otro formato", "answered in another format"))
        } catch (e: Exception) { "✗ " + (e.message ?: "error") }
    }
}
