package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.sp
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun ExploreScreen() {
    var text by kept("exp-text") { mutableStateOf("") }
    var lang by remember { mutableStateOf("") }
    val sources = Sources.browsable()
    val langs = sources.map { it.lang.lowercase() }.distinct().sortedBy { if (it == Lang.code) "" else it }
    val shown = sources.filter { lang.isEmpty() || it.lang.equals(lang, true) }
    val pinned = shown.filter { it.id in Sources.pinned }
    val plugins = shown.filter { it.kind == "plugin" && it.id !in Sources.pinned }
    val rules = shown.filter { it.kind == "rule" && it.id !in Sources.pinned }

    fun submit() {
        val t = text.trim()
        if (t.isEmpty()) return
        if (t.startsWith("http")) {
            val (src, path) = Sources.forUrl(t)
            Nav.openNovel(src.id, path)
        } else Nav.go(Screen.GlobalSearch(t))
    }

    LazyColumn(Modifier.fillMaxSize(), state = kept("exp-lista") { androidx.compose.foundation.lazy.LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            PageTitle(L("Explorar", "Browse"), Modifier.padding(start = 16.dp, top = 4.dp))
            Glass(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text(L("Busca una novela o pega un enlace", "Search a novel or paste a link")) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    trailingIcon = { if (text.isNotBlank()) TextButton(onClick = { submit() }) { Text(if (text.trim().startsWith("http")) L("Abrir", "Open") else L("Buscar", "Search")) } },
                )
                Gap(4)
                Text(L("Pega un enlace de cualquiera de ${SiteList.all.size} sitios, o de otro: se detecta solo.",
                    "Paste a link from any of ${SiteList.all.size} sites, or another: it's auto-detected."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Cinta de géneros que pasa sola; toca uno para buscarlo en todas tus fuentes.
        item { GenreRibbon() }
        // Tarjetas: cada lista vive en su propia pantalla.
        item {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExploreCard(L("Plugins", "Plugins"), if (Plugins.installed.isEmpty()) L("Instala fuentes con búsqueda", "Install searchable sources")
                        else L("${Plugins.installed.size} instalados", "${Plugins.installed.size} installed"), "✦", Modifier.weight(1f)) { Nav.go(Screen.PluginsManager) }
                    ExploreCard(L("Sitios", "Sites"), L("${SiteList.all.size} · navegador", "${SiteList.all.size} · browser"), "◎", Modifier.weight(1f)) { Nav.go(Screen.LinkSites) }
                }
                ExploreCard(L("Fuentes para buscar", "Sources to search"),
                    L("${sources.size} fuentes · plugins y reglas por idioma", "${sources.size} sources · plugins and rules by language"), "☰", Modifier.fillMaxWidth()) {
                    Nav.go(Screen.SourceList) }
                ExploreCard(L("Mis reglas", "My rules"), L("Añade sitios con tus propios selectores", "Add sites with your own selectors"), "✎", Modifier.fillMaxWidth()) {
                    Nav.go(Screen.RulesManager) }
            }
        }
        // Lo que abriste hace poco: novelas y sitios.
        item { RecentBlock() }
        if (pinned.isNotEmpty()) {
            item { SectionTitle(L("Fijadas", "Pinned")) }
            items(pinned, key = { "p" + it.id }) { SourceRow(it) }
        }
    }
}

@Composable
private fun SourceRow(s: NovelSource) {
    ListItem(
        modifier = Modifier.clickable { Nav.go(Screen.Source(s.id)) },
        colors = ListItemDefaults.colors(containerColor = glassColor()),
        leadingContent = { SourceIcon(s.iconUrl, s.name) },
        headlineContent = { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(langName(s.lang) + " · " + when (s.kind) { "plugin" -> "Plugin"; "rule" -> if ((s as? RuleSource)?.user == true) L("Mi regla", "My rule") else L("Regla", "Rule"); else -> "" } +
                " · " + hostOf(s.site), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            IconButton(onClick = { Sources.togglePin(s.id) }) {
                Icon(Icons.Default.Star, L("Fijar", "Pin"), tint = if (s.id in Sources.pinned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant)
            }
        },
    )
}

/** Explorar una fuente: populares, recientes y búsqueda. */
@Composable
fun SourceScreen(id: String, initialQuery: String) {
    val src = Sources.get(id)
    if (src == null) { Column { BackBar(L("Fuente", "Source")); ErrorBox(L("La fuente ya no está disponible", "Source is no longer available")) }; return }
    var mode by kept("mode") { mutableStateOf(if (initialQuery.isNotBlank() || !src.canBrowse) 2 else 0) }   // 0 populares, 1 recientes, 2 búsqueda
    var query by kept("query") { mutableStateOf(initialQuery) }
    var submitted by kept("submitted") { mutableStateOf(initialQuery) }
    val items = kept("items") { mutableStateListOf<NovelItem>() }
    var page by kept("page") { mutableStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var end by kept("end") { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var reload by kept("reload") { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val grid = kept("cuadricula") { androidx.compose.foundation.lazy.grid.LazyGridState() }
    val loaded = kept("cargado") { mutableStateOf("") }        // qué búsqueda ya está cargada

    // Número de la última carga: si empieza otra (cambiaste de pestaña o de búsqueda), la anterior ya no cuenta.
    val turn = remember { intArrayOf(0) }
    suspend fun loadPage(p: Int) {
        val mine = ++turn[0]
        if (mode == 2 && submitted.isBlank()) { loading = false; return }
        loading = true; error = ""
        try {
            val res = withContext(Dispatchers.IO) {
                if (mode == 2) src.search(submitted, p) else src.browse(p, mode == 1)
            }
            if (mine != turn[0]) return
            val fresh = res.filter { r -> items.none { it.path == r.path } }
            if (fresh.isEmpty()) end = true
            items.addAll(fresh)
            page = p
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            if (mine == turn[0]) error = e.message ?: e.javaClass.simpleName
            ErrorLog.record("Fuente ${src.name}", e)
        } finally { if (mine == turn[0]) loading = false }
    }

    LaunchedEffect(mode, submitted, reload) {
        val want = "$mode|$submitted|$reload"
        if (loaded.value == want && items.isNotEmpty()) return@LaunchedEffect     // se vuelve de una novela: todo sigue igual
        loaded.value = want
        items.clear(); end = false; page = 1
        loadPage(1)
    }
    val nearEnd by remember { derivedStateOf { val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0; last >= items.size - 6 } }
    LaunchedEffect(nearEnd, items.size) {
        if (nearEnd && !loading && !end && items.isNotEmpty() && error.isBlank()) scope.launch { loadPage(page + 1) }      // aparte: subir la lista no debe cortar la carga
    }

    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(src.name, langName(src.lang) + " · " + hostOf(src.site)) {
                IconButton(onClick = { reload++ }) { Icon(Icons.Default.Refresh, L("Recargar", "Reload")) }
            }
            if (src.canSearch) OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                shape = RoundedCornerShape(16.dp), placeholder = { Text(L("Buscar en ", "Search in ") + src.name) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitted = query.trim(); mode = 2 }),
            )
            if (src.canBrowse) TabRow(mode.coerceAtMost(2), containerColor = Color.Transparent) {
                Tab(mode == 0, { mode = 0 }, text = { Text(L("Populares", "Popular")) })
                Tab(mode == 1, { mode = 1 }, text = { Text(L("Recientes", "Latest")) })
                Tab(mode == 2, { mode = 2 }, text = { Text(L("Búsqueda", "Search")) })
            }
            if (error.isNotBlank() && items.isEmpty()) ErrorBox(error) { scope.launch { loadPage(1) } }
            if (items.isEmpty() && !loading && error.isBlank()) {
                EmptyState(
                    if (mode == 2 && submitted.isBlank()) L("Escribe qué buscar", "Type something to search") else L("Sin resultados", "No results"),
                    if (mode == 2) L("Busca por título.", "Search by title.") else L("Esta fuente no devolvió novelas.", "This source returned no novels."),
                )
            }
            LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), state = grid,
                contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(items, key = { _, it -> it.path }) { _, it -> NovelTile(it) }
                if (loading) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Loading() }
                if (error.isNotBlank() && items.isNotEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    ErrorBox(error) { scope.launch { loadPage(page + 1) } }
                }
            }
        }
    }
}

