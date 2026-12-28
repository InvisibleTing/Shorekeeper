package io.github.invisibleting.shorekeeper

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/*
 * El vuelo: cada frase es una constelación. La mariposa vuela a la palabra que dice la voz, la palabra
 * crece con luz y luego queda pequeña junto a su estrella, unida a la anterior por un hilo.
 * La idea viene de la letra en constelaciones de AETHER (GPL-3.0); el dibujo y el código son propios.
 */

/** Una palabra y su lugar en el cielo. [from] = dónde empieza en el párrafo; [at] = cuándo se dijo (-1 = todavía no). */
private class Star(val text: String, val from: Int, val x: Float, val y: Float) { var at = -1f; var over = -1f }
private class Figure(val stars: List<Star>, val cx: Float, val cy: Float) { var start = 0f }

private fun ease(x: Float): Float { val k = x.coerceIn(0f, 1f); return if (k < 0.5f) 4 * k * k * k else { val q = -2 * k + 2; 1 - q * q * q / 2 } }
private fun fade(x: Float) = if (x <= 0f) 0f else 1f - exp(-8f * x)
private fun pop(x: Float) = if (x <= 0f) 0f else 1f - exp(-6.5f * x) * (cos(7f * x) + 0.9f * sin(7f * x))

private val CJK = Regex("[\\u3040-\\u30ff\\u3400-\\u9fff\\uac00-\\ud7af]")

/** Lleva la cuenta de todo: constelaciones, cámara y mariposa. Unidades: 540 = ancho de la pantalla. */
private class FlightState {
    val figures = ArrayList<Figure>()
    var time = 0f
    var camX = 0f; var camY = 0f
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
    var phase = 0f; var dir = 1f; var pitch = -0.1f
    val trail = ArrayDeque<Offset>()
    private var fromX = 0f; private var fromY = 0f; private var target: Star? = null; private var leftAt = -9f
    private var unitKey = 0L; private var unitAt = 0f; private var unitFirst = 0
    private var heading = 0f; private var endX = 0f; private var endY = 0f
    var current = -1
    /** Lo rápido que habla la voz: con ella aceleran el vuelo, la cámara y el cambio de palabra. */
    var pace = 1f
    private var gap = 0.4f

    /** Divide la frase en palabras (en chino, japonés o coreano sin espacios, de dos en dos letras) y las reparte en figuras de hasta 8. */
    private fun chart(text: String, base: Int, seed: Int) {
        val words = ArrayList<Pair<String, Int>>()
        for (m in Regex("\\S+").findAll(text)) {
            if (m.value.length > 3 && CJK.containsMatchIn(m.value)) m.value.chunked(2).forEachIndexed { i, s -> words += s to base + m.range.first + i * 2 }
            else words += m.value to base + m.range.first
        }
        if (words.isEmpty()) return
        val parts = (words.size + 7) / 8; val per = (words.size + parts - 1) / parts
        val r = java.util.Random(seed * 7919L + 17)
        words.chunked(per).forEach { ws ->
            if (figures.isNotEmpty()) {
                heading = (heading + (r.nextFloat() - 0.5f) * 2f).coerceIn(-1f, 1f)
                endX += cos(heading) * 520f; endY += sin(heading) * 420f
            }
            val n = ws.size; val spread = min(400f, n * 84f); var y = 0f
            figures += Figure(ws.mapIndexed { j, (w, at) ->
                val x = if (n == 1) 0f else -spread / 2 + spread * j / (n - 1) + (r.nextFloat() - 0.5f) * 20f
                y = (y + (r.nextFloat() - 0.5f) * 150f).coerceIn(-130f, 130f)
                Star(w, at, endX + x, endY + y)
            }, endX, endY)
        }
    }

