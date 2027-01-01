package io.github.invisibleting.shorekeeper

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

/*
 * La entrada: el capullo cuelga de una rama en la orilla, se rompe, y la mariposa vuela hasta la mano de Shorekeeper.
 * Va en video (res/raw/entrada, 1080×2340, 7,5 s; se genera con tools/entrada) para que no se trabe en ningún teléfono.
 * El nombre, el sonido y el paso a la app se ponen aquí. El último cuadro sigue en el primero del fondo «Poza de luna».
 * Si el teléfono no puede con el video se usa la entrada anterior, dibujada (Splash.kt).
 */
private const val INTRO_END = 7.5f
private fun part(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun soft(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (2f - 2f * x).let { it * it * it } / 2f

@Composable
fun SplashScreen(onNear: () -> Unit = {}, onDone: () -> Unit) {
    var broken by remember { mutableStateOf(false) }
    if (broken) DrawnSplash(onNear, onDone) else VideoSplash(onNear, onDone) { ErrorLog.note("Entrada en video", it); broken = true }
}

/** Llena la pantalla igual que el fondo «Poza de luna», para que al terminar no se mueva nada. */
private fun fill(w: Float, h: Float): FloatArray { val k = maxOf(w / 1080f, h / 2340f); return floatArrayOf(k, (w - 1080f * k) * 0.5f, (h - 2340f * k) * 0.4f) }

@Composable
private fun VideoSplash(onNear: () -> Unit, onDone: () -> Unit, onFail: (String) -> Unit) {
    val ctx = LocalContext.current
    val near by rememberUpdatedState(onNear); val done by rememberUpdatedState(onDone); val fail by rememberUpdatedState(onFail)
    var time by remember { mutableFloatStateOf(0f) }
    var over by remember { mutableStateOf(false) }          // para no terminar dos veces
    fun finish() { if (!over) { over = true; done() } }
    val sound = remember { IntroSound(ctx.applicationContext).apply { prepare() } }
    val player = remember { MediaPlayer() }
    // El fondo que va detrás se deja listo desde ya: si no, el cruce del final pasaría por una pantalla oscura.
    LaunchedEffect(Unit) { if (Live.video) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ArtVideo.poster(ctx.applicationContext, Live.art) } }
    var going by remember { mutableStateOf(false) }
    val frame = remember { longArrayOf(0L, 0L) }          // cuándo llegó el último cuadro del video y cuántos van
    DisposableEffect(Unit) {
        var ok = true
        fun bad(why: String) { if (ok && !over) { ok = false; if (time > 0.3f) finish() else fail(why) } }
        try {
            ctx.resources.openRawResourceFd(R.raw.entrada).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            player.setOnErrorListener { _, a, b -> bad("$a/$b"); true }
            player.setOnCompletionListener { finish() }
            player.setOnPreparedListener { try { it.start(); going = true } catch (e: Exception) { bad(e.message ?: "start") } }
        } catch (e: Exception) { bad(e.message ?: "abrir") }
        onDispose { ok = false; going = false; sound.release(); try { player.release() } catch (_: Exception) { } }
    }
    // Si se sale de la app a mitad de la entrada, al volver ya no se repite.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) finish() }
        life.addObserver(o); onDispose { life.removeObserver(o) }
    }
    LaunchedEffect(going) {
        if (!going) { delay(5000); if (!going) finish(); return@LaunchedEffect }
        var told = false; frame[0] = android.os.SystemClock.uptimeMillis()
        while (!over) withFrameNanos {
            // Al terminar, el reproductor vuelve a marcar 0: el tiempo nunca retrocede, o la entrada reaparecería un instante.
            val t = maxOf(time, try { player.currentPosition / 1000f } catch (_: Exception) { INTRO_END })
            time = t; sound.at(t)
            if (!told && t >= 6.60f) { told = true; near() }          // la app se prepara debajo mientras se escribe el nombre
            // El teléfono no da abasto y el video se quedó quieto: se entra a la app en vez de esperar.
            val stuck = android.os.SystemClock.uptimeMillis() - frame[0] > (if (frame[1] < 12) 3500 else 1500)          // al arrancar puede tardar más
            if (stuck && !over) ErrorLog.note("Entrada en video", "Se detuvo en " + t + " s")
            if (t >= INTRO_END || stuck) finish()
        }
    }
    val measurer = rememberTextMeasurer()
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - part(time, 7.10f, INTRO_END) }.background(Color(0xFF04050F))
        .pointerInput(Unit) { detectTapGestures { finish() } }) {
        AndroidView({ c ->
            TextureView(c).apply {
                isOpaque = false
                fun fit(w: Int, h: Int) { val f = fill(w.toFloat(), h.toFloat()); setTransform(Matrix().apply { setScale(1080f * f[0] / w, 2340f * f[0] / h); postTranslate(f[1], f[2]) }) }
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var s0: Surface? = null
                    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                        fit(w, h); s0 = Surface(s)
                        try { player.setSurface(s0); player.prepareAsync() } catch (_: Exception) { }
                    }
                    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { fit(w, h) }
                    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { try { player.setSurface(null) } catch (_: Exception) { }; s0?.release(); s0 = null; return true }
                    override fun onSurfaceTextureUpdated(s: SurfaceTexture) { frame[0] = android.os.SystemClock.uptimeMillis(); frame[1]++ }
                }
            }
        }, Modifier.fillMaxSize())
        // El nombre, en letra caligráfica, se descubre de izquierda a derecha sobre el agua
        Canvas(Modifier.fillMaxSize()) {
            val name = part(time, 6.30f, 7.00f); if (name <= 0f) return@Canvas
            val f = fill(size.width, size.height); val u = minOf(1080f * f[0], size.width); val cx = size.width / 2f; val y = f[2] + 1810f * f[0]
            val ink = Color(6, 14, 52)
            scale(1f, 0.39f, Offset(cx, y - u * 0.01f)) {
                val r = u * 0.60f
                drawCircle(Brush.radialGradient(0f to ink.copy(alpha = 0.74f * name), 0.6f to ink.copy(alpha = 0.46f * name), 1f to Color.Transparent, center = Offset(cx, y - u * 0.01f), radius = r), r, Offset(cx, y - u * 0.01f))
            }
            val lay = measurer.measure("Shorekeeper", TextStyle(fontFamily = Script, fontSize = (u * 0.15f).toSp(), color = Color(0xFFF2F7FF), shadow = Shadow(Color(127, 212, 255).copy(alpha = 0.8f), Offset.Zero, 18f)))
            val left = cx - lay.size.width / 2f; val top = y - lay.firstBaseline
            clipRect(left - u * 0.03f, top - u * 0.1f, left - u * 0.03f + (lay.size.width + u * 0.06f) * soft(name), top + lay.size.height + u * 0.1f) { drawText(lay, topLeft = Offset(left, top)) }
            val sub = part(time, 6.70f, 7.05f)
            if (sub > 0f) {
                val sl = measurer.measure(L("LECTOR DE NOVELAS", "NOVEL READER"), TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = (u * 0.026f).toSp(), letterSpacing = (u * 0.008f).toSp(), color = Color(200, 218, 255).copy(alpha = sub)))
                drawText(sl, topLeft = Offset(cx - sl.size.width / 2f, y + u * 0.07f - sl.firstBaseline))
            }
        }
    }
}
