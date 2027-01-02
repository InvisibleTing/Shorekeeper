package io.github.invisibleting.shorekeeper

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import kotlinx.coroutines.launch

private val NOT_NOVEL = Regex("(?i)/(genres?|generos?|tags?|categor(y|ies|ia|ias)|search|buscar|sort|rank(ing)?s?|top|latest|popular|completed|authors?|login|register|user|account|contact|privacy|terms|dmca|fenlei|paihang)(/|\\.|$)")

/** Un sitio de novelas: con reglas propias (lightnovel-crawler) o leído con detección automática (lista de WebToEpub). */
class SiteInfo(val host: String, val name: String, val lang: String, val hasRules: Boolean)

object SiteList {
    val all: List<SiteInfo> by lazy {
        try {
            val a = JSONArray(App.ctx.assets.open("sites.json").bufferedReader().readText())
            List(a.length()) { i -> a.getJSONObject(i).let { SiteInfo(it.getString("h"), it.optString("n"), it.optString("l", "en"), it.optInt("r") == 1) } }
        } catch (e: Exception) { ErrorLog.record("Lista de sitios", e); emptyList() }
    }
}

private val GLYPH = mapOf(
    "en" to "Aa", "zh" to "中", "ja" to "あ", "ko" to "한", "es" to "Ñ", "pt" to "Ç", "id" to "Id", "ru" to "Я",
    "fr" to "É", "vi" to "Ư", "ar" to "ع", "tr" to "Ş", "de" to "ß", "multi" to "∞",
)

@Composable
fun SitesScreen() {
    var query by kept("query") { mutableStateOf("") }
    var lang by kept("lang") { mutableStateOf<String?>(null) }
    val all = SiteList.all
    BackHandler(enabled = lang != null && query.isBlank()) { lang = null }
    val counts = all.groupingBy { it.lang }.eachCount().entries.sortedByDescending { it.value }
    val showList = query.isNotBlank() || lang != null
    val list = all.filter { (lang == null || lang == "*" || it.lang == lang) && (query.isBlank() || it.host.contains(query, true) || it.name.contains(query, true)) }

    Box(Modifier.fillMaxSize()) {
        ArtBackground()
        Column(Modifier.fillMaxSize()) {
            BackBar(
                when (lang) { null, "*" -> L("Sitios", "Sites"); "multi" -> L("Varios idiomas", "Multiple languages"); else -> langName(lang!!) },
                L("${all.size} sitios · toca uno para explorarlo aquí", "${all.size} sites · tap one to browse it here"),
            )
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 14.dp).glass(18), singleLine = true,
                shape = RoundedCornerShape(18.dp), leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text(L("Buscar sitio o pegar enlace", "Search site or paste link")) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val q = query.trim()
                    if (q.startsWith("http") || (q.contains('.') && !q.contains(' '))) Nav.go(Screen.Browser(if (q.startsWith("http")) q else "https://$q"))
                }))
            LazyVerticalGrid(GridCells.Fixed(if (showList) 1 else 2), Modifier.fillMaxSize(), state = kept(if (showList) "lista" else "burbujas") { androidx.compose.foundation.lazy.grid.LazyGridState() },
                contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(if (showList) 8.dp else 12.dp)) {
                if (!showList) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(L("Los marcados «auto» no tienen reglas propias y se leen con la detección automática. Si tu sitio no aparece, escribe su dirección arriba: se abre igual en el navegador.",
                            "Sites marked \"auto\" have no own rules and use auto-detection. If yours isn't listed, type its address above: it still opens in the browser."),
                            Modifier.glass(14).padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    item { LangBubble("✦", L("Todos", "All"), all.size) { lang = "*" } }
                    items(counts, key = { it.key }) { (l, n) ->
                        LangBubble(GLYPH[l] ?: l.uppercase(), if (l == "multi") L("Varios", "Multiple") else langName(l), n) { lang = l }
                    }
                } else {
                    if (list.isEmpty()) item {
                        Text(L("Ningún sitio coincide. Escribe la dirección completa y pulsa Ir para abrirla.", "No match. Type the full address and press Go to open it."),
                            Modifier.glass(14).padding(14.dp))
                    }
                    items(list, key = { it.host }) { s -> SiteRow(s) }
                }
            }
        }
    }
}

