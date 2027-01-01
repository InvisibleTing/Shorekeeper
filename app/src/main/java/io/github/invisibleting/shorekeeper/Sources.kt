package io.github.invisibleting.shorekeeper

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
import java.io.File
import java.net.URI
import java.net.URLEncoder

/** Marca de imagen dentro de la lista de párrafos de un capítulo. */
const val IMG = "\u0001img:"

/** Una fuente de novelas: enlace directo, regla JSON o plugin de LNReader. */
interface NovelSource {
    val id: String
    val name: String
    val lang: String
    val site: String
    val kind: String          // "web" | "rule" | "plugin" | "local"
    val iconUrl: String? get() = null
    val canSearch: Boolean
    val canBrowse: Boolean
    suspend fun browse(page: Int, latest: Boolean): List<NovelItem> = emptyList()
    suspend fun search(query: String, page: Int): List<NovelItem> = emptyList()
    suspend fun details(path: String, progress: (String) -> Unit = {}): NovelDetails
    suspend fun chapter(path: String): List<String>
    fun webUrl(path: String): String = if (path.startsWith("http")) path else site.trimEnd('/') + "/" + path.trimStart('/')
}

fun hostOf(url: String): String = try { (URI(url.trim()).host ?: "").removePrefix("www.") } catch (e: Exception) { "" }

/** Convierte el HTML de un capítulo en párrafos (con marcas de imagen). */
fun htmlToParagraphs(html: String, base: String): List<String> {
    val doc = Jsoup.parseBodyFragment(html, base)
    doc.select("script,style,noscript,iframe,ins,form,.adsbygoogle,[class*=advert]").remove()
    val out = ArrayList<String>()
    val sb = StringBuilder()
    fun flush() {
        val t = sb.toString().replace(Regex("[ \\t\\u00A0]+"), " ").trim()
        if (t.isNotEmpty()) out += t
        sb.setLength(0)
    }
    val blocks = setOf("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "section", "article",
        "tr", "pre", "hr", "ul", "ol", "table", "header", "footer", "figure", "figcaption", "center")
    NodeTraversor.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> when {
                    node.tagName() == "br" -> flush()
                    node.tagName() == "img" -> {
                        flush()
                        val src = node.absUrl("data-src").ifBlank { node.absUrl("data-lazy-src") }.ifBlank { node.absUrl("src") }
                        if (src.startsWith("http")) out += IMG + src
                    }
                    node.tagName() in blocks -> flush()
                }
            }
        }
        override fun tail(node: Node, depth: Int) {
            if (node is Element && node.tagName() in blocks) flush()
        }
    }, doc.body())
    flush()
    return out
}

/** Cualquier enlace: detección automática del rastreador (con las 250+ reglas de sitios). */
object WebSource : NovelSource {
    override val id = "web"
    override val name get() = L("Enlace directo", "Direct link")
    override val lang = "multi"
    override val site = ""
    override val kind = "web"
    override val canSearch = false
    override val canBrowse = false

    override suspend fun details(path: String, progress: (String) -> Unit): NovelDetails = withContext(Dispatchers.IO) {
        val info = Crawler.loadNovel(path, "", progress)
        NovelDetails(info.title, info.author, info.coverUrl, info.synopsis, "", "",
            info.chapters.map { ChapterRef(it.title, it.url) }, info.notes, info.partial)
    }

    override suspend fun chapter(path: String): List<String> = withContext(Dispatchers.IO) {
        Crawler.loadPage(ChapterLink("", path, true), "").chapter.paragraphs
    }
}

/** Novelas importadas desde EPUB/TXT: todo está guardado en el teléfono. */
object LocalSource : NovelSource {
    override val id = "local"
    override val name get() = L("Archivos del teléfono", "Phone files")
    override val lang = "multi"
    override val site = ""
    override val kind = "local"
    override val canSearch = false
    override val canBrowse = false
    override fun webUrl(path: String) = ""

