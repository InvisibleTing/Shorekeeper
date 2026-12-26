package io.github.invisibleting.shorekeeper

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Animación de entrada (unos 4 segundos, se salta tocando la pantalla):
 * 1. una chispa y una raya de luz; 2. una onda de energía que crece (inspirada en el video de
 * referencia); 3. un destello con rayos; 4. partículas que forman la mariposa, como el logo de
 * AETHER; 5. la mariposa se vuelve sólida, con alas como las del fondo; 6. el nombre en letra
 * caligráfica y mariposas pequeñas que salen volando. La vista previa (tools/splash_preview.html)
 * usa exactamente la misma matemática.
 */

const val SPLASH_TOTAL = 4.2f

private val BG0 = Color(0xFF04050F)
private val BLUE = Color(58, 123, 255)
private val CYAN = Color(127, 212, 255)
private val DEEP = Color(30, 60, 200)
private val STAR = Color(243, 217, 160)
private val ICE = Color(235, 248, 255)

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun seg(t: Float, a: Float, b: Float) = clamp01((t - a) / (b - a))
private fun easeOut(x: Float) = 1f - (1f - x).pow(3)
private fun easeInOut(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
private fun bell(t: Float, a: Float, m: Float, b: Float) = if (t < a || t > b) 0f else if (t < m) (t - a) / (m - a) else 1f - (t - m) / (b - m)

/** Generador repetible, el mismo que en la vista previa. */
private class Lcg(seed: Long) {
    private var s = seed and 0xFFFFFFFFL
    fun next(): Float { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; return (s.toDouble() / 4294967296.0).toFloat() }
}

// ── La mariposa del fondo: alas delanteras largas con punta fina; traseras onduladas con una colita en gota ──
// (mismos números que tools/splash_preview.html)
private val FORE = floatArrayOf(0.04f, -0.05f, 0.13f, -0.52f, 0.66f, -1.2f, 1.4f, -1.5f, 1.27f, -1.24f, 1.13f, -0.98f, 1.05f, -0.74f, 1.02f, -0.61f, 0.94f, -0.53f, 0.83f, -0.51f, 0.81f, -0.38f, 0.69f, -0.29f, 0.57f, -0.28f, 0.42f, -0.1f, 0.2f, -0.01f, 0.04f, 0f)
private val HIND = floatArrayOf(0.026f, 0.01f, 0.264f, -0.104f, 0.546f, -0.062f, 0.686f, 0.125f, 0.766f, 0.208f, 0.748f, 0.312f, 0.669f, 0.354f, 0.704f, 0.458f, 0.651f, 0.541f, 0.572f, 0.551f, 0.581f, 0.645f, 0.51f, 0.728f, 0.422f, 0.707f, 0.264f, 0.645f, 0.088f, 0.354f, 0.026f, 0.104f)
private val TAIL = floatArrayOf(0.49f, 0.62f, 0.53f, 0.8f, 0.58f, 0.94f, 0.645f, 1.08f, 0.735f, 1.15f, 0.77f, 1.28f, 0.745f, 1.42f, 0.65f, 1.34f, 0.59f, 1.22f, 0.615f, 1.1f, 0.545f, 0.97f, 0.47f, 0.82f, 0.42f, 0.66f)
private val PALE_F = floatArrayOf(0.07f, -0.08f, 0.15f, -0.4f, 0.4f, -0.8f, 0.73f, -1.08f, 0.69f, -0.94f, 0.73f, -0.85f, 0.83f, -0.8f, 0.7f, -0.71f, 0.63f, -0.61f, 0.66f, -0.48f, 0.5f, -0.43f, 0.36f, -0.2f, 0.07f, -0.04f)
private val PALE_H = floatArrayOf(0.062f, 0.042f, 0.229f, -0.021f, 0.405f, 0.021f, 0.51f, 0.146f, 0.475f, 0.208f, 0.475f, 0.27f, 0.51f, 0.354f, 0.422f, 0.354f, 0.387f, 0.416f, 0.387f, 0.52f, 0.246f, 0.437f, 0.106f, 0.25f, 0.062f, 0.094f)
/** Nervaduras: control y final de cada curva. */
private val VEIN_F = floatArrayOf(0.42f, -0.64f, 1.08f, -1.24f, 0.44f, -0.46f, 0.96f, -0.78f, 0.36f, -0.25f, 0.71f, -0.42f)
private val VEIN_H = floatArrayOf(0.32f, 0.02f, 0.63f, 0.25f, 0.28f, 0.15f, 0.58f, 0.48f, 0.18f, 0.23f, 0.44f, 0.64f)
/** Manchas blancas: centro y radios. */
private val SPOTS = floatArrayOf(1.05f, -1.16f, 0.026f, 0.092f, 0.92f, -0.94f, 0.02f, 0.058f, 1.2f, -1.33f, 0.012f, 0.04f)

private fun wingPath(p: FloatArray, side: Float): Path = Path().apply {
    moveTo(side * p[0], p[1])
    var i = 2
    while (i + 5 < p.size) { cubicTo(side * p[i], p[i + 1], side * p[i + 2], p[i + 3], side * p[i + 4], p[i + 5]); i += 6 }
    close()
}

private fun androidWing(p: FloatArray, side: Float, k: Float): android.graphics.Path = android.graphics.Path().apply {
    moveTo(side * p[0] * k, p[1] * k)
    var i = 2
    while (i + 5 < p.size) { cubicTo(side * p[i] * k, p[i + 1] * k, side * p[i + 2] * k, p[i + 3] * k, side * p[i + 4] * k, p[i + 5] * k); i += 6 }
    close()
}

private fun both(p: FloatArray) = listOf(wingPath(p, -1f), wingPath(p, 1f))
private val FORES by lazy { both(FORE) }
private val HINDS by lazy { both(HIND) }
private val TAILS by lazy { both(TAIL) }
private val PALES_F by lazy { both(PALE_F) }
private val PALES_H by lazy { both(PALE_H) }
private fun veins(v: FloatArray, y0: Float) = Path().apply {
    for (s in listOf(-1f, 1f)) for (i in v.indices step 4) { moveTo(s * 0.06f, y0); quadraticBezierTo(s * v[i], v[i + 1], s * v[i + 2], v[i + 3]) }
}
private val VEINS_F by lazy { veins(VEIN_F, -0.07f) }
private val VEINS_H by lazy { veins(VEIN_H, 0.05f) }
private val ANTENNAE by lazy { Path().apply { for (s in listOf(-1f, 1f)) { moveTo(0f, -0.22f); quadraticBezierTo(s * 0.04f, -0.60f, s * 0.22f, -0.92f) } } }

private val INDIGO = Color(66, 58, 206)
private val GLOW = listOf(0.26f to 0.025f, 0.20f to 0.035f, 0.14f to 0.05f, 0.09f to 0.07f, 0.05f to 0.10f)

/**
 * Dibuja una mariposa como las de la imagen de fondo. [size] es la escala (el ala mide unas 1,4 veces eso);
 * [flap] abre o cierra las alas delanteras (1 = abiertas) y [hind] las traseras, que van un poco retrasadas;
 * [shine] de 0 a 1 pasa un reflejo del cuerpo a las puntas. La usan la animación de entrada y el fondo vivo.
 */
fun DrawScope.artButterfly(center: Offset, size: Float, flap: Float, angleDeg: Float, alpha: Float, glow: Boolean, hind: Float = flap, shine: Float = -1f) {
    if (alpha <= 0.01f || size <= 0f) return
    val lw = 1f / size
    val detail = glow || size > 40f          // en las pequeñas del fondo no se notan las nervaduras
    fun DrawScope.wing(k: Float, paths: List<Path>, pale: List<Path>, vein: Path?, radius: Float, tail: Boolean) = scale(size * k, size, Offset.Zero) {
        if (glow) for ((w, a) in GLOW) for (p in paths) drawPath(p, CYAN.copy(alpha = a * alpha), style = Stroke(w, join = StrokeJoin.Round))
        if (tail) for (p in paths) drawPath(p, Color(112, 214, 255).copy(alpha = 0.92f * alpha))
        else {
            val fill = Brush.radialGradient(0f to Color(240, 252, 255).copy(alpha = 0.97f * alpha), 0.28f to Color(188, 236, 255).copy(alpha = 0.94f * alpha),
                0.55f to Color(96, 186, 250).copy(alpha = 0.90f * alpha), 0.80f to Color(64, 112, 236).copy(alpha = 0.88f * alpha),
                1f to INDIGO.copy(alpha = 0.86f * alpha), center = Offset.Zero, radius = radius)
            for (p in paths) drawPath(p, fill)
            if (detail) {
                for (p in pale) drawPath(p, Color(246, 253, 255).copy(alpha = 0.52f * alpha))
                if (vein != null) drawPath(vein, Color(52, 120, 214).copy(alpha = 0.50f * alpha), style = Stroke(1.1f * lw))
            }
        }
        for (p in paths) drawPath(p, Color(176, 226, 255).copy(alpha = 0.75f * alpha), style = Stroke(1.2f * lw, join = StrokeJoin.Round))
    }
    fun DrawScope.sweep(k: Float, paths: List<Path>) = scale(size * k, size, Offset.Zero) {
        val b = sin(shine * PI.toFloat()); val outer = 0.2f + shine * 2.1f; val inner = max(0f, outer - 0.38f)
        val g = Brush.radialGradient(0f to Color.Transparent, inner / outer to Color.White.copy(alpha = 0f), (inner + (outer - inner) * 0.7f) / outer to Color.White.copy(alpha = clamp01(0.75f * b * alpha)),
            1f to Color.White.copy(alpha = 0f), center = Offset.Zero, radius = outer)
        for (p in paths) drawPath(p, g)
    }
    translate(center.x, center.y) {
        rotate(angleDeg, Offset.Zero) {
            wing(hind, TAILS, emptyList(), null, 1.35f, true)
            wing(hind, HINDS, PALES_H, VEINS_H, 1.12f, false)
            wing(flap, FORES, PALES_F, VEINS_F, 2.05f, false)
            if (detail) scale(size * flap, size, Offset.Zero) {
                for (s in listOf(-1f, 1f)) for (i in SPOTS.indices step 4) {
                    val c = Offset(s * SPOTS[i], SPOTS[i + 1])
                    rotate(s * 35.5f, c) { drawOval(Color.White.copy(alpha = 0.92f * alpha), Offset(c.x - SPOTS[i + 2], c.y - SPOTS[i + 3]), Size(SPOTS[i + 2] * 2, SPOTS[i + 3] * 2)) }
                }
            }
            if (shine in 0f..1f) { sweep(hind, TAILS + HINDS); sweep(flap, FORES) }
            scale(size, size, Offset.Zero) {
                drawOval(Color(92, 176, 236).copy(alpha = alpha), Offset(-0.028f, -0.24f), Size(0.056f, 0.68f))
                drawOval(Color(232, 248, 255).copy(alpha = 0.9f * alpha), Offset(-0.013f, -0.20f), Size(0.026f, 0.44f))
                drawPath(ANTENNAE, Color(214, 240, 255).copy(alpha = 0.85f * alpha), style = Stroke(1.1f * lw))
            }
        }
    }
}

private fun DrawScope.sparkle(c: Offset, r: Float, col: Color, a: Float) {
    if (a <= 0.01f) return
    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a * 0.5f), Color.Transparent), c, r * 3f), r * 3f, c)
    val p = Path().apply {
        moveTo(c.x, c.y - r * 1.7f); lineTo(c.x + r * 0.28f, c.y - r * 0.28f); lineTo(c.x + r * 1.7f, c.y); lineTo(c.x + r * 0.28f, c.y + r * 0.28f)
        lineTo(c.x, c.y + r * 1.7f); lineTo(c.x - r * 0.28f, c.y + r * 0.28f); lineTo(c.x - r * 1.7f, c.y); lineTo(c.x - r * 0.28f, c.y - r * 0.28f); close()
    }
    drawPath(p, col.copy(alpha = a))
}

