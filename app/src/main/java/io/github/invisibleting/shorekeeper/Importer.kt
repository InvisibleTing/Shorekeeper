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

    /** «(101-200)» al final del nombre: es una parte de la novela. */
    val PART = Regex("\\s*\\((\\d+)\\s*[-–]\\s*(\\d+)\\)\\s*$")

    fun norm(t: String) = t.replace(PART, "").lowercase().filter { it.isLetterOrDigit() }

    /**
     * ¿Ya está esta novela en la biblioteca? Con la original de internet basta el mismo título; entre
     * archivos, además, deben compartir capítulos: «1-100» y «101-200» son partes distintas y se ven las dos.
     */
    fun hasTwin(n: LibNovel): Boolean {
        val t = norm(n.title)
        if (t.isEmpty()) return false
        val mine by lazy { Library.chapters(n.key).mapTo(HashSet()) { it.name.trim().lowercase() } }
        return Library.novels.values.toList().any { o ->
            o.key != n.key && o.inLibrary && norm(o.title) == t && (o.sourceId != "local" ||
                Library.chapters(o.key).let { l -> l.isNotEmpty() && mine.isNotEmpty() && l.count { it.name.trim().lowercase() in mine } * 2 >= minOf(l.size, mine.size) })
        }
    }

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
                        LibFolders.tag(nv, "sk")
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

/**
 * Carpetas del teléfono (o de la tarjeta SD) que el usuario eligió en el selector de Android.
 * Se importan los EPUB, PDF y TXT que contienen (también en subcarpetas) y, cada vez que se abre
 * la Biblioteca, se añaden solos los archivos nuevos. Cada archivo entra una sola vez; si cambia
 * de tamaño, se vuelve a importar.
 */
object FolderImport {
    private const val KEY = "importFolders"
    private const val SEEN = "importFolderSeen"
    @Volatile private var running = false
    val busy: Boolean get() = running

    class Result(val added: Int, val skipped: Int, val failed: Int, val found: Int)

    fun folders(): List<Uri> = Prefs.getString(KEY, "").split('\n').filter { it.isNotBlank() }.map { Uri.parse(it) }

    /** Olvida qué archivos de esa carpeta ya se revisaron, para volver a detectarlos todos. */
    fun forget(uri: Uri) {
        Prefs.setString(SEEN, Prefs.getString(SEEN, "").split('\n').filter { it.isNotBlank() && !it.startsWith(uri.toString() + "|") }.joinToString("\n"))
    }

    /** Nombre legible de la carpeta: «Novelas/Xianxia», o «SD · Novelas» si está en la tarjeta. */
    fun label(uri: Uri): String {
        val id = try { android.provider.DocumentsContract.getTreeDocumentId(uri) } catch (_: Exception) { return uri.toString() }
        val vol = id.substringBefore(':', "")
        val path = id.substringAfter(':', id).trim('/')
        val name = path.ifBlank { L("Almacenamiento", "Storage") }
        return if (vol.isEmpty() || vol == "primary" || vol == "home") name else "SD · $name"
    }

