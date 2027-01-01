package io.github.invisibleting.shorekeeper

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Plugin disponible en un repositorio (formato plugins.min.json de LNReader). */
data class PluginInfo(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    val url: String,
    val iconUrl: String,
)

private fun PluginInfo.toJson() = JSONObject().put("id", id).put("name", name).put("site", site).put("lang", lang)
    .put("version", version).put("url", url).put("iconUrl", iconUrl)

private fun pluginFromJson(o: JSONObject) = PluginInfo(
    o.getString("id"), o.optString("name", o.getString("id")), o.optString("site"), o.optString("lang", "multi"),
    o.optString("version", "0"), o.optString("url"), o.optString("iconUrl"),
)

/** Compara versiones «1.2.10» > «1.2.9». */
fun newerVersion(a: String, b: String): Boolean {
    val x = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    val y = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

/** Instalación de plugins y repositorios. */
object Plugins {
    private lateinit var dir: File
    private lateinit var metaFile: File
    val installed = mutableStateListOf<PluginInfo>()
    val available = mutableStateListOf<PluginInfo>()
    var repoError by mutableStateOf("")
    private val sources = ConcurrentHashMap<String, PluginSource>()

    fun init(c: Context) {
        dir = File(c.filesDir, "plugins").apply { mkdirs() }
        metaFile = File(dir, "installed.json")
        try {
            if (metaFile.exists()) {
                val arr = JSONArray(metaFile.readText())
                for (i in 0 until arr.length()) installed += pluginFromJson(arr.getJSONObject(i))
            }
        } catch (e: Exception) { ErrorLog.record("plugins.load", e) }
    }

    private fun saveMeta() {
        val arr = JSONArray(); installed.forEach { arr.put(it.toJson()) }
        metaFile.writeText(arr.toString())
    }

    fun code(id: String): String? = File(dir, "$id.js").takeIf { it.exists() }?.readText()

    fun source(id: String): PluginSource? {
        val info = installed.firstOrNull { it.id == id } ?: return null
        return sources.getOrPut(id) { PluginSource(info) }
    }

    /** Descarga la lista de todos los repositorios configurados. */
    suspend fun refreshRepos(): Int = withContext(Dispatchers.IO) {
        val all = LinkedHashMap<String, PluginInfo>()
        val errors = ArrayList<String>()
        for (repo in Prefs.repos.split('\n').map { it.trim() }.filter { it.startsWith("http") }) {
            try {
                val arr = JSONArray(Http.get(repo))
                for (i in 0 until arr.length()) {
                    val p = pluginFromJson(arr.getJSONObject(i))
                    val old = all[p.id]
                    if (old == null || newerVersion(p.version, old.version)) all[p.id] = p
                }
            } catch (e: Exception) {
                errors += "$repo → ${e.message}"
                ErrorLog.record("repo $repo", e)
            }
        }
        withContext(Dispatchers.Main) {
            available.clear(); available.addAll(all.values.sortedWith(compareBy({ it.lang }, { it.name.lowercase() })))
            repoError = errors.joinToString("\n")
        }
        all.size
    }

    fun hasUpdate(p: PluginInfo): Boolean {
        val a = available.firstOrNull { it.id == p.id } ?: return false
        return newerVersion(a.version, p.version)
    }

    suspend fun install(p: PluginInfo) = withContext(Dispatchers.IO) {
        val code = Http.get(p.url)
        require(code.contains("exports")) { L("El archivo descargado no parece un plugin", "Downloaded file is not a plugin") }
        File(dir, "${p.id}.js").writeText(code)
        withContext(Dispatchers.Main) {
            installed.removeAll { it.id == p.id }
            installed += p
            saveMeta()
        }
        sources.remove(p.id)
        PluginEngine.reset(p.id)
    }

    fun uninstall(id: String) {
        File(dir, "$id.js").delete()
        installed.removeAll { it.id == id }
        sources.remove(id)
        saveMeta()
        PluginEngine.reset(id)
        PluginStore.clear("$id")
    }

    /** Instala todas las actualizaciones disponibles. */
    suspend fun updateAll(): Int {
        var n = 0
        for (p in installed.toList()) {
            val a = available.firstOrNull { it.id == p.id } ?: continue
            if (newerVersion(a.version, p.version)) { try { install(a); n++ } catch (e: Exception) { ErrorLog.record("update ${p.id}", e) } }
        }
        return n
    }
}

/** Almacenamiento clave-valor de los plugins (@libs/storage). */
object PluginStore {
    private val sp by lazy { App.ctx.getSharedPreferences("plugin_store", Context.MODE_PRIVATE) }
    fun get(k: String): String? = sp.getString(k, null)
    fun set(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun delete(k: String) = sp.edit().remove(k).apply()
    fun keys(prefix: String): List<String> = sp.all.keys.filter { it.startsWith(prefix) }
    fun clear(prefix: String) { val e = sp.edit(); keys(prefix).forEach { e.remove(it) }; e.apply() }
}

/**
 * Ejecuta el código de los plugins en un WebView oculto. Las bibliotecas (cheerio, dayjs…)
 * vienen empaquetadas en assets/runtime/libs.js.
 */
@SuppressLint("SetJavaScriptEnabled")
object PluginEngine {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    @Volatile private var ready = CompletableDeferred<String>()
    private val calls = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val seq = AtomicInteger()
    @Volatile var status = "sin iniciar"; private set

    private fun ensure() {
        if (web != null) return
        main.post {
            if (web != null) return@post
            try {
                val w = WebView(App.ctx)
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                w.settings.allowFileAccess = true
                w.webViewClient = object : WebViewClient() {
                    // Si el motor web de Android falla, se cierra solo él y no la app; la próxima llamada lo arranca de nuevo.
                    override fun onRenderProcessGone(view: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
                        ErrorLog.note("Motor de plugins", "El motor web se cerró; se reinicia")
                        restart(L("El motor de plugins se reinició; vuelve a intentarlo", "Plugin engine restarted; try again"))
                        return true
                    }
                }
                w.addJavascriptInterface(Bridge(), "SKBridge")
                w.loadUrl("file:///android_asset/runtime/index.html")
                web = w
                status = "cargando"
            } catch (e: Throwable) {
                status = "error: ${e.message}"
                ErrorLog.record("PluginEngine.ensure", e)
                ready.complete("error")
            }
        }
    }

    /** Descarta el WebView actual (hilo principal). Lo pendiente termina con error en vez de quedarse esperando. */
    private fun restart(why: String) {
        val old = web
        web = null; ready = CompletableDeferred(); status = "reiniciado"
        try { old?.destroy() } catch (_: Exception) { }
        calls.values.toList().forEach { it.completeExceptionally(IOException(why)) }
        calls.clear()
    }

    fun reset(id: String?) {
        main.post { web?.evaluateJavascript("window.SK_reset && SK_reset(${JSONObject.quote(id ?: "")})", null) }
    }

    private fun js(s: String) = main.post { web?.evaluateJavascript(s, null) }

    /** Llama a un método del plugin y devuelve el valor como JSON. */
    suspend fun call(pluginId: String, method: String, vararg args: Any?): Any? {
        ensure()
        val r = timed(20_000, L("El motor de plugins no arrancó", "Plugin engine didn't start")) { ready.await() }
        if (r == "error") main.post { restart("") }
        if (r != "ok") error(
            if (r == "nolibs") L("Esta versión no incluye el motor de plugins", "This build lacks the plugin engine")
            else L("No se pudo iniciar el motor de plugins", "Could not start the plugin engine")
        )
        val id = "c" + seq.incrementAndGet()
        val d = CompletableDeferred<String>()
        calls[id] = d
        val argsJson = JSONArray().apply { args.forEach { put(it ?: JSONObject.NULL) } }.toString()
        js("SK_call(${JSONObject.quote(id)}, ${JSONObject.quote(pluginId)}, ${JSONObject.quote(method)}, ${JSONObject.quote(argsJson)})")
        val raw = try { timed(90_000, L("El sitio tardó demasiado en responder", "The site took too long to answer")) { d.await() } } finally { calls.remove(id) }
        val o = JSONObject(raw)
        if (!o.optBoolean("ok")) {
            val msg = o.optString("error")
            ErrorLog.note("plugin $pluginId.$method", msg + "\n" + o.optString("stack").take(1500))
            error(msg)
        }
        return o.opt("value")
    }

    private class Bridge {
        @JavascriptInterface fun ready(state: String) {
            status = if (state == "ok") "listo" else "sin bibliotecas"
            ready.complete(state)
        }

        @JavascriptInterface fun result(id: String, json: String) { calls[id]?.complete(json) }

        @JavascriptInterface fun userAgent(): String = Http.UA

        @JavascriptInterface fun pluginCode(id: String): String = Plugins.code(id).orEmpty()

        @JavascriptInterface fun storageGet(k: String): String = PluginStore.get(k).orEmpty()
        @JavascriptInterface fun storageSet(k: String, v: String) = PluginStore.set(k, v)
        @JavascriptInterface fun storageDelete(k: String) = PluginStore.delete(k)
        @JavascriptInterface fun storageKeys(prefix: String): String = JSONArray(PluginStore.keys(prefix)).toString()

        @JavascriptInterface
        fun fetch(id: String, url: String, method: String, headersJson: String, bodyB64: String) {
            try {
                val h = JSONObject(headersJson)
                val b = Request.Builder().url(url)
                var contentType: String? = null
                for (k in h.keys()) {
                    val v = h.getString(k)
                    if (k.equals("content-type", true)) contentType = v
                    if (k.equals("accept-encoding", true) || k.equals("connection", true) || k.equals("content-length", true)) continue
                    b.header(k, v)
                }
                val body = if (bodyB64.isNotEmpty()) Base64.decode(bodyB64, Base64.NO_WRAP)
                    .toRequestBody(contentType?.toMediaTypeOrNull()) else null
                val m = method.uppercase()
                b.method(m, if (m == "GET" || m == "HEAD") null else (body ?: ByteArray(0).toRequestBody(null)))
                Http.client.newCall(b.build()).enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        js("SK_fetchFail(${JSONObject.quote(id)}, ${JSONObject.quote(e.message ?: "error")})")
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { r ->
                            val bytes = try { r.body?.bytes() ?: ByteArray(0) } catch (e: Exception) { ByteArray(0) }
                            val hs = JSONObject()
                            for (name in r.headers.names()) hs.put(name, r.headers(name).joinToString(", "))
                            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                            js("SK_fetchDone(${JSONObject.quote(id)}, ${r.code}, ${JSONObject.quote(r.request.url.toString())}, " +
                                "${JSONObject.quote(hs.toString())}, \"$b64\")")
                        }
                    }
                })
            } catch (e: Exception) {
                js("SK_fetchFail(${JSONObject.quote(id)}, ${JSONObject.quote(e.message ?: "error")})")
            }
        }
    }
}