    fun step(dt: Float) {
        time += dt; pace = Prefs.ttsRate.coerceIn(1f, 2.5f)
        val u = Speech.current; val p = u?.let { Speech.paras.getOrNull(it.para) }
        if (u != null && p != null && u.end <= p.length && !Speech.loading) {
            val key = Speech.chapter * 1_000_000L + Speech.idx
            if (key != unitKey || figures.isEmpty()) {
                unitKey = key; unitAt = time
                // Se guardan solo las últimas figuras, que todavía se ven al fondo.
                while (figures.size > 6) { figures.removeAt(0); if (current >= 0) current-- }
                figures.lastOrNull()?.stars?.forEach { if (it.at < 0f) it.at = time; if (it.over < 0f) it.over = time }
                val first = figures.size
                chart(p.substring(u.start, u.end), u.start, Speech.idx * 31 + Speech.chapter)
                unitFirst = first
                if (current < 0 && figures.isNotEmpty()) {
                    current = 0; val s = figures[0].stars[0]; x = s.x - 70f; y = s.y - 40f; fromX = x; fromY = y; camX = figures[0].cx; camY = figures[0].cy
                }
            }
            // ¿Qué palabra se está diciendo? La voz lo avisa; si no (algunas voces del teléfono), se calcula por la velocidad.
            var spoken = Speech.wordStart
            if (spoken < 0 && Speech.playing && Speech.engineInUse == "system" && time - unitAt > 1.2f) spoken = u.start + ((time - unitAt - 0.5f) * 14.5f * Prefs.ttsRate).toInt().coerceAtMost(u.end - 1)
            if (spoken >= u.start) {
                var hit: Star? = null
                for (fi in unitFirst until figures.size) for (s in figures[fi].stars) if (s.from <= spoken) {
                    if (s.at < 0f) { s.at = time; if (fi != current) { figures[fi].start = time; current = fi } }
                    hit?.let { if (it.over < 0f) it.over = time }
                    hit = s
                }
                val h = hit
                if (h != null && h !== target) { if (target != null) gap += ((time - leftAt).coerceIn(0.08f, 0.8f) - gap) * 0.35f
                    target = h; fromX = x; fromY = y; leftAt = time }
            }
        }
        // La mariposa: sale hacia la palabra en curva y se queda aleteando sobre ella.
        val goal = target; val px = x; val py = y
        if (goal != null) {
            val k = ease((time - leftAt) / (gap * 0.65f).coerceIn(0.10f, 0.28f)); val far = min(1f, hypot(goal.x - fromX, goal.y - fromY) / 90f)
            x = fromX + (goal.x - fromX) * k; y = fromY + (goal.y - fromY) * k - 40f * sin(PI.toFloat() * k) * far
        }
        if (dt > 0f) { val a = 1f - exp(-dt * 18f); vx += ((x - px) / dt - vx) * a; vy += ((y - py) / dt - vy) * a }
        if (vx > 60f) dir = 1f else if (vx < -60f) dir = -1f
        pitch += ((vy / 900f).coerceIn(-0.45f, 0.45f) - 0.10f - pitch) * (1f - exp(-dt * 10f))
        val moving = min(1f, hypot(vx, vy) / 260f)
        phase += dt * (if (Speech.playing) 5.5f + 14f * moving else 2.4f)
        trail.addFirst(Offset(x, y)); while (trail.size > 40) trail.removeLast()
        figures.getOrNull(current)?.let { val a = 1f - exp(-dt * 3.4f * pace); camX += (it.cx - camX) * a; camY += (it.cy - camY) * a }
    }
}

