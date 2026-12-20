package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Animación de entrada (≈3,5 s). Fases:
 *  1. 0,00–0,50  esfera de puntos que parpadean en la oscuridad
 *  2. 0,50–1,10  crece y se vuelve el marco del ícono con doble borde luminoso
 *  3. 1,10–1,80  los puntos dibujan la marca (mariposa, estrella y ola)
 *  4. 1,80–2,25  resonancia: los puntos vibran como una onda y la marca se vuelve sólida
 *  5. 2,25–2,75  estallido: estrella, rayos, anillos, chispas y destellos
 *  6. 2,75–3,50  la marca sube, el nombre aparece con temblor en capas y un brillo lo recorre
 * La misma matemática está en tools/splash_preview.html (vista previa en video).
 */
const val SPLASH_TOTAL = 3.5f

private val C_CYAN = Color(0xFF7FD6FF)
private val C_BLUE = Color(0xFF4B91D5)
private val C_LAV = Color(0xFFB9A8FF)
private val C_STAR = Color(0xFFF4ECCB)
private val C_TEXT = Color(0xFFEAF2FF)
private val C_BG0 = Color(0xFF03061A)
private val C_BG1 = Color(0xFF0A1236)

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun seg(t: Float, a: Float, b: Float) = clamp01((t - a) / (b - a))
private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
private fun easeInOut(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
private fun easeOutBack(x: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; val y = x - 1f; return 1f + c3 * y * y * y + c1 * y * y }
private fun hash(i: Int, k: Int): Float { val v = sin(i * 12.9898f + k * 78.233f) * 43758.547f; return v - floor(v) }

/** Punto de la marca en coordenadas de marca (≈ −1..1). */
private class P(val x: Float, val y: Float)

/** Curva de mariposa r = e^cos t − 2·cos 4t, normalizada. */
private fun butterfly(t: Float): P {
    val r = exp(cos(t)) - 2f * cos(4f * t)
    return P(sin(t) * r / 3.2f, (-cos(t) * r + 0.66f) / 3.2f)
}

private fun starPoint(k: Int, n: Int): P {
    // Destello de 4 puntas: radio alterna largo/corto.
    val a = (k.toFloat() / n) * 2f * PI.toFloat()
    val spikes = abs(cos(2f * a))
    val r = 0.06f + 0.14f * spikes * spikes * spikes
    return P(sin(a) * r, -1.02f - cos(a) * r)
}

private fun wavePoint(k: Int, n: Int): P {
    val x = -0.9f + 1.8f * k / (n - 1)
    return P(x, 0.98f + 0.06f * sin(x * 7f))
}

private class Dot(val sx: Float, val sy: Float, val sz: Float, val tx: Float, val ty: Float, val phase: Float, val size: Float, val delay: Float)

private class Spark(val ang: Float, val speed: Float, val size: Float, val life: Float)

private class SplashModel {
    val dots: List<Dot>
    val sparks: List<Spark>
    val twinkles: List<P>
    val markPath = Path()
    val starPath = Path()

    init {
        // Puntos objetivo: mariposa (repartidos por longitud de arco), estrella y ola.
        val dense = (0..1600).map { butterfly(it / 1600f * 2f * PI.toFloat()) }
        val acc = FloatArray(dense.size)
        for (i in 1 until dense.size) acc[i] = acc[i - 1] + hypot(dense[i].x - dense[i - 1].x, dense[i].y - dense[i - 1].y)
        val nB = 118
        val targets = ArrayList<P>()
        var j = 0
        for (k in 0 until nB) {
            val want = acc.last() * k / nB
            while (j < acc.size - 1 && acc[j] < want) j++
            targets += dense[j]
        }
        for (k in 0 until 22) targets += starPoint(k, 22)
        for (k in 0 until 24) targets += wavePoint(k, 24)
        val n = targets.size
        dots = targets.mapIndexed { i, p ->
            // Esfera de Fibonacci proyectada.
            val yy = 1f - 2f * (i + 0.5f) / n
            val rr = sqrt(1f - yy * yy)
            val th = i * 2.39996f
            Dot(cos(th) * rr, yy, sin(th) * rr, p.x, p.y, hash(i, 1) * 6.283f, 0.6f + hash(i, 2) * 0.8f, hash(i, 3) * 0.3f)
        }
        sparks = (0 until 44).map { Spark(hash(it, 5) * 6.283f, 0.55f + hash(it, 6) * 0.9f, 0.5f + hash(it, 7), 0.55f + hash(it, 8) * 0.45f) }
        twinkles = (0 until 34).map { P(hash(it, 9) * 2f - 1f, hash(it, 10) * 2f - 1f) }
        for (k in 0..720) {
            val p = butterfly(k / 720f * 2f * PI.toFloat())
            if (k == 0) markPath.moveTo(p.x, p.y) else markPath.lineTo(p.x, p.y)
        }
        markPath.close()
        for (k in 0..96) {
            val p = starPoint(k, 96)
            if (k == 0) starPath.moveTo(p.x, p.y) else starPath.lineTo(p.x, p.y)
        }
        starPath.close()
    }
}

private fun DrawScope.glowDot(c: Offset, r: Float, color: Color, alpha: Float) {
    if (alpha <= 0.01f || r <= 0f) return
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha * 0.55f), Color.Transparent), c, r * 4f), r * 4f, c)
    drawCircle(color.copy(alpha = alpha), r, c)
}

