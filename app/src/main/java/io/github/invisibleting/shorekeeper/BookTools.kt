package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Marcadores de cada novela: capítulo, párrafo y un trozo del texto para reconocerlo. */
object Marks {
    data class Mark(val path: String, val pos: Int, val text: String, val at: Long)
    var ver by mutableIntStateOf(0); private set

    fun of(key: String): List<Mark> = try {
        val a = JSONArray(Prefs.getString("marcas:$key", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { Mark(it.getString("c"), it.getInt("p"), it.optString("t"), it.optLong("f")) } }
    } catch (e: Exception) { emptyList() }

    private fun save(key: String, l: List<Mark>) {
        Prefs.setString("marcas:$key", JSONArray(l.map { JSONObject().put("c", it.path).put("p", it.pos).put("t", it.text).put("f", it.at) }).toString())
        ver++
    }
    fun remove(key: String, m: Mark) = save(key, of(key) - m)
    /** Pone un marcador, o lo quita si ya estaba. Devuelve si quedó puesto. */
    fun flip(key: String, path: String, pos: Int, text: String): Boolean {
        val l = of(key); val old = l.firstOrNull { it.path == path && it.pos == pos }
        save(key, if (old != null) l - old else l + Mark(path, pos, text.take(140), System.currentTimeMillis()))
        return old == null
    }
}

/** Ritmo de lectura (palabras por minuto), medido mientras lees con la vista. */
object Pace {
    private var words = Prefs.getString("ritmoPal", "0").toFloatOrNull() ?: 0f
    private var ms = Prefs.getString("ritmoMs", "0").toFloatOrNull() ?: 0f
    val known get() = words >= 300f
    val wpm: Int get() = if (known && ms > 0) (words / (ms / 60_000f)).toInt().coerceIn(60, 900) else 230

    fun add(w: Int, t: Long) {
        // Solo cuentan avances creíbles: ni saltos ni la pantalla olvidada.
        if (w < 5 || t < 1500 || t > 300_000 || w / (t / 60_000f) !in 50f..900f) return
        words += w; ms += t
        if (words > 40_000f) { words /= 2; ms /= 2 }      // lo reciente pesa más
        Prefs.setString("ritmoPal", words.toString()); Prefs.setString("ritmoMs", ms.toString())
    }

    /** Palabras de un texto. El chino y el japonés no las separan: cuentan unas 0,6 por letra. */
    fun count(s: String): Int {
        if (s.startsWith(IMG)) return 0
        var n = 0; var inside = false; var cjk = 0
        for (c in s) {
            if (c.code in 0x3040..0x9FFF) { cjk++; inside = false }
            else if (c.isLetterOrDigit()) { if (!inside) { n++; inside = true } } else if (c != '\'' && c != '’') inside = false
        }
        return n + (cjk * 0.6f).toInt()
    }
    fun count(l: List<String>) = l.sumOf { count(it) }

