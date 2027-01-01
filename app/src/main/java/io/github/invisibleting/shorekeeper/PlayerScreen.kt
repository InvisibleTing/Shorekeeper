package io.github.invisibleting.shorekeeper

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val SOFT = Color(205, 226, 255)
private val ACCENT = Color(0xFF9FDCFF)

/**
 * Pantalla de escuchar: portada grande y un arco con los controles. El botón de las comillas (o tocar la
 * portada) abre el vuelo de la mariposa. Siempre va en tonos de noche, para que el arte se vea detrás.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(key: String) {
    val n = Library.novels[key]
    var sheet by remember { mutableStateOf(false) }
    var flight by rememberSaveable { mutableStateOf(false) }
    val here = Speech.active && Speech.novelKey == key

    Crossfade(flight && here, animationSpec = tween(450), label = "vuelo") { flying ->
        if (flying) FlightScreen { flight = false }
        else Box(Modifier.fillMaxSize()) {
            ArtBackground(0f, night = true)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(5, 10, 40).copy(alpha = 0.30f), 0.5f to Color(5, 9, 38).copy(alpha = 0.58f), 0.72f to Color(4, 7, 30).copy(alpha = 0.93f), 1f to Color(3, 5, 24).copy(alpha = 0.98f))))
            CompositionLocalProvider(LocalContentColor provides Color(0xFFEAF3FF)) {
                Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(56.dp)) {
                        IconButton(onClick = { Nav.back() }, modifier = Modifier.align(Alignment.CenterStart)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L("Atrás", "Back")) }
                        Text(L("ESCUCHANDO", "LISTENING"), Modifier.align(Alignment.Center), style = SkType.Strap, color = SOFT)
                        if (n != null) TextButton(onClick = { Nav.go(Screen.Reader(key, if (here) Speech.chapter else n.lastChapter.coerceAtLeast(0))) }, modifier = Modifier.align(Alignment.CenterEnd)) {
                            Text(L("Ver texto", "Show text"), color = ACCENT)
                        }
                    }
                    if (n == null) { ErrorBox(L("La novela ya no está", "Novel no longer exists")); return@Column }
                    @Composable fun Art(mod: Modifier) = BoxWithConstraints(mod.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        val w: Dp = minOf(maxWidth * 0.60f, maxHeight * 0.7f, 340.dp)
                        Cover(n.cover, n.title, Modifier.width(w).shadow(34.dp, RoundedCornerShape(22.dp), ambientColor = Color(0xFF3C8CFF), spotColor = Color(0xFF3C8CFF))
                            .border(1.dp, Color(190, 225, 255).copy(alpha = 0.35f), RoundedCornerShape(22.dp)).clickable(enabled = here) { flight = true }, corner = 22)
                    }
                    @Composable fun Controls() {
                    Text(n.title, Modifier.padding(horizontal = 22.dp), fontFamily = Script, fontSize = if (n.title.length > 26) 28.sp else 36.sp, lineHeight = 40.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val chapter = if (here) Speech.chapterName else if (n.lastChapter >= 0) L("Continúa en: ", "Continues at: ") + (Library.chapters(key).getOrNull(n.lastChapter)?.name ?: "") else L("Escúchala desde el principio", "Listen from the start")
                    Text(chapter, Modifier.padding(horizontal = 26.dp, vertical = 4.dp), fontFamily = Garamond, fontStyle = FontStyle.Italic, fontSize = 16.sp, color = SOFT.copy(alpha = 0.9f), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                        when {
                            here && Speech.loading -> LinearProgressIndicator(Modifier.width(160.dp), color = ACCENT, trackColor = SOFT.copy(alpha = 0.2f))
                            here && Speech.status.isNotBlank() -> Text(Speech.status, Modifier.padding(horizontal = 24.dp), color = ACCENT, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Speech.sleepAt > 0 -> Text("⏲ " + L("se detiene en ", "stops in ") + fmtTime(Speech.sleepAt - System.currentTimeMillis()), color = ACCENT, fontSize = 12.sp)
                        }
                    }
                    Dial(here, onPlay = { if (here) Speech.toggle() else Speech.play(n, n.lastChapter.coerceAtLeast(0), null, n.lastPos, Prefs.autoTranslate) },
                        onWords = { flight = true }, onVoice = { sheet = true })
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        // Con el teléfono acostado (o en tableta), la portada va a un lado.
                        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Art(Modifier.weight(0.8f).fillMaxSize())
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Controls() }
                        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) { Art(Modifier.weight(1f).fillMaxWidth()); Controls() }
                    }
                }
            }
        }
    }
    if (sheet) ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = { sheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { VoiceSettings() }
}

private const val A0 = -0.90f      // extremos del arco, en medias vueltas
private const val A1 = -0.10f

/** El arco: avance del capítulo (se arrastra para saltar de frase), controles y tiempo restante. */
@Composable
private fun Dial(here: Boolean, onPlay: () -> Unit, onWords: () -> Unit, onVoice: () -> Unit) {
    val total = Speech.units.size
    val ready = here && total > 0
    var drag by remember { mutableFloatStateOf(-1f) }
    val now = if (!ready) 0f else Speech.idx / (total - 1).coerceAtLeast(1).toFloat()
    val shown = if (drag >= 0f) drag else now
    val count by rememberUpdatedState(total)
    val can by rememberUpdatedState(ready)
    // Aleteo de la mariposa del arco, solo mientras lee.
    val beat = produceState(0.5f, here && Speech.playing) {
        if (here && Speech.playing) { val s = withFrameNanos { it }; var last = 0f; while (true) withFrameNanos { val t = (it - s) / 1e9f; if (t - last > 0.031f) { last = t; value = 0.45f + 0.8f * sin(t * 8f) } } }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
        val w = minOf(maxWidth, 460.dp, (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.78f).dp)
        Box(Modifier.width(w).height(w * 0.69f)) {
            Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                val cx = size.width / 2f; val cy = size.width * 0.63f; val r = size.width * 0.485f
                fun frac(p: Offset) = ((atan2(p.y - cy, p.x - cx) / PI.toFloat() - A0) / (A1 - A0)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val d = hypot(down.position.x - cx, down.position.y - cy)
                    // Solo la franja de las marcas.
                    if (!can || down.position.y > cy || d > r * 1.02f || d < r * 0.72f) return@awaitEachGesture
                    down.consume(); drag = frac(down.position)
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) { Speech.seek((drag * (count - 1)).roundToInt()); break }
                        c.consume(); drag = frac(c.position)
                    }
                    drag = -1f
                }
            }) {
                val u = size.width; val c = Offset(u / 2, u * 0.63f); val r1 = u * 0.611f; val r2 = u * 0.485f
                val band = Path().apply {
                    arcTo(Rect(c, r1), A0 * 180f, (A1 - A0) * 180f, true); arcTo(Rect(c, r2), A1 * 180f, (A0 - A1) * 180f, false); close()
                }
                drawPath(band, Brush.verticalGradient(listOf(Color(70, 130, 240).copy(alpha = 0.34f), Color(30, 60, 160).copy(alpha = 0.08f)), startY = c.y - r1, endY = c.y))
                drawPath(band, Color(170, 210, 255).copy(alpha = 0.28f), style = Stroke(1.1f * density))
                for (i in 0..60) {
                    val q = i / 60f; val a = (A0 + (A1 - A0) * q) * PI.toFloat(); val on = ready && q <= shown + 0.001f; val len = u * (if (i % 5 == 0) 0.037f else 0.020f); val out = r2 - u * 0.022f
                    drawLine(if (on) Color(140, 214, 255) else Color(150, 180, 230).copy(alpha = 0.32f), Offset(c.x + cos(a) * out, c.y + sin(a) * out), Offset(c.x + cos(a) * (out - len), c.y + sin(a) * (out - len)), (if (on) 2f else 1.2f) * density)
                }
                if (ready) { val a = (A0 + (A1 - A0) * shown) * PI.toFloat(); val rr = r2 - u * 0.098f; artFlying(Offset(c.x + cos(a) * rr, c.y + sin(a) * rr), u * 0.036f, beat.value, 1f, (a + PI.toFloat() / 2) * 0.55f, 1f, true) }
            }
            // Pone algo centrado en un punto del arco (en fracciones del ancho).
            @Composable fun spot(x: Float, y: Float, s: Dp, content: @Composable () -> Unit) = Box(Modifier.offset(w * x - s / 2, w * y - s / 2).size(s), contentAlignment = Alignment.Center) { content() }
            @Composable fun onArc(a: Float, s: Dp, content: @Composable () -> Unit) = spot(0.5f + cos(a * PI.toFloat()) * 0.548f, 0.63f + sin(a * PI.toFloat()) * 0.548f, s, content)
            onArc(-0.785f, 60.dp) {
                TextButton(onClick = {
                    val steps = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f)
                    Prefs.setTtsRate(steps.firstOrNull { it > Prefs.ttsRate + 0.01f } ?: steps.first()); Speech.settingsChanged()
                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(fmtSpeed(Prefs.ttsRate), color = SOFT, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1) }
            }
            onArc(-0.64f, 48.dp) { IconButton(onClick = onWords, enabled = here) { Icon(painterResource(R.drawable.ic_fly), L("Ver las palabras volar", "Watch the words fly"), tint = Color.White.copy(alpha = if (here) 1f else 0.4f), modifier = Modifier.size(28.dp)) } }
            onArc(-0.5f, 74.dp) {
                Box(Modifier.size(70.dp).shadow(22.dp, CircleShape, ambientColor = Color(0xFF6EB4FF), spotColor = Color(0xFF6EB4FF)).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFFD6EAFF), Color(0xFF8DB4F6)))).clickable(onClick = onPlay), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (here && Speech.playing) R.drawable.ic_n_pause else R.drawable.ic_n_play), L("Reproducir o pausar", "Play or pause"), tint = Color(0xFF0B1440), modifier = Modifier.size(36.dp))
                }
            }
            onArc(-0.36f, 48.dp) { IconButton(onClick = onVoice) { Icon(painterResource(R.drawable.ic_n_timer), L("Voz y temporizador", "Voice and timer"), tint = if (Speech.sleepAt > 0 || Speech.sleepEndChapter) ACCENT else SOFT) } }
            onArc(-0.215f, 48.dp) { IconButton(onClick = { Speech.stop() }, enabled = here) { Icon(painterResource(R.drawable.ic_n_stop), L("Detener", "Stop"), tint = SOFT.copy(alpha = if (here) 1f else 0.35f)) } }
            // Frase y tiempo restante
            Column(Modifier.offset(y = w * 0.375f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val i = if (drag >= 0f) (drag * (total - 1)).roundToInt() else Speech.idx.coerceAtMost((total - 1).coerceAtLeast(0))
                Text(if (ready) "${i + 1} / $total" else "—", fontFamily = Garamond, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 30.sp)
                val left = if (ready) Speech.units.drop(Speech.idx).sumOf { it.end - it.start } else 0
                Text(if (ready) "≈ " + fmtTime((left / (14.5f * Prefs.ttsRate)).toLong() * 1000) + L(" restante", " left") else L("Toca para escuchar", "Tap to listen"), color = SOFT.copy(alpha = 0.75f), fontSize = 11.sp)
            }
            @Composable fun round(x: Float, icon: Int, label: String, tap: () -> Unit) = spot(x, 0.435f, 54.dp) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(80, 130, 230).copy(alpha = 0.24f)).border(1.dp, Color(170, 210, 255).copy(alpha = 0.4f), CircleShape).clickable(enabled = here, onClick = tap), contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), label, tint = Color(0xFFE8F2FF).copy(alpha = if (here) 1f else 0.4f), modifier = Modifier.size(24.dp))
                }
            }
            round(0.285f, R.drawable.ic_n_rew, L("Frase anterior", "Previous sentence")) { Speech.skip(-1) }
            round(0.715f, R.drawable.ic_n_ff, L("Frase siguiente", "Next sentence")) { Speech.skip(1) }
            Row(Modifier.offset(y = w * 0.555f).fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { Speech.chapterSkip(-1) }, enabled = here) { Icon(painterResource(R.drawable.ic_n_prev), L("Capítulo anterior", "Previous chapter"), tint = SOFT.copy(alpha = if (here) 0.9f else 0.35f)) }
                Text(L("CAPÍTULO", "CHAPTER"), Modifier.padding(horizontal = 6.dp), style = SkType.Strap.copy(fontSize = 9.sp), color = SOFT.copy(alpha = 0.7f))
                IconButton(onClick = { Speech.chapterSkip(1) }, enabled = here) { Icon(painterResource(R.drawable.ic_n_next), L("Capítulo siguiente", "Next chapter"), tint = SOFT.copy(alpha = if (here) 0.9f else 0.35f)) }
            }
        }
    }
}