    /** Guarda el permiso de la carpeta: leer y, si Android lo dio, también borrar archivos de ella. */
    fun grant(ctx: Context, uri: Uri) {
        val read = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
        try { ctx.contentResolver.takePersistableUriPermission(uri, read or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        catch (_: Exception) { try { ctx.contentResolver.takePersistableUriPermission(uri, read) } catch (e: Exception) { ErrorLog.record("Guardar permiso de carpeta", e) } }
    }

    /** Olvida un archivo borrado, para que vuelva a entrar si lo guardas otra vez. */
    fun forgetFile(docId: String) {
        Prefs.setString(SEEN, Prefs.getString(SEEN, "").split('\n').filter { it.isNotBlank() && it.substringBeforeLast('|').substringAfter('|') != docId }.joinToString("\n"))
    }

    fun add(ctx: Context, uri: Uri) {
        grant(ctx, uri)
        val list = folders().map { it.toString() }
        if (uri.toString() !in list) Prefs.setString(KEY, (list + uri.toString()).joinToString("\n"))
    }

    fun remove(ctx: Context, uri: Uri, keepPermission: Boolean = false) {
        // Si quedan novelas de esa carpeta que se leen desde el archivo original, se conserva el permiso
        // (sin él dejarían de abrirse).
        if (!keepPermission) try {
            val w = ctx.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
            ctx.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                (if (w) android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0))
        } catch (_: Exception) { }
        Prefs.setString(KEY, folders().map { it.toString() }.filter { it != uri.toString() }.joinToString("\n"))
        // Se olvida lo visto de esa carpeta: si se vuelve a añadir, se revisa entera.
        Prefs.setString(SEEN, Prefs.getString(SEEN, "").split('\n').filter { it.isNotBlank() && !it.startsWith(uri.toString() + "|") }.joinToString("\n"))
    }

    class Doc(val uri: Uri, val name: String, val size: Long, val docId: String)

    /** Busca los EPUB, PDF y TXT de la carpeta y sus subcarpetas (hasta 8 niveles). */
    fun list(ctx: Context, tree: Uri): List<Doc> {
        val out = ArrayList<Doc>()
        val proj = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            android.provider.DocumentsContract.Document.COLUMN_SIZE,
        )
        fun walk(parentId: String, depth: Int) {
            if (depth > 8 || out.size >= 3000) return
            val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
            ctx.contentResolver.query(children, proj, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    if (name.startsWith(".")) continue
                    if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) { walk(id, depth + 1); continue }
                    val low = name.lowercase()
                    if (!(low.endsWith(".epub") || low.endsWith(".pdf") || low.endsWith(".txt"))) continue
                    if (low.contains("para traducir")) continue
                    val size = if (c.isNull(3)) 0L else c.getLong(3)
                    out += Doc(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id), name, size, id)
                }
            }
        }
        walk(android.provider.DocumentsContract.getTreeDocumentId(tree), 0)
        return out.sortedBy { it.name.lowercase() }
    }

    /**
     * Importa lo nuevo de [only] (o de todas las carpetas guardadas).
     * [progress] recibe (hechos, total, nombre del archivo).
     */
    fun scan(ctx: Context, only: Uri? = null, progress: (Int, Int, String) -> Unit = { _, _, _ -> }): Result {
        if (running) return Result(0, 0, 0, 0)
        running = true
        var added = 0; var skipped = 0; var failed = 0; var found = 0
        try {
            val seen = Prefs.getString(SEEN, "").split('\n').filter { it.isNotBlank() }.toMutableSet()
            for (tree in (if (only != null) listOf(only) else folders())) {
                val docs = try { list(ctx, tree) } catch (e: Exception) {
                    // Sin permiso (la carpeta se borró o se movió): se anota y se sigue con las demás.
                    ErrorLog.note("Carpeta de novelas", "${label(tree)}: ${e.message}"); failed++; continue
                }
                found += docs.size
                val todo = docs.filter { "$tree|${it.docId}|${it.size}" !in seen }
                skipped += docs.size - todo.size
                todo.forEachIndexed { i, d ->
                    progress(i, todo.size, d.name)
                    try {
                        val nv = Importer.import(ctx, d.uri)
                        LibFolders.tag(nv, tree.toString())
                        // Si ya la tienes (por ejemplo, la descargaste desde un sitio), no se duplica.
                        if (FolderSync.hasTwin(nv)) { Library.setInLibrary(nv.key, false); skipped++ } else added++
                        seen += "$tree|${d.docId}|${d.size}"
                    } catch (e: Throwable) {
                        failed++
                        ErrorLog.note("Carpeta de novelas", "${d.name}: ${e.message ?: e.javaClass.simpleName}")
                        // Uno que no se pudo leer no se reintenta en cada apertura (sí si cambia de tamaño).
                        seen += "$tree|${d.docId}|${d.size}"
                    }
                    Prefs.setString(SEEN, seen.joinToString("\n"))
                }
            }
            Prefs.setString(SEEN, seen.joinToString("\n"))
        } catch (e: Throwable) { ErrorLog.record("Importar carpeta", e) } finally { running = false }
        return Result(added, skipped, failed, found)
    }
}

