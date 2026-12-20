package io.github.invisibleting.shorekeeper

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }    // all | unread | downloaded | new
    var menu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<LibNovel?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf("") }
    var pasting by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                try {
                    val n = withContext(Dispatchers.IO) { Importer.import(ctx, uri) }
                    toast(ctx, L("Importado: ", "Imported: ") + n.title)
                } catch (e: Throwable) {
                    // Cualquier fallo (incluso de memoria) se muestra aquí en vez de cerrar la app.
                    importError = L("No se pudo importar: ", "Couldn't import: ") + (e.message ?: e.javaClass.simpleName)
                    ErrorLog.record("Importar", e)
                }
                importing = false
            }
        }
    }

    // Lo que hay en Descargas/Shorekeeper aparece solo en la biblioteca.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val n = withContext(Dispatchers.IO) { FolderSync.scan(ctx) }
        if (n > 0) toast(ctx, L("$n archivos de la carpeta Shorekeeper añadidos", "$n files from the Shorekeeper folder added"))
    }
    val all = Library.novels.values.filter { it.inLibrary }
    val list = all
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

    Column(Modifier.fillMaxSize()) {
      Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).glass().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(L("Buscar en la biblioteca", "Search library")) },
                    shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    trailingIcon = { IconButton(onClick = { query = ""; searching = false }) { Icon(Icons.Default.Clear, null) } })
            } else {
                Column(Modifier.weight(1f)) {
                    Text(L("Biblioteca", "Library"), style = MaterialTheme.typography.headlineMedium)
                    Text(L("${all.size} novelas", "${all.size} novels"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DayNightButton()
                IconButton(onClick = { searching = true }) { Icon(Icons.Default.Search, L("Buscar", "Search")) }
                IconButton(onClick = { Downloads.checkNew(); toast(ctx, L("Buscando capítulos nuevos…", "Checking for new chapters…")) }) {
                    Icon(Icons.Default.Refresh, L("Buscar capítulos nuevos", "Check new chapters"))
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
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
                    DropdownMenuItem(text = { Text(L("Pegar texto para leer o escuchar", "Paste text to read or listen")) }, onClick = {
                        menu = false; pasting = true
                    })
                    DropdownMenuItem(text = { Text(L("Importar EPUB, TXT o PDF", "Import EPUB, TXT or PDF")) }, onClick = {
                        menu = false; picker.launch(arrayOf("application/epub+zip", "text/plain", "application/pdf", "application/octet-stream"))
                    })
                }
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label) in listOf("all" to L("Todas", "All"), "unread" to L("Sin leer", "Unread"),
                "new" to L("Con nuevos", "With new"), "downloaded" to L("Descargadas", "Downloaded"))) {
                FilterChip(filter == id, { filter = id }, { Text(label) })
            }
            if (Prefs.categoryList.isNotEmpty()) {
                Text("|", Modifier.align(Alignment.CenterVertically), color = MaterialTheme.colorScheme.outline)
                FilterChip(category.isEmpty(), { category = "" }, { Text(L("Todas las categorías", "All categories")) })
                for (c in Prefs.categoryList) FilterChip(category == c, { category = if (category == c) "" else c }, { Text(c) })
            }
        }
      }

        if (importing) Loading(L("Importando…", "Importing…"))
        if (importError.isNotBlank()) ErrorBox(importError) { importError = "" }

        if (list.isEmpty()) {
            EmptyState(
                if (all.isEmpty()) L("Tu biblioteca está vacía", "Your library is empty") else L("Nada por aquí", "Nothing here"),
                if (all.isEmpty()) L("Busca novelas en Explorar, pega un enlace o importa un EPUB.", "Find novels in Browse, paste a link or import an EPUB.")
                else L("Prueba con otro filtro.", "Try another filter."),
            ) {
                if (all.isEmpty()) Button(onClick = { Nav.tab = 1 }) { Text(L("Ir a Explorar", "Go to Browse")) }
            }
        } else {
            // Botón «Continuar» con la última lectura.
            val last = all.filter { it.lastChapter >= 0 }.maxByOrNull { it.lastReadAt }
            Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    GridCells.Fixed(Prefs.libraryColumns), Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 8.dp, 12.dp, 90.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (last != null && filter == "all" && query.isBlank()) item(span = { GridItemSpan(maxLineSpan) }) { ContinueCard(last) }
                    items(list, key = { it.key }) { n ->
                        Column(Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                            onClick = { Nav.openNovel(n.sourceId, n.path, n.title, n.cover) },
                            onLongClick = { selected = n },
                        )) {
                            Box {
                                Cover(n.cover, n.title, Modifier.fillMaxWidth())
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
                SmallFloatingActionButton(onClick = { picker.launch(arrayOf("application/epub+zip", "text/plain", "application/pdf", "application/octet-stream")) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Default.Add, L("Importar", "Import")) }
            }
        }
    }

    selected?.let { n -> NovelOptionsDialog(n) { selected = null } }
    if (pasting) {
        var title by remember { mutableStateOf("") }
        var text by remember { mutableStateOf("") }
        AlertDialog(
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

@Composable
private fun ContinueCard(n: LibNovel) {
    val chs = Library.chapters(n.key)
    val name = chs.getOrNull(n.lastChapter)?.name.orEmpty()
    Surface(
        onClick = { Nav.go(Screen.Reader(n.key, n.lastChapter.coerceAtLeast(0))) },
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(n.cover, n.title, Modifier.padding(end = 12.dp).fillMaxWidth(0.16f), corner = 8)
            Column(Modifier.weight(1f)) {
                Text(L("Continuar leyendo", "Continue reading"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Opciones al mantener pulsada una novela. */
@Composable
fun NovelOptionsDialog(n: LibNovel, onDismiss: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(n.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                if (Prefs.categoryList.isNotEmpty()) {
                    Text(L("Categoría", "Category"), style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(n.category.isEmpty(), { Library.update(n.key) { it.copy(category = "") } }, { Text(L("Ninguna", "None")) })
                        for (c in Prefs.categoryList) FilterChip(n.category == c, { Library.update(n.key) { it.copy(category = c) } }, { Text(c) })
                    }
                    Gap()
                }
                TextButton(onClick = { Library.setRead(n.key, Library.chapters(n.key).indices.toList(), true); onDismiss() }) {
                    Text(L("Marcar todo como leído", "Mark all as read"))
                }
                TextButton(onClick = { Library.setRead(n.key, Library.chapters(n.key).indices.toList(), false); onDismiss() }) {
                    Text(L("Marcar todo como no leído", "Mark all as unread"))
                }
                if (n.downloaded > 0) TextButton(onClick = { Library.deleteDownloads(n.key); onDismiss() }) {
                    Text(L("Borrar capítulos descargados", "Delete downloaded chapters"))
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Text(L("Quitar de la biblioteca", "Remove from library"), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L("Cerrar", "Close")) } },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(L("¿Quitar «${n.title}»?", "Remove \"${n.title}\"?")) },
        text = { Text(L("Se borran también sus capítulos descargados y el progreso de lectura. No se puede deshacer.",
            "Its downloaded chapters and reading progress are deleted too. This can't be undone.")) },
        confirmButton = { TextButton(onClick = { Library.remove(n.key); confirmDelete = false; onDismiss() }) {
            Text(L("Quitar", "Remove"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(L("Cancelar", "Cancel")) } },
    )
}
