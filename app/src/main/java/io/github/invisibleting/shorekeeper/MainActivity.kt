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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Teclas de volumen hacia el lector (si está activado en Ajustes). */
object VolumeKeys {
    val events = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    @Volatile var readerOpen = false
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // La animación solo sale al abrir desde el ícono (no al girar la pantalla ni al volver de una notificación).
        val fromLauncher = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true
        val shared = sharedLink(intent)
        setContent {
            AppTheme { Root(showSplash = fromLauncher && Prefs.splash, sharedUrl = shared) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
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
fun ArtBackground() {
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(bg)) {
        if (Prefs.artBackground) {
            val a = Prefs.artStrength * (if (isDark()) 1f else 0.55f)
            Image(painterResource(R.drawable.fondo), null, Modifier.fillMaxSize().alpha(a), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg.copy(alpha = 0.15f), bg.copy(alpha = 0.55f), bg.copy(alpha = 0.9f)))))
        }
    }
}

@Composable
fun Root(showSplash: Boolean, sharedUrl: String?) {
    var splash by rememberSaveable { mutableStateOf(showSplash) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var updating by remember { mutableStateOf(-1f) }
    var updateError by remember { mutableStateOf("") }
    var versionNotes by remember { mutableStateOf("") }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(Unit) {
        Translator.provider = if (Prefs.translator == "edge") "edge" else "google"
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

    Box(Modifier.fillMaxSize()) {
        if (!splash) {
            if (!Prefs.guideSeen) Guide { Prefs.setGuideSeen(true) } else Main()
        }
        if (splash) SplashScreen { splash = false }
    }

    if (!splash && update != null) {
        val u = update!!
        AlertDialog(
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
    if (!splash && versionNotes.isNotBlank()) {
        AlertDialog(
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
    AnimatedContent(targetState = Nav.top, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "nav") { s ->
        when (s) {
            is Screen.Home -> Home()
            is Screen.Source -> SourceScreen(s.id, s.query)
            is Screen.GlobalSearch -> GlobalSearchScreen(s.query)
            is Screen.Novel -> NovelScreen(s.sourceId, s.path, s.title, s.cover)
            is Screen.Reader -> ReaderScreen(s.key, s.index)
            is Screen.Player -> PlayerScreen(s.key)
            is Screen.PluginsManager -> PluginsScreen()
            is Screen.RulesManager -> RulesScreen()
            is Screen.LinkSites -> LinkSitesScreen()
            is Screen.Settings -> SettingsPage(s.page)
        }
    }
}

@Composable
fun Home() {
    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                    val items = listOf(
                        Triple(L("Biblioteca", "Library"), 0, R.drawable.ic_book),
                        Triple(L("Explorar", "Browse"), 1, R.drawable.ic_globe),
                        Triple(L("Actividad", "Activity"), 2, 0),
                        Triple(L("Ajustes", "Settings"), 3, -1),
                    )
                    for ((label, i, icon) in items) {
                        NavigationBarItem(
                            selected = Nav.tab == i, onClick = { Nav.tab = i }, label = { Text(label) },
                            icon = {
                                when (icon) {
                                    0 -> Icon(Icons.Default.Notifications, label)
                                    -1 -> Icon(Icons.Default.Settings, label)
                                    else -> Icon(painterResource(icon), label)
                                }
                            },
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (Nav.tab) {
                    0 -> LibraryScreen()
                    1 -> ExploreScreen()
                    2 -> ActivityScreen()
                    else -> SettingsHome()
                }
            }
        }
    }
}

