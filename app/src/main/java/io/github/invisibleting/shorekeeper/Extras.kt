package io.github.invisibleting.shorekeeper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// ── Fondo vivo: mariposas de luz, destellos y movimiento al inclinar ──

object Live {
    var on by mutableStateOf(Prefs.getString("liveBg", "1") == "1")
    var tilt by mutableStateOf(Prefs.getString("liveTilt", "1") == "1")
    var haptics by mutableStateOf(Prefs.getString("haptics", "1") == "1")
    /** Cristal líquido real (Android 13+). */
    var liquid by mutableStateOf(Prefs.getString("liquidGlass", "1") == "1")
    fun putLiquid(v: Boolean) { liquid = v; Prefs.setString("liquidGlass", if (v) "1" else "0") }
    fun putOn(v: Boolean) { on = v; Prefs.setString("liveBg", if (v) "1" else "0") }
    fun putTilt(v: Boolean) { tilt = v; Prefs.setString("liveTilt", if (v) "1" else "0") }
    fun putHaptics(v: Boolean) { haptics = v; Prefs.setString("haptics", if (v) "1" else "0") }

    // Inclinación suavizada (-1..1), compartida por todos los fondos.
    var tx by mutableFloatStateOf(0f)
    var ty by mutableFloatStateOf(0f)
}

/** Escucha la inclinación del teléfono mientras el fondo esté en pantalla. */
@Composable
fun TiltListener() {
    if (!Live.on || !Live.tilt) return
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val s = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val x = (e.values[0] / 9.81f).coerceIn(-1f, 1f)
                val y = ((e.values[1] / 9.81f) - 0.75f).coerceIn(-1f, 1f)
                Live.tx += (x - Live.tx) * 0.08f
                Live.ty += (y - Live.ty) * 0.08f
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (s != null) sm.registerListener(l, s, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }
}

private class LiveFly(val x: Float, val y: Float, val size: Float, val speed: Float, val phase: Float, val flap: Float, val hue: Int)
private class LiveSpark(val x: Float, val y: Float, val size: Float, val speed: Float, val phase: Float)

/** Capa animada encima de la imagen de fondo. Solo se redibuja; no recalcula la pantalla. */
@Composable
fun LiveLayer(dark: Boolean) {
    if (!Live.on) return
    val flies = remember {
        val r = java.util.Random(7)
        List(7) { LiveFly(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat() * 0.7f, 0.012f + r.nextFloat() * 0.018f,
            r.nextFloat() * 6.28f, 5f + r.nextFloat() * 3f, r.nextInt(3)) }
    }
    val sparks = remember {
        val r = java.util.Random(11)
        List(26) { LiveSpark(r.nextFloat(), r.nextFloat() * 0.85f, 0.5f + r.nextFloat(), 0.6f + r.nextFloat() * 1.4f, r.nextFloat() * 6.28f) }
    }
    val time = produceState(0f) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { value = (it - start) / 1_000_000_000f }
    }
    val colors = listOf(Color(0xFFB9D8FF), Color(0xFFCBB8FF), Color(0xFF9FE6FF))
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val k = if (dark) 1f else 0.7f
        // Destellos que brillan y se apagan.
        for (s in sparks) {
            val a = ((sin(t * s.speed + s.phase) + 1f) / 2f).let { it * it } * 0.9f * k
            if (a < 0.03f) continue
            val c = Offset(s.x * size.width + Live.tx * 10f, s.y * size.height + Live.ty * 10f)
            star(c, 5f * s.size * density / 2.6f, Color.White.copy(alpha = a))
        }
        // Mariposas que suben despacio, ondulando, y aletean.
        for (f in flies) {
            val prog = ((f.y - t * f.speed) % 1f + 1f) % 1f
            val x = (f.x + sin(t * 0.35f + f.phase) * 0.07f) * size.width + Live.tx * 22f
            val y = (prog * 1.2f - 0.1f) * size.height + Live.ty * 22f
            val edge = minOf(prog, 1f - prog).coerceIn(0f, 0.15f) / 0.15f
            val wing = abs(cos(t * f.flap + f.phase)).coerceAtLeast(0.18f)
            butterfly(Offset(x, y), 13f * f.size * density / 2.6f, wing, sin(t * 0.5f + f.phase) * 18f,
                colors[f.hue].copy(alpha = 0.75f * edge * k))
        }
    }
}

