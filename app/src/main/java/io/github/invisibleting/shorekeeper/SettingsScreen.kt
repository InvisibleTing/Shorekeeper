package io.github.invisibleting.shorekeeper

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
private fun SettingsLink(title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SettingsHome() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(kept("aju-inicio") { androidx.compose.foundation.ScrollState(0) })) {
        PageTitle(L("Ajustes", "Settings"), Modifier.padding(start = 16.dp, top = 4.dp, bottom = 6.dp))
      SettingsSearch()
      if (SettingsIndex.query.isBlank()) {
      ProfileSummary()
      Gap(10)
      Column(Modifier.padding(horizontal = 10.dp).glass()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(L("Modo día / noche", "Day / night mode"), style = MaterialTheme.typography.titleMedium)
                Text(if (isDark()) L("Ahora: noche", "Now: night") else L("Ahora: día", "Now: day"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DayNightButton()
        }
        SettingsLink(L("Apariencia", "Appearance"), L("Tema, paletas, fondo y animación de entrada", "Theme, palettes, background and intro animation")) {
            Nav.go(Screen.Settings("apariencia")) }
        SettingsLink(L("Lectura", "Reading"), L("Letra, tamaño, tema del lector y voz", "Font, size, reader theme and voice")) { Nav.go(Screen.Settings("lector")) }
        SettingsLink(L("Lectura en voz alta", "Read aloud"), L("Voz Edge o del teléfono, temporizador y pausas", "Edge or phone voice, timer and pauses")) {
            Nav.go(Screen.Settings("voz")) }
        SettingsLink(L("Traducción", "Translation"), L("Idioma destino: ", "Target language: ") + langName(Prefs.targetLang)) { Nav.go(Screen.Settings("traduccion")) }
        SettingsLink(L("Biblioteca y descargas", "Library and downloads"), L("Categorías, novedades, espacio usado", "Categories, updates, storage")) {
            Nav.go(Screen.Settings("biblioteca")) }
        SettingsLink(L("Liberar espacio", "Free up space"), L("Borrar capítulos recopilados, traducciones y temporales", "Clear collected chapters, translations and temporary files")) {
            Nav.go(Screen.Settings("espacio")) }
        SettingsLink(L("Fuentes", "Sources"), L("Plugins, repositorios y reglas", "Plugins, repositories and rules")) { Nav.go(Screen.Settings("fuentes")) }
        SettingsLink(L("Acerca de", "About"), L("Versión, actualizaciones, informe de errores y créditos", "Version, updates, error report and credits")) {
            Nav.go(Screen.Settings("acerca")) }
      }
        Glass(Modifier.padding(10.dp)) {
            LockSettings()
            SwitchRow(L("Mostrar opciones avanzadas", "Show advanced options"), Prefs.advanced,
                L("Para usuarios que quieren ajustar todo", "For users who want to tweak everything")) { Prefs.setAdvanced(it) }
            Gap()
            OutlinedButton(onClick = { copyText(ctx, "informe", ErrorLog.report(ctx)) }, modifier = Modifier.fillMaxWidth()) {
                Text(L("Copiar informe de errores", "Copy error report"))
            }
            Gap(24)
        }
      }
    }
}

@Composable
fun SettingsPage(page: String) {
    val title = when (page) {
        "apariencia" -> L("Apariencia", "Appearance"); "lector" -> L("Lectura", "Reading"); "traduccion" -> L("Traducción", "Translation")
        "biblioteca" -> L("Biblioteca y descargas", "Library and downloads"); "fuentes" -> L("Fuentes", "Sources")
        "creditos" -> L("Créditos y licencias", "Credits and licenses"); "voz" -> L("Lectura en voz alta", "Read aloud")
        "perfil" -> L("Tu perfil de lector", "Your reader profile"); "espacio" -> L("Liberar espacio", "Free up space"); else -> L("Acerca de", "About")
    }
    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(title)
            Column(Modifier.fillMaxSize().verticalScroll(kept("pagina") { androidx.compose.foundation.ScrollState(0) }).padding(horizontal = 10.dp).padding(bottom = 32.dp).glass().padding(16.dp)) {
                when (page) {
                    "apariencia" -> Appearance()
                    "lector" -> ReaderSettings()
                    "voz" -> VoiceSettings()
                    "espacio" -> StorageSettings()
                    "traduccion" -> TranslationSettings()
                    "biblioteca" -> LibrarySettings()
                    "fuentes" -> SourceSettings()
                    "creditos" -> Credits()
                    "perfil" -> ProfilePage()
                    else -> About()
                }
            }
        }
    }
}

