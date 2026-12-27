package io.github.invisibleting.shorekeeper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * El fondo en movimiento: la misma imagen de siempre, dibujada sobre una malla que se deforma por zonas.
 * Ella respira, mueve la cabeza y la mano y parpadea; ondean el cabello, los listones y el agua, y las
 * mariposas aletean. Las zonas están en píxeles de la imagen (760 × 1024); tools/prototipos/m.py es el
 * prototipo con los mismos números. Todo se repite cada 8 segundos.
 */
private const val IW = 760f
private const val IH = 1024f
private const val NX = 95
private const val NY = 128
private const val TAU = 2 * PI.toFloat()

/** Una parte del movimiento: a qué puntos de la malla empuja y cuánto. En cada cuadro solo se multiplica por un número. */
private class Part(val at: IntArray, val dx: FloatArray, val dy: FloatArray, val amount: (Float) -> Float)

internal object ArtMesh {
    private val base = FloatArray((NX + 1) * (NY + 1) * 2)
    private val parts = ArrayList<Part>()

    private fun ss(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    private fun zone(cx: Float, cy: Float, rx: Float, ry: Float, hard: Float = 0f): (Float, Float) -> Float = { x, y ->
        val u = (x - cx) / rx; val v = (y - cy) / ry; 1f - ss(hard, 1f, sqrt(u * u + v * v))
    }

    private fun part(amount: (Float) -> Float, zone: (Float, Float) -> Float, dx: (Float, Float) -> Float, dy: (Float, Float) -> Float) {
        val at = ArrayList<Int>(); val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        for (i in 0 until base.size / 2) {
            val x = base[i * 2]; val y = base[i * 2 + 1]
            // Los bordes de la imagen no se mueven: así nunca se asoma un hueco.
            val edge = ss(0f, 26f, min(min(x, IW - x), min(y, IH - y)))
            val m = zone(x, y) * edge
            if (m > 0.002f) { at += i; xs += dx(x, y) * m; ys += dy(x, y) * m }
        }
        parts += Part(at.toIntArray(), xs.toFloatArray(), ys.toFloatArray(), amount)
    }

    /** Onda que recorre la zona: sin(2πt/T + fase(x, y)). */
    private fun wave(period: Float, zone: (Float, Float) -> Float, ax: Float, ay: Float, phase: (Float, Float) -> Float) {
        part({ sin(TAU * it / period) }, zone, { x, y -> ax * cos(phase(x, y)) }, { x, y -> ay * cos(phase(x, y)) })
        part({ cos(TAU * it / period) }, zone, { x, y -> ax * sin(phase(x, y)) }, { x, y -> ay * sin(phase(x, y)) })
    }

    init {
        for (j in 0..NY) for (i in 0..NX) { val k = (j * (NX + 1) + i) * 2; base[k] = IW * i / NX; base[k + 1] = IH * j / NY }
        val head = zone(262f, 372f, 215f, 165f, 0.45f); val torso = zone(455f, 600f, 185f, 210f, 0.1f); val hand = zone(612f, 560f, 120f, 135f, 0.35f)
        val water: (Float, Float) -> Float = { x, y -> ss(835f, 880f, y) * ss(500f, 600f, x) }
        val breath: (Float) -> Float = { sin(TAU * it / 4f) }
        part(breath, torso, { _, _ -> 1.4f }, { _, _ -> -4.2f })
        part(breath, head, { _, _ -> 0f }, { _, _ -> -1.6f })
        part(breath, hand, { _, _ -> 0f }, { _, _ -> -1.5f })
        part({ 0.020f * sin(TAU * it / 8f) + 0.007f * sin(TAU * it / 4f + 1f) }, head, { _, y -> -(y - 478f) }, { x, _ -> x - 325f })
        part({ 0.020f * sin(TAU * it / 8f + 0.8f) }, hand, { _, y -> -(y - 745f) }, { x, _ -> x - 470f })
        val quick = 8f / 3f
        wave(quick, zone(415f, 440f, 75f, 115f), 6.5f, 1.5f) { _, y -> -y * 0.030f }            // cabello junto al cuello
        wave(4f, zone(270f, 480f, 150f, 90f), 3f, 0f) { _, y -> -y * 0.030f }
        wave(4f, zone(100f, 560f, 165f, 140f), 3f, 9f) { x, _ -> x * 0.020f }                   // velo
        wave(4f, zone(110f, 790f, 210f, 200f), 4f, 0f) { _, y -> y * 0.020f }                   // listones de abajo
        wave(4f, zone(110f, 790f, 210f, 200f), 0f, 7f) { x, _ -> x * 0.018f + 1f }
        wave(quick, zone(600f, 705f, 85f, 75f), 0f, 8f) { x, _ -> x * 0.05f }                   // listón de la derecha
        wave(4f, zone(470f, 900f, 130f, 150f), 4f, 0f) { _, y -> y * 0.02f }                    // falda
        wave(4f, zone(130f, 320f, 120f, 90f), 0f, 3f) { x, _ -> x * 0.03f }                     // adorno del gorro
        wave(2f, water, 3.2f, 0f) { _, y -> y * 0.22f }
        wave(quick, water, -2f, 0f) { _, y -> -y * 0.09f }
        wave(2f, water, 0f, 1.2f) { x, _ -> x * 0.05f }
        part({ 0.035f * sin(TAU * it / 8f) }, zone(500f, 120f, 270f, 190f, 0.2f), { x, _ -> x - 575f }, { _, y -> (y - 210f) * 0.6f })
        // Mariposas: x, y, radios, fase y aleteos en 8 segundos
        for (b in listOf(floatArrayOf(585f, 412f, 72f, 60f, 0f, 11f), floatArrayOf(494f, 250f, 40f, 44f, 3.1f, 10f), floatArrayOf(695f, 622f, 70f, 70f, 1.7f, 9f), floatArrayOf(257f, 218f, 42f, 36f, 0.6f, 13f), floatArrayOf(182f, 884f, 50f, 48f, 2.2f, 10f), floatArrayOf(711f, 928f, 30f, 28f, 4f, 12f),
            floatArrayOf(36f, 482f, 28f, 30f, 5f, 11f))) {
            val z = zone(b[0], b[1], b[2] * 1.3f, b[3] * 1.3f, 0.15f)
            part({ 0.5f + 0.5f * sin(TAU * it * b[5] / 8f + b[4]) }, z, { x, _ -> -(x - b[0]) * 0.22f }, { _, y -> (y - b[1]) * 0.06f })
            part({ sin(TAU * it / 4f + b[4]) }, z, { _, _ -> 0f }, { _, _ -> 2.5f })
        }
        // Parpadeo: los párpados se acercan en la dirección del ojo, que está inclinado.
        val blink: (Float) -> Float = { t -> var v = 0f; for (t0 in floatArrayOf(2.6f, 6.4f)) { val q = (t - t0) / 0.34f; if (q > 0f && q < 1f) v = sin(PI.toFloat() * q) }; v }
        for (e in listOf(floatArrayOf(288f, 390f, 26f, 15f, -0.66f), floatArrayOf(327f, 367f, 14f, 11f, -0.6f))) {
            val c = cos(e[4]); val s = sin(e[4])
            val across: (Float, Float) -> Float = { x, y -> -(x - e[0]) * s + (y - e[1]) * c }
            val z: (Float, Float) -> Float = { x, y -> val u = ((x - e[0]) * c + (y - e[1]) * s) / e[2]; val v = across(x, y) / e[3]; 1f - ss(0f, 1f, sqrt(u * u + v * v)) }
            part(blink, z, { x, y -> 0.40f * s * across(x, y) }, { x, y -> -0.40f * c * across(x, y) })
        }
    }

    /** Puntos de la malla en el segundo [t]. */
    fun at(t: Float, out: FloatArray) {
        System.arraycopy(base, 0, out, 0, base.size)
        val s = t % 8f
        for (p in parts) {
            val k = p.amount(s)
            if (k == 0f) continue
            for (i in p.at.indices) { val j = p.at[i] * 2; out[j] += p.dx[i] * k; out[j + 1] += p.dy[i] * k }
        }
    }
    val size get() = base.size

    @Volatile private var image: Bitmap? = null
    fun image(ctx: Context): Bitmap = image ?: synchronized(this) {
        image ?: BitmapFactory.decodeResource(ctx.resources, R.drawable.fondo, BitmapFactory.Options().apply { inScaled = false }).also { image = it }
    }
}

/**
 * Dónde va la imagen (760 × 1024) en una pantalla de [w] × [h]: escala, x e y de su esquina.
 * [dist] 0 = llena la pantalla (de cerca); 1 = se ve casi todo el ancho, como la imagen original,
 * y lo que sobra arriba y abajo se llena con su reflejo ([drawArtBands]).
 */
internal fun artFrame(w: Float, h: Float, dist: Float): FloatArray {
    val fill = max(w / IW, h / IH)
    val far = min(fill, w / (IW * 0.92f))
    val k = fill + (far - fill) * dist.coerceIn(0f, 1f)
    val oy = max(0f, h - IH * k) * 0.32f
    return floatArrayOf(k, (w - IW * k) / 2f, oy)
}

private val topShade = Paint().apply {
    shader = android.graphics.LinearGradient(0f, 0f, 0f, -380f, 0x00060A1F, 0xB8060A1F.toInt(), android.graphics.Shader.TileMode.CLAMP)
}
private val bottomShade = Paint().apply {
    shader = android.graphics.LinearGradient(0f, IH, 0f, IH + 420f, 0x00080F26, 0x9E080F26.toInt(), android.graphics.Shader.TileMode.CLAMP)
}

/** El reflejo de la imagen arriba y abajo (ya con la escala de la imagen aplicada). Solo hace falta si sobra pantalla. */
internal fun drawArtBands(c: android.graphics.Canvas, img: Bitmap, paint: Paint) {
    c.save(); c.scale(1f, -1f); c.drawBitmap(img, 0f, 0f, paint); c.restore()
    c.save(); c.translate(0f, 2 * IH); c.scale(1f, -1f); c.drawBitmap(img, 0f, 0f, paint); c.restore()
    c.drawRect(0f, -IH, IW, 0f, topShade)
    c.drawRect(0f, IH, IW, 2 * IH, bottomShade)
}

/** La imagen quieta, con la misma distancia que el fondo en movimiento. */
@Composable
fun StillArt(modifier: Modifier) {
    val ctx = LocalContext.current
    val image by produceState<Bitmap?>(null) { value = withContext(Dispatchers.Default) { ArtMesh.image(ctx) } }
    val img = image ?: return
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG) }
    Canvas(modifier) {
        val f = artFrame(size.width, size.height, Prefs.artDistance)
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save(); c.clipRect(0f, 0f, size.width, size.height)
            c.translate(f[1], f[2]); c.scale(f[0], f[0])
            if (f[2] > 0f) drawArtBands(c, img, paint)
            c.drawBitmap(img, 0f, 0f, paint)
            c.restore()
        }
    }
}

