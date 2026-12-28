package io.github.invisibleting.shorekeeper

import io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.layerBackdrop
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.BatteryManager
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** Temas de lectura: fondo, texto y acento (resaltado de la voz). */
data class ReadTheme(val id: String, val name: String, val bg: Color, val fg: Color, val accent: Color)

val READ_THEMES = listOf(
    ReadTheme("noche", "Noche", Color(0xFF0D0C1F), Color(0xFFDAD7EC), Color(0xFF9DB8F5)),
    ReadTheme("mar", "Mar", Color(0xFF0A1430), Color(0xFFCFE0FF), Color(0xFF7FD6FF)),
    ReadTheme("grafito", "Grafito", Color(0xFF26272B), Color(0xFFD9D9DC), Color(0xFF7FD6FF)),
    ReadTheme("amoled", "AMOLED", Color(0xFF000000), Color(0xFFC9C9C9), Color(0xFF9DB8F5)),
    ReadTheme("papel", "Papel", Color(0xFFFAF7F0), Color(0xFF2A2A2A), Color(0xFF2D4D9B)),
    ReadTheme("sepia", "Sepia", Color(0xFFF1E7D0), Color(0xFF5B4636), Color(0xFF8A5A2B)),
)

/** Textura de papel generada una vez (grano muy suave que se repite). */
private val paperGrain: ImageBitmap by lazy {
    val size = 192
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val px = IntArray(size * size)
    val r = Random(7)
    for (i in px.indices) {
        val a = r.nextInt(0, 26)
        val v = if (r.nextBoolean()) 255 else 0
        px[i] = (a shl 24) or (v shl 16) or (v shl 8) or v
    }
    bmp.setPixels(px, 0, size, 0, 0, size, size)
    bmp.asImageBitmap()
}

/** El desplazamiento automático sigue encendido al pasar a la siguiente parte. */
private var carryAuto = false

