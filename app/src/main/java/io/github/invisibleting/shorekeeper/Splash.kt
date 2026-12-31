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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Animación de entrada (4,7 segundos, se salta tocando la pantalla):
 * 1. un capullo llena la pantalla y late con luz; 2. se rompe de arriba abajo por la marca dibujada por
 * el usuario y se abre en dos; 3. sale la mariposa con las alas plegadas y las extiende; 4. el nombre en
 * letra caligráfica y mariposas pequeñas que salen volando. La vista previa (tools/splash_preview.html)
 * usa la misma matemática.
 */

const val SPLASH_TOTAL = 5.75f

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

private val INNER_LINES_F by lazy { oneSide(VEIN_F, -0.07f) }
private val INNER_LINES_H by lazy { oneSide(VEIN_H, 0.05f) }
private fun oneSide(v: FloatArray, y0: Float) = Path().apply { for (i in v.indices step 4) { moveTo(0.06f, y0); quadraticBezierTo(v[i], v[i + 1], v[i + 2], v[i + 3]) } }
private val FLY_ANTENNAE by lazy { Path().apply { for (k in 0..1) { moveTo(0.36f, -0.02f); quadraticBezierTo(0.62f, -0.12f - 0.08f * k, 0.86f, -0.42f - 0.14f * k) } } }

/**
 * La misma mariposa volando de lado: el cuerpo va en horizontal y las alas suben y bajan a cada lado.
 * [beat] es el ángulo de las alas (radianes, positivo = arriba); [dir] 1 = hacia la derecha, -1 = hacia la izquierda;
 * [pitch] la inclinación del vuelo en radianes.
 */