/** Pantalla completa: la mariposa vuela por las palabras mientras la voz lee. Un toque muestra los controles. */
@Composable
fun FlightScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val st = remember { FlightState() }
    var frame by remember { mutableLongStateOf(0L) }
    var controls by remember { mutableStateOf(false) }
    var used by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) withFrameNanos { val dt = ((it - last) / 1e9f).coerceIn(0f, 0.1f); last = it; st.step(dt); frame = it }
    }
    LaunchedEffect(controls, Speech.playing, used) { if (controls && Speech.playing) { delay(5000); controls = false } }
    val measurer = rememberTextMeasurer(0)
    // Deslizar hacia abajo vuelve al reproductor.
    val close by rememberUpdatedState(onClose)
    val tap by rememberUpdatedState { controls = !controls }
    Box(Modifier.fillMaxSize().semantics { onClick(L("Mostrar los controles", "Show controls")) { controls = !controls; true } }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(); var end = down.position
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                end = c.position; if (!c.pressed) break
            }
            val d = end - down.position
            if (d.y > 80.dp.toPx() && d.y > abs(d.x)) close() else if (d.getDistance() < viewConfiguration.touchSlop * 1.5f) tap()
        }
    }) {
        ArtBackground(0f, night = true)
        Box(Modifier.fillMaxSize().background(Color(4, 8, 34).copy(alpha = 0.70f)))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val k = constraints.maxWidth.coerceAtMost((constraints.maxHeight * 0.7f).toInt()) / 540f
            val big = remember(k) { HashMap<String, TextLayoutResult>() }; val small = remember(k) { HashMap<String, TextLayoutResult>() }
            val bigStyle = remember(k) { with(density) { TextStyle(fontFamily = Garamond, fontWeight = FontWeight.Medium, fontSize = (46f * k).toSp(), color = Color.White, shadow = Shadow(Color(120, 200, 255), Offset.Zero, 26f * k)) } }
            val smallStyle = remember(k) { with(density) { TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = (13f * k).toSp(), color = Color(0xFFB9D6F6)) } }
            Canvas(Modifier.fillMaxSize()) {
                frame   // un dibujo por cuadro
                drawFlight(st, k, measurer, big, small, bigStyle, smallStyle)
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 14.dp, start = 40.dp, end = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(38.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.35f)))
            Gap(14)
            Text(Speech.novelTitle.uppercase(), style = SkType.Strap, color = Color(205, 226, 255).copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(Speech.chapterName, Modifier.padding(top = 4.dp), fontFamily = Garamond, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontSize = 14.sp, color = Color(205, 226, 255).copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            if (Speech.loading || Speech.status.isNotBlank()) { Gap(8); Text(if (Speech.loading) L("Preparando el capítulo…", "Preparing chapter…") else Speech.status, color = Color(0xFF9FDCFF), fontSize = 12.sp, textAlign = TextAlign.Center) }
        }
        AnimatedVisibility(!controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Text(L("toca para ver los controles", "tap for controls").uppercase(), Modifier.navigationBarsPadding().padding(horizontal = 32.dp, vertical = 22.dp),
                style = SkType.Strap.copy(fontSize = 9.sp), color = Color(205, 226, 255).copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        StarControls(st, controls, { used++ }) { frame }
    }
}

private val STAR_X = floatArrayOf(0.139f, 0.306f, 0.5f, 0.694f, 0.861f)
private val STAR_Y = floatArrayOf(0.075f, 0.022f, 0.065f, 0.018f, 0.075f)   // en fracciones del ancho

/** Los controles del vuelo: estrellas unidas por un hilo, y un anillo que muestra el avance del capítulo. */
@Composable
private fun BoxScope.StarControls(st: FlightState, open: Boolean, onUse: () -> Unit, frame: () -> Long) {
    val show by animateFloatAsState(if (open) 1f else 0f, tween(if (open) 700 else 260, easing = LinearEasing), label = "controles")
    if (!open && show == 0f) return
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(330.dp).graphicsLayer { alpha = min(1f, show * 2.5f) }
        .background(Brush.verticalGradient(listOf(Color(3, 6, 24).copy(alpha = 0f), Color(3, 6, 24).copy(alpha = 0.86f)))))
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val w = minOf(maxWidth, 460.dp); val top = 46.dp; val ring = w * 0.088f
        Box(Modifier.width(w).height(w * 0.075f + top + 84.dp).graphicsLayer { alpha = min(1f, show * 2f) }) {
            Canvas(Modifier.fillMaxSize()) {
                frame(); val t = st.time; val u = size.width
                fun at(i: Int) = Offset(u * STAR_X[i], u * STAR_Y[i] + top.toPx())
                val rr = ring.toPx(); val c = at(2); val glow = Color(150, 212, 255)
                // el hilo sale del centro hacia los lados
                val far = ease(show * 1.25f)
                for ((from, to, turn) in listOf(Triple(2, 1, 0), Triple(1, 0, 1), Triple(2, 3, 0), Triple(3, 4, 1))) {
                    val q = (far * 2f - turn).coerceIn(0f, 1f); if (q <= 0f) continue
                    val a = at(from); val b = at(to); val d = (b - a) / (b - a).getDistance()
                    val s0 = a + d * (if (from == 2) rr else 19.dp.toPx()); val s1 = b - d * 19.dp.toPx(); val e = s0 + (s1 - s0) * q
                    drawLine(glow.copy(alpha = 0.10f), s0, e, 6.dp.toPx(), StrokeCap.Round); drawLine(glow.copy(alpha = 0.60f), s0, e, 1.1.dp.toPx(), StrokeCap.Round)
                }
                for (i in intArrayOf(0, 1, 3, 4)) {
                    val o = at(i); val seen = ease((far * 2f - (if (i == 0 || i == 4) 1.4f else 0.5f)) * 1.8f)
                    drawCircle(Brush.radialGradient(listOf(Color(70, 130, 240).copy(alpha = 0.34f * seen), Color(70, 130, 240).copy(alpha = 0f)), o, 30.dp.toPx()), 30.dp.toPx(), o)
                    sparkle(o + Offset(17.dp.toPx(), -17.dp.toPx()), (4.2f + 0.6f * sin(t * 2.2f + i * 1.7f)).dp.toPx() * maxOf(seen, 0.05f), Color(225, 243, 255), seen * (0.65f + 0.25f * sin(t * 2.2f + i * 1.7f)))
                }
                // el anillo: cuánto va del capítulo
                val part = if (Speech.units.size > 1) (Speech.idx / (Speech.units.size - 1f)).coerceIn(0f, 1f) else 0f
                drawCircle(Brush.radialGradient(listOf(Color(90, 160, 255).copy(alpha = 0.40f), Color(90, 160, 255).copy(alpha = 0f)), c, rr * 1.9f), rr * 1.9f, c)
                drawCircle(Color(10, 20, 68).copy(alpha = 0.82f), rr, c)
                drawCircle(Color(180, 214, 255).copy(alpha = 0.30f), rr, c, style = Stroke(1.4.dp.toPx()))
                val box = Offset(c.x - rr, c.y - rr); val sz = Size(rr * 2, rr * 2); val sweep = 360f * part * far
                drawArc(glow.copy(alpha = 0.22f), -90f, sweep, false, box, sz, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
                drawArc(Color(176, 226, 255), -90f, sweep, false, box, sz, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
                val an = (sweep - 90f) * PI.toFloat() / 180f
                artFlying(Offset(c.x + cos(an) * rr, c.y + sin(an) * rr), rr * 0.36f, 0.42f + 0.7f * sin(st.phase), if (part < 0.5f) 1f else -1f, -0.1f, 1f, true)
            }
            @Composable fun key(i: Int, icon: Int, label: String, size: Dp, tap: () -> Unit) =
                IconButton(onClick = { onUse(); tap() }, enabled = open, modifier = Modifier.offset(w * STAR_X[i] - 28.dp, w * STAR_Y[i] + top - 28.dp).size(56.dp)) { Icon(painterResource(icon), label, tint = Color(0xFFEAF5FF), modifier = Modifier.size(size)) }
            key(0, R.drawable.ic_n_prev, L("Capítulo anterior", "Previous chapter"), 23.dp) { Speech.chapterSkip(-1) }
            key(1, R.drawable.ic_n_rew, L("Frase anterior", "Previous sentence"), 25.dp) { Speech.skip(-1) }
            key(2, if (Speech.playing) R.drawable.ic_n_pause else R.drawable.ic_n_play, L("Reproducir o pausar", "Play or pause"), 34.dp) { Speech.toggle() }
            key(3, R.drawable.ic_n_ff, L("Frase siguiente", "Next sentence"), 25.dp) { Speech.skip(1) }
            key(4, R.drawable.ic_n_next, L("Capítulo siguiente", "Next chapter"), 23.dp) { Speech.chapterSkip(1) }
            if (Speech.units.isNotEmpty()) Text("${Speech.idx + 1} / ${Speech.units.size}", Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), fontFamily = Garamond, fontWeight = FontWeight.Medium, fontSize = 17.sp, color = Color(205, 226, 255).copy(alpha = 0.85f))
        }
    }
}

