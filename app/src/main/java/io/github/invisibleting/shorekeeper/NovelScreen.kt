package io.github.invisibleting.shorekeeper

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
fun NovelScreen(sourceId: String, path: String, title0: String, cover0: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = novelKey(sourceId, path)
    val src = Sources.get(sourceId)
    val novel = Library.novels[key]
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(0) }      // fuerza recargar la lista de capítulos
    var expanded by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var descending by remember { mutableStateOf(false) }
    var showDownload by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showMp3 by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<Int>()) }
    val list = rememberLazyListState()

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
      Box(Modifier.fillMaxSize().then(if (gslot != null) Modifier.layerBackdrop(gslot.backdrop) else Modifier).background(MaterialTheme.colorScheme.background)) {
        val bgMod = Modifier.fillMaxSize().graphicsLayer {
            val off = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 900f
            translationY = -off * 0.25f - Live.ty * 18f
            translationX = -Live.tx * 18f
            scaleX = 1.2f; scaleY = 1.2f
        }
        val strong = if (android.os.Build.VERSION.SDK_INT >= 31) 0.75f else 0.4f
        if (!cover.isNullOrBlank()) AsyncImage(cover, null, bgMod.blur(36.dp).alpha(if (isDark()) strong else strong * 0.8f), contentScale = ContentScale.Crop)
        else androidx.compose.foundation.Image(painterResource(R.drawable.fondo), null, bgMod.alpha(0.5f), contentScale = ContentScale.Crop)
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
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(menu, { menu = false }) {
                        if (src != null && src.kind != "local") DropdownMenuItem(text = { Text(L("Abrir en el navegador", "Open in browser")) }, onClick = {
                            menu = false
                            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src.webUrl(path)))) } catch (e: Exception) { toast(ctx, e.message ?: "") }
                        })
                        DropdownMenuItem(text = { Text(L("Exportar EPUB / PDF / DOCX", "Export EPUB / PDF / DOCX")) }, onClick = { menu = false; showExport = true })
                        DropdownMenuItem(text = { Text(L("Crear audiolibro (MP3/M4A)", "Create audiobook (MP3/M4A)")) }, onClick = { menu = false; showMp3 = true })
                        ManualTranslate.last[key]?.let { j ->
                            DropdownMenuItem(text = { Text(L("Importar traducción de Google", "Import Google translation")) }, onClick = {
                                menu = false; ManualTranslate.job = j })
                        }
                        DropdownMenuItem(text = { Text(L("Marcar todo como leído", "Mark all as read")) }, onClick = {
                            menu = false; Library.setRead(key, chapters.indices.toList(), true); version++ })
                        if ((n?.downloaded ?: 0) > 0) DropdownMenuItem(text = { Text(L("Borrar descargas", "Delete downloads")) }, onClick = {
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
                        }, enabled = n != null) {
                            Icon(if (inLib) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, Modifier.size(18.dp)); HGap(6)
                            Text(if (inLib) L("En biblioteca", "In library") else L("Añadir", "Add"))
                        }
                        Button(onClick = { if (chapters.isNotEmpty()) Nav.go(Screen.Reader(key, next.coerceIn(0, chapters.size - 1))) },
                            enabled = chapters.isNotEmpty(), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); HGap(6)
                            Text(if ((n?.lastChapter ?: -1) >= 0) L("Continuar", "Continue") else L("Empezar a leer", "Start reading"), maxLines = 1)
                        }
                        OutlinedButton(onClick = { if (n != null && chapters.isNotEmpty()) Nav.go(Screen.Player(key)) }, enabled = chapters.isNotEmpty()) {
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
        AlertDialog(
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

    if (showExport && n != null && chapters.isNotEmpty()) ExportDialog(n, chapters.size) { showExport = false }
    if (showMp3 && n != null && chapters.isNotEmpty()) Mp3Dialog(n, chapters.size, next) { showMp3 = false }
}

@Composable
private fun ExportDialog(n: LibNovel, total: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var format by remember { mutableStateOf("epub") }
    var from by remember { mutableStateOf("1") }
    var to by remember { mutableStateOf(total.toString()) }
    var mode by remember { mutableStateOf("none") }   // none | auto | manual
    var choose by remember { mutableStateOf(false) }   // false = desde–hasta · true = elegir a mano
    var picked by remember { mutableStateOf(setOf<Int>()) }
    var picking by remember { mutableStateOf(false) }
    if (picking) ChapterPicker(n, picked, onDone = { picked = it; picking = false }, onDismiss = { picking = false })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("Exportar", "Export")) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in listOf("epub", "pdf", "docx")) FilterChip(format == f, { format = f }, { Text(f.uppercase()) })
                }
                Gap()
                Text(L("Capítulos", "Chapters"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!choose, { choose = false }, { Text(L("Desde – hasta", "From – to")) })
                    FilterChip(choose, { choose = true; if (picked.isEmpty()) picking = true }, { Text(L("Elegir a mano", "Pick by hand")) })
                }
                Gap(4)
                if (!choose) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(from, { from = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(L("Desde", "From")) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(to, { to = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text(L("Hasta", "To")) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number))
                } else androidx.compose.material3.OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth()) {
                    Text(if (picked.isEmpty()) L("Elegir capítulos", "Choose chapters") else L("${picked.size} capítulos elegidos · cambiar", "${picked.size} chapters chosen · change"))
                }
                Gap()
                Text(L("Traducción a ", "Translation to ") + langName(Prefs.targetLang), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(mode == "none", { mode = "none" }, { Text(L("No", "No")) })
                    FilterChip(mode == "auto", { mode = "auto" }, { Text(L("Automática", "Automatic")) })
                    FilterChip(mode == "manual", { mode = "manual" }, { Text("Google (manual)") })
                }
                if (mode == "manual") Text(L("Se crea un DOCX para subir a Google Traductor → Documentos; luego importas el traducido y se convierte a ${format.uppercase()}.",
                    "Creates a DOCX to upload to Google Translate → Documents; then import the translated file and it becomes ${format.uppercase()}."),
                    style = MaterialTheme.typography.bodySmall)
                Gap(4)
                Text(L("Los capítulos que falten se descargan primero. Se guarda en Descargas/Shorekeeper.",
                    "Missing chapters are downloaded first. Saved to Downloads/Shorekeeper."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (choose && picked.isEmpty()) { picking = true; return@TextButton }
                val a = (from.toIntOrNull() ?: 1) - 1
                val b = (to.toIntOrNull() ?: total) - 1
                Exporter.export(n, minOf(a, b), maxOf(a, b), format, mode == "auto", manual = mode == "manual",
                    pick = if (choose) picked.sorted() else null)
                toast(ctx, L("Exportación iniciada (mira Actividad)", "Export started (see Activity)"))
                onDismiss()
            }) { Text(L("Exportar", "Export")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) } },
    )
}

@Composable
private fun Mp3Dialog(n: LibNovel, total: Int, next: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var from by remember { mutableStateOf((next + 1).toString()) }
    var to by remember { mutableStateOf(minOf(next + 10, total).toString()) }
    var translate by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf(Prefs.ttsEngine.takeIf { it in listOf("edge", "piper", "system") } ?: "edge") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("Crear audiolibro", "Create audiobook")) },
        text = {
            Column {
                Text(L("Voz", "Voice"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(engine == "edge", { engine = "edge" }, { Text("Edge") })
                    FilterChip(engine == "piper", { engine = "piper" }, { Text("Piper") })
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
