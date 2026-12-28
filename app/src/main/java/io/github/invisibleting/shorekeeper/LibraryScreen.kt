package io.github.invisibleting.shorekeeper

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by kept("bib-query") { mutableStateOf("") }
    var searching by kept("bib-searching") { mutableStateOf(false) }
    var category by kept("bib-category") { mutableStateOf("") }
    var filter by kept("bib-filter") { mutableStateOf("all") }    // all | unread | downloaded | new
    var menu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<LibNovel?>(null) }
    // Selección de varias novelas: null = no se está seleccionando.
    var picked by remember { mutableStateOf<Set<String>?>(null) }
    var dropPicked by remember { mutableStateOf(false) }
    var killPicked by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(picked != null) { picked = null }
    var importing by remember { mutableStateOf(false) }
    var importMsg by remember { mutableStateOf("") }
    var foldersOpen by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf("") }
    var pasting by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<String?>(null) }        // grupo de partes abierto
    var grouping by remember { mutableStateOf(false) }
    var covers by remember { mutableStateOf(false) }
    if (covers) PoorCoversDialog { covers = false }
    // Mide las portadas y mejora solas las que se puede.
    LaunchedEffect(Library.novels.size) { withContext(Dispatchers.IO) { CoverCare.tend() } }
    var folderSel by kept("bib-folderSel") { mutableStateOf("") }               // carpeta elegida ("" = ninguna)
    var foldersVer by remember { mutableStateOf(0) }               // sube cuando cambian las carpetas
    var removingFolder by remember { mutableStateOf<LibFolders.Folder?>(null) }
    val libFolders = remember(foldersVer, Library.novels.size) { LibFolders.all() }

    // Se pueden elegir varios archivos a la vez en el selector de Android.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && !importing) {
            importing = true
            scope.launch {
                var ok = 0; var last = ""
                val fails = ArrayList<String>()
                uris.forEachIndexed { i, uri ->
                    importMsg = if (uris.size > 1) L("Importando ${i + 1} de ${uris.size}…", "Importing ${i + 1} of ${uris.size}…") else ""
                    try {
                        val n = withContext(Dispatchers.IO) { Importer.import(ctx, uri) }
                        ok++; last = n.title
                    } catch (e: Throwable) {
                        // Cualquier fallo (incluso de memoria) se muestra aquí en vez de cerrar la app.
                        fails += (e.message ?: e.javaClass.simpleName)
                        ErrorLog.record("Importar", e)
                    }
                }
                if (ok == 1 && fails.isEmpty()) toast(ctx, L("Importado: ", "Imported: ") + last)
                else if (ok > 0) toast(ctx, L("$ok novelas importadas", "$ok novels imported"))
                if (fails.isNotEmpty()) importError = L("No se pudo importar: ", "Couldn't import: ") +
                    (if (fails.size == 1) fails[0] else L("${fails.size} archivos", "${fails.size} files"))
                importMsg = ""; importing = false
            }
        }
    }

    // Importar todos los EPUB, PDF y TXT de una carpeta (y sus subcarpetas).
    fun importFolder(tree: android.net.Uri?) {
        if (importing) { toast(ctx, L("Espera a que termine la importación", "Wait for the import to finish")); return }
        importing = true
        scope.launch {
            importMsg = L("Buscando novelas en la carpeta…", "Looking for novels in the folder…")
            val r = withContext(Dispatchers.IO) {
                // Si la revisión automática de las carpetas sigue en marcha, se espera a que acabe.
                while (FolderImport.busy) kotlinx.coroutines.delay(300)
                FolderImport.scan(ctx, tree) { done, total, name ->
                    importMsg = L("Importando ${done + 1} de $total: ", "Importing ${done + 1} of $total: ") + name
                }
            }
            importMsg = ""; importing = false
            toast(ctx, when {
                r.found == 0 && r.failed > 0 -> L("No se pudo abrir la carpeta. Vuelve a elegirla.", "Couldn't open the folder. Choose it again.")
                r.found == 0 -> L("No hay EPUB, PDF ni TXT en esa carpeta", "No EPUB, PDF or TXT files in that folder")
                r.added == 0 && r.failed == 0 -> L("No hay novelas nuevas en la carpeta", "No new novels in the folder")
                else -> L("${r.added} novelas añadidas", "${r.added} novels added") +
                    (if (r.failed > 0) L(" · ${r.failed} no se pudieron leer", " · ${r.failed} couldn't be read") else "")
            })
        }
    }
    // La carpeta Shorekeeper elegida a mano: así se leen también los archivos que la app no creó
    // (Android solo deja ver por su cuenta los que la app guardó desde que se instaló).
    var askSkFolder by remember { mutableStateOf(false) }
    var skBusy by remember { mutableStateOf(false) }
    val skTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) { FolderImport.add(ctx, tree); FolderImport.forget(tree); foldersVer++; folderSel = "sk"; importFolder(tree) }
    }
    fun refreshShorekeeper() {
        if (skBusy || importing) return
        skBusy = true
        scope.launch {
            Prefs.setString("folderSync", "1"); Prefs.setString("folderSeen", "")
            val n1 = withContext(Dispatchers.IO) { try { FolderSync.scan(ctx) } catch (e: Throwable) { ErrorLog.record("Revisar Shorekeeper", e); 0 } }
            val trees = LibFolders.all().firstOrNull { it.isShorekeeper }?.uris.orEmpty()
            var n2 = 0
            for (t in trees) {
                FolderImport.forget(t)
                n2 += withContext(Dispatchers.IO) { try { FolderImport.scan(ctx, t).added } catch (e: Throwable) { ErrorLog.record("Revisar Shorekeeper", e); 0 } }
            }
            foldersVer++
            skBusy = false
            val total = n1 + n2
            if (trees.isEmpty() && total == 0) askSkFolder = true
            else toast(ctx, if (total > 0) L("$total novelas de la carpeta Shorekeeper", "$total novels from the Shorekeeper folder")
                            else L("No hay archivos nuevos en la carpeta Shorekeeper", "No new files in the Shorekeeper folder"))
        }
    }
    if (askSkFolder) AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = { askSkFolder = false },
        title = { Text(L("Permite leer la carpeta Shorekeeper", "Allow reading the Shorekeeper folder")) },
        text = { Text(L("Android solo deja ver por su cuenta los archivos que Shorekeeper creó desde que se instaló. Para leer los demás (los que copiaste o los de una instalación anterior), elige la carpeta Descargas/Shorekeeper en la siguiente pantalla y toca «Usar esta carpeta». Solo se pide una vez.",
            "Android only lets the app see files Shorekeeper created since it was installed. To read the others, pick Downloads/Shorekeeper on the next screen and tap \"Use this folder\". It's asked only once.")) },
        confirmButton = { TextButton(onClick = {
            askSkFolder = false
            skTreePicker.launch(android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/Shorekeeper"))
        }) { Text(L("Elegir la carpeta", "Choose the folder")) } },
        dismissButton = { TextButton(onClick = { askSkFolder = false }) { Text(L("Ahora no", "Not now")) } },
    )
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) { FolderImport.add(ctx, tree); foldersVer++; importFolder(tree) }
    }

    // Lo que hay en Descargas/Shorekeeper aparece solo en la biblioteca.
    LaunchedEffect(Unit) {
        // Como mucho una vez por minuto: antes se revisaban las carpetas cada vez que se volvía a esta pantalla.
        val now = System.currentTimeMillis()
        if (now - LibFolders.lastAuto < 60_000L) return@LaunchedEffect
        LibFolders.lastAuto = now
        withContext(Dispatchers.IO) { LibFolders.backfill(ctx) }
        val n = withContext(Dispatchers.IO) { FolderSync.scan(ctx) }
        if (n > 0) toast(ctx, L("$n archivos de la carpeta Shorekeeper añadidos", "$n files from the Shorekeeper folder added"))
        // Lo nuevo en las carpetas de novelas que elegiste también entra solo.
        if (FolderImport.folders().isNotEmpty() && !importing) {
            val r = withContext(Dispatchers.IO) { FolderImport.scan(ctx) }
            if (r.added > 0) toast(ctx, L("${r.added} novelas nuevas de tus carpetas", "${r.added} new novels from your folders"))
        }
        // Novelas EPUB que entraron sin portada: se vuelve a buscar en el archivo original.
        withContext(Dispatchers.IO) { try { Importer.repairCovers(ctx) } catch (e: Throwable) { ErrorLog.record("Reparar portadas", e) } }
    }
    val all = Library.novels.values.filter { it.inLibrary }
    val openFolder = libFolders.firstOrNull { it.id == folderSel }
    if (folderSel.isNotEmpty() && openFolder == null) folderSel = ""
    val list = all
        .filter { openFolder == null || it.origin in openFolder.origins }
        .filter { category.isEmpty() || it.category == category }
        .filter { query.isBlank() || it.title.contains(query, true) || it.author.contains(query, true) }
        .filter {
            when (filter) {
                "unread" -> it.unread > 0
                "downloaded" -> it.downloaded > 0
                "new" -> it.newCount > 0
                else -> true
            }
        }
        .let { l ->
            when (Prefs.librarySort) {
                "title" -> l.sortedBy { it.title.lowercase() }
                "added" -> l.sortedByDescending { it.addedAt }
                "unread" -> l.sortedByDescending { it.unread }
                else -> l.sortedByDescending { maxOf(it.lastReadAt, it.addedAt) }
            }
        }

    val grid = kept("biblioteca") { androidx.compose.foundation.lazy.grid.LazyGridState() }
    val density = LocalDensity.current
    val heroH = (LocalConfiguration.current.screenHeightDp * 0.42f).dp
    val heroPx = with(density) { heroH.toPx() }
    // Al bajar, la portada se desvanece y el fondo se atenúa (efecto parallax).
    val groups = Parts.entries(all)
    val entries = Parts.entries(list)
    val recent = groups.map { it.face }.sortedByDescending { maxOf(it.lastReadAt, it.addedAt) }.take(8)
    val chipColors = FilterChipDefaults.filterChipColors(containerColor = glassColor())

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Fixed(Prefs.libraryColumns), Modifier.fillMaxSize(), state = grid,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 0.dp, 12.dp, (if (Speech.active) 170.dp else 104.dp) + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── Portada: Shorekeeper grande con el título encima ──
            item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            PageTitle(L("Biblioteca", "Library"), onArt = Prefs.artBackground)
                            Strapline(L("${groups.size} novelas", "${groups.size} novels"), Modifier.padding(start = 4.dp))
                        }
                      Row(Modifier.glass(24), verticalAlignment = Alignment.CenterVertically) {
                        DayNightButton()
                        IconButton(onClick = { searching = !searching }) { Icon(Icons.Default.Search, L("Buscar", "Search")) }
                        IconButton(onClick = { Downloads.checkNew(); toast(ctx, L("Buscando capítulos nuevos…", "Checking for new chapters…")) }) {
                            Icon(Icons.Default.Refresh, L("Buscar capítulos nuevos", "Check new chapters"))
                        }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, L("Más opciones", "More options")) }
                    DropdownMenu(menu, { menu = false }) {
                        Text(L("Ordenar por", "Sort by"), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                        for ((id, label) in listOf("lastRead" to L("Última lectura", "Last read"), "added" to L("Añadidas", "Added"),
                            "title" to L("Título", "Title"), "unread" to L("Sin leer", "Unread"))) {
                            DropdownMenuItem(text = { Text((if (Prefs.librarySort == id) "✓  " else "     ") + label) },
                                onClick = { Prefs.setLibrarySort(id); menu = false })
                        }
                        HorizontalDivider()
                        Text(L("Columnas", "Columns"), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.padding(horizontal = 8.dp)) {
                            for (c in 2..4) TextButton(onClick = { Prefs.setLibraryColumns(c) }) { Text((if (Prefs.libraryColumns == c) "•" else "") + c) }
                        }
                        HorizontalDivider()
                        if (all.isNotEmpty()) DropdownMenuItem(text = { Text(L("Seleccionar novelas", "Select novels")) }, onClick = { menu = false; picked = emptySet() })
                        DropdownMenuItem(text = { Text(L("Portadas por mejorar", "Covers to improve")) }, onClick = { menu = false; covers = true })
                        DropdownMenuItem(text = { Text(L("Pegar texto para leer o escuchar", "Paste text to read or listen")) }, onClick = {
                            menu = false; pasting = true
                        })
                        DropdownMenuItem(text = { Text(L("Importar archivos (EPUB, TXT o PDF)", "Import files (EPUB, TXT or PDF)")) }, onClick = {
                            menu = false; picker.launch(arrayOf("application/epub+zip", "text/plain", "application/pdf", "application/octet-stream"))
                        })
                        DropdownMenuItem(text = { Text(L("Importar una carpeta de novelas", "Import a folder of novels")) }, onClick = {
                            menu = false
                            try { folderPicker.launch(null) } catch (e: Exception) {
                                importError = L("Este teléfono no tiene selector de carpetas", "This phone has no folder picker")
                                ErrorLog.record("Elegir carpeta", e)
                            }
                        })
                        if (FolderImport.folders().isNotEmpty()) DropdownMenuItem(
                            text = { Text(L("Mis carpetas de novelas (${FolderImport.folders().size})", "My novel folders (${FolderImport.folders().size})")) },
                            onClick = { menu = false; foldersVer++; foldersOpen = true })
                    }
                }
                      }
                    }
                    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        if (searching) {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().glass(16), singleLine = true,
                                placeholder = { Text(L("Buscar en la biblioteca", "Search library")) },
                                shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                trailingIcon = { IconButton(onClick = { query = ""; searching = false }) { Icon(Icons.Default.Clear, null) } })
                            Gap(4)
                        }
                        // Carpetas de cristal (idea de AETHER): filtros y categorías con las portadas asomando.
                        // La carpeta Shorekeeper va primero; mantén pulsada una carpeta para quitarla de la app.
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            libFolders.firstOrNull { it.isShorekeeper }?.let { f ->
                                GlassFolder(f.label, all.filter { it.origin in f.origins }, folderSel == f.id,
                                    onLongClick = { removingFolder = f }) { folderSel = if (folderSel == f.id) "" else f.id; filter = "all"; category = "" }
                            }
                            for ((id, label) in listOf("all" to L("Todas", "All"), "unread" to L("Sin leer", "Unread"),
                                "new" to L("Con nuevos", "With new"), "downloaded" to L("Descargadas", "Downloaded"))) {
                                val inside = all.filter { when (id) { "unread" -> it.unread > 0; "downloaded" -> it.downloaded > 0; "new" -> it.newCount > 0; else -> true } }
                                GlassFolder(label, inside, filter == id && category.isEmpty() && folderSel.isEmpty()) { filter = id; category = ""; folderSel = "" }
                            }
                            for (f in libFolders.filter { !it.isShorekeeper }) {
                                GlassFolder(f.label, all.filter { it.origin in f.origins }, folderSel == f.id,
                                    onLongClick = { removingFolder = f }) { folderSel = if (folderSel == f.id) "" else f.id; filter = "all"; category = "" }
                            }
                            for (c in Prefs.categoryList) {
                                GlassFolder(c, all.filter { it.category == c }, category == c) { category = if (category == c) "" else c; filter = "all"; folderSel = "" }
                            }
                        }
                        // Con la carpeta Shorekeeper abierta: botón para revisarla y detectar lo que ya tiene dentro.
                        if (openFolder?.isShorekeeper == true) {
                            Gap(8)
                            val ps = rememberPress()
                            Row(Modifier.fillMaxWidth().pressSwell(ps).glass(20).pressRipple(ps).clickable { refreshShorekeeper() }
                                .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (skBusy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Refresh, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(if (skBusy) L("Revisando la carpeta…", "Checking the folder…") else L("Revisar la carpeta Shorekeeper", "Check the Shorekeeper folder"),
                                        style = MaterialTheme.typography.titleSmall)
                                    Text(L("Detecta los EPUB, PDF y TXT que ya están dentro", "Finds the EPUB, PDF and TXT already inside"),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Gap(6)
                    }
                }
            }
            if (importing) item(span = { GridItemSpan(maxLineSpan) }) { Loading(importMsg.ifBlank { L("Importando…", "Importing…") }) }
            if (importError.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(importError) { importError = "" } }
            if (list.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        if (all.isEmpty()) L("Tu biblioteca está vacía", "Your library is empty") else L("Nada por aquí", "Nothing here"),
                        if (all.isEmpty()) L("Busca novelas en Explorar, pega un enlace o importa un EPUB.", "Find novels in Browse, paste a link or import an EPUB.")
                        else if (openFolder != null) L("Esta carpeta no tiene novelas en la biblioteca. Mantenla pulsada para quitarla.",
                            "This folder has no novels in the library. Long-press it to remove it.")
                        else L("Prueba con otro filtro.", "Try another filter."),
                    ) {
                        if (all.isEmpty()) Button(onClick = { Nav.tab = 2 }) { Text(L("Ir a Explorar", "Go to Browse")) }
                    }
                }
            } else {
                if (recent.isNotEmpty() && filter == "all" && query.isBlank() && category.isEmpty() && folderSel.isEmpty())
                    item(span = { GridItemSpan(maxLineSpan) }, key = "carrusel") { RecentCarousel(recent) }
                if (groups.size >= 8 && filter == "all" && query.isBlank() && category.isEmpty() && folderSel.isEmpty())
                    item(span = { GridItemSpan(maxLineSpan) }, key = "estante") {
                        CurvedShelf(L("Recién añadidas", "Recently added"), L("A tu colección", "To your collection"),
                            groups.map { it.face }.sortedByDescending { it.addedAt }.take(12))
                    }
                item(span = { GridItemSpan(maxLineSpan) }, key = "todas") {
                    Column(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Strapline(L("Tu colección", "Your collection"))
                        Text(openFolder?.let { L("Carpeta ", "Folder ") + it.label } ?: L("Todas tus novelas", "All your novels"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    }
                }
                items(entries, key = { it.key }) { e ->
                    if (!e.single) { GroupTile(e, picked, Modifier.animateItem()) {
                        val keys = e.parts.map { it.key }.toSet()
                        picked?.let { s -> Haptics.tick(ctx); picked = if (s.containsAll(keys)) s - keys else s + keys } ?: run { opened = e.key }
                    }; return@items }
                    val n = e.parts[0]
                    val sel = picked
                    fun toggle() { Haptics.tick(ctx); picked = picked.orEmpty().let { if (n.key in it) it - n.key else it + n.key } }
                    Column(Modifier.animateItem().clip(RoundedCornerShape(12.dp)).combinedClickable(
                        onClick = { if (sel != null) toggle() else Nav.openNovel(n.sourceId, n.path, n.title, n.cover) },
                        onLongClick = { if (sel != null) toggle() else selected = n },
                    )) {
                        Box {
                            Cover(n.cover, n.title, Modifier.fillMaxWidth().then(if (sel != null && n.key !in sel) Modifier.graphicsLayer { alpha = 0.55f } else Modifier))
                            ReadStrip(n.lastChapter + 1, n.total, Modifier.align(Alignment.BottomCenter))
                            if (sel != null) SelectMark(n.key in sel, Modifier.align(Alignment.TopEnd).padding(6.dp))
                            Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (n.newCount > 0) Badge("+${n.newCount}", MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary)
                                if (n.unread > 0) Badge("${n.unread}")
                                if (n.downloaded > 0) Badge("↓${n.downloaded}", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Text(n.title, Modifier.padding(top = 4.dp).fillMaxWidth().glass(8).padding(horizontal = 6.dp, vertical = 3.dp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        picked?.let { sel ->
            SelectBar(sel.size, list.isNotEmpty() && list.all { it.key in sel }, Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = if (Speech.active) 160.dp else 94.dp),
                onAll = { picked = if (list.all { it.key in sel }) emptySet() else sel + list.map { it.key } },
                onGroup = { grouping = true }, onRemove = { dropPicked = true }, onDelete = { killPicked = true }, onClose = { picked = null })
        }
    }
    opened?.let { id -> Parts.entries(all).firstOrNull { it.key == id && !it.single }?.let { e -> GroupDialog(e) { opened = null } } }
    if (grouping) GroupNameDialog(picked.orEmpty(), { grouping = false }) { grouping = false; picked = null }
    val sel = picked?.toList().orEmpty()
    if (dropPicked && sel.isNotEmpty()) AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = { dropPicked = false },
        title = { Text(L("¿Quitar ${sel.size} novelas de la app?", "Remove ${sel.size} novels from the app?")) },
        text = { Text(L("Desaparecen de Shorekeeper con su progreso y sus capítulos guardados. Los archivos del teléfono NO se borran.",
            "They disappear from Shorekeeper with their progress and saved chapters. Files on the phone are NOT deleted.")) },
        confirmButton = { TextButton(onClick = {
            if (Speech.novelKey in sel) Speech.stop()
            Library.removeAll(sel); dropPicked = false; picked = null
            toast(ctx, L("${sel.size} novelas quitadas", "${sel.size} novels removed"))
        }) { Text(L("Quitar", "Remove"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { dropPicked = false }) { Text(L("Cancelar", "Cancel")) } })
    if (killPicked && sel.isNotEmpty()) DeleteForeverFlow(sel) { killPicked = false; picked = null }

    selected?.let { n -> NovelOptionsDialog(n, onSelectMany = { selected = null; picked = setOf(n.key) }) { selected = null } }
    removingFolder?.let { f ->
        val count = all.count { it.origin in f.origins && it.sourceId == "local" }
        var withNovels by remember(f.id) { mutableStateOf(true) }
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { removingFolder = null },
            title = { Text(L("¿Quitar la carpeta «${f.label}»?", "Remove the \"${f.label}\" folder?")) },
            text = {
                Column {
                    Text(L("Solo desaparece de Shorekeeper. Los archivos NO se borran de tu teléfono." +
                            (if (f.isShorekeeper) " Puedes volver a activarla en Ajustes." else " Puedes volver a añadirla cuando quieras."),
                        "It only disappears from Shorekeeper. The files are NOT deleted from your phone." +
                            (if (f.isShorekeeper) " You can turn it back on in Settings." else " You can add it again any time.")))
                    if (count > 0) Row(Modifier.padding(top = 10.dp).clickable { withNovels = !withNovels }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(withNovels, { withNovels = it })
                        Text(L("Quitar también sus $count novelas de la biblioteca", "Also remove its $count novels from the library"))
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                LibFolders.remove(ctx, f, withNovels && count > 0)
                if (folderSel == f.id) folderSel = ""
                removingFolder = null; foldersVer++
                toast(ctx, L("Carpeta quitada de la app", "Folder removed from the app"))
            }) { Text(L("Quitar", "Remove"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removingFolder = null }) { Text(L("Cancelar", "Cancel")) } },
        )
    }
    if (foldersOpen) {
        var folders by remember { mutableStateOf(FolderImport.folders()) }
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { foldersOpen = false },
            title = { Text(L("Carpetas de novelas", "Novel folders")) },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    Text(L("Los EPUB, PDF y TXT nuevos que pongas en estas carpetas aparecen solos al abrir la Biblioteca.",
                        "New EPUB, PDF and TXT files you put in these folders appear when you open the Library."),
                        style = MaterialTheme.typography.bodySmall)
                    Gap(8)
                    if (folders.isEmpty()) Text(L("No hay carpetas.", "No folders."))
                    for (f in folders) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(FolderImport.label(f), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            TextButton(onClick = { foldersOpen = false; importFolder(f) }) { Text(L("Revisar", "Scan")) }
                            TextButton(onClick = {
                                val lf = LibFolders.all().firstOrNull { f.toString() in it.origins }
                                foldersOpen = false
                                if (lf != null) removingFolder = lf else { FolderImport.remove(ctx, f); foldersVer++ }
                            }) { Text(L("Quitar", "Remove")) }
                        }
                    }
                    Gap(4)
                    Text(L("Quitar una carpeta solo la saca de la app: los archivos siguen en tu teléfono.", "Removing a folder only takes it out of the app: the files stay on your phone."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    foldersOpen = false
                    try { folderPicker.launch(null) } catch (e: Exception) { ErrorLog.record("Elegir carpeta", e) }
                }) { Text(L("Añadir carpeta", "Add folder")) }
            },
            dismissButton = { TextButton(onClick = { foldersOpen = false }) { Text(L("Cerrar", "Close")) } },
        )
    }
    if (pasting) {
        var title by remember { mutableStateOf("") }
        var text by remember { mutableStateOf("") }
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { pasting = false },
            title = { Text(L("Pegar texto", "Paste text")) },
            text = {
                Column {
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Título (opcional)", "Title (optional)")) })
                    Gap(6)
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(240.dp), label = { Text(L("Texto", "Text")) })
                    Text(L("Se guarda en tu biblioteca; ábrelo y toca los audífonos para escucharlo.", "It's saved to your library; open it and tap the headphones to listen."),
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    try {
                        val n = Importer.importPasted(title.trim(), text)
                        pasting = false
                        Nav.openNovel(n.sourceId, n.path, n.title, n.cover)
                    } catch (e: Exception) { importError = e.message ?: "error" }
                }) { Text(L("Guardar", "Save")) }
            },
            dismissButton = { TextButton(onClick = { pasting = false }) { Text(L("Cancelar", "Cancel")) } },
        )
    }
}

/** «Continuar leyendo»: portadas en un carrusel que gira en 3D al deslizar, con puntitos de posición. */
@Composable
private fun RecentCarousel(items: List<LibNovel>) {
    val pager = rememberPagerState { items.size }
    val scope = rememberCoroutineScope()
    val hctx = LocalContext.current
    LaunchedEffect(pager) {
        var first = true
        snapshotFlow { pager.currentPage }.collect { if (!first) Haptics.tick(hctx); first = false }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Strapline(L("Donde te quedaste", "Where you left off"))
        Text(L("Continuar leyendo", "Continue reading"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Gap(10)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Más pequeña que antes (−25 %): muchas portadas traen poca calidad y en grande se veían borrosas.
            val card = (maxWidth * 0.465f).coerceAtMost(225.dp)
            val side = ((maxWidth - card) / 2).coerceAtLeast(0.dp)
            HorizontalPager(pager, Modifier.fillMaxWidth().edgeGlass(pager, edge = 0.13f, pull = 0.45f, lift = 0.08f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = side, vertical = 8.dp),
                // La lista puede cambiar de tamaño mientras el carrusel se arma: nunca se pide una que ya no existe.
                pageSpacing = 4.dp, beyondViewportPageCount = 2, key = { items.getOrNull(it)?.key ?: "vacía$it" }) { page ->
                val n = items.getOrNull(page) ?: return@HorizontalPager
                Column(Modifier.width(card).graphicsLayer {
                    val d = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-2f, 2f)
                    val ad = kotlin.math.abs(d).coerceAtMost(1f)
                    rotationY = d * 42f
                    cameraDistance = 10f * density
                    val sc = 1f - 0.18f * ad
                    scaleX = sc; scaleY = sc
                    alpha = 1f - 0.4f * ad
                    translationX = d * size.width * 0.32f
                }.clip(RoundedCornerShape(14.dp)).clickable {
                    if (pager.currentPage != page) scope.launch { pager.animateScrollToPage(page) }
                    else if (n.lastChapter >= 0) Nav.go(Screen.Reader(n.key, n.lastChapter))
                    else Nav.openNovel(n.sourceId, n.path, n.title, n.cover)
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(n.cover, n.title, Modifier.fillMaxWidth(), corner = 14)
                    Column(Modifier.padding(top = 6.dp).fillMaxWidth().glass(10).padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(n.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                        val ch = Library.chapters(n.key).getOrNull(n.lastChapter)?.name
                        Text(ch ?: L("Sin empezar", "Not started"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (items.size > 1) {
            Gap(10)
            Row(Modifier.glass(10).padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                for (i in items.indices) {
                    val sel = pager.currentPage == i
                    val w by animateDpAsState(if (sel) 18.dp else 6.dp, label = "punto")
                    Box(Modifier.width(w).height(6.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)))
                }
            }
        }
    }
}

/** Opciones al mantener pulsada una novela. */
@Composable
fun NovelOptionsDialog(n: LibNovel, onSelectMany: (() -> Unit)? = null, onDismiss: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(false) }
    if (search) { CoverSearchDialog(n) { search = false; onDismiss() }; return }
    if (forever) { DeleteForeverFlow(listOf(n.key)) { forever = false; onDismiss() }; return }
    val ctx = LocalContext.current
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) try {
            val f = java.io.File(Library.dir(n.key), "cover_custom_${System.currentTimeMillis()}.jpg")
            Library.dir(n.key).listFiles()?.filter { it.name.startsWith("cover_custom") }?.forEach { it.delete() }
            ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            Library.update(n.key) { it.copy(cover = android.net.Uri.fromFile(f).toString()) }
            onDismiss()
        } catch (e: Exception) { toast(ctx, e.message ?: "error") }
    }
    AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = onDismiss,
        title = { Text(n.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (Prefs.categoryList.isNotEmpty()) {
                    Text(L("Categoría", "Category"), style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(n.category.isEmpty(), { Library.update(n.key) { it.copy(category = "") } }, { Text(L("Ninguna", "None")) })
                        for (c in Prefs.categoryList) FilterChip(n.category == c, { Library.update(n.key) { it.copy(category = c) } }, { Text(c) })
                    }
                    Gap()
                }
                TextButton(onClick = { search = true }) { Text(L("Buscar una portada mejor en internet", "Find a better cover online")) }
                TextButton(onClick = { coverPicker.launch("image/*") }) { Text(L("Cambiar portada por una imagen tuya", "Change cover to your own image")) }
                TextButton(onClick = { Library.update(n.key) { it.copy(cover = "sk:shorekeeper") }; onDismiss() }) {
                    Text(L("Usar la portada de Shorekeeper", "Use the Shorekeeper cover"))
                }
                TextButton(onClick = { Library.setRead(n.key, Library.chapters(n.key).indices.toList(), true); onDismiss() }) {
                    Text(L("Marcar todo como leído", "Mark all as read"))
                }
                TextButton(onClick = { Library.setRead(n.key, Library.chapters(n.key).indices.toList(), false); onDismiss() }) {
                    Text(L("Marcar todo como no leído", "Mark all as unread"))
                }
                if (n.downloaded > 0) TextButton(onClick = { Library.deleteDownloads(n.key); onDismiss() }) {
                    Text(if (n.sourceId == "local") L("Borrar traducciones guardadas", "Clear saved translations") else L("Borrar capítulos y traducciones guardadas", "Clear saved chapters and translations"))
                }
                if (n.group == "-") TextButton(onClick = { Library.update(n.key) { it.copy(group = "") }; onDismiss() }) { Text(L("Volver a juntar con sus otras partes", "Join with its other parts again")) }
                if (onSelectMany != null) TextButton(onClick = onSelectMany) { Text(L("Seleccionar varias novelas", "Select several novels")) }
                TextButton(onClick = { confirmDelete = true }) {
                    Text(if (n.sourceId == "local") L("Quitar de la app (no borra el archivo)", "Remove from the app (keeps the file)")
                        else L("Quitar de la biblioteca", "Remove from library"), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = { forever = true }) {
                    Text(L("Eliminar para siempre (también el archivo)", "Delete forever (the file too)"), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("Cerrar", "Close")) } },
    )
    if (confirmDelete) AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = { confirmDelete = false },
        title = { Text(L("¿Quitar «${n.title}»?", "Remove \"${n.title}\"?")) },
        text = { Text(if (n.sourceId == "local")
            L("Solo desaparece de Shorekeeper (y su progreso de lectura). El archivo sigue en tu teléfono y no vuelve a aparecer solo; puedes importarlo de nuevo cuando quieras.",
                "It only disappears from Shorekeeper (with its reading progress). The file stays on your phone and won't come back by itself; you can import it again any time.")
            else L("Se borran también sus capítulos descargados y el progreso de lectura. No se puede deshacer.",
            "Its downloaded chapters and reading progress are deleted too. This can't be undone.")) },
        confirmButton = { TextButton(onClick = { Library.remove(n.key); confirmDelete = false; onDismiss() }) {
            Text(L("Quitar", "Remove"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(L("Cancelar", "Cancel")) } },
    )
}


/** Marca de una portada al seleccionar varias. */
@Composable
private fun SelectMark(on: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Box(modifier.size(26.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (on) c.primary else Color.Black.copy(alpha = 0.45f))
        .border(1.5.dp, if (on) c.onPrimary.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.8f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        if (on) Icon(Icons.Default.Check, L("Seleccionada", "Selected"), Modifier.size(18.dp), tint = c.onPrimary)
    }
}

/** Barra de abajo mientras se seleccionan novelas. */
@Composable
private fun SelectBar(count: Int, everything: Boolean, modifier: Modifier, onAll: () -> Unit, onGroup: () -> Unit, onRemove: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface.copy(alpha = 0.96f)).border(1.dp, c.primary.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
        .clickable(interactionSource = null, indication = null) { }.padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Clear, L("Cancelar la selección", "Cancel selection")) }
            Text(when (count) { 0 -> L("Toca las novelas", "Tap the novels"); 1 -> L("1 seleccionada", "1 selected"); else -> L("$count seleccionadas", "$count selected") },
                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (count > 1) TextButton(onClick = onGroup) { Text(L("Agrupar", "Group")) }
            TextButton(onClick = onAll) { Text(if (everything) L("Ninguna", "None") else L("Todas", "All")) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(enabled = count > 0, onClick = onRemove) { Text(L("Quitar de la app", "Remove from app")) }
            TextButton(enabled = count > 0, onClick = onDelete) { Text(L("Eliminar para siempre", "Delete forever"), color = if (count > 0) c.error else Color.Unspecified) }
        }
    }
}

/** Carpeta de cristal: hasta tres portadas asomando por arriba, el nombre en mayúsculas y cuántas hay. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun GlassFolder(label: String, novels: List<LibNovel>, selected: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val lift by animateFloatAsState(if (selected) 1f else 0f, Fluid.bouncy(), label = "carpeta")
    Box(Modifier.width(156.dp).height(142.dp).combinedClickable(interactionSource = null, indication = null,
        onLongClick = onLongClick?.let { lc -> { Haptics.tick(ctx); lc() } }, onClick = { Haptics.tick(ctx); onClick() })) {
        // Portadas que asoman por arriba, abanicadas; al elegir la carpeta suben un poco.
        val shown = novels.take(3)
        val mid = (shown.size - 1) / 2f
        shown.forEachIndexed { i, n ->
            Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).width(64.dp)
                .graphicsLayer {
                    rotationZ = (i - mid) * 10f * (1f + 0.3f * lift)
                    translationX = (i - mid) * 36f * density
                    translationY = ((kotlin.math.abs(i - mid)) * 6f - 10f * lift) * density
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                }) {
                Cover(n.cover, n.title, Modifier.fillMaxWidth(), corner = 7, label = false)
            }
        }
        // El frente de la carpeta
        val ps = rememberPress()
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(62.dp).pressSwell(ps).glass(18).pressRipple(ps)
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
            .padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.Bottom) {
            Text(label.uppercase(), style = SkType.Strap.copy(fontSize = 10.5.sp, letterSpacing = 1.6.sp), maxLines = 1,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(L("${novels.size} novelas", "${novels.size} novels"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = Garamond),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Estante horizontal: las portadas que llegan al borde se doblan en 3D, como en AETHER. */
@Composable
private fun CurvedShelf(title: String, strap: String, items: List<LibNovel>) {
    val state = kept("estante") { androidx.compose.foundation.lazy.LazyListState() }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Strapline(strap)
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Gap(10)
        androidx.compose.foundation.lazy.LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp), modifier = Modifier.fillMaxWidth().edgeGlass(state)) {
            items(items.size, key = { items[it].key }) { i ->
                val n = items[i]
                Column(Modifier.width(112.dp).graphicsLayer {
                    val info = state.layoutInfo
                    val it = info.visibleItemsInfo.firstOrNull { v -> v.index == i }
                    if (it != null && !edgeGlassOn) {
                        val end = info.viewportEndOffset.toFloat(); val start = info.viewportStartOffset.toFloat()
                        val right = ((it.offset + it.size - end) / it.size).coerceIn(0f, 1f)
                        val left = ((start - it.offset) / it.size).coerceIn(0f, 1f)
                        cameraDistance = 8f * density
                        when {
                            right > 0f -> { transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f); rotationY = -62f * right; alpha = 1f - 0.4f * right }
                            left > 0f -> { transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f); rotationY = 62f * left; alpha = 1f - 0.4f * left }
                            else -> { rotationY = 0f; alpha = 1f }
                        }
                    }
                }.clip(RoundedCornerShape(12.dp)).clickable { Nav.openNovel(n.sourceId, n.path, n.title, n.cover) }) {
                    Cover(n.cover, n.title, Modifier.fillMaxWidth(), corner = 12)
                    Text(n.title.uppercase(), Modifier.padding(top = 5.dp), style = SkType.Strap.copy(fontSize = 9.sp, letterSpacing = 1.sp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

/** Varias partes de una novela en un solo sitio: la portada delante y las demás asomando detrás. */
/** Barrita de avance al pie de la portada. Sin empezar no se dibuja. */
@Composable
private fun ReadStrip(at: Int, total: Int, modifier: Modifier) {
    if (at <= 0 || total <= 0) return
    Box(modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 7.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.Black.copy(alpha = 0.55f))) {
        Box(Modifier.fillMaxWidth((at / total.toFloat()).coerceIn(0.03f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupTile(e: ShelfEntry, picked: Set<String>?, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val on = picked != null && e.parts.all { it.key in picked }
    val cover = CoverCare.best(e.parts)
    Column(modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onClick)) {
        Box(Modifier.then(if (picked != null && !on) Modifier.graphicsLayer { alpha = 0.55f } else Modifier)) {
            for (i in 2 downTo 1) if (e.parts.size > i) Box(Modifier.matchParentSize().padding(start = (i * 5).dp, bottom = (i * 5).dp).clip(RoundedCornerShape(10.dp))
                .background(c.primaryContainer).border(1.dp, Color.White.copy(alpha = 0.45f - 0.12f * i), RoundedCornerShape(10.dp)))
            Cover(cover, e.title, Modifier.fillMaxWidth().padding(top = 10.dp, end = 10.dp).border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(10.dp)))
            ReadStrip(e.parts.sumOf { if (it.total > 0 && it.unread == 0) it.total else it.lastChapter + 1 }, e.parts.sumOf { it.total }, Modifier.align(Alignment.BottomCenter).padding(end = 10.dp))
            if (picked != null) SelectMark(on, Modifier.align(Alignment.TopEnd).padding(6.dp))
            Row(Modifier.padding(start = 5.dp, top = 15.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Badge(L("${e.parts.size} partes", "${e.parts.size} parts"))
                e.parts.sumOf { it.newCount }.let { if (it > 0) Badge("+$it", c.secondary, c.onSecondary) }
            }
        }
        Text(e.title, Modifier.padding(top = 4.dp).fillMaxWidth().glass(8).padding(horizontal = 6.dp, vertical = 3.dp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
    }
}

/** Las partes de una novela, con su avance. */
@Composable
private fun GroupDialog(e: ShelfEntry, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var options by remember { mutableStateOf<LibNovel?>(null) }
    options?.let { n -> NovelOptionsDialog(n) { options = null }; return }
    fun read(n: LibNovel) { onDismiss(); Nav.go(Screen.Reader(n.key, n.lastChapter.coerceAtLeast(0))) }
    // Si la última que leíste ya está terminada, se sigue con la que viene.
    val at = e.latest.let { n -> if (n.total > 0 && n.unread == 0) Parts.next(n.key) ?: n else n }
    AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = onDismiss,
        title = { Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                for ((i, n) in e.parts.withIndex()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onDismiss(); Nav.openNovel(n.sourceId, n.path, n.title, n.cover) }
                    .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(n.cover, n.title, Modifier.width(42.dp), corner = 6, label = false)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(L("Parte ${i + 1}", "Part ${i + 1}") + n.title.removePrefix(e.title).trim().let { if (it.isNotEmpty() && it != n.title) " · $it" else "" },
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(when { n.total > 0 && n.unread == 0 -> L("Terminada", "Finished"); n.lastChapter >= 0 -> L("Capítulo ${n.lastChapter + 1} de ${n.total}", "Chapter ${n.lastChapter + 1} of ${n.total}")
                            else -> L("Sin empezar · ${n.total} capítulos", "Not started · ${n.total} chapters") }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { options = n }) { Icon(Icons.Default.MoreVert, L("Opciones de esta parte", "Options for this part")) }
                }
            }
        },
        confirmButton = { if (Library.chapters(at.key).isNotEmpty()) Button(onClick = { read(at) }) { Text(if (e.parts.any { it.lastChapter >= 0 }) L("Continuar", "Continue") else L("Empezar", "Start")) } },
        dismissButton = { TextButton(onClick = { Parts.separate(e.parts.map { it.key }); onDismiss(); toast(ctx, L("Partes separadas", "Parts separated")) }) { Text(L("Separar", "Separate")) } },
    )
}

@Composable
private fun GroupNameDialog(keys: Set<String>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf(keys.mapNotNull { Library.novels[it] }.minByOrNull { it.title.length }?.let { Parts.split(it.title).first }.orEmpty()) }
    AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = onDismiss,
        title = { Text(L("Agrupar ${keys.size} novelas", "Group ${keys.size} novels")) },
        text = { Column {
            Text(L("Se verán como una sola y al terminar una seguirá la otra, en orden de título.", "They'll show as one, and when one ends the next follows, in title order."), style = MaterialTheme.typography.bodyMedium)
            Gap(8)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Nombre", "Name")) })
        } },
        confirmButton = { Button(enabled = name.isNotBlank(), onClick = { Parts.join(keys, name); onDone() }) { Text(L("Agrupar", "Group")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Cancelar", "Cancel")) } },
    )
}