@Composable
fun readTheme(): ReadTheme = READ_THEMES.firstOrNull { it.id == Prefs.readerTheme } ?: READ_THEMES[0]

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
fun ReaderScreen(key: String, startIndex: Int) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val n = Library.novels[key]
    val chapters = remember(key) { Library.chapters(key) }
    var index by kept("capitulo") { mutableIntStateOf(startIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))) }
    var paras by remember { mutableStateOf<List<String>>(emptyList()) }
    var translated by remember { mutableStateOf<List<String>?>(null) }
    var showTranslated by remember { mutableStateOf(Prefs.autoTranslate) }
    var translating by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var bars by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf("") }        // "", "ajustes", "capitulos", "voz", "buscar", "info"
    var panelOpen by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var auto by remember { mutableStateOf(carryAuto.also { carryAuto = false }) }      // desplazamiento automático
    var jump by remember { mutableStateOf<Int?>(null) }          // a qué párrafo ir cuando cargue el capítulo
    var find by remember { mutableStateOf("") }                  // lo buscado, resaltado un rato
    var more by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val theme = readTheme()

    if (n == null || chapters.isEmpty()) {
        Column(Modifier.fillMaxSize().background(theme.bg)) { BackBar(L("Lector", "Reader")); ErrorBox(L("No hay capítulos", "No chapters")) }
        return
    }

    // La voz está leyendo esta misma novela y capítulo.
    val speechHere = Speech.active && Speech.novelKey == key && Speech.chapter == index && !Speech.loading
    // Los nombres corregidos se aplican al mostrar; lo que lee la voz ya viene corregido.
    val names = remember(key, Names.ver) { Names.of(key) }
    val raw = if (showTranslated && translated != null) translated!! else paras
    val fixed = remember(raw, names) { names.fix(raw) }
    val shown: List<String> = if (speechHere) Speech.paras else fixed
    val chapterTitle = names.fix(chapters[index].name)
    var word by remember { mutableStateOf<Triple<String, Int, String>?>(null) }     // palabra tocada, su párrafo y el texto del párrafo
    var fixing by remember { mutableStateOf<String?>(null) }
    var edgeInfo by remember { mutableStateOf("") }
    val layouts = remember { HashMap<Int, androidx.compose.ui.text.TextLayoutResult>() }

    // Tiempo de lectura para el perfil.
    // Solo cuenta con la app a la vista (antes sumaba también el tiempo en segundo plano).
    val life = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(key, life) {
        var t0 = 0L
        fun stop() { if (t0 > 0) { Stats.addRead(key, System.currentTimeMillis() - t0); t0 = 0L } }
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { if (t0 == 0L) t0 = System.currentTimeMillis() }
            else if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) stop()
        }
        life.addObserver(o)
        onDispose { life.removeObserver(o); stop() }
    }

    // Pantalla encendida, brillo y pantalla completa.
    DisposableEffect(Prefs.keepScreenOn, auto) {
        view.keepScreenOn = Prefs.keepScreenOn || auto
        VolumeKeys.readerOpen = true
        onDispose { view.keepScreenOn = false; VolumeKeys.readerOpen = false }
    }
    DisposableEffect(Prefs.brightness) {
        val w = (view.context as? Activity)?.window
        w?.let { it.attributes = it.attributes.apply { screenBrightness = if (Prefs.brightness < 0f) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else Prefs.brightness.coerceIn(0.02f, 1f) } }
        onDispose { w?.let { it.attributes = it.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } } }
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
        val at = index
        val path = chapters[at].path
        val text = paras.filter { !it.startsWith(IMG) }
        Library.loadTranslation(key, path, Prefs.targetLang, text)?.let { translated = it; return }
        translating = true
        try {
            val tr = withContext(Dispatchers.IO) { Translator.translate(text, "auto", Prefs.targetLang) }
            if (index == at) translated = tr          // si ya cambiaste de capítulo, no se muestra en el nuevo
            if (n.inLibrary) withContext(Dispatchers.IO) { Library.saveTranslation(key, path, Prefs.targetLang, tr) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            if (index == at) { toast(ctx, L("No se pudo traducir: ", "Translation failed: ") + e.message); showTranslated = false }
            ErrorLog.record("Traducir capítulo", e)
        }
        if (index == at) translating = false
    }

    LaunchedEffect(index, reload) {
        loading = true; error = ""; translated = null; translating = false
        try {
            paras = withContext(Dispatchers.IO) { fetchChapter(n, chapters[index].path, save = n.inLibrary) }
            loading = false
            val last = Library.get(key)
            val pos = jump ?: if (index == last?.lastChapter) last.lastPos else 0
            jump = null
            if (!(Speech.active && Speech.novelKey == key)) list.scrollToItem(pos.coerceIn(0, paras.size + 1))
            Library.setProgress(key, index, pos)
            Library.touchHistory(key)
            if (showTranslated) translateNow()
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            loading = false; error = e.message ?: e.javaClass.simpleName
            ErrorLog.record("Lector ${chapters[index].path}", e)
        }
    }

    // Si la voz pasa al siguiente capítulo, el lector la sigue.
    LaunchedEffect(Speech.chapter, Speech.active) {
        if (Speech.active && Speech.novelKey == key && Speech.chapter >= 0 && Speech.chapter != index) {
            showTranslated = Speech.translated
            index = Speech.chapter
        }
    }
    // Desplaza la página hasta la frase que se está leyendo.
    LaunchedEffect(Speech.idx, speechHere) {
        val u = Speech.current ?: return@LaunchedEffect
        if (!speechHere) return@LaunchedEffect
        val item = u.para + 1
        val h = list.layoutInfo.viewportSize.height
        if (list.layoutInfo.visibleItemsInfo.none { it.index == item }) list.animateScrollToItem(item, -h / 4)
        // En párrafos largos se sigue la frase, no el inicio del párrafo.
        val it = list.layoutInfo.visibleItemsInfo.firstOrNull { v -> v.index == item } ?: return@LaunchedEffect
        val len = Speech.paras.getOrNull(u.para)?.length?.coerceAtLeast(1) ?: 1
        val top = it.offset + it.size * (u.start.toFloat() / len); val bottom = it.offset + it.size * (u.end.toFloat() / len)
        if (top < 0f || bottom > h * (if (panelOpen) 0.55f else 0.85f)) list.animateScrollBy(top - h * 0.25f)
    }

    val nowShown = androidx.compose.runtime.rememberUpdatedState(shown)
    val paceAt = remember(index) { longArrayOf(Long.MAX_VALUE, 0L) }
    // Guarda el progreso y marca como leído al llegar al final.
    LaunchedEffect(index) {
        snapshotFlow { list.firstVisibleItemIndex to (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }
            .debounce(600)
            .collectLatest { (first, last) ->
                if (loading || paras.isEmpty()) return@collectLatest
                // Velocidad de lectura: palabras que quedaron atrás desde la última parada.
                val now = System.currentTimeMillis()
                if (first > paceAt[0] && first - paceAt[0] <= 25 && !Speech.playing && !auto) Pace.add(Pace.count(nowShown.value.subList((paceAt[0] - 1).toInt().coerceIn(0, nowShown.value.size), (first - 1).coerceIn(0, nowShown.value.size))), now - paceAt[1])
                paceAt[0] = first.toLong(); paceAt[1] = now
                Library.setProgress(key, index, first)
                if (last >= shown.size && Library.chapters(key).getOrNull(index)?.read == false) { Library.setRead(key, listOf(index), true); Stats.chapterDone() }
            }
    }

    // Teclas de volumen.
    LaunchedEffect(Unit) {
        VolumeKeys.events.collect { dir -> list.animateScrollBy(dir * list.layoutInfo.viewportSize.height * 0.85f) }
    }

    fun goChapter(i: Int) {
        if (i !in chapters.indices) return
        if (Speech.active && Speech.novelKey == key) Speech.chapterSkip(i - Speech.chapter) else index = i
    }

    /** Va a un lugar exacto (marcador o resultado de búsqueda). */
    fun goTo(ch: Int, pos: Int) {
        if (ch !in chapters.indices) return
        if (Speech.active && Speech.novelKey == key) Speech.stop()
        if (ch == index) scope.launch { list.scrollToItem(pos.coerceIn(0, shown.size + 1)) } else { jump = pos; index = ch }
    }
    LaunchedEffect(find) { if (find.isNotEmpty()) { delay(15_000); find = "" } }

    /** Al acabar la última página de una parte se sigue con la siguiente. */
    val nextPart = remember(key, Library.novels.size) { Parts.next(key) }
    fun goNextPart(p: LibNovel) {
        if (Speech.active && Speech.novelKey == key) Speech.stop()
        Library.setRead(key, listOf(index), true)
        if (Nav.top is Screen.Reader) Nav.stack[Nav.stack.lastIndex] = Screen.Reader(p.key, p.lastChapter.coerceAtLeast(0))
    }

    fun startSpeech(fromPara: Int) {
        if (shown.isEmpty()) return
        auto = false
        Speech.play(n, index, shown, fromPara, showTranslated && translated != null)
        panelOpen = true
    }

    // El texto baja solo. Con el dedo en la pantalla (o mientras termina el impulso) espera.
    val px = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(auto) {
        if (!auto) return@LaunchedEffect
        delay(500)
        var last = 0L; var endAt = 0L
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f); last = now
            if (Speech.playing || error.isNotBlank()) { auto = false; break }
            if (loading || sheet.isNotEmpty() || list.isScrollInProgress) { endAt = 0L; continue }
            if (list.canScrollForward) { endAt = 0L; list.dispatchRawDelta(Prefs.autoSpeed * px * dt) }
            else if (endAt == 0L) endAt = now
            else if (now - endAt > 3_000_000_000L) {       // fin del capítulo: un respiro y sigue con el siguiente
                endAt = 0L
                if (index < chapters.size - 1) goChapter(index + 1)
                else if (nextPart != null) { carryAuto = true; goNextPart(nextPart); break }
                else { auto = false; toast(ctx, L("Fin: no hay más capítulos", "The end: no more chapters")) }
            }
        }
    }

    fun flipDay() {
        if (theme.bg.luminance() < 0.5f) { Prefs.setString("readerNight", theme.id); Prefs.setReaderTheme(Prefs.getString("readerDay", "papel")) }
        else { Prefs.setString("readerDay", theme.id); Prefs.setReaderTheme(Prefs.getString("readerNight", "noche")) }
    }
    fun flipTranslation() {
        showTranslated = !showTranslated
        if (Speech.active && Speech.novelKey == key) Speech.pause()
        if (showTranslated && translated == null) scope.launch { translateNow() }
    }
    fun flipAuto() {
        auto = !auto
        if (auto) {
            if (Speech.active && Speech.novelKey == key) Speech.stop()
            bars = false
            toast(ctx, L("Toca el centro para cambiar la velocidad o detenerlo", "Tap the center to change the speed or stop"))
        }
    }
    // Los gestos se escuchan una sola vez; así usan siempre lo que hay ahora en pantalla.
    val nowBars = androidx.compose.runtime.rememberUpdatedState(bars)
    val act = androidx.compose.runtime.rememberUpdatedState<(String) -> Unit> { a ->
        when (a) {
            "nextCh" -> if (index < chapters.size - 1) goChapter(index + 1) else nextPart?.let { goNextPart(it) }
            "prevCh" -> goChapter(index - 1)
            "voice" -> if (speechHere) Speech.toggle() else startSpeech((list.firstVisibleItemIndex - 1).coerceAtLeast(0))
            "auto" -> flipAuto()
            "tr" -> flipTranslation()
            "day" -> flipDay()
        }
    }
    fun readFrom(p: Int) { if (speechHere) Speech.fromParagraph(p) else startSpeech(p); toast(ctx, L("Leyendo desde aquí", "Reading from here")) }
    val held = androidx.compose.runtime.rememberUpdatedState<(androidx.compose.ui.geometry.Offset, Float) -> Unit> { o, d ->
        val y = o.y + list.layoutInfo.viewportStartOffset
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
        val p = (item?.index ?: 0) - 1
        if (item != null && p in shown.indices && !shown[p].startsWith(IMG)) {
            Haptics.tick(ctx)
            if (ReadStyle.hold == "leer") readFrom(p) else {
                val text = shown[p]
                val at = layouts[p]?.takeIf { it.layoutInput.text.text == text }?.getOffsetForPosition(androidx.compose.ui.geometry.Offset(o.x - Prefs.margin * d, y - item.offset)) ?: -1
                val w = if (at < 0) "" else Regex("[\\p{L}\\p{N}]+(?:['’-]\\p{L}+)*").findAll(text).firstOrNull { at >= it.range.first && at <= it.range.last + 1 }?.value.orEmpty()
                word = Triple(w, p, text)
            }
        }
    }

    val font = when (Prefs.fontFamily) { "sans" -> FontFamily.SansSerif; "mono" -> FontFamily.Monospace; else -> Serif }
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        color = theme.fg, fontFamily = font, fontSize = Prefs.fontSize.sp, lineHeight = Prefs.lineHeight.em,
        textAlign = if (Prefs.justify) TextAlign.Justify else TextAlign.Start,
        textIndent = if (Prefs.indent) TextIndent(firstLine = 2.em) else null,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    Box(Modifier.fillMaxSize().background(theme.bg)) {
      // El texto queda grabado para que las barras de cristal lo difuminen.
      val rslot = LocalGlass.current
      if (rslot != null) androidx.compose.runtime.SideEffect { rslot.active = true }
      Box(Modifier.fillMaxSize().then(if (rslot != null) Modifier.layerBackdrop(rslot.layer) else Modifier).background(theme.bg)) {
        if (Prefs.texture) Box(Modifier.fillMaxSize().background(ShaderBrush(ImageShader(paperGrain, TileMode.Repeated, TileMode.Repeated))))

        if (loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading(chapters[index].name) }
        else if (error.isNotBlank()) Column(Modifier.fillMaxSize().statusBarsPadding(), verticalArrangement = Arrangement.Center) {
            ErrorBox(error, "Capítulo: ${chapters[index].path}") { reload++ }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { Nav.back() }) { Text(L("Volver", "Back"), color = theme.fg) }
                if (index < chapters.size - 1) TextButton(onClick = { goChapter(index + 1) }) { Text(L("Siguiente capítulo", "Next chapter"), color = theme.fg) }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().edgeSlide(ReadStyle.edges) { edgeInfo = it }.pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { o ->
                            val h = list.layoutInfo.viewportSize.height.toFloat()
                            when (if (!Prefs.tapZones || nowBars.value) "menu" else ReadStyle.at(o.x / size.width, o.y / size.height)) {
                                "prev" -> scope.launch { list.animateScrollBy(-h * 0.9f) }
                                "next" -> scope.launch { list.animateScrollBy(h * 0.9f) }
                                "none" -> {}
                                "menu" -> bars = !bars
                                else -> { Haptics.tick(ctx); act.value(ReadStyle.at(o.x / size.width, o.y / size.height)) }
                            }
                        },
                        onLongPress = { o -> held.value(o, density) },
                    )
                },
                state = list,
                contentPadding = PaddingValues(start = Prefs.margin.dp, end = Prefs.margin.dp, top = 40.dp, bottom = if (speechHere && panelOpen) 300.dp else 48.dp),
            ) {
                item {
                    Text(L("CAPÍTULO ${index + 1} DE ${chapters.size}", "CHAPTER ${index + 1} OF ${chapters.size}"), Modifier.padding(top = 22.dp),
                        style = SkType.Strap, color = theme.fg.copy(alpha = 0.6f))
                    Text(chapterTitle, Modifier.padding(top = 6.dp, bottom = 22.dp), color = theme.fg,
                        fontFamily = Garamond, fontWeight = FontWeight.Medium, fontSize = (Prefs.fontSize * 1.45f).sp, lineHeight = (Prefs.fontSize * 1.8f).sp)
                    if (translating) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 12.dp), color = theme.accent)
                }
                itemsIndexed(shown) { i, p ->
                    if (p.startsWith(IMG)) {
                        AsyncImage(p.removePrefix(IMG), null, Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.FillWidth)
                    } else {
                        val u = if (speechHere) Speech.current else null
                        val bold = if (ReadStyle.focus == "inicio") remember(p) { ReadStyle.starts(p) } else null
                        val text = buildAnnotatedString {
                            append(p)
                            if (find.isNotEmpty()) Fold.all(p, Fold.fold(find)).forEach { addStyle(SpanStyle(background = theme.accent.copy(alpha = 0.38f)), it.first, it.last + 1) }
                            bold?.forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold), it.first, it.last + 1) }
                            if (u != null && u.para == i && u.end <= p.length) {
                                addStyle(SpanStyle(background = theme.accent.copy(alpha = 0.20f)), u.start, u.end)
                                val ws = Speech.wordStart; val we = Speech.wordEnd
                                if (ws >= u.start && we <= u.end && we > ws)
                                    addStyle(SpanStyle(color = theme.accent, background = theme.accent.copy(alpha = 0.28f), fontWeight = FontWeight.SemiBold), ws, we)
                            }
                        }
                        Text(text, Modifier.fillMaxWidth().padding(bottom = (Prefs.fontSize * Prefs.paraSpacing).dp), style = bodyStyle, onTextLayout = { layouts[i] = it })
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(L("Fin del capítulo", "End of chapter"), color = theme.fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                        Gap(12)
                        if (index < chapters.size - 1) Button(onClick = { goChapter(index + 1) }) {
                            Text(L("Siguiente: ", "Next: ") + chapters[index + 1].name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else if (nextPart != null) Button(onClick = { goNextPart(nextPart) }) {
                            Text(L("Siguiente parte: ", "Next part: ") + nextPart.title, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        } else Text(L("Último capítulo disponible", "Last available chapter"), color = theme.fg)
                        if (index > 0) TextButton(onClick = { goChapter(index - 1) }) { Text(L("Capítulo anterior", "Previous chapter"), color = theme.fg.copy(alpha = 0.75f)) }
                    }
                }
            }
        }
      }

        if (ReadStyle.focus == "regla" && !loading && error.isBlank())
            ReadingRuler(theme.bg, theme.accent, with(androidx.compose.ui.platform.LocalDensity.current) { (Prefs.fontSize * Prefs.lineHeight).sp.toPx() })
        if (edgeInfo.isNotEmpty()) Text(edgeInfo, Modifier.align(Alignment.Center).clip(RoundedCornerShape(20.dp)).background(theme.bg.copy(alpha = 0.94f))
            .border(1.dp, theme.accent.copy(alpha = 0.5f), RoundedCornerShape(20.dp)).padding(horizontal = 22.dp, vertical = 14.dp), color = theme.fg, style = MaterialTheme.typography.titleMedium)

        // Línea de estado discreta (hora, capítulo, avance, batería).
        if (Prefs.showStatus && !bars && !loading) StatusLine(theme, chapterTitle, index + 1, chapters.size,
            list.firstVisibleItemIndex.toFloat() / list.layoutInfo.totalItemsCount.coerceAtLeast(1), Modifier.align(Alignment.BottomCenter))

        // Barra superior
        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides theme.fg) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp).glass(28, frost = 16, tint = theme.bg).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L("Atrás", "Back")) }
                    Column(Modifier.weight(1f)) {
                        Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = if (n.title.length <= 34 && n.title.any { it in 'a'..'z' }) SkType.Page.copy(fontSize = 24.sp, lineHeight = 28.sp)
                                    else MaterialTheme.typography.titleMedium)
                        Text(chapterTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Garamond))
                    }
                    val at = list.firstVisibleItemIndex; val path = chapters[index].path
                    val marked = remember(Marks.ver, at, path) { Marks.of(key).any { it.path == path && it.pos == at } }
                    IconButton(enabled = !loading && shown.isNotEmpty(), onClick = {
                        Haptics.tick(ctx)
                        val on = Marks.flip(key, path, at, shown.drop((at - 1).coerceAtLeast(0)).firstOrNull { !it.startsWith(IMG) }.orEmpty())
                        toast(ctx, if (on) L("Marcador puesto. Los ves en la lista de capítulos.", "Bookmark added. Find it in the chapter list.") else L("Marcador quitado", "Bookmark removed"))
                    }) { Icon(painterResource(if (marked) R.drawable.ic_bookmark_on else R.drawable.ic_bookmark), L("Marcador", "Bookmark"), tint = if (marked) theme.accent else theme.fg) }
                    TextButton(onClick = { flipTranslation() }) { Text(if (showTranslated) L("Original", "Original") else L("Traducir", "Translate"), color = theme.accent) }
                    Box {
                        IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, L("Más opciones", "More options")) }
                        androidx.compose.material3.DropdownMenu(more, { more = false }) {
                            @Composable fun entry(t: String, f: () -> Unit) = androidx.compose.material3.DropdownMenuItem({ Text(t) }, onClick = { more = false; f() })
                            entry(L("Buscar en la novela", "Search in the novel")) { sheet = "buscar" }
                            entry(L("Información del libro", "Book information")) { sheet = "info" }
                            entry(L("Corregir nombres", "Fix names")) { fixing = "" }
                            val src = Sources.get(n.sourceId)
                            if (src != null && src.kind != "local") entry(L("Ver en Google Traductor", "Open in Google Translate")) { ManualTranslate.open(ctx, ManualTranslate.googleWebUrl(src.webUrl(chapters[index].path))) }
                        }
                    }
                }
            }
        }
        // Barra inferior (se oculta mientras el panel de voz está abierto)
        AnimatedVisibility(bars && !(speechHere && panelOpen), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides theme.fg) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp).glass(28, frost = 16, tint = theme.bg)
                    .padding(horizontal = 8.dp, vertical = 6.dp)) {
                    if (auto) Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(L("Velocidad", "Speed"), style = MaterialTheme.typography.labelMedium)
                        Slider(Prefs.autoSpeed, { Prefs.setAutoSpeed(it) }, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 8f..110f)
                        TextButton(onClick = { auto = false }) { Text(L("Detener", "Stop"), color = theme.accent) }
                    }
                    ChapterBar(list, theme.accent, theme.fg, "${index + 1}/${chapters.size}") { auto = false }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = index > 0, onClick = { goChapter(index - 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Anterior", "Previous")) }
                        IconButton(onClick = { sheet = "capitulos" }) { Icon(Icons.AutoMirrored.Filled.List, L("Capítulos", "Chapters")) }
                        IconButton(onClick = {
                            if (speechHere) panelOpen = true else startSpeech((list.firstVisibleItemIndex - 1).coerceAtLeast(0))
                        }) { Icon(painterResource(R.drawable.ic_n_headphones), L("Leer en voz alta", "Read aloud")) }
                        IconButton(onClick = { flipAuto() }) { Icon(painterResource(R.drawable.ic_scroll), L("Desplazamiento automático", "Auto-scroll"), tint = if (auto) theme.accent else theme.fg) }
                        IconButton(onClick = { flipDay() }) { Icon(painterResource(if (theme.bg.luminance() < 0.5f) R.drawable.ic_sun else R.drawable.ic_moon), L("Día / noche", "Day / night")) }
                        IconButton(onClick = { sheet = "ajustes" }) { Icon(Icons.Default.Settings, L("Ajustes de lectura", "Reading settings")) }
                        IconButton(enabled = index < chapters.size - 1, onClick = { goChapter(index + 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Siguiente", "Next")) }
                    }
                }
            }
        }

        // Panel de voz (mientras se lee en voz alta)
        if (Speech.active && Speech.novelKey == key) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                AnimatedVisibility(panelOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    VoicePanel(theme, onVoice = { sheet = "voz" }, onCollapse = { panelOpen = false },
                        onPlayer = { Nav.go(Screen.Player(key)) })
                }
                if (!panelOpen) VoicePill(theme, Modifier.padding(16.dp)) { panelOpen = true }
            }
        }
    }

    word?.let { (w, p, text) ->
        WordSheet(w, onRead = { word = null; readFrom(p) }, onName = { word = null; fixing = w }, onCopy = { word = null; copyText(ctx, "Shorekeeper", text) }) { word = null }
    }
    fixing?.let { w ->
        val before = remember { Names.ver }
        NamesDialog(key, w, shown) { fixing = null; if (Names.ver != before) Speech.renamed(key) }
    }
    if (sheet == "ajustes") {
        ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = { sheet = "" }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.heightIn(max = 620.dp).padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
                TextButton(onClick = { sheet = ""; fixing = "" }) { Text(L("Corregir nombres de esta novela", "Fix names in this novel")) }
                ReaderSettings()
            }
        }
    }
    if (sheet == "voz") {
        ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = { sheet = "" }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            VoiceSettings()
        }
    }
    if (sheet == "capitulos") ChapterSheet(key, chapters, index, onGo = { i, pos -> sheet = ""; if (pos == null) goChapter(i) else goTo(i, pos) }) { sheet = "" }
    if (sheet == "buscar") NovelSearchSheet(n, chapters, showTranslated, "", onGo = { i, pos, w -> sheet = ""; bars = false; find = w; goTo(i, pos) }) { sheet = "" }
    if (sheet == "info") BookInfoSheet(Library.novels[key] ?: n, Library.chapters(key), index, remember(shown) { Pace.count(shown.drop((list.firstVisibleItemIndex - 1).coerceAtLeast(0))) }) { sheet = "" }
}