/**
 * Carpetas que se ven en la Biblioteca: «Shorekeeper» (Descargas/Shorekeeper) siempre primero,
 * y después cada carpeta que elegiste. Quitar una carpeta o una novela solo la saca de la app:
 * los archivos del teléfono no se tocan.
 */
object LibFolders {
    class Folder(val id: String, val label: String, val origins: Set<String>, val uris: List<Uri>, val isShorekeeper: Boolean)

    private fun lastName(label: String) = label.substringAfterLast('/').substringAfterLast("· ").trim()

    /** Última revisión automática de las carpetas. */
    @Volatile var lastAuto = 0L

    fun syncOn() = Prefs.getString("folderSync", "1").startsWith("1")

    fun all(): List<Folder> {
        val picked = FolderImport.folders()
        val (skPicked, others) = picked.partition { lastName(FolderImport.label(it)).equals("Shorekeeper", true) }
        val out = ArrayList<Folder>()
        if (syncOn() || skPicked.isNotEmpty())
            out += Folder("sk", "Shorekeeper", setOf("sk") + skPicked.map { it.toString() }, skPicked, true)
        for (u in others) out += Folder(u.toString(), lastName(FolderImport.label(u)).ifBlank { FolderImport.label(u) }, setOf(u.toString()), listOf(u), false)
        return out
    }

    /** Anota de qué carpeta vino la novela (y, si era un duplicado, también la que ya tenías). */
    fun tag(nv: LibNovel, origin: String) {
        Library.update(nv.key) { it.copy(origin = origin) }
        val t = nv.title.lowercase().filter { it.isLetterOrDigit() }
        if (t.isEmpty()) return
        for (o in Library.novels.values.toList()) if (o.key != nv.key && o.inLibrary && o.origin.isEmpty() &&
            o.title.lowercase().filter { it.isLetterOrDigit() } == t) Library.update(o.key) { it.copy(origin = origin) }
    }

    /**
     * Quita la carpeta de la app. Si [withNovels], también quita sus novelas de la biblioteca
     * (solo las que vinieron como archivo; las de sitios web se quedan). Nada se borra del teléfono.
     */
    fun remove(ctx: Context, f: Folder, withNovels: Boolean) {
        if (f.isShorekeeper) { Prefs.setString("folderSync", "0"); Prefs.setString("folderSeen", "") }
        for (u in f.uris) FolderImport.remove(ctx, u, keepPermission = !withNovels)
        for (n in Library.novels.values.toList()) if (n.origin in f.origins) {
            if (withNovels && n.sourceId == "local") Library.remove(n.key) else Library.update(n.key) { it.copy(origin = "") }
        }
    }

    /** Claves posibles de una novela importada como copia (TXT y EPUB); el PDF no se puede saber sin leerlo entero. */
    private fun keysFor(ctx: Context, uri: Uri, name: String, size: Long, epubs: Boolean): List<String> {
        val low = name.lowercase()
        return try {
            when {
                low.endsWith(".txt") -> listOf(novelKey("local", "txt:" + sha(name + size)))
                low.endsWith(".epub") && epubs -> {
                    val names = HashSet<String>()
                    ctx.contentResolver.openInputStream(uri)!!.use { i ->
                        ZipInputStream(i).use { z -> while (true) { val e = z.nextEntry ?: break; if (!e.isDirectory) names += e.name } }
                    }
                    listOf(novelKey("local", "epub:" + sha(name + names.size)))
                }
                else -> emptyList()
            }
        } catch (_: Throwable) { emptyList() }
    }

