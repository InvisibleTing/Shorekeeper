package io.github.invisibleting.shorekeeper

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger

/** Notificaciones: progreso de las tareas largas y aviso al terminar. */
object Notifier {
    private const val CH_PROGRESS = "progreso"
    private const val CH_DONE = "terminado"
    const val ID_PROGRESS = 71
    private const val ID_DONE = 72

    private fun nm(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun channels(ctx: Context) {
        val m = nm(ctx)
        m.createNotificationChannel(NotificationChannel(CH_PROGRESS, L("Progreso de tareas", "Task progress"), NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel(CH_DONE, L("Tareas terminadas", "Finished tasks"), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun hasPermission(ctx: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun progressNotification(ctx: Context, title: String, text: String, pct: Float): Notification {
        channels(ctx)
        val b = NotificationCompat.Builder(ctx, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_wave)
            .setContentTitle(title.ifBlank { "Shorekeeper" })
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(openApp(ctx))
        if (pct > 0f) b.setProgress(100, (pct * 100).toInt().coerceIn(0, 100), false) else b.setProgress(0, 0, true)
        return b.build()
    }

    fun start(ctx: Context) {
        try { ContextCompat.startForegroundService(ctx, Intent(ctx, WorkService::class.java)) } catch (e: Exception) { ErrorLog.record("Notifier.start", e) }
    }

    fun progress(ctx: Context, title: String, text: String, pct: Float) {
        if (!hasPermission(ctx)) return
        try { nm(ctx).notify(ID_PROGRESS, progressNotification(ctx, title, text, pct)) } catch (_: Exception) { }
    }

    fun stop(ctx: Context) {
        try { ctx.stopService(Intent(ctx, WorkService::class.java)) } catch (_: Exception) { }
        try { nm(ctx).cancel(ID_PROGRESS) } catch (_: Exception) { }
    }

    fun done(ctx: Context, title: String, text: String) {
        if (!hasPermission(ctx)) return
        channels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_wave)
            .setContentTitle(title)
            .setContentText(text.lines().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setContentIntent(openApp(ctx))
            .build()
        try { nm(ctx).notify(ID_DONE, n) } catch (_: Exception) { }
    }
}

/** Servicio en primer plano: mantiene viva la app mientras hay tareas. */
class WorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notifier.progressNotification(this, "Shorekeeper", L("Trabajando…", "Working…"), 0f)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(Notifier.ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(Notifier.ID_PROGRESS, n)
        } catch (e: Exception) { ErrorLog.record("WorkService", e); stopSelf() }
        return START_NOT_STICKY
    }
}

/** Una tarea larga visible en la pestaña Actividad. */
class Task(val title: String) {
    var text by mutableStateOf("")
    var progress by mutableStateOf(0f)
    var done by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var result by mutableStateOf("")
    var job: Job? = null
}

/**
 * Cola de trabajos en segundo plano (descargas, búsqueda de capítulos nuevos, exportaciones).
 * Mientras haya alguno activo, el servicio en primer plano sigue encendido.
 */
object Work {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val tasks = mutableStateListOf<Task>()
    private val active = AtomicInteger()

    fun busy() = tasks.any { !it.done }

    fun launch(title: String, block: suspend (Task) -> String): Task {
        val t = Task(title)
        tasks.add(0, t)
        while (tasks.size > 30) tasks.removeAt(tasks.size - 1)
        val ctx = App.ctx
        if (active.getAndIncrement() == 0) Notifier.start(ctx)
        t.job = scope.launch {
            try {
                t.result = block(t)
                t.progress = 1f
                Notifier.done(ctx, title, t.result)
            } catch (e: CancellationException) {
                t.failed = true; t.result = L("Cancelado", "Cancelled")
            } catch (e: Throwable) {
                t.failed = true; t.result = e.message ?: e.javaClass.simpleName
                ErrorLog.record("Tarea: $title", e)
                Notifier.done(ctx, title, L("Error: ", "Error: ") + t.result)
            } finally {
                t.done = true
                if (active.decrementAndGet() == 0) Notifier.stop(ctx)
            }
        }
        return t
    }

    fun report(t: Task, text: String, pct: Float) {
        t.text = text; t.progress = pct
        Notifier.progress(App.ctx, t.title, text, pct)
    }

    fun clearFinished() { tasks.removeAll { it.done } }
}

/** Obtener el texto de un capítulo: guardado o desde la fuente (con reintentos). */
suspend fun fetchChapter(n: LibNovel, path: String, save: Boolean): List<String> {
    Library.loadText(n.key, path)?.let { return it }
    val src = Sources.get(n.sourceId) ?: error(L("Fuente no disponible: ", "Source unavailable: ") + n.sourceId)
    var last: Exception? = null
    for (attempt in 0 until 3) {
        try {
            val p = src.chapter(path)
            if (save) {
                Library.saveText(n.key, path, p)
                Library.markDownloaded(n.key, path, true)
            }
            return p
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            last = e
            delay(1200L * (attempt + 1))
        }
    }
    throw last ?: IllegalStateException("?")
}

object Downloads {
    /** Descarga los capítulos indicados (índices) de una novela. */
    fun download(n: LibNovel, indices: List<Int>): Task? {
        val chs = Library.chapters(n.key)
        val todo = indices.filter { it in chs.indices && !chs[it].downloaded }
        if (todo.isEmpty()) return null
        return Work.launch(L("Descargando: ", "Downloading: ") + n.title) { t ->
            val sem = Semaphore(Prefs.parallel.coerceIn(1, 8))
            val done = AtomicInteger()
            val failed = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                todo.map { i ->
                    async {
                        sem.withPermit {
                            if (!isActive) return@withPermit
                            val c = chs[i]
                            try { fetchChapter(n, c.path, true) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                synchronized(failed) { failed += c.name }
                                ErrorLog.note("Descarga ${n.title}", "${c.name}: ${e.message}")
                            }
                            val k = done.incrementAndGet()
                            Work.report(t, "$k / ${todo.size} · ${c.name}", k.toFloat() / todo.size)
                        }
                    }
                }.awaitAll()
            }
            Library.flushDirty()
            if (failed.isEmpty()) L("${todo.size} capítulos descargados", "${todo.size} chapters downloaded")
            else L("${todo.size - failed.size} descargados, ${failed.size} con error", "${todo.size - failed.size} downloaded, ${failed.size} failed") +
                "\n" + failed.take(10).joinToString("\n")
        }
    }

    /** Busca capítulos nuevos en las novelas de la biblioteca. */
    fun checkNew(keys: List<String>? = null): Task {
        return Work.launch(L("Buscando capítulos nuevos", "Checking for new chapters")) { t ->
            val list = (keys ?: Library.novels.values.filter { it.inLibrary && it.sourceId != "local" }.map { it.key })
            var found = 0
            val errors = mutableListOf<String>()
            list.forEachIndexed { i, key ->
                val n = Library.get(key) ?: return@forEachIndexed
                Work.report(t, "${i + 1} / ${list.size} · ${n.title}", i.toFloat() / list.size.coerceAtLeast(1))
                try {
                    val src = Sources.get(n.sourceId) ?: error("sin fuente")
                    val before = Library.chapters(key).size
                    val d = src.details(n.path)
                    val after = Library.upsert(n.sourceId, n.path, d, markNew = true)
                    found += (after.total - before).coerceAtLeast(0)
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    errors += "${n.title}: ${e.message}"
                    ErrorLog.note("Novedades", "${n.title}: ${e.message}")
                }
            }
            val msg = if (found == 0) L("Sin capítulos nuevos", "No new chapters") else L("$found capítulos nuevos", "$found new chapters")
            if (errors.isEmpty()) msg else msg + "\n" + L("Con error: ", "Failed: ") + errors.size + "\n" + errors.take(8).joinToString("\n")
        }
    }
}

/** Guarda un archivo en Descargas/Shorekeeper y devuelve su Uri. */
fun saveToDownloads(ctx: Context, name: String, mime: String, write: (OutputStream) -> Unit): Uri {
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, mime)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Shorekeeper")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val r = ctx.contentResolver
    val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error(L("No se pudo crear el archivo", "Could not create file"))
    try {
        r.openOutputStream(uri)!!.use { write(it) }
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        r.update(uri, values, null, null)
    } catch (e: Exception) {
        r.delete(uri, null, null); throw e
    }
    return uri
}

fun safeFileName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "Shorekeeper" }

/** Exporta capítulos a EPUB, PDF o DOCX (opcionalmente traducidos). */
object Exporter {
    /** [manual] = crea un DOCX sin traducir para Google Traductor; luego se importa y se convierte a [format]. */
    fun export(n: LibNovel, from: Int, to: Int, format: String, translate0: Boolean, manual: Boolean = false): Task =
        Work.launch((if (manual) L("Preparando para Google Traductor: ", "Preparing for Google Translate: ") else L("Exportando ", "Exporting ") + format.uppercase() + ": ") + n.title) { t ->
            val translate = translate0 && !manual
            val chs = Library.chapters(n.key)
            val range = (from.coerceAtLeast(0)..to.coerceAtMost(chs.size - 1)).toList()
            require(range.isNotEmpty()) { L("Rango vacío", "Empty range") }
            val lang = Prefs.targetLang
            val out = ArrayList<Chapter>()
            val sem = Semaphore(Prefs.parallel.coerceIn(1, 8))
            val done = AtomicInteger()
            val results = arrayOfNulls<Chapter>(range.size)
            val failed = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                range.mapIndexed { k, i ->
                    async {
                        sem.withPermit {
                            val c = chs[i]
                            try {
                                var paras = fetchChapter(n, c.path, true).filter { !it.startsWith(IMG) }
                                var title = c.name
                                if (translate) {
                                    val cached = Library.loadTranslation(n.key, c.path, lang)
                                    paras = cached ?: Translator.translate(paras, "auto", lang).also {
                                        Library.saveTranslation(n.key, c.path, lang, it)
                                    }
                                    title = try { Translator.translate(listOf(title), "auto", lang).firstOrNull() ?: title } catch (e: Exception) { title }
                                }
                                results[k] = Chapter(title, paras)
                            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                synchronized(failed) { failed += c.name }
                                results[k] = Chapter(c.name, listOf(L("[No se pudo obtener este capítulo: ", "[Could not get this chapter: ") + e.message + "]"))
                            }
                            val d = done.incrementAndGet()
                            Work.report(t, "$d / ${range.size}", d.toFloat() / (range.size + 1))
                        }
                    }
                }.awaitAll()
            }
            results.forEach { if (it != null) out += it }
            Work.report(t, L("Creando archivo…", "Building file…"), 0.97f)
            val cover = n.cover?.let { Covers.normalize(Http.bytes(it)) }
            var summary = n.summary
            var title = n.title
            if (translate) {
                summary = try { Translator.translate(summary.lines().filter { it.isNotBlank() }, "auto", lang).joinToString("\n") } catch (e: Exception) { summary }
                title = try { Translator.translate(listOf(title), "auto", lang).firstOrNull() ?: title } catch (e: Exception) { title }
            }
            val link = Sources.get(n.sourceId)?.takeIf { it.kind != "local" }?.webUrl(n.path).orEmpty()
            val suffix = if (range.size == chs.size) "" else " (${range.first() + 1}-${range.last() + 1})"
            val name = safeFileName(title + suffix)
            val ctx = App.ctx
            if (manual) {
                val file = safeFileName("$title$suffix") + " (para traducir).docx"
                saveToDownloads(ctx, file, "application/vnd.openxmlformats-officedocument.wordprocessingml.document") {
                    DocxBuilder.build(it, title, n.author, summary, cover, out, link)
                }
                withContext(Dispatchers.Main) { ManualTranslate.job = ManualJob(n.key, format, file, out.size) }
                return@launch L("Listo: «$file». Súbelo a Google Traductor y luego importa el traducido.",
                    "Ready: \"$file\". Upload it to Google Translate, then import the translated file.")
            }
            when (format) {
                "pdf" -> saveToDownloads(ctx, "$name.pdf", "application/pdf") { PdfBuilder.build(it, title, n.author, summary, cover, out, link) }
                "docx" -> saveToDownloads(ctx, "$name.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document") {
                    DocxBuilder.build(it, title, n.author, summary, cover, out, link)
                }
                else -> saveToDownloads(ctx, "$name.epub", "application/epub+zip") {
                    EpubBuilder.build(it, title, n.author, if (translate) lang else "und", cover, summary, out, link)
                }
            }
            L("Guardado en Descargas/Shorekeeper: ", "Saved to Downloads/Shorekeeper: ") + "$name.$format" +
                (if (failed.isNotEmpty()) "\n" + L("Capítulos con error: ", "Failed chapters: ") + failed.size else "")
        }
}
