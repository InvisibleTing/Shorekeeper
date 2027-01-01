package io.github.invisibleting.shorekeeper

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Resultado de buscar o explorar en una fuente. */
data class NovelItem(val sourceId: String, val path: String, val title: String, val cover: String?)

/** Un capítulo de la lista de una novela. */
data class ChapterRef(val name: String, val path: String, val date: String = "")

/** Ficha completa que devuelve una fuente. */
data class NovelDetails(
    val title: String,
    val author: String = "",
    val cover: String? = null,
    val summary: String = "",
    val genres: String = "",
    val status: String = "",
    val chapters: List<ChapterRef> = emptyList(),
    val notes: String = "",
    /** La lista vino cortada (falló una página del sitio): lo que ya se conocía no se quita. */
    val partial: Boolean = false,
)

/** Novela guardada (en la biblioteca o abierta alguna vez). */
data class LibNovel(
    val key: String,
    val sourceId: String,
    val path: String,
    val title: String,
    val author: String = "",
    val cover: String? = null,
    val summary: String = "",
    val genres: String = "",
    val status: String = "",
    val inLibrary: Boolean = false,
    val category: String = "",
    val addedAt: Long = 0L,
    val lastReadAt: Long = 0L,
    val lastChapter: Int = -1,
    val lastPos: Int = 0,
    val total: Int = 0,
    val readCount: Int = 0,
    val downloaded: Int = 0,
    val newCount: Int = 0,
    val checkedAt: Long = 0L,
    /** De qué carpeta vino: "sk" = Descargas/Shorekeeper, o la dirección de una carpeta elegida. Vacío = de otro lado. */
    val origin: String = "",
    /** Dirección del archivo EPUB, PDF o TXT del que se importó. */
    val file: String = "",
    /** Grupo de partes puesto a mano; "-" = no juntarla con otras. Vacío = automático (ver [Parts]). */
    val group: String = "",
) {
    val unread: Int get() = (total - readCount).coerceAtLeast(0)
}

/** Estado de cada capítulo dentro de la novela. */
data class ChapterState(
    val name: String,
    val path: String,
    val date: String = "",
    val read: Boolean = false,
    val downloaded: Boolean = false,
    val isNew: Boolean = false,
)

