package io.github.invisibleting.shorekeeper

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.IconButton
import io.github.invisibleting.shorekeeper.glass.backdrop.drawBackdrop
import io.github.invisibleting.shorekeeper.glass.backdrop.effects.blur
import io.github.invisibleting.shorekeeper.glass.backdrop.effects.lens
import io.github.invisibleting.shorekeeper.glass.backdrop.effects.vibrancy
import io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.layerBackdrop
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Teclas de volumen hacia el lector (si está activado en Ajustes). */
object VolumeKeys {
    val events = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    @Volatile var readerOpen = false
}

class MainActivity : ComponentActivity() {
    private var opened = false      // ya se mostró la app en esta ventana
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Algunos teléfonos (Xiaomi, POCO…) dejan las apps nuevas a 60 cuadros aunque la pantalla llegue a 120: se pide la más rápida.
        try {
            @Suppress("DEPRECATION") val d = windowManager.defaultDisplay; val m = d.mode
            d.supportedModes.filter { it.physicalWidth == m.physicalWidth && it.physicalHeight == m.physicalHeight }.maxByOrNull { it.refreshRate }
                ?.let { b -> window.attributes = window.attributes.apply { preferredDisplayModeId = b.modeId } }
        } catch (e: Exception) { ErrorLog.note("Pantalla", e.message ?: "") }
        // La animación solo sale al abrir desde el ícono (no al girar la pantalla ni al volver de una notificación).
        val fromLauncher = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true
        val shared = if (savedInstanceState == null) sharedLink(intent) else null
        if (savedInstanceState == null && intent?.getBooleanExtra("openPlayer", false) == true && Speech.active && Nav.top !is Screen.Player)
            Nav.go(Screen.Player(Speech.novelKey))
        if (savedInstanceState == null && (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) openReader(intent)
        setContent {
            AppTheme { WarmLight { GlassScope {
                // Bloqueada, no se dibuja nada de la app (tampoco ventanas abiertas). Al abrirla sigue donde estaba.
                if (AppLock.locked) LockScreen() else {
                    val first = remember { !opened }
                    androidx.compose.runtime.SideEffect { opened = true }
                    Root(showSplash = first && fromLauncher && Prefs.splash, sharedUrl = if (first) shared else null)
                }
            } } }
        }
    }

    /** Al salir de la app se escribe ya lo pendiente (progreso de lectura, biblioteca). */
    override fun onStart() { super.onStart(); Live.back(); AppLock.back(this); AppLock.shade(this); AutoBackup.check(applicationContext) }
    override fun onStop() {
        super.onStop()
        Live.left(); AppLock.left()
        Work.scope.launch { Library.flushNow() }
    }

    /** Botón «Leer» del widget. */
    private fun openReader(i: Intent?) {
        val n = Library.novels[i?.getStringExtra("openReader") ?: return] ?: return
        val top = Nav.top
        if (top is Screen.Reader && top.key == n.key) return
        if (Library.chapters(n.key).isEmpty()) Nav.openNovel(n.sourceId, n.path, n.title, n.cover)
        else Nav.go(Screen.Reader(n.key, n.lastChapter.coerceAtLeast(0)))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openReader(intent)
        if (intent.getBooleanExtra("openPlayer", false) && Speech.active && Nav.top !is Screen.Player) Nav.go(Screen.Player(Speech.novelKey))
        sharedLink(intent)?.let { url -> val (src, path) = Sources.forUrl(url); Nav.openNovel(src.id, path) }
    }

