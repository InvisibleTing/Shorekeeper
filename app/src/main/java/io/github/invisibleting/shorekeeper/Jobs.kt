package io.github.invisibleting.shorekeeper

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * Un trabajo que se puede continuar: con qué opciones se pidió y en qué quedó.
 * state: "run" (en marcha) · "paused" (lo pausaste) · "stopped" (la app se cerró) · "failed" (error) · "partial" (terminó con faltantes)
 */
data class SavedJob(
    val id: String, val kind: String, val title: String, val args: JSONObject,
    val state: String = "run", val info: String = "", val progress: Float = 0f, val at: Long = System.currentTimeMillis(),
)

/**
 * Guarda en el teléfono las recopilaciones, descargas y audiolibros sin terminar, para continuarlos
 * aunque se pausen, fallen o se cierre la app. Los capítulos ya bajados y traducidos están en la
 * biblioteca: al continuar solo se hace lo que falta.
 */
object Jobs {
    private val sp by lazy { App.ctx.getSharedPreferences("trabajos", Context.MODE_PRIVATE) }
    val list = mutableStateListOf<SavedJob>()
    private val lastWrite = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Los que se pueden continuar, del más reciente al más antiguo. */
    fun unfinished(): List<SavedJob> = list.filter { it.state != "run" }.sortedByDescending { it.at }
    fun get(id: String): SavedJob? = synchronized(this) { list.firstOrNull { it.id == id } }

    /** Al abrir la app: lo que quedó «en marcha» es porque la app se cerró. */
    fun load() {
        for ((id, v) in sp.all) try {
            val o = JSONObject(v as String)
            val was = o.optString("state")
            val j = SavedJob(id, o.getString("kind"), o.getString("title"), o.getJSONObject("args"), if (was == "run") "stopped" else was,
                o.optString("info"), o.optDouble("progress").toFloat().takeIf { it.isFinite() } ?: 0f, o.optLong("at"))
            list += j
            if (was == "run") write(j)
        } catch (e: Exception) { ErrorLog.note("Tareas guardadas", e.message ?: ""); sp.edit().remove(id).apply() }
    }

    private fun write(j: SavedJob) {
        lastWrite[j.id] = System.currentTimeMillis()
        sp.edit().putString(j.id, JSONObject().put("kind", j.kind).put("title", j.title).put("args", j.args).put("state", j.state)
            .put("info", j.info).put("progress", j.progress.toDouble()).put("at", j.at).toString()).apply()
    }

    fun create(kind: String, title: String, args: JSONObject): SavedJob = synchronized(this) {
        SavedJob(java.util.UUID.randomUUID().toString(), kind, title, args).also { list += it; write(it) }
    }

    private fun change(id: String, now: Boolean = true, f: (SavedJob) -> SavedJob) = synchronized(this) {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return@synchronized
        list[i] = f(list[i])
        if (now) write(list[i])
    }

    /** Avance: se guarda como mucho cada 4 s (basta para mostrar dónde quedó si la app se cierra). */
    fun progress(id: String, info: String, pct: Float) {
        if (System.currentTimeMillis() - (lastWrite[id] ?: 0L) < 4000) return
        change(id) { it.copy(info = short(info), progress = pct) }
    }

    fun settle(id: String, state: String, info: String, pct: Float) = change(id) { it.copy(state = state, info = info, progress = pct, at = System.currentTimeMillis()) }
    fun setArg(id: String, key: String, value: Any) = change(id) { it.copy(args = JSONObject(it.args.toString()).put(key, value)) }

    fun remove(id: String) = synchronized(this) {
        list.removeAll { it.id == id }; lastWrite.remove(id)
        sp.edit().remove(id).apply()
    }

    /** Solo la parte útil del avance: sin tiempos ni avisos pasajeros. */
    fun short(info: String) = info.lineSequence().firstOrNull().orEmpty()

    /** Continúa donde quedó. Devuelve un mensaje de error, o null si arrancó. */
    fun resume(id: String, force: Boolean = false): String? {
        val j = synchronized(this) {
            val x = list.firstOrNull { it.id == id } ?: return null
            if (x.state == "run") return null            // doble toque
            val y = x.copy(state = "run", args = JSONObject(x.args.toString()).put("force", force), at = System.currentTimeMillis())
            list[list.indexOf(x)] = y; write(y); y
        }
        val err = try {
            when (j.kind) {
                "export" -> { Exporter.run(j); null }
                "download" -> { Downloads.run(j); null }
                "audio" -> { AudioExport.run(j); null }
                "voice" -> {
                    val v = Piper.voice(j.args.getString("voice"))
                    if (v != null) { Piper.run(j, v) { }; null } else L("Esa voz ya no existe", "That voice no longer exists")
                }
                else -> L("Tarea desconocida", "Unknown task")
            }
        } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
        if (err != null) settle(id, "failed", err, j.progress)
        return err
    }

    /** Huella corta de un capítulo. Los números cambian si el sitio mete capítulos en medio; su dirección, no. */
    private fun mark(c: ChapterState) = Integer.toHexString(c.path.hashCode())
    fun marks(chs: List<ChapterState>, at: Collection<Int>): String = at.mapNotNull { chs.getOrNull(it) }.joinToString(" ") { mark(it) }
    /** Dónde están ahora esos capítulos. null = tarea de una versión anterior, sin huellas. */
    fun places(chs: List<ChapterState>, marks: String): List<Int>? {
        if (marks.isBlank()) return null
        val at = HashMap<String, Int>(); chs.forEachIndexed { i, c -> at.putIfAbsent(mark(c), i) }
        return marks.split(' ').mapNotNull { at[it] }
    }
    /** Lo mismo para un tramo «desde–hasta», guardado como sus dos extremos. */
    fun span(chs: List<ChapterState>, a: JSONObject): Pair<Int, Int> {
        val p = places(chs, a.optString("ends"))?.takeIf { it.size == 2 } ?: return a.optInt("from") to a.optInt("to")
        return minOf(p[0], p[1]) to maxOf(p[0], p[1])
    }

    fun ints(a: JSONArray?): List<Int> = if (a == null) emptyList() else List(a.length()) { a.getInt(it) }
}