@Composable
fun NovelTile(n: NovelItem, width: Int = 0) {
    val inLib = Library.get(novelKey(n.sourceId, n.path))?.inLibrary == true
    Column((if (width > 0) Modifier.width(width.dp) else Modifier).clip(RoundedCornerShape(12.dp))
        .clickable { Nav.openNovel(n.sourceId, n.path, n.title, n.cover) }) {
        Box {
            Cover(n.cover, n.title, Modifier.fillMaxWidth())
            if (inLib) Box(Modifier.padding(5.dp)) { Badge(L("En biblioteca", "In library")) }
        }
        Text(n.title, Modifier.padding(top = 4.dp).fillMaxWidth().glass(8).padding(horizontal = 6.dp, vertical = 3.dp), maxLines = 2,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
    }
}

/** Búsqueda global en varias fuentes a la vez. */
@Composable
fun GlobalSearchScreen(initial: String) {
    var query by kept("query") { mutableStateOf(initial) }
    var submitted by kept("submitted") { mutableStateOf(initial) }
    var includeRules by kept("includeRules") { mutableStateOf(false) }
    val results = kept("results") { mutableStateListOf<Pair<NovelSource, Any>>() }   // Any = List<NovelItem> | String (error)
    var running by remember { mutableStateOf(0) }

    val asked = kept("buscado") { mutableStateOf("") }
    val doneIds = kept("respondieron") { java.util.Collections.synchronizedSet(HashSet<String>()) }
    LaunchedEffect(submitted, includeRules) {
        // Al volver de una novela se conservan los resultados y solo se consulta a las fuentes que faltaban.
        if (asked.value != "$submitted|$includeRules") { asked.value = "$submitted|$includeRules"; results.clear(); doneIds.clear() }
        if (submitted.isBlank()) return@LaunchedEffect
        val pinnedRules = Sources.browsable().filter { it.kind == "rule" && it.canSearch && (it.id in Sources.pinned || (it as RuleSource).user) }
        val targets = (Sources.browsable().filter { it.kind == "plugin" } + pinnedRules +
            (if (includeRules) Sources.builtinRules.filter { it.canSearch && (it.lang == Lang.code || it.lang == "en") } else emptyList()))
            .distinctBy { it.id }.filter { it.id !in doneIds }
        running = targets.size
        val sem = Semaphore(6)
        coroutineScope {
            targets.map { s ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val r: Any = try { timed(30_000, L("tardó demasiado", "took too long")) { s.search(submitted, 1) } } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "error" }
                        withContext(Dispatchers.Main) {
                            if (r !is List<*> || r.isNotEmpty()) results.add(s to r)
                            doneIds += s.id
                            running--
                        }
                    }
                }
            }.awaitAll()
        }
    }

    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(L("Búsqueda global", "Global search"), if (running > 0) L("Buscando en $running fuentes…", "Searching $running sources…") else "")
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                shape = RoundedCornerShape(16.dp), leadingIcon = { Icon(Icons.Default.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitted = query.trim() }))
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                FilterChip(includeRules, { includeRules = !includeRules }, { Text(L("Incluir reglas incluidas (más lento)", "Include built-in rules (slower)")) })
            }
            if (Plugins.installed.isEmpty() && Sources.pinned.isEmpty() && !includeRules) {
                EmptyState(L("No hay fuentes para buscar", "No sources to search"),
                    L("Instala plugins, fija alguna regla con la estrella o activa «Incluir reglas incluidas».",
                        "Install plugins, pin a rule with the star or enable \"Include built-in rules\"."))
            }
            LazyColumn(Modifier.fillMaxSize(), state = kept("lista") { androidx.compose.foundation.lazy.LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) {
                val ok = results.filter { it.second is List<*> }
                val bad = results.filter { it.second !is List<*> }
                items(ok, key = { it.first.id }) { (s, r) ->
                    @Suppress("UNCHECKED_CAST") val list = r as List<NovelItem>
                    Row(Modifier.fillMaxWidth().clickable { Nav.go(Screen.Source(s.id, submitted)) }.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        SourceIcon(s.iconUrl, s.name, 24); HGap()
                        Text(s.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text("${list.size} →", color = MaterialTheme.colorScheme.primary)
                    }
                    val row = androidx.compose.foundation.lazy.rememberLazyListState()
                    LazyRow(state = row, modifier = Modifier.edgeGlass(row), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(list.take(20), key = { it.path }) { NovelTile(it, 104) }
                    }
                }
                if (bad.isNotEmpty()) item {
                    SectionTitle(L("Fuentes con error", "Sources with errors") + " · ${bad.size}")
                    bad.forEach { (s, e) -> Text("${s.name}: $e", Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                }
                if (running > 0) item { Loading() }
            }
        }
    }
}

/** Gestor de plugins de LNReader. */
@Composable
fun PluginsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var filter by kept("filter") { mutableStateOf("") }
    var lang by kept("lang") { mutableStateOf("") }
    var busy by remember { mutableStateOf(setOf<String>()) }
    var repoDialog by remember { mutableStateOf(false) }

    fun refresh() { scope.launch { loading = true; try { Plugins.refreshRepos() } catch (e: Exception) { Plugins.repoError = e.message ?: "" }; loading = false } }
    LaunchedEffect(Unit) { if (Plugins.available.isEmpty()) refresh() }

    val installedIds = Plugins.installed.map { it.id }.toSet()
    val langs = Plugins.available.map { it.lang }.distinct().sorted()
    val avail = Plugins.available.filter { it.id !in installedIds }
        .filter { lang.isEmpty() || it.lang == lang }
        .filter { filter.isBlank() || it.name.contains(filter, true) || it.site.contains(filter, true) }

    fun install(p: PluginInfo) {
        busy = busy + p.id
        scope.launch {
            try { Plugins.install(p); toast(ctx, L("Instalado: ", "Installed: ") + p.name) }
            catch (e: Exception) { toast(ctx, e.message ?: "error"); ErrorLog.record("Instalar ${p.id}", e) }
            busy = busy - p.id
        }
    }

    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(L("Plugins", "Plugins"), L("${Plugins.installed.size} instalados · ${Plugins.available.size} disponibles",
                "${Plugins.installed.size} installed · ${Plugins.available.size} available")) {
                IconButton(onClick = { refresh() }) { Icon(Icons.Default.Refresh, L("Actualizar lista", "Refresh list")) }
            }
            LazyColumn(Modifier.fillMaxSize(), state = kept("lista") { androidx.compose.foundation.lazy.LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
                            leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(L("Filtrar plugins", "Filter plugins")) })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (Plugins.installed.any { Plugins.hasUpdate(it) }) TextButton(onClick = {
                                scope.launch { val n = Plugins.updateAll(); toast(ctx, L("$n actualizados", "$n updated")) }
                            }) { Text(L("Actualizar todos", "Update all")) }
                            TextButton(onClick = { repoDialog = true }) { Text(L("Repositorios", "Repositories")) }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(lang.isEmpty(), { lang = "" }, { Text(L("Todos", "All")) })
                        for (l in langs) FilterChip(lang == l, { lang = if (lang == l) "" else l }, { Text(langName(l)) })
                    }
                }
                if (loading) item { Loading(L("Cargando la lista de plugins…", "Loading plugin list…")) }
                if (Plugins.repoError.isNotBlank()) item { ErrorBox(Plugins.repoError) { refresh() } }
                if (Plugins.installed.isNotEmpty()) {
                    item { SectionTitle(L("Instalados", "Installed")) }
                    items(Plugins.installed.toList(), key = { "i" + it.id }) { p ->
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = glassColor()),
                            modifier = Modifier.clickable { Nav.go(Screen.Source("plugin:" + p.id)) },
                            leadingContent = { SourceIcon(p.iconUrl, p.name) },
                            headlineContent = { Text(p.name) },
                            supportingContent = { Text("${langName(p.lang)} · v${p.version}") },
                            trailingContent = {
                                Row {
                                    if (Plugins.hasUpdate(p)) TextButton(enabled = p.id !in busy, onClick = {
                                        Plugins.available.firstOrNull { it.id == p.id }?.let { install(it) }
                                    }) { Text(L("Actualizar", "Update")) }
                                    IconButton(onClick = { Plugins.uninstall(p.id) }) { Icon(Icons.Default.Delete, L("Desinstalar", "Uninstall")) }
                                }
                            },
                        )
                    }
                }
                item { SectionTitle(L("Disponibles", "Available") + " · ${avail.size}") }
                items(avail, key = { it.id }) { p ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = glassColor()),
                        leadingContent = { SourceIcon(p.iconUrl, p.name) },
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${langName(p.lang)} · v${p.version} · ${hostOf(p.site)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = {
                            if (p.id in busy) Text("…") else TextButton(onClick = { install(p) }) { Text(L("Instalar", "Install")) }
                        },
                    )
                }
            }
        }
    }
    if (repoDialog) {
        var text by remember { mutableStateOf(Prefs.repos) }
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { repoDialog = false },
            title = { Text(L("Repositorios de plugins", "Plugin repositories")) },
            text = {
                Column {
                    Text(L("Un enlace plugins.min.json por línea.", "One plugins.min.json link per line."), style = MaterialTheme.typography.bodySmall)
                    Gap()
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(160.dp))
                }
            },
            confirmButton = { TextButton(onClick = { Prefs.setRepos(text.trim().ifBlank { Prefs.DEFAULT_REPO }); repoDialog = false; refresh() }) { Text(L("Guardar", "Save")) } },
            dismissButton = { TextButton(onClick = { text = Prefs.DEFAULT_REPO }) { Text(L("Restablecer", "Reset")) } },
        )
    }
}