@Composable
private fun StatusLine(theme: ReadTheme, chapter: String, num: Int, total: Int, frac: Float, modifier: Modifier) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    var battery by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            battery = try { (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) } catch (e: Exception) { -1 }
            delay(30_000)
        }
    }
    Row(modifier.fillMaxWidth().background(theme.bg.copy(alpha = 0.85f)).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val c = theme.fg.copy(alpha = 0.55f)
        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), color = c, fontSize = 11.sp)
        Text("  ·  $chapter", Modifier.weight(1f), color = c, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$num/$total · ${(frac * 100).toInt().coerceIn(0, 100)} %" + (if (battery >= 0) "  ·  $battery %" else ""), color = c, fontSize = 11.sp)
    }
}

/** Píldora flotante cuando el panel de voz está minimizado. */
@Composable
private fun VoicePill(theme: ReadTheme, modifier: Modifier, onExpand: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(30.dp)).background(theme.bg.copy(alpha = 0.92f)).border(1.dp, theme.accent.copy(alpha = 0.5f), RoundedCornerShape(30.dp))
        .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { Speech.toggle() }) {
            Icon(painterResource(if (Speech.playing) R.drawable.ic_n_pause else R.drawable.ic_n_play), null, tint = theme.accent)
        }
        IconButton(onClick = onExpand) { Icon(Icons.Default.KeyboardArrowUp, L("Abrir panel", "Open panel"), tint = theme.fg) }
    }
}