fun DrawScope.artFlying(center: Offset, size: Float, beat: Float, dir: Float, pitch: Float, alpha: Float, glow: Boolean) {
    if (alpha <= 0.01f || size <= 0f) return
    val lw = 1f / size; val tilt = 0.42f; val detail = size > 26f
    fun DrawScope.wing(side: Float, back: Boolean) {
        val th = if (back) beat - 0.25f else beat; val sw = if (back) -0.10f else 0.50f
        val c = cos(sw); val q = sin(sw)
        // El ala plana se gira hacia atrás, se levanta y se proyecta como se ve desde un lado y un poco arriba.
        val px = side * 0.30f * cos(th); val py = -sin(th) * cos(tilt) + side * cos(th) * sin(tilt)
        val mx = Matrix(floatArrayOf(c * px - q, c * py, 0f, 0f, -q * px - c, -q * py, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
        val a = alpha * (if (side < 0f) 0.72f else 1f)
        withTransform({ scale(size, size, Offset.Zero); transform(mx) }) {
            val paths = if (back) listOf(TAILS[1], HINDS[1]) else listOf(FORES[1])
            if (glow) for ((w, g) in FLY_GLOW) for (p in paths) drawPath(p, CYAN.copy(alpha = g * alpha), style = Stroke(w, join = StrokeJoin.Round))
            val fill = Brush.radialGradient(0f to Color(240, 252, 255).copy(alpha = 0.97f * a), 0.28f to Color(188, 236, 255).copy(alpha = 0.94f * a),
                0.55f to Color(96, 186, 250).copy(alpha = 0.90f * a), 0.80f to Color(64, 112, 236).copy(alpha = 0.88f * a),
                1f to INDIGO.copy(alpha = 0.86f * a), center = Offset.Zero, radius = if (back) 1.12f else 2.05f)
            paths.forEachIndexed { i, p ->
                if (back && i == 0) drawPath(p, Color(112, 214, 255).copy(alpha = 0.92f * a)) else drawPath(p, fill)
                drawPath(p, Color(176, 226, 255).copy(alpha = 0.75f * a), style = Stroke(1.1f * lw, join = StrokeJoin.Round))
            }
            if (detail) {
                drawPath(if (back) PALES_H[1] else PALES_F[1], Color(246, 253, 255).copy(alpha = 0.50f * a))
                drawPath(if (back) INNER_LINES_H else INNER_LINES_F, Color(52, 120, 214).copy(alpha = 0.5f * a), style = Stroke(lw))
                if (!back) for (i in SPOTS.indices step 4) {
                    val o = Offset(SPOTS[i], SPOTS[i + 1])
                    rotate(35.5f, o) { drawOval(Color.White.copy(alpha = 0.92f * a), Offset(o.x - SPOTS[i + 2], o.y - SPOTS[i + 3]), Size(SPOTS[i + 2] * 2, SPOTS[i + 3] * 2)) }
                }
            }
        }
    }
    withTransform({ translate(center.x, center.y); scale(if (dir < 0f) -1f else 1f, 1f, Offset.Zero); rotate(pitch * 57.29578f, Offset.Zero) }) {
        wing(-1f, true); wing(-1f, false)
        withTransform({ scale(size, size, Offset.Zero); rotate(5.7f, Offset.Zero) }) {
            drawOval(Color(84, 166, 232).copy(alpha = alpha), Offset(-0.48f, -0.022f), Size(0.80f, 0.084f))
            drawOval(Color(232, 248, 255).copy(alpha = 0.9f * alpha), Offset(-0.24f, -0.013f), Size(0.52f, 0.036f))
            drawCircle(Color(120, 196, 244).copy(alpha = alpha), 0.052f, Offset(0.33f, 0f))
            drawPath(FLY_ANTENNAE, Color(214, 240, 255).copy(alpha = 0.85f * alpha), style = Stroke(1.1f * lw))
        }
        wing(1f, true); wing(1f, false)
    }
}
private val FLY_GLOW = listOf(0.24f to 0.03f, 0.15f to 0.05f, 0.07f to 0.09f)

/** Patitas con las que se agarra a la seda. */
private val LEGS by lazy { Path().apply {
    val q = floatArrayOf(0.24f, -0.20f, 0.20f, -0.52f, 0.32f, -0.06f, 0.40f, -0.34f, 0.26f, 0.10f, 0.42f, -0.06f)
    for (s in listOf(-1f, 1f)) for (i in q.indices step 4) { moveTo(0f, -0.10f); quadraticBezierTo(s * q[i], q[i + 1], s * q[i + 2], q[i + 3]) }
} }

/**
 * La mariposa recién salida del capullo, con cada ala por su lado. [kr] y [kl]: apertura del ala derecha e izquierda
 * (1 y -1 = abiertas; [kl] positiva = plegada sobre la otra). [sweep]: cuánto cuelgan las alas, en radianes.
 */
private fun DrawScope.artHatch(center: Offset, size: Float, kr: Float, kl: Float, sweep: Float, angle: Float, alpha: Float, legs: Float) {
    if (alpha <= 0.01f || size <= 0f) return
    val lw = 1f / size
    fun DrawScope.side(k: Float, dim: Float) {
        if (abs(k) < 0.02f) return
        fun c(r: Int, g: Int, b: Int) = Color((r * dim).toInt(), (g * dim).toInt(), (b * dim).toInt()).copy(alpha = alpha)
        for (back in listOf(true, false)) withTransform({ scale(k, 1f, Offset.Zero); rotate(sweep * 57.29578f * (if (back) 0.30f else 1f), Offset.Zero) }) {
            val paths = if (back) listOf(TAILS[1], HINDS[1]) else listOf(FORES[1])
            for ((w, g) in FLY_GLOW) for (p in paths) drawPath(p, CYAN.copy(alpha = g * alpha), style = Stroke(w, join = StrokeJoin.Round))
            val fill = Brush.radialGradient(0f to c(240, 252, 255), 0.28f to c(188, 236, 255), 0.55f to c(96, 186, 250), 0.80f to c(64, 112, 236), 1f to c(66, 58, 206),
                center = Offset.Zero, radius = if (back) 1.12f else 2.05f)
            paths.forEachIndexed { i, p ->
                if (back && i == 0) drawPath(p, c(112, 214, 255)) else drawPath(p, fill)
                drawPath(p, Color(176, 226, 255).copy(alpha = 0.75f * alpha), style = Stroke(1.2f * lw, join = StrokeJoin.Round))
            }
            drawPath(if (back) PALES_H[1] else PALES_F[1], Color(246, 253, 255).copy(alpha = 0.52f * alpha * dim))
            drawPath(if (back) INNER_LINES_H else INNER_LINES_F, Color(52, 120, 214).copy(alpha = 0.5f * alpha), style = Stroke(1.1f * lw))
            if (!back) for (i in SPOTS.indices step 4) {
                val o = Offset(SPOTS[i], SPOTS[i + 1])
                rotate(35.5f, o) { drawOval(Color.White.copy(alpha = 0.92f * alpha * dim), Offset(o.x - SPOTS[i + 2], o.y - SPOTS[i + 3]), Size(SPOTS[i + 2] * 2, SPOTS[i + 3] * 2)) }
            }
        }
    }
    fun DrawScope.body() {
        drawOval(Color(92, 176, 236).copy(alpha = alpha), Offset(-0.034f, -0.24f), Size(0.068f, 0.68f))
        drawOval(Color(232, 248, 255).copy(alpha = 0.9f * alpha), Offset(-0.013f, -0.20f), Size(0.026f, 0.44f))
        drawPath(ANTENNAE, Color(214, 240, 255).copy(alpha = 0.85f * alpha), style = Stroke(1.1f * lw))
    }
    withTransform({ translate(center.x, center.y); rotate(angle * 57.29578f, Offset.Zero); scale(size, size, Offset.Zero) }) {
        if (legs > 0f) drawPath(LEGS, Color(190, 226, 255).copy(alpha = clamp01(0.8f * alpha * legs)), style = Stroke(1.3f * lw, cap = StrokeCap.Round))
        side(kr, 0.80f + 0.20f * clamp01((kr - 0.5f) * 2))
        if (kl > 0f) { body(); side(kl, 0.92f) } else { side(kl, 1f); body() }
    }
}

internal fun DrawScope.sparkle(c: Offset, r: Float, col: Color, a: Float) {
    if (a <= 0.01f) return
    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a * 0.5f), Color.Transparent), c, r * 3f), r * 3f, c)
    val p = Path().apply {
        moveTo(c.x, c.y - r * 1.7f); lineTo(c.x + r * 0.28f, c.y - r * 0.28f); lineTo(c.x + r * 1.7f, c.y); lineTo(c.x + r * 0.28f, c.y + r * 0.28f)
        lineTo(c.x, c.y + r * 1.7f); lineTo(c.x - r * 0.28f, c.y + r * 0.28f); lineTo(c.x - r * 1.7f, c.y); lineTo(c.x - r * 0.28f, c.y - r * 0.28f); close()
    }
    drawPath(p, col.copy(alpha = a))
}

