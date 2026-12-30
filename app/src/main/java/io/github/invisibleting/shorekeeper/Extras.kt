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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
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

/** Un fondo de la app. [video] = 0 si es la imagen que la app mueve por su cuenta; [still] = la imagen quieta.
 * [bright] = es claro: de noche se oscurece y de día los títulos van oscuros. [side] = qué lado se conserva si sobra ancho (0 izquierda, 1 derecha).
 * [busy] = arriba hay mucho dibujo: en Inicio el título va claro sobre una sombra suave. */
class Fondo(val id: String, val es: String, val en: String, val video: Int, val still: Int, val bright: Boolean = false, val side: Float = 1f, val busy: Boolean = false)
val FONDOS = listOf(
    Fondo("video", "Mar de estrellas", "Sea of stars", R.raw.fondo_video, R.drawable.fondo_nuevo),
    Fondo("dia", "Danza de mariposas", "Butterfly dance", R.raw.fondo_dia, R.drawable.fondo_dia, bright = true, side = 0.5f),
    Fondo("orilla", "Orilla del cosmos", "Shore of the cosmos", R.raw.fondo_orilla, R.drawable.fondo_orilla, side = 0.5f),
    Fondo("sueno", "Sueño de mariposas", "Butterfly dream", R.raw.fondo_sueno, R.drawable.fondo_sueno, bright = true, side = 0.5f, busy = true),
    Fondo("aurora", "Aurora en la orilla", "Aurora by the shore", R.raw.fondo_aurora, R.drawable.fondo_aurora, side = 0.35f),
    Fondo("jardin", "Jardín de violetas", "Violet garden", R.raw.fondo_jardin, R.drawable.fondo_jardin, bright = true, side = 0.4f),
    Fondo("poza", "Poza de luna", "Moonlit pool", R.raw.fondo_poza, R.drawable.fondo_poza, side = 0.5f),
    Fondo("vivo", "Clásico", "Classic", 0, R.drawable.fondo),
)

object Live {
    var on by mutableStateOf(Prefs.getString("liveBg", "1") == "1")
    /** La imagen de fondo se mueve (respira, ondea el cabello, aletean las mariposas). */
    var move by mutableStateOf(Prefs.getString("liveMove", "1") == "1")
    fun putMove(v: Boolean) { move = v; Prefs.setString("liveMove", if (v) "1" else "0") }
    /** Lo elegido en Apariencia: el id de un fondo, o "azar". */
    var pick by mutableStateOf(Prefs.getString("fondoTipo", "video").let { p -> if (p == "azar" || FONDOS.any { it.id == p }) p else FONDOS[0].id }); private set
    /** El que se ve ahora. */
    var fondo by mutableStateOf(FONDOS.firstOrNull { it.id == pick } ?: draw()); private set
    val video: Boolean get() = fondo.video != 0
    val art: Int get() = fondo.still
    private var leftAt = 0L

