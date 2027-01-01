package io.github.invisibleting.shorekeeper

import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.concurrent.TimeUnit

/** [guess] = enlace deducido por el patrón de la URL (no salía en la lista del sitio). */
data class ChapterLink(val title: String, val url: String, val guess: Boolean = false)
data class Chapter(val title: String, val paragraphs: List<String>)
data class PageResult(val chapter: Chapter, val next: String?)
data class NovelInfo(
    val title: String,
    val author: String,
    val coverUrl: String?,
    val chapters: List<ChapterLink>,
    val synopsis: String = "",
    val missing: List<Int> = emptyList(),
    val notes: String = "",
    /** Falló alguna página de la lista de capítulos. */
    val partial: Boolean = false,
)

object Http {
    const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    /** Cookies en memoria: algunos sitios las exigen tras la primera visita. */
    private val jar = object : okhttp3.CookieJar {
        private val store = java.util.concurrent.ConcurrentHashMap<String, MutableList<okhttp3.Cookie>>()
        override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
            val list = store.getOrPut(url.host) { java.util.concurrent.CopyOnWriteArrayList() }
            for (c in cookies) { list.removeAll { it.name == c.name }; list.add(c) }
        }
        override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
            val saved = store[url.host]?.filter { it.expiresAt > System.currentTimeMillis() }.orEmpty()
            // Syosetu pide confirmar la mayoría de edad en algunas novelas.
            return if (url.host.endsWith("syosetu.com"))
                saved + okhttp3.Cookie.Builder().name("over18").value("yes").domain("syosetu.com").path("/").build()
            else saved
        }
    }

    /** Pasa a la app las cookies que el navegador interno obtuvo (por ejemplo, tras la verificación de Cloudflare). */
    fun importBrowserCookies(url: String) {
        try {
            val u = url.toHttpUrlOrNull() ?: return
            val raw = android.webkit.CookieManager.getInstance().getCookie(url) ?: return
            val list = raw.split(';').mapNotNull { p ->
                val i = p.indexOf('='); if (i <= 0) return@mapNotNull null
                okhttp3.Cookie.Builder().name(p.substring(0, i).trim()).value(p.substring(i + 1).trim())
                    .domain(u.host).path("/").expiresAt(System.currentTimeMillis() + 6 * 3600_000L).build()
            }
            if (list.isNotEmpty()) jar.saveFromResponse(u, list)
        } catch (_: Exception) { }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .cookieJar(jar)
        .build()

    private fun origin(url: String): String = try {
        val u = URI(url); u.scheme + "://" + u.host + "/"
    } catch (e: Exception) { url }

    private class HttpStatus(val code: Int, val retryAfter: Long, url: String) :
        Exception("HTTP $code en $url")

    private fun retryable(code: Int) =
        code == 403 || code == 408 || code == 425 || code == 429 || code >= 500

    /** GET con reintentos (errores de red, 429, 5xx…) y espera creciente entre intentos. */
    fun get(url: String): String {
        var last: Exception? = null
        for (attempt in 0 until 4) {
            try {
                val cjk = Regex("(?i)(twkan|syosetu|kakuyomu|69shu|uukanshu|piaotia|biqu|xbiquge|qidian|czbooks|ttkan)").containsMatchIn(url)
                val rb = Request.Builder().url(url).header("User-Agent", UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", if (cjk) "zh-TW,zh;q=0.9,en;q=0.8,es;q=0.7" else "en-US,en;q=0.9,es;q=0.8")
                if (cjk) rb.header("Referer", origin(url))
                val req = rb.build()
                client.newCall(req).execute().use {
                    if (it.isSuccessful) return it.body!!.string()
                    throw HttpStatus(it.code, it.header("Retry-After")?.toLongOrNull() ?: 0L, url)
                }
            } catch (e: HttpStatus) {
                last = e
                if (!retryable(e.code)) throw e
                Thread.sleep(maxOf(e.retryAfter.coerceAtMost(15L) * 1000L, 800L * (attempt + 1)))
            } catch (e: java.io.IOException) {
                last = e
                Thread.sleep(800L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("Fallo de red en $url")
    }

    fun bytes(url: String, referer: String? = null): ByteArray? {
        // Portadas que están en el teléfono (de un EPUB o elegidas por el usuario).
        if (url.startsWith("file:") || url.startsWith("content:")) return try {
            App.ctx.contentResolver.openInputStream(android.net.Uri.parse(url))?.use { it.readBytes() }
        } catch (e: Exception) { null }
        if (!url.startsWith("http")) return null
        for (attempt in 0 until 2) {
            try {
                val b = Request.Builder().url(url).header("User-Agent", UA)
                if (!referer.isNullOrBlank()) b.header("Referer", referer)
                client.newCall(b.build()).execute().use {
                    if (it.isSuccessful) return it.body!!.bytes()
                }
            } catch (e: Exception) { /* se reintenta */ }
            Thread.sleep(600)
        }
        return null
    }
}

/**
 * Rastreador genérico. Si un sitio no funciona con la detección automática,
 * el usuario puede dar selectores CSS (lista de capítulos / contenido).
 * Para soportar un sitio de forma fija, añade sus selectores a SITE_RULES.
 */
object Crawler {
    // host -> (selector de enlaces de capítulos, selector del contenido)
    // Selector vacío = detección automática. Si el selector del contenido no existe en la página,
    // se usa la detección automática (así una regla equivocada no rompe nada).
    private val SITE_RULES = mapOf<String, Pair<String, String>>(
        "freewebnovel.com" to ("" to ".m-read .txt, #article"),
        "libread.com" to ("" to ".m-read .txt, #article"),
        "bednovel.com" to ("" to ".m-read .txt, #article"),
        "innnovel.com" to ("" to ".m-read .txt, #article"),
        "innread.com" to ("" to ".m-read .txt, #article"),
        "ncode.syosetu.com" to ("" to ".js-novel-text.p-novel__text:not(.p-novel__text--preface):not(.p-novel__text--afterword), #novel_honbun"),
        "novel18.syosetu.com" to ("" to ".js-novel-text.p-novel__text:not(.p-novel__text--preface):not(.p-novel__text--afterword), #novel_honbun"),
        // "ejemplo.com" to ("ul.chapter-list a" to "#chapter-content"),
    )

    private fun rule(url: String): Pair<String, String>? =
        SITE_RULES[host(url).removePrefix("www.")] ?: SiteRules.map[host(url).removePrefix("www.")]

    /** Líneas que los sitios mezclan con el texto (publicidad, "lee esto en…"). */
    private val JUNK = Regex(
        "(?i)(freewebnovel|free\\s*web\\s*novel|novelfull|lightnovelpub|novelbin|webnovelpub|" +
            "(read|find)\\s+(the\\s+)?(latest|more)\\s+(chapters?|novels?)\\s+(at|on|for|in)|" +
            "the source of this content|this chapter is (updated|brought)|if you find any errors\\s*\\(|" +
            "visit\\s+.{0,40}\\.(com|net|org|me|cc)\\b.{0,40}(read|novel)|" +
            "please bookmark.{0,40}(site|website)|support the (author|translator)s? by reading)"
    )
    private val CHAPTER_TEXT = Regex("(?i)(chapter|cap[ií]tulo|\\bch\\.?\\s*\\d+|episode|第.+[章话話])")
    private val CHAPTER_HREF = Regex("(?i)(chapter|capitulo|/ch-?\\d+)")

    private val CONTENT_CANDIDATES = listOf(
        "#article", ".p-novel__body", "#novel_honbun", "#txtcontent0", ".txtnav", "#chaptercontent", "#booktxt", ".read-content", ".readcontent",
        ".chapter_content", ".chapter-body", "#nr1", "#nr", "#acontent", "#chr-content", "#chapter-content", ".chapter-content", ".reading-content",
        ".entry-content", "#content", ".text-left", "article",
    )

    private fun host(url: String) = try { URI(url).host ?: "" } catch (e: Exception) { "" }

    /** Botones de navegación que apuntan a un capítulo pero no son entradas de la lista. */
    private val NAV_BUTTON = Regex(
        "(?i)^\\s*(read\\s+(first|latest|last|now|more)|start reading|first chapter|latest chapter|" +
            "last chapter|new chapter|leer primero|empezar a leer|[uú]ltimo cap[ií]tulo|primer cap[ií]tulo)\\s*$"
    )

    private val TRAILING_DATE = Regex("\\s*\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}(\\s+\\d{1,2}:\\d{2})?\\s*$")

    /** Quita fechas pegadas al final del título (p. ej. «第571章 …2026-12-04»). */
    private fun cleanTitle(t: String): String = t.trim().replace(TRAILING_DATE, "").trim()

    private val FULL_LIST_TEXT = Regex(
        "(?i)(完整目[錄录]|全部章[節节]|查看全部|查看更多章[節节]|所有章[節节]|章[節节]目[錄录]|all chapters|" +
            "full (chapter )?list|view all chapters|see all chapters|complete (list|index)|" +
            "ver todos los cap[ií]tulos|lista completa|cat[aá]logo completo)"
    )
    private val FULL_LIST_HREF = Regex("(?i)/(index|catalog|chapters?|chapterlist|mulu|list)(\\.html?)?/?$")

    /** Enlaces a «la lista completa de capítulos» (la página de la novela a veces solo trae los últimos). */
    private fun fullListPages(doc: Document, pageUrl: String): List<String> {
        val h = host(pageUrl)
        val here = pageUrl.substringBefore('#').trimEnd('/')
        val base = here.substringBeforeLast('/') + "/" + here.substringAfterLast('/').substringBeforeLast('.')
        val links = doc.select("a[href]").mapNotNull { a ->
            val abs = a.absUrl("href").substringBefore('#')
            if (!abs.startsWith("http") || host(abs) != h || abs.trimEnd('/') == here) return@mapNotNull null
            val byText = FULL_LIST_TEXT.containsMatchIn(a.text())
            val byHref = abs.startsWith("$base/") && FULL_LIST_HREF.containsMatchIn(abs.substringBefore('?'))
            if (byText || byHref) abs else null
        }
        // Listas que el sitio pide por AJAX (la dirección aparece escrita en un script de la página).
        val ajax = Regex("[\"'](/?[\\w/]*chapter_?list/\\d+(?:\\.html)?)[\"']").findAll(doc.html()).mapNotNull {
            try { URI(pageUrl).resolve("/" + it.groupValues[1].trimStart('/')).toString() } catch (e: Exception) { null }
        }.toList()
        return (links + ajax).distinct().take(4)
    }

    /**
     * Si los capítulos viven en una misma carpeta con nombre numérico (…/txt/123/456.html), suma también
     * los enlaces de esa carpeta que no dicen «capítulo» (p. ej. «Día libre», «Aviso»).
     */
    private fun addSiblings(doc: Document, links: List<ChapterLink>, h: String): List<ChapterLink> {
        if (links.size < 3) return links
        val dirOf = { u: String -> u.substringBefore('#').substringBefore('?').substringBeforeLast('/') + "/" }
        val dir = links.groupingBy { dirOf(it.url) }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 3 }?.key
            ?: return links
        val file = Regex("^\\d+(\\.html?)?$")
        val extra = doc.select("a[href]").filter {
            val abs = it.absUrl("href").substringBefore('#').substringBefore('?')
            host(abs) == h && abs.startsWith(dir) && file.matches(abs.removePrefix(dir)) &&
                it.text().isNotBlank() && !NAV_BUTTON.matches(it.text()) && !PAG_WORD.matches(it.text())
        }.map { ChapterLink(cleanTitle(it.text()), it.absUrl("href")) }
        return links + extra
    }

    private fun extractLinks(doc: Document, selector: String, h: String): List<ChapterLink> {
        val anchors: List<Element> = if (selector.isNotBlank()) {
            doc.select(selector)
        } else {
            doc.select("a[href]").filter {
                host(it.absUrl("href")) == h &&
                    (CHAPTER_TEXT.containsMatchIn(it.text()) || CHAPTER_HREF.containsMatchIn(it.attr("href")))
            }
        }
        return anchors
            .filter { !NAV_BUTTON.matches(it.text()) && !PAG_WORD.matches(it.text()) }
            .map { ChapterLink(cleanTitle(it.text()).ifBlank { "Capítulo" }, it.absUrl("href")) }
            .filter { it.url.startsWith("http") }
            .distinctBy { it.url.substringBefore('#') }
    }

    /** Botones del paginador de la lista (no son capítulos): Next, Last, Prev, First… */
    private val PAG_WORD = Regex(
        "(?i)^[\\s«‹<>»›→←↠↞›»>]*(next|last|prev(ious)?|first|older|newer|siguiente|anterior|[uú]ltimo|[uú]ltima|primero|primera|" +
            "下一[頁页]|上一[頁页]|尾[頁页]|末[頁页]|首[頁页])(\\s*(page|p[aá]gina|chapters?|cap[ií]tulos?))?[\\s«‹<>»›→←↠↞›»>]*$"
    )
    private val PAG_NEXT = Regex(
        "(?i)^[\\s«‹<>»›→↠›»>]*(next|older|siguiente|下一[頁页])(\\s*(page|p[aá]gina))?[\\s«‹<>»›→↠›»>]*$|^\\s*[›»>→]+\\s*$"
    )

    private fun pagerNext(doc: Document, current: String, h: String): String? {
        val cands = doc.select("a[href]")
            .filter { PAG_NEXT.matches(it.text()) || it.attr("rel") == "next" || it.hasClass("next") }
        for (a in cands) {
            val u = a.absUrl("href").substringBefore('#')
            if (!u.startsWith("http") || host(u) != h) continue
            if (u.trimEnd('/') == current.substringBefore('#').trimEnd('/')) continue
            if (CHAPTER_TEXT.containsMatchIn(a.text())) continue   // «siguiente capítulo», no «siguiente página»
            return u
        }
        // Sin «Next»: probar los números de página del paginador (2, 3, 4…).
        val curNum = Regex("(\\d+)/?$|[?&](?:page|p|pg)=(\\d+)").find(current.substringBefore('#'))
            ?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull() ?: 1
        val numbered = doc.select(".pagination a, .pager a, ul.pagination li a, .page-numbers a, [class*=pag] a")
            .mapNotNull { a ->
                val n = a.text().trim().toIntOrNull() ?: return@mapNotNull null
                val u = a.absUrl("href").substringBefore('#')
                if (u.startsWith("http") && host(u) == h) n to u else null
            }
            .filter { it.first > curNum }.minByOrNull { it.first }
        return numbered?.second
    }

    /** Recorre «Next» de la lista de capítulos hasta que no aparezcan capítulos nuevos. */
    private fun followPager(start: Document, startUrl: String, selector: String, h: String,
                            known: MutableSet<String>, onFail: () -> Unit, onProgress: (String) -> Unit): List<ChapterLink> {
        val out = ArrayList<ChapterLink>()
        var doc = start; var cur = startUrl
        val visited = HashSet<String>()
        var page = 1
        while (page < 300) {
            visited += cur.substringBefore('#').trimEnd('/')
            val next = pagerNext(doc, cur, h) ?: break
            if (next.trimEnd('/') in visited) break
            onProgress("Leyendo la lista de capítulos: página ${page + 1} (${known.size + out.size} capítulos hasta ahora)…")
            val d2 = try { Jsoup.parse(Http.get(next), next) } catch (e: Exception) { onFail(); break }
            var more = extractLinks(d2, selector, h)
            if (selector.isBlank()) more = addSiblings(d2, more, h)
            val fresh = more.filter { it.url.substringBefore('#') !in known }
            if (fresh.isEmpty()) break
            fresh.forEach { known += it.url.substringBefore('#') }
            out += fresh
            doc = d2; cur = next; page++
            try { Thread.sleep(150) } catch (e: Exception) { }
        }
        return out
    }

    private val PAGE_PATH = Regex("^(page[-_/]?)?\\d+/?$")
    private val PAGE_QUERY = Regex("[?&]page=\\d+")
    private val PAGE_RANGE = Regex("^\\D{0,15}\\d+\\s*[-–~]\\s*\\D{0,15}\\d+\\D{0,10}$")

    /** Páginas extra de la lista de capítulos (paginación por enlaces o por <select>). */
    private val PAGE_PARAM = Regex("([?&])(p|page|pg)=(\\d+)")

    private fun listingPages(doc: Document, pageUrl: String, exclude: Set<String> = emptySet()): List<String> {
        val base = pageUrl.substringBefore('#').substringBefore('?').trimEnd('/')
        val h = host(pageUrl)
        val out = LinkedHashSet<String>()
        for (el in doc.select("option[value], a[href]")) {
            val abs = (if (el.tagName() == "option") el.absUrl("value") else el.absUrl("href"))
                .substringBefore('#')
            if (!abs.startsWith("http") || host(abs) != h) continue
            if (abs.trimEnd('/') == base) continue
            if (abs in exclude || abs.trimEnd('/') in exclude) continue   // un capítulo no es una página de la lista
            val byPath = abs.startsWith("$base/") && PAGE_PATH.matches(abs.removePrefix("$base/"))
            val byQuery = abs.startsWith(base) && PAGE_QUERY.containsMatchIn(abs)
            val byRange = PAGE_RANGE.matches(el.text().trim())
            if (byPath || byQuery || byRange) out += abs
        }
        // El paginador suele mostrar «1 2 3 … 15»: se generan todas las páginas intermedias (?p=4 … ?p=14).
        val q = out.mapNotNull { u -> PAGE_PARAM.find(u)?.let { u to it } }
        if (q.isNotEmpty()) {
            val (u, m) = q.first()
            val maxN = q.maxOf { it.second.groupValues[3].toInt() }
            if (maxN in 2..400) for (n in 2..maxN) out += u.replaceRange(m.groups[3]!!.range, n.toString())
        }
        return out.toList()
    }

    private val URL_NUM = Regex("(?i)(?:chapter|chap|capitulo|ch)[-_/]?(\\d+)(?:[-_.][a-z0-9-]*)?/?$")

    /** Número de capítulo según la URL (más fiable que el título, p. ej. «Chapter 1517 - 1515»). */
    fun urlNumber(u: String): Int? =
        URL_NUM.find(u.substringBefore('#').substringBefore('?'))?.groupValues?.get(1)?.toIntOrNull()

    /** Números para ordenar/comprobar: de la URL si casi todos los enlaces lo traen; si no, del título. */
    private fun numbersOf(links: List<ChapterLink>): List<Int?> {
        val byUrl = links.map { urlNumber(it.url) }
        return if (links.isNotEmpty() && byUrl.count { it != null } * 5 >= links.size * 4) byUrl
            else links.map { chapterNumber(it.title) }
    }

    private val URL_BASE = Regex("^(.*?(?:chapter|chap|capitulo|ch)[-_/]?)(\\d+)(/?)$", RegexOption.IGNORE_CASE)

    /**
     * Si la lista del sitio vino incompleta (p. ej. solo los primeros 40 y los últimos 6) pero las URLs
     * siguen un patrón numérico (…/chapter-41), añade los capítulos que faltan entre el menor y el mayor.
     * Si alguno no existe en el sitio, al descargar se avisa como "sin recopilar".
     */
    private fun fillGaps(links: List<ChapterLink>): List<ChapterLink> {
        val parsed = links.mapNotNull { l -> URL_BASE.matchEntire(l.url.substringBefore('#'))?.let { l to it } }
        if (parsed.size < 2 || parsed.size * 5 < links.size * 4) return links
        val prefix = parsed.first().second.groupValues[1]
        val slash = parsed.first().second.groupValues[3]
        if (parsed.any { it.second.groupValues[1] != prefix || it.second.groupValues[3] != slash }) return links
        val have = parsed.map { it.second.groupValues[2].toInt() }.toSet()
        val lo = have.min(); val hi = have.max()
        if (hi - lo > 20000) return links
        val extra = (lo..hi).filter { it !in have }.map { ChapterLink("Chapter $it", "$prefix$it$slash", true) }
        return links + extra
    }

    /** «二十一» → 21, «一百零五» → 105, «一千二百» → 1200. */
    private fun chineseToInt(s: String): Int? {
        val d = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '兩' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        val u = mapOf('十' to 10, '百' to 100, '千' to 1000)
        var total = 0; var cur = 0; var any = false
        for (c in s) {
            when {
                c in d -> { cur = d[c]!!; any = true }
                c in u -> { total += (if (cur == 0) 1 else cur) * u[c]!!; cur = 0; any = true }
                else -> return null
            }
        }
        return if (any) total + cur else null
    }

    fun chapterNumber(t: String): Int? =
        Regex("(?i)(?:chapter|cap[ií]tulo|ch\\.?|episode|第)\\s*(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("第\\s*([零〇一二两兩三四五六七八九十百千]+)\\s*[章回话話节節]").find(t)?.groupValues?.get(1)?.let { chineseToInt(it) }
            ?: Regex("\\d+").find(t)?.value?.toIntOrNull()

    private val AUTHOR_HREF = Regex("(?i)/(authors?|writers?)/[^/?#]+")
    private val AUTHOR_LABEL = Regex("(?i)^\\s*(authors?|autor(es)?|writer)\\s*[:：]?\\s*$")
    private val MORE_LINE = Regex("(?i)^\\s*(show more|show less|read more|read less|more|ver m[aá]s|ver menos)\\s*$")

    private val SYNOPSIS_SELECTORS = listOf(
        ".p-novel__summary", "#novel_ex", ".m-desc .txt .inner", ".desc-text", ".summary__content", ".summary_content",
        "#editdescription", ".novel-summary", "[itemprop=description]", "#synopsis", ".synopsis",
        ".book-intro", "#summary", ".description", ".intro", ".desc",
    )
    private val COVER_SELECTORS = listOf(
        ".m-imgtxt img", ".book-img img", ".novel-cover img", ".summary_image img",
        "img[itemprop=image]", ".book img", ".pic img",
    )

    private val AUTHOR_INLINE = Regex("^\\s*(作者|作\\s*者|autor|author|writer)\\s*[:：]\\s*(\\S.{0,78})$", RegexOption.IGNORE_CASE)

    private fun findAuthor(doc: Document): String {
        // 0) «作者：Nombre» / «Author: Name» en un solo elemento
        for (el in doc.select("p, span, li, div, a, td")) {
            val m = AUTHOR_INLINE.matchEntire(el.ownText().trim())
                ?: AUTHOR_INLINE.matchEntire(el.text().trim()) ?: continue
            return m.groupValues[2].trim()
        }
        // 0b) Royal Road y similares: «by <a href="/profile/123">Nombre</a>» en la cabecera de la ficha
        doc.selectFirst(".fic-header a[href*=/profile/], h4 a[href*=/profile/]")?.text()?.trim()
            ?.takeIf { it.length in 2..80 }?.let { return it }
        // 1) enlace a la página del autor (/author/xxx)
        doc.select("a[href]").firstOrNull {
            AUTHOR_HREF.containsMatchIn(it.attr("href")) && it.text().trim().length in 2..80
        }?.let { return it.text().trim() }
        // 2) microdatos / metas
        listOf(
            doc.selectFirst("[itemprop=author]")?.text(),
            doc.selectFirst("meta[property=book:author], meta[property=og:novel:author], meta[name=author]")
                ?.attr("content"),
        ).firstOrNull { !it.isNullOrBlank() && it.trim().length <= 80 }?.let { return it.trim() }
        // 3) etiqueta "Author:" seguida del valor
        for (el in doc.select("span, strong, b, label, dt, div, li, p")) {
            if (!AUTHOR_LABEL.matches(el.ownText())) continue
            val value = el.nextElementSibling()?.text()?.trim()
                ?: el.parent()?.text()?.replace(el.ownText(), "")?.trim()
            if (!value.isNullOrBlank() && value.length <= 80) return value
        }
        return "Desconocido"
    }

    private fun findSynopsis(doc: Document): String {
        for (sel in SYNOPSIS_SELECTORS) {
            for (el in doc.select(sel)) {
                val ps = el.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
                val lines = (if (ps.isNotEmpty()) ps else el.wholeText().lines().map { it.trim() })
                    .filter { it.isNotEmpty() && !MORE_LINE.matches(it) }
                val text = lines.joinToString("\n")
                if (text.length >= 40) return text
            }
        }
        return listOf("meta[property=og:description]", "meta[name=description]", "meta[name=twitter:description]")
            .firstNotNullOfOrNull { doc.selectFirst(it)?.attr("content")?.trim()?.takeIf { t -> t.isNotEmpty() } }
            .orEmpty()
    }

    private fun findCover(doc: Document): String? {
        doc.selectFirst("meta[property=og:image]")?.absUrl("content")
            ?.takeIf { it.startsWith("http") }?.let { return it }
        for (sel in COVER_SELECTORS) {
            val img = doc.selectFirst(sel) ?: continue
            val src = img.absUrl("data-src").ifBlank { img.absUrl("src") }
            if (src.startsWith("http")) return src
        }
        return null
    }

    private fun meta(doc: Document, url: String): NovelInfo {
        val title = (doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() && it.length < 120 }
            ?: doc.title().ifBlank { "Novela" })
            .substringBefore(" | ").substringBefore("在線閱讀").substringBefore("在线阅读")
            .substringBefore("最新章節").substringBefore("最新章节").trim().trimEnd(',', '，', '-', ' ')
            .ifBlank { "Novela" }
        return NovelInfo(title, findAuthor(doc), findCover(doc), emptyList(), findSynopsis(doc))
    }

    /** Título, autor, portada y sinopsis (rápido). */
    fun loadMeta(url: String): NovelInfo = meta(Jsoup.parse(Http.get(url), url), url)

    /**
     * Ordena por número de capítulo. Los que no tienen número (Prólogo, Extra…) se quedan
     * justo detrás del numerado que los precede. Así da igual si la página trae los
     * "últimos capítulos" arriba o la lista en orden descendente.
     */
    private fun orderChapters(links: List<ChapterLink>): List<ChapterLink> {
        val nums = numbersOf(links)
        if (links.size < 2 || nums.count { it != null } * 2 < links.size) {
            val first = nums.firstOrNull(); val last = nums.lastOrNull()
            return if (first != null && last != null && first > last) links.reversed() else links
        }
        // Si la página trae la lista de más nuevo a más viejo, se invierte antes de colocar los sin número.
        val seq = nums.filterNotNull()
        val desc = seq.zipWithNext().count { (a, b) -> a > b }
        val asc = seq.zipWithNext().count { (a, b) -> a < b }
        if (desc > asc) return orderChapters(links.reversed())
        var prev = 0.0
        val keys = nums.map { n -> (n?.toDouble() ?: (prev + 0.001)).also { prev = it } }
        return links.indices.sortedBy { keys[it] }.map { links[it] }   // sortedBy es estable
    }

    /** Números de capítulo que faltan entre el menor y el mayor (para avisar al usuario). */
    private fun missingNumbers(links: List<ChapterLink>): List<Int> {
        val have = numbersOf(links).filterNotNull().toSet()
        if (have.size < 2) return emptyList()
        return (have.min()..have.max()).filter { it !in have }.take(60)
    }

    // ── Archivos de WordPress (autor / categoría / etiqueta / búsqueda): cada entrada es un «capítulo» ──
    private val ARCHIVE_PATH = Regex("(?i)/(author|autor|category|categoria|categor[ií]a|tag|etiqueta|tema|tags)/[^/]+")
    private val NOT_POST = Regex("(?i)/(author|autor|category|categoria|categor[ií]a|tag|etiqueta|tema|tags|page|feed|wp-[a-z]+|comments?)/|[?&]s=")
    private val POST_BOX = "article, .post, .hentry, .type-post, .blog-post, .entry"
    private val POST_TITLE = ".entry-title a, h1 a, h2 a, h3 a, h4 a, .post-title a, a[rel=bookmark]"

    private fun isArchive(doc: Document, url: String): Boolean {
        val cls = doc.body()?.className().orEmpty()
        val byClass = Regex("(^|\\s)(archive|author|category|tag|search)(\\s|$)").containsMatchIn(cls)
        return (ARCHIVE_PATH.containsMatchIn(url) || byClass || url.contains("?s=")) && postsOf(doc, host(url)).size >= 2
    }

    private fun postsOf(doc: Document, h: String): List<ChapterLink> {
        val out = ArrayList<ChapterLink>()
        for (box in doc.select(POST_BOX)) {
            val a = box.select(POST_TITLE).firstOrNull {
                host(it.absUrl("href")) == h && !NOT_POST.containsMatchIn(it.absUrl("href")) && it.text().isNotBlank()
            } ?: continue
            out += ChapterLink(a.text().trim(), a.absUrl("href").substringBefore('#'))
        }
        return out.distinctBy { it.url }
    }

    private fun archiveNext(doc: Document, current: String): String? {
        val sels = listOf("a.next.page-numbers", ".nav-links a.next", "a[rel=next]", "link[rel=next]", ".pagination a.next", ".nav-previous a", ".next a")
        for (s in sels) {
            val e = doc.selectFirst(s) ?: continue
            val u = (if (e.tagName() == "link") e.absUrl("href") else e.absUrl("href")).ifBlank { null } ?: continue
            if (u.substringBefore('#') != current.substringBefore('#')) return u
        }
        return doc.select("a[href]").firstOrNull {
            Regex("(?i)^\\s*(siguiente|next|older|más antiguas?|entradas antiguas|página siguiente)[^a-z]*\\s*[»›>→]?\\s*$").matches(it.text()) &&
                it.absUrl("href").substringBefore('#') != current.substringBefore('#')
        }?.absUrl("href")
    }

    private fun archiveTitle(doc: Document, url: String): Pair<String, String> {
        val raw = (doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1")?.text() ?: doc.title()).trim()
        val slug = Regex("(?i)/(author|autor|category|categoria|categor[ií]a|tag|etiqueta|tema|tags)/([^/?#]+)").find(url)
        val name = (slug?.groupValues?.get(2)?.let { java.net.URLDecoder.decode(it, "UTF-8").replace('-', ' ') }
            ?: raw.substringBefore(" | ").substringBefore(" – ").substringBefore(" - "))
            .substringBefore(", autor en").substringBefore(" Archives").substringBefore(" Archivos").trim()
        val kind = slug?.groupValues?.get(1)?.lowercase().orEmpty()
        val title = if (kind.startsWith("author") || kind == "autor") "Relatos de $name"
            else if (kind.isNotEmpty()) "Relatos: $name" else name.ifBlank { "Relatos" }
        val author = if (kind.startsWith("author") || kind == "autor") name else "Varios autores"
        return title to author
    }

    private fun loadArchive(doc: Document, url: String, onProgress: (String) -> Unit): NovelInfo {
        val h = host(url)
        val seen = LinkedHashMap<String, ChapterLink>()
        var cur = url; var d = doc; var page = 1
        val visited = HashSet<String>()
        while (page <= 500) {
            visited += cur.substringBefore('#')
            val before = seen.size
            postsOf(d, h).forEach { seen.putIfAbsent(it.url, it) }
            onProgress("Leyendo la lista: página $page (${seen.size} relatos hasta ahora)…")
            var next = archiveNext(d, cur)
            if (next == null || next.substringBefore('#') in visited) {
                // Sin enlace «siguiente»: se prueba /page/N/
                val base = url.substringBefore('?').trimEnd('/').replace(Regex("/page/\\d+$"), "")
                next = "$base/page/${page + 1}/"
                if (next in visited) break
            }
            try {
                d = Jsoup.parse(Http.get(next), next); cur = next; page++
                Thread.sleep(150)
            } catch (e: Exception) { break }          // 404 = no hay más páginas
            if (seen.size == before && postsOf(d, h).none { it.url !in seen }) break
        }
        // Los archivos vienen del más nuevo al más viejo: se invierte para leer en orden cronológico.
        val chapters = seen.values.toList().reversed()
        val (title, author) = archiveTitle(doc, url)
        val about = doc.selectFirst(".author-description, .author-bio, .archive-description, .taxonomy-description")?.text().orEmpty()
        return NovelInfo(title, author, null, chapters, about)
    }

    fun loadNovel(url: String, chapterSelector: String, onProgress: (String) -> Unit = {}): NovelInfo {
        val doc = Jsoup.parse(Http.get(url), url)
        val info = meta(doc, url)
        if (chapterSelector.isBlank() && isArchive(doc, url)) return loadArchive(doc, url, onProgress)
        var selector = chapterSelector.ifBlank { rule(url)?.first ?: "" }
        // Selector de la tabla de sitios que no encuentra nada (o la lista llega por AJAX): se prueba Madara y, si no, detección automática.
        if (chapterSelector.isBlank() && selector.isNotBlank() && (try { doc.select(selector).count { it.absUrl("href").startsWith("http") } } catch (e: Exception) { 0 }) < 2) {
            if (selector.contains("wp-manga-chapter")) {
                val base = url.substringBefore('#').substringBefore('?').trimEnd('/') + "/"
                for (ep in listOf(base + "ajax/chapters/", URI(url).let { "${it.scheme}://${it.host}" } + "/wp-admin/admin-ajax.php")) {
                    try {
                        val body = if (ep.endsWith("admin-ajax.php")) {
                            val id = doc.selectFirst("[id^=manga-chapters-holder]")?.attr("data-id")
                                ?: Regex("manga_id[\"']?\\s*[:=]\\s*[\"']?(\\d+)").find(doc.html())?.groupValues?.get(1) ?: continue
                            okhttp3.FormBody.Builder().add("action", "manga_get_chapters").add("manga", id).build()
                        } else okhttp3.FormBody.Builder().build()
                        val r = Http.client.newCall(Request.Builder().url(ep).header("User-Agent", Http.UA)
                            .header("X-Requested-With", "XMLHttpRequest").header("Referer", url).post(body).build()).execute()
                        val html = r.use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
                        val ls = Jsoup.parseBodyFragment(html, url).select(selector).map { ChapterLink(cleanTitle(it.text()), it.absUrl("href")) }
                            .filter { it.url.startsWith("http") }
                        if (ls.size >= 2) return info.copy(chapters = ls.reversed().distinctBy { it.url.substringBefore('#') })
                    } catch (e: Exception) { }
                }
            }
            selector = ""
        }
        val h = host(url)
        var cut = false         // faltó leer alguna página de la lista

        val extraDocs = ArrayList<Document>()
        val log = StringBuilder()
        run {
            val pg = doc.select("a[href]").filter { PAG_WORD.matches(it.text()) || PAG_NEXT.matches(it.text()) ||
                (it.text().trim().toIntOrNull() != null && it.parents().any { p -> p.className().contains("pag", true) }) }
            if (pg.isNotEmpty()) log.append("Paginador: ").append(pg.take(8).joinToString(" | ") { it.text().trim() + " → " + it.absUrl("href").removePrefix("https://").take(70) }).append('\n')
        }
        // Familia freewebnovel/libread: lista en «ul#idData»; las demás páginas llegan por ?ajax=chapters&page=N (JSON).
        val idData = doc.selectFirst("ul#idData")
        if (selector.isBlank() && idData != null) {
            val acc = LinkedHashMap<String, ChapterLink>()
            fun add(els: List<Element>) = els.forEach { a ->
                val u = a.absUrl("href").substringBefore('#')
                if (u.startsWith("http") && host(u) == h && !PAG_WORD.matches(a.text()))
                    acc.putIfAbsent(u, ChapterLink(cleanTitle(a.text()).ifBlank { "Capítulo" }, u))
            }
            add(idData.select("a[href]"))
            var totalPage = doc.select("#indexselect option").size
            if (totalPage == 0) for (sc in doc.select("script")) {
                val m = Regex("totalPage:\\s*(\\d+)").find(sc.data()); if (m != null) { totalPage = m.groupValues[1].toInt(); break }
            }
            val base = url.substringBefore('#').substringBefore('?')
            val failed = ArrayList<Int>()
            for (pg in 2..maxOf(totalPage, 1)) {
                onProgress("Leyendo la lista de capítulos: página $pg de $totalPage (${acc.size} capítulos hasta ahora)…")
                var ok = false
                for (attempt in 1..3) {
                    try {
                        val j = org.json.JSONObject(Http.get("$base?ajax=chapters&page=$pg"))
                        val html = j.optString("html")
                        if (html.isNotBlank()) { add(Jsoup.parseBodyFragment(html, base).select("a[href]")); ok = true; break }
                    } catch (e: Exception) { }
                    try { Thread.sleep(800L * attempt) } catch (e: Exception) { }
                }
                if (!ok) failed += pg
                try { Thread.sleep(250) } catch (e: Exception) { }
            }
            val list = acc.values.toList()
            if (list.size > 1) {
                return info.copy(chapters = list, missing = emptyList(),
                    partial = failed.isNotEmpty(), notes = if (failed.isNotEmpty()) "No pude leer las páginas de la lista: ${failed.joinToString(", ")}" else "")
            }
        }
        var links = extractLinks(doc, selector, h)
        if (selector.isBlank()) links = addSiblings(doc, links, h)
        val firstPages = listingPages(doc, url, links.map { it.url }.toSet()).take(400)
        firstPages.forEachIndexed { i, p ->
            onProgress("Leyendo la lista de capítulos: página ${i + 2} de ${firstPages.size + 1} (${links.size} capítulos hasta ahora)…")
            try {
                links = links + extractLinks(Jsoup.parse(Http.get(p), p), selector, h)
                Thread.sleep(150)
            } catch (e: Exception) { cut = true; log.append("No pude leer ").append(p.takeLast(50)).append(": ").append(e.message).append('\n') }
        }
        // Paginador «Next / Last» de la lista de capítulos.
        run {
            val known = links.map { it.url.substringBefore('#') }.toMutableSet()
            val before = links.size
            links = links + followPager(doc, url, selector, h, known, { cut = true }, onProgress)
            log.append("Paginador «Next»: +").append(links.size - before).append(" capítulos\n")
        }
        // «Lista completa»: página aparte con todos los capítulos (y su propia paginación).
        for (fp in fullListPages(doc, url)) {
            try {
                val d2 = Jsoup.parse(Http.get(fp), fp)
                extraDocs.add(d2)
                var more = extractLinks(d2, selector, h)
                if (selector.isBlank()) more = addSiblings(d2, more, h)
                links = links + more
                for (p in listingPages(d2, fp, links.map { it.url }.toSet()).take(400)) {
                    onProgress("Leyendo la lista completa… (${links.size} capítulos hasta ahora)")
                    try {
                        val d3 = Jsoup.parse(Http.get(p), p)
                        var m3 = extractLinks(d3, selector, h)
                        if (selector.isBlank()) m3 = addSiblings(d3, m3, h)
                        links = links + m3
                        Thread.sleep(150)
                    } catch (e: Exception) { cut = true }
                }
            } catch (e: Exception) { /* se ignora */ }
        }
        links = links.distinctBy { it.url.substringBefore('#') }

        // ¿Faltan capítulos? (la página trae «los primeros y los últimos» y un botón «展開全部 N章», o solo los
        // últimos). Se buscan las direcciones de la lista completa: las que aparecen escritas en los scripts de
        // las páginas leídas y las habituales a partir del número de la novela.
        val expandRe = Regex("(?:展開|展开|點擊展開|点击展开|顯示|显示)全部\\s*(\\d{2,6})\\s*[章话話]")
        val pagesRead = ArrayList<Document>().apply { add(doc); addAll(extraDocs) }
        val expected = pagesRead.mapNotNull { expandRe.find(it.text())?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull()
        fun nums() = links.mapNotNull { chapterNumber(it.title) }
        fun incomplete(): Boolean {
            if (expected != null) return links.size < expected * 0.98
            val n = nums()
            return n.isNotEmpty() && n.min() > 1
        }
        if (selector.isBlank() && incomplete()) {
            val id = Regex("/(?:book|novel|info|xs|ncode|b)/(\\d+)").find(url)?.groupValues?.get(1)
                ?: Regex("/(\\d{3,})(?:\\.html?|/)?$").find(url.substringBefore('?'))?.groupValues?.get(1)
            if (id != null) {
                val root = try { URI(url).let { "${it.scheme}://${it.host}" } } catch (e: Exception) { "" }
                val cands = LinkedHashSet<String>()
                // direcciones escritas en los scripts (AJAX de «expandir todo»)
                val lit = Regex("[\"'](/[^\"'\\s<>]*(?:chapter_?list|catalog|mulu|chapters?|allchapter|getlist)[^\"'\\s<>]*)[\"']", RegexOption.IGNORE_CASE)
                for (d in pagesRead) for (m in lit.findAll(d.html())) {
                    val p = m.groupValues[1]
                    when {
                        p.contains(id) -> cands += root + p
                        p.endsWith("/") -> { cands += "$root$p$id.html"; cands += "$root$p$id"; cands += "$root$p$id/" }
                        else -> { cands += "$root$p/$id.html"; cands += "$root$p/$id" }
                    }
                }
                cands += listOf(
                    "$root/ajax_novels/chapterlist/$id.html", "$root/book/$id/catalog", "$root/book/$id/catalog/",
                    "$root/book/$id/", "$root/txt/$id/", "$root/book/$id/chapters", "$root/novel/$id/chapters",
                    "$root/index/$id/", "$root/$id/",
                )
                for (c in cands.take(14)) {
                    if (c.substringBefore('#').trimEnd('/') == url.substringBefore('#').trimEnd('/')) continue
                    onProgress("Buscando la lista completa de capítulos… (${links.size} hasta ahora)")
                    try {
                        val d2 = Jsoup.parse(Http.get(c), c)
                        var more = extractLinks(d2, selector, h)
                        more = addSiblings(d2, more, h)
                        if (more.size > 1) {
                            links = (links + more).distinctBy { it.url.substringBefore('#') }
                            for (p in listingPages(d2, c, links.map { it.url }.toSet()).take(400)) {
                                try { links = (links + extractLinks(Jsoup.parse(Http.get(p), p), selector, h)).distinctBy { it.url.substringBefore('#') }; Thread.sleep(150) } catch (e: Exception) { }
                            }
                        }
                        Thread.sleep(150)
                    } catch (e: Exception) { /* esa dirección no existe */ }
                    if (!incomplete()) break
                }
            }
        }
        links = fillGaps(links)

        links = orderChapters(links)
        val missing = missingNumbers(links)

        if (links.isEmpty()) links = listOf(ChapterLink(info.title, url)) // URL de un solo capítulo
        return info.copy(chapters = links, missing = missing, partial = cut, notes = if (missing.isNotEmpty()) log.toString().trim() else "")
    }

    private val NEXT_SELECTORS = listOf(
        "a[rel=next]", ".c-pager__item--next", "#next_chap", "a#next_chap", "a.next_chap", "a.next-chap", "a.btn-next",
    )
    private val NEXT_TEXT = Regex(
        "(?i)^\\s*[«‹<]?\\s*(next( chapter| chap\\.?)?|siguiente( cap[ií]tulo)?|下一章|下一[话話節节]|下章|次へ|次の話|次話)\\s*[»›>→]?\\s*$"
    )
    private val FIRST_TEXT = Regex("(?i)(read first|start reading|leer primero|empezar a leer)")

    private fun validHref(href: String, current: String) =
        href.startsWith("http") && href.substringBefore('#') != current.substringBefore('#')

    private fun nextLink(doc: Document, current: String): String? {
        for (sel in NEXT_SELECTORS) {
            val h = doc.selectFirst(sel)?.absUrl("href").orEmpty()
            if (validHref(h, current)) return h
        }
        return doc.select("a[href]")
            .firstOrNull { NEXT_TEXT.matches(it.text()) && validHref(it.absUrl("href"), current) }
            ?.absUrl("href")
    }

    /** Si la URL es la página de la novela, busca el botón "Read first"; si no, usa la URL tal cual. */
    fun resolveStart(url: String): ChapterLink {
        val doc = Jsoup.parse(Http.get(url), url)
        val first = doc.select("a[href]")
            .firstOrNull { FIRST_TEXT.containsMatchIn(it.text()) && it.absUrl("href").startsWith("http") }
            ?.absUrl("href")
        return ChapterLink("", first ?: url)
    }

    fun loadChapter(link: ChapterLink, contentSelector: String): Chapter =
        loadPage(link, contentSelector).chapter

    private val PAGE_NEXT_TEXT = Regex("(?i)^\\s*[«‹<]?\\s*(下一頁|下一页|下页|next page|siguiente p[aá]gina)\\s*[»›>→]?\\s*$")

    /** «123_2.html» y «123.html» son partes del mismo capítulo (misma carpeta y misma raíz). */
    private fun sameSeries(cur: String, nxt: String): Boolean {
        fun parts(u: String): Pair<String, String> {
            val clean = u.substringBefore('#').substringBefore('?')
            val dir = clean.substringBeforeLast('/')
            val name = clean.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[_-]\\d+$"), "")
            return dir to name
        }
        return cur.substringBefore('#') != nxt.substringBefore('#') && parts(cur) == parts(nxt)
    }

    private fun contentParas(doc: Document, sel: String): List<String> {
        val node = (if (sel.isNotBlank()) doc.selectFirst(sel) else null)
            ?: findContent(doc)
            ?: error("No se encontró el contenido")
        node.select("script,style,iframe,ins,nav,form,.adsbygoogle,[class*=advert],[id*=ads]").remove()
        val paras = node.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
        return (if (paras.size >= 3) paras else
            node.wholeText().lines().map { it.trim() }.filter { it.isNotEmpty() })
            .filter { !(it.length < 220 && JUNK.containsMatchIn(it)) }
    }

    fun loadPage(link: ChapterLink, contentSelector: String): PageResult {
        var doc = Jsoup.parse(Http.get(link.url), link.url)
        val first = doc
        val title = if (link.guess || link.title.isBlank()) {
            // Título real desde la página; solo se acepta si parece un título de capítulo.
            doc.select(".chr-text, .chapter-title, .chapter, h1, h2, h3, .tit")
                .map { it.text().trim() }
                .firstOrNull { it.length in 3..150 && CHAPTER_TEXT.containsMatchIn(it) }
                ?: link.title.ifBlank { "Capítulo" }
        } else link.title

        val sel = contentSelector.ifBlank { rule(link.url)?.second ?: "" }
        val all = contentParas(doc, sel).toMutableList()

        // Capítulos partidos en varias páginas («下一頁»): se juntan.
        var cur = link.url
        var guard = 0
        while (guard++ < 15) {
            val np = doc.select("a[href]").firstOrNull {
                PAGE_NEXT_TEXT.matches(it.text()) && sameSeries(cur, it.absUrl("href"))
            }?.absUrl("href") ?: break
            doc = try { Jsoup.parse(Http.get(np), np) } catch (e: Exception) { break }
            cur = np
            val more = try { contentParas(doc, sel) } catch (e: Exception) { break }
            all += more
        }

        if (all.isEmpty()) error("Capítulo vacío")
        return PageResult(Chapter(title, all), nextLink(first, link.url))
    }

    private fun findContent(doc: Document): Element? {
        for (c in CONTENT_CANDIDATES) {
            val e = doc.selectFirst(c)
            if (e != null && (e.select("p").size >= 3 || e.text().length > 200)) return e
        }
        val byP = doc.select("div,article,section")
            .maxByOrNull { el -> el.children().count { it.tagName() == "p" } }
        if (byP != null && byP.children().count { it.tagName() == "p" } >= 3) return byP
        // Sin <p> (texto separado con <br>): el bloque con más texto propio.
        return doc.select("div,article,section,td")
            .maxByOrNull { el -> el.textNodes().sumOf { it.text().trim().length } }
            ?.takeIf { it.textNodes().sumOf { t -> t.text().trim().length } > 200 }
            ?: byP ?: doc.body()
    }
}
