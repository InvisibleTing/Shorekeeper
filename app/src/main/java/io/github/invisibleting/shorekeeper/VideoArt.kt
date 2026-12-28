package io.github.invisibleting.shorekeeper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * El fondo en video (res/raw/fondo_video: 1080×2340, 15,5 s, se repite sin corte). Un solo reproductor para toda la app:
 * al cambiar de pantalla pasa a la nueva y sigue por donde iba. Cada fondo (ver FONDOS) lleva también su primer cuadro como imagen.
 * La mano se corrigió con tools/prototipos/fondo/video.
 */
private const val VW = 1080f
private const val VH = 2340f

/** Llena la pantalla. Si sobra ancho se recorta por la izquierda: la mano está pegada al borde derecho. */
private fun place(w: Float, h: Float): FloatArray { val k = maxOf(w / VW, h / VH); return floatArrayOf(k, w - VW * k, (h - VH * k) * 0.4f) }

internal object ArtVideo {
    /** El teléfono no pudo con el video: se usa el fondo de antes hasta reabrir la app. */
    var failed by mutableStateOf(false); private set
    private var player: MediaPlayer? = null
    private var ready = false
    private var play = false
    private var at = 0
    private var src = 0          // el video que está puesto
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val screens = ArrayList<Pair<TextureView, Surface>>()       // la última es la que se ve
    private var last: Bitmap? = null
    private var still: Bitmap? = null

    private var stillId = 0
    @Synchronized fun poster(c: Context, id: Int): Bitmap? = still?.takeIf { stillId == id } ?: try {
        BitmapFactory.decodeResource(c.resources, id, BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.HARDWARE })
    } catch (e: Throwable) { ErrorLog.record("Fondo en video", e); null }.also { still = it; stillId = id }

    /** El cuadro que se ve ahora, para que la pantalla siguiente no empiece con otro. */
    fun snap(): Bitmap? { screens.lastOrNull()?.first?.let { v -> try { if (v.isAvailable) v.getBitmap(540, 1170)?.let { last = it } } catch (_: Throwable) { } }; return last }

    /** Cambió el fondo elegido: se cierra el video y se abre el otro desde el principio. */
    fun use(id: Int, c: Context) {
        if (src == id) return
        src = id; last = null; close(); at = 0
        wake(c)
    }

    fun attach(v: TextureView, st: SurfaceTexture) {
        val s = Surface(st); screens += v to s
        val p = player
        if (p == null) wake(v.context.applicationContext) else try { p.setSurface(s); if (ready && !play) p.seekTo(p.currentPosition) } catch (e: Exception) { fail(e) }
    }

    fun detach(v: TextureView) {
        val i = screens.indexOfFirst { it.first === v }; if (i < 0) return
        val top = i == screens.lastIndex
        val s = screens.removeAt(i).second
        if (top) try { player?.setSurface(screens.lastOrNull()?.second) } catch (_: Exception) { }
        s.release()
        // En el lector no hay fondo: si nadie lo pide enseguida, se cierra.
        if (screens.isEmpty()) main.postDelayed({ if (screens.isEmpty()) close() }, 1500)
    }

    private fun open(c: Context) {
        if (src == 0) return
        try {
            val p = MediaPlayer(); player = p; ready = false
            c.resources.openRawResourceFd(src).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            p.isLooping = true
            p.setSurface(screens.lastOrNull()?.second)
            p.setOnErrorListener { _, a, b -> fail(Exception("$a/$b")); true }
            p.setOnPreparedListener { if (player === p) { ready = true; if (at > 0) p.seekTo(at.toLong(), MediaPlayer.SEEK_CLOSEST); apply() } }
            p.prepareAsync()
        } catch (e: Exception) { fail(e) }
    }

    private fun fail(e: Exception) { ErrorLog.record("Fondo en video", e); close(); failed = true }

    fun close() { val p = player ?: return; player = null; try { if (ready) at = p.currentPosition } catch (_: Exception) { }; ready = false; try { p.release() } catch (_: Exception) { } }

    /** Al volver a la app, con una pantalla esperando, se abre de nuevo. */
    fun wake(c: Context) { if (player == null && screens.isNotEmpty() && !failed) open(c.applicationContext) }

    fun run(on: Boolean) { play = on; apply() }

    fun apply() {
        val p = player ?: return
        if (!ready) return
        try {
            if (play) {
                p.start()
                val v = (Prefs.artSpeed / 1.35f).coerceIn(0.35f, 2f)
                if (kotlin.math.abs(p.playbackParams.speed - v) > 0.01f) p.playbackParams = p.playbackParams.setSpeed(v)
            } else if (p.isPlaying) p.pause()
        } catch (e: Exception) { ErrorLog.note("Fondo en video", e.message ?: "") }
    }
}

/** El primer cuadro, quieto. Es también lo que difumina el cristal. */
@Composable
fun VideoStill(modifier: Modifier, over: Bitmap? = null) {
    val ctx = LocalContext.current
    val id = Live.art
    val poster by produceState<Bitmap?>(null, id) { value = withContext(Dispatchers.IO) { ArtVideo.poster(ctx, id) } }
    val img = over ?: poster ?: return
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG) }
    Canvas(modifier) {
        val f = place(size.width, size.height); val k = f[0] * VW / img.width
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save(); c.clipRect(0f, 0f, size.width, size.height); c.translate(f[1], f[2]); c.scale(k, k); c.drawBitmap(img, 0f, 0f, paint); c.restore()
        }
    }
}

@Composable
fun VideoArt(modifier: Modifier) {
    val ctx = LocalContext.current
    val src = Live.fondo.video
    remember(src) { ArtVideo.use(src, ctx); src }
    val before = remember { ArtVideo.snap() }
    var shown by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var awake by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        while (true) { saving = pm.isPowerSaveMode; delay(5000) }
    }
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START) { awake = true; ArtVideo.wake(ctx) }
            else if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) { awake = false; ArtVideo.close() }     // fuera de la app no gasta nada
        }
        life.addObserver(o); onDispose { life.removeObserver(o) }
    }
    val on = awake && !saving && !ArtPace.covered
    LaunchedEffect(on, Prefs.artSpeed) { ArtVideo.run(on) }
    Box(modifier) {
        if (!shown) VideoStill(Modifier.fillMaxSize(), before)
        AndroidView({ c ->
            TextureView(c).apply {
                isOpaque = false
                fun fit(w: Int, h: Int) { val f = place(w.toFloat(), h.toFloat()); setTransform(Matrix().apply { setScale(VW * f[0] / w, VH * f[0] / h); postTranslate(f[1], f[2]) }) }
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { fit(w, h); ArtVideo.attach(this@apply, s) }
                    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { fit(w, h) }
                    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { ArtVideo.detach(this@apply); return true }
                    override fun onSurfaceTextureUpdated(s: SurfaceTexture) { if (!shown) shown = true }
                }
            }
        }, Modifier.fillMaxSize())
    }
}