@Composable
private fun LangBubble(glyph: String, label: String, count: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val ps = rememberPress()
    Column(Modifier.fillMaxWidth().aspectRatio(1f).pressSwell(ps).clip(CircleShape).glass(500).pressRipple(ps)
        .clickable { Haptics.tick(ctx); onClick() }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(glyph, style = MaterialTheme.typography.displaySmall.copy(fontSize = 46.sp), color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(L("$count sitios", "$count sites"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SiteRow(s: SiteInfo) {
    val ps = rememberPress()
    Row(Modifier.fillMaxWidth().pressSwell(ps).clip(RoundedCornerShape(16.dp)).glass(16).pressRipple(ps).clickable { Nav.go(Screen.Browser("https://${s.host}/")) }
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(end = 12.dp)) { SourceIcon("https://${s.host}/favicon.ico", s.name) }
        Column(Modifier.weight(1f)) {
            Text(s.name.ifBlank { s.host }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(s.host + " · " + (if (s.lang == "multi") L("varios idiomas", "multiple languages") else langName(s.lang)),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!s.hasRules) Badge("auto", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Navegador dentro de la app: exploras el sitio y abres la novela en Shorekeeper con un toque. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(start: String) {
    val ctx = LocalContext.current
    // El navegador sigue vivo mientras esté en el historial: al volver de una novela, sigue donde te quedaste.
    val st = remember { BrowserKeep.states.getOrPut(start) { BrowserState(start) } }
    var url by st.url
    var title by st.title
    var progress by st.progress
    var canBack by st.canBack
    var trState by st.trState
    var editing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf(url) }
    val scope = rememberCoroutineScope()
    var translate by remember { mutableStateOf(Prefs.getString("browserTr", "1") == "1") }
    var trEngine by remember { mutableStateOf(browserEngine()) }
    var trMenu by remember { mutableStateOf(false) }
    // st.gen cambia si el motor web se cayó: entonces se crea un navegador nuevo en la misma página.
    val web = remember(st.gen.intValue) { BrowserKeep.views.getOrPut(start) { newBrowser(android.content.MutableContextWrapper(ctx), st) } }
    // Los menús desplegables y avisos de las páginas necesitan la pantalla actual como contexto.
    (web.context as? android.content.MutableContextWrapper)?.baseContext = ctx
    DisposableEffect(web) {
        onDispose {
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            (web.context as? android.content.MutableContextWrapper)?.baseContext = ctx.applicationContext
            // Solo se destruye si ya no está en el historial (cerraste el navegador).
            if (Nav.stack.none { it is Screen.Browser && it.url == start }) { BrowserKeep.drop(start); CoverPick.target = null; CoverPick.found = null }
        }
    }
    BackHandler(enabled = canBack) { web.goBack() }
    // Eligiendo portada: mantener pulsada una imagen la propone.
    val picking = CoverPick.target != null
    DisposableEffect(web, picking) {
        if (picking) {
            var x = 0f; var y = 0f
            @SuppressLint("ClickableViewAccessibility")
            fun listen() { web.setOnTouchListener { _, e -> x = e.x; y = e.y; false } }
            listen()
            web.setOnLongClickListener {
                val hit = web.hitTestResult; val page = web.url.orEmpty()
                val direct = hit.extra?.takeIf { hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE }
                web.evaluateJavascript(CoverPick.js(x, y)) { r ->
                    val l = try { val a = org.json.JSONArray(org.json.JSONTokener(r).nextValue() as String); (0 until a.length()).map { a.getString(it) } } catch (e: Exception) { emptyList() }
                    val all = (l + listOfNotNull(direct?.takeIf { it.startsWith("http") || it.startsWith("data:image") })).distinct()
                    if (all.isEmpty()) toast(ctx, L("Ahí no hay una imagen", "No image there")) else { Haptics.tick(ctx); CoverPick.found = all to page }
                }
                true
            }
        }
        onDispose { web.setOnTouchListener(null); web.setOnLongClickListener(null) }
    }
    if (picking) CoverConfirmDialog()

    // Subir un archivo (por ejemplo, el DOCX a Google Traductor → Documentos).
    val filePicker = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        // En Google Traductor, el DOCX lo traduce la app: la página lo devuelve igual que entró.
        val name = if (uri != null && isGoogleDocs(st.url.value)) ManualTranslate.nameOf(ctx, uri) else ""
        val mine = uri != null && name.isNotEmpty() && (name.endsWith(".docx", true) || ctx.contentResolver.getType(uri).orEmpty().endsWith("wordprocessingml.document"))
        if (mine) ManualTranslate.translateFile(ctx, name) { ctx.contentResolver.openInputStream(uri!!)?.use { it.readBytes() } ?: error(L("No se pudo abrir", "Could not open")) }
        else if (name.isNotEmpty()) Work.scope.launch { ManualTranslate.uploaded = try { ctx.contentResolver.openInputStream(uri!!)?.use { it.readBytes().contentHashCode() } ?: 0 } catch (_: Exception) { 0 } }
        st.fileCallback?.onReceiveValue(if (uri != null && !mine) arrayOf(uri) else null); st.fileCallback = null
    }
    LaunchedEffect(st.wantFile.value) {
        if (st.wantFile.value) { st.wantFile.value = false; try { filePicker.launch(arrayOf("*/*")) } catch (_: Exception) { st.fileCallback?.onReceiveValue(null); st.fileCallback = null } }
    }
    // Importar el traducido sin salir del navegador.
    val translatedPicker = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val j = ManualTranslate.pending
        if (uri != null && j != null) {
            ManualTranslate.importTranslated(ctx, uri, j); ManualTranslate.pending = null
            toast(ctx, L("Importando el traducido… mira Actividad", "Importing the translation… see Activity"))
        }
    }
    // Recopilar desde el navegador sin salir de él.
    var collecting by remember { mutableStateOf(false) }
    var collectNovel by remember { mutableStateOf<LibNovel?>(null) }
    fun collectHere() {
        if (collecting) return
        collecting = true
        scope.launch {
            try {
                Http.importBrowserCookies(url)
                val (src, p) = Sources.forUrl(url)
                val key = novelKey(src.id, p)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (Library.chapters(key).isEmpty()) Library.upsert(src.id, p, src.details(p) { })
                }
                val n = Library.novels[key]
                if (n == null || Library.chapters(key).isEmpty()) toast(ctx, L("No encontré capítulos en esta página", "No chapters found on this page"))
                else collectNovel = n
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                toast(ctx, L("No se pudo leer la novela: ", "Couldn't read the novel: ") + (e.message ?: ""))
                ErrorLog.record("Navegador: recopilar", e)
            }
            collecting = false
        }
    }
    collectNovel?.let { n -> ExportDialog(n, Library.chapters(n.key).size) { collectNovel = null } }

    val host = try { java.net.URI(url).host?.removePrefix("www.") ?: url } catch (_: Exception) { url }
    val path = try { java.net.URI(url).path.orEmpty() } catch (_: Exception) { "" }
    val onGoogle = host.startsWith("translate.google")
    // Géneros, listas, búsquedas y páginas de cuenta no son novelas: ahí no se ofrece recopilar.
    val looksNovel = !picking && path.trim('/').isNotEmpty() && !onGoogle && !NOT_NOVEL.containsMatchIn(path)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth().glass(22), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { Nav.back() }) { Icon(Icons.Default.Close, L("Cerrar", "Close")) }
                if (editing) {
                    OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            val t = typed.trim()
                            web.loadUrl(if (t.startsWith("http")) t else if (t.contains('.') && !t.contains(' ')) "https://$t"
                                else if (picking) CoverPick.url(t)
                                else "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode("$t site:$host", "UTF-8"))
                            editing = false
                        }))
                } else {
                    Column(Modifier.weight(1f).clickable { typed = url; editing = true }.padding(vertical = 6.dp)) {
                        Text(title.ifBlank { host }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(host, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                // Elegir con qué se traduce la página, o verla en su idioma.
                fun choose(id: String?) {
                    trMenu = false
                    val was = translate
                    if (was == (id != null) && (id == null || id == trEngine)) return
                    if (id != null) { trEngine = id; Prefs.setString("browserEngine", id) }
                    translate = id != null
                    Prefs.setString("browserTr", if (translate) "1" else "0")
                    // Si ya estaba traducida, se vuelve al original y al recargar se aplica lo elegido.
                    if (was) web.evaluateJavascript(GOOGLE_OFF_JS) { web.reload() } else translatePage(web, st)
                }
                Box {
                androidx.compose.material3.DropdownMenu(trMenu, { trMenu = false }) {
                    for ((id, name) in listOf(null to L("Sin traducir", "Don't translate"), "google" to "Google", "edge" to "Microsoft",
                        "phone" to L("Teléfono (sin internet)", "Phone (offline)"))) {
                        val on = if (id == null) !translate else translate && trEngine == id
                        androidx.compose.material3.DropdownMenuItem(text = { Text((if (on) "✓ " else "") + name) }, onClick = { choose(id) })
                    }
                }
                androidx.compose.material3.TextButton(onClick = { trMenu = true }) {
                    Text(if (translate) "文→" + Prefs.targetLang.uppercase() else L("Traducir", "Translate"),
                        color = if (translate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge)
                }
                }
                // En Google Traductor, recargar sin más vuelve a «Texto»: se abre otra vez en «Documentos».
                IconButton(onClick = { if (isGoogleDocs(url)) web.loadUrl(ManualTranslate.googleDocsUrl()) else web.reload() }) { Icon(Icons.Default.Refresh, L("Recargar", "Reload")) }
            }
            if (progress in 1..99) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            // Como en Quetzal: en una página de novela, ofrece recopilarla.
            var dismissedFor by remember { mutableStateOf("") }
            if (looksNovel && dismissedFor != url) Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).glass(20)
                .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("¿Recopilar esta novela?", "Collect this novel?"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                androidx.compose.material3.TextButton(onClick = { dismissedFor = url }) { Text(L("No", "No")) }
                androidx.compose.material3.Button(onClick = { Haptics.tick(ctx); collectHere() }, enabled = !collecting) {
                    if (collecting) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(L("Sí", "Yes"))
                }
            }
            if (picking) Text(L("Mantén pulsada la portada que quieras usar", "Long-press the cover you want to use"), Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).glass(20)
                .padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.titleSmall)
            ManualTranslate.fileTask?.let { t ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).glass(20).padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (!t.done) t.title else if (t.failed) L("No se pudo traducir", "Couldn't translate") else L("Archivo traducido", "File translated"), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                            Text(if (t.done) t.result else t.text, style = MaterialTheme.typography.bodySmall, color = if (t.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        androidx.compose.material3.TextButton(onClick = { if (!t.done) t.stop("cancel"); ManualTranslate.fileTask = null }) { Text(if (t.done) L("Cerrar", "Close") else L("Cancelar", "Cancel")) }
                    }
                    if (!t.done) LinearProgressIndicator({ t.progress }, Modifier.fillMaxWidth().padding(top = 8.dp, end = 10.dp))
                }
            }
            ManualTranslate.pending?.let { j ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).glass(20)
                    .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L("Traducción a mano", "Manual translation"), style = MaterialTheme.typography.titleSmall)
                        Text(L("Elige el DOCX o toca «Traducir aquí»", "Pick the DOCX or tap \"Translate here\""),
                            style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                    androidx.compose.material3.TextButton(onClick = { translatedPicker.launch(arrayOf("*/*")) }) { Text(L("Importar", "Import")) }
                    androidx.compose.material3.Button(onClick = { ManualTranslate.translateHere(ctx, j); Nav.back() }) { Text(L("Traducir aquí", "Translate here")) }
                }
            }
            if (translate && trState.isNotBlank()) Text(trState, Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.runtime.key(web) { AndroidView({ (web.parent as? android.view.ViewGroup)?.removeView(web); web }, Modifier.weight(1f).fillMaxWidth()) }
        }
        if (!onGoogle && !picking) ExtendedFloatingActionButton(
            onClick = {
                Haptics.tick(ctx)
                Http.importBrowserCookies(url)
                val (src, p) = Sources.forUrl(url)
                Nav.openNovel(src.id, p)
            },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
            containerColor = if (looksNovel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (looksNovel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        ) { Text(if (looksNovel) L("Abrir esta novela en Shorekeeper", "Open this novel in Shorekeeper") else L("Entra a una novela y tócame", "Open a novel, then tap me")) }
    }
}



/** Traductor web de Google (el mismo de Chrome y de Quetzal). Si el sitio lo bloquea, se usa el de la app. */
class GoogleBridge(private val web: WebView, private val status: (String) -> Unit) {
    @android.webkit.JavascriptInterface
    fun ok() { web.post { status("") } }
    @android.webkit.JavascriptInterface
    fun failed() {
        web.post {
            ErrorLog.note("Navegador: traducir", "Google no cargó en " + (web.url ?: ""))
            status(L("Este sitio bloquea a Google; traduzco con el traductor de la app…", "This site blocks Google; using the app translator…"))
            web.evaluateJavascript(PAGE_TRANSLATE_JS, null)
        }
    }
}

/** Con qué se traducen las páginas en el navegador: google (el widget de Chrome), edge o phone. */
private fun browserEngine() = Prefs.getString("browserEngine", "google")

private fun translatePage(web: WebView, st: BrowserState) {
    if (browserEngine() == "google") {
        st.trState.value = L("Traduciendo con Google…", "Translating with Google…"); web.evaluateJavascript(googleJs(), null)
    } else {
        st.trState.value = if (browserEngine() == "edge") L("Traduciendo con Microsoft…", "Translating with Microsoft…") else L("Traduciendo en el teléfono…", "Translating on the phone…")
        web.evaluateJavascript(PAGE_TRANSLATE_JS, null)
    }
}

private fun googleJs() = GOOGLE_TRANSLATE_JS.replace("%LANG%", Prefs.targetLang)

/** Pone la cookie googtrans y carga el widget de Google, oculto; Google traduce la página y lo que se cargue después. */
private const val GOOGLE_TRANSLATE_JS = """
(function(){
 var L = '%LANG%';
 function cookie(v, exp){
  var e = exp ? ';expires=Thu, 01 Jan 1970 00:00:00 GMT' : '';
  document.cookie = 'googtrans=' + v + ';path=/' + e;
  var h = location.hostname.split('.');
  for (var i = 0; i < h.length - 1; i++) document.cookie = 'googtrans=' + v + ';path=/;domain=.' + h.slice(i).join('.') + e;
 }
 function apply(){
  var s = document.querySelector('select.goog-te-combo');
  if (!s || !s.options.length) return false;
  if (s.value !== L) { s.value = L; s.dispatchEvent(new Event('change')); }
  return true;
 }
 cookie('/auto/' + L, false);
 if (window.__skgt) { apply(); return; }
 window.__skgt = true;
 var fin = false;
 function end(good){ if (fin) return; fin = true; if (good) SKGT.ok(); else SKGT.failed(); }
 var st = document.createElement('style');
 st.textContent = 'iframe.skiptranslate,.skiptranslate>iframe,.goog-te-banner-frame,#goog-gt-tt,.goog-te-balloon-frame,.goog-tooltip,.goog-te-spinner-pos,'
  + '.VIpgJd-ZVi9od-ORHb-OEVmcd,.VIpgJd-ZVi9od-aZ2wEe-wOHMyf,.VIpgJd-yAWNEb-L7lbkb,#sk_gt{display:none!important}'
  + 'body{top:0!important}font{background:none!important;box-shadow:none!important}';
 (document.head || document.documentElement).appendChild(st);
 var d = document.createElement('div'); d.id = 'sk_gt'; document.body.appendChild(d);
 window.__skgtInit = function(){
  try { new google.translate.TranslateElement({pageLanguage: 'auto', autoDisplay: false}, 'sk_gt'); } catch (e) { end(false); return; }
  var n = 0, iv = setInterval(function(){
   apply();
   if (/translated-(ltr|rtl)/.test(document.documentElement.className)) { clearInterval(iv); end(true); }
   else if (++n > 60) { clearInterval(iv); end(false); }
  }, 250);
 };
 var s = document.createElement('script');
 s.src = 'https://translate.google.com/translate_a/element.js?cb=__skgtInit';
 s.onerror = function(){ end(false); };
 (document.head || document.documentElement).appendChild(s);
 setTimeout(function(){ if (!(window.google && window.google.translate)) end(false); }, 12000);
})();
"""

/** Quita la cookie de Google para que la página vuelva al idioma original al recargar. */
private const val GOOGLE_OFF_JS = """
(function(){
 var e = ';expires=Thu, 01 Jan 1970 00:00:00 GMT';
 document.cookie = 'googtrans=;path=/' + e;
 var h = location.hostname.split('.');
 for (var i = 0; i < h.length - 1; i++) document.cookie = 'googtrans=;path=/;domain=.' + h.slice(i).join('.') + e;
})();
"""

/** Respaldo: traduce el texto visible de la página con el mismo traductor de la app (Google, con respaldo de Microsoft). */
class TranslateBridge(private val web: WebView, private val scope: kotlinx.coroutines.CoroutineScope, private val status: (String) -> Unit) {
    @android.webkit.JavascriptInterface
    fun translate(id: Int, json: String) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val result = try {
                val a = JSONArray(json)
                val src = List(a.length()) { a.getString(it) }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { status(L("Traduciendo ${src.size} textos…", "Translating ${src.size} texts…")) }
                val out = ArrayList<String>()
                // De 15 en 15: si el traductor junta o parte líneas, ese grupo se traduce texto por texto.
                for (g in src.chunked(15)) {
                    val r = Translator.translateClassic(g, "auto", Prefs.targetLang, browserEngine())
                    if (r.size == g.size) out += r
                    else for (t in g) out += (Translator.translateClassic(listOf(t), "auto", Prefs.targetLang, browserEngine()).joinToString(" ").ifBlank { t })
                }
                JSONArray(out).toString()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                ErrorLog.note("Navegador: traducir", e.message ?: "")
                "null"
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                status(if (result == "null") L("No se pudo traducir; se reintenta al cambiar la página", "Couldn't translate; will retry") else "")
                try { web.evaluateJavascript("window.__sk&&window.__sk.done($id,$result)", null) } catch (_: Exception) { }
            }
        }
    }
}