/** Onda de energía simétrica con picos. */
private fun wave(x: Float, t: Float): Float {
    val e = (1f - abs(x)).pow(1.15f)
    val s = abs(sin(41 * x + 9 * t)) * (0.55f + 0.45f * abs(sin(17 * x - 6 * t))) * (0.7f + 0.3f * sin(5 * x + 3 * t))
    val spike = exp(-(x / 0.05f).pow(2)) * 1.0f + exp(-((abs(x) - 0.16f) / 0.035f).pow(2)) * 0.45f
    return e * (0.12f + 0.88f * s) * 0.62f + spike
}

private class SplashModel {
    val dots: List<FloatArray>
    val sky: List<FloatArray>
    val rays: List<FloatArray>
    val kids: List<FloatArray>
    init {
        // Puntos dentro de la mariposa, para que las partículas la dibujen.
        val k = 1000f
        val region = android.graphics.Region()
        val clip = android.graphics.Region(-2000, -2000, 2000, 2000)
        for (s in listOf(-1f, 1f)) for (w in listOf(FORE, HIND, TAIL)) {
            val r = android.graphics.Region(); r.setPath(androidWing(w, s, k), clip); region.op(r, android.graphics.Region.Op.UNION)
        }
        val r0 = Lcg(77)
        val d = ArrayList<FloatArray>()
        var guard = 0
        while (d.size < 640 && guard++ < 20000) {
            val x = (r0.next() * 2 - 1) * 1.45f; val y = r0.next() * 3.0f - 1.55f
            if (region.contains((x * k).toInt(), (y * k).toInt())) d += floatArrayOf(x, y, r0.next(), r0.next(), r0.next())
        }
        dots = d
        val r1 = Lcg(5); sky = List(70) { floatArrayOf(r1.next(), r1.next(), 0.4f + r1.next(), r1.next() * 6.28f, 0.6f + r1.next() * 1.6f) }
        val r2 = Lcg(9); rays = List(56) { floatArrayOf(r2.next() * 6.283f, 0.35f + r2.next() * 0.75f, 0.5f + r2.next()) }
        val r3 = Lcg(21); kids = List(6) { floatArrayOf(r3.next() * 6.283f, 0.55f + r3.next() * 0.5f, 0.25f + r3.next() * 0.2f, r3.next() * 6.28f) }
    }
}