    /** Uno al azar, distinto del último que salió. */
    private fun draw(): Fondo {
        val old = Prefs.getString("fondoUltimo", "")
        return FONDOS.filter { it.id != old }.ifEmpty { FONDOS }.random().also { Prefs.setString("fondoUltimo", it.id) }
    }
    fun putPick(id: String) { pick = id; Prefs.setString("fondoTipo", id); fondo = FONDOS.firstOrNull { it.id == id } ?: draw() }
    fun left() { leftAt = System.currentTimeMillis() }
    /** Al volver a la app tras un rato, con «Al azar» toca otro. Salir un momento no lo cambia. */
    fun back() { if (pick == "azar" && leftAt > 0L && System.currentTimeMillis() - leftAt > 3 * 60_000L) fondo = draw(); leftAt = 0L }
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
            private var sx = Live.tx
            private var sy = Live.ty
            override fun onSensorChanged(e: SensorEvent) {
                val x = (e.values[0] / 9.81f).coerceIn(-1f, 1f)
                val y = ((e.values[1] / 9.81f) - 0.75f).coerceIn(-1f, 1f)
                sx += (x - sx) * 0.08f
                sy += (y - sy) * 0.08f
                // Con el teléfono quieto no se mueve nada (y no se redibuja el cristal).
                if (abs(sx - Live.tx) > 0.006f || abs(sy - Live.ty) > 0.006f) { Live.tx = sx; Live.ty = sy }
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
        // 30 cuadros por segundo bastan para mariposas lentas; entre uno y otro se duerme.
        var last = start
        while (true) {
            if (!ArtPace.hold) withFrameNanos { value += ((it - last) / 1_000_000_000f).coerceAtMost(0.1f) * Prefs.artSpeed; last = it }
            kotlinx.coroutines.delay((ArtPace.step - 3).coerceAtLeast(20))
        }
    }
    val colors = listOf(Color(0xFFB9D8FF), Color(0xFFCBB8FF), Color(0xFF9FE6FF))
    Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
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
            // Misma forma que las mariposas de la imagen de fondo (alas alargadas y puntiagudas).
            artButterfly(Offset(x, y), 15f * f.size * density / 2.6f, wing, sin(t * 0.5f + f.phase) * 18f,
                0.8f * edge * k * (0.75f + 0.25f * f.hue / 2f), false)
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

    @Volatile private var vib: Vibrator? = null