    /** Una sola vez: averigua de qué carpeta vinieron las novelas importadas antes de la 0.9.7. */
    fun backfill(ctx: Context) {
        if (Prefs.getString("originFill1", "") == "1") return
        try {
            val trees = FolderImport.folders().map { it.toString() }
            fun setIfEmpty(key: String, o: String) { if (Library.get(key)?.origin?.isEmpty() == true) Library.update(key) { it.copy(origin = o) } }
            // Las que se leen desde el archivo original: la dirección dice de dónde son.
            for (n in Library.novels.values.toList()) if (n.sourceId == "local" && n.origin.isEmpty() && n.path.startsWith("ref:")) {
                val u = n.path.removePrefix("ref:").substringBeforeLast('!')
                when {
                    u.startsWith("content://media/external/downloads") -> setIfEmpty(n.key, "sk")
                    else -> trees.firstOrNull { u.startsWith("$it/document/") }?.let { setIfEmpty(n.key, it) }
                }
            }
            // Las copiadas dentro de la app: se reconocen por nombre y tamaño.
            val loose = Library.novels.values.filter { it.sourceId == "local" && it.origin.isEmpty() }
            val epubs = loose.any { it.path.startsWith("epub:") }
            if (epubs || loose.any { it.path.startsWith("txt:") }) {
                val col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val proj = arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                    android.provider.MediaStore.MediaColumns.SIZE)
                ctx.contentResolver.query(col, proj, "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("Download/Shorekeeper/%"), null)?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        for (k in keysFor(ctx, android.content.ContentUris.withAppendedId(col, c.getLong(0)), name, c.getLong(2), epubs)) setIfEmpty(k, "sk")
                    }
                }
                for (t in FolderImport.folders()) {
                    val docs = try { FolderImport.list(ctx, t) } catch (_: Exception) { continue }
                    for (d in docs) for (k in keysFor(ctx, d.uri, d.name, d.size, epubs)) setIfEmpty(k, t.toString())
                }
            }
        } catch (e: Throwable) { ErrorLog.record("Carpetas de las novelas", e) }
        Prefs.setString("originFill1", "1")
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
        LinkedFiles.keep(ctx, uri)
        val n = when {
            low.endsWith(".epub") -> importEpub(ctx, uri, name)
            low.endsWith(".pdf") -> importPdf(ctx, uri, name)
            else -> importTxt(ctx, uri, name)
        }
        // Se recuerda de qué archivo salió, para poder borrarlo desde la app.
        Library.update(n.key) { it.copy(file = uri.toString()) }
        return Library.get(n.key) ?: n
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
                    // Letras, audio y video no se usan: no se cargan en memoria (solo cuentan como archivo).
                    if (!e.isDirectory) files[e.name] = if (e.name.substringAfterLast('.').lowercase() in UNUSED) ByteArray(0) else z.readBytes()
                }
            }
        }
        val container = files["META-INF/container.xml"]?.toString(Charsets.UTF_8) ?: error(L("EPUB sin container.xml", "EPUB missing container.xml"))
        val opfPath = Jsoup.parse(container, "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path")
            ?: error(L("EPUB sin OPF", "EPUB missing OPF"))
        val opf = Jsoup.parse(entry(files, opfPath)?.toString(Charsets.UTF_8) ?: error("OPF"), "", Parser.xmlParser())
        val title = opf.selectFirst("dc|title, title")?.text()?.ifBlank { null }
            // Un archivo «Novela (101-200).epub» conserva el rango en el título, para distinguir las partes.
            ?.let { t -> if (FolderSync.PART.containsMatchIn(t)) t else t + (FolderSync.PART.find(fileName.substringBeforeLast('.'))?.let { " (${it.groupValues[1]}-${it.groupValues[2]})" } ?: "") }
            ?: fileName.substringBeforeLast('.')
        val author = opf.selectFirst("dc|creator, creator")?.text().orEmpty()
        val summary = opf.selectFirst("dc|description, description")?.text()?.let { Jsoup.parse(it).text() }.orEmpty()
        val manifest = opf.select("manifest > item").associate { it.attr("id") to (it.attr("href") to it.attr("media-type")) }
        val navIds = opf.select("manifest > item[properties~=nav]").map { it.attr("id") }.toSet()

        // Títulos desde el índice (toc.ncx o nav.xhtml) cuando existen.
        val tocTitles = HashMap<String, String>()
        manifest.values.firstOrNull { it.second == "application/x-dtbncx+xml" }?.let { (href, _) ->
            val p = real(files, resolve(opfPath, href)) ?: return@let
            files[p]?.let { b ->
                Jsoup.parse(b.toString(Charsets.UTF_8), "", Parser.xmlParser()).select("navPoint").forEach { np ->
                    val src = np.selectFirst("content")?.attr("src") ?: return@forEach
                    val label = np.selectFirst("navLabel text")?.text().orEmpty()
                    if (label.isNotBlank()) real(files, resolve(p, src))?.let { tocTitles.putIfAbsent(it, label) }
                }
            }
        }

        val key = novelKey("local", "epub:" + sha(fileName + files.size))
        // Modo «leer desde el archivo original»: no se copia el texto, solo se recuerda dónde está.
        val link = LinkedFiles.enabled
        val chapters = ArrayList<ChapterState>()
        val coverBytes = findCover(opf, opfPath, manifest) { entry(files, it) }
        for (ref in opf.select("spine > itemref")) {
            if (ref.attr("idref") in navIds) continue
            val (href, type) = manifest[ref.attr("idref")] ?: continue
            if (!type.contains("html")) continue
            val p = real(files, resolve(opfPath, href)) ?: continue
            val html = files[p]?.toString(Charsets.UTF_8) ?: continue
            val doc = Jsoup.parse(html)
            val paras = htmlToParagraphs(doc.body()?.html().orEmpty(), "").filter { !it.startsWith(IMG) }
            if (paras.isEmpty() || paras.sumOf { it.length } < 40) continue
            val chTitle = tocTitles[p] ?: doc.selectFirst("h1, h2, h3, title")?.text()?.ifBlank { null } ?: "${chapters.size + 1}"
            // Páginas que no son capítulos: portada, índice, sinopsis o una lista de enlaces.
            if (NOT_CHAPTER.matches(chTitle.trim())) continue
            val links = doc.select("a[href]")
            if (links.size >= 5 && links.sumOf { it.text().length } > 0.6 * paras.sumOf { it.length }) continue
            val path = if (link) LinkedFiles.path(uri, p) else "local:$p"
            if (!link) Library.saveText(key, path, paras)
            chapters += ChapterState(chTitle, path, downloaded = true)
        }
        require(chapters.isNotEmpty()) { L("No encontré capítulos en el EPUB", "No chapters found in the EPUB") }
        var cover: String? = null
        coverBytes?.let { b ->
            val f = File(Library.dir(key), "cover.jpg"); f.writeBytes(b); cover = Uri.fromFile(f).toString()
        }
        return finish(key, "epub:" + sha(fileName + files.size), title, author, summary, cover, chapters)
    }

    /** El nombre verdadero de un archivo del EPUB, aunque el índice lo escriba con %20, otras mayúsculas o las tildes de otra forma. */
    private fun real(files: Map<String, ByteArray>, path: String): String? {
        if (path in files) return path
        val dec = try { java.net.URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { path }
        if (dec in files) return dec
        fun flat(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC).lowercase()
        val a = flat(path); val b = flat(dec)
        return files.keys.firstOrNull { val k = flat(it); k == a || k == b }
    }
    private fun entry(files: Map<String, ByteArray>, path: String): ByteArray? = real(files, path)?.let { files[it] }

    /**
     * Portada del EPUB. Prueba, en orden: la que indica el OPF (EPUB 2 y 3), la de <guide>, la imagen
     * de la primera página (suele ser la portada, con <img> o <svg><image>) y una imagen llamada «cover».
     */
    private fun findCover(opf: org.jsoup.nodes.Document, opfPath: String, manifest: Map<String, Pair<String, String>>,
                          read: (String) -> ByteArray?): ByteArray? {
        fun img(href: String?, base: String = opfPath): ByteArray? {
            if (href.isNullOrBlank()) return null
            val b = read(resolve(base, href)) ?: return null
            return b.takeIf { it.size > 200 }
        }
        fun firstImageOf(pageHref: String?): ByteArray? {
            if (pageHref.isNullOrBlank()) return null
            val page = resolve(opfPath, pageHref)
            val html = read(page)?.toString(Charsets.UTF_8) ?: return null
            val doc = Jsoup.parse(html, "", Parser.xmlParser())
            val src = doc.selectFirst("img[src]")?.attr("src")
                ?: doc.select("image").firstNotNullOfOrNull { it.attr("xlink:href").ifBlank { it.attr("href") }.ifBlank { null } }
            return src?.let { img(it, page) }
        }
        val metaCover = opf.selectFirst("meta[name=cover]")?.attr("content")
        val ids = listOfNotNull(metaCover, opf.selectFirst("manifest > item[properties~=cover-image]")?.attr("id"))
        for (id in ids) {
            manifest[id]?.let { (href, type) -> if (type.startsWith("image/")) img(href)?.let { return it } else firstImageOf(href)?.let { return it } }
        }
        // A veces «content» trae la ruta de la imagen en vez del id.
        if (metaCover != null && metaCover.contains('.')) img(metaCover)?.let { return it }
        firstImageOf(opf.selectFirst("guide > reference[type=cover]")?.attr("href"))?.let { return it }
        manifest.values.firstOrNull { it.second.startsWith("image/") && it.first.contains("cover", true) }?.let { img(it.first)?.let { b -> return b } }
        opf.selectFirst("spine > itemref")?.attr("idref")?.let { manifest[it] }?.let { firstImageOf(it.first)?.let { b -> return b } }
        return null
    }

    /**
     * Novelas EPUB que entraron sin portada (enlazadas al archivo original): se busca otra vez en el archivo.
     * Se intenta una sola vez por novela.
     */
    fun repairCovers(ctx: Context): Int {
        val tried = Prefs.getString("coverRepair", "").split('\n').filter { it.isNotBlank() }.toMutableSet()
        var fixed = 0
        for (n in Library.novels.values.toList()) {
            if (n.sourceId != "local" || !n.path.startsWith("epub:") || n.key in tried) continue
            val coverOk = n.cover?.let { c -> !c.startsWith("file:") || File(Uri.parse(c).path ?: "").let { it.exists() && it.length() > 0 } } ?: false
            if (coverOk) continue
            tried += n.key
            val ref = Library.chapters(n.key).firstOrNull { it.path.startsWith("ref:") }?.path ?: continue
            val rest = ref.removePrefix("ref:")
            val uri = Uri.parse(rest.substring(0, rest.lastIndexOf('!')))
            try {
                val files = HashMap<String, ByteArray>()
                ctx.contentResolver.openInputStream(uri)!!.use { input ->
                    ZipInputStream(input).use { z ->
                        while (true) {
                            val e = z.nextEntry ?: break
                            if (!e.isDirectory) files[e.name] = z.readBytes()
                        }
                    }
                }
                val container = files["META-INF/container.xml"]?.toString(Charsets.UTF_8) ?: continue
                val opfPath = Jsoup.parse(container, "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path") ?: continue
                val opf = Jsoup.parse(files[opfPath]?.toString(Charsets.UTF_8) ?: continue, "", Parser.xmlParser())
                val manifest = opf.select("manifest > item").associate { it.attr("id") to (it.attr("href") to it.attr("media-type")) }
                val b = findCover(opf, opfPath, manifest) { entry(files, it) } ?: continue
                val f = File(Library.dir(n.key), "cover.jpg"); f.writeBytes(b)
                Library.setCover(n.key, Uri.fromFile(f).toString())
                fixed++
            } catch (e: Throwable) { ErrorLog.note("Portada EPUB", "${n.title}: ${e.message}") }
        }
        Prefs.setString("coverRepair", tried.joinToString("\n"))
        return fixed
    }

    private val UNUSED = setOf("ttf", "otf", "woff", "woff2", "mp3", "m4a", "mp4", "ogg", "wav", "webm")
    private val NOT_CHAPTER = Regex("(?i)(índice|indice|index|contents|table of contents|tabla de contenidos?|toc|portada|cover|title page|página de título|sinopsis|synopsis|resumen|目录|目錄)")
    private val CHAPTER_LINE = Regex("^\\s*(chapter|cap[ií]tulo|cap\\.|第.{1,8}[章回节節]|episode|parte|part)(\\s|\\d|[:.\\-–—]|$).{0,80}$", RegexOption.IGNORE_CASE)

    private fun importTxt(ctx: Context, uri: Uri, fileName: String): LibNovel {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        return importText(fileName.substringBeforeLast('.'), TextCodec.decode(bytes), "txt:" + sha(fileName + bytes.size), null)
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
        Library.setInLibrary(key, true)
        return Library.get(key)!!
    }
}