@Composable
fun SplashScreen(onDone: () -> Unit) {
    val anim = remember { Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) {
        anim.animateTo(SPLASH_TOTAL, tween((SPLASH_TOTAL * 1000).toInt(), easing = LinearEasing))
        onDone()
    }
    val model = remember { SplashModel() }
    val measurer = rememberTextMeasurer()
    val t = anim.value
    val exit = seg(t, 3.85f, 4.2f)
    Box(Modifier.fillMaxSize().background(BG0).alpha(1f - exit)
        .pointerInput(Unit) { detectTapGestures { scope.launch { anim.stop(); onDone() } } }) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val u = min(w, h); val cx = w / 2; val cy = h * 0.43f
            drawRect(Brush.radialGradient(listOf(Color(20, 30, 90).copy(alpha = 0.9f), Color.Transparent), Offset(cx, cy), max(w, h) * 0.7f))
        }
        // El fondo de la app aparece al final.
        val art = 0.38f * easeInOut(seg(t, 3.05f, 3.9f))
        if (art > 0f) Image(painterResource(R.drawable.fondo), null, Modifier.fillMaxSize().alpha(art), contentScale = ContentScale.Crop,
            alignment = androidx.compose.ui.Alignment.TopCenter)
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val u = min(w, h); val cx = w / 2; val cy = h * 0.43f

            // estrellas del cielo
            val skyA = seg(t, 0.05f, 0.9f)
            for (s in model.sky) { val tw = 0.5f + 0.5f * sin(t * s[4] * 2 + s[3]); sparkle(Offset(s[0] * w, s[1] * h), s[2] * u * 0.0045f, Color(220, 230, 255), skyA * tw * 0.8f) }

            // 1. chispa y raya de luz
            val spark = bell(t, 0f, 0.35f, 0.9f)
            if (spark > 0f) sparkle(Offset(cx, cy), u * 0.02f * (0.5f + spark), Color.White, spark)
            val line = bell(t, 0.25f, 0.7f, 1.55f)
            if (line > 0f) drawRect(Brush.horizontalGradient(listOf(CYAN.copy(alpha = 0f), Color.White.copy(alpha = line), CYAN.copy(alpha = 0f))),
                Offset(0f, cy - u * 0.003f), Size(w, u * 0.006f))

            // 2. la onda de energía crece y se recoge
            val grow = easeOut(seg(t, 0.35f, 1.05f)) * (1f - easeInOut(seg(t, 1.25f, 1.55f)))
            if (grow > 0.001f) {
                val span = 0.49f * w * grow; val amp = u * 0.24f * grow
                for ((ph, sc, a) in listOf(Triple(1.3f, 1.18f, 0.22f), Triple(2.1f, 0.75f, 0.35f))) {
                    val l = Path(); val m = 120
                    for (i in 0..m) { val x = -1f + 2f * i / m; val y = wave(x, t + ph) * amp * sc; if (i == 0) l.moveTo(cx + x * span, cy - y) else l.lineTo(cx + x * span, cy - y) }
                    for (i in m downTo 0) { val x = -1f + 2f * i / m; l.lineTo(cx + x * span, cy + wave(x, t + ph + 0.5f) * amp * sc * 0.9f) }
                    l.close()
                    drawPath(l, CYAN.copy(alpha = a * grow), style = Stroke(1f))
                    drawPath(l, BLUE.copy(alpha = a * 0.35f * grow))
                }
                val shape = Path(); val n = 140
                for (i in 0..n) { val x = -1f + 2f * i / n; val y = wave(x, t) * amp; if (i == 0) shape.moveTo(cx + x * span, cy - y) else shape.lineTo(cx + x * span, cy - y) }
                for (i in n downTo 0) { val x = -1f + 2f * i / n; shape.lineTo(cx + x * span, cy + wave(x, t + 0.37f) * amp * 0.92f) }
                shape.close()
                for ((lw, a) in listOf(u * 0.05f to 0.08f, u * 0.025f to 0.16f, u * 0.01f to 0.3f)) drawPath(shape, BLUE.copy(alpha = a * grow), style = Stroke(lw))
                drawPath(shape, Brush.horizontalGradient(0f to DEEP.copy(alpha = 0f), 0.3f to BLUE.copy(alpha = 0.85f), 0.5f to ICE, 0.7f to BLUE.copy(alpha = 0.85f),
                    1f to DEEP.copy(alpha = 0f), startX = cx - span, endX = cx + span), alpha = min(1f, grow * 1.4f))
                drawPath(shape, Color.White.copy(alpha = 0.6f * grow), style = Stroke(1f))
                val r = Lcg(1000L + floor(t * 14).toLong())
                repeat(3) {
                    val bolt = Path(); var x = cx + (r.next() * 2 - 1) * span * 0.8f; var y = cy
                    bolt.moveTo(x, y); repeat(7) { x += (r.next() * 2 - 1) * u * 0.04f; y += (r.next() * 2 - 1) * u * 0.05f; bolt.lineTo(x, y) }
                    drawPath(bolt, CYAN.copy(alpha = 0.5f * grow * r.next()), style = Stroke(1.2f))
                }
            }

            // 3. destello con rayos
            val flash = bell(t, 1.38f, 1.55f, 2.0f)
            if (flash > 0f) {
                for (ray in model.rays) {
                    val len = u * ray[1] * (0.3f + flash)
                    drawLine(Color(200, 230, 255).copy(alpha = 0.55f * flash * ray[2] / 1.5f), Offset(cx, cy),
                        Offset(cx + cos(ray[0]) * len, cy + sin(ray[0]) * len), strokeWidth = u * 0.004f * ray[2])
                }
                val rad = u * 0.6f * (0.4f + flash)
                drawRect(Brush.radialGradient(0f to Color.White.copy(alpha = flash), 0.3f to CYAN.copy(alpha = 0.6f * flash), 1f to BLUE.copy(alpha = 0f),
                    center = Offset(cx, cy), radius = rad))
            }

            // 4. las partículas forman la mariposa
            val bs = u * 0.27f
            val by = cy - u * 0.02f - u * 0.10f * easeInOut(seg(t, 2.85f, 3.5f))
            val form = seg(t, 1.5f, 2.55f)
            val solid = easeOut(seg(t, 2.3f, 2.85f))
            if (form > 0f && solid < 1f) for (d in model.dots) {
                val k = easeInOut(clamp01((form - d[2] * 0.25f) / 0.75f))
                val ang = d[3] * 6.283f; val far = u * (0.25f + 0.45f * d[4]); val out = min(1f, form * 4f)
                val sx = cx + cos(ang) * far * (1 - k) * out; val sy = cy + sin(ang) * far * (1 - k) * out
                val x = sx * (1 - k) + (cx + d[0] * bs) * k; val y = sy * (1 - k) + (by + d[1] * bs) * k
                val a = (0.35f + 0.65f * d[4]) * (1 - solid) * min(1f, form * 3f)
                drawCircle((if (d[4] > 0.7f) Color.White else CYAN).copy(alpha = clamp01(a)), u * 0.0028f * (0.6f + d[2]), Offset(x, y))
            }
            // arco fino, como los del fondo
            val ring = easeOut(seg(t, 2.2f, 3.0f))
            if (ring > 0f) {
                val rr = bs * 1.72f
                drawArc(Color(220, 230, 255).copy(alpha = 0.45f * ring), -171f, 342f * ring, false, Offset(cx - rr, by - rr), Size(rr * 2, rr * 2), style = Stroke(1.1f))
                val sa = (-PI * 0.95 + PI * 1.9 * ring).toFloat()
                sparkle(Offset(cx + cos(sa) * rr, by + sin(sa) * rr), u * 0.012f, STAR, ring)
                sparkle(Offset(cx + cos(-2.2f) * rr, by + sin(-2.2f) * rr), u * 0.008f, STAR, ring * 0.8f)
            }
            if (solid > 0f) {
                val ft = (t - 2.3f) * 5f; val shine = seg(t, 2.55f, 3.15f)
                artButterfly(Offset(cx, by - u * 0.006f * sin(ft)), bs * (0.94f + 0.06f * solid), 0.84f + 0.16f * cos(ft), 0f, solid, true,
                    hind = 0.88f + 0.12f * cos(ft - 0.7f), shine = if (shine < 1f) shine else -1f)
            }
            // mariposas pequeñas que salen volando
            val fly = seg(t, 2.75f, 4.0f)
            if (fly > 0f) for (kd in model.kids) {
                val dist = easeOut(fly) * u * kd[1]
                artButterfly(Offset(cx + cos(kd[0]) * dist, by + sin(kd[0]) * dist - fly * u * 0.15f), u * 0.05f * kd[2] * 2,
                    0.55f + 0.45f * abs(cos(t * 9 + kd[3])), cos(kd[0]) * 0.4f * 57.3f, min(1f, fly * 3f) * (1 - fly * 0.6f), false)
            }

            // 5. el nombre, en letra caligráfica, se descubre de izquierda a derecha
            val name = seg(t, 2.7f, 3.45f)
            if (name > 0f) {
                val style = TextStyle(fontFamily = Script, fontSize = (u * 0.15f / density).sp, color = Color(0xFFF2F7FF),
                    shadow = Shadow(CYAN.copy(alpha = 0.8f), Offset.Zero, 18f))
                val lay = measurer.measure("Shorekeeper", style)
                val ty = by + bs * 1.80f + u * 0.10f
                val left = cx - lay.size.width / 2f
                val top = ty - lay.firstBaseline
                clipRect(left - 10f, top - u * 0.1f, left - 10f + (lay.size.width + 20f) * easeInOut(name), top + lay.size.height + u * 0.1f) {
                    drawText(lay, topLeft = Offset(left, top))
                }
                val sub = seg(t, 3.15f, 3.6f)
                if (sub > 0f) {
                    val sl = measurer.measure(L("LECTOR DE NOVELAS", "NOVEL READER"), TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium,
                        fontSize = (u * 0.026f / density).sp, letterSpacing = (u * 0.008f / density).sp, color = Color(190, 210, 255).copy(alpha = sub)))
                    drawText(sl, topLeft = Offset(cx - sl.size.width / 2f, ty + u * 0.07f - sl.firstBaseline))
                }
            }
        }
    }
}

@Suppress("unused") private val unusedRect = Rect.Zero

/** La mariposa del fondo como trazo de Android (para dibujarla en imágenes, como la tarjeta de perfil). */
fun butterflyAndroid(k: Float): android.graphics.Path {
    val p = android.graphics.Path()
    for (s in listOf(-1f, 1f)) for (w in listOf(FORE, HIND, TAIL)) p.addPath(androidWing(w, s, k))
    return p
}
