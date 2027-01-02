package io.github.invisibleting.shorekeeper

import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import io.github.invisibleting.shorekeeper.glass.backdrop.backdrops.layerBackdrop
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NovelScreen(sourceId: String, path: String, title0: String, cover0: String?, collect: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = novelKey(sourceId, path)
    val src = Sources.get(sourceId)
    val novel = Library.novels[key]
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(0) }      // fuerza recargar la lista de capítulos
    var expanded by kept("expanded") { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var descending by kept("descending") { mutableStateOf(false) }
    var showDownload by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var collectAsked by kept("collectAsked") { mutableStateOf(false) }
    var showMp3 by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<Int>()) }
    val list = kept("lista") { androidx.compose.foundation.lazy.LazyListState() }

    suspend fun load() {
        if (src == null) { error = L("La fuente «$sourceId» no está instalada", "Source \"$sourceId\" is not installed"); return }
        loading = true; error = ""; progress = ""
        try {
            val d = src.details(path) { progress = it }
            Library.upsert(sourceId, path, d)
            version++
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
            ErrorLog.record("Novela $path", e)
        }
        loading = false
    }

    LaunchedEffect(key) {
        if (novel == null || Library.chapters(key).isEmpty()) load()
        Library.clearNew(key)
    }

    LaunchedEffect(key, Library.novels[key]?.title) {
        val nn = Library.novels[key]
        Recents.addNovel(sourceId, path, nn?.title ?: title0, nn?.cover ?: cover0)
    }
    val chapters = remember(key, version, Library.novels[key]) { Library.chapters(key) }
    val n = Library.novels[key]
    val title = n?.title ?: title0
    val cover = n?.cover ?: cover0
    val order = if (descending) chapters.indices.reversed().toList() else chapters.indices.toList()
    val next = n?.let { if (it.lastChapter >= 0) it.lastChapter else chapters.indexOfFirst { c -> !c.read }.coerceAtLeast(0) } ?: 0

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Portada desenfocada como fondo de la cabecera.
        // La portada de la novela, grande y difuminada, es el fondo de su ficha; se mueve al bajar (parallax).
        val gslot = LocalGlass.current
        if (gslot != null) androidx.compose.runtime.SideEffect { gslot.active = true }
      Box(Modifier.fillMaxSize().then(if (gslot != null) Modifier.layerBackdrop(gslot.layer) else Modifier).background(MaterialTheme.colorScheme.background)) {
        val bgMod = Modifier.fillMaxSize().graphicsLayer {
            val off = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 900f
            translationY = -off * 0.25f - Live.ty * 18f
            translationX = -Live.tx * 18f
            scaleX = 1.2f; scaleY = 1.2f
        }
        val strong = if (android.os.Build.VERSION.SDK_INT >= 31) 0.75f else 0.4f
        if (!cover.isNullOrBlank()) AsyncImage(cover, null, bgMod.blur(36.dp).alpha(if (isDark()) strong else strong * 0.8f), contentScale = ContentScale.Crop)
        else androidx.compose.foundation.Image(painterResource(Live.art), null, bgMod.alpha(0.5f), contentScale = ContentScale.Crop)
        val bgc = MaterialTheme.colorScheme.background
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to bgc.copy(alpha = 0.15f), 0.35f to bgc.copy(alpha = 0.35f), 1f to bgc.copy(alpha = 0.8f))))
      }
        TiltListener()
        LiveLayer(isDark())

        Column(Modifier.fillMaxSize()) {
            if (selection.isNotEmpty()) {
                BackBar(L("${selection.size} seleccionados", "${selection.size} selected")) {
                    TextButton(onClick = { Library.setRead(key, selection, true); selection = emptySet(); version++ }) { Text(L("Leído", "Read")) }
                    TextButton(onClick = { Library.setRead(key, selection, false); selection = emptySet(); version++ }) { Text(L("No leído", "Unread")) }
                    TextButton(onClick = { n?.let { Downloads.download(it, selection.sorted()) }; selection = emptySet() }) { Text("↓") }
                }
            } else BackBar("", "") {
                IconButton(onClick = { scope.launch { load() } }) { Icon(Icons.Default.Refresh, L("Actualizar", "Refresh")) }
                if (src != null && src.kind != "local") IconButton(onClick = {
                    val url = src.webUrl(path)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$title\n$url"), title))
                }) { Icon(Icons.Default.Share, L("Compartir", "Share")) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, L("Más opciones", "More options")) }
                    DropdownMenu(menu, { menu = false }) {
                        if (src != null && src.kind != "local") DropdownMenuItem(text = { Text(L("Abrir en el navegador", "Open in browser")) }, onClick = {
                            menu = false
                            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src.webUrl(path)))) } catch (e: Exception) { toast(ctx, e.message ?: "") }
                        })
                        DropdownMenuItem(text = { Text(L("Recopilar y traducir (EPUB, PDF o DOCX)", "Collect and translate (EPUB, PDF or DOCX)")) }, onClick = { menu = false; showExport = true })
                        DropdownMenuItem(text = { Text(L("Crear audiolibro (MP3/M4A)", "Create audiobook (MP3/M4A)")) }, onClick = { menu = false; showMp3 = true })
                        ManualTranslate.lastOf(key)?.let { j ->
                            DropdownMenuItem(text = { Text(L("Importar traducción de Google", "Import Google translation")) }, onClick = {
                                menu = false; ManualTranslate.job = j })
                        }
                        DropdownMenuItem(text = { Text(L("Marcar todo como leído", "Mark all as read")) }, onClick = {
                            menu = false; Library.setRead(key, chapters.indices.toList(), true); version++ })
                        if ((n?.downloaded ?: 0) > 0) DropdownMenuItem(text = { Text(if (n?.sourceId == "local") L("Borrar traducciones guardadas", "Clear saved translations") else L("Borrar descargas y traducciones", "Delete downloads and translations")) }, onClick = {
                            menu = false; Library.deleteDownloads(key); version++ })
                        DropdownMenuItem(text = { Text(L("Copiar enlace", "Copy link")) }, onClick = {
                            menu = false; copyText(ctx, "link", src?.webUrl(path) ?: path) })
                    }
                }
            }

            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 90.dp)) {
                // Cabecera al estilo de AETHER: portada grande al centro, nombre caligráfico y datos en mayúsculas espaciadas.
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth(0.56f).graphicsLayer {
                            shadowElevation = 28.dp.toPx(); shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp); clip = false
                        }) { Cover(cover, title, Modifier.fillMaxWidth(), corner = 18) }
                        Gap(16)
                        Strapline((src?.name ?: sourceId) + (if (!n?.status.isNullOrBlank()) " · ${n!!.status}" else ""))
                        Gap(4)
                        NovelName(title)
                        if (!n?.author.isNullOrBlank()) Text(n!!.author, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Garamond,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Gap(6)
                        Strapline(L("${chapters.size} capítulos", "${chapters.size} chapters") +
                            (if ((n?.downloaded ?: 0) > 0) L(" · ${n!!.downloaded} descargados", " · ${n!!.downloaded} downloaded") else ""))
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val inLib = n?.inLibrary == true
                        OutlinedButton(onClick = {
                            if (n != null) {
                                Library.setInLibrary(key, !inLib)
                                toast(ctx, if (!inLib) L("Añadida a la biblioteca", "Added to library") else L("Quitada de la biblioteca", "Removed from library"))
                            }
                        }, enabled = n != null, contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Icon(if (inLib) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, Modifier.size(18.dp)); HGap(6)
                            Text(if (inLib) L("En biblioteca", "In library") else L("Añadir", "Add"))
                        }
                        Button(onClick = { if (chapters.isNotEmpty()) Nav.go(Screen.Reader(key, next.coerceIn(0, chapters.size - 1))) },
                            enabled = chapters.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); HGap(6)
                            Text(if ((n?.lastChapter ?: -1) >= 0) L("Continuar", "Continue") else L("Empezar a leer", "Start reading"), maxLines = 1)
                        }
                        OutlinedButton(onClick = { if (n != null && chapters.isNotEmpty()) Nav.go(Screen.Player(key)) }, enabled = chapters.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Icon(painterResource(R.drawable.ic_n_headphones), L("Escuchar", "Listen"), Modifier.size(18.dp))
                        }
                    }
                }
                if (!n?.genres.isNullOrBlank()) item {
                    Text(n!!.genres.split(',', '·', '|').map { it.trim() }.filter { it.isNotEmpty() }.take(8).joinToString("  ·  ").uppercase(),
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), style = SkType.Strap.copy(lineHeight = 18.sp),
                        color = MaterialTheme.colorScheme.primary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                if (!n?.summary.isNullOrBlank()) item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).glass(20).padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(n!!.summary, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Garamond))
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                            Text(if (expanded) L("Ver menos", "Less") else L("Ver más", "More"))
                        }
                    }
                }
                if (loading) item { Loading(progress.ifBlank { L("Cargando la novela…", "Loading novel…") }) }
                if (error.isNotBlank()) item { ErrorBox(error, "Fuente: $sourceId\nRuta: $path") { scope.launch { load() } } }
                if (chapters.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Strapline(L("Índice", "Contents"))
                            Text(L("Capítulos", "Chapters"), style = MaterialTheme.typography.headlineSmall)
                        }
                        TextButton(onClick = { showDownload = true }) { Text(L("Descargar", "Download")) }
                        TextButton(onClick = { descending = !descending }) { Text(if (descending) "↓ 9-1" else "↑ 1-9") }
                    }
                    Gap(4)
                }
                itemsIndexed(order, key = { _, i -> i }) { _, i ->
                    val c = chapters[i]
                    val sel = i in selection
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                            .background(if (sel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else glassColor().copy(alpha = 0.45f))
                            .combinedClickable(
                                onClick = { if (selection.isNotEmpty()) selection = if (sel) selection - i else selection + i else Nav.go(Screen.Reader(key, i)) },
                                onLongClick = { selection = selection + i },
                            )
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = if (c.read) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (i == n?.lastChapter) FontWeight.SemiBold else FontWeight.Normal)
                            if (c.date.isNotBlank()) Text(c.date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (c.isNew) Badge(L("Nuevo", "New"), MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary)
                        if (c.downloaded) Icon(Icons.Default.Check, L("Descargado", "Downloaded"), Modifier.padding(start = 6.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    if (showDownload && n != null) {
        val unreadIdx = chapters.indices.filter { !chapters[it].read }
        val fromNext = (next until chapters.size).toList()
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { showDownload = false },
            title = { Text(L("Descargar capítulos", "Download chapters")) },
            text = {
                Column {
                    Text(L("Se descargan en segundo plano con notificación de progreso. Así puedes leer sin conexión.",
                        "They download in the background with a progress notification, for offline reading."), style = MaterialTheme.typography.bodySmall)
                    Gap()
                    for ((label, idx) in listOf(
                        L("Los próximos 10", "Next 10") to fromNext.take(10),
                        L("Los próximos 50", "Next 50") to fromNext.take(50),
                        L("Todos los no leídos (${unreadIdx.size})", "All unread (${unreadIdx.size})") to unreadIdx,
                        L("Todos (${chapters.size})", "All (${chapters.size})") to chapters.indices.toList(),
                    )) {
                        TextButton(onClick = {
                            val t = Downloads.download(n, idx)
                            toast(ctx, if (t == null) L("Ya estaban descargados", "Already downloaded") else L("Descarga iniciada", "Download started"))
                            showDownload = false
                        }) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDownload = false }) { Text(L("Cerrar", "Close")) } },
        )
    }

    // Desde el navegador («¿Recopilar esta novela?» → Sí): la hoja se abre sola en cuanto hay capítulos.
    if (collect && !collectAsked && n != null && chapters.isNotEmpty()) { collectAsked = true; showExport = true }
    if (showExport && n != null && chapters.isNotEmpty()) ExportDialog(n, chapters.size) { showExport = false }
    if (showMp3 && n != null && chapters.isNotEmpty()) Mp3Dialog(n, chapters.size, next) { showMp3 = false }
}

/**
 * Recopilar y traducir, como en Quetzal: una hoja que sube desde abajo con el enlace, el título,
 * cuántos capítulos hay, «Desde» y «Hasta» por nombre de capítulo, atajos, traducir sí/no y el formato.
 * «Más» guarda lo menos usado: elegir capítulos a mano y traducir con Google a mano.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ExportDialog(n: LibNovel, total: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val chs = remember(n.key, total) { Library.chapters(n.key) }
    val link = remember(n.key) { Sources.get(n.sourceId)?.takeIf { it.kind != "local" }?.webUrl(n.path).orEmpty() }
    var format by remember { mutableStateOf(Prefs.getString("exportFormat", "epub")) }
    var a by remember { mutableStateOf(0) }
    var b by remember { mutableStateOf(minOf(total, 100) - 1) }
    var translate by remember { mutableStateOf(Prefs.getString("exportTranslate", "0") == "1") }
    var manual by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(false) }      // con Google dentro de la app, sin subir archivos
    var redo by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<Int>()) }
    var picking by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf("") }      // "from" | "to"
    var more by remember { mutableStateOf(false) }
    if (picking) ChapterPicker(n, picked, onDone = { picked = it; picking = false }, onDismiss = { picking = false })
    if (choosing.isNotEmpty()) ChapterChooser(chs, if (choosing == "from") a else b,
        if (choosing == "from") L("Desde el capítulo", "From chapter") else L("Hasta el capítulo", "To chapter"),
        onPick = { i -> if (choosing == "from") { a = i; if (b < i) b = i } else { b = i; if (a > i) a = i }; choosing = "" },
        onDismiss = { choosing = "" })
    val lo = minOf(a, b); val hi = maxOf(a, b)
    val count = if (picked.isNotEmpty()) picked.size else hi - lo + 1
    fun start(queued: Boolean) {
        Prefs.setString("exportFormat", format); Prefs.setString("exportTranslate", if (translate) "1" else "0")
        if (redo && translate && !manual) Library.deleteTranslations(n.key,
            (if (picked.isNotEmpty()) picked.toList() else (lo..hi).toList()).mapNotNull { chs.getOrNull(it)?.path }, Prefs.targetLang)
        Exporter.export(n, lo, hi, format, translate && !manual, manual = manual, pick = picked.takeIf { it.isNotEmpty() }?.sorted(), queued = queued,
            engine = if (page) "pagina" else Prefs.translator)
        toast(ctx, if (queued) L("Añadida a la cola (mira Actividad)", "Added to the queue (see Activity)") else L("Recopilación iniciada (mira Actividad)", "Started (see Activity)"))
        onDismiss()
    }
    androidx.compose.material3.ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(painterResource(R.drawable.ic_mark), null, Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Text("SHOREKEEPER", style = SkType.Strap.copy(fontSize = 18.sp, letterSpacing = 3.sp), color = MaterialTheme.colorScheme.primary)
            }
            Gap(10)
            if (link.isNotBlank()) Text(link, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            Gap(6)
            Text(n.title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Gap(4)
            Text(L("$total capítulos encontrados · $count seleccionados", "$total chapters found · $count selected"), style = MaterialTheme.typography.bodyLarge)
            Gap(12)
            if (picked.isNotEmpty()) {
                androidx.compose.material3.OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth()) {
                    Text(L("${picked.size} capítulos elegidos a mano · cambiar", "${picked.size} chapters picked by hand · change"))
                }
                TextButton(onClick = { picked = emptySet() }) { Text(L("Volver a desde – hasta", "Back to from – to")) }
            } else {
                Text(L("Desde el capítulo", "From chapter"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChapterField(chs.getOrNull(lo)?.name ?: "${lo + 1}") { choosing = "from" }
                Gap(10)
                Text(L("Hasta el capítulo", "To chapter"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChapterField(chs.getOrNull(hi)?.name ?: "${hi + 1}") { choosing = "to" }
                Gap(12)
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(L("Atajos:", "Shortcuts:"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val next = (n.lastChapter + 1).coerceIn(0, total - 1)
                    val opts = buildList {
                        add(L("Todos", "All") to (0 to total - 1))
                        for (k in listOf(20, 50, 100, 200, 500)) if (k < total) add("1-$k" to (0 to k - 1))
                        if (n.lastChapter >= 0 && next < total - 1) add(L("Siguientes 100", "Next 100") to (next to minOf(total - 1, next + 99)))
                    }
                    for ((label, r) in opts) FilterChip(lo == r.first && hi == r.second, { a = r.first; b = r.second }, { Text(label) })
                }
            }
            Gap(14)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (manual) L("Traducir con Google (a mano)", "Translate with Google (by hand)") else if (page) L("Traducir todo con Google", "Translate everything with Google") else L("Traducir capítulos", "Translate chapters"),
                        style = MaterialTheme.typography.titleMedium)
                    Text(L("Idioma: ", "Language: ") + langName(Prefs.targetLang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(translate || manual, { translate = it; if (!it) { manual = false; page = false } })
            }
            if (translate && !manual) {
                Gap(6)
                if (page) Text(L("Google traduce los capítulos como una página web, dentro de la app. Es rápido y no hay que subir ni descargar archivos.",
                    "Google translates the chapters like a web page, inside the app. It's fast, with no files to upload or download."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) else TranslatorPicker()
                SwitchRow(L("Volver a traducir lo ya traducido", "Translate again what's already translated"), redo,
                    L("Úsalo si cambiaste de traductor y quieres rehacer esos capítulos.", "Use it if you changed translators and want those chapters redone.")) { redo = it }
            }
            if (manual) Text(L("Se crea un DOCX para subir a Google Traductor → Documentos; luego importas el traducido y se convierte a ${format.uppercase()}.",
                "Creates a DOCX to upload to Google Translate → Documents; then import the translated file and it becomes ${format.uppercase()}."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(12)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (f in listOf("docx", "pdf", "epub")) FilterChip(format == f, { format = f }, { Text(f.uppercase()) },
                    leadingIcon = if (format == f) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null)
            }
            Gap(16)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton(onClick = { more = true }) { Text(L("Más", "More")) }
                    DropdownMenu(more, { more = false }) {
                        DropdownMenuItem(text = { Text(L("Elegir capítulos a mano", "Pick chapters by hand")) }, onClick = { more = false; picking = true })
                        DropdownMenuItem(text = { Text(if (page) L("Elegir otro traductor", "Choose another translator") else L("Traducir todo con Google (sin subir archivos)", "Translate everything with Google (no uploads)")) },
                            onClick = { more = false; page = !page; if (page) { manual = false; translate = true } })
                        DropdownMenuItem(text = { Text(if (manual) L("Traducir automáticamente", "Translate automatically") else L("Traducir con Google a mano (DOCX)", "Translate with Google by hand (DOCX)")) },
                            onClick = { more = false; manual = !manual; if (manual) { translate = true; page = false } })
                    }
                }
                TextButton(onClick = { start(queued = true) }) { Text(L("A la cola", "Queue")) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) }
                androidx.compose.material3.Button(onClick = { start(queued = false) }) { Text(L("Empezar", "Start")) }
            }
        }
    }
}

@Composable
private fun ChapterField(text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp))
        .border(1.dp, MaterialTheme.colorScheme.outline, androidx.compose.foundation.shape.RoundedCornerShape(28.dp))
        .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** Lista de capítulos con buscador para elegir «desde» o «hasta» (rápida aunque haya miles). */
@Composable
private fun ChapterChooser(chs: List<ChapterState>, current: Int, title: String, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, chs) { chs.indices.filter { query.isBlank() || chs[it].name.contains(query, true) || (it + 1).toString() == query.trim() } }
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize().padding(16.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true,
                    placeholder = { Text(L("Buscar por nombre o número", "Search by name or number")) })
                androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f), state = state) {
                    items(shown.size, key = { shown[it] }) { k ->
                        val i = shown[k]
                        Text("${i + 1}. ${chs[i].name}", Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .background(if (i == current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
                            .clickable { onPick(i) }.padding(horizontal = 12.dp, vertical = 12.dp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(L("Cancelar", "Cancel")) }
            }
        }
    }
}

@Composable
private fun Mp3Dialog(n: LibNovel, total: Int, next: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var from by remember { mutableStateOf((next + 1).toString()) }
    var to by remember { mutableStateOf(minOf(next + 10, total).toString()) }
    var translate by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf(Prefs.ttsEngine.takeIf { it in listOf("edge", "piper", "system") } ?: "edge") }
    AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = onDismiss,
        title = { Text(L("Crear audiolibro", "Create audiobook")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(L("Voz", "Voice"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(engine == "edge", { engine = "edge" }, { Text("Edge") })
                    FilterChip(engine == "piper", { engine = "piper" }, { Text(L("Sin internet", "Offline")) })
                    FilterChip(engine == "system", { engine = "system" }, { Text(L("Teléfono", "Phone")) })
                }
                Text(AudioExport.engineName(engine) + " · " + when (engine) {
                    "edge" -> L("archivos MP3, necesita internet.", "MP3 files, needs internet.")
                    "piper" -> if (Piper.installed(Prefs.piperVoice)) L("archivos M4A, sin internet.", "M4A files, offline.")
                               else L("⚠ esa voz no está descargada: bájala en el lector → audífonos → ⚙.", "⚠ that voice isn't downloaded: get it in reader → headphones → ⚙.")
                    else -> L("archivos M4A, sin internet.", "M4A files, offline.")
                } + L(" La voz se cambia en el lector → audífonos → ⚙.", " Change the voice in reader → headphones → ⚙."),
                    style = MaterialTheme.typography.bodySmall)
                Gap()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(from, { from = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(L("Desde", "From")) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(to, { to = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(L("Hasta", "To")) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Gap()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("Traducir a ", "Translate to ") + langName(Prefs.targetLang), Modifier.weight(1f))
                    Switch(translate, { translate = it })
                }
                if (translate) TranslatorPicker()
                Text(L("Se guarda en Descargas/Shorekeeper/Audio, un archivo por capítulo.", "Saved to Downloads/Shorekeeper/Audio, one file per chapter."),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = (from.toIntOrNull() ?: 1) - 1
                val b = (to.toIntOrNull() ?: total) - 1
                AudioExport.export(n, minOf(a, b), maxOf(a, b), translate, engine)
                toast(ctx, L("Creando audiolibro (mira Actividad)", "Creating audiobook (see Activity)"))
                onDismiss()
            }) { Text(L("Crear", "Create")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) } },
    )
}

@Suppress("unused")
@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected, onClick); Text(label) }
}