private const val PAGE_TRANSLATE_JS = """
(function(){
 if (window.__sk) { window.__sk.run(); return; }
 var S = {id:0, pend:{}, busy:false};
 var skip = /^(SCRIPT|STYLE|NOSCRIPT|TEXTAREA|CODE|PRE|INPUT|SELECT|OPTION|SVG)$/;
 function nodes(){
  var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {acceptNode:function(n){
   var t = n.nodeValue; if (!t || !t.trim() || n.__sk) return 2;
   var p = n.parentNode; if (!p || skip.test(p.nodeName)) return 2;
   if (!/[A-Za-z\u00C0-\u024F\u0400-\u04FF\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF\u0600-\u06FF\u0E00-\u0E7F]/.test(t)) return 2;
   return 1; }});
  var a = [], n; while ((n = w.nextNode()) && a.length < 150) a.push(n); return a;
 }
 S.run = function(){
  if (S.busy) return; var a = nodes(); if (!a.length) return;
  S.busy = true; var id = ++S.id; a.forEach(function(n){ n.__sk = true; }); S.pend[id] = a;
  SK.translate(id, JSON.stringify(a.map(function(n){ return n.nodeValue.replace(/\s+/g,' ').trim(); })));
 };
 S.done = function(id, arr){
  var a = S.pend[id]; delete S.pend[id]; S.busy = false;
  if (a && arr) for (var i = 0; i < a.length; i++) if (arr[i]) {
   var o = a[i].nodeValue; a[i].nodeValue = o.match(/^\s*/)[0] + arr[i] + o.match(/\s*$/)[0];
  }
  if (arr) setTimeout(S.run, 50);
 };
 window.__sk = S;
 var t; new MutationObserver(function(){ clearTimeout(t); t = setTimeout(S.run, 700); }).observe(document.body, {childList:true, subtree:true});
 S.run();
})();
"""