    private fun sharedLink(i: Intent?): String? {
        if (i == null) return null
        val text = when (i.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        } ?: return null
        return Regex("https?://\\S+").find(text)?.value
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (Prefs.volumeKeys && VolumeKeys.readerOpen &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            if (event.action == KeyEvent.ACTION_DOWN) VolumeKeys.events.tryEmit(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/** Fondo con el arte de la app, tenue, detrás de las pantallas principales. */
@Composable
fun ArtBackground(progress: Float = 1f, night: Boolean = isDark(), veil: Float = 1f) {
    val bg = MaterialTheme.colorScheme.background
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val slot = LocalGlass.current
    if (slot != null) androidx.compose.runtime.SideEffect { slot.active = true }
    Box(Modifier.fillMaxSize()) {
      // Lo que va aquí es lo que el cristal líquido difumina y deforma. Siempre es la imagen quieta: así no se recalcula en cada cuadro.
      Box(Modifier.fillMaxSize()
          .then(if (slot != null) Modifier.layerBackdrop(slot.layer) else Modifier)
          .background(bg)) {
        if (Prefs.artBackground) ArtImage(progress, bg, dens.density, moving = false, night, veil)
      }
      // Encima, la misma imagen en movimiento.
      if (Prefs.artBackground && Live.move) Box(Modifier.fillMaxSize()) { ArtImage(progress, bg, dens.density, moving = true, night, veil) }
      // Las mariposas van fuera de lo grabado: así el cristal no se recalcula en cada cuadro.
      if (Prefs.artBackground) {
          TiltListener()
          LiveLayer(isDark())
      }
    }
}

/** La imagen con su intensidad y el degradado que ayuda a leer. */
@Composable
private fun ArtImage(progress: Float, bg: androidx.compose.ui.graphics.Color, density: Float, moving: Boolean, night: Boolean, veil: Float) {
    val p = progress.coerceIn(0f, 1f)
    val base = Prefs.artStrength * (if (isDark()) 1f else 0.8f)
    // Arriba de la Biblioteca el fondo se ve casi completo; al bajar se atenúa hasta la intensidad elegida.
    val a = (1f - p) * 1f + p * base
    // La imagen no cambia de tamaño ni de lugar entre pestañas: solo se atenúa. Se mueve un poco al inclinar.
    val video = Live.video && !ArtVideo.failed
    val m = Modifier.fillMaxSize().graphicsLayer {
        alpha = a
        // El video no se agranda ni se inclina: se cortaría la mano.
        if (video) return@graphicsLayer
        scaleX = 1.08f; scaleY = 1.08f
        val tilt = 12f * density
        // La copia quieta que lee el cristal no se inclina si encima va la animada: así el cristal no se recalcula al mover el teléfono.
        if (moving || !Live.move) { translationX = -Live.tx * tilt; translationY = Live.ty * tilt }
    }
    // Con la intensidad casi en cero no se ve: tampoco se calcula.
    if (moving && a < 0.02f) Box(Modifier.fillMaxSize().background(bg)) else {
        val on = Modifier.fillMaxSize().background(bg).then(m)
        if (video) androidx.compose.runtime.key(Live.fondo.id) { if (moving) VideoArt(on) else VideoStill(on) } else if (moving) LivingArt(on) else StillArt(on)
    }
    // Un fondo claro conserva sus colores. En Inicio se ve tal cual; donde hay letras sueltas encima se baja la luz con
    // negro neutro (sin teñir) para que se lean.
    if (night && Live.fondo.bright) {
        val v = veil.coerceIn(0f, 1f)
        fun k(home: Float, rest: Float) = androidx.compose.ui.graphics.Color(0xFF08080B).copy(alpha = home + (rest - home) * v)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to k(0f, 0.60f), 0.5f to k(0f, 0.54f), 1f to k(0.30f, 0.66f))))
        return
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to bg.copy(alpha = 0.10f * p),
        0.5f to bg.copy(alpha = 0.10f + 0.25f * p),
        1f to bg.copy(alpha = 0.55f + 0.15f * p),
    )))
}