/** Fuente respaldada por un plugin de LNReader. */
class PluginSource(val info: PluginInfo) : NovelSource {
    override val id = "plugin:" + info.id
    override val name = info.name
    override val lang = info.lang
    override val site = info.site
    override val kind = "plugin"
    override val iconUrl = info.iconUrl
    override val canSearch = true
    override val canBrowse = true

    private fun items(v: Any?): List<NovelItem> {
        val arr = v as? JSONArray ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val path = o.optString("path")
            if (path.isBlank()) null else NovelItem(id, path, o.optString("name"), o.optString("cover").ifBlank { null })
        }
    }

    override suspend fun browse(page: Int, latest: Boolean) = items(PluginEngine.call(info.id, "popularNovels", page, latest))

    override suspend fun search(query: String, page: Int) = items(PluginEngine.call(info.id, "searchNovels", query, page))

    private fun chapters(o: JSONObject?): List<ChapterRef> {
        val arr = o?.optJSONArray("chapters") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            val p = c.optString("path")
            if (p.isBlank()) null else ChapterRef(c.optString("name").ifBlank { "#${i + 1}" }, p, c.optString("releaseTime"))
        }
    }

    override suspend fun details(path: String, progress: (String) -> Unit): NovelDetails {
        val o = PluginEngine.call(info.id, "parseNovel", path) as? JSONObject ?: error(L("El plugin no devolvió la novela", "Plugin returned nothing"))
        var list = chapters(o)
        var partial = false
        val pages = o.optInt("totalPages", 0)
        if (pages > 1) {
            val all = ArrayList<ChapterRef>()
            for (p in 1..minOf(pages, 300)) {
                progress(L("Leyendo capítulos: página $p de $pages", "Reading chapters: page $p of $pages"))
                for (attempt in 1..2) try {
                    all += chapters(PluginEngine.call(info.id, "parsePage", path, p) as? JSONObject); break
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    if (attempt == 1) { kotlinx.coroutines.delay(1500); continue }
                    if (p == 1) all += list else partial = true
                }
            }
            if (all.isNotEmpty()) list = all.distinctBy { it.path }
        }
        val genres = o.optString("genres")
        return NovelDetails(
            title = o.optString("name").ifBlank { "Novela" },
            author = o.optString("author"),
            cover = o.optString("cover").ifBlank { null },
            summary = o.optString("summary"),
            genres = genres,
            status = o.optString("status"),
            chapters = list,
            partial = partial,
        )
    }

    override suspend fun chapter(path: String): List<String> {
        val html = PluginEngine.call(info.id, "parseChapter", path) as? String ?: ""
        val paras = withContext(Dispatchers.Default) { htmlToParagraphs(html, site) }
        if (paras.isEmpty()) error(L("Capítulo vacío", "Empty chapter"))
        return paras
    }

    override fun webUrl(path: String): String =
        if (path.startsWith("http")) path else site.trimEnd('/') + "/" + path.trimStart('/')
}