/** Lo que el navegador recuerda mientras está en el historial. */
class BrowserState(start: String) {
    val url = mutableStateOf(start)
    val title = mutableStateOf("")
    val progress = mutableIntStateOf(0)
    val canBack = mutableStateOf(false)
    val trState = mutableStateOf("")
    val wantFile = mutableStateOf(false)
    val gen = mutableIntStateOf(0)
    /** Permiso de un solo uso para guardar la descarga que se acaba de pedir. */
    @Volatile var saveToken = ""
    var fileCallback: android.webkit.ValueCallback<Array<android.net.Uri>>? = null
    val scope = kotlinx.coroutines.MainScope()
}

/** Google Traductor solo enseña «Documentos» en su versión de computadora y con una página ancha. */
private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
private fun isGoogleDocs(u: String) = u.startsWith("https://translate.google.com/?") || u == "https://translate.google.com/"
private const val WIDE_JS = "(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.content='width=980';})()"

object BrowserKeep {
    val views = HashMap<String, WebView>()
    val states = HashMap<String, BrowserState>()
    fun drop(start: String) {
        views.remove(start)?.let { try { it.stopLoading(); it.destroy() } catch (_: Exception) { } }
        states.remove(start)?.let { try { it.scope.coroutineContext[kotlinx.coroutines.Job]?.cancel() } catch (_: Exception) { } }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun newBrowser(ctx: android.content.Context, st: BrowserState): WebView = WebView(ctx).apply {
    val app = App.ctx
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.userAgentString = if (isGoogleDocs(st.url.value)) DESKTOP_UA else Http.UA
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    webViewClient = object : WebViewClient() {
        // Si el motor web de Android se cae (por ejemplo, por falta de memoria), se vuelve a abrir la página y la app sigue.
        override fun onRenderProcessGone(view: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
            ErrorLog.note("Navegador", "El motor web se cerró en " + st.url.value)
            BrowserKeep.views.entries.removeAll { it.value === view }
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            st.fileCallback = null; st.canBack.value = false
            if (st.gen.intValue >= 2) try { java.net.URI(st.url.value).let { st.url.value = "${it.scheme}://${it.host}/" } } catch (_: Exception) { }
            if (st.gen.intValue < 4) st.gen.intValue++ else toast(app, L("Esta página cierra el navegador; prueba en Chrome", "This page crashes the browser; try Chrome"))
            try { view.destroy() } catch (_: Exception) { }
            return true
        }
        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
            val s = req.url.scheme ?: return true
            return s != "http" && s != "https"       // nada de abrir otras apps ni enlaces raros
        }
        override fun onPageStarted(view: WebView, u: String, favicon: Bitmap?) { st.url.value = u }
        override fun doUpdateVisitedHistory(view: WebView, u: String, isReload: Boolean) { st.url.value = u; st.canBack.value = view.canGoBack() }
        override fun onPageCommitVisible(view: WebView, u: String) { if (isGoogleDocs(u)) view.evaluateJavascript(WIDE_JS, null) }
        override fun onPageFinished(view: WebView, u: String) {
            if (isGoogleDocs(u)) view.evaluateJavascript(WIDE_JS, null)
            try { java.net.URI(u).host?.removePrefix("www.")?.let { Recents.addSite(it) } } catch (_: Exception) { }
            if (u.contains("translate.google.")) view.evaluateJavascript(KEEP_BLOBS_JS, null)     // por si el motor web es antiguo
            if (CoverPick.target == null && Prefs.getString("browserTr", "1") == "1" && !u.contains("translate.google")) translatePage(view, st)
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, p: Int) { st.progress.intValue = p }
        override fun onReceivedTitle(view: WebView, t: String?) { st.title.value = t.orEmpty() }
        override fun onShowFileChooser(view: WebView, cb: android.webkit.ValueCallback<Array<android.net.Uri>>, params: FileChooserParams): Boolean {
            st.fileCallback?.onReceiveValue(null)
            st.fileCallback = cb; st.wantFile.value = true
            return true
        }
    }
    // Descargas (por ejemplo, el documento traducido por Google) → Descargas/Shorekeeper.
    setDownloadListener { dlUrl, ua, disposition, mime, _ ->
        try {
            if (dlUrl.startsWith("blob:") || dlUrl.startsWith("data:")) {
                // Google Traductor entrega el documento como «blob»: lo lee la propia página y se guarda aquí.
                val token = java.util.UUID.randomUUID().toString(); st.saveToken = token
                toast(app, L("Guardando el archivo…", "Saving the file…"))
                evaluateJavascript(BLOB_JS.replace("%URL%", org.json.JSONObject.quote(dlUrl)).replace("%TOKEN%", token)
                    .replace("%MIME%", org.json.JSONObject.quote(mime.orEmpty())), null)
                return@setDownloadListener
            }
            if (!dlUrl.startsWith("http")) { toast(app, L("Este archivo no se puede descargar dentro de la app", "This file can't be downloaded in the app")); return@setDownloadListener }
            val name = android.webkit.URLUtil.guessFileName(dlUrl, disposition, mime)
            val req = android.app.DownloadManager.Request(android.net.Uri.parse(dlUrl))
                .addRequestHeader("User-Agent", ua)
                .setMimeType(mime)
                .setTitle(name)
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "Shorekeeper/$name")
            android.webkit.CookieManager.getInstance().getCookie(dlUrl)?.let { req.addRequestHeader("Cookie", it) }
            (app.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(req)
            toast(app, L("Descargando «$name» en Descargas/Shorekeeper", "Downloading \"$name\" to Downloads/Shorekeeper"))
        } catch (e: Exception) { toast(app, e.message ?: "error") }
    }
    addJavascriptInterface(SaveBridge(this, st), "SKDL")
    addJavascriptInterface(TranslateBridge(this, st.scope) { st.trState.value = it }, "SK")
    addJavascriptInterface(GoogleBridge(this) { st.trState.value = it }, "SKGT")
    // Tiene que llegar también a los marcos aislados, que no tienen dirección propia; el guion solo actúa en Google Traductor.
    if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
        try { androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, KEEP_BLOBS_JS, setOf("*")) } catch (e: Exception) { ErrorLog.record("Navegador", e) }
    loadUrl(st.url.value)
}