fun sha(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

/** Clave única de una novela: fuente + ruta. */
fun novelKey(sourceId: String, path: String) = sha("$sourceId|$path")

/**
 * Biblioteca guardada en archivos JSON dentro de la app:
 *  - library.json: fichas de las novelas
 *  - novels/<clave>/chapters.json: lista de capítulos con leído/descargado
 *  - novels/<clave>/ch/<hash>.json: texto descargado de cada capítulo
 */
object Library {
    private lateinit var root: File
    private lateinit var libFile: File

    /** Todas las novelas conocidas (clave → ficha). */
    val novels = mutableStateMapOf<String, LibNovel>()

    /** Historial de lectura (claves, la más reciente primero). */
    val history = mutableStateListOf<String>()

    fun init(c: Context) {
        root = File(c.filesDir, "novels").apply { mkdirs() }
        libFile = File(c.filesDir, "library.json")
        load()
    }

    private fun load() {
        // Si el archivo está dañado se usa la copia anterior; el dañado se conserva aparte.
        for (f in listOf(libFile, bakFile)) if (f.exists()) try {
            parse(JSONObject(f.readText()))
            goodOnDisk = f == libFile      // la copia buena no se pisa con un archivo dañado
            if (f == libFile && !bakFile.exists()) try { f.copyTo(bakFile) } catch (_: Exception) { }      // hay copia desde el primer arranque
            if (f == bakFile) ErrorLog.note("Biblioteca", "library.json dañado o ausente: se recuperó la copia anterior")
            return
        } catch (e: Exception) {
            novels.clear(); history.clear()
            ErrorLog.record("Library.load ${f.name}", e)
            try { f.copyTo(File(f.parentFile, f.name + ".danado"), true) } catch (_: Exception) { }
        }
    }

    private fun parse(o: JSONObject) {
            val arr = o.optJSONArray("novels") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val n = fromJson(arr.getJSONObject(i))
                novels[n.key] = n
            }
            val h = o.optJSONArray("history") ?: JSONArray()
            for (i in 0 until h.length()) history += h.getString(i)
    }

    // ── Guardado ──
    // Los cambios se ven al momento en memoria y se escriben juntos en segundo plano (antes se escribía
    // todo el archivo en el hilo de la pantalla en cada cambio). [flushNow] los escribe ya.
    private val bakFile: File get() = File(libFile.parentFile, "library.json.bak")
    private var goodOnDisk = false
    private var libDirty = false
    private val pendingCh = HashMap<String, List<ChapterState>>()
    private var writeScheduled = false
    private val writeLock = Any()

    private fun save() { synchronized(this) { libDirty = true; schedule() } }

    private fun schedule() {
        if (writeScheduled) return
        writeScheduled = true
        Work.scope.launch { delay(400); flushNow() }
    }

    /** Escribe de forma segura: archivo temporal, sincronizado con el disco, y se cambia de una vez. */
    private fun writeSafe(f: File, text: String, keepOld: File? = null) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        java.io.FileOutputStream(tmp).use { o -> o.write(text.toByteArray()); o.flush(); o.fd.sync() }
        if (keepOld != null && f.exists()) f.renameTo(keepOld)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun flushNow() {
        synchronized(writeLock) {
            val chs: Map<String, List<ChapterState>>
            val lib: Pair<List<LibNovel>, List<String>>?
            synchronized(this) {
                writeScheduled = false
                chs = HashMap(pendingCh); pendingCh.clear()
                lib = if (libDirty) novels.values.toList() to history.toList().take(200) else null
                libDirty = false
            }
            for ((k, l) in chs) try { writeSafe(File(dir(k), "chapters.json"), chaptersJson(l)) }
                catch (e: Exception) { ErrorLog.record("Guardar capítulos", e) }
            if (lib != null) try {
                val arr = JSONArray()
                lib.first.forEach { arr.put(toJson(it)) }
                writeSafe(libFile, JSONObject().put("novels", arr).put("history", JSONArray(lib.second)).toString(), if (goodOnDisk) bakFile else null)
                goodOnDisk = true
            } catch (e: Exception) { ErrorLog.record("Library.save", e) }
        }
        ReadingWidget.refresh()
    }

    private fun chaptersJson(list: List<ChapterState>): String {
        val arr = JSONArray()
        list.forEach {
            val o = JSONObject().put("n", it.name).put("p", it.path)
            if (it.date.isNotEmpty()) o.put("d", it.date)
            if (it.read) o.put("r", true)
            if (it.downloaded) o.put("dl", true)
            if (it.isNew) o.put("new", true)
            arr.put(o)
        }
        return arr.toString()
    }

    /** Mientras dura [block] nadie más escribe la biblioteca en el disco (para restaurar una copia). */
    fun <T> locked(block: () -> T): T = synchronized(writeLock) { block() }

    /** Tras restaurar: lo que no venía en la copia (capítulos de internet) deja de figurar como descargado. */
    fun recheckFiles() {
        for (k in novels.keys.toList()) synchronized(this) {
            val l = chapters(k)
            val fixed = l.map { c -> val d = isDownloaded(k, c.path); if (d == c.downloaded) c else c.copy(downloaded = d) }
            if (fixed != l) saveChapters(k, fixed)
        }
        flushNow()
    }

    /** Vuelve a leer todo del disco (después de restaurar una copia). */
    fun reload() {
        synchronized(writeLock) { synchronized(this) {
            pendingCh.clear(); libDirty = false; chapterCache.clear()
            novels.clear(); history.clear(); goodOnDisk = false
            load()
        } }
    }

    private fun toJson(n: LibNovel) = JSONObject()
        .put("key", n.key).put("src", n.sourceId).put("path", n.path).put("title", n.title)
        .put("author", n.author).put("cover", n.cover ?: "").put("summary", n.summary).put("genres", n.genres)
        .put("status", n.status).put("lib", n.inLibrary).put("cat", n.category).put("added", n.addedAt)
        .put("lastAt", n.lastReadAt).put("lastCh", n.lastChapter).put("lastPos", n.lastPos)
        .put("total", n.total).put("read", n.readCount).put("dl", n.downloaded).put("new", n.newCount)
        .put("checked", n.checkedAt).put("origin", n.origin).put("file", n.file).put("grp", n.group)

    private fun fromJson(o: JSONObject) = LibNovel(
        key = o.getString("key"), sourceId = o.getString("src"), path = o.getString("path"),
        title = o.optString("title"), author = o.optString("author"), cover = o.optString("cover").ifBlank { null },
        summary = o.optString("summary"), genres = o.optString("genres"), status = o.optString("status"),
        inLibrary = o.optBoolean("lib"), category = o.optString("cat"), addedAt = o.optLong("added"),
        lastReadAt = o.optLong("lastAt"), lastChapter = o.optInt("lastCh", -1), lastPos = o.optInt("lastPos"),
        total = o.optInt("total"), readCount = o.optInt("read"), downloaded = o.optInt("dl"),
        newCount = o.optInt("new"), checkedAt = o.optLong("checked"), origin = o.optString("origin"), file = o.optString("file"), group = o.optString("grp"),
    )

    fun dir(key: String) = File(root, key).apply { mkdirs() }

    // ── Fichas ──

    fun get(key: String): LibNovel? = novels[key]

    @Synchronized
    fun update(key: String, f: (LibNovel) -> LibNovel) {
        val n = novels[key] ?: return
        novels[key] = f(n)
        save()
    }

    /** Guarda o actualiza la ficha con lo que devolvió la fuente, y la lista de capítulos. */
    @Synchronized
    fun upsert(sourceId: String, path: String, d: NovelDetails, markNew: Boolean = false): LibNovel {
        val key = novelKey(sourceId, path)
        val old = novels[key]
        val oldCh = chapters(key)
        val local = sourceId == "local"
        val known = oldCh.associateBy { it.path }
        // Un libro importado otra vez puede traer otra dirección para el mismo capítulo: se reconoce por su nombre.
        val byName = if (local) oldCh.groupBy { it.name }.filterValues { it.size == 1 } else emptyMap()
        val fresh = d.chapters.map { c ->
            val name = ChapNames.fix(c.name)
            val k = known[c.path] ?: byName[name]?.first()
            ChapterState(
                name = name, path = c.path, date = c.date,
                read = k?.read ?: false,
                downloaded = if (local || k == null) isDownloaded(key, c.path) else k.downloaded,
                isNew = if (k != null) k.isNew else (markNew && oldCh.isNotEmpty()),
            )
        }
        val list = if (local) fresh else keepMissing(oldCh, fresh, d.partial)
        val newCount = list.count { it.isNew }
        if (d.chapters.isNotEmpty() || oldCh.isEmpty()) saveChapters(key, list)
        val effective = if (d.chapters.isNotEmpty()) list else oldCh
        // El avance se guarda por número: si la lista cambió, se busca dónde quedó ese mismo capítulo.
        val at = old?.lastChapter?.let { i ->
            val c = oldCh.getOrNull(i) ?: return@let i
            effective.indexOfFirst { it.path == c.path }.takeIf { it >= 0 }
                ?: (if (local) effective.indexOfFirst { it.name == c.name }.takeIf { it >= 0 } else null) ?: i
        } ?: -1
        val n = (old ?: LibNovel(key, sourceId, path, d.title)).copy(
            lastChapter = at,
            title = d.title.ifBlank { old?.title ?: "Novela" },
            author = d.author.ifBlank { old?.author.orEmpty() },
            cover = if (old?.cover?.let { it.startsWith("sk:") || it.contains("cover_custom") } == true) old.cover else d.cover ?: old?.cover,
            summary = d.summary.ifBlank { old?.summary.orEmpty() },
            genres = d.genres.ifBlank { old?.genres.orEmpty() },
            status = d.status.ifBlank { old?.status.orEmpty() },
            total = effective.size,
            readCount = effective.count { it.read },
            downloaded = effective.count { it.downloaded },
            newCount = newCount,
            checkedAt = System.currentTimeMillis(),
        )
        novels[key] = n
        save()
        return n
    }

    /**
     * Si la lista nueva vino cortada, los capítulos que ya se conocían se quedan en su lugar, con sus marcas.
     * Se da por cortada si la fuente lo avisa, o si faltan muchos y lo que sí vino es lo de siempre.
     */
    private fun keepMissing(old: List<ChapterState>, new: List<ChapterState>, partial: Boolean): List<ChapterState> {
        if (old.isEmpty() || new.isEmpty()) return new
        val here = new.mapTo(HashSet()) { it.path }
        val same = old.count { it.path in here }
        if (same == 0 || same == old.size) return new
        if (!partial && !(new.size < old.size * 0.9 && same * 2 >= new.size)) return new
        // Cada capítulo que falta va detrás del que tenía delante.
        val after = HashMap<String, ArrayList<ChapterState>>(); var prev = ""
        for (c in old) if (c.path in here) prev = c.path else after.getOrPut(prev) { ArrayList() } += c
        return after[""].orEmpty() + new.flatMap { listOf(it) + after[it.path].orEmpty() }
    }

    fun setCover(key: String, cover: String) = update(key) { it.copy(cover = cover) }

    fun setInLibrary(key: String, v: Boolean) = update(key) {
        it.copy(inLibrary = v, addedAt = if (v && it.addedAt == 0L) System.currentTimeMillis() else it.addedAt)
    }

    fun remove(key: String) = removeAll(listOf(key))

    fun removeAll(keys: Collection<String>) {
        synchronized(this) {
            for (k in keys) { novels.remove(k); history.remove(k); chapterCache.remove(k); pendingCh.remove(k); dirty.remove(k) }
            save()
        }
        Work.scope.launch { synchronized(writeLock) { for (k in keys) if (novels[k] == null) File(root, k).deleteRecursively() } }
    }

    @Synchronized
    fun touchHistory(key: String) {
        if (history.firstOrNull() == key) return
        history.remove(key); history.add(0, key)
        while (history.size > 200) history.removeAt(history.size - 1)
        save()
    }

    @Synchronized
    fun clearHistory() { history.clear(); save() }

    // ── Capítulos ──

    private val chapterCache = HashMap<String, List<ChapterState>>()

    @Synchronized
    fun chapters(key: String): List<ChapterState> {
        chapterCache[key]?.let { return it }
        val f = File(File(root, key), "chapters.json")
        val list = try {
            if (!f.exists()) emptyList() else {
                val arr = JSONArray(f.readText())
                List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    ChapterState(ChapNames.fix(o.getString("n")), o.getString("p"), o.optString("d"), o.optBoolean("r"),
                        o.optBoolean("dl"), o.optBoolean("new"))
                }
            }
        } catch (e: Exception) { ErrorLog.record("chapters($key)", e); emptyList() }
        chapterCache[key] = list
        return list
    }

    @Synchronized
    fun saveChapters(key: String, list: List<ChapterState>) {
        chapterCache[key] = list
        pendingCh[key] = list
        novels[key]?.let { n ->
            novels[key] = n.copy(total = list.size, readCount = list.count { it.read },
                downloaded = list.count { it.downloaded }, newCount = list.count { it.isNew })
        }
        save()
    }

    @Synchronized
    fun setRead(key: String, indices: Collection<Int>, read: Boolean) {
        val l = chapters(key).toMutableList()
        for (i in indices) if (i in l.indices) l[i] = l[i].copy(read = read, isNew = false)
        saveChapters(key, l)
    }

    @Synchronized
    fun clearNew(key: String) {
        val l = chapters(key)
        if (l.none { it.isNew }) return
        saveChapters(key, l.map { it.copy(isNew = false) })
    }

    fun setProgress(key: String, chapter: Int, pos: Int) = update(key) {
        it.copy(lastChapter = chapter, lastPos = pos, lastReadAt = System.currentTimeMillis())
    }

    // ── Texto descargado ──

    private fun chFile(key: String, path: String) = File(File(dir(key), "ch"), sha(path) + ".json")

    fun isDownloaded(key: String, path: String) = path.startsWith("ref:") || chFile(key, path).exists()

    fun loadText(key: String, path: String): List<String>? = try {
        val f = chFile(key, path)
        if (!f.exists()) null else {
            val arr = JSONObject(f.readText()).getJSONArray("p")
            List(arr.length()) { arr.getString(it) }
        }
    } catch (e: org.json.JSONException) {
        // Quedó a medias (la app se cerró al guardarlo): deja de figurar como descargado y se baja de nuevo.
        chFile(key, path).delete(); markDownloaded(key, path, false); null
    } catch (e: Exception) { null }

    /** Se escribe aparte y se cambia de una vez: si la app se cierra a la mitad, no queda un archivo cortado. */
    private fun writeWhole(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + "." + Thread.currentThread().id + ".tmp")
        try { tmp.writeText(text); if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException(L("No se pudo guardar el capítulo", "Couldn't save the chapter")) } }
        catch (e: Exception) { tmp.delete(); throw e }
    }

    fun saveText(key: String, path: String, paragraphs: List<String>) {
        writeWhole(chFile(key, path), JSONObject().put("p", JSONArray(paragraphs)).toString())
    }

    private val dirty = HashSet<String>()
    private var flushScheduled = false

    /**
     * Marca un capítulo como descargado. Durante las descargas se llama muchas veces seguidas,
     * así que la lista se guarda en disco agrupando los cambios (cada ~2 s).
     */
    @Synchronized
    fun markDownloaded(key: String, path: String, v: Boolean) {
        val l = chapters(key)
        val i = l.indexOfFirst { it.path == path }
        if (i < 0 || l[i].downloaded == v) return
        val m = l.toMutableList(); m[i] = m[i].copy(downloaded = v)
        chapterCache[key] = m
        novels[key]?.let { n -> novels[key] = n.copy(downloaded = m.count { c -> c.downloaded }) }
        dirty += key
        if (!flushScheduled) {
            flushScheduled = true
            Work.scope.launch { delay(2000); flushDirty() }
        }
    }

    @Synchronized
    fun flushDirty() {
        flushScheduled = false
        for (k in dirty.toList()) chapterCache[k]?.let { saveChapters(k, it) }
        dirty.clear()
    }

    @Synchronized
    fun deleteDownloads(key: String) {
        File(dir(key), "tr").deleteRecursively()
        // El texto de los libros importados no se puede volver a bajar: solo se borran sus traducciones.
        if (novels[key]?.sourceId == "local") return
        File(dir(key), "ch").deleteRecursively()
        saveChapters(key, chapters(key).map { it.copy(downloaded = false) })
    }

    class NovelUsage(val key: String, val title: String, val inLibrary: Boolean, val bytes: Long)
    /** Cuánto ocupa lo guardado: [own] son los libros copiados dentro de la app, que no se pueden volver a bajar. */
    class Usage(val chapters: Long, val translations: Long, val own: Long, val novels: List<NovelUsage>)

    fun usage(): Usage {
        var ch = 0L; var tr = 0L; var own = 0L; val l = ArrayList<NovelUsage>()
        fun size(f: File) = f.listFiles()?.sumOf { it.length() } ?: 0L
        for (d in root.listFiles().orEmpty()) {
            val n = novels[d.name]; val c = size(File(d, "ch")); val t = size(File(d, "tr")); val local = n?.sourceId == "local"
            if (local) own += c else ch += c
            tr += t
            val b = t + (if (local) 0L else c)
            if (n != null && b > 0) l += NovelUsage(n.key, n.title, n.inLibrary, b)
        }
        return Usage(ch, tr, own, l.sortedByDescending { it.bytes })
    }

    /** Borra capítulos recopilados o traducciones de [keys] (null = de todas). El progreso y las fichas se quedan. */
    fun clearSaved(keys: List<String>?, chapters: Boolean, translations: Boolean) {
        for (d in root.listFiles().orEmpty()) {
            if (keys != null && d.name !in keys) continue
            val n = novels[d.name]
            if (translations) File(d, "tr").deleteRecursively()
            if (chapters && n?.sourceId != "local") {
                File(d, "ch").deleteRecursively()
                if (n != null) synchronized(this) { chapters(d.name).let { l -> if (l.any { it.downloaded }) saveChapters(d.name, l.map { it.copy(downloaded = false) }) } }
            }
        }
    }

    // ── Traducciones guardadas ──

    private fun trFile(key: String, path: String, lang: String) = File(File(dir(key), "tr"), sha("$lang|$path") + ".json")

    /**
     * Traducción guardada. Las anteriores a la 0.10 (sin «v») podían tener el original por error: con
     * [original] se comparan y, si coinciden, se descartan para traducirlas de verdad.
     */
    fun loadTranslation(key: String, path: String, lang: String, original: List<String>? = null): List<String>? = try {
        val f = trFile(key, path, lang)
        if (!f.exists()) null else {
            val o = JSONObject(f.readText())
            val arr = o.getJSONArray("p")
            val l = List(arr.length()) { arr.getString(it) }
            if (original != null && o.optInt("v") < 2) {
                val src = original.filterTo(HashSet()) { it.length > 25 }
                if (l.count { it in src } >= minOf(3, maxOf(1, src.size))) null else l
            } else l
        }
    } catch (e: Exception) { null }

    fun saveTranslation(key: String, path: String, lang: String, paragraphs: List<String>) {
        writeWhole(trFile(key, path, lang), JSONObject().put("v", 2).put("p", JSONArray(paragraphs)).toString())
    }

    /** Olvida las traducciones guardadas de esos capítulos, para hacerlas de nuevo con otro motor. */
    fun deleteTranslations(key: String, paths: List<String>, lang: String) =
        paths.forEach { trFile(key, it, lang).delete(); trFile(key, "titulo|$it", lang).delete() }

    fun storageMb(): Double = root.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1048576.0
}
