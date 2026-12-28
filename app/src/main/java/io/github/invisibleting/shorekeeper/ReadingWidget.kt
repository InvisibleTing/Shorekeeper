package io.github.invisibleting.shorekeeper

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** La última novela leída o escuchada (o la última añadida, si aún no se empezó ninguna). */
fun lastNovel(): LibNovel? {
    val listenKey = Prefs.getString("lastListen", "")
    val listenAt = Prefs.getString("lastListenAt", "0").toLongOrNull() ?: 0L
    fun at(n: LibNovel) = maxOf(n.lastReadAt, if (n.key == listenKey) listenAt else 0L)
    val mine = Library.novels.values.filter { it.inLibrary }
    return mine.maxByOrNull { at(it) }?.takeIf { at(it) > 0L } ?: mine.maxByOrNull { it.addedAt }
}

/** Widget «Continuar leyendo» para la pantalla de inicio. */
class ReadingWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val r = goAsync()
        Work.scope.launch { try { draw(c.applicationContext, force = true) } finally { r.finish() } }
    }

    override fun onReceive(c: Context, i: Intent) {
        if (i.action != ACT_LISTEN) { super.onReceive(c, i); return }
        val n = lastNovel() ?: return
        if (Speech.active && Speech.novelKey == n.key) Speech.toggle()
        else if (Library.chapters(n.key).isNotEmpty()) {
            Speech.play(n, n.lastChapter.coerceAtLeast(0), null, n.lastPos, Prefs.autoTranslate)
            SpeechService.start(c.applicationContext)      // enseguida: Android solo lo permite justo después del toque
        }
        refresh()
    }

    companion object {
        const val ACT_LISTEN = "sk.widget.listen"
        private var job: Job? = null
        @Volatile private var drawn = ""
        private var art: Bitmap? = null

        private fun ids(c: Context) = AppWidgetManager.getInstance(c)?.getAppWidgetIds(ComponentName(c, ReadingWidget::class.java)) ?: IntArray(0)

        /** Pide a la pantalla de inicio que lo coloque. Devuelve false si el teléfono no lo permite. */
        fun pin(c: Context): Boolean = try {
            val m = AppWidgetManager.getInstance(c)
            m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(ComponentName(c, ReadingWidget::class.java), null, null)
        } catch (e: Exception) { ErrorLog.record("Widget", e); false }

        /** Tras leer, escuchar o cambiar la biblioteca. Junta los avisos seguidos en uno. */
        @Synchronized fun refresh() {
            val c = App.ctx
            job?.cancel()
            job = Work.scope.launch { delay(700); draw(c, force = false) }
        }

        private suspend fun draw(c: Context, force: Boolean) = try {
            val ids = ids(c)
            if (ids.isNotEmpty()) {
                val n = lastNovel()
                val playing = n != null && Speech.playing && Speech.novelKey == n.key
                val sig = if (n == null) "nada" else "${n.key}|${n.title}|${n.cover}|${n.lastChapter}|${n.total}|$playing|${Lang.code}"
                if (force || sig != drawn) {
                    AppWidgetManager.getInstance(c).updateAppWidget(ids, views(c, n, playing))
                    drawn = sig
                }
            }
            Unit
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { ErrorLog.record("Widget", e) }

        private suspend fun views(c: Context, n: LibNovel?, playing: Boolean): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_lectura)
            // Antes de Android 12 la pantalla de inicio no recorta las esquinas: se deja el fondo liso, que ya las trae redondas.
            if (Build.VERSION.SDK_INT >= 31) v.setImageViewBitmap(R.id.w_art, artBitmap(c)) else v.setViewVisibility(R.id.w_art, View.GONE)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            fun open(code: Int, extra: String?) = PendingIntent.getActivity(c, code, Intent(c, MainActivity::class.java).setAction("sk.widget.open$code")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).apply { if (extra != null) putExtra("openReader", extra) }, flags)
            v.setImageViewBitmap(R.id.w_cover, cover(c, n))
            v.setOnClickPendingIntent(android.R.id.background, open(21, null))
            if (n == null) {
                v.setTextViewText(R.id.w_title, "Shorekeeper")
                v.setTextViewText(R.id.w_chapter, L("Tu próxima historia te espera", "Your next story awaits"))
                v.setViewVisibility(R.id.w_bar, View.GONE); v.setViewVisibility(R.id.w_listen, View.GONE)
                v.setTextViewText(R.id.w_read, L("Abrir", "Open")); v.setOnClickPendingIntent(R.id.w_read, open(21, null))
                return v
            }
            val chs = Library.chapters(n.key)
            v.setTextViewText(R.id.w_title, n.title)
            v.setTextViewText(R.id.w_chapter, chs.getOrNull(n.lastChapter)?.name ?: L("Sin empezar", "Not started"))
            v.setViewVisibility(R.id.w_bar, View.VISIBLE); v.setViewVisibility(R.id.w_listen, View.VISIBLE)
            v.setProgressBar(R.id.w_bar, 1000, if (chs.isEmpty()) 0 else (n.lastChapter + 1).coerceAtLeast(0) * 1000 / chs.size, false)
            v.setTextViewText(R.id.w_read, if (n.lastChapter >= 0) L("Leer", "Read") else L("Empezar", "Start"))
            v.setTextViewText(R.id.w_listen, if (playing) L("Pausar", "Pause") else L("Escuchar", "Listen"))
            v.setOnClickPendingIntent(R.id.w_read, open(22, n.key))
            v.setOnClickPendingIntent(R.id.w_cover, open(22, n.key))
            v.setOnClickPendingIntent(R.id.w_listen, PendingIntent.getBroadcast(c, 23, Intent(c, ReadingWidget::class.java).setAction(ACT_LISTEN), flags))
            return v
        }

        /** Un trozo del fondo de la app, oscurecido para que se lea encima. */
        private fun artBitmap(c: Context): Bitmap = art ?: run {
            val o = BitmapFactory.Options().apply { inScaled = false; inMutable = false }
            val full = BitmapFactory.decodeResource(c.resources, R.drawable.fondo, o)
            val w = full.width; val h = w / 2; val y = (full.height * 0.24f).toInt().coerceAtMost(full.height - h)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).apply {
                drawBitmap(full, 0f, -y.toFloat(), null)
                drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), 0f, 0x99070C30.toInt(), 0xC4070C30.toInt(), Shader.TileMode.CLAMP) })
            }
            b.also { art = it }
        }

        /** Portada a 7:10 con esquinas redondas; si la novela no tiene, la noche azul de Shorekeeper. */
        private suspend fun cover(c: Context, n: LibNovel?): Bitmap {
            val w = 252; val h = 360
            val url = n?.cover?.takeIf { it.isNotBlank() && !it.startsWith("sk:") }
            val src: Bitmap? = if (url == null) null else try {
                val r = c.imageLoader.execute(ImageRequest.Builder(c).data(url).size(w * 2, h * 2).allowHardware(false).addHeader("User-Agent", Http.UA).build())
                ((r as? SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(out); val box = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (src != null) p.shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                val k = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
                setLocalMatrix(android.graphics.Matrix().apply { setScale(k, k); postTranslate((w - src.width * k) / 2f, (h - src.height * k) / 2f) })
            } else p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0xFF0B1240.toInt(), 0xFF1E3C9A.toInt(), 0xFF4F86E8.toInt()), null, Shader.TileMode.CLAMP)
            cv.drawRoundRect(box, 26f, 26f, p)
            if (src == null) try {
                val icon = BitmapFactory.decodeResource(c.resources, R.drawable.fondo_mariposa, BitmapFactory.Options().apply { inScaled = false })
                val k = w * 0.74f / icon.width
                cv.drawBitmap(icon, android.graphics.Matrix().apply { setScale(k, k); postTranslate((w - icon.width * k) / 2f, (h - icon.height * k) / 2f) }, Paint(Paint.FILTER_BITMAP_FLAG))
            } catch (_: Exception) { }
            return out
        }
    }
}