    private fun vibrate(ctx: Context, effect: Int) {
        if (!Live.haptics || effect < 0) return
        try {
            val v = vib ?: if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                    else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            vib = v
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

    fun chapterDone() { touchDay(); DayLog.add(chapters = 1); chapters++; Prefs.setString("stChapters", chapters.toString()) }

    fun addRead(key: String, ms: Long) {
        if (ms < 3000) return
        val m = ms.coerceAtMost(3 * 3600_000L)
        touchDay(); DayLog.add(read = m); readMs += m; Prefs.setString("stRead", readMs.toString()); addNovel(key, m)
    }

    fun addListen(key: String, ms: Long) {
        if (ms <= 0) return
        val m = ms.coerceAtMost(600_000L)
        touchDay(); DayLog.add(listen = m); listenMs += m; Prefs.setString("stListen", listenMs.toString()); if (key.isNotBlank()) addNovel(key, m)
    }

    /** Tiempo leyendo y escuchando esa novela. */
    fun of(key: String): Long = try { JSONObject(Prefs.getString("stNovels", "{}")).optLong(key) } catch (_: Exception) { 0L }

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
fun profileCard(ctx: Context, name: String, style: String = Prefs.getString("cardStyle", "plata")): Bitmap =
    if (style == "arte") profileArt(ctx, name) else profileMetal(ctx, name, style == "negro")

/**
 * Tarjeta de metal (idea de AETHER): plata cepillada o metal negro, con el texto grabado
 * y la mariposa de Shorekeeper en relieve.
 */
private fun profileMetal(ctx: Context, name: String, black: Boolean): Bitmap {
    val w = 1080; val h = 1350
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.drawColor(0xFF05060F.toInt())
    val m = 54f
    val card = android.graphics.RectF(m, m, w - m, h - m)
    val r = 64f
    val clip = android.graphics.Path().apply { addRoundRect(card, r, r, android.graphics.Path.Direction.CW) }
    c.save(); c.clipPath(clip)
    // base metálica
    val base = if (black) intArrayOf(0xFF1C1D22.toInt(), 0xFF0C0C10.toInt(), 0xFF22232A.toInt(), 0xFF0E0E12.toInt())
               else intArrayOf(0xFFE9ECF2.toInt(), 0xFFAEB4C0.toInt(), 0xFFF4F6FA.toInt(), 0xFF9AA1AE.toInt())
    c.drawRect(card, Paint().apply { shader = LinearGradient(card.left, card.top, card.right, card.bottom, base, floatArrayOf(0f, 0.4f, 0.62f, 1f), Shader.TileMode.CLAMP) })
    // cepillado: miles de líneas finas horizontales
    val rnd = java.util.Random(31)
    val line = Paint().apply { strokeWidth = 1.2f }
    var y = card.top
    while (y < card.bottom) {
        val a = rnd.nextInt(if (black) 22 else 40)
        line.color = if (rnd.nextBoolean()) android.graphics.Color.argb(a, 255, 255, 255) else android.graphics.Color.argb(a, 0, 0, 0)
        val x0 = card.left + rnd.nextFloat() * 200f
        c.drawLine(x0, y, x0 + 300f + rnd.nextFloat() * (w.toFloat()), y, line)
        y += 1.6f + rnd.nextFloat() * 1.8f
    }
    // brillo diagonal
    c.drawRect(card, Paint().apply {
        shader = LinearGradient(card.left, card.top, card.right, card.bottom,
            intArrayOf(0x00FFFFFF, if (black) 0x22FFFFFF else 0x66FFFFFF, 0x00FFFFFF, if (black) 0x14FFFFFF else 0x33FFFFFF, 0x00FFFFFF),
            floatArrayOf(0.15f, 0.32f, 0.5f, 0.7f, 0.85f), Shader.TileMode.CLAMP)
    })
    c.restore()
    // canto del metal
    c.drawRoundRect(card, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 5f
        shader = LinearGradient(card.left, card.top, card.right, card.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0x55FFFFFF, 0xFFFFFFFF.toInt(), 0x33FFFFFF), null, Shader.TileMode.CLAMP)
    })
    val ink = if (black) 0xFFD9DEE8.toInt() else 0xFF2A2E38.toInt()
    val light = if (black) 0x66000000 else 0xAAFFFFFF.toInt()
    val serif = try { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.eb_garamond_500) } catch (_: Exception) { null }
    val script = try { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.pinyon_script) } catch (_: Exception) { null }
    val sans = try { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.montserrat_500) } catch (_: Exception) { null }
    // texto grabado: un reflejo claro desplazado y la tinta encima
    fun engrave(text: String, x: Float, yy: Float, size: Float, face: android.graphics.Typeface?, spacing: Float = 0f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; textAlign = Paint.Align.CENTER; letterSpacing = spacing }
        p.color = light; c.drawText(text, x, yy + 2.5f, p)
        p.color = ink; c.drawText(text, x, yy, p)
    }
    val cx = w / 2f
    // mariposa en relieve, debajo del nombre de la app (antes el nombre quedaba encima de las alas)
    val bp = butterflyAndroid(125f)
    val bb = android.graphics.RectF().also { bp.computeBounds(it, true) }
    val wingTop = 178f; val wingBottom = 560f
    val fit = minOf(1f, (wingBottom - wingTop) / bb.height().coerceAtLeast(1f))
    c.save(); c.translate(cx - bb.centerX() * fit, wingTop - bb.top * fit); c.scale(fit, fit)
    c.translate(0f, 3f); c.drawPath(bp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = light })
    c.translate(0f, -3f)
    c.drawPath(bp, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(-200f, -180f, 200f, 150f, if (black) intArrayOf(0xFF8FB8FF.toInt(), 0xFF3A5BAF.toInt()) else intArrayOf(0xFF5A6476.toInt(), 0xFF2A2F3A.toInt()), null, Shader.TileMode.CLAMP)
    })
    c.restore()
    engrave("Shorekeeper", cx, 136f, 54f, script)
    engrave(name.ifBlank { L("Lector", "Reader") }, cx, 690f, if (name.length > 14) 84f else 108f, script)
    engrave(L("LECTOR DE SHOREKEEPER", "SHOREKEEPER READER"), cx, 760f, 28f, sans, 0.3f)
    engrave(L("Leyendo desde ", "Reading since ") + Stats.since, cx, 812f, 34f, serif)
    val stats = listOf(Stats.chapters.toString() to L("CAPÍTULOS", "CHAPTERS"), Stats.hours(Stats.readMs) to L("LEYENDO", "READING"),
        Stats.hours(Stats.listenMs) to L("ESCUCHANDO", "LISTENING"))
    val col = (w - 2 * m) / 3f
    stats.forEachIndexed { i, (v, l) ->
        val x = m + col * i + col / 2
        engrave(v, x, 970f, if (v.length > 7) 50f else 70f, serif)
        engrave(l, x, 1018f, 24f, sans, 0.2f)
    }
    Stats.favorite()?.let { f ->
        engrave(L("NOVELA FAVORITA", "FAVORITE NOVEL"), cx, 1118f, 24f, sans, 0.25f)
        engrave(if (f.title.length > 34) f.title.take(33) + "…" else f.title, cx, 1176f, 46f, serif)
    }
    engrave("Nº ${Stats.days} · " + L("DÍAS ACTIVOS", "ACTIVE DAYS"), cx, 1250f, 22f, sans, 0.25f)
    return bmp
}

