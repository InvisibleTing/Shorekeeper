package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLEncoder

/** Significados del Wikcionario (libre, CC BY-SA). */
object Dictionary {
    class Entry(val word: String, val meanings: List<String>)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    private fun page(lang: String, word: String): Element? {
        val url = "https://$lang.wiktionary.org/w/api.php?action=parse&format=json&prop=text&redirects=1&disableeditsection=1&page=" + URLEncoder.encode(word, "UTF-8")
        // Wikimedia pide que cada programa diga quién es.
        val req = Request.Builder().url(url).header("User-Agent", "Shorekeeper (https://github.com/InvisibleTing/Shorekeeper)").build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val o = JSONObject(r.body!!.string()).optJSONObject("parse") ?: return null
            return Jsoup.parse(o.getJSONObject("text").getString("*")).body()
        }
    }

    private fun meanings(body: Element, section: String): List<String> {
        body.select("style, sup, .reference, table, .mw-editsection, figure").remove()
        val out = ArrayList<String>(); var inside = false
        fun take(e: Element) {
            val c = e.clone(); c.select("ul, ol, dl").remove()
            val t = c.text().trim().trimEnd(':')
            if (t.length > 2 && out.size < 8) out += t
        }
        // Se recorre en orden: solo cuenta lo que va bajo el título del idioma.
        for (e in body.allElements) {
            if (e.tagName() == "h2") { inside = e.text().startsWith(section); continue }
            if (!inside) continue
            if (e.tagName() == "dt" && Regex("^\\d+").containsMatchIn(e.text().trim())) e.nextElementSibling()?.takeIf { it.tagName() == "dd" }?.let { take(it) }
            else if (e.tagName() == "li" && e.parent()?.tagName() == "ol" && e.parents().none { it.tagName() == "li" }) take(e)
        }
        return out.distinct()
    }

    /** Busca [word]; si es una forma («corría»), también su palabra base. */
    fun find(word: String): Entry? {
        val w = word.trim(); val id = Prefs.targetLang + "|" + w
        cache[id]?.let { return it }
        val (lang, section) = if (Prefs.targetLang.startsWith("en")) "en" to "English" else "es" to "Español"
        for (x in listOf(w.lowercase(), w).distinct()) {
            val m = page(lang, x)?.let { meanings(it, section) }.orEmpty()
            if (m.isEmpty()) continue
            val base = m.firstNotNullOfOrNull { Regex("(?i)\\b(?:forma|plural|femenino|participio|gerundio|persona|singular|enclític|infinitivo)\\b.{0,160}\\b(?:de|del verbo)\\s+(\\p{L}+)[.,;)]?\\s*$").find(it)?.groupValues?.get(1) }
            val more = if (base != null && base != x) try { page(lang, base)?.let { meanings(it, section) }.orEmpty().map { "$base: $it" } } catch (e: Exception) { emptyList() } else emptyList()
            return Entry(x, (m.take(if (more.isEmpty()) 8 else 2) + more).take(8)).also { cache[id] = it }
        }
        return null
    }
}

/** Lo que se abre al mantener pulsada una palabra en el lector. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordSheet(word: String, onRead: () -> Unit, onName: () -> Unit, onSelect: () -> Unit, onCopy: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var entry by remember(word) { mutableStateOf<Dictionary.Entry?>(null) }
    var state by remember(word) { mutableStateOf("") }          // "", "no", o el error
    var tr by remember(word) { mutableStateOf("") }
    LaunchedEffect(word) {
        if (word.isBlank()) return@LaunchedEffect
        try { entry = withContext(Dispatchers.IO) { Dictionary.find(word) }; if (entry == null) state = "no" }
        catch (e: CancellationException) { throw e } catch (e: Exception) { state = L("Sin conexión con el diccionario", "Dictionary unavailable") }
        if (entry == null) try {
            val t = withContext(Dispatchers.IO) { Translator.translate(listOf(word), "auto", Prefs.targetLang) }.firstOrNull().orEmpty().trim()
            if (!t.equals(word, true)) tr = t
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    ModalBottomSheet(modifier = Modifier.warmTint(), onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRead, Modifier.weight(1f)) { Text(L("Escuchar desde aquí", "Listen from here"), maxLines = 1) }
                OutlinedButton(onClick = onCopy) { Text(L("Copiar", "Copy")) }
            }
            TextButton(onClick = onSelect, Modifier.fillMaxWidth()) { Text(L("Elegir un trozo de texto", "Choose some text")) }
            if (word.isNotBlank()) {
                Gap(12)
                Text(word, style = MaterialTheme.typography.headlineSmall)
                if (tr.isNotBlank()) Text(L("Traducción: ", "Translation: ") + tr, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                val e = entry
                when {
                    e != null -> {
                        e.meanings.forEachIndexed { i, m -> Text("${i + 1}. $m", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium) }
                        Text(L("Wikcionario, CC BY-SA", "Wiktionary, CC BY-SA"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state == "no" -> Text(L("No está en el diccionario. Puede ser un nombre.", "Not in the dictionary. It may be a name."), Modifier.padding(top = 6.dp))
                    state.isNotEmpty() -> Text(state, Modifier.padding(top = 6.dp))
                    else -> Text(L("Buscando el significado…", "Looking it up…"), Modifier.padding(top = 6.dp))
                }
                Gap(8)
                OutlinedButton(onClick = onName, Modifier.fillMaxWidth()) { Text(L("Corregir este nombre en la novela", "Fix this name in the novel")) }
                TextButton(onClick = { onDismiss(); Nav.go(Screen.Browser("https://duckduckgo.com/?q=" + URLEncoder.encode(word + L(" significado", " meaning"), "UTF-8"))) }) { Text(L("Buscar en internet", "Search the web")) }
            }
        }
    }
}