/** La marca por la que se rompe el capullo, calcada del dibujo del usuario. Cada pieza: x, y, x, y… Alto total = 1, eje en x = 0. */
private val MARK = listOf(
    floatArrayOf(0.0004f, -0.4997f, -0.003f, -0.4804f, -0.0058f, -0.473f, -0.0106f, -0.4665f, 0.0018f, -0.4571f, 0.0055f, -0.4608f, 0.0109f, -0.462f, 0.0118f, -0.4634f, 0.0061f, -0.4727f, 0.0035f, -0.4804f),
    floatArrayOf(0.0084f, -0.4497f, 0.0016f, -0.4523f, -0.007f, -0.4492f, 0.0027f, -0.4443f),
    floatArrayOf(0.0021f, -0.4341f, 0.0004f, -0.4225f, -0.005f, -0.4117f, -0.0158f, -0.4046f, -0.0291f, -0.402f, -0.0194f, -0.3978f, -0.0152f, -0.3935f, -0.0132f, -0.3896f, -0.0124f, -0.3799f, -0.0177f, -0.3708f, -0.022f, -0.3674f, -0.0353f, -0.362f, -0.0515f, -0.3586f, -0.0572f, -0.3586f, -0.0589f, -0.3572f, -0.0498f, -0.3563f, -0.0353f, -0.3521f, -0.0254f, -0.3467f, -0.0186f, -0.3399f, -0.0115f, -0.3274f, -0.0098f, -0.3177f, -0.0126f, -0.3103f, -0.0197f, -0.3035f, -0.0115f, -0.3027f, -0.0055f, -0.2993f, -0.0016f, -0.2956f, 0.0058f, -0.2848f, 0.0061f, -0.2916f, 0.0078f, -0.2967f, 0.0106f, -0.3015f, 0.0146f, -0.3047f, 0.0129f, -0.3092f, 0.0129f, -0.3154f, 0.0155f, -0.3197f, 0.0203f, -0.3231f, 0.0166f, -0.3274f, 0.0146f, -0.333f, 0.0175f, -0.3399f, 0.0243f, -0.3467f, 0.0311f, -0.3509f, 0.0427f, -0.3563f, 0.0544f, -0.358f, 0.0561f, -0.3595f, 0.0504f, -0.3595f, 0.0317f, -0.3646f, 0.026f, -0.3674f, 0.0217f, -0.3717f, 0.0209f, -0.3756f, 0.0288f, -0.3807f, 0.02f, -0.3844f, 0.0115f, -0.3921f, 0.0095f, -0.3969f, 0.0104f, -0.404f, 0.018f, -0.4103f, 0.0149f, -0.4117f, 0.0089f, -0.4177f, 0.0044f, -0.4259f),
    floatArrayOf(0.0078f, -0.2723f, 0.0018f, -0.2652f, -0.0078f, -0.2598f, 0.0018f, -0.2564f, 0.0058f, -0.2516f, 0.0106f, -0.2564f, 0.0172f, -0.2604f, 0.0098f, -0.2669f),
    floatArrayOf(-0.0998f, -0.1874f, -0.0413f, -0.1843f, -0.0271f, -0.1814f, -0.0251f, -0.178f, -0.0302f, -0.1738f, -0.049f, -0.1687f, -0.0615f, -0.1672f, -0.026f, -0.1647f, -0.0175f, -0.163f, -0.0109f, -0.1601f, -0.005f, -0.1533f, -0.0013f, -0.1434f, -0.003f, -0.1346f, -0.0078f, -0.1281f, 0.001f, -0.1252f, 0.0061f, -0.1181f, 0.007f, -0.1229f, 0.0106f, -0.1303f, 0.0206f, -0.1349f, 0.0254f, -0.1349f, 0.0149f, -0.1434f, 0.0138f, -0.1465f, 0.0149f, -0.1508f, 0.0214f, -0.1562f, 0.0382f, -0.1579f, 0.0285f, -0.163f, 0.0251f, -0.1672f, 0.024f, -0.174f, 0.0265f, -0.1775f, 0.0351f, -0.1826f, 0.0478f, -0.1868f, 0.0691f, -0.1902f, 0.0833f, -0.1911f, 0.0867f, -0.1925f, 0.0504f, -0.1959f, 0.0376f, -0.1985f, 0.0243f, -0.2039f, 0.0189f, -0.2095f, 0.018f, -0.2121f, 0.0189f, -0.2203f, 0.0124f, -0.2269f, 0.0095f, -0.2325f, 0.007f, -0.2425f, 0.0058f, -0.2428f, 0.0035f, -0.2345f, -0.0033f, -0.2269f, -0.0149f, -0.2198f, -0.0248f, -0.2172f, -0.0177f, -0.2147f, -0.0149f, -0.2115f, -0.016f, -0.2073f, -0.0229f, -0.2005f, -0.0302f, -0.1968f, -0.0439f, -0.1934f),
    floatArrayOf(0.0126f, -0.1014f, 0.0095f, -0.1014f, 0.0033f, -0.1039f, -0.0061f, -0.1008f, 0.005f, -0.0974f),
    floatArrayOf(0.005f, -0.0928f, 0.0038f, -0.0926f, -0.0007f, -0.0838f, -0.0084f, -0.0761f, -0.0209f, -0.0698f, -0.0283f, -0.0681f, -0.0177f, -0.0639f, -0.0152f, -0.0613f, -0.0124f, -0.0557f, -0.0124f, -0.0477f, -0.016f, -0.0378f, -0.0186f, -0.0344f, -0.0223f, -0.0324f, -0.02f, -0.0292f, -0.0212f, -0.0233f, -0.0246f, -0.0182f, -0.0305f, -0.0131f, -0.049f, -0.0051f, -0.083f, 0.0009f, -0.1168f, 0.0043f, -0.0745f, 0.0082f, -0.0737f, 0.0094f, -0.0762f, 0.0111f, -0.1078f, 0.0136f, -0.198f, 0.0165f, -0.1978f, 0.0176f, -0.1819f, 0.0176f, -0.1052f, 0.0227f, -0.0575f, 0.0287f, -0.0561f, 0.0298f, -0.0575f, 0.0315f, -0.0887f, 0.0341f, -0.0904f, 0.0355f, -0.0711f, 0.0372f, -0.0558f, 0.0415f, -0.039f, 0.0511f, -0.0288f, 0.0613f, -0.0234f, 0.0713f, -0.0234f, 0.0809f, -0.0268f, 0.0897f, -0.0209f, 0.0892f, -0.0169f, 0.0903f, -0.0126f, 0.0945f, -0.0081f, 0.1079f, -0.0089f, 0.1269f, -0.0149f, 0.1448f, -0.02f, 0.1511f, -0.0152f, 0.155f, -0.0124f, 0.1616f, -0.0124f, 0.1644f, -0.0152f, 0.1709f, -0.0237f, 0.1794f, -0.0379f, 0.1848f, -0.066f, 0.1891f, -0.1083f, 0.1908f, -0.1168f, 0.1922f, -0.0703f, 0.1965f, -0.0379f, 0.2016f, -0.0254f, 0.2053f, -0.0203f, 0.2095f, -0.02f, 0.2138f, -0.0237f, 0.2178f, -0.0308f, 0.2203f, -0.0186f, 0.2257f, -0.0101f, 0.2334f, -0.0081f, 0.2411f, -0.0115f, 0.2482f, -0.005f, 0.2555f, -0.0018f, 0.2612f, 0.0001f, 0.2592f, 0.0018f, 0.2518f, 0.0072f, 0.2394f, 0.0155f, 0.2311f, 0.0146f, 0.2212f, 0.0166f, 0.2172f, 0.0212f, 0.2144f, 0.0197f, 0.211f, 0.0226f, 0.2087f, 0.0368f, 0.205f, 0.0603f, 0.2033f, 0.0578f, 0.2019f, 0.0504f, 0.2019f, 0.0456f, 0.1999f, 0.0464f, 0.1985f, 0.0504f, 0.1973f, 0.1004f, 0.1922f, 0.053f, 0.1857f, 0.0291f, 0.1797f, 0.0226f, 0.1752f, 0.0206f, 0.1721f, 0.0206f, 0.165f, 0.0265f, 0.1587f, 0.0223f, 0.1559f, 0.0149f, 0.1445f, 0.0121f, 0.138f, 0.0104f, 0.1275f, 0.0121f, 0.1207f, 0.0155f, 0.1156f, 0.0263f, 0.1116f, 0.0175f, 0.1079f, 0.0124f, 0.1028f, 0.0095f, 0.0954f, 0.0095f, 0.0849f, 0.0141f, 0.0741f, 0.0209f, 0.0664f, 0.0342f, 0.0602f, 0.0436f, 0.0576f, 0.0757f, 0.0542f, 0.0564f, 0.052f, 0.0464f, 0.0483f, 0.0413f, 0.0432f, 0.041f, 0.0398f, 0.0439f, 0.0349f, 0.0495f, 0.0304f, 0.0972f, 0.0176f, 0.1254f, 0.0142f, 0.1557f, 0.0125f, 0.1015f, 0.0094f, 0.0708f, 0.006f, 0.0504f, 0.0009f, 0.0336f, -0.008f, 0.026f, -0.0148f, 0.0206f, -0.0247f, 0.0197f, -0.0344f, 0.0214f, -0.0429f, 0.024f, -0.0483f, 0.0183f, -0.0557f, 0.0155f, -0.063f, 0.0155f, -0.065f, 0.0183f, -0.069f, 0.0314f, -0.0741f, 0.024f, -0.0758f, 0.0149f, -0.0804f, 0.0098f, -0.0846f),
    floatArrayOf(-0.0158f, 0.2788f, -0.0075f, 0.2819f, -0.001f, 0.2876f, 0.0047f, 0.2819f, 0.0104f, 0.2791f, 0.0194f, 0.2768f, 0.007f, 0.2751f, 0.003f, 0.2731f, -0.001f, 0.2692f, -0.005f, 0.2748f, -0.0089f, 0.2768f, -0.0155f, 0.2777f),
    floatArrayOf(-0.0018f, 0.293f, -0.0121f, 0.2981f, -0.0072f, 0.3012f, -0.0038f, 0.3064f, -0.0038f, 0.3143f, -0.0072f, 0.3237f, -0.0152f, 0.3302f, -0.0265f, 0.3348f, -0.0152f, 0.3373f, -0.0115f, 0.3421f, -0.0115f, 0.345f, -0.0203f, 0.3558f, -0.0265f, 0.3595f, -0.026f, 0.3654f, -0.0271f, 0.3677f, -0.0331f, 0.3728f, -0.043f, 0.3773f, -0.0708f, 0.3822f, -0.0328f, 0.3864f, -0.0319f, 0.3873f, -0.0328f, 0.3901f, -0.0419f, 0.3932f, -0.0336f, 0.3949f, -0.0271f, 0.3986f, -0.022f, 0.4029f, -0.016f, 0.4114f, -0.0098f, 0.4299f, -0.0098f, 0.4446f, -0.0115f, 0.4475f, 0.005f, 0.4486f, 0.0053f, 0.4466f, 0.001f, 0.437f, 0.0001f, 0.4273f, 0.0018f, 0.4145f, 0.0081f, 0.3986f, 0.0141f, 0.3927f, 0.0231f, 0.3881f, 0.0436f, 0.383f, 0.0603f, 0.3807f, 0.047f, 0.3799f, 0.0291f, 0.3756f, 0.0183f, 0.3702f, 0.0124f, 0.3643f, 0.007f, 0.3526f, 0.007f, 0.3455f, 0.0089f, 0.3407f, 0.0129f, 0.3359f, 0.0072f, 0.3311f, 0.0044f, 0.3254f, 0.0035f, 0.3203f, 0.0044f, 0.303f, 0.0109f, 0.299f, 0.0044f, 0.2973f),
    floatArrayOf(-0.0095f, 0.4574f, -0.003f, 0.4611f, 0.0041f, 0.458f, -0.0024f, 0.4534f),
    floatArrayOf(0.005f, 0.4693f, 0.0021f, 0.4702f, -0.0095f, 0.4693f, -0.0072f, 0.4733f, -0.0064f, 0.4787f, -0.0098f, 0.485f, -0.0047f, 0.4912f, -0.003f, 0.5003f, -0.0016f, 0.4994f, 0.0013f, 0.4923f, 0.0053f, 0.4884f, 0.0027f, 0.4813f),
)
private const val NS = 420