/** La imagen de fondo moviéndose, a 30 cuadros por segundo. Se detiene con el ahorro de batería. */
@Composable
fun MovingArt(modifier: Modifier) {
    val ctx = LocalContext.current
    val image by produceState<Bitmap?>(null) { value = withContext(Dispatchers.Default) { ArtMesh.size; ArtMesh.image(ctx) } }
    val img = image ?: return
    var clock by remember { mutableFloatStateOf(0f) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        while (true) { saving = pm.isPowerSaveMode; delay(5000) }
    }
    LaunchedEffect(saving) {
        if (saving) return@LaunchedEffect
        val from = clock; val start = withFrameNanos { it }
        while (true) withFrameNanos { val t = from + (it - start) / 1_000_000_000f; if (t - clock >= 0.031f && !ArtPace.hold) clock = t }
    }
    val verts = remember { FloatArray(ArtMesh.size) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG) }
    Canvas(modifier) {
        ArtMesh.at(clock, verts)
        val f = artFrame(size.width, size.height, Prefs.artDistance)
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            c.clipRect(0f, 0f, size.width, size.height)
            c.translate(f[1], f[2])
            c.scale(f[0], f[0])
            if (f[2] > 0f) drawArtBands(c, img, paint)
            c.drawBitmapMesh(img, NX, NY, verts, 0, null, 0, paint)
            c.restore()
        }
    }
}
