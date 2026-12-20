package io.github.invisibleting.shorekeeper

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipInputStream

/** Importa EPUB o TXT del teléfono como novelas locales (todo queda guardado para leer sin conexión). */
object Importer {
    private fun displayName(ctx: Context, uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "libro"
        }
        return uri.lastPathSegment ?: "libro"
    }

    fun import(ctx: Context, uri: Uri): LibNovel {
        val name = displayName(ctx, uri)
        return if (name.lowercase().endsWith(".epub")) importEpub(ctx, uri, name) else importTxt(ctx, uri, name)
    }

    private fun resolve(base: String, href: String): String {
        val parts = (base.substringBeforeLast('/', "") + "/" + href.substringBefore('#')).split('/')
        val out = ArrayList<String>()
        for (p in parts) {
            if (p == "" || p == ".") continue
            if (p == "..") { if (out.isNotEmpty()) out.removeAt(out.size - 1) } else out.add(p)
        }
        return out.joinToString("/")
    }

    private fun importEpub(ctx: Context, uri: Uri, fileName: String): LibNovel {
        val files = HashMap<String, ByteArray>()
        ctx.contentResolver.openInputStream(uri)!!.use { input ->
            ZipInputStream(input).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (!e.isDirectory) files[e.name] = z.readBytes()
                }
            }
        }
        val container = files["META-INF/container.xml"]?.toString(Charsets.UTF_8) ?: error(L("EPUB sin container.xml", "EPUB missing container.xml"))
        val opfPath = Jsoup.parse(container, "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path")
            ?: error(L("EPUB sin OPF", "EPUB missing OPF"))
        val opf = Jsoup.parse(files[opfPath]?.toString(Charsets.UTF_8) ?: error("OPF"), "", Parser.xmlParser())
        val title = opf.selectFirst("dc|title, title")?.text()?.ifBlank { null } ?: fileName.substringBeforeLast('.')
        val author = opf.selectFirst("dc|creator, creator")?.text().orEmpty()
        val summary = opf.selectFirst("dc|description, description")?.text()?.let { Jsoup.parse(it).text() }.orEmpty()
        val manifest = opf.select("manifest > item").associate { it.attr("id") to (it.attr("href") to it.attr("media-type")) }

        // Títulos desde el índice (toc.ncx o nav.xhtml) cuando existen.
        val tocTitles = HashMap<String, String>()
        manifest.values.firstOrNull { it.second == "application/x-dtbncx+xml" }?.let { (href, _) ->
            val p = resolve(opfPath, href)
            files[p]?.let { b ->
                Jsoup.parse(b.toString(Charsets.UTF_8), "", Parser.xmlParser()).select("navPoint").forEach { np ->
                    val src = np.selectFirst("content")?.attr("src") ?: return@forEach
                    val label = np.selectFirst("navLabel text")?.text().orEmpty()
                    if (label.isNotBlank()) tocTitles.putIfAbsent(resolve(p, src), label)
                }
            }
        }

        val key = novelKey("local", "epub:" + sha(fileName + files.size))
        val chapters = ArrayList<ChapterState>()
        var coverBytes: ByteArray? = null
        val coverId = opf.selectFirst("meta[name=cover]")?.attr("content")
        (manifest[coverId] ?: manifest.values.firstOrNull { it.second.startsWith("image/") && it.first.contains("cover", true) })?.let {
            coverBytes = files[resolve(opfPath, it.first)]
        }
        for (ref in opf.select("spine > itemref")) {
            val (href, type) = manifest[ref.attr("idref")] ?: continue
            if (!type.contains("html")) continue
            val p = resolve(opfPath, href)
            val html = files[p]?.toString(Charsets.UTF_8) ?: continue
            val doc = Jsoup.parse(html)
            val paras = htmlToParagraphs(doc.body()?.html().orEmpty(), "").filter { !it.startsWith(IMG) }
            if (paras.isEmpty() || paras.sumOf { it.length } < 40) continue
            val chTitle = tocTitles[p] ?: doc.selectFirst("h1, h2, h3, title")?.text()?.ifBlank { null } ?: "${chapters.size + 1}"
            val path = "local:$p"
            Library.saveText(key, path, paras)
            chapters += ChapterState(chTitle, path, downloaded = true)
        }
        require(chapters.isNotEmpty()) { L("No encontré capítulos en el EPUB", "No chapters found in the EPUB") }
        var cover: String? = null
        coverBytes?.let { b ->
            val f = File(Library.dir(key), "cover.jpg"); f.writeBytes(b); cover = Uri.fromFile(f).toString()
        }
        return finish(key, "epub:" + sha(fileName + files.size), title, author, summary, cover, chapters)
    }

    private val CHAPTER_LINE = Regex("^\\s*(chapter|cap[ií]tulo|cap\\.|第.{1,8}[章回节節]|episode|parte|part)\\b?.{0,80}$", RegexOption.IGNORE_CASE)

    private fun importTxt(ctx: Context, uri: Uri, fileName: String): LibNovel {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val text = bytes.toString(Charsets.UTF_8).replace("\r\n", "\n")
        val lines = text.lines()
        val key = novelKey("local", "txt:" + sha(fileName + bytes.size))
        val chapters = ArrayList<ChapterState>()
        var curTitle = fileName.substringBeforeLast('.')
        var cur = ArrayList<String>()
        fun flush() {
            val paras = cur.map { it.trim() }.filter { it.isNotEmpty() }
            if (paras.isNotEmpty()) {
                val path = "local:txt:${chapters.size}"
                Library.saveText(key, path, paras)
                chapters += ChapterState(curTitle, path, downloaded = true)
            }
            cur = ArrayList()
        }
        for (l in lines) {
            if (l.length < 90 && CHAPTER_LINE.matches(l)) { flush(); curTitle = l.trim() } else cur += l
            // Archivos sin capítulos: se parten cada ~400 líneas para que el lector vaya fluido.
            if (cur.count { it.isNotBlank() } >= 400) { flush(); curTitle = "${curTitle.substringBefore(" ·")} · ${chapters.size + 1}" }
        }
        flush()
        require(chapters.isNotEmpty()) { L("El archivo está vacío", "The file is empty") }
        return finish(key, "txt:" + sha(fileName + bytes.size), fileName.substringBeforeLast('.'), "", "", null, chapters)
    }

    private fun finish(key: String, path: String, title: String, author: String, summary: String, cover: String?, chapters: List<ChapterState>): LibNovel {
        Library.upsert("local", path, NovelDetails(title, author, cover, summary, chapters = chapters.map { ChapterRef(it.name, it.path) }))
        Library.saveChapters(key, chapters)
        Library.setInLibrary(key, true)
        return Library.get(key)!!
    }
}