@Composable
private fun Appearance() {
    Text(L("Tema", "Theme"), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((id, label) in listOf("auto" to L("Automático", "System"), "claro" to L("Claro", "Light"), "oscuro" to L("Noche", "Dark")))
            FilterChip(Prefs.themeMode == id, { Prefs.setThemeMode(id) }, { Text(label) })
    }
    Gap(12)
    Text(L("Paleta", "Palette"), style = MaterialTheme.typography.labelLarge)
    Gap(6)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val ids = PALETTES.map { it.id to it.name } + (if (dynamicAvailable) listOf(DYNAMIC_ID to L("Del sistema", "System")) else emptyList())
        for ((id, name) in ids) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { Prefs.setPalette(id) }) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(swatch(id))
                    .border(if (Prefs.palette == id) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
                Text(name, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    Gap(12)
    SwitchRow(L("Fondo con el arte de Shorekeeper", "Shorekeeper art background"), Prefs.artBackground) { Prefs.setArtBackground(it) }
    if (Prefs.artBackground) {
        // Todas a la vista, de tres en tres: si hubiera que deslizar a un lado, las últimas pasarían desapercibidas.
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable fun RowScope.tile(id: String, name: String, art: @Composable () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).clickable { Live.putPick(id) }) {
                val on = Live.pick == id
                Box(Modifier.fillMaxWidth().aspectRatio(0.62f).clip(RoundedCornerShape(14.dp)).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(14.dp))) { art() }
                Gap(4)
                Text(name, textAlign = TextAlign.Center, maxLines = 2, style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            @Composable fun pic(f: Fondo, m: Modifier = Modifier.fillMaxSize()) = coil.compose.AsyncImage(f.still, null, m, contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.CenterEnd)
            for (three in (FONDOS + null).chunked(3)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (f in three) if (f != null) tile(f.id, L(f.es, f.en)) { pic(f) }
                    else tile("azar", L("Al azar", "Random")) { Row(Modifier.fillMaxSize()) { for (x in FONDOS.takeLast(4)) pic(x, Modifier.weight(1f).fillMaxHeight()) } }
                repeat(3 - three.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (Live.pick == "azar") Text(L("Cada vez que abras la app saldrá uno distinto.", "A different one each time you open the app."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(L("Intensidad del fondo", "Background strength"), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.artStrength, { Prefs.setArtStrength(it) }, valueRange = 0.1f..1f)
        if (!Live.video) { Text(L("Distancia del fondo", "Background distance"), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.artDistance, { Prefs.setArtDistance(it) }, valueRange = 0f..1f)
        Text(L("A la izquierda se ve de cerca; a la derecha, lejos y casi completo, como la imagen original.", "Left: close up. Right: far away and almost whole, like the original picture."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        SwitchRow(L("Fondo en movimiento", "Moving background"), Live.move,
            L("Ella respira; el viento mueve su cabello y las telas, y las mariposas vuelan. Gasta algo más de batería y se detiene con el ahorro de batería.",
                "She breathes; hair and water sway. Uses a bit more battery and stops in battery saver.")) { Live.putMove(it) }
        if (Live.move) {
            Text(L("Velocidad del movimiento", "Motion speed"), style = MaterialTheme.typography.labelLarge)
            Slider(Prefs.artSpeed, { Prefs.setArtSpeed(it) }, valueRange = 0.5f..2.5f)
        }
    }
    Gap(6)
    WarmSettings()
    Gap(6)
    SwitchRow(L("Cristal líquido", "Liquid glass"), Live.liquid,
        if (android.os.Build.VERSION.SDK_INT >= 33) L("Los paneles difuminan y deforman el fondo como un vidrio real", "Panels blur and bend the background like real glass")
        else L("Necesita Android 13 o más nuevo", "Needs Android 13 or newer")) { Live.putLiquid(it) }
    SwitchRow(L("Fondo vivo", "Live background"), Live.on,
        L("Mariposas de luz y destellos que se mueven despacio", "Light butterflies and sparkles drifting slowly")) { Live.putOn(it) }
    if (Live.on && !Live.video) SwitchRow(L("Mover el fondo al inclinar el teléfono", "Move background when tilting"), Live.tilt) { Live.putTilt(it) }
    SwitchRow(L("Vibración suave", "Gentle haptics"), Live.haptics,
        L("Al cambiar de pestaña, girar el carrusel y terminar una tarea", "When switching tabs, spinning the carousel and finishing a task")) { Live.putHaptics(it) }
    SwitchRow(L("Animación de entrada", "Intro animation"), Prefs.splash, L("Al abrir desde el ícono. Se salta tocando la pantalla.", "When opening from the icon. Tap to skip.")) {
        Prefs.setSplash(it)
    }
    if (Prefs.splash) SwitchRow(L("Sonido de entrada", "Intro sound"), Prefs.introSound,
        L("El estallido del capullo. No suena con el teléfono en silencio ni si hay música.", "The cocoon's boom. Silent when the phone is muted or music is playing.")) { Prefs.setIntroSound(it) }
    Gap(12)
    Text(L("Widget para la pantalla de inicio", "Home screen widget"), style = MaterialTheme.typography.labelLarge)
    Text(L("Tu última novela con su portada y los botones «Leer» y «Escuchar».", "Your latest novel with its cover and \"Read\" and \"Listen\" buttons."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val wctx = LocalContext.current
    OutlinedButton(onClick = {
        if (!ReadingWidget.pin(wctx)) toast(wctx, L("Mantén pulsada la pantalla de inicio, toca «Widgets» y busca Shorekeeper", "Long-press the home screen, tap \"Widgets\" and find Shorekeeper"))
    }) { Text(L("Añadir widget", "Add widget")) }
    Gap(12)
    Text(L("Idioma de la app", "App language"), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((id, label) in listOf("auto" to L("Del teléfono", "Phone"), "es" to "Español", "en" to "English"))
            FilterChip(Prefs.language == id, { Prefs.setLanguage(id) }, { Text(label) })
    }
}

val TARGET_LANGS = listOf("es", "en", "pt", "fr", "it", "de", "ja", "ko", "zh", "ru", "id", "vi")

@Composable
private fun TranslationSettings() {
    Text(L("Traducir a", "Translate to"), style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (l in TARGET_LANGS) FilterChip(Prefs.targetLang == l, { Prefs.setTargetLang(l) }, { Text(langName(l)) })
    }
    Gap(12)
    SwitchRow(L("Traducir siempre al abrir un capítulo", "Always translate chapters"), Prefs.autoTranslate) { Prefs.setAutoTranslate(it) }
    Text(L("En el lector, el botón «Traducir» cambia entre original y traducción. Las traducciones de novelas en tu biblioteca se guardan para no repetirlas.",
        "In the reader, \"Translate\" switches between original and translation. Translations of library novels are saved."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Gap(12)
    TranslatorPicker()
    if (Prefs.translator == "ai" || (Prefs.translator == "auto" && "ai" in Prefs.autoEngines)) AiProvidersSection()
}

@Composable
private fun AiProvidersSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<AiProvider?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    Gap(12)
    if (AiTranslator.active().isEmpty()) Text(L("⚠ Activa al menos una IA con su clave. Mientras tanto se usa Google.",
        "⚠ Enable at least one AI with its key. Google is used meanwhile."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    Text(L("Orden de uso (la primera activa se usa primero)", "Order of use (first active one goes first)"), style = MaterialTheme.typography.labelLarge)
    AiTranslator.providers.forEachIndexed { i, p ->
        val state = remember(tick, p) { AiTranslator.stateOf(p.id) }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { editing = p }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${i + 1}. ${p.name}", style = MaterialTheme.typography.titleSmall)
                Text(when {
                    p.key.isBlank() -> L("Sin clave · toca para configurar", "No key · tap to set up")
                    else -> p.model + if (state.isNotBlank()) " · $state" else ""
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            TextButton(onClick = { AiTranslator.move(p.id, -1) }, enabled = i > 0) { Text("↑") }
            TextButton(onClick = { AiTranslator.move(p.id, 1) }, enabled = i < AiTranslator.providers.size - 1) { Text("↓") }
            androidx.compose.material3.Switch(p.enabled, { v ->
                if (v && p.key.isBlank()) editing = p else AiTranslator.update(p.copy(enabled = v))
            })
        }
    }
    TextButton(onClick = { tick++ }) { Text(L("Actualizar estado", "Refresh status")) }
    Text(L("Las claves se guardan solo en este teléfono. Gemini, Groq, OpenRouter y Mistral tienen planes gratuitos con límites; DeepSeek es de pago muy barato.",
        "Keys stay on this phone only. Gemini, Groq, OpenRouter and Mistral have free plans with limits; DeepSeek is cheap paid."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    editing?.let { p0 ->
        var key by remember(p0.id) { mutableStateOf(p0.key) }
        var model by remember(p0.id) { mutableStateOf(p0.model) }
        var base by remember(p0.id) { mutableStateOf(p0.baseUrl) }
        var result by remember(p0.id) { mutableStateOf("") }
        var testing by remember(p0.id) { mutableStateOf(false) }
        fun current() = p0.copy(key = key.trim(), model = model.trim(), baseUrl = base.trim())
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { editing = null },
            title = { Text(p0.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (p0.keyUrl.isNotBlank()) {
                        Text(L("1. Crea tu clave gratis en su página (inicia sesión allí).", "1. Create your free key on its page (sign in there)."),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { ManualTranslate.open(ctx, p0.keyUrl) }) { Text(L("Abrir página de claves", "Open keys page")) }
                        Text(L("2. Cópiala y pégala aquí.", "2. Copy it and paste it here."), style = MaterialTheme.typography.bodySmall)
                        Gap(6)
                    }
                    OutlinedTextField(key, { key = AiTranslator.cleanKey(it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Clave (API key)", "API key")) },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        supportingText = { Text(L("Pega solo la clave; si pegas un ejemplo completo, la app la saca sola.",
                            "Paste just the key; if you paste a full example, the app extracts it.")) })
                    Gap(6)
                    OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Modelo", "Model")) })
                    if (p0.id == "custom") {
                        Gap(6)
                        OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Dirección base (…/v1)", "Base URL (…/v1)")) })
                    }
                    Gap(8)
                    OutlinedButton(enabled = !testing && key.isNotBlank() && model.isNotBlank(), onClick = {
                        testing = true; result = ""
                        scope.launch { val (r, m) = AiTranslator.test(current()); result = r; model = m; testing = false }
                    }) { Text(if (testing) L("Probando…", "Testing…") else L("Probar", "Test")) }
                    var models by remember(p0.id) { mutableStateOf<List<String>>(emptyList()) }
                    var loadingModels by remember(p0.id) { mutableStateOf(false) }
                    TextButton(enabled = !loadingModels && key.isNotBlank(), onClick = {
                        loadingModels = true
                        scope.launch {
                            models = try {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AiTranslator.listModels(current()) }.sorted()
                            } catch (e: Exception) { result = "✗ " + (e.message ?: "error"); emptyList() }
                            loadingModels = false
                        }
                    }) { Text(if (loadingModels) L("Buscando modelos…", "Loading models…") else L("Ver modelos disponibles", "Show available models")) }
                    if (models.isNotEmpty()) Column(Modifier.height(180.dp).verticalScroll(rememberScrollState())) {
                        models.forEach { m ->
                            Text((if (m == model) "✓ " else "") + m, Modifier.fillMaxWidth().clickable { model = m }.padding(vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall,
                        color = if (result.startsWith("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val c = current()
                    AiTranslator.update(c.copy(enabled = c.key.isNotBlank() && c.model.isNotBlank()))
                    editing = null
                }) { Text(L("Guardar y activar", "Save and enable")) }
            },
            dismissButton = {
                Row {
                    if (p0.key.isNotBlank()) TextButton(onClick = { AiTranslator.update(p0.copy(key = "", enabled = false)); editing = null }) {
                        Text(L("Borrar clave", "Remove key"), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { editing = null }) { Text(L("Cancelar", "Cancel")) }
                }
            },
        )
    }
}

@Composable
private fun LibrarySettings() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mb by remember { mutableStateOf(-1.0) }              // se calcula en segundo plano: con miles de capítulos congelaba la pantalla
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(again) { mb = withContext(Dispatchers.IO) { Library.storageMb() } }
    var confirmClean by remember { mutableStateOf(false) }
    var restoreFrom by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf("") }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { restoreFrom = it }
    var cats by remember { mutableStateOf(Prefs.categories) }
    SwitchRow(L("Buscar capítulos nuevos al abrir", "Check new chapters on open"), Prefs.checkNewOnOpen) { Prefs.setCheckNewOnOpen(it) }
    var linkMode by remember { mutableStateOf(LinkedFiles.enabled) }
    SwitchRow(L("Leer los EPUB desde el archivo original", "Read EPUBs from the original file"), linkMode,
        L("Como Moon+ Reader: no copia el texto y casi no ocupa espacio. Si mueves o borras el archivo, la novela deja de abrirse. Los PDF y TXT siempre se copian.",
          "Like Moon+ Reader: the text isn't copied, so it barely uses space. If you move or delete the file, the novel stops opening. PDF and TXT are always copied.")) {
        linkMode = it; Prefs.setString("importMode", if (it) "link" else "copy")
    }
    var folder by remember { mutableStateOf(Prefs.getString("folderSync", "1").startsWith("1")) }
    SwitchRow(L("Mostrar los archivos de Descargas/Shorekeeper", "Show files from Downloads/Shorekeeper"), folder,
        L("Los EPUB, PDF y TXT de esa carpeta aparecen en la biblioteca", "EPUB, PDF and TXT files there appear in the library")) {
        folder = it; Prefs.setString("folderSync", if (it) "1" else "0"); if (it) Prefs.setString("folderSeen", "")
    }
    Gap()
    Text(L("Categorías (una por línea)", "Categories (one per line)"), style = MaterialTheme.typography.labelLarge)
    OutlinedTextField(cats, { cats = it; Prefs.setCategories(it) }, Modifier.fillMaxWidth().height(120.dp),
        placeholder = { Text(L("Leyendo\nPendientes\nTerminadas", "Reading\nPlan to read\nFinished")) })
    Gap(12)
    if (Prefs.advanced) {
        Text(L("Descargas simultáneas: ", "Parallel downloads: ") + Prefs.parallel, style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.parallel.toFloat(), { Prefs.setParallel(it.toInt()) }, valueRange = 1f..8f, steps = 6)
    }
    Text(L("Espacio usado por capítulos: ", "Space used by chapters: ") + (if (mb < 0) "…" else String.format(Locale.US, "%.1f MB", mb)), style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick = { Nav.go(Screen.Settings("espacio")) }) { Text(L("Borrar capítulos recopilados y traducciones", "Clear collected chapters and translations")) }
    TextButton(onClick = { confirmClean = true }) { Text(L("Borrar datos de novelas que no están en la biblioteca", "Clear data of novels not in library")) }
    Gap(16)
    Text(L("Copia de seguridad", "Backup"), style = MaterialTheme.typography.titleMedium)
    Text(L("Guarda en un archivo tu biblioteca, el progreso, los capítulos leídos, las portadas y los ajustes. No incluye las claves de IA ni los capítulos que se pueden volver a descargar.",
        "Saves your library, progress, read chapters, covers and settings to one file. AI keys and re-downloadable chapters are not included."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Gap(6)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = busy.isEmpty(), onClick = {
            busy = L("Creando la copia…", "Creating backup…")
            scope.launch {
                val msg = try { L("Guardada en Descargas/Shorekeeper/Copias: ", "Saved to Downloads/Shorekeeper/Copias: ") + withContext(Dispatchers.IO) { Backup.create(ctx.applicationContext) } }
                    catch (e: Exception) { ErrorLog.record("Copia de seguridad", e); L("No se pudo crear: ", "Couldn't create it: ") + e.message }
                busy = ""; toast(ctx, msg)
            }
        }) { Text(L("Crear copia", "Create backup")) }
        OutlinedButton(enabled = busy.isEmpty(), onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }) { Text(L("Restaurar", "Restore")) }
    }
    if (busy.isNotEmpty()) Text(busy, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    AutoBackupSettings()
    if (confirmClean) AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = { confirmClean = false },
        title = { Text(L("¿Borrar esos datos?", "Clear that data?")) },
        text = { Text(L("Se borran los capítulos guardados y el progreso de las novelas de internet que abriste pero no añadiste a tu biblioteca. No se puede deshacer.",
            "Saved chapters and progress of online novels you opened but didn't add to your library are deleted. This can't be undone.")) },
        confirmButton = { TextButton(onClick = {
            confirmClean = false
            Library.removeAll(Library.novels.values.filter { !it.inLibrary && it.sourceId != "local" }.map { it.key })
            scope.launch { kotlinx.coroutines.delay(800); again++ }
        }) { Text(L("Borrar", "Clear"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmClean = false }) { Text(L("Cancelar", "Cancel")) } })
    restoreFrom?.let { uri ->
        AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = { restoreFrom = null },
            title = { Text(L("¿Restaurar esta copia?", "Restore this backup?")) },
            text = { Text(L("Tu biblioteca y tus ajustes actuales se reemplazan por los de la copia. Al terminar, la app se reinicia.",
                "Your current library and settings are replaced by the backup's. The app restarts when done.")) },
            confirmButton = { TextButton(onClick = {
                if (Work.busy() || FolderImport.busy) { toast(ctx, L("Espera a que terminen las tareas, o páusalas en Actividad", "Wait for tasks to finish, or pause them in Activity")); return@TextButton }
                Speech.stop()
                restoreFrom = null; busy = L("Restaurando…", "Restoring…")
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { Backup.restore(ctx.applicationContext, uri) }
                        // Se reinicia para que todas las pantallas lean lo restaurado.
                        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component?.let { ctx.startActivity(Intent.makeRestartActivityTask(it)) }
                        Runtime.getRuntime().exit(0)
                    } catch (e: Exception) { ErrorLog.record("Restaurar copia", e); busy = ""; toast(ctx, L("No se pudo restaurar: ", "Couldn't restore: ") + e.message) }
                }
            }) { Text(L("Restaurar", "Restore")) } },
            dismissButton = { TextButton(onClick = { restoreFrom = null }) { Text(L("Cancelar", "Cancel")) } })
    }
}

@Composable
private fun SourceSettings() {
    SettingsLinkPlain(L("Plugins de LNReader", "LNReader plugins"), L("${Plugins.installed.size} instalados", "${Plugins.installed.size} installed")) { Nav.go(Screen.PluginsManager) }
    SettingsLinkPlain(L("Mis reglas JSON", "My JSON rules"), L("${Sources.userRules.size} reglas", "${Sources.userRules.size} rules")) { Nav.go(Screen.RulesManager) }
    SettingsLinkPlain(L("Sitios por enlace", "Sites by link"), L("${SiteList.all.size} sitios, con navegador integrado", "${SiteList.all.size} sites, with built-in browser")) { Nav.go(Screen.LinkSites) }
    Gap()
    Text(L("Motor de plugins: ", "Plugin engine: ") + PluginEngine.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SettingsLinkPlain(title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, style = MaterialTheme.typography.bodySmall) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
}

@Composable
private fun About() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var msg by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(-1f) }
    var notes by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.ic_launcher_art), null, Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)))
        Gap()
        Text("Shorekeeper", style = MaterialTheme.typography.headlineMedium)
        Text(L("Versión ", "Version ") + Updater.currentName(ctx), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Gap(16)
    SwitchRow(L("Buscar actualizaciones al abrir", "Check for updates on open"), Prefs.autoUpdate) { Prefs.setAutoUpdate(it) }
    Button(enabled = !checking && progress < 0f, modifier = Modifier.fillMaxWidth(), onClick = {
        checking = true; msg = ""
        scope.launch {
            try {
                info = withContext(Dispatchers.IO) { Updater.check(ctx) }
                if (info == null) msg = L("Tienes la versión más reciente.", "You're up to date.")
            } catch (e: Exception) { msg = e.message ?: "error" }
            checking = false
        }
    }) { Text(if (checking) L("Buscando…", "Checking…") else L("Buscar actualización", "Check for update")) }
    info?.let { u ->
        Gap()
        Text(L("Disponible: ${u.version}", "Available: ${u.version}"), fontWeight = FontWeight.SemiBold)
        SimpleMarkdown(u.notes)
        if (progress >= 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Button(enabled = progress < 0f, modifier = Modifier.fillMaxWidth(), onClick = {
            progress = 0f
            scope.launch {
                try {
                    val f = withContext(Dispatchers.IO) { Updater.download(ctx, u) { p -> progress = p } }
                    if (!Updater.install(ctx, f)) msg = L("Permite instalar apps desde Shorekeeper y vuelve a intentarlo.", "Allow installs from Shorekeeper and try again.")
                } catch (e: Exception) { msg = e.message ?: "error"; ErrorLog.record("Actualizar", e) }
                progress = -1f
            }
        }) { Text(L("Descargar e instalar", "Download and install")) }
    }
    if (msg.isNotBlank()) Text(msg, Modifier.padding(vertical = 6.dp))
    Gap()
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
        scope.launch { notes = withContext(Dispatchers.IO) { Updater.notesFor(ctx, Updater.currentName(ctx)) }.ifBlank { L("Sin notas.", "No notes.") } }
    }) { Text(L("Novedades de esta versión", "What's new in this version")) }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { copyText(ctx, "informe", ErrorLog.report(ctx)) }) { Text(L("Copiar informe de errores", "Copy error report")) }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { Prefs.setGuideSeen(false) }) { Text(L("Ver la guía rápida", "Show quick guide")) }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { Nav.go(Screen.Settings("creditos")) }) { Text(L("Créditos y licencias", "Credits and licenses")) }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}"))) } catch (_: Exception) { }
    }) { Text("GitHub") }
    TextButton(onClick = { ErrorLog.clear(); toast(ctx, L("Registro borrado", "Log cleared")) }) { Text(L("Borrar registro de errores", "Clear error log")) }
    if (notes.isNotBlank()) AlertDialog(modifier = Modifier.warmTint(), onDismissRequest = { notes = "" }, confirmButton = { TextButton(onClick = { notes = "" }) { Text("OK") } },
        title = { Text(L("Novedades", "What's new")) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { SimpleMarkdown(notes) } })
}

@Composable
private fun Credits() {
    Text(L("Shorekeeper es software libre (GPL-3.0). Usa ideas, datos o código de estos proyectos:",
        "Shorekeeper is free software (GPL-3.0). It uses ideas, data or code from these projects:"), style = MaterialTheme.typography.bodyMedium)
    Gap()
    val items = listOf(
        "lightnovel-crawler (GPL-3.0)" to L("Selectores de más de 400 sitios y familias de plantillas (Madara, NovelFull…).", "Selectors for 400+ sites and template families."),
        "WebToEpub (GPL-3.0)" to L("Referencia para la detección de contenido y la creación de EPUB.", "Reference for content detection and EPUB building."),
        "LNReader (MIT)" to L("Formato de plugins compatible; los plugins se descargan de su repositorio.", "Compatible plugin format; plugins come from its repository."),
        "Quetzal Crawler" to L("Rastreador, traductor y generadores EPUB/PDF/DOCX.", "Crawler, translator and EPUB/PDF/DOCX builders."),
        "cheerio, htmlparser2, dayjs, @noble/ciphers (MIT)" to L("Bibliotecas del motor de plugins.", "Plugin engine libraries."),
        "OkHttp, Jsoup, Coil, ML Kit, Jetpack Compose" to "Apache-2.0 / MIT",
        "sherpa-onnx (Apache-2.0), piper-phonemize, voces Piper" to L("Voces sin internet. Cada voz tiene su propia licencia (ver su carpeta).", "Offline voices. Each voice has its own license (see its folder)."),
        "Supertonic 3 de Supertone (OpenRAIL-M)" to L("Voces sin internet Supertonic (se descargan solo si las eliges).", "Supertonic offline voices (downloaded only if you choose them)."),
        "Kokoro-82M de hexgrad (Apache-2.0)" to L("Voces sin internet Kokoro (se descargan solo si las eliges).", "Kokoro offline voices (downloaded only if you choose them)."),
        "pdfbox-android (Apache-2.0)" to L("Lectura de PDF.", "PDF reading."),
        "edge-tts (LGPL-3.0)" to L("Referencia para conectar con las voces de Microsoft Edge (token Sec-MS-GEC).", "Reference for Microsoft Edge voices (Sec-MS-GEC token)."),
        "Lora (SIL OFL 1.1)" to L("Fuente serif para leer las novelas.", "Serif font for reading novels."),
        "AETHER (GPL-3.0)" to L("Ideas de diseño: cristal líquido, tipografía editorial, resortes, mini reproductor, estantes, carpetas, borde de vidrio y letra en constelaciones.", "Design ideas: liquid glass, editorial type, springs, mini player, shelves, folders, edge glass and constellation lyrics."),
        "Backdrop de Kyant0 (Apache 2.0)" to L("El cristal líquido real, tomado de AETHER.", "The real liquid glass, taken from AETHER."),
        "Pinyon Script, EB Garamond y Montserrat (SIL OFL 1.1)" to L("Letras de los títulos, encabezados y etiquetas.", "Fonts for titles, headings and labels."),
    )
    items.forEach { (a, b) ->
        Text(a, fontWeight = FontWeight.SemiBold); Text(b, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Gap()
    }
    Text(L("El ícono y el fondo son imágenes aportadas por el autor de la app.", "Icon and background are images provided by the app's author."),
        style = MaterialTheme.typography.bodySmall)
}

/** Guía rápida la primera vez. */
@Composable
fun Guide(onDone: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val pages = listOf(
        L("Te damos la bienvenida a Shorekeeper", "Welcome to Shorekeeper") to
            L("Busca, lee, descarga, traduce y exporta novelas web en un solo lugar.", "Find, read, download, translate and export web novels in one place."),
        L("Tres formas de encontrar novelas", "Three ways to find novels") to
            L("1. Pega el enlace de una novela en Explorar.\n2. Instala plugins de LNReader para buscar en cientos de sitios.\n3. Usa las reglas incluidas o añade las tuyas.",
                "1. Paste a novel link in Browse.\n2. Install LNReader plugins to search hundreds of sites.\n3. Use built-in rules or add your own."),
        L("Lee a tu manera", "Read your way") to
            L("Toca el centro de la página para ver los controles: temas, letra, traducir, leer en voz alta y lista de capítulos.",
                "Tap the page to show controls: themes, font, translate, read aloud and chapter list."),
        L("Sin conexión y en tus archivos", "Offline and in your files") to
            L("Descarga capítulos para leer sin internet y exporta EPUB, PDF o DOCX a Descargas/Shorekeeper. Las tareas largas siguen con la pantalla apagada.",
                "Download chapters for offline reading and export EPUB, PDF or DOCX to Downloads/Shorekeeper. Long tasks keep running with the screen off."),
    )
    val pager = androidx.compose.foundation.pager.rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(pager.currentPage) { page = pager.currentPage }
    Box(Modifier.fillMaxSize()) {
        // Una sola imagen, completa; el texto va en cristal para leerse bien.
        ArtBackground(0f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(vertical = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDone, modifier = Modifier.glass(20)) { Text(L("Saltar", "Skip")) }
            }
            Spacer(Modifier.weight(1f))
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth()) { i ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).graphicsLayer {
                    val d = kotlin.math.abs((pager.currentPage - i) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                    alpha = 1f - d; translationY = d * 40f
                }.glass(28).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.ic_mark), null, Modifier.size(64.dp))
                    Gap(12)
                    Text(pages[i].first, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Gap(12)
                    Text(pages[i].second, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
            }
            Gap(20)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                pages.indices.forEach { i ->
                    Box(Modifier.padding(4.dp).size(if (i == page) 10.dp else 7.dp).clip(CircleShape)
                        .background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
            Gap(16)
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (page > 0) OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage(page - 1) } }, modifier = Modifier.weight(1f).glass(24)) { Text(L("Atrás", "Back")) }
                Button(onClick = { if (page < pages.size - 1) scope.launch { pager.animateScrollToPage(page + 1) } else onDone() }, modifier = Modifier.weight(1f)) {
                    Text(if (page < pages.size - 1) L("Siguiente", "Next") else L("Empezar", "Start"))
                }
            }
        }
    }
}