    fun time(w: Int): String {
        val m = Math.round(w / wpm.toFloat())
        return if (m < 1) L("menos de 1 min", "less than 1 min") else if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
    }
}

/** Texto de un capítulo tal como se lee (traducido si [tr]), sin usar internet. null = no está en el teléfono. */
private suspend fun savedText(n: LibNovel, path: String, tr: Boolean): List<String>? {
    if (tr) Library.loadTranslation(n.key, path, Prefs.targetLang)?.let { return it }
    return if (path.startsWith("ref:")) try { fetchChapter(n, path, false) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        else Library.loadText(n.key, path)
}

/** Buscar sin fijarse en mayúsculas ni tildes. Conserva la posición de cada letra. */
object Fold {
    private val table = HashMap<Char, Char>()
    private fun one(c: Char): Char = if (c.code < 128) c.lowercaseChar() else table.getOrPut(c) { java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)[0].lowercaseChar() }
    @Synchronized fun fold(s: String) = String(CharArray(s.length) { one(s[it]) })
    fun all(text: String, folded: String): List<IntRange> {
        if (folded.isEmpty()) return emptyList()
        val t = fold(text); val out = ArrayList<IntRange>(); var i = t.indexOf(folded)
        while (i >= 0) { out += i until i + folded.length; i = t.indexOf(folded, i + folded.length) }
        return out
    }
}

/** Capítulos y marcadores, con buscador y orden invertido. [onGo] recibe el capítulo y, si es un marcador, su lugar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterSheet(key: String, chapters: List<ChapterState>, index: Int, onGo: (Int, Int?) -> Unit, onDismiss: () -> Unit) {
    var marks by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var down by remember { mutableStateOf(Prefs.getString("capsAlReves", "") == "1") }
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).imePadding()) {
            val saved = remember(Marks.ver) { val at = chapters.withIndex().associate { it.value.path to it.index }; Marks.of(key).mapNotNull { m -> at[m.path]?.let { it to m } }.sortedWith(compareBy({ it.first }, { it.second.pos })) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!marks, { marks = false }, { Text(L("Capítulos", "Chapters")) })
                FilterChip(marks, { marks = true }, { Text(L("Marcadores", "Bookmarks") + if (saved.isNotEmpty()) " ${saved.size}" else "") })
                Box(Modifier.weight(1f))
                if (!marks) IconButton(onClick = { down = !down; Prefs.setString("capsAlReves", if (down) "1" else "") }) {
                    Icon(painterResource(R.drawable.ic_swap), L("Invertir el orden", "Reverse order"), tint = if (down) c.primary else c.onSurface)
                }
            }
            if (marks) {
                if (saved.isEmpty()) Text(L("Aún no hay marcadores. Mientras lees, toca el centro de la pantalla y luego el icono de marcador.", "No bookmarks yet. While reading, tap the center of the screen and then the bookmark icon."),
                    Modifier.padding(24.dp), color = c.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(saved, key = { it.second.path + "|" + it.second.pos }) { (i, m) ->
                        Row(Modifier.fillMaxWidth().clickable { onGo(i, m.pos) }.padding(start = 20.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(chapters[i].name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text(m.text, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            }
                            IconButton(onClick = { Marks.remove(key, m) }) { Icon(Icons.Default.Clear, L("Quitar marcador", "Remove bookmark")) }
                        }
                    }
                }
            } else {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text(L("Nombre o número de capítulo", "Chapter name or number")) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Clear, L("Borrar", "Clear")) } })
                val shown = remember(q, down) {
                    val f = Fold.fold(q.trim()); val num = f.toIntOrNull()
                    val l = chapters.indices.filter { i -> f.isEmpty() || Fold.fold(chapters[i].name).contains(f) || num == i + 1 }
                    if (down) l.reversed() else l
                }
                val cl: LazyListState = rememberLazyListState()
                LaunchedEffect(down, q.isEmpty()) { if (q.isEmpty()) cl.scrollToItem((shown.indexOf(index) - 3).coerceAtLeast(0)) }
                if (shown.isEmpty()) Text(L("Ningún capítulo coincide", "No chapter matches"), Modifier.padding(24.dp), color = c.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().padding(top = 6.dp), state = cl) {
                    items(shown, key = { it }) { i ->
                        val ch = chapters[i]
                        Row(Modifier.fillMaxWidth().clickable { onGo(i, null) }.background(if (i == index) c.primaryContainer else Color.Transparent).padding(horizontal = 20.dp, vertical = 12.dp)) {
                            Text(ch.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (ch.read && i != index) c.onSurfaceVariant else c.onSurface)
                            if (saved.any { it.first == i }) Icon(painterResource(R.drawable.ic_bookmark_on), null, Modifier.padding(horizontal = 6.dp).height(16.dp), tint = c.primary)
                            if (ch.read) Text("✓", color = c.onSurfaceVariant)
                            if (ch.downloaded) Text(" ↓", color = c.primary)
                        }
                    }
                }
            }
        }
    }
}

/** Busca una palabra o frase en los capítulos que están en el teléfono. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelSearchSheet(n: LibNovel, chapters: List<ChapterState>, translated: Boolean, start: String, onGo: (Int, Int, String) -> Unit, onDismiss: () -> Unit) {
    class Hit(val ch: Int, val pos: Int, val text: String, val at: IntRange)
    var q by remember { mutableStateOf(start) }
    val hits = remember { mutableStateListOf<Hit>() }
    var done by remember { mutableIntStateOf(0) }
    var missing by remember { mutableIntStateOf(0) }
    var asked by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val max = 300
    fun search() {
        val f = Fold.fold(q.trim()); if (f.length < 2) return
        keyboard?.hide(); job?.cancel(); hits.clear(); done = 0; missing = 0; asked = q.trim(); running = true
        val fixer = Names.of(n.key)
        job = scope.launch {
            for ((i, c) in chapters.withIndex()) {
                if (hits.size >= max) break
                val found = withContext(Dispatchers.IO) {
                    savedText(n, c.path, translated)?.let { l ->
                        val out = ArrayList<Hit>()
                        fixer.fix(l).forEachIndexed { p, s -> if (!s.startsWith(IMG)) Fold.all(s, f).firstOrNull()?.let { out += Hit(i, p + 1, s, it) } }
                        out
                    }
                }
                if (found == null) missing++ else hits.addAll(found.take(max - hits.size))
                done = i + 1
            }
            running = false
        }
    }
    LaunchedEffect(Unit) { if (start.isNotBlank()) search() }
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).imePadding()) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, label = { Text(L("Buscar en la novela", "Search in the novel")) },
                placeholder = { Text(L("Un nombre, una frase…", "A name, a phrase…")) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
                trailingIcon = { IconButton(onClick = { search() }) { Icon(Icons.Default.Search, L("Buscar", "Search")) } })
            if (asked.isNotEmpty()) {
                if (running) LinearProgressIndicator({ done / chapters.size.coerceAtLeast(1).toFloat() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
                Text((if (hits.size >= max) L("Primeros $max resultados", "First $max results") else if (hits.isEmpty() && !running) L("«$asked» no aparece", "\"$asked\" not found")
                    else if (hits.size == 1) L("1 resultado", "1 result") else L("${hits.size} resultados", "${hits.size} results")) +
                    (if (missing > 0) L(" · $missing capítulos sin descargar no se revisaron", " · $missing chapters not downloaded were skipped") else ""),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            LazyColumn(Modifier.fillMaxWidth()) {
                items(hits.size) { k ->
                    val h = hits[k]
                    Column(Modifier.fillMaxWidth().clickable { onGo(h.ch, h.pos, asked) }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        if (k == 0 || hits[k - 1].ch != h.ch) Text(chapters[h.ch].name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, color = c.primary)
                        val from = (h.at.first - 50).coerceAtLeast(0); val to = (h.at.last + 91).coerceAtMost(h.text.length)
                        Text(buildAnnotatedString {
                            if (from > 0) append("…")
                            val o = length - from
                            append(h.text.substring(from, to)); if (to < h.text.length) append("…")
                            addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = c.primary), h.at.first + o, h.at.last + 1 + o)
                        }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

/** Palabras de cada capítulo del teléfono; se guardan para no contarlas otra vez. */
private suspend fun wordCounts(n: LibNovel, chapters: List<ChapterState>, onStep: (Int, Int, Int) -> Unit) = withContext(Dispatchers.IO) {
    val f = File(Library.dir(n.key), "palabras.json")
    val o = try { JSONObject(f.readText()) } catch (_: Exception) { JSONObject() }
    var sum = 0; var have = 0; var changed = false
    for ((i, c) in chapters.withIndex()) {
        val id = sha(c.path)
        var w = o.optInt(id, -1)
        if (w < 0) { val t = savedText(n, c.path, false); if (t != null) { w = Pace.count(t); o.put(id, w); changed = true } }
        if (w >= 0) { sum += w; have++ }
        if (i % 5 == 4 || i == chapters.lastIndex) withContext(Dispatchers.Main) { onStep(i + 1, have, sum) }
    }
    if (changed) try { f.writeText(o.toString()) } catch (_: Exception) { }
}

/** Información del libro: qué es, cuánto mide, cuánto llevas y cuánto te falta. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookInfoSheet(n: LibNovel, chapters: List<ChapterState>, index: Int, left: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var seen by remember { mutableIntStateOf(0) }; var have by remember { mutableIntStateOf(0) }; var words by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<NovelFiles.Item>>(emptyList()) }
    LaunchedEffect(n.key) { files = withContext(Dispatchers.IO) { NovelFiles.of(ctx, n) } }
    LaunchedEffect(n.key) { try { wordCounts(n, chapters) { a, b, c -> seen = a; have = b; words = c } } catch (e: CancellationException) { throw e } catch (e: Exception) { ErrorLog.record("Contar palabras", e) } }
    val nf = remember { java.text.NumberFormat.getIntegerInstance(if (Lang.code == "es") Locale("es", "MX") else Locale.US) }
    val c = MaterialTheme.colorScheme
    @Composable fun line(a: String, b: String) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(a, Modifier.weight(1f), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium); HGap(12)
        Text(b, style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1.2f))
    }
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 660.dp).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(n.cover, n.title, Modifier.width(84.dp), corner = 10)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(n.title, style = MaterialTheme.typography.titleLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (n.author.isNotBlank()) Text(n.author, color = c.onSurfaceVariant)
                }
            }
            Gap(14)
            val average = if (have > 0) words / have else 0
            // Lo que falta: el resto de este capítulo más los siguientes, con el promedio de los que hay en el teléfono.
            line(L("Te falta de este capítulo", "Left in this chapter"), Pace.time(left))
            if (average > 0) line(L("Te falta de la novela", "Left in the novel"), "≈ " + Pace.time(left + average * (chapters.size - index - 1)))
            line(L("Tu velocidad", "Your speed"), "${Pace.wpm} " + L("palabras/min", "words/min") + if (Pace.known) "" else L(" (estimada)", " (estimate)"))
            line(L("Tiempo con esta novela", "Time with this novel"), Stats.hours(Stats.of(n.key)))
            Gap(8)
            line(L("Capítulo", "Chapter"), L("${index + 1} de ${chapters.size}", "${index + 1} of ${chapters.size}"))
            line(L("Leídos", "Read"), "${chapters.count { it.read }}")
            line(L("En el teléfono", "On the phone"), "${chapters.count { it.downloaded }}")
            line(L("Palabras", "Words"), if (seen < chapters.size) L("contando…", "counting…") + " $seen/${chapters.size}"
                else if (have == 0) L("sin capítulos descargados", "no downloaded chapters")
                else if (have < chapters.size) L("${nf.format(words)} en $have capítulos", "${nf.format(words)} in $have chapters") else nf.format(words))
            if (n.sourceId != "local") line(L("Fuente", "Source"), Sources.get(n.sourceId)?.name ?: n.sourceId)
            for (f in files) line(L("Archivo", "File"), f.name + "\n" + (if (f.size < 1048576) "${(f.size / 1024).coerceAtLeast(1)} KB" else String.format(Locale.US, "%.1f MB", f.size / 1048576.0)))
            if (n.summary.isNotBlank()) { Gap(10); Text(L("Sinopsis", "Synopsis"), style = MaterialTheme.typography.titleSmall); Text(n.summary, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** La barra de avance del capítulo: se arrastra para saltar. */
@Composable
fun ChapterBar(list: LazyListState, accent: Color, fg: Color, label: String, onDrag: () -> Unit) {
    val scope = rememberCoroutineScope()
    var drag by remember { mutableFloatStateOf(-1f) }
    val total = (list.layoutInfo.totalItemsCount - 1).coerceAtLeast(1)
    val at = if (!list.canScrollForward && list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemIndex.toFloat() / total).coerceIn(0f, 1f)
    val v = if (drag >= 0f) drag else at
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
        Slider(v, { drag = it; onDrag(); scope.launch { list.scrollToItem((it * total).toInt()) } }, Modifier.weight(1f).height(36.dp).padding(horizontal = 10.dp), onValueChangeFinished = { drag = -1f },
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = fg.copy(alpha = 0.2f)))
        Text("${(v * 100).toInt()} %", Modifier.width(44.dp), style = MaterialTheme.typography.labelMedium, color = fg)
    }
}
