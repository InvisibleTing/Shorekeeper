package io.github.invisibleting.shorekeeper

import android.app.Activity
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Temas de lectura: fondo y texto. */
data class ReadTheme(val id: String, val name: String, val bg: Color, val fg: Color, val accent: Color)

val READ_THEMES = listOf(
    ReadTheme("noche", "Noche", Color(0xFF0D0C1F), Color(0xFFDAD7EC), Color(0xFF9DB8F5)),
    ReadTheme("mar", "Mar", Color(0xFF0A1430), Color(0xFFCFE0FF), Color(0xFF7FD6FF)),
    ReadTheme("amoled", "AMOLED", Color(0xFF000000), Color(0xFFC9C9C9), Color(0xFF9DB8F5)),
    ReadTheme("papel", "Papel", Color(0xFFFAF7F0), Color(0xFF2A2A2A), Color(0xFF2D4D9B)),
    ReadTheme("sepia", "Sepia", Color(0xFFF1E7D0), Color(0xFF5B4636), Color(0xFF8A5A2B)),
)

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
fun ReaderScreen(key: String, startIndex: Int) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val n = Library.novels[key]
    val chapters = remember(key) { Library.chapters(key) }
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))) }
    var paras by remember { mutableStateOf<List<String>>(emptyList()) }
    var translated by remember { mutableStateOf<List<String>?>(null) }
    var showTranslated by remember { mutableStateOf(Prefs.autoTranslate) }
    var translating by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var bars by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf("") }        // "", "ajustes", "capitulos"
    var reload by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val theme = READ_THEMES.firstOrNull { it.id == Prefs.readerTheme } ?: READ_THEMES[0]

    if (n == null || chapters.isEmpty()) {
        Column(Modifier.fillMaxSize().background(theme.bg)) { BackBar(L("Lector", "Reader")); ErrorBox(L("No hay capítulos", "No chapters")) }
        return
    }

    // Pantalla siempre encendida y pantalla completa mientras se lee.
    DisposableEffect(Prefs.keepScreenOn) {
        view.keepScreenOn = Prefs.keepScreenOn
        VolumeKeys.readerOpen = true
        onDispose { view.keepScreenOn = false; VolumeKeys.readerOpen = false }
    }
    DisposableEffect(bars) {
        val w = (view.context as? Activity)?.window
        if (w != null) {
            val c = WindowCompat.getInsetsController(w, view)
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (bars) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { w?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) } }
    }

    suspend fun translateNow() {
        if (paras.isEmpty()) return
        val path = chapters[index].path
        Library.loadTranslation(key, path, Prefs.targetLang)?.let { translated = it; return }
        translating = true
        try {
            val text = paras.filter { !it.startsWith(IMG) }
            val tr = withContext(Dispatchers.IO) { Translator.translate(text, "auto", Prefs.targetLang) }
            translated = tr
            if (n.inLibrary) withContext(Dispatchers.IO) { Library.saveTranslation(key, path, Prefs.targetLang, tr) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            toast(ctx, L("No se pudo traducir: ", "Translation failed: ") + e.message); showTranslated = false
            ErrorLog.record("Traducir capítulo", e)
        }
        translating = false
    }

    // ── Lectura en voz alta ──
    var speaking by remember { mutableStateOf(false) }
    var speakIdx by remember { mutableIntStateOf(-1) }
    val tts = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) { onDispose { tts[0]?.stop(); tts[0]?.shutdown() } }
    var autoContinue by remember { mutableStateOf(false) }

    fun speakFrom(i: Int) {
        val t = tts[0] ?: return
        val cur = translated.takeIf { showTranslated } ?: paras
        val text = cur.filter { !it.startsWith(IMG) }
        if (i >= text.size) {
            // Fin del capítulo: sigue con el siguiente cuando termine de cargar.
            if (index < chapters.size - 1) { autoContinue = true; index++ } else speaking = false
            return
        }
        speakIdx = i
        t.setSpeechRate(Prefs.ttsRate)
        t.speak(text[i], TextToSpeech.QUEUE_FLUSH, null, "p$i")
    }
    fun toggleSpeak() {
        if (speaking) { tts[0]?.stop(); speaking = false; return }
        speaking = true
        val start = (list.firstVisibleItemIndex - 1).coerceAtLeast(0)
        if (tts[0] == null) {
            tts[0] = TextToSpeech(ctx) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts[0]?.setLanguage(if (showTranslated) Locale.forLanguageTag(Prefs.targetLang) else Locale.getDefault())
                    tts[0]?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) {
                            val k = id?.removePrefix("p")?.toIntOrNull() ?: return
                            scope.launch { if (speaking) speakFrom(k + 1) }
                        }
                        @Deprecated("Deprecated in Java") override fun onError(id: String?) { scope.launch { speaking = false } }
                    })
                    scope.launch { speakFrom(start) }
                } else scope.launch { speaking = false; toast(ctx, L("La voz del teléfono no está disponible", "Text-to-speech unavailable")) }
            }
        } else speakFrom(start)
    }
    LaunchedEffect(index, reload) {
        loading = true; error = ""; translated = null
        try {
            paras = withContext(Dispatchers.IO) { fetchChapter(n, chapters[index].path, save = n.inLibrary) }
            loading = false
            val pos = if (index == Library.get(key)?.lastChapter) Library.get(key)?.lastPos ?: 0 else 0
            list.scrollToItem(pos.coerceIn(0, paras.size + 1))
            Library.setProgress(key, index, pos)
            Library.touchHistory(key)
            if (showTranslated) translateNow()
            if (autoContinue && speaking) { autoContinue = false; speakFrom(0) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            loading = false; error = e.message ?: e.javaClass.simpleName
            ErrorLog.record("Lector ${chapters[index].path}", e)
        }
    }

    // Guarda el progreso y marca como leído al llegar al final.
    LaunchedEffect(index) {
        snapshotFlow { list.firstVisibleItemIndex to (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }
            .debounce(600)
            .collectLatest { (first, last) ->
                if (loading || paras.isEmpty()) return@collectLatest
                Library.setProgress(key, index, first)
                if (last >= paras.size && Library.chapters(key).getOrNull(index)?.read == false) Library.setRead(key, listOf(index), true)
            }
    }

    // Teclas de volumen.
    LaunchedEffect(Unit) {
        VolumeKeys.events.collect { dir ->
            val h = list.layoutInfo.viewportSize.height
            list.animateScrollBy(dir * h * 0.85f)
        }
    }

    val shown = if (showTranslated && translated != null) translated!! else paras
    LaunchedEffect(speakIdx) { if (speaking && speakIdx >= 0) list.animateScrollToItem(speakIdx + 1) }

    val font = when (Prefs.fontFamily) { "sans" -> FontFamily.SansSerif; "mono" -> FontFamily.Monospace; else -> Serif }

    Box(Modifier.fillMaxSize().background(theme.bg)) {
        if (loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading(chapters[index].name) }
        else if (error.isNotBlank()) Column(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.Center) {
            ErrorBox(error, "Capítulo: ${chapters[index].path}") { reload++ }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { Nav.back() }) { Text(L("Volver", "Back"), color = theme.fg) }
                if (index < chapters.size - 1) TextButton(onClick = { index++ }) { Text(L("Siguiente capítulo", "Next chapter"), color = theme.fg) }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { bars = !bars } },
                state = list,
                contentPadding = PaddingValues(horizontal = Prefs.margin.dp, vertical = 36.dp),
            ) {
                item {
                    Text(chapters[index].name, Modifier.padding(top = 24.dp, bottom = 20.dp), color = theme.fg,
                        fontFamily = Serif, fontWeight = FontWeight.SemiBold, fontSize = (Prefs.fontSize * 1.3f).sp, lineHeight = (Prefs.fontSize * 1.7f).sp)
                    if (translating) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 12.dp), color = theme.accent)
                }
                itemsIndexed(shown) { i, p ->
                    if (p.startsWith(IMG)) {
                        AsyncImage(p.removePrefix(IMG), null, Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.FillWidth)
                    } else {
                        val textIdx = if (speaking) shown.subList(0, i).count { !it.startsWith(IMG) } else -1
                        Text(
                            p, Modifier.fillMaxWidth().padding(bottom = (Prefs.fontSize * 0.75f).dp)
                                .background(if (speaking && textIdx == speakIdx) theme.accent.copy(alpha = 0.16f) else Color.Transparent),
                            color = theme.fg, fontFamily = font, fontSize = Prefs.fontSize.sp,
                            lineHeight = Prefs.lineHeight.em, textAlign = if (Prefs.justify) TextAlign.Justify else TextAlign.Start,
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)),
                        )
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(L("Fin del capítulo", "End of chapter"), color = theme.fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                        Gap(12)
                        if (index < chapters.size - 1) Button(onClick = { index++ }) {
                            Text(L("Siguiente: ", "Next: ") + chapters[index + 1].name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else Text(L("Último capítulo disponible", "Last available chapter"), color = theme.fg)
                        if (index > 0) TextButton(onClick = { index-- }) { Text(L("Capítulo anterior", "Previous chapter"), color = theme.fg.copy(alpha = 0.75f)) }
                    }
                }
            }
        }

        // Barra superior
        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Surface(color = theme.bg.copy(alpha = 0.96f), contentColor = theme.fg, shadowElevation = 4.dp) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L("Atrás", "Back")) }
                    Column(Modifier.weight(1f)) {
                        Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(chapters[index].name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    // Día / noche del lector: Papel ↔ el tema oscuro elegido.
                    IconButton(onClick = {
                        if (theme.bg.luminance() < 0.5f) { Prefs.setString("readerNight", theme.id); Prefs.setReaderTheme(Prefs.getString("readerDay", "papel")) }
                        else { Prefs.setString("readerDay", theme.id); Prefs.setReaderTheme(Prefs.getString("readerNight", "noche")) }
                    }) {
                        Icon(painterResource(if (theme.bg.luminance() < 0.5f) R.drawable.ic_sun else R.drawable.ic_moon), L("Día / noche", "Day / night"))
                    }
                    val src = Sources.get(n.sourceId)
                    if (src != null && src.kind != "local") TextButton(onClick = {
                        ManualTranslate.open(ctx, ManualTranslate.googleWebUrl(src.webUrl(chapters[index].path)))
                    }) { Text("G", color = theme.accent, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = {
                        showTranslated = !showTranslated
                        if (showTranslated && translated == null) scope.launch { translateNow() }
                    }) { Text(if (showTranslated) L("Original", "Original") else L("Traducir", "Translate"), color = theme.accent) }
                }
            }
        }
        // Barra inferior
        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Surface(color = theme.bg.copy(alpha = 0.96f), contentColor = theme.fg, shadowElevation = 4.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    val total = list.layoutInfo.totalItemsCount.coerceAtLeast(1)
                    LinearProgressIndicator(progress = { (list.firstVisibleItemIndex.toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), color = theme.accent)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = index > 0, onClick = { index-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Anterior", "Previous")) }
                        IconButton(onClick = { sheet = "capitulos" }) { Icon(Icons.AutoMirrored.Filled.List, L("Capítulos", "Chapters")) }
                        IconButton(onClick = { toggleSpeak() }) {
                            Icon(if (speaking) Icons.Default.Close else Icons.Default.PlayArrow, L("Leer en voz alta", "Read aloud"))
                        }
                        IconButton(onClick = { sheet = "ajustes" }) { Icon(Icons.Default.Settings, L("Ajustes de lectura", "Reading settings")) }
                        IconButton(enabled = index < chapters.size - 1, onClick = { index++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Siguiente", "Next")) }
                    }
                    Text("${index + 1} / ${chapters.size}", Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    if (sheet == "ajustes") {
        ModalBottomSheet(onDismissRequest = { sheet = "" }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            ReaderSettings()
        }
    }
    if (sheet == "capitulos") {
        ModalBottomSheet(onDismissRequest = { sheet = "" }) {
            val cl = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
            LazyColumn(Modifier.heightIn(max = 520.dp), state = cl) {
                itemsIndexed(chapters) { i, c ->
                    Row(Modifier.fillMaxWidth().clickable { index = i; sheet = "" }
                        .background(if (i == index) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (c.read && i != index) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        if (c.downloaded) Text("↓", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun ReaderSettings() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Text(L("Ajustes de lectura", "Reading settings"), style = MaterialTheme.typography.titleLarge)
        Gap(12)
        Text(L("Tema", "Theme"), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (t in READ_THEMES) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(t.bg).clickable { Prefs.setReaderTheme(t.id) }, contentAlignment = Alignment.Center) {
                    Text("Aa", color = t.fg, fontFamily = Serif, fontWeight = if (Prefs.readerTheme == t.id) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Text(L("Letra", "Font"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label) in listOf("serif" to "Serif (Lora)", "sans" to "Sans", "mono" to "Mono")) FilterChip(Prefs.fontFamily == id, { Prefs.setFontFamily(id) }, { Text(label) })
        }
        Gap()
        Text(L("Tamaño: ", "Size: ") + Prefs.fontSize.toInt(), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.fontSize, { Prefs.setFontSize(it) }, valueRange = 12f..32f)
        Text(L("Interlineado: ", "Line spacing: ") + String.format(Locale.US, "%.1f", Prefs.lineHeight), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.lineHeight, { Prefs.setLineHeight(it) }, valueRange = 1.1f..2.4f)
        Text(L("Márgenes: ", "Margins: ") + Prefs.margin.toInt(), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.margin, { Prefs.setMargin(it) }, valueRange = 4f..48f)
        SwitchRow(L("Texto justificado", "Justified text"), Prefs.justify) { Prefs.setJustify(it) }
        SwitchRow(L("Pantalla siempre encendida", "Keep screen on"), Prefs.keepScreenOn) { Prefs.setKeepScreenOn(it) }
        SwitchRow(L("Pasar página con el volumen", "Volume keys scroll"), Prefs.volumeKeys) { Prefs.setVolumeKeys(it) }
        SwitchRow(L("Traducir siempre al abrir", "Always translate"), Prefs.autoTranslate) { Prefs.setAutoTranslate(it) }
        Text(L("Velocidad de voz: ", "Voice speed: ") + String.format(Locale.US, "%.1f×", Prefs.ttsRate), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.ttsRate, { Prefs.setTtsRate(it) }, valueRange = 0.5f..2.5f)
    }
}

@Composable
fun SwitchRow(label: String, value: Boolean, sub: String = "", onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, onChange)
    }
}