    override suspend fun details(path: String, progress: (String) -> Unit): NovelDetails {
        val key = novelKey(id, path)
        val n = Library.get(key)
        return NovelDetails(n?.title ?: "Libro", n?.author.orEmpty(), n?.cover, n?.summary.orEmpty(),
            chapters = Library.chapters(key).map { ChapterRef(it.name, it.path) })
    }

    override suspend fun chapter(path: String): List<String> =
        if (path.startsWith("ref:")) LinkedFiles.read(path) else error(L("El capítulo no está guardado", "Chapter not saved"))
}

/**
 * Fuente definida por una regla JSON. Las reglas incluidas salen del índice de lightnovel-crawler
 * (familias Madara, NovelFull, FreeWebNovel y MangaStream); el usuario puede añadir las suyas.
 */
class RuleSource(val json: JSONObject, val user: Boolean) : NovelSource {
    override val id = "rule:" + json.getString("id")
    override val name: String = json.optString("name", json.getString("id"))
    override val lang: String = json.optString("lang", "en")
    override val site: String = json.getString("site").let { if (it.endsWith("/")) it else "$it/" }
    override val kind = "rule"
    val family: String = json.optString("family", "link")
    val hosts: List<String> = json.optJSONArray("hosts")?.let { a -> List(a.length()) { a.getString(it) } } ?: listOf(hostOf(site))
    private val chaptersSel = json.optString("chapters")
    private val contentSel = json.optString("content")
    override val iconUrl: String get() = "https://www.google.com/s2/favicons?sz=64&domain=" + hostOf(site)

    private class Spec(val url: String, val method: String, val body: String, val item: String,
                       val link: String, val title: String, val cover: String)

    private fun spec(o: JSONObject?) = o?.let {
        Spec(it.getString("url"), it.optString("method", "GET"), it.optString("body"), it.getString("item"),
            it.optString("link"), it.optString("title"), it.optString("cover", "img"))
    }

    private val searchSpec: Spec? = spec(json.optJSONObject("search")) ?: familySpec("search")
    private val popularSpec: Spec? = spec(json.optJSONObject("popular")) ?: familySpec("popular")
    private val latestSpec: Spec? = spec(json.optJSONObject("latest")) ?: familySpec("latest")

    override val canSearch get() = searchSpec != null
    override val canBrowse get() = popularSpec != null || latestSpec != null

    private fun familySpec(what: String): Spec? = when (family) {
        "madara" -> when (what) {
            "search" -> Spec("{site}page/{page}/?s={q}&post_type=wp-manga", "GET", "",
                ".c-tabs-item__content, .page-item-detail", ".post-title a, h3 a, h4 a", "", "img")
            "popular" -> Spec("{site}page/{page}/?s=&post_type=wp-manga&m_orderby=views", "GET", "",
                ".c-tabs-item__content, .page-item-detail", ".post-title a, h3 a, h4 a", "", "img")
            else -> Spec("{site}page/{page}/?s=&post_type=wp-manga&m_orderby=latest", "GET", "",
                ".c-tabs-item__content, .page-item-detail", ".post-title a, h3 a, h4 a", "", "img")
        }
        "novelfull" -> when (what) {
            "search" -> Spec("{site}search?keyword={q}&page={page}", "GET", "",
                "#list-page .row, .list-truyen .row", "h3 a", "", "img")
            "popular" -> Spec("{site}most-popular?page={page}", "GET", "",
                "#list-page .row, .list-truyen .row", "h3 a", "", "img")
            else -> Spec("{site}latest-release-novel?page={page}", "GET", "",
                "#list-page .row, .list-truyen .row", "h3 a", "", "img")
        }
        "freewebnovel" -> when (what) {
            "search" -> Spec("{site}search/", "POST", "searchkey={q}", ".li-row, .col-content .con .txt", "h3 a, .tit a", "", "img")
            "latest" -> Spec("{site}sort/latest-novel/{page}", "GET", "", ".li-row, .ul-list1 .li", "h3 a, .tit a", "", "img")
            else -> null
        }
        "mangastream" -> when (what) {
            "search" -> Spec("{site}page/{page}/?s={q}", "GET", "", ".listupd > article, .listupd .bsx, .listupd .maindet",
                "a[href]", ".tt, h2, .ntitle", "img")
            "popular" -> Spec("{site}series/?page={page}&order=popular", "GET", "", ".listupd > article, .listupd .bsx",
                "a[href]", ".tt, h2, .ntitle", "img")
            else -> Spec("{site}series/?page={page}&order=update", "GET", "", ".listupd > article, .listupd .bsx",
                "a[href]", ".tt, h2, .ntitle", "img")
        }
        else -> null
    }