private class SplashModel {
    val sky: List<FloatArray>
    val rays: List<FloatArray>
    val kids: List<FloatArray>
    val motes: List<FloatArray>
    val silk: List<FloatArray>
    val fuzz: List<FloatArray>
    /** Borde izquierdo y derecho de la marca a cada altura: los bordes rotos de las dos mitades. */
    val left = FloatArray(NS + 1)
    val right = FloatArray(NS + 1)
    init {
        val r1 = Lcg(5); sky = List(70) { floatArrayOf(r1.next(), r1.next(), 0.4f + r1.next(), r1.next() * 6.28f, 0.6f + r1.next() * 1.6f) }
        val r2 = Lcg(9); rays = List(56) { floatArrayOf(r2.next() * 6.283f, 0.35f + r2.next() * 0.75f, 0.5f + r2.next()) }
        val r3 = Lcg(21); kids = List(6) { floatArrayOf(r3.next() * 6.283f, 0.55f + r3.next() * 0.5f, 0.25f + r3.next() * 0.2f, r3.next() * 6.28f) }
        val r4 = Lcg(88); motes = List(110) { floatArrayOf(r4.next() * 6.283f, 0.12f + r4.next() * 0.62f, r4.next(), r4.next(), 0.5f + r4.next()) }
        val r5 = Lcg(61); silk = List(74) { floatArrayOf(r5.next() * 2.3f - 1.15f, (r5.next() * 2 - 1) * 0.55f, (r5.next() * 2 - 1) * 0.30f, 0.25f + 0.75f * r5.next()) }
        val r6 = Lcg(77); fuzz = List(64) { floatArrayOf(r6.next() * 1.84f - 0.92f, if (r6.next() < 0.5f) -1f else 1f, 0.02f + 0.055f * r6.next(), (r6.next() - 0.5f) * 0.10f, 0.3f + 0.7f * r6.next()) }
        for (i in 0..NS) {
            val y = -0.5f + i / NS.toFloat(); var a = 0f; var b = 0f; var hit = false
            for (p in MARK) {
                var q = p.size - 2
                for (k in p.indices step 2) {
                    val y1 = p[q + 1]; val y2 = p[k + 1]
                    if ((y1 > y) != (y2 > y)) {
                        val x = p[q] + (p[k] - p[q]) * (y - y1) / (y2 - y1)
                        if (!hit) { a = x; b = x; hit = true } else { a = min(a, x); b = max(b, x) }
                    }
                    q = k
                }
            }
            left[i] = a; right[i] = b
        }
    }
}