/**
 * Lectura desde el archivo original, como Moon+ Reader: el EPUB no se copia; cada capítulo se lee
 * del archivo cuando se abre. Ruta de cada capítulo: «ref:<uri del archivo>!<entrada dentro del EPUB>».
 */
object LinkedFiles {
    val enabled: Boolean get() = Prefs.getString("importMode", "link") == "link"

    fun path(uri: Uri, entry: String) = "ref:$uri!$entry"

    /** Pide a Android poder volver a leer el archivo después (sin esto el permiso dura solo esta vez). */
    fun keep(ctx: Context, uri: Uri) {
        val read = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
        try { ctx.contentResolver.takePersistableUriPermission(uri, read or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        catch (_: Exception) { try { ctx.contentResolver.takePersistableUriPermission(uri, read) } catch (_: Exception) { } }
    }

    private val cache = object : LinkedHashMap<String, List<String>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<String>>?) = size > 6
    }

    /** Va directo al capítulo dentro del EPUB en vez de recorrer el archivo desde el principio (null = no se pudo así). */
    private fun direct(uri: Uri, entry: String): ByteArray? = try {
        App.ctx.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).channel.use { ch ->
                org.apache.commons.compress.archivers.zip.ZipFile.builder().setSeekableByteChannel(ch).get().use { z ->
                    z.getEntry(entry)?.let { e -> z.getInputStream(e).use { it.readBytes() } }
                }
            }
        }
    } catch (e: SecurityException) { throw e } catch (e: Throwable) { null }

    fun read(path: String): List<String> {
        synchronized(cache) { cache[path]?.let { return it } }
        val rest = path.removePrefix("ref:")
        val cut = rest.lastIndexOf('!')
        val uri = Uri.parse(rest.substring(0, cut)); val entry = rest.substring(cut + 1)
        val bytes = try {
            direct(uri, entry) ?: App.ctx.contentResolver.openInputStream(uri)!!.use { input ->
                ZipInputStream(input).use { z ->
                    var found: ByteArray? = null
                    while (true) { val e = z.nextEntry ?: break; if (e.name == entry) { found = z.readBytes(); break } }
                    found
                }
            }
        } catch (e: SecurityException) {
            throw IllegalStateException(L("Shorekeeper ya no tiene permiso para leer la carpeta de esta novela. Vuelve a elegirla con ⋮ → Importar una carpeta de novelas.",
                "Shorekeeper lost permission to read this novel's folder. Pick it again with ⋮ → Import a novel folder."), e)
        } catch (e: Exception) {
            throw IllegalStateException(L("No encuentro el archivo original de esta novela. ¿Lo moviste o lo borraste? Vuelve a importarlo.",
                "Can't find this novel's original file. Was it moved or deleted? Import it again."), e)
        } ?: error(L("El capítulo ya no está en el archivo", "Chapter no longer in the file"))
        val doc = Jsoup.parse(bytes.toString(Charsets.UTF_8))
        val paras = htmlToParagraphs(doc.body()?.html().orEmpty(), "").filter { !it.startsWith(IMG) }
        synchronized(cache) { cache[path] = paras }
        return paras
    }
}