/** Fila de ajuste: etiqueta, valor, barra, restablecer, − y +. */
@Composable
private fun TuneRow(theme: ReadTheme, label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float,
                    onChange: (Float) -> Unit, onDone: () -> Unit, reset: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(76.dp), color = theme.fg, fontSize = 13.sp)
        Text(valueText, Modifier.width(40.dp), color = theme.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Slider(value, onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onDone,
            colors = SliderDefaults.colors(thumbColor = theme.accent, activeTrackColor = theme.accent, inactiveTrackColor = theme.fg.copy(alpha = 0.2f)))
        if (reset != null) IconButton(onClick = { reset(); onDone() }, Modifier.size(32.dp)) {
            Icon(painterResource(R.drawable.ic_n_reset), L("Restablecer", "Reset"), Modifier.size(18.dp), tint = theme.fg.copy(alpha = 0.7f))
        } else Spacer(Modifier.width(32.dp))
        TextButton(onClick = { onChange((value - step).coerceIn(range)); onDone() }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(34.dp)) {
            Text("−", color = theme.fg, fontSize = 18.sp)
        }
        TextButton(onClick = { onChange((value + step).coerceIn(range)); onDone() }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(34.dp)) {
            Text("+", color = theme.fg, fontSize = 18.sp)
        }
    }
}

