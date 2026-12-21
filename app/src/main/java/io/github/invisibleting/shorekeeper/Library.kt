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
        try {
            if (!libFile.exists()) return
            val o = JSONObject(libFile.readText())
            val arr = o.optJSONArray("novels") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val n = fromJson(arr.getJSONObject(i))
                novels[n.key] = n
            }
            val h = o.optJSONArray("history") ?: JSONArray()
            for (i in 0 until h.length()) history += h.getString(i)
        } catch (e: Exception) { ErrorLog.record("Library.load", e) }
    }

    @Synchronized
    private fun save() {
        try {
            val arr = JSONArray()
            novels.values.forEach { arr.put(toJson(it)) }
            val o = JSONObject().put("novels", arr).put("history", JSONArray(history.take(200)))
            val tmp = File(libFile.parentFile, "library.json.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(libFile)) { libFile.delete(); tmp.renameTo(libFile) }
        } catch (e: Exception) { ErrorLog.record("Library.save", e) }
    }

    private fun toJson(n: LibNovel) = JSONObject()
        .put("key", n.key).put("src", n.sourceId).put("path", n.path).put("title", n.title)
        .put("author", n.author).put("cover", n.cover ?: "").put("summary", n.summary).put("genres", n.genres)
        .put("status", n.status).put("lib", n.inLibrary).put("cat", n.category).put("added", n.addedAt)
        .put("lastAt", n.lastReadAt).put("lastCh", n.lastChapter).put("lastPos", n.lastPos)
        .put("total", n.total).put("read", n.readCount).put("dl", n.downloaded).put("new", n.newCount)
        .put("checked", n.checkedAt).put("origin", n.origin)

    private fun fromJson(o: JSONObject) = LibNovel(
        key = o.getString("key"), sourceId = o.getString("src"), path = o.getString("path"),
        title = o.optString("title"), author = o.optString("author"), cover = o.optString("cover").ifBlank { null },
        summary = o.optString("summary"), genres = o.optString("genres"), status = o.optString("status"),
        inLibrary = o.optBoolean("lib"), category = o.optString("cat"), addedAt = o.optLong("added"),
        lastReadAt = o.optLong("lastAt"), lastChapter = o.optInt("lastCh", -1), lastPos = o.optInt("lastPos"),
        total = o.optInt("total"), readCount = o.optInt("read"), downloaded = o.optInt("dl"),
        newCount = o.optInt("new"), checkedAt = o.optLong("checked"), origin = o.optString("origin"),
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
        val known = oldCh.associateBy { it.path }
        val list = d.chapters.map { c ->
            val k = known[c.path]
            ChapterState(
                name = c.name, path = c.path, date = c.date,
                read = k?.read ?: false,
                downloaded = k?.downloaded ?: isDownloaded(key, c.path),
                isNew = if (k != null) k.isNew else (markNew && oldCh.isNotEmpty()),
            )
        }
        val newCount = list.count { it.isNew }
        if (d.chapters.isNotEmpty() || oldCh.isEmpty()) saveChapters(key, list)
        val effective = if (d.chapters.isNotEmpty()) list else oldCh
        val n = (old ?: LibNovel(key, sourceId, path, d.title)).copy(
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

    fun setCover(key: String, cover: String) = update(key) { it.copy(cover = cover) }

    fun setInLibrary(key: String, v: Boolean) = update(key) {
        it.copy(inLibrary = v, addedAt = if (v && it.addedAt == 0L) System.currentTimeMillis() else it.addedAt)
    }

    fun remove(key: String) {
        novels.remove(key)
        history.remove(key)
        File(root, key).deleteRecursively()
        save()
    }

    fun touchHistory(key: String) {
        history.remove(key); history.add(0, key)
        while (history.size > 200) history.removeAt(history.size - 1)
        save()
    }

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
                    ChapterState(o.getString("n"), o.getString("p"), o.optString("d"), o.optBoolean("r"),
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
        try {
            val arr = JSONArray()
            list.forEach {
                val o = JSONObject().put("n", it.name).put("p", it.path)
                if (it.date.isNotEmpty()) o.put("d", it.date)
                if (it.read) o.put("r", true)
                if (it.downloaded) o.put("dl", true)
                if (it.isNew) o.put("new", true)
                arr.put(o)
            }
            val f = File(dir(key), "chapters.json")
            val tmp = File(f.parentFile, "chapters.json.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (e: Exception) { ErrorLog.record("saveChapters", e) }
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
    } catch (e: Exception) { null }

    fun saveText(key: String, path: String, paragraphs: List<String>) {
        val f = chFile(key, path)
        f.parentFile?.mkdirs()
        f.writeText(JSONObject().put("p", JSONArray(paragraphs)).toString())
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
        File(dir(key), "ch").deleteRecursively()
        File(dir(key), "tr").deleteRecursively()
        saveChapters(key, chapters(key).map { it.copy(downloaded = false) })
    }

    // ── Traducciones guardadas ──

    private fun trFile(key: String, path: String, lang: String) = File(File(dir(key), "tr"), sha("$lang|$path") + ".json")

    fun loadTranslation(key: String, path: String, lang: String): List<String>? = try {
        val f = trFile(key, path, lang)
        if (!f.exists()) null else {
            val arr = JSONObject(f.readText()).getJSONArray("p")
            List(arr.length()) { arr.getString(it) }
        }
    } catch (e: Exception) { null }

    fun saveTranslation(key: String, path: String, lang: String, paragraphs: List<String>) {
        val f = trFile(key, path, lang)
        f.parentFile?.mkdirs()
        f.writeText(JSONObject().put("p", JSONArray(paragraphs)).toString())
    }

    fun storageMb(): Double = root.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1048576.0
}