/** Reglas JSON del usuario. */
@Composable
fun RulesScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(L("Mis reglas", "My rules"), L("Fuentes propias en JSON", "Your own JSON sources")) {
                TextButton(onClick = { help = true }) { Text(L("Formato", "Format")) }
                IconButton(onClick = { adding = true }) { Icon(Icons.Default.Add, L("Añadir", "Add")) }
            }
            if (Sources.userRules.isEmpty()) EmptyState(L("Aún no tienes reglas", "No rules yet"),
                L("Pega una regla JSON o el enlace a un archivo de reglas. Toca «Formato» para ver un ejemplo.",
                    "Paste a JSON rule or a link to a rules file. Tap \"Format\" for an example.")) {
                Button(onClick = { adding = true }) { Text(L("Añadir regla", "Add rule")) }
            }
            LazyColumn {
                items(Sources.userRules.toList(), key = { it.id }) { r ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = glassColor()),
                        modifier = Modifier.clickable { Nav.go(Screen.Source(r.id)) },
                        leadingContent = { SourceIcon(r.iconUrl, r.name) },
                        headlineContent = { Text(r.name) },
                        supportingContent = { Text(r.site + if (r.canSearch) "" else L(" · sin búsqueda", " · no search")) },
                        trailingContent = { IconButton(onClick = { Sources.removeUserRule(r.id) }) { Icon(Icons.Default.Delete, null) } },
                    )
                }
            }
        }
    }
    if (adding) {
        var text by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        AlertDialog(modifier = Modifier.warmTint(), 
            onDismissRequest = { adding = false },
            title = { Text(L("Añadir reglas", "Add rules")) },
            text = {
                Column {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(200.dp),
                        placeholder = { Text(L("JSON o enlace https://…", "JSON or https://… link")) })
                    if (err.isNotBlank()) Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val raw = if (text.trim().startsWith("http")) withContext(Dispatchers.IO) { Http.get(text.trim()) } else text
                            val n = Sources.importRules(raw)
                            toast(ctx, L("$n reglas añadidas", "$n rules added")); adding = false
                        } catch (e: Exception) { err = e.message ?: "error" }
                    }
                }) { Text(L("Añadir", "Add")) }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(L("Cancelar", "Cancel")) } },
        )
    }
    if (help) InfoDialog(L("Formato de regla", "Rule format"), RULE_EXAMPLE) { help = false }
}