    private fun fill(t: String, q: String, page: Int) = t.replace("{site}", site)
        .replace("{q}", URLEncoder.encode(q, "UTF-8")).replace("{page}", page.toString())
        .replace("page/1/", "")

    private suspend fun run(s: Spec, q: String, page: Int): List<NovelItem> = withContext(Dispatchers.IO) {
        if (page > 1 && !s.url.contains("{page}")) return@withContext emptyList()
        val url = fill(s.url, q, page)
        val html = if (s.method.equals("POST", true)) {
            val fb = FormBody.Builder()
            fill(s.body, q, page).split('&').filter { it.contains('=') }.forEach {
                fb.addEncoded(it.substringBefore('='), it.substringAfter('='))
            }
            val req = Request.Builder().url(url).header("User-Agent", Http.UA).header("Referer", site).post(fb.build()).build()
            Http.client.newCall(req).execute().use { r -> if (!r.isSuccessful) error("HTTP ${r.code}"); r.body!!.string() }
        } else Http.get(url)
        val doc = Jsoup.parse(html, url)
        val h = hostOf(site)
        doc.select(s.item).mapNotNull { el ->
            val a = if (el.tagName() == "a") el else (if (s.link.isNotBlank()) el.selectFirst(s.link) else el.selectFirst("a[href]"))
                ?: return@mapNotNull null
            val href = a.absUrl("href").substringBefore('#')
            if (!href.startsWith("http") || hostOf(href).let { it != h && !hosts.contains(it) }) return@mapNotNull null
            val title = (if (s.title.isNotBlank()) el.selectFirst(s.title)?.text() else null)
                ?.takeIf { it.isNotBlank() } ?: a.attr("title").ifBlank { a.text() }
            if (title.isBlank()) return@mapNotNull null
            val img = el.selectFirst(s.cover.ifBlank { "img" })
            val cover = img?.let { i ->
                listOf("data-src", "data-lazy-src", "data-srcset", "srcset", "src").map { k -> i.absUrl(k).substringBefore(' ') }
                    .firstOrNull { it.startsWith("http") }
            }
            NovelItem(id, href, title.trim(), cover)
        }.distinctBy { it.path }
    }

    override suspend fun search(query: String, page: Int): List<NovelItem> = searchSpec?.let { run(it, query, page) } ?: emptyList()

    override suspend fun browse(page: Int, latest: Boolean): List<NovelItem> {
        val s = (if (latest) latestSpec ?: popularSpec else popularSpec ?: latestSpec) ?: return emptyList()
        return run(s, "", page)
    }

    override suspend fun details(path: String, progress: (String) -> Unit): NovelDetails = withContext(Dispatchers.IO) {
        val info = Crawler.loadNovel(path, if (user) chaptersSel else "", progress)
        NovelDetails(info.title, info.author, info.coverUrl, info.synopsis, "", "",
            info.chapters.map { ChapterRef(it.title, it.url) }, info.notes, info.partial)
    }

    override suspend fun chapter(path: String): List<String> = withContext(Dispatchers.IO) {
        Crawler.loadPage(ChapterLink("", path, true), if (user) contentSel else "").chapter.paragraphs
    }
}

