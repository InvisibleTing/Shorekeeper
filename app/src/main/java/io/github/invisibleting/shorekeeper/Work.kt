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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Notificaciones: progreso de las tareas largas y aviso al terminar. */
object Notifier {
    private const val CH_PROGRESS = "progreso"
    private const val CH_DONE = "terminado"
    const val ID_PROGRESS = 71
    /** Desde aquí, un número por aviso: así el de una tarea no tapa al de otra. */
    private const val ID_DONE = 900
    private val seq = AtomicInteger()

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
        // Si el servicio aún no arrancó, no se detiene desde aquí: Android cierra la app si un servicio
        // en primer plano se para antes de mostrarse. El propio servicio se apaga al ver que no hay trabajo.
        if (WorkService.started) try { ctx.stopService(Intent(ctx, WorkService::class.java)) } catch (_: Exception) { }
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
        try { nm(ctx).notify(ID_DONE + Math.floorMod(seq.getAndIncrement(), 20), n) } catch (_: Exception) { }
    }
}

/** Servicio en primer plano: mantiene viva la app mientras hay tareas. */
class WorkService : Service() {
    companion object { @Volatile var started = false }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notifier.progressNotification(this, "Shorekeeper", L("Trabajando…", "Working…"), 0f)
        // Primero siempre se muestra (lo exige Android); después, si ya no hay trabajo, se apaga.
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(Notifier.ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(Notifier.ID_PROGRESS, n)
        } catch (e: Exception) {
            // Por ejemplo, si Android ya agotó el tiempo diario de trabajo en segundo plano: la tarea sigue igual mientras la app esté abierta.
            ErrorLog.record("WorkService", e)
        }
        started = true
        if (!Work.busy()) finish()
        return START_NOT_STICKY
    }

    private fun finish() {
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) { }
        stopSelf()
    }

    /** Android 14+: el tiempo permitido se acabó; se apaga a tiempo en vez de que el sistema cierre la app. */
    override fun onTimeout(startId: Int) { finish() }
    /** Android 15+ (mismo aviso, con el tipo de servicio). */
    fun onTimeout(startId: Int, fgsType: Int) { finish() }

    override fun onDestroy() { started = false; super.onDestroy() }
}

/** Mantiene despierto el procesador con la pantalla apagada mientras hay tareas o lectura en voz alta. */
object Awake {
    private val locks = HashMap<String, android.os.PowerManager.WakeLock>()

    @Synchronized fun hold(who: String) {
        try {
            val l = locks.getOrPut(who) {
                (App.ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Shorekeeper:$who").apply { setReferenceCounted(false) }
            }
            l.acquire(6 * 3600_000L)      // tope de seguridad: 6 horas
        } catch (e: Exception) { ErrorLog.note("Mantener despierto", e.message ?: "") }
    }

    @Synchronized fun release(who: String) { try { locks[who]?.let { if (it.isHeld) it.release() } } catch (_: Exception) { } }
}

/** Una tarea larga visible en la pestaña Actividad. */
class Task(val title: String, val saved: String? = null) {
    /** "pause" o "cancel" cuando lo pides en Actividad; vacío si nadie la detuvo. */
    var stopping by mutableStateOf("")
    /** Terminó, pero faltó algo: queda en «Sin terminar» para reintentarlo. */
    @Volatile var partial = false
    val startedAt = System.currentTimeMillis()
    /** Si existe, se vuelve a dibujar cada 2 s (así se ven las esperas aunque nada avance). */
    @Volatile var render: (() -> Pair<String, Float>)? = null
    var text by mutableStateOf("")
    var progress by mutableStateOf(0f)
    var done by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var result by mutableStateOf("")
    var job: Job? = null
    fun stop(how: String) { stopping = how; job?.cancel() }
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

    /** [saved]: trabajo que se puede pausar y continuar después (ver [Jobs]). */
    fun launch(title: String, saved: SavedJob? = null, block: suspend (Task) -> String): Task {
        val t = Task(title, saved?.id)
        tasks.add(0, t)
        // Se quitan las más viejas que ya acabaron; nunca una en marcha.
        while (tasks.size > 30) { val i = tasks.indexOfLast { it.done }; if (i < 0) break; tasks.removeAt(i) }
        val ctx = App.ctx
        if (active.getAndIncrement() == 0) { Notifier.start(ctx); Awake.hold("tareas") }
        val closed = java.util.concurrent.atomic.AtomicBoolean()
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            t.render = null
            t.done = true
            if (active.decrementAndGet() == 0) { Awake.release("tareas"); Notifier.stop(ctx) }
            // Si quedó pendiente, se ve en «Sin terminar» y no repetida aquí.
            if (t.saved != null && Jobs.get(t.saved) != null) tasks.remove(t)
        }
        /** Detenida: pausada, cancelada o cortada por otra causa. */
        fun stopped() {
            t.failed = true; t.result = L("Cancelado", "Cancelled")
            val id = t.saved ?: return
            when (t.stopping) {
                "cancel" -> Jobs.remove(id)
                "pause" -> Jobs.settle(id, "paused", Jobs.short(t.text), t.progress)
                else -> Jobs.settle(id, "stopped", Jobs.short(t.text), t.progress)
            }
        }
        val job = scope.launch {
            val ticker = launch {
                while (true) {
                    delay(2000)
                    t.render?.let { r -> val (txt, p) = r(); report(t, txt, p) }
                }
            }
            try {
                t.result = block(t)
                t.progress = 1f
                if (t.saved != null) { if (t.partial) Jobs.settle(t.saved, "partial", t.result, 1f) else Jobs.remove(t.saved) }
                Notifier.done(ctx, title, t.result)
                Haptics.done(ctx)
            } catch (e: CancellationException) {
                stopped()
            } catch (e: Throwable) {
                if (t.stopping.isNotEmpty()) { stopped(); return@launch }
                val at = t.progress
                t.failed = true; t.result = e.message ?: e.javaClass.simpleName
                if (t.saved != null) Jobs.settle(t.saved, "failed", t.result, at)
                ErrorLog.record("Tarea: $title", e)
                Notifier.done(ctx, title, L("Error: ", "Error: ") + t.result)
            } finally {
                ticker.cancel()
                close()
            }
        }
        t.job = job
        // Cancelada antes de empezar: el bloque de arriba no llega a ejecutarse.
        job.invokeOnCompletion { if (!t.done) { stopped(); close() } }
        return t
    }