val RULE_EXAMPLE = JSONObject().put("id", "misitio").put("name", "Mi sitio").put("lang", "es").put("site", "https://misitio.com/")
    .put("search", JSONObject().put("url", "{site}?s={q}&page={page}").put("item", ".novel-item").put("link", "a").put("title", ".title").put("cover", "img"))
    .put("popular", JSONObject().put("url", "{site}populares?page={page}").put("item", ".novel-item"))
    .put("chapters", "ul.chapters a").put("content", "#chapter-content")
    .toString(2) + "\n\n" +
    "family: madara | novelfull | freewebnovel | mangastream\n(con «family» no hace falta «search» ni «popular»)."

/** Sitios que funcionan pegando el enlace. */
@Composable
fun LinkSitesScreen() {
    var filter by remember { mutableStateOf("") }
    val all = Sources.builtinRules.flatMap { r -> r.hosts.map { it to r } }.sortedBy { it.first }
    val list = all.filter { filter.isBlank() || it.first.contains(filter, true) }
    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(L("Sitios compatibles", "Supported sites"), L("${all.size} sitios + detección automática", "${all.size} sites + auto-detection"))
            OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                shape = RoundedCornerShape(16.dp), leadingIcon = { Icon(Icons.Default.Search, null) })
            Text(L("Pega el enlace de una novela de cualquiera de estos sitios en Explorar. Los demás sitios se intentan con detección automática.",
                "Paste a novel link from any of these sites in Browse. Other sites are tried with auto-detection."),
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn {
                items(list, key = { it.first + it.second.id }) { (h, r) ->
                    ListItem(colors = ListItemDefaults.colors(containerColor = glassColor()),
                        headlineContent = { Text(h) },
                        supportingContent = { Text(langName(r.lang) + if (r.canSearch) L(" · con búsqueda", " · searchable") else "") })
                }
            }
        }
    }
}