private fun DrawScope.star(c: Offset, r: Float, color: Color) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = color.alpha * 0.45f), Color.Transparent), c, r * 3f), r * 3f, c)
    val p = Path().apply {
        moveTo(c.x, c.y - r * 1.6f); lineTo(c.x + r * 0.3f, c.y - r * 0.3f); lineTo(c.x + r * 1.6f, c.y)
        lineTo(c.x + r * 0.3f, c.y + r * 0.3f); lineTo(c.x, c.y + r * 1.6f); lineTo(c.x - r * 0.3f, c.y + r * 0.3f)
        lineTo(c.x - r * 1.6f, c.y); lineTo(c.x - r * 0.3f, c.y - r * 0.3f); close()
    }
    drawPath(p, color)
}

private fun DrawScope.butterfly(c: Offset, s: Float, wing: Float, angle: Float, color: Color) {
    if (color.alpha < 0.02f) return
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = color.alpha * 0.35f), Color.Transparent), c, s * 3.2f), s * 3.2f, c)
    translate(c.x, c.y) {
        rotate(angle, Offset.Zero) {
            scale(wing, 1f, Offset.Zero) {
                for (side in listOf(-1f, 1f)) {
                    drawOval(color, Offset(if (side < 0) -s * 1.15f else s * 0.05f, -s * 1.1f), androidx.compose.ui.geometry.Size(s * 1.1f, s * 1.05f))
                    drawOval(color.copy(alpha = color.alpha * 0.8f), Offset(if (side < 0) -s * 0.85f else s * 0.1f, -s * 0.05f), androidx.compose.ui.geometry.Size(s * 0.75f, s * 0.85f))
                }
            }
            drawLine(color, Offset(0f, -s * 0.9f), Offset(0f, s * 0.7f), strokeWidth = s * 0.16f)
        }
    }
}

// ── Vibración suave ──

object Haptics {
    fun tick(ctx: Context) = vibrate(ctx, if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_TICK else -1)
    fun done(ctx: Context) = vibrate(ctx, if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_DOUBLE_CLICK else -1)

    private fun vibrate(ctx: Context, effect: Int) {
        if (!Live.haptics || effect < 0) return
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                    else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            v.vibrate(VibrationEffect.createPredefined(effect))
        } catch (_: Exception) { }
    }
}

// ── Estadísticas del lector ──

object Stats {
    var chapters by mutableStateOf(Prefs.getString("stChapters", "0").toIntOrNull() ?: 0); private set
    var readMs by mutableStateOf(Prefs.getString("stRead", "0").toLongOrNull() ?: 0L); private set
    var listenMs by mutableStateOf(Prefs.getString("stListen", "0").toLongOrNull() ?: 0L); private set
    var days by mutableStateOf(Prefs.getString("stDays", "0").toIntOrNull() ?: 0); private set
    val since: String get() = Prefs.getString("stSince", "").ifBlank { LocalDate.now().toString().also { Prefs.setString("stSince", it) } }

    @Synchronized private fun touchDay() {
        val today = LocalDate.now().toString()
        if (Prefs.getString("stLastDay", "") != today) {
            Prefs.setString("stLastDay", today); days++; Prefs.setString("stDays", days.toString())
        }
        since
    }

    @Synchronized private fun addNovel(key: String, ms: Long) {
        val o = try { JSONObject(Prefs.getString("stNovels", "{}")) } catch (_: Exception) { JSONObject() }
        o.put(key, o.optLong(key) + ms)
        Prefs.setString("stNovels", o.toString())
    }

    fun chapterDone() { touchDay(); chapters++; Prefs.setString("stChapters", chapters.toString()) }

    fun addRead(key: String, ms: Long) {
        if (ms < 3000) return
        val m = ms.coerceAtMost(3 * 3600_000L)
        touchDay(); readMs += m; Prefs.setString("stRead", readMs.toString()); addNovel(key, m)
    }