private fun DrawScope.drawFlight(st: FlightState, k: Float, measurer: TextMeasurer, big: HashMap<String, TextLayoutResult>, small: HashMap<String, TextLayoutResult>, bigStyle: TextStyle, smallStyle: TextStyle) {
    val t = st.time; val ox = size.width / 2 - st.camX * k; val oy = size.height * 0.48f - st.camY * k
    val line = Color(150, 212, 255)
    fun at(s: Star) = Offset(ox + s.x * k, oy + s.y * k)
    val cur = st.current
    for (fi in maxOf(0, cur - 3)..cur) {
        val f = st.figures.getOrNull(fi) ?: continue
        val live = fi == cur
        val al = if (live) 1f else (0.30f / (cur - fi) + (if (fi == cur - 1) 0.7f * (1f - fade((t - st.figures[cur].start) * 0.5f)) else 0f)).coerceAtMost(1f)
        val shown = f.stars.filter { it.at >= 0f }
        for (j in 1 until shown.size) {
            val a = at(shown[j - 1]); val b = at(shown[j]); val e = a + (b - a) * fade((t - shown[j].at) * 1.1f)
            drawLine(line.copy(alpha = 0.08f * al), a, e, 6f * k, StrokeCap.Round); drawLine(line.copy(alpha = 0.55f * al), a, e, 1.2f * k, StrokeCap.Round)
        }
        for (s in shown) {
            val c = at(s); val over = if (s.over >= 0f) t - s.over else -1f; val gone = if (live) fade(over * 2.2f * st.pace) else 1f
            sparkle(c, 3.6f * k, Color(200, 232, 255), 0.75f * al * gone)
            if (live && gone < 0.99f) {
                val lay = big.getOrPut(s.text) { measurer.measure(s.text, bigStyle, maxLines = 1, softWrap = false) }
                val fit = min(1f, (size.width - 28f * k) / lay.size.width)
                val z = fit * (0.74f + 0.26f * pop((t - s.at) * st.pace)) * (1f - 0.4f * gone); val hw = lay.size.width * z / 2
                val x = c.x.coerceIn(14f * k + hw, maxOf(14f * k + hw, size.width - 14f * k - hw)); val y = c.y - 84f * k
                withTransform({ translate(x - hw, y - lay.firstBaseline * z); scale(z, z, Offset.Zero) }) {
                    val seen = (fade((t - s.at) * 2f * st.pace) * (1f - gone)).coerceIn(0f, 1f)   // el resplandor se apaga junto con la palabra
                    drawText(lay, alpha = seen, shadow = Shadow(Color(120, 200, 255).copy(alpha = seen * seen), Offset.Zero, 26f * k))
                }
            }
            if (gone > 0.01f) {
                val lay = small.getOrPut(s.text) { measurer.measure(s.text, smallStyle, maxLines = 1, softWrap = false) }
                // baja mientras la mariposa está encima, para que no la tape
                val mid = s.x + 7f + lay.size.width / (2f * k); val dx = (abs(mid - st.x) - lay.size.width / (2f * k)).coerceAtLeast(0f); val dy = abs(s.y - st.y)
                val near = ease(1f - (dx - 48f) / 40f) * ease(1f - (dy - 45f) / 45f)
                drawText(lay, topLeft = Offset(c.x + 7f * k, c.y + (5f + 58f * near) * k), alpha = (al * gone * 0.92f).coerceIn(0f, 1f))
            }
        }
    }
    if (big.size > 400) big.clear(); if (small.size > 400) small.clear()
    if (cur < 0) return
    // estela de chispas
    st.trail.forEachIndexed { i, q -> if (i > 0 && i % 2 == 0) sparkle(Offset(ox + q.x * k + sin(i * 5f + t) * 4f * k, oy + q.y * k + i * 0.6f * k), 1.8f * k * (1f - i / 44f), Color(170, 224, 255), 0.65f * (1f - i / 40f)) }
    val c = Offset(ox + st.x * k, oy + st.y * k)
    drawCircle(Brush.radialGradient(listOf(Color(110, 190, 255).copy(alpha = 0.34f), Color(110, 190, 255).copy(alpha = 0f)), c, 95f * k), 95f * k, c)
    artFlying(Offset(c.x - 6f * k * st.dir, c.y + (2f - 5f * sin(st.phase - 0.6f)) * k), 40f * k, 0.42f + 0.92f * sin(st.phase), st.dir, st.pitch, 1f, true)
}