/**
 * Google Traductor crea el documento traducido en memoria dentro de un marco aislado (origen «null»), que la página
 * de fuera no puede leer. Este guion se pone antes de que cargue nada: el marco manda una copia a la página principal,
 * que guarda las últimas. Fuera de Google Traductor no hace nada.
 */
private const val KEEP_BLOBS_JS = """
(function(){
 var G = 'https://translate.google.com', top_ = window === window.top;
 if (window.__skBlobs) return;
 if (location.origin !== G) {
  var a = location.ancestorOrigins, ok = false;
  for (var i = 0; !top_ && a && i < a.length; i++) if (a[i] === G) ok = true;
  if (!ok) return;
 }
 var m = {}, k = [], make = URL.createObjectURL;
 Object.defineProperty(window, '__skBlobs', { value: m });
 function keep(u, b){ m[u] = b; k.push(u); if (k.length > 8) delete m[k.shift()]; }
 URL.createObjectURL = function(b){
  var u = make.apply(URL, arguments);
  try { if (b instanceof Blob) { if (top_) keep(u, b); else window.top.postMessage({ skBlob: u, b: b }, G); } } catch (e) { }
  return u;
 };
 if (top_) window.addEventListener('message', function(e){
  var d = e.data;
  if (d && typeof d.skBlob === 'string' && d.b instanceof Blob) { e.stopImmediatePropagation(); keep(d.skBlob, d.b); }
 }, true);
})();
"""