    fun report(t: Task, text: String, pct: Float) {
        t.text = text; t.progress = pct
        if (t.saved != null) Jobs.progress(t.saved, text, pct)
        Notifier.progress(App.ctx, t.title, text, pct)
    }

    fun clearFinished() { tasks.removeAll { it.done } }
}

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Progreso detallado de una tarea: fase, cuántos van, el último capítulo, tiempo transcurrido,
 * tiempo estimado y por qué está esperando (límite de Google, reintentos, sitio lento…).
 */
class Progress(val task: Task) {
    @Volatile var phase = ""
    @Volatile var done = 0
    @Volatile var total = 0
    @Volatile var last = ""
    @Volatile var lastMs = 0L
    @Volatile var phaseStart = System.currentTimeMillis()
    @Volatile var translating = false
    @Volatile var ai = AiTranslator.ready()
    @Volatile var weight = 0f to 1f          // parte de la barra que ocupa esta fase
    private val notes = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val retries0 = Translator.retries

    fun phase(name: String, total: Int, from: Float = 0f, to: Float = 1f, translating: Boolean = false) {
        phase = name; this.total = total; done = 0; last = ""; phaseStart = System.currentTimeMillis()
        weight = from to to; this.translating = translating
        push()
    }

    fun step(name: String, ms: Long) { done++; last = name; lastMs = ms; push() }

    /** Aviso temporal (p. ej. «reintentando el cap. 12»). Se borra con [clear]. */
    fun note(key: String, text: String) { notes[key] = text; push() }
    fun clear(key: String) { notes.remove(key) }

    fun push() { val (txt, p) = render(); Work.report(task, txt, p) }

    fun render(): Pair<String, Float> {
        val now = System.currentTimeMillis()
        val sb = StringBuilder()
        val pct = if (total > 0) done * 100 / total else 0
        sb.append(phase)
        if (total > 0) sb.append(": ").append(done).append(" / ").append(total).append(" (").append(pct).append(" %)")
        if (last.isNotBlank()) sb.append("\n").append(L("Último: ", "Last: ")).append(last).append(" · ").append(String.format(java.util.Locale.US, "%.1f s", lastMs / 1000f))
        val elapsed = now - task.startedAt
        sb.append("\n").append(L("Transcurrido ", "Elapsed ")).append(fmtTime(elapsed))
        if (done in 1 until total) {
            val per = (now - phaseStart) / done
            sb.append(L(" · faltan ≈ ", " · ≈ ")).append(fmtTime(per * (total - done))).append(L("", " left"))
        }
        // Por qué tarda
        if (translating) {
            if (ai && !Translator.autoOnWeb() && AiTranslator.status.isNotBlank()) sb.append("\n🤖 ").append(AiTranslator.status)
            if (ai && now - AiTranslator.lastSwitchAt < 30_000) sb.append("\n⇄ ").append(L("Cambio de IA — ", "AI switched — ")).append(AiTranslator.lastSwitch)
            if (now - Translator.autoNoteAt < 30_000) sb.append("\n⇄ ").append(Translator.autoNote)
            val w = Translator.waitSeconds()
            if (w > 0) sb.append("\n⏳ ").append(L("Google limitó las traducciones por ir muy rápido; reanuda en $w s",
                "Google is rate-limiting translations; resuming in $w s"))
            val r = Translator.retries - retries0
            if (r > 0) sb.append("\n↻ ").append(L("$r reintentos de traducción", "$r translation retries"))
                .append(if (Translator.lastError.isNotBlank()) " (" + Translator.lastError.take(60) + ")" else "")
            if (now - Translator.lastLocalAt < 15_000) sb.append("\n📱 ").append(L("Usando el traductor del teléfono (ML Kit), más lento, porque Google no respondió",
                "Using on-device translator (ML Kit), slower, because Google didn't respond"))
        }
        if (done > 0 && lastMs > 15_000 && !translating) sb.append("\n🐢 ").append(L("El sitio responde lento", "The site is responding slowly"))
        notes.values.take(3).forEach { sb.append("\n").append(it) }
        val frac = if (total > 0) done.toFloat() / total else 0f
        return sb.toString() to (weight.first + (weight.second - weight.first) * frac).coerceIn(0f, 1f)
    }
}