private val GENRES = listOf(
    "Cultivo" to "cultivation", "Sistema" to "system", "Reencarnación" to "reincarnation", "Fantasía" to "fantasy",
    "Inmortal" to "immortal", "Romance" to "romance", "Dragón" to "dragon", "Magia" to "magic", "Espada" to "sword",
    "Villano" to "villain", "Longevidad" to "longevity", "Dios" to "god", "Academia" to "academy", "Regreso" to "regression",
)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GenreRibbon() {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .basicMarquee(iterations = Int.MAX_VALUE, velocity = 28.dp, spacing = androidx.compose.foundation.MarqueeSpacing(8.dp)),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((es, en) in GENRES) {
            val label = if (Lang.code == "es") es else en.replaceFirstChar { it.uppercase() }
            Text(label.uppercase(), Modifier.glass(18).clickable { Haptics.tick(ctx); Nav.go(Screen.GlobalSearch(en)) }
                .padding(horizontal = 14.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = androidx.compose.ui.unit.TextUnit(1.5f, androidx.compose.ui.unit.TextUnitType.Sp)))
        }
    }
}


@Composable
private fun ExploreCard(title: String, sub: String, glyph: String, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val ps = rememberPress()
    Row(modifier.pressSwell(ps).clip(RoundedCornerShape(22.dp)).glass(22).pressRipple(ps).clickable { Haptics.tick(ctx); onClick() }.padding(16.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(glyph, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        HGap(12)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

/** Todas las fuentes para buscar, por idioma (antes estaban en Explorar). */
@Composable
fun SourceListScreen() {
    var lang by kept("lang") { mutableStateOf("") }
    val sources = Sources.browsable()
    val langs = sources.map { it.lang.lowercase() }.distinct().sortedBy { if (it == Lang.code) "" else it }
    val shown = sources.filter { lang.isEmpty() || it.lang.equals(lang, true) }
    val pinned = shown.filter { it.id in Sources.pinned }
    val plugins = shown.filter { it.kind == "plugin" && it.id !in Sources.pinned }
    val rules = shown.filter { it.kind == "rule" && it.id !in Sources.pinned }
    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(L("Fuentes para buscar", "Sources to search"), L("${sources.size} fuentes", "${sources.size} sources"))
            LazyColumn(Modifier.fillMaxSize(), state = kept("lista") { androidx.compose.foundation.lazy.LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(lang.isEmpty(), { lang = "" }, { Text(L("Todos los idiomas", "All languages")) })
                        for (l in langs) FilterChip(lang == l, { lang = if (lang == l) "" else l }, { Text(langName(l)) })
                    }
                }
                if (pinned.isNotEmpty()) {
                    item { SectionTitle(L("Fijadas", "Pinned")) }
                    items(pinned, key = { "p" + it.id }) { SourceRow(it) }
                }
                item { SectionTitle(L("Plugins de LNReader", "LNReader plugins") + " · ${plugins.size}") }
                if (Plugins.installed.isEmpty()) item {
                    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(L("Instala plugins para tener cientos de fuentes con búsqueda y portadas.",
                                "Install plugins to get hundreds of sources with search and covers."))
                            Gap()
                            Button(onClick = { Nav.go(Screen.PluginsManager) }) { Text(L("Ver plugins disponibles", "See available plugins")) }
                        }
                    }
                }
                items(plugins, key = { it.id }) { SourceRow(it) }
                item { SectionTitle(L("Reglas incluidas (de lightnovel-crawler)", "Built-in rules (from lightnovel-crawler)") + " · ${rules.size}") }
                items(rules, key = { it.id }) { SourceRow(it) }

            }
        }
    }
}