private fun profileArt(ctx: Context, name: String): Bitmap {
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
    val serif = try { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.lora_400) } catch (_: Exception) { null }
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

// ── Toque líquido (idea de AETHER): al presionar, el cristal se hincha un poco y sale una onda ──

class PressState {
    val press = androidx.compose.animation.core.Animatable(0f)
    val ripple = androidx.compose.animation.core.Animatable(1f)
    var at by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberPress(): PressState = remember { PressState() }

/** Se pone ANTES de `.glass()`: hincha la pieza entera. */
fun Modifier.pressSwell(p: PressState): Modifier = this.then(Modifier.graphicsLayer {
    val s = 1f + 0.035f * p.press.value; scaleX = s; scaleY = s
})

/** Se pone DESPUÉS de `.glass()`: escucha el dedo (sin quitarle el toque a los botones) y dibuja la onda. */
@Composable
fun Modifier.pressRipple(p: PressState): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            p.at = down.position
            scope.launch { p.press.animateTo(1f, Fluid.spring(0.25f, 0.7f)) }
            waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            scope.launch { p.press.animateTo(0f, Fluid.spring(0.45f, 0.55f)) }
            scope.launch { p.ripple.snapTo(0f); p.ripple.animateTo(1f, androidx.compose.animation.core.tween(700)) }
        }
    }.drawWithContent {
        drawContent()
        val pr = p.press.value
        if (pr > 0.01f) {
            val r = size.maxDimension * 0.6f
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.14f * pr), Color.Transparent), p.at, r), r, p.at)
        }
        val rp = p.ripple.value
        if (rp < 1f) drawCircle(Color.White.copy(alpha = 0.28f * (1f - rp)), size.maxDimension * rp, p.at,
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx() + 2.dp.toPx() * (1f - rp)))
    }
}

// ── Lo abierto hace poco (para Explorar) ──

class RecentNovel(val sourceId: String, val path: String, val title: String, val cover: String?)

object Recents {
    var novels by mutableStateOf(loadNovels()); private set
    var sites by mutableStateOf(Prefs.getString("recentSites", "").split('\n').filter { it.isNotBlank() }); private set

    private fun loadNovels(): List<RecentNovel> = try {
        val a = org.json.JSONArray(Prefs.getString("recentNovels", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { RecentNovel(it.getString("s"), it.getString("p"), it.optString("t"), it.optString("c").ifBlank { null }) } }
    } catch (_: Exception) { emptyList() }

    fun addNovel(sourceId: String, path: String, title: String, cover: String?) {
        if (title.isBlank() || sourceId == "local") return
        val list = (listOf(RecentNovel(sourceId, path, title, cover)) + novels.filter { !(it.sourceId == sourceId && it.path == path) }).take(12)
        novels = list
        val a = org.json.JSONArray()
        for (n in list) a.put(JSONObject().put("s", n.sourceId).put("p", n.path).put("t", n.title).put("c", n.cover ?: ""))
        Prefs.setString("recentNovels", a.toString())
    }

    fun addSite(host: String) {
        if (host.isBlank()) return
        val list = (listOf(host) + sites.filter { it != host }).take(10)
        if (list == sites) return
        sites = list
        Prefs.setString("recentSites", list.joinToString("\n"))
    }
}