/** Obtener el texto de un capítulo: guardado o desde la fuente (con reintentos). */
suspend fun fetchChapter(n: LibNovel, path: String, save: Boolean, onRetry: ((Int, String) -> Unit)? = null): List<String> {
    Library.loadText(n.key, path)?.let { return it }
    val src = Sources.get(n.sourceId) ?: error(L("Fuente no disponible: ", "Source unavailable: ") + n.sourceId)
    var last: Exception? = null
    for (attempt in 0 until 3) {
        try {
            val p = src.chapter(path)
            // Los capítulos enlazados («ref:») se leen del archivo original: nunca se copian.
            if (save && !path.startsWith("ref:")) {
                Library.saveText(n.key, path, p)
                Library.markDownloaded(n.key, path, true)
            }
            return p
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            last = e
            if (attempt < 2) onRetry?.invoke(attempt + 2, e.message ?: e.javaClass.simpleName)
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
        return run(Jobs.create("download", L("Descargando: ", "Downloading: ") + n.title,
            org.json.JSONObject().put("key", n.key).put("pick", org.json.JSONArray(todo)).put("marks", Jobs.marks(chs, todo))))
    }

    /** Empieza o continúa: solo baja los que falten. */
    fun run(j: SavedJob): Task {
        val n = Library.get(j.args.getString("key")) ?: error(L("La novela ya no está en la app", "The novel is no longer in the app"))
        val chs = Library.chapters(n.key)
        val todo = (Jobs.places(chs, j.args.optString("marks")) ?: Jobs.ints(j.args.optJSONArray("pick"))).filter { it in chs.indices && !Library.isDownloaded(n.key, chs[it].path) }
        return Work.launch(j.title, j) { t ->
            val pr = Progress(t)
            t.render = { pr.render() }
            val sem = Semaphore(Prefs.parallel.coerceIn(1, 8))
            val failed = mutableListOf<String>()
            pr.phase(L("Descargando capítulos de ", "Downloading chapters from ") + (Sources.get(n.sourceId)?.name ?: n.sourceId), todo.size)
            withContext(Dispatchers.IO) {
                todo.map { i ->
                    async {
                        sem.withPermit {
                            if (!isActive) return@withPermit
                            val c = chs[i]
                            val t0 = System.currentTimeMillis()
                            try {
                                fetchChapter(n, c.path, true) { k, why -> pr.note(c.path, "↻ " + L("Reintento $k/3 de «${c.name}»: ", "Retry $k/3 of \"${c.name}\": ") + why.take(70)) }
                            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                synchronized(failed) { failed += c.name + ": " + (e.message ?: "") }
                                ErrorLog.note("Descarga ${n.title}", "${c.name}: ${e.message}")
                            }
                            pr.clear(c.path)
                            pr.step(c.name, System.currentTimeMillis() - t0)
                        }
                    }
                }.awaitAll()
            }
            Library.flushDirty()
            t.partial = failed.isNotEmpty()
            val time = L(" en ", " in ") + fmtTime(System.currentTimeMillis() - t.startedAt)
            if (failed.isEmpty()) L("${todo.size} capítulos descargados", "${todo.size} chapters downloaded") + time
            else L("${todo.size - failed.size} descargados, ${failed.size} con error", "${todo.size - failed.size} downloaded, ${failed.size} failed") + time +
                "\n" + failed.take(10).joinToString("\n")
        }
    }

    /** Busca capítulos nuevos en las novelas de la biblioteca. */
    fun checkNew(keys: List<String>? = null): Task {
        return Work.launch(L("Buscando capítulos nuevos", "Checking for new chapters")) { t ->
            val list = (keys ?: Library.novels.values.filter { it.inLibrary && it.sourceId != "local" }.map { it.key })
            if (list.isEmpty()) return@launch L("Tus novelas son archivos del teléfono: no tienen capítulos nuevos que buscar en internet.",
                "Your novels are phone files: there are no new chapters to look for online.")
            var found = 0
            val errors = mutableListOf<String>()
            list.forEachIndexed { i, key ->
                val n = Library.get(key) ?: return@forEachIndexed
                Work.report(t, L("Revisando ", "Checking ") + "${i + 1} / ${list.size}: ${n.title}\n" + L("Fuente: ", "Source: ") +
                    (Sources.get(n.sourceId)?.name ?: n.sourceId) + "\n" + L("Transcurrido ", "Elapsed ") + fmtTime(System.currentTimeMillis() - t.startedAt) +
                    (if (errors.isNotEmpty()) "\n⚠ " + L("${errors.size} con error hasta ahora", "${errors.size} failed so far") else ""),
                    i.toFloat() / list.size.coerceAtLeast(1))
                try {
                    val src = Sources.get(n.sourceId) ?: error("sin fuente")
                    val before = n.newCount
                    val d = src.details(n.path)
                    val after = Library.upsert(n.sourceId, n.path, d, markNew = true)
                    found += (after.newCount - before).coerceAtLeast(0)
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
fun saveToDownloads(ctx: Context, name: String, mime: String, subdir: String = "", write: (OutputStream) -> Unit): Uri {
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, mime)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Shorekeeper" + (if (subdir.isNotBlank()) "/$subdir" else ""))
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val r = ctx.contentResolver
    val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error(L("No se pudo crear el archivo", "Could not create file"))
    try {
        r.openOutputStream(uri)!!.use { write(it) }
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        try { r.update(uri, values, null, null) } catch (_: android.database.sqlite.SQLiteConstraintException) {
            // Android todavía recuerda un archivo con ese nombre que se borró por fuera: se guarda con otro.
            val dot = name.lastIndexOf('.').let { if (it > 0) it else name.length }
            values.put(MediaStore.Downloads.DISPLAY_NAME, name.take(dot) + " " + System.currentTimeMillis() / 1000 % 100000 + name.drop(dot))
            r.update(uri, values, null, null)
        }
    } catch (e: Exception) {
        r.delete(uri, null, null); throw e
    }
    return uri
}

fun safeFileName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "Shorekeeper" }

/** Nombre de archivo que nunca pierde el final («(1-100)»): si es muy largo se acorta el título, por palabras. */
fun fileNameWith(title: String, end: String): String {
    val tail = end.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
    var t = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().ifBlank { "Shorekeeper" }
    // Android admite 255 bytes por nombre; el chino usa 3 por letra. Se deja sitio para la extensión.
    fun fits(s: String) = s.length + tail.length <= 100 && (s + tail).toByteArray().size <= 200
    if (!fits(t)) {
        while (t.isNotEmpty() && !fits("$t…")) t = t.dropLast(1)
        t.lastIndexOf(' ').let { if (it > t.length * 0.6f) t = t.take(it) }
        t = t.trimEnd(' ', ',', ':', ';', '-', '(') + "…"
    }
    return t + tail
}

/** Exporta capítulos a EPUB, PDF o DOCX (opcionalmente traducidos). */
object Exporter {
    /** [manual] = crea un DOCX sin traducir para Google Traductor; luego se importa y se convierte a [format]. */
    /** Tareas de exportación (para la cola). */
    private val exportTasks = java.util.Collections.synchronizedList(ArrayList<Task>())

    fun export(n: LibNovel, from: Int, to: Int, format: String, translate0: Boolean, manual: Boolean = false, pick: List<Int>? = null,
               queued: Boolean = false, engine: String = Prefs.translator): Task {
        val a = org.json.JSONObject().put("key", n.key).put("from", from).put("to", to).put("format", format).put("translate", translate0)
            .put("manual", manual).put("queued", queued).put("lang", Prefs.targetLang).put("engine", engine).put("phone", Prefs.phoneBackup)
        val chs = Library.chapters(n.key)
        a.put("ends", Jobs.marks(chs, listOf(from.coerceIn(0, (chs.size - 1).coerceAtLeast(0)), to.coerceIn(0, (chs.size - 1).coerceAtLeast(0)))))
        if (pick != null) a.put("pick", org.json.JSONArray(pick)).put("marks", Jobs.marks(chs, pick))
        return run(Jobs.create("export", (if (manual) L("Preparando para Google Traductor: ", "Preparing for Google Translate: ")
            else L("Exportando ", "Exporting ") + format.uppercase() + ": ") + n.title, a))
    }

    /** Título traducido, guardado para no pedirlo otra vez al continuar. [net] = false: solo si ya estaba. */
    private suspend fun titleOf(key: String, path: String, title: String, lang: String, engine: String, phone: Boolean, net: Boolean): String {
        Library.loadTranslation(key, "titulo|$path", lang)?.let { if (it.size == 2 && it[1] == title) return ChapNames.fix(it[0]) }
        if (!net) return title
        val r = try { Translator.translate(listOf(title), "auto", lang, engine, phone).firstOrNull() }
            catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        if (r.isNullOrBlank()) return title
        Library.saveTranslation(key, "titulo|$path", lang, listOf(r, title))
        return ChapNames.fix(r)
    }

    /** Empieza o continúa una recopilación. Lo ya bajado y traducido se toma de la biblioteca. */
    fun run(j: SavedJob): Task {
        val a = j.args
        val n = Library.get(a.getString("key")) ?: error(L("La novela ya no está en la app", "The novel is no longer in the app"))
        val format = a.getString("format")
        val translate0 = a.optBoolean("translate"); val manual = a.optBoolean("manual"); val queued = a.optBoolean("queued")
        val pick = a.optJSONArray("pick")?.let { Jobs.ints(it) }
        val lang = a.optString("lang").ifBlank { Prefs.targetLang }
        val engine = a.optString("engine").ifBlank { Prefs.translator }; val phone = a.optBoolean("phone")
        val force = a.optBoolean("force")          // «Crear así»: el archivo sale con lo que haya
        return Work.launch(j.title, j) { t ->
            fun stopHere(msg: String): Nothing { Jobs.setArg(j.id, "canForce", true); throw java.io.IOException(msg) }
            Translator.resetEdge()
            // «A la cola»: espera su turno sin descargar nada hasta que terminen las exportaciones anteriores.
            val before = synchronized(exportTasks) {
                exportTasks.removeAll { it.done }
                exportTasks.toList().also { exportTasks += t }
            }
            if (queued) while (before.any { !it.done }) {
                t.text = L("En la cola: empieza cuando terminen ${before.count { !it.done }} exportaciones", "Queued: starts after ${before.count { !it.done }} exports")
                delay(1500)
            }
            val translate = translate0 && !manual
            val chs = Library.chapters(n.key)
            // Capítulos elegidos a mano (pueden no ser seguidos) o un rango «desde–hasta».
            val (from, to) = Jobs.span(chs, a)
            val range = (pick?.let { Jobs.places(chs, a.optString("marks")) ?: it })?.filter { it in chs.indices }?.distinct()?.sorted() ?: (from.coerceAtLeast(0)..to.coerceAtMost(chs.size - 1)).toList()
            require(range.isNotEmpty()) { L("No elegiste capítulos", "No chapters chosen") }
            val out = ArrayList<Chapter>()
            val sem = Semaphore(Prefs.parallel.coerceIn(1, 8))
            val results = arrayOfNulls<Chapter>(range.size)
            val failed = mutableListOf<String>()
            val pr = Progress(t)
            pr.ai = (engine == "ai" || (engine == "auto" && "ai" in Prefs.autoEngines)) && AiTranslator.active().isNotEmpty()
            t.render = { pr.render() }
            val srcName = Sources.get(n.sourceId)?.name ?: n.sourceId

            // Fase 1: capítulos que faltan por descargar.
            val missing = range.filter { !Library.isDownloaded(n.key, chs[it].path) }
            val texts = HashMap<Int, List<String>>()
            val dlStreak = AtomicInteger()
            var lastError = ""
            pr.phase(if (missing.isEmpty()) L("Todos los capítulos ya estaban guardados", "All chapters already saved")
                else L("Descargando ${missing.size} capítulos de $srcName (${range.size - missing.size} ya guardados)",
                    "Downloading ${missing.size} chapters from $srcName (${range.size - missing.size} already saved)"),
                missing.size, 0f, if (translate) 0.45f else 0.9f)
            withContext(Dispatchers.IO) {
                range.mapIndexed { k, i ->
                    async {
                        sem.withPermit {
                            val c = chs[i]
                            val wasMissing = i in missing
                            val t0 = System.currentTimeMillis()
                            // Muchos fallos seguidos (sin internet o sitio caído): no se insiste con cada capítulo.
                            if (wasMissing && dlStreak.get() >= 8) {
                                synchronized(failed) { failed += c.name }
                                results[k] = Chapter(c.name, listOf(L("[No se pudo obtener este capítulo]", "[Could not get this chapter]")))
                                return@withPermit
                            }
                            try {
                                val p = fetchChapter(n, c.path, true) { a, why ->
                                    pr.note(c.path, "↻ " + L("Reintento $a/3 de «${c.name}»: ", "Retry $a/3 of \"${c.name}\": ") + why.take(70))
                                }.filter { !it.startsWith(IMG) }
                                synchronized(texts) { texts[k] = p }
                                if (wasMissing) dlStreak.set(0)
                            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                synchronized(failed) { failed += c.name }
                                dlStreak.incrementAndGet(); lastError = e.message ?: ""
                                results[k] = Chapter(c.name, listOf(L("[No se pudo obtener este capítulo: ", "[Could not get this chapter: ") + e.message + "]"))
                            }
                            pr.clear(c.path)
                            if (wasMissing) pr.step(c.name, System.currentTimeMillis() - t0)
                        }
                    }
                }.awaitAll()
            }

            // Fase 1b: los que fallaron se reintentan al final, uno por uno y con calma
            // (casi siempre fallan porque el sitio frenó por pedir muchos a la vez).
            val failedIdx = range.indices.filter { results[it] != null && texts[it] == null }
            if (failedIdx.isNotEmpty() && dlStreak.get() < 8 && !force) {
                pr.phase(L("Reintentando ${failedIdx.size} capítulos que fallaron, uno por uno…", "Retrying ${failedIdx.size} failed chapters one by one…"),
                    failedIdx.size, if (translate) 0.45f else 0.9f, if (translate) 0.48f else 0.93f)
                withContext(Dispatchers.IO) {
                    for (k in failedIdx) {
                        val c = chs[range[k]]
                        val t0 = System.currentTimeMillis()
                        for (round in 0 until 3) {
                            delay(4000L * (round + 1))
                            try {
                                val p = fetchChapter(n, c.path, true) { a2, why ->
                                    pr.note(c.path, "↻ " + L("«${c.name}»: ", "\"${c.name}\": ") + why.take(70))
                                }.filter { !it.startsWith(IMG) }
                                texts[k] = p; results[k] = null
                                synchronized(failed) { failed.remove(c.name) }
                                break
                            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                results[k] = Chapter(c.name, listOf(L("[No se pudo obtener este capítulo: ", "[Could not get this chapter: ") + e.message + "]"))
                                ErrorLog.note("Exportar ${n.title}", "${c.name}: ${e.message}")
                            }
                        }
                        pr.clear(c.path)
                        pr.step(c.name, System.currentTimeMillis() - t0)
                    }
                }
            }

            val lost = range.indices.count { texts[it] == null }
            if (!force && lost > maxOf(3, range.size / 10)) stopHere(L("Faltan $lost capítulos por descargar (${lastError.take(80)}). Los demás ya quedaron guardados: toca «Continuar» y solo se buscan los que faltan.",
                "$lost chapters are still missing (${lastError.take(80)}). The rest are saved: tap \"Continue\" to fetch only the missing ones."))

            // Fase 2: traducción (usa las traducciones ya guardadas).
            if (translate) {
                val toTranslate = texts.keys.filter { Library.loadTranslation(n.key, chs[range[it]].path, lang, texts[it]) == null }
                pr.phase(L("Traduciendo ${toTranslate.size} capítulos a ${langName(lang)} (${texts.size - toTranslate.size} ya traducidos)",
                    "Translating ${toTranslate.size} chapters to ${langName(lang)} (${texts.size - toTranslate.size} already translated)"),
                    toTranslate.size, 0.45f, 0.92f, translating = true)
            }
            val untranslated = java.util.Collections.synchronizedSet(java.util.TreeSet<Int>())
            val trStreak = AtomicInteger()
            suspend fun translateOne(k: Int) {
                val c = chs[range[k]]
                val original = texts[k]!!
                val cached = Library.loadTranslation(n.key, c.path, lang, original)
                // Traductores caídos o «Crear así»: se deja el original sin insistir.
                if (cached == null && (force || trStreak.get() >= 5)) { untranslated += k; results[k] = Chapter(c.name, original); return }
                val t0 = System.currentTimeMillis()
                try {
                    val paras = cached ?: Translator.translate(original, "auto", lang, engine, phone).also { Library.saveTranslation(n.key, c.path, lang, it) }
                    if (cached == null) trStreak.set(0)
                    results[k] = Chapter(titleOf(n.key, c.path, c.name, lang, engine, phone, net = !force && trStreak.get() < 5), paras)
                    untranslated -= k
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    trStreak.incrementAndGet(); lastError = e.message ?: ""
                    untranslated += k; results[k] = Chapter(c.name, original)
                }
                if (cached == null) pr.step(c.name, System.currentTimeMillis() - t0)
            }
            withContext(Dispatchers.IO) {
                texts.keys.sorted().map { k ->
                    async {
                        sem.withPermit {
                            if (translate) { translateOne(k); return@withPermit }
                            results[k] = Chapter(chs[range[k]].name, texts[k]!!)
                        }
                    }
                }.awaitAll()
                // Los que fallaron sueltos se repiten al final, uno por uno.
                val again = untranslated.toList()
                if (again.isNotEmpty() && !force && trStreak.get() < 5) {
                    pr.phase(L("Repitiendo ${again.size} capítulos que no se tradujeron…", "Retrying ${again.size} untranslated chapters…"), again.size, 0.92f, 0.94f, translating = true)
                    for (k in again) { delay(5000); translateOne(k) }
                }
            }
            if (untranslated.isNotEmpty()) {
                if (!force) stopHere(L("Faltan ${untranslated.size} capítulos por traducir (${lastError.take(90)}). Lo demás ya quedó guardado: espera un rato y toca «Continuar».",
                    "${untranslated.size} chapters are still untranslated (${lastError.take(90)}). The rest is saved: wait a while and tap \"Continue\"."))
                untranslated.forEach { failed += chs[range[it]].name + L(" (sin traducir)", " (untranslated)") }
            }
            pr.phase(L("Creando el archivo ${if (manual) "DOCX" else format.uppercase()}…", "Building ${if (manual) "DOCX" else format.uppercase()} file…"), 0, 0.95f, 1f)
            val names = Names.of(n.key)          // los nombres que corregiste también salen bien en el archivo
            results.forEach { if (it != null) out += if (names.empty) it else Chapter(names.fix(it.title), names.fix(it.paragraphs)) }
            val cover = n.cover?.let { Covers.normalize(Http.bytes(it)) }
            var summary = n.summary
            var title = n.title
            if (translate) {
                if (!force) summary = try { Translator.translate(summary.lines().filter { it.isNotBlank() }, "auto", lang, engine, phone).joinToString("\n") }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { summary }
                title = titleOf(n.key, "novela", title, lang, engine, phone, net = !force)
            }
            val link = Sources.get(n.sourceId)?.takeIf { it.kind != "local" }?.webUrl(n.path).orEmpty()
            val contiguous = range.last() - range.first() + 1 == range.size
            val suffix = when {
                range.size == chs.size -> ""
                contiguous -> " (${range.first() + 1}-${range.last() + 1})"
                else -> L(" (${range.size} capítulos elegidos)", " (${range.size} chosen chapters)")
            }
            val name = fileNameWith(title, suffix)
            val ctx = App.ctx
            if (manual) {
                val file = fileNameWith(title, "$suffix (para traducir)") + ".docx"
                saveToDownloads(ctx, file, "application/vnd.openxmlformats-officedocument.wordprocessingml.document") {
                    DocxBuilder.build(it, title, n.author, summary, cover, out, link)
                }
                withContext(Dispatchers.Main) { ManualJob(n.key, format, file, out.size, Jobs.marks(chs, range)).let { m -> ManualTranslate.keep(m); ManualTranslate.job = m } }
                return@launch L("Listo: «$file». Toca «Traducir aquí», o súbelo a un traductor e importa el traducido.",
                    "Ready: \"$file\". Tap \"Translate here\", or upload it to a translator and import the result.")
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
            t.partial = failed.isNotEmpty()
            L("Guardado en Descargas/Shorekeeper: ", "Saved to Downloads/Shorekeeper: ") + "$name.$format" +
                L(" · tardó ", " · took ") + fmtTime(System.currentTimeMillis() - t.startedAt) +
                (if (failed.isNotEmpty()) "\n" + L("Capítulos con error: ", "Failed chapters: ") + failed.size + "\n" + failed.take(8).joinToString("\n") +
                    "\n" + L("Toca «Continuar» para intentar solo los que faltan y crear el archivo de nuevo.", "Tap \"Continue\" to retry only the missing ones and build the file again.") else "")
        }
    }
}


/** Audiolibro en MP3: un archivo por capítulo con la voz neural de Edge elegida. */
object AudioExport {
    private fun chunks(title: String, paras: List<String>): List<String> {
        val out = ArrayList<String>()
        out += title
        val cur = StringBuilder()
        for (p in paras) {
            if (cur.isNotEmpty() && cur.length + p.length > 2500) { out += cur.toString(); cur.setLength(0) }
            if (p.length > 2500) { p.chunked(2500).forEach { out += it }; continue }
            if (cur.isNotEmpty()) cur.append("\n")
            cur.append(p)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out.filter { s -> s.any { it.isLetterOrDigit() } }
    }

    fun engineName(e: String) = when (e) {
        "piper" -> "Piper (" + (Piper.VOICES.firstOrNull { it.id == Prefs.piperVoice }?.let { it.name } ?: Prefs.piperVoice) + ")"
        "system" -> L("voz del teléfono", "phone voice")
        else -> "Edge (" + Prefs.ttsVoice.substringAfterLast('-').removeSuffix("Neural") + ")"
    }

    /** engine: edge (MP3, con internet) · piper o system (M4A, sin internet). */
    fun export(n: LibNovel, from: Int, to: Int, translate: Boolean, engine: String = "edge"): Task =
        run(Jobs.create("audio", L("Creando audiolibro: ", "Creating audiobook: ") + n.title, org.json.JSONObject().put("key", n.key).put("from", from).put("to", to)
            .put("ends", Library.chapters(n.key).let { l -> Jobs.marks(l, listOf(from.coerceIn(0, (l.size - 1).coerceAtLeast(0)), to.coerceIn(0, (l.size - 1).coerceAtLeast(0)))) })
            .put("translate", translate).put("voice", engine).put("lang", Prefs.targetLang).put("engine", Prefs.translator).put("phone", Prefs.phoneBackup)))

    /** Empieza o continúa: los capítulos que ya tienen su archivo no se repiten. */
    fun run(j: SavedJob): Task {
        val a = j.args
        val n = Library.get(a.getString("key")) ?: error(L("La novela ya no está en la app", "The novel is no longer in the app"))
        val translate = a.optBoolean("translate"); val engine = a.optString("voice", "edge")
        val lang = a.optString("lang").ifBlank { Prefs.targetLang }
        val trEngine = a.optString("engine").ifBlank { Prefs.translator }; val phone = a.optBoolean("phone")
        return Work.launch(j.title, j) { t ->
            val chs = Library.chapters(n.key)
            val (from, to) = Jobs.span(chs, a)
            val ready = (Jobs.places(chs, a.optString("doneMarks")) ?: Jobs.ints(a.optJSONArray("done"))).toMutableSet()
            val range = (from.coerceAtLeast(0)..to.coerceAtMost(chs.size - 1)).filter { it !in ready }
            if (range.isEmpty() && ready.isNotEmpty()) return@launch L("Todos los capítulos ya estaban creados", "All chapters were already created")
            require(range.isNotEmpty()) { L("Rango vacío", "Empty range") }
            if (engine == "piper") require(Piper.installed(Prefs.piperVoice)) {
                L("Primero descarga la voz Piper elegida (lector → audífonos → ⚙)", "Download the chosen Piper voice first (reader → headphones → ⚙)")
            }
            val pr = Progress(t)
            t.render = { pr.render() }
            val voice = Prefs.ttsVoice.takeIf { it.endsWith("Neural") } ?: "es-MX-DaliaNeural"
            val ext = if (engine == "edge") "mp3" else "m4a"
            pr.phase(L("Generando ${range.size} capítulos en ${ext.uppercase()} con ", "Generating ${range.size} ${ext.uppercase()} chapters with ") +
                engineName(engine), range.size, translating = translate)
            val folder = safeFileName(n.title)
            val failed = ArrayList<String>()
            val sys = if (engine == "system") SystemTtsFile(App.ctx).also { it.open() } else null
            val names = Names.of(n.key)
            val tmpWav = File(App.ctx.cacheDir, "mp3_parte_${j.id}.wav")
            try {
                for (i in range) {
                    val c = chs[i]
                    val t0 = System.currentTimeMillis()
                    val tmpOut = File(App.ctx.cacheDir, "audiolibro_${j.id}.m4a")
                    try {
                        var paras = fetchChapter(n, c.path, true).filter { !it.startsWith(IMG) }
                        if (translate) paras = Library.loadTranslation(n.key, c.path, lang, paras)
                            ?: Translator.translate(paras, "auto", lang, trEngine, phone).also { Library.saveTranslation(n.key, c.path, lang, it) }
                        paras = VoiceFilter.paragraphs(names.fix(paras)).ifEmpty { paras }
                        val parts = if (engine == "edge") chunks(c.name, paras) else chunks(c.name, paras).flatMap { splitShort(it) }
                        val audio = java.io.ByteArrayOutputStream()
                        var aac: AacWriter? = null
                        try {
                            parts.forEachIndexed { k, text ->
                                pr.note("parte", "🔊 " + L("«${c.name}»: parte ${k + 1} de ${parts.size}", "\"${c.name}\": part ${k + 1} of ${parts.size}"))
                                var last: Exception? = null
                                for (attempt in 0 until 3) {
                                    try {
                                        when (engine) {
                                            "edge" -> audio.write(EdgeTts.synth(text, voice, Prefs.ttsRate, Prefs.ttsPitch, Prefs.ttsVolume, words = false).mp3)
                                            else -> {
                                                val wav = if (engine == "piper") Piper.synth(Prefs.piperVoice, text, Prefs.ttsRate).wav
                                                          else sys!!.synth(text, tmpWav)
                                                val pcm = readWav(wav)
                                                val w = aac ?: AacWriter(tmpOut, pcm.rate, pcm.channels).also { aac = it }
                                                w.write(pcm.data)
                                                w.silence(if (k == 0) 700 else Prefs.ttsPause.coerceIn(0, 1500))
                                            }
                                        }
                                        last = null; break
                                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                        last = e
                                        pr.note("reintento", "↻ " + L("Reintento ${attempt + 2}/3: ", "Retry ${attempt + 2}/3: ") + (e.message ?: "").take(60))
                                        delay(if (engine == "edge") 3000L * (attempt + 1) else 500L)
                                    }
                                }
                                pr.clear("reintento")
                                last?.let { throw it }
                            }
                            aac?.finish(); aac = null
                        } finally { try { aac?.finish() } catch (_: Exception) { } }
                        pr.clear("parte")
                        val name = "%03d - %s.%s".format(i + 1, safeFileName(c.name).take(60), ext)
                        if (engine == "edge") saveToDownloads(App.ctx, name, "audio/mpeg", "Audio/$folder") { it.write(audio.toByteArray()) }
                        else saveToDownloads(App.ctx, name, "audio/mp4", "Audio/$folder") { o -> tmpOut.inputStream().use { it.copyTo(o) } }
                        ready += i; Jobs.setArg(j.id, "doneMarks", Jobs.marks(chs, ready))
                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        failed += c.name + ": " + (e.message ?: "")
                        ErrorLog.note("Audiolibro ${n.title}", "${c.name}: ${e.message}")
                    } finally { tmpOut.delete() }
                    pr.step(c.name, System.currentTimeMillis() - t0)
                }
            } finally { sys?.close(); tmpWav.delete() }
            t.partial = failed.isNotEmpty()
            L("Guardado en Descargas/Shorekeeper/Audio/$folder", "Saved to Downloads/Shorekeeper/Audio/$folder") +
                L(" · tardó ", " · took ") + fmtTime(System.currentTimeMillis() - t.startedAt) +
                (if (failed.isNotEmpty()) "\n" + L("Con error: ", "Failed: ") + failed.size + "\n" + failed.take(6).joinToString("\n") else "")
        }
    }

    /** Piper y la voz del teléfono van mejor con trozos cortos (por frases, ~400 letras). */
    private fun splitShort(text: String): List<String> {
        if (text.length <= 450) return listOf(text)
        val out = ArrayList<String>(); val cur = StringBuilder()
        for (s in text.split(Regex("(?<=[.!?¡¿…。！？\n])\\s+"))) {
            if (cur.isNotEmpty() && cur.length + s.length > 400) { out += cur.toString(); cur.setLength(0) }
            if (s.length > 450) { s.chunked(400).forEach { out += it }; continue }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(s)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out.filter { x -> x.any { it.isLetterOrDigit() } }
    }
}