@Composable
private fun RecentBlock() {
    val novels = Recents.novels
    val sites = Recents.sites
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Strapline(L("Visto hace poco", "Seen lately"))
        Text(L("Abiertas recientemente", "Recently opened"), style = MaterialTheme.typography.headlineSmall)
        Gap(10)
        if (novels.isEmpty() && sites.isEmpty()) {
            Text(L("Aquí aparecerán las novelas y los sitios que abras.", "Novels and sites you open will show up here."),
                Modifier.padding(horizontal = 16.dp).glass(18).padding(16.dp), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Garamond),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            return@Column
        }
        val row = androidx.compose.foundation.lazy.rememberLazyListState()
        if (novels.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), modifier = Modifier.fillMaxWidth().edgeGlass(row)) {
            items(novels.size, key = { novels[it].sourceId + novels[it].path }) { i ->
                val n = novels[i]
                Column(Modifier.width(104.dp).clip(RoundedCornerShape(12.dp)).clickable { Nav.openNovel(n.sourceId, n.path, n.title, n.cover) }) {
                    Cover(n.cover, n.title, Modifier.fillMaxWidth(), corner = 12)
                    Text(n.title.uppercase(), Modifier.padding(top = 5.dp), style = SkType.Strap.copy(fontSize = 9.sp, letterSpacing = 1.sp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (sites.isNotEmpty()) {
            Gap(12)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (h in sites) {
                    val ps = rememberPress()
                    Row(Modifier.pressSwell(ps).glass(18).pressRipple(ps).clickable { Nav.go(Screen.Browser("https://$h/")) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        SourceIcon("https://$h/favicon.ico", h, 20)
                        HGap(8)
                        Text(h, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}