@Composable
fun Root(showSplash: Boolean, sharedUrl: String?) {
    var splash by rememberSaveable { mutableStateOf(showSplash) }
    var near by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ArtPace.covered = false } }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var updating by remember { mutableStateOf(-1f) }
    var updateError by remember { mutableStateOf("") }
    var versionNotes by remember { mutableStateOf("") }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(Unit) {
        Jobs.unfinished().count { it.state == "stopped" }.let { k ->
            if (k > 0) toast(ctx, if (k == 1) L("Quedó una tarea sin terminar: continúala en Actividad", "One task is unfinished: continue it in Activity")
                else L("Quedaron $k tareas sin terminar: continúalas en Actividad", "$k tasks are unfinished: continue them in Activity"))
        }
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.hasPermission(ctx)) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        sharedUrl?.let { val (src, path) = Sources.forUrl(it); Nav.openNovel(src.id, path) }
        // Informe de novedades tras actualizar.
        val cur = Updater.currentName(ctx)
        if (Prefs.lastVersionSeen.isNotEmpty() && Prefs.lastVersionSeen != cur) {
            versionNotes = withContext(Dispatchers.IO) { Updater.notesFor(ctx, cur) }.ifBlank { L("Versión $cur instalada.", "Version $cur installed.") }
        }
        Prefs.setLastVersionSeen(cur)
        if (Prefs.autoUpdate) {
            try { update = withContext(Dispatchers.IO) { Updater.check(ctx) } } catch (e: Exception) { ErrorLog.note("Actualización", e.message ?: "") }
        }
        if (Prefs.checkNewOnOpen && !Work.busy()) Downloads.checkNew()
    }
    // También al volver a la app: si se quedó abierta en segundo plano, el aviso de versión nueva no salía nunca.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        var last = System.currentTimeMillis()
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            val now = System.currentTimeMillis()
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START && Prefs.autoUpdate && update == null && updating < 0f && now - last > 20 * 60_000L) {
                last = now
                scope.launch { try { update = withContext(Dispatchers.IO) { Updater.check(ctx) } } catch (x: Exception) { ErrorLog.note("Actualización", x.message ?: "") } }
            }
        }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }

    Box(Modifier.fillMaxSize()) {
        if (!splash || near) {
            if (!Prefs.guideSeen) Guide { Prefs.setGuideSeen(true) } else Main()
        }
        if (splash) SplashScreen(onNear = { ArtPace.covered = true; near = true }) { splash = false; ArtPace.covered = false }
    }

    if (!splash && update != null) {
        val u = update!!
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { if (updating < 0f) update = null },
            title = { Text(L("Nueva versión ${u.version}", "New version ${u.version}")) },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    if (updating >= 0f) { LinearProgressIndicator(progress = { updating }, modifier = Modifier.fillMaxWidth()); Gap() }
                    if (updateError.isNotBlank()) { Text(updateError, color = MaterialTheme.colorScheme.error); Gap() }
                    SimpleMarkdown(u.notes.ifBlank { L("Mejoras y correcciones.", "Improvements and fixes.") })
                }
            },
            confirmButton = {
                Button(enabled = updating < 0f, onClick = {
                    updating = 0f; updateError = ""
                    scope.launch {
                        try {
                            val f = withContext(Dispatchers.IO) { Updater.download(ctx, u) { p -> updating = p } }
                            updating = -1f
                            if (!Updater.install(ctx, f)) updateError = L("Permite instalar apps desde Shorekeeper y vuelve a tocar «Actualizar».",
                                "Allow installing apps from Shorekeeper, then tap \"Update\" again.")
                        } catch (e: Exception) {
                            updating = -1f; updateError = e.message ?: "error"; ErrorLog.record("Actualizar", e)
                        }
                    }
                }) { Text(L("Actualizar", "Update")) }
            },
            dismissButton = { TextButton(enabled = updating < 0f, onClick = { update = null }) { Text(L("Después", "Later")) } },
        )
    }
    ManualTranslate.job?.let { if (!splash) ManualTranslateDialog(it) }
    LaunchedEffect(splash) { if (!splash) { android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        val tx = listOf("喬桑把手機放在桌上，看見窗外的雨越下越大。","「你真的決定要成為御獸師嗎？」母親輕聲問道。","她點了點頭，心裡卻有一點緊張。","那隻小小的火牙狗從箱子裡探出頭來，好奇地看著四周。","老師說過，第一次契約需要非常安靜的地方。","學校的鐘聲響起，同學們紛紛走進教室。","他沒有回答，只是慢慢地打開了那封信。","晚飯之後，他們沿著河邊散步，談起小時候的事情。","比賽明天早上九點開始，所有人都必須準時到場。","火焰照亮了整個房間，牆上的影子不停地晃動。")
        kotlinx.coroutines.withContext(Dispatchers.IO) { java.io.File(ctx.filesDir, "prueba.docx").outputStream().use { o ->
            DocxBuilder.build(o, "神寵供應商", "作者", "一個女孩和她的寵物的故事。", null, (1..10).map { c -> Chapter("第${c}章 新的開始", (0..19).map { tx[(it * c + c) % 10] }) }, "") } }
        ManualTranslate.pending = ManualJob("x", "epub", "Prueba (para traducir).docx", 10); Nav.go(Screen.Browser(ManualTranslate.googleDocsUrl())) } }
    if (!splash && versionNotes.isNotBlank()) {
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { versionNotes = "" },
            title = { Text(L("Novedades de esta versión", "What's new")) },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { SimpleMarkdown(versionNotes) } },
            confirmButton = { TextButton(onClick = { versionNotes = "" }) { Text(L("Entendido", "Got it")) } },
        )
    }
}