/** Lee un archivo que la página creó en memoria y lo pasa a la app. */
private const val BLOB_JS = """
(function(){
 var url = %URL%, left = 20;
 function no(e){ SKDL.fail('%TOKEN%', String(e && e.message || e)); }
 function send(b){
  var f = new FileReader();
  f.onload = function(){ var s = String(f.result); SKDL.save('%TOKEN%', b.type || %MIME%, s.substring(s.indexOf(',') + 1)); };
  f.onerror = function(){ no(f.error || 'lectura'); };
  f.readAsDataURL(b);
 }
 function look(){
  var m = window.__skBlobs;
  if (m && m[url]) return send(m[url]);
  if (m && left-- > 0) return setTimeout(look, 150);      // la copia del marco puede tardar un instante
  try { fetch(url).then(function(r){ return r.blob(); }).then(send).catch(no); } catch (e) { no(e); }
 }
 look();
})();
"""

/** Guarda esa descarga en Descargas/Shorekeeper. Solo acepta la que el usuario acaba de pedir (permiso de un solo uso). */
private class SaveBridge(private val web: WebView, private val st: BrowserState) {
    private fun take(token: String): Boolean = synchronized(st) { (token.isNotEmpty() && token == st.saveToken).also { if (it) st.saveToken = "" } }