/** Registro de todas las fuentes. */
object Sources {
    private lateinit var userFile: File
    val builtinRules = ArrayList<RuleSource>()
    val userRules = mutableStateListOf<RuleSource>()
    val pinned = mutableStateListOf<String>()

    fun init(c: Context) {
        userFile = File(c.filesDir, "reglas.json")
        try {
            val o = JSONObject(c.assets.open("rules.json").bufferedReader().readText())
            val arr = o.getJSONArray("rules")
            for (i in 0 until arr.length()) builtinRules += RuleSource(arr.getJSONObject(i), false)
        } catch (e: Exception) { ErrorLog.record("rules.json", e) }
        try {
            if (userFile.exists()) {
                val arr = JSONArray(userFile.readText())
                for (i in 0 until arr.length()) userRules += RuleSource(arr.getJSONObject(i), true)
            }
        } catch (e: Exception) { ErrorLog.record("reglas.json", e) }
        pinned += Prefs.getString("pinned", "").split('\n').filter { it.isNotBlank() }
        Plugins.init(c)
    }

    fun togglePin(id: String) {
        if (id in pinned) pinned.remove(id) else pinned.add(id)
        Prefs.setString("pinned", pinned.joinToString("\n"))
    }

    fun get(id: String): NovelSource? = when {
        id == "web" -> WebSource
        id == "local" -> LocalSource
        id.startsWith("plugin:") -> Plugins.source(id.removePrefix("plugin:"))
        id.startsWith("rule:") -> userRules.firstOrNull { it.id == id } ?: builtinRules.firstOrNull { it.id == id }
        else -> null
    }

    /** Fuentes que se pueden explorar o buscar (plugins instalados + reglas con búsqueda). */
    fun browsable(): List<NovelSource> =
        Plugins.installed.mapNotNull { Plugins.source(it.id) } +
            userRules + builtinRules.filter { it.canSearch || it.canBrowse }

    /** Sitios que funcionan al pegar un enlace (sin búsqueda). */
    fun linkOnly(): List<RuleSource> = builtinRules.filter { !it.canSearch && !it.canBrowse }

    /**
     * Decide qué fuente abre un enlace pegado: primero un plugin instalado del mismo sitio,
     * luego una regla del usuario o incluida, y si no, la detección automática.
     */
    fun forUrl(url: String): Pair<NovelSource, String> {
        val h = hostOf(url)
        for (p in Plugins.installed) {
            if (hostOf(p.site) == h) {
                val src = Plugins.source(p.id) ?: continue
                val base = p.site.trimEnd('/')
                val path = url.trim().removePrefix(base).removePrefix(base.replace("https://", "http://"))
                    .let { if (it.startsWith("http")) it else it.trimStart('/') }
                if (!path.startsWith("http")) return src to path
            }
        }
        (userRules + builtinRules).firstOrNull { h in it.hosts }?.let { return it to url.trim() }
        return WebSource to url.trim()
    }

    fun addUserRule(o: JSONObject) {
        require(o.has("id") && o.has("site")) { L("La regla necesita «id» y «site»", "Rule needs \"id\" and \"site\"") }
        val r = RuleSource(o, true)
        userRules.removeAll { it.id == r.id }
        userRules += r
        saveUser()
    }

    fun removeUserRule(id: String) { userRules.removeAll { it.id == id }; saveUser() }

    private fun saveUser() {
        val arr = JSONArray(); userRules.forEach { arr.put(it.json) }
        userFile.writeText(arr.toString(2))
    }

    /** Importa una o varias reglas desde texto JSON (objeto, lista o {"rules":[...]}). */
    fun importRules(text: String): Int {
        val t = text.trim()
        val list: JSONArray = when {
            t.startsWith("[") -> JSONArray(t)
            else -> JSONObject(t).let { o -> o.optJSONArray("rules") ?: JSONArray().put(o) }
        }
        for (i in 0 until list.length()) addUserRule(list.getJSONObject(i))
        return list.length()
    }
}