@Composable
fun Main() {
    BackHandler(enabled = Nav.stack.size > 1 || Nav.tab != 0) {
        if (!Nav.back()) Nav.tab = 0
    }
    var lastDepth by remember { androidx.compose.runtime.mutableIntStateOf(Nav.stack.size) }
    // Cada entrada del historial tiene su memoria: así, al volver, la pantalla sigue donde estaba.
    val entry = Nav.stack.size to Nav.top
    val alive = Nav.stack.mapIndexed { i, s -> "${i + 1}|$s" }.toSet()
    LaunchedEffect(alive) { delay(700); KeptScreens.prune(alive) }       // tras la animación de salida
    // Íconos de la barra de estado: claros sobre el cielo de Inicio y Biblioteca, y según el tema del lector.
    val view = androidx.compose.ui.platform.LocalView.current
    val lightBar = when (Nav.top) {
        is Screen.Home -> if (isDark()) Nav.tab == 0 && Prefs.artBackground && Live.fondo.bright && !Live.fondo.busy else !(Prefs.artBackground && Nav.tab <= 1 && (!Live.fondo.bright || Nav.tab == 0 && Live.fondo.busy))
        is Screen.Reader -> readTheme().bg.luminance() > 0.5f
        else -> !isDark()
    }
    val darkNow = isDark()
    LaunchedEffect(lightBar, darkNow, Prefs.palette) {
        (view.context as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = lightBar }
    }
    AnimatedContent(targetState = entry, transitionSpec = {
        val fwd = Nav.stack.size >= lastDepth
        val move = Fluid.spring<androidx.compose.ui.unit.IntOffset>(0.45f, 0.95f, androidx.compose.ui.unit.IntOffset(1, 1))
        if (fwd) (slideInHorizontally(move) { it / 3 } + fadeIn(tween(320))) togetherWith
            (slideOutHorizontally(move) { -it / 8 } + fadeOut(tween(260)))
        else (slideInHorizontally(move) { -it / 8 } + fadeIn(tween(320))) togetherWith
            (slideOutHorizontally(move) { it / 3 } + fadeOut(tween(260)))
    }, label = "nav") { (depth, s) ->
      androidx.compose.runtime.CompositionLocalProvider(LocalKept provides KeptScreens.of("$depth|$s")) {
      GlassScope {
        when (s) {
            is Screen.Home -> Home()
            is Screen.Source -> SourceScreen(s.id, s.query)
            is Screen.GlobalSearch -> GlobalSearchScreen(s.query)
            is Screen.Novel -> NovelScreen(s.sourceId, s.path, s.title, s.cover, s.collect)
            is Screen.Reader -> ReaderScreen(s.key, s.index)
            is Screen.Player -> PlayerScreen(s.key)
            is Screen.PluginsManager -> PluginsScreen()
            is Screen.RulesManager -> RulesScreen()
            is Screen.LinkSites -> SitesScreen()
            is Screen.SourceList -> SourceListScreen()
            is Screen.Browser -> BrowserScreen(s.url)
            is Screen.Settings -> SettingsPage(s.page)
        }
      }
      }
    }
    androidx.compose.runtime.SideEffect { lastDepth = Nav.stack.size }
}