/** Ancho del capullo a cada altura (0..1): más fino arriba, de donde cuelga. */
private fun shellWidth(y: Float): Float { val a = abs(y); return if (a >= 1f) 0f else if (y < 0f) (1f - a * a).pow(0.66f) else (1f - a.pow(2.4f)).pow(0.55f) }

/** La rotura corre desde el centro hacia arriba y abajo, en dos tirones. */
private fun gapAt(y: Float, t0: Float): Float {
    val q = clamp01((t0 - 0.62f - abs(y) * 0.84f) / 0.44f)
    return if (q <= 0f) 0f else if (q < 0.4f) 0.34f * easeOut(q / 0.4f) else 0.34f + 0.66f * easeOut((q - 0.4f) / 0.6f)
}

private val BREAK_GLOW = listOf(0.09f to 0.07f, 0.05f to 0.11f, 0.025f to 0.18f, 0.011f to 0.34f)
private val THREAD = listOf(0.016f to 0.10f, 0.0065f to 0.55f, 0.0025f to 0.95f)

/** El capullo ovalado, colgado de un hilo de seda. Late, se rompe por la marca y sus dos mitades se apartan. */
private fun DrawScope.drawCocoon(m: SplashModel, t0: Float) {
    val w = size.width; val h = size.height
    val seen = easeOut(seg(t0, 0f, 0.45f)); val open = 0.46f * easeInOut(seg(t0, 1.52f, 2.45f)) + 0.54f * easeInOut(seg(t0, 3.40f, 4.10f))
    val gone = (1f - 0.30f * seg(t0, 2.2f, 2.8f)) * (1f - seg(t0, 3.45f, 4.10f))
    if (gone <= 0f || seen <= 0f) return
    val cy = h * 0.45f; val ww = min(w * 0.335f, h * 0.155f); val hh = ww * 2.12f; val mh = hh * 1.96f
    val beat = max(0f, sin(t0 * 7.2f + 0.7f)).pow(5) * (1 - open)
    val lum = 0.30f + 0.30f * beat + 0.75f * seg(t0, 0.62f, 1.45f)
    val shake = bell(t0, 0.62f, 0.72f, 1.0f) * 0.006f + bell(t0, 1.25f, 1.48f, 1.56f) * 0.010f
    val z = 1f + 0.018f * beat; val a = seen * gone
    fun c(r: Int, g: Int, b: Int, al: Float) = Color(r, g, b).copy(alpha = clamp01(al))
    fun line(k: Float) = Stroke(w * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
    // orilla de cada lado, con más puntos en las puntas para que salgan redondas
    val ys = FloatArray(61) { -cos(PI.toFloat() * it / 60f) }
    withTransform({ translate(w / 2, 0f); rotate(1.26f * sin(t0 * 2.6f + 0.5f) * (1 - open), Offset.Zero); translate(sin(t0 * 95) * shake * w, cy + cos(t0 * 81) * shake * w) }) {
        // resplandor alrededor y el hilo del que cuelga
        val hr = hh * 1.45f; val r0 = ww * 0.5f / hr
        drawCircle(Brush.radialGradient(r0 to c(90, 160, 255, (0.34f + 0.22f * lum) * a), r0 + (1 - r0) * 0.45f to c(60, 110, 240, 0.16f * a), 1f to c(40, 80, 220, 0f), center = Offset.Zero, radius = hr), hr, Offset.Zero)
        val thread = Path().apply { moveTo(0f, -cy - w * 0.1f); quadraticBezierTo(-w * 0.012f, -hh - (cy - hh) * 0.5f, 0f, -hh * 0.985f) }
        for ((lw, al) in THREAD) drawPath(thread, c(206, 234, 255, al * a), style = line(lw))
        for (k in -3..3) if (k != 0) drawPath(Path().apply { moveTo(0f, -hh * 1.13f); quadraticBezierTo(k * ww * 0.03f, -hh * 1.02f, k * ww * 0.155f, -hh * (0.955f - 0.028f * abs(k))) },
            c(196, 228, 255, 0.42f * a * (1 - open)), style = line(0.0026f))
        withTransform({ scale(z, z, Offset.Zero) }) {
            if (t0 > 0.6f) {
                val out = Path().apply { moveTo(0f, -hh); for (y in ys) lineTo(-ww * shellWidth(y), y * hh); for (i in 60 downTo 0) lineTo(ww * shellWidth(ys[i]), ys[i] * hh); close() }
                // el interior: la pared de seda del fondo, de donde se agarra la mariposa
                drawPath(out, Brush.radialGradient(0f to c(58, 108, 214, a), 0.5f to c(30, 52, 150, a), 1f to c(14, 20, 84, a), center = Offset(0f, -hh * 0.05f), radius = hh))
                clipPath(out) {
                    for (i in m.silk.indices step 2) { val q = m.silk[i]
                        drawPath(Path().apply { moveTo(-ww, (q[0] + q[1] * 0.7f) * hh); quadraticBezierTo(0f, (q[0] - abs(q[2]) * 0.6f) * hh, ww, (q[0] - q[1] * 0.7f) * hh) }, c(170, 212, 255, 0.34f * q[3] * a), style = Stroke(w * 0.0028f)) }
                }
                drawPath(out, c(150, 200, 255, 0.45f * a), style = line(0.003f))
                // la luz de dentro, solo dentro de la silueta
                val li = seen * (1 - seg(t0, 1.60f, 2.30f)).pow(2)
                if (li > 0f) drawPath(out, Brush.radialGradient(0f to c(255, 255, 255, li), 0.4f to c(190, 230, 255, li), 1f to c(110, 180, 255, li), center = Offset.Zero, radius = hh))
            }
            for (sd in floatArrayOf(-1f, 1f)) {
                val sil = if (sd < 0f) m.left else m.right
                // cada mitad cuelga del hilo y se aparta como una puerta
                withTransform({ translate(sd * open * ww * 0.16f, open * open * hh * 0.06f - hh); rotate(-sd * open * 26.4f, Offset.Zero); translate(0f, hh) }) {
                    val shell = Path(); val edge = Path(); val rim = Path()
                    shell.moveTo(0f, -hh); rim.moveTo(0f, -hh)
                    for (i in 1..60) { val x = sd * ww * shellWidth(ys[i]); shell.lineTo(x, ys[i] * hh); rim.lineTo(x, ys[i] * hh) }
                    for (i in NS downTo 0) {
                        val f = -0.5f + i / NS.toFloat(); val y = f * mh; val lim = ww * shellWidth(y / hh) * 0.86f
                        val x = (sil[i] * mh * 0.95f * gapAt(f, t0)).coerceIn(-lim, lim)
                        shell.lineTo(x, y); if (i == NS) edge.moveTo(x, y) else edge.lineTo(x, y)
                    }
                    shell.close()
                    drawPath(shell, Brush.radialGradient(0f to c(190, 228, 255, a), 0.20f to c(136, 196, 252, a), 0.48f to c(74, 122, 230, a), 0.80f to c(48, 66, 184, a), 1f to c(34, 40, 136, a),
                        center = Offset(-ww * 0.12f, -hh * 0.06f), radius = hh * 1.02f))
                    clipPath(shell) {
                        // alas plegadas que se adivinan dentro
                        artButterfly(Offset(0f, hh * 0.05f), ww * 0.62f, 0.36f, 0f, (0.14f + 0.20f * lum) * a, false, 0.42f)
                        // sombra hacia la orilla, para que se vea redondo
                        drawRect(Brush.linearGradient(0f to c(10, 14, 70, 0f), 0.5f to c(10, 14, 70, 0.16f * a), 1f to c(10, 14, 70, 0.80f * a), start = Offset.Zero, end = Offset(sd * ww, 0f)), Offset(-ww, -hh), Size(ww * 2, hh * 2))
                        // vueltas de seda: hebras cruzadas y pliegues
                        for (q in m.silk) drawPath(Path().apply { moveTo(-ww, (q[0] - q[1] * 0.62f) * hh); quadraticBezierTo(0f, (q[0] + abs(q[2]) * 0.7f) * hh, ww, (q[0] + q[1] * 0.62f) * hh) },
                            c(222, 242, 255, 0.42f * q[3] * a), style = Stroke(w * 0.0026f * (0.5f + q[3])))
                        for (i in 0 until 11) {
                            val y = -0.86f + i * 0.165f; val r = ww * shellWidth(y); val d = (if (i % 2 == 1) 1f else -1f) * hh * 0.022f
                            fun fold(dy: Float) = Path().apply { moveTo(-r, y * hh - d + dy); quadraticBezierTo(0f, y * hh + hh * 0.095f + dy, r, y * hh + d + dy) }
                            drawPath(fold(hh * 0.014f), c(14, 20, 90, 0.34f * a), style = Stroke(w * 0.012f)); drawPath(fold(0f), c(214, 238, 255, 0.60f * a), style = Stroke(w * 0.0040f))
                        }
                        for (y in floatArrayOf(-0.52f, -0.36f, -0.20f, 0.40f, 0.54f)) sparkle(Offset(sd * ww * shellWidth(y) * 0.70f, y * hh), w * 0.0075f, STAR, 0.95f * a)
                        val leak = seg(t0, 0.62f, 1.2f) * a
                        if (leak > 0f) for ((lw, al) in BREAK_GLOW) drawPath(edge, c(170, 228, 255, al * leak), style = line(lw))
                    }
                    // orilla iluminada y pelusa de seda
                    drawPath(rim, c(170, 216, 255, 0.16f * a), style = line(0.018f)); drawPath(rim, c(212, 238, 255, 0.85f * a), style = line(0.0042f))
                    for (q in m.fuzz) if (q[1] == sd) {
                        val x = sd * ww * shellWidth(q[0])
                        drawPath(Path().apply { moveTo(x * 0.94f, q[0] * hh); quadraticBezierTo(x + sd * q[2] * w * 0.8f, (q[0] + q[3]) * hh, x + sd * q[2] * w, (q[0] + q[3] * 2.2f) * hh) }, c(206, 234, 255, 0.5f * q[4] * a), style = line(0.0018f))
                    }
                    val ed = seg(t0, 0.60f, 0.80f) * a
                    if (ed > 0f) drawPath(edge, c(244, 252, 255, 0.95f * ed), style = line(0.0050f))
                }
            }
            // esquirlas que saltan
            val f = seg(t0, 0.72f, 1.75f)
            if (f > 0f && f < 1f) {
                val r = Lcg(431)
                repeat(46) {
                    val sd = if (r.next() < 0.5f) -1f else 1f; val y = (r.next() - 0.5f) * mh * 0.86f
                    val x = sd * (0.02f + easeOut(f) * (0.05f + 0.36f * r.next())) * w; val yy = y + (r.next() * 2 - 1) * f * w * 0.12f + f * f * w * 0.10f
                    val q = w * (0.004f + 0.009f * r.next()); val an = r.next() * 6.28f + f * 6
                    drawPath(Path().apply {
                        moveTo(x + cos(an) * q * 1.8f, yy + sin(an) * q * 1.8f); lineTo(x + cos(an + 2.3f) * q * 0.7f, yy + sin(an + 2.3f) * q * 0.7f)
                        lineTo(x + cos(an - 2.3f) * q * 0.7f, yy + sin(an - 2.3f) * q * 0.7f); close()
                    }, c(196, 232, 255, (1 - f) * gone))
                }
            }
        }
    }
}

/** La entrada anterior, dibujada cuadro a cuadro. Solo se usa si el teléfono no puede con el video (Intro.kt). */
@Composable
internal fun DrawnSplash(onNear: () -> Unit = {}, onDone: () -> Unit) {
    val anim = remember { Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sound = remember { IntroSound(ctx.applicationContext).apply { prepare() } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { sound.release() } }
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { anim.value }.collect { sound.at(it) } }
    LaunchedEffect(Unit) {
        anim.animateTo(SPLASH_TOTAL, tween((SPLASH_TOTAL * 1000).toInt(), easing = LinearEasing))
        onDone()
    }
    // Poco antes de terminar se prepara la app debajo: así la entrada se desvanece sobre ella y no hay un salto a negro.
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { anim.value >= 5.05f }.collect { if (it) onNear() } }
    val model = remember { SplashModel() }
    val measurer = rememberTextMeasurer()
    // El tiempo solo se lee al dibujar: la pantalla no se recompone en cada cuadro.
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - seg(anim.value, 5.40f, SPLASH_TOTAL) }.background(BG0)
        .pointerInput(Unit) { detectTapGestures { scope.launch { anim.stop(); onDone() } } }) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(listOf(Color(20, 30, 90).copy(alpha = 0.9f), Color.Transparent), Offset(size.width / 2, size.height * 0.43f), size.maxDimension * 0.7f))
        }
        // El fondo de la app aparece al final.
        Image(painterResource(Live.art), null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.38f * easeInOut(seg(anim.value, 4.60f, 5.45f)) },
            contentScale = ContentScale.Crop, alignment = androidx.compose.ui.Alignment.TopCenter)
        Canvas(Modifier.fillMaxSize()) {
            val t0 = anim.value; val t = t0 - 1.55f
            val w = size.width; val h = size.height; val u = min(w, h); val cx = w / 2; val cy = h * 0.43f

            // estrellas del cielo
            val skyA = seg(t0, 0.05f, 0.9f)
            for (s in model.sky) { val tw = 0.5f + 0.5f * sin(t * s[4] * 2 + s[3]); sparkle(Offset(s[0] * w, s[1] * h), s[2] * u * 0.0045f, Color(220, 230, 255), skyA * tw * 0.8f) }

            val bs = u * 0.27f
            val by = cy - u * 0.12f
            // 1. al abrirse, la luz de dentro sale y se apaga
            val inside = bell(t0, 1.45f, 1.85f, 2.70f)
            if (inside > 0f) drawRect(Brush.radialGradient(0f to Color.White.copy(alpha = 0.95f * inside), 0.22f to Color(196, 234, 255).copy(alpha = 0.70f * inside),
                0.55f to Color(84, 160, 255).copy(alpha = 0.28f * inside), 1f to Color(60, 120, 250).copy(alpha = 0f), center = Offset(cx, h * 0.45f), radius = u * (0.45f + 0.55f * easeOut(seg(t0, 1.45f, 2.3f)))))
            val burst = bell(t0, 1.50f, 1.95f, 2.95f)
            if (burst > 0f) for (ray in model.rays) {
                val len = u * ray[1] * (0.4f + 1.1f * burst)
                drawLine(Color(220, 240, 255).copy(alpha = clamp01(0.30f * burst * ray[2] / 1.5f)), Offset(cx, cy), Offset(cx + cos(ray[0]) * len, cy + sin(ray[0]) * len), strokeWidth = u * 0.004f * ray[2])
            }
            val mo = seg(t0, 1.62f, 3.3f)
            if (mo > 0f && mo < 1f) for (q in model.motes) {
                val d = easeOut(clamp01(mo * 1.25f - q[3] * 0.25f)) * u * q[1]
                sparkle(Offset(cx + cos(q[0]) * d, cy + sin(q[0]) * d - mo * u * 0.10f * q[2]), u * 0.0036f * q[4], if (q[2] > 0.6f) Color.White else Color(150, 214, 255), (1 - mo) * min(1f, mo * 8f))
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
            // 2. el capullo, abierto, se queda colgado detrás
            drawCocoon(model, t0)
            // 3. la mariposa sale colgada con las alas plegadas, abre una, luego la otra, y echa a volar
            val solid = easeOut(seg(t0, 1.66f, 2.05f)); val up = 4.10f
            if (solid > 0f && t0 < up) {
                val o1 = easeInOut(seg(t0, 2.38f, 2.95f)); val o2 = easeInOut(seg(t0, 2.62f, 3.22f)); val lift = easeInOut(seg(t0, 3.38f, up)); val out = easeInOut(seg(t0, 1.66f, 2.40f))
                val beats = seg(t0, 3.36f, up); val pi = PI.toFloat()
                // dos aleteos al despegar y un temblor suave mientras cuelga
                val fl = 1f - 0.52f * sin(pi * 2 * beats).pow(2)
                val y0 = h * 0.45f - u * 0.16f + u * 0.12f * out
                artHatch(Offset(cx + u * 0.03f * sin(pi * lift), y0 + (by - y0) * lift + u * 0.02f * sin(pi * 4 * beats) * (1 - lift)), bs * (0.72f + 0.20f * out + 0.08f * lift),
                    (0.66f + 0.34f * o1) * fl + 0.02f * sin(t0 * 17) * (1 - o1), (0.60f - 1.60f * o2) * fl, 1.62f - 0.46f * o1 - 0.46f * o2 - 0.70f * lift,
                    0.34f * (1 - o2) * out + 0.05f * sin(t0 * 5) * (1 - lift), solid, (1 - seg(t0, 3.30f, 3.45f)) * out)
            } else if (solid > 0f) {
                val ft = t0 - up; val idle = min(1f, ft * 2f); val shine = seg(t0, 4.35f, 5.0f)
                artButterfly(Offset(cx, by - u * 0.006f * sin(ft * 5f)), bs, 1f - 0.16f * idle * (0.5f - 0.5f * cos(ft * 5f)), 0f, solid, true,
                    hind = 1f - 0.12f * idle * (0.5f - 0.5f * cos(max(0f, ft * 5f - 0.7f))), shine = if (shine > 0f && shine < 1f) shine else -1f)
            }
            // mariposas pequeñas que salen volando
            val fly = seg(t, 2.75f, 4.0f)
            if (fly > 0f) for (kd in model.kids) {
                val dist = easeOut(fly) * u * kd[1]
                artFlying(Offset(cx + cos(kd[0]) * dist, by + sin(kd[0]) * dist - fly * u * 0.15f), u * 0.046f * kd[2] * 2,
                    0.45f + 0.85f * sin(t * 13 + kd[3]), if (cos(kd[0]) >= 0f) 1f else -1f, -0.30f, min(1f, fly * 3f) * (1 - fly * 0.6f), false)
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
