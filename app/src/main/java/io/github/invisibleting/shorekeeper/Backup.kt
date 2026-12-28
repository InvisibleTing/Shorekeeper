package io.github.invisibleting.shorekeeper

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Copia de seguridad en un solo archivo .zip (Descargas/Shorekeeper/Copias): biblioteca, progreso,
 * capítulos leídos, portadas, reglas y ajustes. De las novelas pegadas, TXT, PDF y EPUB copiados va
 * también el texto, porque no se pueden volver a descargar. Las claves de IA no se incluyen.
 */
object Backup {
    private const val MARK = "shorekeeper-copia.json"
    private val SKIP = setOf("aiProviders", "folderSeen", "importFolderSeen", "importFolders", "coverRepair", "originFill1", "lastVersionSeen", "bloqueo", "copiaAuto", "copiaCarpeta", "copiaFecha", "copiaLista", "copiaError")

    /** Devuelve el nombre del archivo creado. */
    fun create(ctx: Context): String {
        val name = "Copia Shorekeeper ${java.time.LocalDate.now()}.zip"
        saveToDownloads(ctx, name, "application/zip", "Copias") { write(ctx, it) }
        return name
    }

    /** Escribe la copia completa en [out]. */
    fun write(ctx: Context, out: java.io.OutputStream) {
        Library.flushDirty(); Library.flushNow()
        val z = ZipOutputStream(out)
        fun add(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        add(MARK, JSONObject().put("v", 1).put("app", Updater.currentName(ctx)).toString().toByteArray())
        for (f in listOf("library.json", "reglas.json")) File(ctx.filesDir, f).takeIf { it.exists() }?.let { add(f, it.readBytes()) }
        val prefs = JSONObject()
        for ((k, v) in ctx.getSharedPreferences("shorekeeper", Context.MODE_PRIVATE).all) {
            if (k in SKIP || v == null) continue
            val t = when (v) { is String -> "s"; is Boolean -> "b"; is Int -> "i"; is Float -> "f"; is Long -> "l"; else -> continue }
            prefs.put(k, JSONObject().put("t", t).put("v", v.toString()))
        }
        add("ajustes.json", prefs.toString().toByteArray())
        for (n in Library.novels.values.toList()) {
            val d = Library.dir(n.key)
            d.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.forEach { add("novels/${n.key}/${it.name}", it.readBytes()) }
            if (n.sourceId == "local") File(d, "ch").listFiles()?.forEach { add("novels/${n.key}/ch/${it.name}", it.readBytes()) }
        }
        ReadLook.dir(ctx).listFiles()?.forEach { add("temas/${it.name}", it.readBytes()) }
        z.finish(); z.flush()
    }

    private val SAFE = Regex("(library|reglas|ajustes)\\.json|temas/[A-Za-z0-9_]+\\.jpg|novels/[0-9a-f]{24}/(ch/)?[A-Za-z0-9_.-]+")

    /** Reemplaza la biblioteca y los ajustes por los de la copia. Devuelve cuántas novelas hay ahora. */
    fun restore(ctx: Context, uri: Uri): Int {
        val tmp = File(ctx.cacheDir, "restaurar").apply { deleteRecursively(); mkdirs() }
        try {
            var valid = false
            ctx.contentResolver.openInputStream(uri)!!.use { i ->
                ZipInputStream(i).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (e.name == MARK) { valid = true; continue }
                        if (e.isDirectory || e.name.contains("..") || !SAFE.matches(e.name)) continue
                        val f = File(tmp, e.name); f.parentFile?.mkdirs()
                        f.outputStream().use { z.copyTo(it) }
                    }
                }
            }
            val lib = File(tmp, "library.json")
            require(valid && lib.exists()) { L("Ese archivo no es una copia de Shorekeeper", "That file isn't a Shorekeeper backup") }
            JSONObject(lib.readText()).getJSONArray("novels")      // si está dañada, falla antes de tocar nada
            Library.flushNow()
            File(tmp, "novels").takeIf { it.exists() }?.copyRecursively(File(ctx.filesDir, "novels"), true)
            File(tmp, "temas").takeIf { it.exists() }?.copyRecursively(ReadLook.dir(ctx), true)
            for (n in listOf("library.json", "reglas.json")) File(tmp, n).takeIf { it.exists() }?.copyTo(File(ctx.filesDir, n), true)
            File(tmp, "ajustes.json").takeIf { it.exists() }?.let { f ->
                val o = JSONObject(f.readText())
                val ed = ctx.getSharedPreferences("shorekeeper", Context.MODE_PRIVATE).edit()
                for (k in o.keys()) {
                    if (k in SKIP) continue
                    val x = o.getJSONObject(k); val v = x.getString("v")
                    when (x.getString("t")) {
                        "s" -> ed.putString(k, v); "b" -> ed.putBoolean(k, v.toBoolean()); "i" -> ed.putInt(k, v.toInt())
                        "f" -> ed.putFloat(k, v.toFloat()); "l" -> ed.putLong(k, v.toLong())
                    }
                }
                ed.commit()
            }
            Library.reload()
            // Lo que no venía en la copia (capítulos de internet) deja de figurar como descargado.
            for (k in Library.novels.keys.toList()) {
                val l = Library.chapters(k)
                val fixed = l.map { c -> val d = Library.isDownloaded(k, c.path); if (d == c.downloaded) c else c.copy(downloaded = d) }
                if (fixed != l) Library.saveChapters(k, fixed)
            }
            Library.flushNow()
            return Library.novels.values.count { it.inLibrary }
        } finally { tmp.deleteRecursively() }
    }
}