@Composable
fun Home() {
    val pager = rememberPagerState(initialPage = Nav.tab) { 5 }
    // La barra y el deslizador siempre van de acuerdo.
    // El deslizador solo decide la pestaña cuando lo movió el dedo. Antes también lo hacía al cortarse la animación
    // del toque anterior: volvía a poner la pestaña vieja y el toque nuevo se perdía.
    val byHand = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    LaunchedEffect(Nav.tab) {
        if (pager.currentPage != Nav.tab || pager.currentPageOffsetFraction != 0f) {
            byHand.set(false)
            // Termina al llegar a medio píxel. Antes seguía «moviéndose» sin que se viera un par de segundos,
            // y el primer toque en la pantalla solo servía para frenarla.
            pager.animateScrollToPage(Nav.tab, animationSpec = Fluid.spring(0.36f, 0.95f, 1f))
        }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.isScrollInProgress }.collect { ArtPace.scrolling = it } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ArtPace.scrolling = false } }
    val hctx = LocalContext.current
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction.Start) byHand.set(true) }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress to pager.settledPage }.collect { (going, page) -> if (!going && byHand.get()) { byHand.set(false); Nav.tab = page } }
    }
    LaunchedEffect(pager) {
        var first = true
        snapshotFlow { pager.currentPage }.collect { if (!first) Haptics.tick(hctx); first = false }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { Nav.pagerPos = it } }

    Box(Modifier.fillMaxSize()) {
        // Fuera de la Biblioteca el fondo se atenúa poco a poco según se desliza.
        // En Inicio la imagen se ve completa; en las demás pestañas se atenúa suavemente.
        // La barra flotante difumina el fondo y, encima, el contenido (portadas y texto que pasan por debajo).
        // Las mariposas no se graban: si se grabaran, la barra se recalcularía en cada cuadro sin parar.
        val artGlass = LocalGlass.current
        val pageGlass = io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.rememberLayerBackdrop()
        val barGlass = if (artGlass != null) io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.rememberCombinedBackdrop(artGlass.layer, pageGlass) else pageGlass
        val pageSlot = remember(barGlass) { GlassSlot(pageGlass, barGlass).also { it.active = true } }
        HomeArt()
      Box(Modifier.fillMaxSize().layerBackdrop(pageGlass)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { page ->
            Box(Modifier.fillMaxSize().then(StopBringIntoView).graphicsLayer {
                val d = kotlin.math.abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                alpha = 1f - 0.45f * d
                val sc = 1f - 0.06f * d
                scaleX = sc; scaleY = sc
            }) {
                when (page) {
                    0 -> StartScreen()
                    1 -> LibraryScreen()
                    else -> Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(bottom = if (Speech.active) 160.dp else 92.dp)) {
                        when (page) { 2 -> ExploreScreen(); 3 -> ActivityScreen(); else -> SettingsHome() }
                    }
                }
            }
        }
      }
        androidx.compose.runtime.CompositionLocalProvider(LocalGlass provides pageSlot) {
            Column(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
                MiniPlayer()
                HomeNav()
            }
        }
    }
}

// Cada una lee la posición por su cuenta: así, al deslizar, se recalculan solo ellas y no todas las pantallas.
@Composable
private fun HomeArt() { val p = Nav.pagerPos.coerceIn(0f, 1f); ArtBackground(p, veil = p) }
@Composable
private fun HomeNav() { FloatingNav(Nav.pagerPos.coerceIn(0f, 4f)) { Nav.tab = it } }

/**
 * Barra de pestañas flotante de cristal. El resaltado es una lente (idea de AETHER) que sigue al
 * deslizador y que también se puede arrastrar con el dedo; al soltarla cae en la pestaña más cercana.
 */
@Composable
fun FloatingNav(pos: Float, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val items = listOf(
        L("Inicio", "Home") to 0, L("Biblioteca", "Library") to 1, L("Explorar", "Browse") to 2,
        L("Actividad", "Activity") to 3, L("Ajustes", "Settings") to 4,
    )
    val ctx = LocalContext.current
    val navPress = rememberPress()
    val pill = RoundedCornerShape(34.dp)
    var drag by remember { mutableStateOf<Float?>(null) }
    val lift by androidx.compose.animation.core.animateFloatAsState(if (drag != null) 1f else 0f, Fluid.bouncy(), label = "lente")
    BoxWithConstraints(modifier.navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)
        .fillMaxWidth().height(66.dp).pressSwell(navPress).glass(34, frost = 18).pressRipple(navPress)) {
        val cell = maxWidth / 5
        val cellPx = with(androidx.compose.ui.platform.LocalDensity.current) { cell.toPx() }
        val at = (drag ?: pos).coerceIn(0f, 4f)
        val dragMod = Modifier.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { o: androidx.compose.ui.geometry.Offset -> drag = (o.x / cellPx - 0.5f).coerceIn(0f, 4f) },
                onDragEnd = { drag?.let { onSelect(kotlin.math.round(it).toInt()) }; drag = null },
                onDragCancel = { drag = null },
            ) { _, dx: Float ->
                val before = drag ?: return@detectHorizontalDragGestures
                val now = (before + dx / cellPx).coerceIn(0f, 4f)
                if (kotlin.math.round(now) != kotlin.math.round(before)) Haptics.tick(ctx)
                drag = now
            }
        }
        // La lente
        Box(Modifier.offset(x = cell * at).width(cell).fillMaxHeight().padding(5.dp)
            .graphicsLayer { val sc = 1f + 0.12f * lift; scaleX = sc; scaleY = sc }
            .lensKey(pill))
        Row(Modifier.fillMaxSize().then(dragMod)) {
            for ((label, i) in items) {
                val near = (1f - kotlin.math.abs(at - i)).coerceIn(0f, 1f)
                val tint = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.onPrimaryContainer, near)
                Column(Modifier.weight(1f).fillMaxHeight().clip(pill).clickable { onSelect(i) },
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val ic = Modifier.size(22.dp).graphicsLayer { val s = 1f + 0.12f * near; scaleX = s; scaleY = s }
                    when (i) {
                        0 -> Icon(Icons.Default.Home, label, ic, tint = tint)
                        1 -> Icon(painterResource(R.drawable.ic_book), label, ic, tint = tint)
                        2 -> Icon(painterResource(R.drawable.ic_globe), label, ic, tint = tint)
                        3 -> Icon(Icons.Default.Notifications, label, ic, tint = tint)
                        else -> Icon(Icons.Default.Settings, label, ic, tint = tint)
                    }
                    Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(9.5f, androidx.compose.ui.unit.TextUnitType.Sp)), color = tint, maxLines = 1)
                }
            }
        }
    }
}