/** Panel de voz con la estética de Shorekeeper: cristal sobre el texto. */
@Composable
fun VoicePanel(theme: ReadTheme, onVoice: () -> Unit, onCollapse: () -> Unit, onPlayer: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(theme.bg.copy(alpha = 0.94f))
            .border(1.dp, theme.accent.copy(alpha = 0.35f), shape).padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (Speech.playing) theme.accent else theme.fg.copy(alpha = 0.3f)))
            HGap(8)
            Text(
                (when (Speech.engineInUse) {
                    "edge" -> "Edge · " + Prefs.ttsVoice.substringAfterLast('-').removeSuffix("Neural")
                    "piper" -> (Piper.voice(Prefs.piperVoice)?.group ?: "Piper") + " · " + (Piper.VOICES.firstOrNull { it.id == Prefs.piperVoice }?.name ?: "")
                    else -> L("Voz del teléfono", "Phone voice")
                }) +
                    "  ·  " + L("frase ", "sentence ") + "${(Speech.idx + 1).coerceAtMost(Speech.units.size)}/${Speech.units.size}" +
                    (if (Speech.sleepAt > 0) "  ·  ⏲ " + fmtTime(Speech.sleepAt - System.currentTimeMillis()) else if (Speech.sleepEndChapter) "  ·  ⏲ " + L("fin de cap.", "end of ch.") else ""),
                Modifier.weight(1f), color = theme.fg.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onCollapse, Modifier.size(32.dp)) { Icon(Icons.Default.KeyboardArrowDown, L("Minimizar", "Minimize"), tint = theme.fg) }
        }
        if (Speech.status.isNotBlank()) Text(Speech.status, color = theme.accent, fontSize = 12.sp, maxLines = 2)
        if (Speech.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp), color = theme.accent)

        var vol by remember { mutableStateOf(Prefs.ttsVolume.toFloat()) }
        var pitch by remember { mutableStateOf(Prefs.ttsPitch.toFloat()) }
        var rate by remember { mutableStateOf(Prefs.ttsRate) }
        TuneRow(theme, L("Volumen", "Volume"), "${vol.toInt()}", vol, 0f..100f, 5f, { vol = it; Prefs.setTtsVolume(it.toInt()) }, { Speech.settingsChanged() }, null)
        TuneRow(theme, L("Tono", "Pitch"), (if (pitch > 0) "+" else "") + pitch.toInt(), pitch, -50f..50f, 5f,
            { pitch = it; Prefs.setTtsPitch(it.toInt()) }, { Speech.settingsChanged() }) { pitch = 0f; Prefs.setTtsPitch(0) }
        TuneRow(theme, L("Velocidad", "Speed"), fmtSpeed(rate), rate, 0.5f..3f, 0.1f,
            { rate = (it * 20).toInt() / 20f; Prefs.setTtsRate(rate) }, { Speech.settingsChanged() }) { rate = 1f; Prefs.setTtsRate(1f) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val tint = theme.fg
            IconButton(onClick = { Speech.stop() }) { Icon(painterResource(R.drawable.ic_n_stop), L("Detener", "Stop"), tint = tint) }
            IconButton(onClick = { Speech.chapterSkip(-1) }) { Icon(painterResource(R.drawable.ic_n_prev), L("Capítulo anterior", "Previous chapter"), tint = tint) }
            IconButton(onClick = { Speech.skip(-1) }) { Icon(painterResource(R.drawable.ic_n_rew), L("Frase anterior", "Previous sentence"), tint = tint) }
            Box(Modifier.size(54.dp).clip(CircleShape).background(theme.accent).clickable { Speech.toggle() }, contentAlignment = Alignment.Center) {
                Icon(painterResource(if (Speech.playing) R.drawable.ic_n_pause else R.drawable.ic_n_play), null, tint = theme.bg, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = { Speech.skip(1) }) { Icon(painterResource(R.drawable.ic_n_ff), L("Frase siguiente", "Next sentence"), tint = tint) }
            IconButton(onClick = { Speech.chapterSkip(1) }) { Icon(painterResource(R.drawable.ic_n_next), L("Capítulo siguiente", "Next chapter"), tint = tint) }
            IconButton(onClick = onVoice) { Icon(Icons.Default.Settings, L("Voz y temporizador", "Voice and timer"), tint = tint) }
            IconButton(onClick = onPlayer) { Icon(painterResource(R.drawable.ic_n_headphones), L("Modo audiolibro", "Audiobook mode"), tint = tint) }
        }
    }
}