    fun addListen(key: String, ms: Long) {
        if (ms <= 0) return
        val m = ms.coerceAtMost(600_000L)
        touchDay(); listenMs += m; Prefs.setString("stListen", listenMs.toString()); if (key.isNotBlank()) addNovel(key, m)
    }

    /** La novela con más tiempo (leyendo + escuchando). */
    fun favorite(): LibNovel? {
        val o = try { JSONObject(Prefs.getString("stNovels", "{}")) } catch (_: Exception) { return null }
        return o.keys().asSequence().filter { Library.novels[it] != null }.maxByOrNull { o.optLong(it) }?.let { Library.novels[it] }
    }

    fun hours(ms: Long): String {
        val m = ms / 60_000
        return if (m < 60) "$m min" else "%d h %02d min".format(m / 60, m % 60)
    }
}

/** Dibuja la tarjeta de perfil como imagen (1080×1350) para guardarla o compartirla. */
fun profileCard(ctx: Context, name: String): Bitmap {
    val w = 1080; val h = 1350
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val bg = BitmapFactory.decodeResource(ctx.resources, R.drawable.fondo)
    if (bg != null) {
        val sc = maxOf(w.toFloat() / bg.width, h.toFloat() / bg.height)
        val dw = bg.width * sc; val dh = bg.height * sc
        c.drawBitmap(bg, null, android.graphics.RectF((w - dw) / 2, 0f, (w + dw) / 2, dh), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    val shade = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0x22080614, 0x99080614.toInt(), 0xF2080614.toInt()),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shade)
    val serif = try { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.lora) } catch (_: Exception) { null }
    fun p(size: Float, color: Int, font: android.graphics.Typeface? = serif, center: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; typeface = font; if (center) textAlign = Paint.Align.CENTER
        setShadowLayer(12f, 0f, 3f, 0x99000000.toInt())
    }
    val cx = w / 2f
    c.drawText(name.ifBlank { L("Lector", "Reader") }, cx, 690f, p(104f, 0xFFFFFFFF.toInt(), center = true))
    c.drawText(L("LECTOR DE SHOREKEEPER", "SHOREKEEPER READER"), cx, 750f, p(30f, 0xFFB9D8FF.toInt(), android.graphics.Typeface.DEFAULT_BOLD, true).apply { letterSpacing = 0.25f })
    c.drawText(L("Leyendo desde ", "Reading since ") + Stats.since, cx, 800f, p(32f, 0xCCFFFFFF.toInt(), center = true).apply { textSkewX = -0.2f })
    val stats = listOf(
        Stats.chapters.toString() to L("capítulos", "chapters"),
        Stats.hours(Stats.readMs) to L("leyendo", "reading"),
        Stats.hours(Stats.listenMs) to L("escuchando", "listening"),
    )
    val col = w / 3f
    stats.forEachIndexed { i, (v, l) ->
        val x = col * i + col / 2
        c.drawText(v, x, 960f, p(if (v.length > 7) 50f else 66f, 0xFFFFFFFF.toInt(), center = true))
        c.drawText(l.uppercase(), x, 1010f, p(26f, 0xFFB9D8FF.toInt(), android.graphics.Typeface.DEFAULT_BOLD, true).apply { letterSpacing = 0.15f })
    }
    Stats.favorite()?.let { f ->
        c.drawText(L("NOVELA FAVORITA", "FAVORITE NOVEL"), cx, 1120f, p(26f, 0xFFB9D8FF.toInt(), android.graphics.Typeface.DEFAULT_BOLD, true).apply { letterSpacing = 0.2f })
        val t = if (f.title.length > 34) f.title.take(33) + "…" else f.title
        c.drawText(t, cx, 1180f, p(48f, 0xFFFFFFFF.toInt(), center = true))
    }
    c.drawText("Shorekeeper · ${Stats.days} " + L("días activos", "active days"), cx, 1295f, p(26f, 0x99FFFFFF.toInt(), android.graphics.Typeface.DEFAULT, true))
    return bmp
}

@Suppress("unused") private val TAU = (2 * PI).toFloat()