    @android.webkit.JavascriptInterface
    fun save(token: String, mime: String, b64: String) {
        if (!take(token)) return
        val msg = try {
            val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            val type = mime.substringBefore(';').trim().ifBlank { "application/octet-stream" }
            val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
                ?: if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) "docx" else "bin"
            val job = ManualTranslate.pending
            if (job != null && ext == "docx" && ManualTranslate.sameAsOriginal(bytes, job)) { web.post { ManualTranslate.translateFile(App.ctx, job.savedAs) { bytes } }; return }
            if (bytes.contentHashCode() == ManualTranslate.uploaded) { web.post { toast(App.ctx, L("Google devolvió el archivo sin traducir. Con un DOCX, la app lo traduce sola", "Google returned the file untranslated. With a DOCX, the app translates it itself")) }; return }
            val base = job?.savedAs?.substringBefore(" (para traducir)")?.let { "$it (traducido)" } ?: "Descarga"
            val name = safeFileName(base) + "." + ext
            saveToDownloads(App.ctx, name, type) { it.write(bytes) }
            L("Guardado en Descargas/Shorekeeper: ", "Saved to Downloads/Shorekeeper: ") + name
        } catch (e: Exception) { ErrorLog.record("Guardar descarga", e); L("No se pudo guardar: ", "Couldn't save: ") + e.message }
        web.post { toast(App.ctx, msg) }
    }

    @android.webkit.JavascriptInterface
    fun fail(token: String, why: String) {
        if (!take(token)) return
        ErrorLog.note("Navegador", "Descarga sin guardar: " + why.take(200))
        web.post { toast(App.ctx, L("No se pudo guardar. Recarga la página, sube el archivo otra vez y vuelve a descargarlo", "Couldn't save it. Reload the page, upload the file again and download it once more")) }
    }
}