/** Voz, motor, pausa entre frases y temporizador. */
@Composable
fun VoiceSettings() {
    val scope = rememberCoroutineScope()
    var voices by remember { mutableStateOf(EdgeTts.voices) }
    var langFilter by remember { mutableStateOf(Prefs.ttsVoice.substringBefore('-')) }
    var loadingVoices by remember { mutableStateOf(false) }
    LaunchedEffect(Prefs.ttsEngine) {
        if (Prefs.ttsEngine == "edge" && voices === EdgeTts.FALLBACK) {
            loadingVoices = true
            voices = try { EdgeTts.loadVoices() } catch (e: Exception) { EdgeTts.FALLBACK }
            loadingVoices = false
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Text(L("Voz", "Voice"), style = MaterialTheme.typography.titleLarge)
        Gap()
        VoiceFilterSettings()
        Gap(10)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(Prefs.ttsEngine == "edge", { Prefs.setTtsEngine("edge"); Speech.settingsChanged() }, { Text(L("Edge neural (internet)", "Edge neural (online)")) })
            FilterChip(Prefs.ttsEngine == "piper", { Prefs.setTtsEngine("piper"); Speech.settingsChanged() }, { Text(L("Sin internet", "Offline")) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(Prefs.ttsEngine == "system", { Prefs.setTtsEngine("system"); Speech.settingsChanged() }, { Text(L("Voz del teléfono", "Phone voice")) })
        }
        if (Prefs.ttsEngine == "piper") {
            PiperVoices()
        } else Text(if (Prefs.ttsEngine == "edge") L("Voces naturales de Microsoft con resaltado palabra por palabra. Si fallan, sigue la voz del teléfono.",
            "Natural Microsoft voices with word-by-word highlight. If they fail, the phone voice continues.")
        else L("Funciona sin internet. Para cambiar de voz usa los ajustes de texto a voz de Android.", "Works offline. Change the voice in Android's text-to-speech settings."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(12)
        if (Prefs.ttsEngine != "piper") {       // en las voces sin internet, cada voz ya tiene su idioma
        val langs = voices.map { it.locale.substringBefore('-') }.distinct().sortedBy { if (it == "es") "" else if (it == "en") "0" else it }
        Text(L("Idioma de la voz", "Voice language"), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in langs.take(40)) FilterChip(langFilter == l, { langFilter = l }, { Text(langName(l)) })
        }
        }
        if (loadingVoices) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        if (Prefs.ttsEngine == "piper") {
            // la lista de Piper ya se mostró arriba
        } else if (Prefs.ttsEngine == "edge") {
            Gap(6)
            voices.filter { it.locale.startsWith("$langFilter-") }.sortedBy { it.locale + it.name }.forEach { v ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (v.id == Prefs.ttsVoice) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { Prefs.setTtsVoice(v.id); Speech.settingsChanged() }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { Speech.previewVoice(v.id, if (v.locale.startsWith("es")) "Hola, soy ${v.name.substringBefore(' ')}. Así sonará tu novela." else "Hello, this is how your novel will sound.") },
                        Modifier.size(36.dp)) { Icon(painterResource(R.drawable.ic_n_play), L("Escuchar", "Listen"), tint = MaterialTheme.colorScheme.primary) }
                    Text((if (v.gender == "F") "♀ " else "♂ ") + v.name, Modifier.weight(1f))
                    Text(v.locale, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Gap(6)
            Text(L("Idioma: ", "Language: ") + langName(langFilter), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { Prefs.setTtsVoice("$langFilter-"); Speech.settingsChanged() }) { Text(L("Usar este idioma", "Use this language")) }
        }
        TextButton(onClick = {
            Speech.preview(if (langFilter == "es") "Hola, soy la voz de Shorekeeper. Así sonará tu novela." else "Hello, this is how your novel will sound.")
        }) { Text(L("▶ Probar voz", "▶ Test voice")) }

        Gap(12)
        Text(L("Pausa entre frases: ", "Pause between sentences: ") + "${Prefs.ttsPause} ms", style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.ttsPause.toFloat(), { Prefs.setTtsPause(((it / 50).toInt()) * 50) }, valueRange = 0f..1500f)
        SwitchRow(L("Seguir con el siguiente capítulo", "Continue with next chapter"), Prefs.ttsContinue) { Prefs.setTtsContinue(it) }

        Gap(12)
        Text(L("Temporizador para dormir", "Sleep timer"), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(Speech.sleepAt == 0L && !Speech.sleepEndChapter, { Speech.setSleep(0) }, { Text(L("Apagado", "Off")) })
            for (m in listOf(15, 30, 45, 60, 90)) FilterChip(false, { Speech.setSleep(m) }, { Text("$m min") })
            FilterChip(Speech.sleepEndChapter, { Speech.setSleep(-1) }, { Text(L("Fin del capítulo", "End of chapter")) })
        }
        if (Speech.sleepAt > 0) Text(L("Se detiene en ", "Stops in ") + fmtTime(Speech.sleepAt - System.currentTimeMillis()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}

/** Voces Piper: descargar, elegir y borrar. */
@Composable
fun PiperVoices() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Text(L("Voces que funcionan sin internet. Piper: toca ▶ para oír una muestra. Supertonic y Kokoro traen todas sus voces en un solo paquete: descárgalo, toca ▶ para oír cada una tal como es; «Probar voz» usa tu tono y velocidad.",
        "Offline voices. Piper: tap ▶ for a sample. Supertonic and Kokoro ship all their voices in one package: download it, tap ▶ to hear each as it is; \"Test voice\" uses your pitch and speed."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Gap(6)
    Piper.changes.intValue          // se vuelve a dibujar al instalar o borrar una voz
    var lastGroup = ""
    Piper.VOICES.forEach { v ->
        if (v.group != lastGroup) {
            lastGroup = v.group
            Gap(8)
            Text(v.group + when (v.kind) {
                "supertonic" -> L(" · muy natural y rápida, 10 voces en un paquete", " · very natural and fast, 10 voices in one package")
                "kokoro" -> L(" · natural, 2 voces en español en un paquete", " · natural, 2 Spanish voices in one package")
                else -> L(" · una descarga por voz", " · one download per voice")
            }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        val have = Piper.installed(v.id)
        val prog = Piper.progress(v)
        val queued = prog != null && prog < 0f
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (v.id == Prefs.piperVoice && have) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(enabled = have) { Prefs.setPiperVoice(v.id); Speech.settingsChanged() }
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Escuchar la muestra antes de descargar
            if (v.kind == "piper") IconButton(onClick = { Piper.playSample(v) { toast(ctx, L("No se pudo reproducir la muestra", "Couldn't play the sample")) } }) {
                Icon(painterResource(if (Piper.playingSample.value == v.id) R.drawable.ic_n_stop else R.drawable.ic_n_play),
                    L("Escuchar muestra", "Play sample"), tint = MaterialTheme.colorScheme.primary)
            } else if (have) IconButton(onClick = {
                Prefs.setPiperVoice(v.id); Speech.settingsChanged()
                Speech.preview("Hola, soy la voz de Shorekeeper. Así sonará tu novela.", plain = true)
            }) { Icon(painterResource(R.drawable.ic_n_play), L("Probar voz", "Test voice"), tint = MaterialTheme.colorScheme.primary) }
            else Spacer(Modifier.size(48.dp))
            Column(Modifier.weight(1f)) {
                Text((if (v.gender == "F") "♀ " else if (v.gender == "M") "♂ " else "") + v.name)
                Text(langName(v.lang) + " · ~${v.mb} MB" + (if (v.pkg != v.id) L(" (paquete compartido)", " (shared package)") else "") + when {
                    have -> L(" · descargada", " · downloaded")
                    queued -> L(" · en cola", " · queued")
                    else -> ""
                }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (prog != null && prog >= 0f) LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            when {
                queued -> Text(L("En cola", "Queued"), style = MaterialTheme.typography.labelMedium)
                prog != null -> Text("${(prog * 100).toInt()} %", style = MaterialTheme.typography.labelMedium)
                have -> TextButton(onClick = { Piper.delete(v.id) { Speech.settingsChanged() } }) { Text(L("Borrar", "Delete"), color = MaterialTheme.colorScheme.error) }
                else -> TextButton(onClick = {
                    Piper.download(v) {
                        if (Piper.installedVoices().size == 1 || !Piper.installed(Prefs.piperVoice)) { Prefs.setPiperVoice(v.id); Speech.settingsChanged() }
                    }
                    toast(ctx, L("Descarga en segundo plano (mira la notificación)", "Downloading in the background (see notification)"))
                }) { Text(L("Descargar", "Download")) }
            }
        }
    }
    if (Piper.installedVoices().isEmpty()) Text(L("Descarga una voz para leer sin internet. Mientras tanto se usa la voz del teléfono.",
        "Download a voice to read offline. Meanwhile the phone voice is used."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun ReaderSettings() {
    Column(Modifier.fillMaxWidth()) {
        Text(L("Ajustes de lectura", "Reading settings"), style = MaterialTheme.typography.titleLarge)
        Gap(12)
        Text(L("Tema", "Theme"), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (t in READ_THEMES) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(t.bg)
                        .border(if (Prefs.readerTheme == t.id) 3.dp else 1.dp, if (Prefs.readerTheme == t.id) t.accent else Color.Gray.copy(alpha = 0.4f), CircleShape)
                        .clickable { Prefs.setReaderTheme(t.id) }, contentAlignment = Alignment.Center) {
                        Text("Aa", color = t.fg, fontFamily = Serif)
                    }
                    Text(t.name, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        SwitchRow(L("Textura de papel", "Paper texture"), Prefs.texture) { Prefs.setTexture(it) }
        Text(L("Letra", "Font"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label) in listOf("serif" to "Serif (Lora)", "sans" to "Sans", "mono" to "Mono")) FilterChip(Prefs.fontFamily == id, { Prefs.setFontFamily(id) }, { Text(label) })
        }
        Gap()
        Text(L("Tamaño: ", "Size: ") + Prefs.fontSize.toInt(), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.fontSize, { Prefs.setFontSize(it) }, valueRange = 12f..34f)
        Text(L("Interlineado: ", "Line spacing: ") + String.format(Locale.US, "%.1f", Prefs.lineHeight), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.lineHeight, { Prefs.setLineHeight(it) }, valueRange = 1.1f..2.4f)
        Text(L("Espacio entre párrafos", "Paragraph spacing"), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.paraSpacing, { Prefs.setParaSpacing(it) }, valueRange = 0f..1.6f)
        Text(L("Márgenes: ", "Margins: ") + Prefs.margin.toInt(), style = MaterialTheme.typography.labelLarge)
        Slider(Prefs.margin, { Prefs.setMargin(it) }, valueRange = 4f..48f)
        SwitchRow(L("Sangría al inicio del párrafo", "First-line indent"), Prefs.indent) { Prefs.setIndent(it) }
        SwitchRow(L("Texto justificado", "Justified text"), Prefs.justify) { Prefs.setJustify(it) }
        Gap(6)
        Text(L("Brillo", "Brightness"), style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(Prefs.brightness < 0f, { Prefs.setBrightness(if (Prefs.brightness < 0f) 0.5f else -1f) }, { Text(L("Automático", "Auto")) })
            HGap()
            Slider(if (Prefs.brightness < 0f) 0.5f else Prefs.brightness, { Prefs.setBrightness(it) }, Modifier.weight(1f),
                valueRange = 0.02f..1f, enabled = Prefs.brightness >= 0f)
        }
        Gap(6)
        GestureSettings()
        Gap(6)
        SwitchRow(L("Línea de estado (hora, avance, batería)", "Status line (time, progress, battery)"), Prefs.showStatus) { Prefs.setShowStatus(it) }
        SwitchRow(L("Pantalla siempre encendida", "Keep screen on"), Prefs.keepScreenOn) { Prefs.setKeepScreenOn(it) }
        SwitchRow(L("Pasar página con el volumen", "Volume keys scroll"), Prefs.volumeKeys) { Prefs.setVolumeKeys(it) }
        SwitchRow(L("Traducir siempre al abrir", "Always translate"), Prefs.autoTranslate) { Prefs.setAutoTranslate(it) }
        Gap(4)
        Text(L("Consejo: mantén pulsada una palabra para ver qué significa, corregir un nombre o escuchar desde ahí.", "Tip: long-press a word to see its meaning, fix a name or listen from there."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
