package io.github.invisibleting.shorekeeper

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Muestra en la biblioteca lo que hay en Descargas/Shorekeeper (EPUB, PDF y TXT creados por la app).
 * Cada archivo se importa una sola vez; si cambia de tamaño, se vuelve a importar.
 */
object FolderSync {
    @Volatile private var running = false

    private fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

    /** ¿Ya hay en la biblioteca otra novela con el mismo título? */
    fun hasTwin(n: LibNovel): Boolean = Library.novels.values.any { it.key != n.key && it.inLibrary && norm(it.title) == norm(n.title) && norm(n.title).isNotEmpty() }

    /** Una sola vez: quita los duplicados que entraron desde la carpeta en la versión 0.3.4 a 0.9.0. */
    fun cleanOldTwins() {
        if (Prefs.getString("dedupe1", "") == "1") return
        Prefs.setString("dedupe1", "1")
        for (n in Library.novels.values.toList()) if (n.inLibrary && n.sourceId == "local" && n.path.startsWith("epub:") &&
            Library.novels.values.any { it.key != n.key && it.inLibrary && it.sourceId != "local" && norm(it.title) == norm(n.title) })
            Library.setInLibrary(n.key, false)
    }

    fun scan(ctx: Context): Int {
        cleanOldTwins()
        if (running || !Prefs.getString("folderSync", "1").startsWith("1")) return 0
        running = true
        var n = 0
        try {
            val seen = Prefs.getString("folderSeen", "").split('\n').filter { it.isNotBlank() }.toMutableSet()
            val col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val proj = arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                android.provider.MediaStore.MediaColumns.SIZE)
            ctx.contentResolver.query(col, proj, "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("Download/Shorekeeper/%"), null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0); val name = c.getString(1) ?: continue; val size = c.getLong(2)
                    val low = name.lowercase()
                    if (!(low.endsWith(".epub") || low.endsWith(".pdf") || low.endsWith(".txt"))) continue
                    if (low.contains("para traducir")) continue
                    val sig = "$name|$size"
                    if (sig in seen || size <= 0) continue
                    try {
                        val nv = Importer.import(ctx, android.content.ContentUris.withAppendedId(col, id))
                        // Si es una novela que ya tienes (por ejemplo, un EPUB que exportaste), no se duplica.
                        if (hasTwin(nv)) Library.setInLibrary(nv.key, false) else n++
                    } catch (e: Throwable) { ErrorLog.note("Carpeta Shorekeeper", "$name: ${e.message}") }
                    seen += sig
                }
            }
            Prefs.setString("folderSeen", seen.joinToString("\n"))
        } catch (e: Throwable) { ErrorLog.record("Revisar carpeta Shorekeeper", e) } finally { running = false }
        return n
    }
}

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
        val low = name.lowercase()
        return when {
            low.endsWith(".epub") -> importEpub(ctx, uri, name)
            low.endsWith(".pdf") -> importPdf(ctx, uri, name)
            else -> importTxt(ctx, uri, name)
        }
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
        val navIds = opf.select("manifest > item[properties~=nav]").map { it.attr("id") }.toSet()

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
        val cover3 = opf.selectFirst("manifest > item[properties~=cover-image]")?.attr("id")
        (manifest[coverId] ?: manifest[cover3] ?: manifest.values.firstOrNull { it.second.startsWith("image/") && it.first.contains("cover", true) })?.let {
            coverBytes = files[resolve(opfPath, it.first)]
        }
        for (ref in opf.select("spine > itemref")) {
            if (ref.attr("idref") in navIds) continue
            val (href, type) = manifest[ref.attr("idref")] ?: continue
            if (!type.contains("html")) continue
            val p = resolve(opfPath, href)
            val html = files[p]?.toString(Charsets.UTF_8) ?: continue
            val doc = Jsoup.parse(html)
            val paras = htmlToParagraphs(doc.body()?.html().orEmpty(), "").filter { !it.startsWith(IMG) }
            if (paras.isEmpty() || paras.sumOf { it.length } < 40) continue
            val chTitle = tocTitles[p] ?: doc.selectFirst("h1, h2, h3, title")?.text()?.ifBlank { null } ?: "${chapters.size + 1}"
            // Páginas que no son capítulos: portada, índice, sinopsis o una lista de enlaces.
            if (NOT_CHAPTER.matches(chTitle.trim())) continue
            val links = doc.select("a[href]")
            if (links.size >= 5 && links.sumOf { it.text().length } > 0.6 * paras.sumOf { it.length }) continue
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

    private val NOT_CHAPTER = Regex("(?i)(índice|indice|index|contents|table of contents|tabla de contenidos?|toc|portada|cover|title page|página de título|sinopsis|synopsis|resumen|目录|目錄)")
    private val CHAPTER_LINE = Regex("^\\s*(chapter|cap[ií]tulo|cap\\.|第.{1,8}[章回节節]|episode|parte|part)(\\s|\\d|[:.\\-–—]|$).{0,80}$", RegexOption.IGNORE_CASE)

    private fun importTxt(ctx: Context, uri: Uri, fileName: String): LibNovel {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        return importText(fileName.substringBeforeLast('.'), bytes.toString(Charsets.UTF_8), "txt:" + sha(fileName + bytes.size), null)
    }

    /** Texto pegado por el usuario: se guarda como libro local para leerlo o escucharlo. */
    fun importPasted(title: String, text: String): LibNovel =
        importText(title.ifBlank { text.trim().lineSequence().firstOrNull()?.take(60) ?: L("Texto", "Text") }, text,
            "paste:" + sha(text.take(5000) + System.currentTimeMillis()), null)

    /** Convierte texto en capítulos (detecta «Capítulo…», «Chapter…», 第…章) y lo guarda. */
    fun importText(title: String, raw: String, path: String, cover: String?): LibNovel {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').lines()
        val key = novelKey("local", path)
        val chapters = ArrayList<ChapterState>()
        var curTitle = title
        var cur = ArrayList<String>()
        fun flush() {
            val paras = cur.map { it.trim() }.filter { it.isNotEmpty() }
            if (paras.isNotEmpty()) {
                val p = "local:txt:${chapters.size}"
                Library.saveText(key, p, paras)
                chapters += ChapterState(curTitle, p, downloaded = true)
            }
            cur = ArrayList()
        }
        for (l in lines) {
            if (l.length < 90 && CHAPTER_LINE.matches(l)) { flush(); curTitle = l.trim() } else cur += l
            // Textos sin capítulos: se parten cada ~400 líneas para que el lector vaya fluido.
            if (cur.count { it.isNotBlank() } >= 400) { flush(); curTitle = "${curTitle.substringBefore(" ·")} · ${chapters.size + 1}" }
        }
        flush()
        require(chapters.isNotEmpty()) { L("El texto está vacío", "The text is empty") }
        return finish(key, path, title, "", "", cover, chapters)
    }

    /** PDF: extrae el texto, une las líneas cortadas en párrafos y usa la primera página como portada. */
    private fun importPdf(ctx: Context, uri: Uri, fileName: String): LibNovel {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx.applicationContext)
        val text = ctx.contentResolver.openInputStream(uri)!!.use { input ->
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(input).use { doc ->
                com.tom_roush.pdfbox.text.PDFTextStripper().apply { sortByPosition = true }.getText(doc)
            }
        }
        require(text.any { it.isLetterOrDigit() }) {
            L("Este PDF no tiene texto (puede ser solo imágenes escaneadas)", "This PDF has no text (it may be scanned images only)")
        }
        // Une líneas cortadas por el ancho de página: un párrafo termina en punto o en línea vacía.
        val sb = StringBuilder()
        val ends = ".!?:\"”’»」』)。！？…"
        for (line in text.lines()) {
            val t = line.trim()
            if (t.isEmpty()) { sb.append("\n\n"); continue }
            if (t.length < 90 && CHAPTER_LINE.matches(t)) { sb.append("\n").append(t).append("\n"); continue }
            if (t.all { it.isDigit() }) continue          // números de página
            sb.append(t)
            sb.append(if (t.last() in ends) "\n" else if (t.endsWith("-")) "" else " ")
        }
        val path = "pdf:" + sha(fileName + text.length)
        val key = novelKey("local", path)
        var cover: String? = null
        try {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { r ->
                    r.openPage(0).use { page ->
                        val bmp = android.graphics.Bitmap.createBitmap(page.width * 2, page.height * 2, android.graphics.Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val f = File(Library.dir(key), "cover.jpg")
                        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
                        cover = Uri.fromFile(f).toString()
                    }
                }
            }
        } catch (e: Exception) { ErrorLog.note("Portada PDF", e.message ?: "") }
        return importText(fileName.substringBeforeLast('.'), sb.toString(), path, cover)
    }

    private fun finish(key: String, path: String, title: String, author: String, summary: String, cover: String?, chapters: List<ChapterState>): LibNovel {
        Library.upsert("local", path, NovelDetails(title, author, cover, summary, chapters = chapters.map { ChapterRef(it.name, it.path) }))
        Library.saveChapters(key, chapters)
        Library.setInLibrary(key, true)
        return Library.get(key)!!
    }
}