/**
 * Elegir capítulos a mano, como en Quetzal: toca para marcar o desmarcar; mantén pulsado uno y luego
 * otro para marcar todos los de en medio. Arriba: todos, ninguno, invertir, solo descargados y sin leer.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChapterPicker(n: LibNovel, initial: Set<Int>, onDone: (Set<Int>) -> Unit, onDismiss: () -> Unit) {
    val chs = remember(n.key) { Library.chapters(n.key) }
    var sel by remember { mutableStateOf(initial) }
    var anchor by remember { mutableStateOf(-1) }
    var query by remember { mutableStateOf("") }
    val shown = remember(query, chs) { chs.indices.filter { query.isBlank() || chs[it].name.contains(query, true) || (it + 1).toString() == query.trim() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize().padding(12.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Strapline(L("Exportar", "Export"))
                Text(L("Elige los capítulos", "Choose the chapters"), style = MaterialTheme.typography.headlineSmall)
                Text(L("${sel.size} de ${chs.size} elegidos · mantén pulsado uno y luego otro para marcar los de en medio",
                    "${sel.size} of ${chs.size} chosen · long-press one, then another, to mark everything between"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Gap(6)
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.AssistChip({ sel = chs.indices.toSet() }, { Text(L("Todos", "All")) })
                    androidx.compose.material3.AssistChip({ sel = emptySet() }, { Text(L("Ninguno", "None")) })
                    androidx.compose.material3.AssistChip({ sel = chs.indices.toSet() - sel }, { Text(L("Invertir", "Invert")) })
                    androidx.compose.material3.AssistChip({ sel = chs.indices.filter { Library.isDownloaded(n.key, chs[it].path) }.toSet() }, { Text(L("Solo descargados", "Downloaded only")) })
                    androidx.compose.material3.AssistChip({ sel = chs.indices.filter { !chs[it].read }.toSet() }, { Text(L("Sin leer", "Unread")) })
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp), singleLine = true,
                    placeholder = { Text(L("Buscar capítulo o número", "Search chapter or number")) })
                androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f)) {
                    items(shown.size, key = { shown[it] }) { k ->
                        val i = shown[k]
                        val on = i in sel
                        Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .background(if (i == anchor) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                            .combinedClickable(
                                onClick = { sel = if (on) sel - i else sel + i },
                                onLongClick = {
                                    if (anchor < 0) { anchor = i; sel = sel + i }
                                    else { val a = minOf(anchor, i); val b = maxOf(anchor, i); sel = sel + (a..b); anchor = -1 }
                                })
                            .padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(on, { sel = if (it) sel + i else sel - i })
                            Text("${i + 1}. ${chs[i].name}", Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium)
                            if (Library.isDownloaded(n.key, chs[i].path)) Text("↓", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 6.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) }
                    androidx.compose.material3.Button(onClick = { onDone(sel) }, enabled = sel.isNotEmpty()) { Text(L("Listo (${sel.size})", "Done (${sel.size})")) }
                }
            }
        }
    }
}