/** Lente clara (como la de la barra de AETHER): casi sin difuminar, con refracción fuerte en el borde. */
@Composable
fun Modifier.lensKey(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val slot = LocalGlass.current
    val fill = MaterialTheme.colorScheme.primaryContainer
    if (slot == null || !slot.active || !Live.liquid || android.os.Build.VERSION.SDK_INT < 33)
        return this.clip(shape).background(fill.copy(alpha = 0.9f))
    val d = androidx.compose.ui.platform.LocalDensity.current
    val scale = 0.33f
    val band = with(d) { 16.dp.toPx() } * scale
    val amount = with(d) { 22.dp.toPx() } * scale
    val blurPx = with(d) { 2.dp.toPx() } * scale
    return this.then(remember(slot, shape, fill, d) { Modifier.drawBackdrop(slot.backdrop, shape = { shape }, effects = {
        vibrancy(); blur(blurPx)
        lens(kotlin.math.min(band, kotlin.math.min(size.width, size.height) / 2f), amount, depthEffect = true, chromaticAberration = true)
    }, onDrawSurface = { drawRect(fill.copy(alpha = 0.55f)) }, backdropScale = scale) })
}

/** Mini reproductor flotante (idea de AETHER): aparece mientras hay un audiolibro activo. */
@Composable
fun MiniPlayer(modifier: Modifier = Modifier) {
    if (!Speech.active) return
    val n = Library.novels[Speech.novelKey]
    val ps = rememberPress()
    Row(modifier.padding(horizontal = 18.dp).fillMaxWidth().height(60.dp).pressSwell(ps).glass(30, frost = 18).pressRipple(ps)
        .clickable { Nav.go(Screen.Player(Speech.novelKey)) }.padding(start = 8.dp, end = 6.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp))) { Cover(n?.cover, Speech.novelTitle, Modifier.fillMaxSize(), corner = 22) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(Speech.novelTitle.uppercase(), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(if (Speech.loading) L("Preparando voz…", "Preparing voice…") else Speech.chapterName, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Garamond),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        IconButton(onClick = { Speech.toggle() }) {
            Icon(painterResource(if (Speech.playing) R.drawable.ic_n_pause else R.drawable.ic_n_play), L("Reproducir o pausar", "Play or pause"))
        }
        IconButton(onClick = { Speech.chapterSkip(1) }) { Icon(painterResource(R.drawable.ic_n_next), L("Capítulo siguiente", "Next chapter")) }
    }
}



/** Al escribir en un buscador, el sistema pide "mostrar el campo" y el deslizador de pestañas se movía. Esto lo frena en cada página. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val StopBringIntoView: Modifier = Modifier.bringIntoViewResponder(object : androidx.compose.foundation.relocation.BringIntoViewResponder {
    override fun calculateRectForParent(localRect: androidx.compose.ui.geometry.Rect) = androidx.compose.ui.geometry.Rect.Zero
    override suspend fun bringChildIntoView(localRect: () -> androidx.compose.ui.geometry.Rect?) {}
})