/** Tarjeta corta al inicio de Ajustes. */
@Composable
private fun ProfileSummary() {
    val name = Prefs.getString("readerName", "")
    androidx.compose.material3.Surface(onClick = { Nav.go(Screen.Settings("perfil")) }, color = androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.padding(horizontal = 10.dp).fillMaxWidth()) {
        val ps = rememberPress()
        Row(Modifier.pressSwell(ps).glass(24).pressRipple(ps).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(painterResource(R.drawable.ic_mark), null, Modifier.size(46.dp))
            HGap(14)
            Column(Modifier.weight(1f)) {
                Text(name.ifBlank { L("Tu perfil de lector", "Your reader profile") }, style = MaterialTheme.typography.titleLarge)
                Text("${Stats.chapters} " + L("capítulos", "chapters") + " · " + Stats.hours(Stats.readMs + Stats.listenMs),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
private fun ProfilePage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(Prefs.getString("readerName", "")) }
    var cardStyle by remember { mutableStateOf(Prefs.getString("cardStyle", "plata")) }
    // Se dibuja aparte y cuando dejas de escribir: hacerlo con cada letra daba tirones.
    val card by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, name, cardStyle, Stats.chapters) {
        if (value != null) kotlinx.coroutines.delay(250)
        value = withContext(Dispatchers.Default) { profileCard(ctx, name, cardStyle).asImageBitmap() }
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((id, label) in listOf("plata" to L("Plata", "Silver"), "negro" to L("Metal negro", "Black metal"), "arte" to L("Arte", "Art")))
            FilterChip(cardStyle == id, { cardStyle = id; Prefs.setString("cardStyle", id) }, { Text(label) })
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1080f / 1350f).clip(RoundedCornerShape(20.dp))) { card?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize()) } }
    Gap(14)
    OutlinedTextField(name, { name = it.take(24); Prefs.setString("readerName", name) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(L("Tu nombre en la tarjeta", "Your name on the card")) })
    Gap(10)
    val fav = Stats.favorite()
    for ((k, v) in listOf(
        L("Capítulos terminados", "Chapters finished") to Stats.chapters.toString(),
        L("Tiempo leyendo", "Time reading") to Stats.hours(Stats.readMs),
        L("Tiempo escuchando", "Time listening") to Stats.hours(Stats.listenMs),
        L("Días activos", "Active days") to Stats.days.toString(),
        L("Novelas en tu biblioteca", "Novels in your library") to Library.novels.values.count { it.inLibrary }.toString(),
        L("Novela favorita", "Favorite novel") to (fav?.title ?: "—"),
    )) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(v, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
    }
    Gap(12)
    ReadCalendar()
    Gap(12)
    Button(onClick = {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bmp = profileCard(ctx, name, cardStyle)
                    saveToDownloads(ctx, "Perfil Shorekeeper ${java.time.LocalDate.now()}.png", "image/png", "Perfil") {
                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
                Haptics.done(ctx)
                toast(ctx, L("Guardada en Descargas/Shorekeeper/Perfil", "Saved to Downloads/Shorekeeper/Profile"))
            } catch (e: Exception) { toast(ctx, e.message ?: "error") }
        }
    }, Modifier.fillMaxWidth()) { Text(L("Guardar tarjeta como imagen", "Save card as image")) }
    Gap(4)
    Text(L("El tiempo se cuenta desde esta versión.", "Time is counted from this version on."), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