private fun DrawScope.sparkle(c: Offset, len: Float, color: Color, alpha: Float, rot: Float = 0f) {
    if (alpha <= 0.01f) return
    rotate(rot, c) {
        val w = len * 0.09f
        for (horiz in listOf(true, false)) {
            val path = Path().apply {
                if (horiz) {
                    moveTo(c.x - len, c.y); quadraticBezierTo(c.x, c.y - w, c.x + len, c.y); quadraticBezierTo(c.x, c.y + w, c.x - len, c.y)
                } else {
                    moveTo(c.x, c.y - len); quadraticBezierTo(c.x + w, c.y, c.x, c.y + len); quadraticBezierTo(c.x - w, c.y, c.x, c.y - len)
                }
                close()
            }
            drawPath(path, color.copy(alpha = alpha))
        }
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha * 0.6f), Color.Transparent), c, len * 0.5f), len * 0.5f, c)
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
    val t = anim.value
    val model = remember { SplashModel() }
    val measurer = rememberTextMeasurer()
    val exit = seg(t, 3.30f, 3.50f)
    Box(
        Modifier.fillMaxSize().background(C_BG0).alpha(1f - exit)
            .pointerInput(Unit) { detectTapGestures { scope.launch { anim.stop(); onDone() } } }
    ) {
        // El fondo de la app aparece tenue al final.
        val artA = 0.20f * seg(t, 2.55f, 3.25f)
        if (artA > 0f) Image(painterResource(R.drawable.fondo), null, Modifier.fillMaxSize().alpha(artA), contentScale = ContentScale.Crop)
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val u = min(w, h)
            drawRect(Brush.radialGradient(listOf(C_BG1.copy(alpha = 0.85f), Color.Transparent), Offset(w / 2, h * 0.42f), maxOf(w, h) * 0.75f))
            val rise = -0.16f * u * easeInOut(seg(t, 2.75f, 3.25f))
            val cx = w / 2f
            val cy = h * 0.44f + rise
            val markScale = 0.2f * u
            fun mp(x: Float, y: Float) = Offset(cx + x * markScale, cy + y * markScale)

            // ── Fase 2: marco con forma del ícono y doble borde ──
            val fr = seg(t, 0.50f, 1.10f)
            if (fr > 0f) {
                val s = easeOutBack(fr)
                val side = 0.62f * u * s
                val a = clamp01(fr * 1.6f)
                val tl = Offset(cx - side / 2, cy - side / 2)
                val corner = CornerRadius(side * 0.22f)
                for ((wid, al) in listOf(0.040f to 0.08f, 0.022f to 0.16f, 0.010f to 0.35f)) {
                    drawRoundRect(C_BLUE.copy(alpha = al * a), tl, Size(side, side), corner, style = Stroke(wid * u))
                }
                drawRoundRect(Brush.linearGradient(listOf(C_CYAN, C_LAV, C_CYAN), tl, tl + Offset(side, side)), tl, Size(side, side), corner,
                    alpha = a, style = Stroke(0.006f * u))
                val inset = 0.03f * u * s
                drawRoundRect(C_LAV.copy(alpha = 0.7f * a), tl + Offset(inset, inset), Size(side - 2 * inset, side - 2 * inset),
                    CornerRadius((side - 2 * inset) * 0.2f), style = Stroke(0.003f * u))
                // brillo interior suave
                drawRoundRect(Brush.radialGradient(listOf(C_BLUE.copy(alpha = 0.16f * a), Color.Transparent), Offset(cx, cy), side * 0.7f),
                    tl, Size(side, side), corner)
            }

            // ── Fase 4: la marca se vuelve sólida con resplandor ──
            val solid = easeOut(seg(t, 1.95f, 2.35f))
            if (solid > 0f) {
                translate(cx, cy) {
                    scale(markScale, markScale, Offset.Zero) {
                        for ((wid, al) in listOf(0.22f to 0.06f, 0.12f to 0.12f, 0.06f to 0.22f)) {
                            drawPath(model.markPath, C_CYAN.copy(alpha = al * solid), style = Stroke(wid, cap = StrokeCap.Round))
                        }
                        drawPath(model.markPath, Brush.linearGradient(listOf(C_LAV, C_CYAN, C_BLUE), Offset(-0.8f, -0.8f), Offset(0.8f, 0.8f)), alpha = solid)
                        drawPath(model.markPath, Color.White.copy(alpha = 0.55f * solid), style = Stroke(0.018f))
                        drawPath(model.starPath, C_STAR.copy(alpha = solid))
                        val wave = Path()
                        for (k in 0..60) { val p = wavePoint(k, 61); if (k == 0) wave.moveTo(p.x, p.y) else wave.lineTo(p.x, p.y) }
                        drawPath(wave, C_CYAN.copy(alpha = 0.25f * solid), style = Stroke(0.12f, cap = StrokeCap.Round))
                        drawPath(wave, C_CYAN.copy(alpha = solid), style = Stroke(0.04f, cap = StrokeCap.Round))
                    }
                }
            }

            // ── Fases 1, 3 y 4: puntos (esfera → marca → resonancia) ──
            val appear = easeOut(seg(t, 0.0f, 0.5f))
            val grow = easeOut(seg(t, 0.5f, 1.1f))
            val dotFade = 1f - seg(t, 2.05f, 2.4f)
            if (appear > 0f && dotFade > 0f) {
                val sphereR = (0.045f + 0.075f * grow) * u * appear
                val spin = t * 1.4f
                model.dots.forEachIndexed { i, d ->
                    val sx0 = d.sx * cos(spin) + d.sz * sin(spin)
                    val sz0 = -d.sx * sin(spin) + d.sz * cos(spin)
                    val sphere = Offset(cx + sx0 * sphereR, cy + d.sy * sphereR)
                    val f = easeInOut(clamp01((seg(t, 1.10f, 1.80f) - d.delay) / 0.7f))
                    val target = mp(d.tx, d.ty)
                    var pos = Offset(sphere.x + (target.x - sphere.x) * f, sphere.y + (target.y - sphere.y) * f)
                    // resonancia: onda que recorre la marca
                    val res = seg(t, 1.80f, 2.25f)
                    if (res > 0f && res < 1f) {
                        val dist = hypot(d.tx, d.ty)
                        val amp = 0.022f * u * sin(res * PI.toFloat())
                        val o = amp * sin(res * 26f - dist * 9f)
                        val nx = if (dist > 0.001f) d.tx / dist else 0f
                        val ny = if (dist > 0.001f) d.ty / dist else 0f
                        pos = Offset(pos.x + nx * o, pos.y + ny * o)
                    }
                    val tw = 0.55f + 0.45f * sin(t * 9f + d.phase)
                    val depth = if (f < 0.5f) (0.55f + 0.45f * (sz0 + 1f) / 2f) else 1f
                    val col = if (i % 3 == 0) C_LAV else if (i % 3 == 1) C_CYAN else Color.White
                    glowDot(pos, 0.0042f * u * d.size, col, appear * tw * depth * dotFade)
                }
            }

            // ── Fase 5: estallido ──
            val b = seg(t, 2.25f, 2.75f)
            if (b > 0f && b < 1f) {
                val c0 = Offset(cx, cy)
                // rayos de luz
                val rayA = sin(b * PI.toFloat()) * 0.55f
                for (k in 0 until 12) {
                    val ang = k / 12f * 2f * PI.toFloat() + 0.2f
                    val len = u * (0.25f + 0.55f * easeOut(b)) * (0.7f + 0.3f * hash(k, 11))
                    drawLine(Brush.linearGradient(listOf(C_CYAN.copy(alpha = rayA), Color.Transparent), c0,
                        Offset(cx + cos(ang) * len, cy + sin(ang) * len)), c0, Offset(cx + cos(ang) * len, cy + sin(ang) * len),
                        strokeWidth = 0.006f * u, cap = StrokeCap.Round)
                }
                // anillos que se expanden
                for (k in 0 until 3) {
                    val rb = seg(b, k * 0.12f, 0.75f + k * 0.08f)
                    if (rb > 0f && rb < 1f) drawCircle((if (k == 1) C_LAV else C_CYAN).copy(alpha = (1f - rb) * 0.7f), u * (0.12f + 0.75f * easeOut(rb)),
                        c0, style = Stroke(0.006f * u * (1f - rb) + 0.001f * u))
                }
                // estrella grande
                val sb = sin(clamp01(b * 1.6f) * PI.toFloat())
                sparkle(c0, u * 0.42f * sb, Color.White, sb, b * 25f)
                sparkle(c0, u * 0.22f * sb, C_STAR, sb, 45f + b * 25f)
                // chispas disparadas
                model.sparks.forEachIndexed { i, s ->
                    val lb = clamp01(b / s.life)
                    if (lb < 1f) {
                        val dist = u * s.speed * 0.6f * easeOut(lb)
                        val p = Offset(cx + cos(s.ang) * dist, cy + sin(s.ang) * dist)
                        glowDot(p, 0.004f * u * s.size, if (i % 2 == 0) C_CYAN else C_STAR, 1f - lb)
                    }
                }
            }
            // destellos parpadeando alrededor (del estallido en adelante)
            val tws = seg(t, 2.3f, 2.6f) * (1f - seg(t, 3.2f, 3.45f))
            if (tws > 0f) model.twinkles.forEachIndexed { i, p ->
                val blink = clamp01(sin(t * 7f + i * 1.7f) * 1.4f)
                val c = Offset(cx + p.x * u * 0.55f, cy + p.y * u * 0.5f)
                if (hypot(p.x, p.y) > 0.45f) sparkle(c, u * 0.018f * (0.6f + hash(i, 12)), if (i % 2 == 0) Color.White else C_CYAN, tws * blink)
            }

            // ── Fase 6: nombre con temblor de distorsión en capas y brillo ──
            val ta = seg(t, 2.85f, 3.05f)
            if (ta > 0f) {
                val style = TextStyle(fontFamily = Serif, fontWeight = FontWeight.SemiBold, fontSize = (0.105f * u / density).sp, letterSpacing = (0.004f * u / density).sp)
                val layout = measurer.measure("Shorekeeper", style)
                val tx = cx - layout.size.width / 2f
                val ty = h * 0.44f + 0.30f * u - 0.16f * u * easeInOut(seg(t, 2.75f, 3.25f)) + 0.06f * u
                val glitch = 1f - seg(t, 2.9f, 3.2f)
                val frame = (t * 30f).toInt()
                if (glitch > 0f) {
                    val j1 = (hash(frame, 13) - 0.5f) * 0.05f * u * glitch
                    val j2 = (hash(frame, 14) - 0.5f) * 0.05f * u * glitch
                    drawText(layout, color = Color(0xFF59E1FF), topLeft = Offset(tx + j1, ty), alpha = 0.7f * ta * glitch)
                    drawText(layout, color = Color(0xFFB07CFF), topLeft = Offset(tx + j2, ty + j1 * 0.2f), alpha = 0.7f * ta * glitch)
                }
                val shake = (hash(frame, 15) - 0.5f) * 0.012f * u * glitch
                drawText(layout, color = C_TEXT, topLeft = Offset(tx + shake, ty), alpha = ta)
                // brillo que recorre el nombre de lado a lado
                val sh = seg(t, 3.12f, 3.42f)
                if (sh > 0f && sh < 1f) {
                    val bw = layout.size.width.toFloat()
                    val x0 = tx - bw * 0.3f + bw * 1.6f * sh
                    drawText(layout, brush = Brush.linearGradient(listOf(Color.Transparent, Color.White, Color.Transparent),
                        Offset(x0 - bw * 0.18f, ty), Offset(x0 + bw * 0.18f, ty + layout.size.height)), topLeft = Offset(tx, ty), alpha = 0.95f)
                }
            }
        }
    }
}
