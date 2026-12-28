package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nombres corregidos: lo que el traductor escribe de varias formas se ve (y se oye) siempre igual.
 * El texto guardado no cambia: se corrige al mostrarlo, así que se puede deshacer cuando quieras.
 */
object Names {
    /** [from] = las formas equivocadas; [to] = la correcta. */
    data class Rule(val from: List<String>, val to: String)
    const val ALL = "*"
    var ver by mutableIntStateOf(0); private set

    fun load(id: String): List<Rule> = try {
        val a = JSONArray(Prefs.getString("nombres:$id", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Rule(o.getJSONArray("de").let { d -> (0 until d.length()).map { d.getString(it) } }, o.getString("a")) } }
    } catch (e: Exception) { emptyList() }

    fun save(id: String, rules: List<Rule>) {
        Prefs.setString("nombres:$id", JSONArray(rules.map { JSONObject().put("de", JSONArray(it.from)).put("a", it.to) }).toString())
        ver++
    }

    /** Añade formas a un nombre que ya estaba, o crea la regla. */
    fun add(id: String, from: List<String>, to: String) {
        val clean = from.map { it.trim() }.filter { it.isNotEmpty() && it != to }.distinct()
        if (clean.isEmpty() || to.isBlank()) return
        val old = load(id).map { r -> r.copy(from = r.from - clean.toSet()) }.filter { it.from.isNotEmpty() }
        val i = old.indexOfFirst { it.to == to }
        save(id, if (i >= 0) old.toMutableList().also { it[i] = Rule((old[i].from + clean).distinct(), to) } else old + Rule(clean, to))
    }

    /** Las de esta novela, las de sus otras partes y las que valen para todas. */
    fun of(key: String): Fixer {
        val ids = listOf(key) + (Parts.groupOf(key)?.parts?.map { it.key } ?: emptyList()) + ALL
        val map = LinkedHashMap<String, String>()
        for (id in ids.distinct()) for (r in load(id)) for (f in r.from) map.putIfAbsent(f, r.to)
        return Fixer(map)
    }

    /** Las palabras con mayúscula que más se repiten en medio de una frase: casi siempre son nombres. */
    fun guess(paras: List<String>): List<String> {
        val count = HashMap<String, Int>()
        val r = Regex("(?<=[\\p{Ll},;] )\\p{Lu}[\\p{L}'’-]+(?: \\p{Lu}[\\p{L}'’-]+){0,2}")
        for (p in paras) if (!p.startsWith(IMG)) for (m in r.findAll(p)) count.merge(m.value, 1, Int::plus)
        return count.entries.sortedByDescending { it.value }.take(16).map { it.key }
    }
}

/** Aplica las correcciones de una vez: lo ya corregido no se vuelve a tocar. */
class Fixer(private val map: Map<String, String>) {
    val empty get() = map.isEmpty()
    private val low = map.entries.filter { e -> e.key.none { it.isUpperCase() } }.associate { it.key.lowercase() to it.value }
    // Palabras completas (el chino y el japonés no separan palabras). Escrito en minúsculas vale también con mayúscula inicial.
    private val regex: Regex? = if (map.isEmpty()) null else Regex(map.keys.sortedByDescending { it.length }.joinToString("|") { k ->
        val body = if (k.any { it.isUpperCase() }) Regex.escape(k) else "(?i:" + Regex.escape(k) + ")"
        (if (word(k.first())) "(?<![\\p{L}\\p{N}])" else "") + body + (if (word(k.last())) "(?![\\p{L}\\p{N}])" else "")
    })
    private fun word(c: Char) = c.isLetterOrDigit() && c.code < 0x2E80

    fun fix(s: String): String = if (regex == null || s.startsWith(IMG)) s else regex.replace(s) { m -> map[m.value] ?: low[m.value.lowercase()] ?: m.value }
    fun fix(l: List<String>): List<String> = if (regex == null) l else l.map { fix(it) }
}

/** Corregir un nombre: formas equivocadas → la correcta. [start] = la palabra que se tocó. */
@Composable
fun NamesDialog(key: String, start: String, paras: List<String>, onDismiss: () -> Unit) {
    var from by remember { mutableStateOf(start) }
    var to by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(false) }
    val seen = remember(paras) { Names.guess(paras) }
    val rules = remember(Names.ver) { Names.load(key).map { key to it } + Names.load(Names.ALL).map { Names.ALL to it } }
    AlertDialog(modifier = Modifier.warmTint(), 
        onDismissRequest = onDismiss,
        title = { Text(L("Corregir nombres", "Fix names")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(from, { from = it }, Modifier.fillMaxWidth(), label = { Text(L("Sale escrito así", "It appears as")) },
                    supportingText = { Text(L("Si sale de varias formas, sepáralas con comas", "Several spellings? Separate them with commas")) })
                if (seen.isNotEmpty()) {
                    Text(L("Nombres de este capítulo", "Names in this chapter"), style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (w in seen) {
                            val on = from.split(',').any { it.trim() == w }
                            FilterChip(on, { from = if (on) from.split(',').map { it.trim() }.filter { it != w }.joinToString(", ") else listOf(from.trim(), w).filter { it.isNotEmpty() }.joinToString(", ") }, { Text(w) })
                        }
                    }
                    Gap(6)
                }
                OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(L("Debe decir", "It should say")) })
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!all, { all = false }, { Text(L("Esta novela", "This novel")) })
                    FilterChip(all, { all = true }, { Text(L("Todas", "All novels")) })
                }
                if (rules.isNotEmpty()) {
                    Gap(8)
                    Text(L("Ya corregidos (toca la ✕ para deshacer)", "Already fixed (tap ✕ to undo)"), style = MaterialTheme.typography.labelMedium)
                    for ((id, r) in rules) Row(Modifier.fillMaxWidth().clickable { from = r.from.joinToString(", "); to = r.to; all = id == Names.ALL }, verticalAlignment = Alignment.CenterVertically) {
                        Text(r.from.joinToString(", ") + "  →  " + r.to + (if (id == Names.ALL) L("  · todas", "  · all") else ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        IconButton(onClick = { Names.save(id, Names.load(id) - r) }) { Icon(Icons.Default.Clear, L("Deshacer", "Undo")) }
                    }
                }
            }
        },
        confirmButton = { Button(enabled = from.isNotBlank() && to.isNotBlank(), onClick = {
            Names.add(if (all) Names.ALL else key, from.split(',', '，'), to.trim()); onDismiss()
        }) { Text(L("Corregir", "Fix")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Cerrar", "Close")) } },
    )
}
