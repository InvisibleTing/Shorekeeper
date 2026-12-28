package io.github.invisibleting.shorekeeper

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** Lo que la voz se salta: enlaces, adornos, avisos de los sitios y las frases que tú digas. En la pantalla el texto sigue igual. */
object VoiceFilter {
    private val LINK = Regex("(?i)\\b(?:https?://|www\\.)\\S+|\\b[\\w-]+(?:\\s?\\.\\s?|\\s?\\(?\\bpunto\\b\\)?\\s?)(?:com|net|org|io|me|cc|xyz|top|site|info|co)\\b(?:/\\S*)?")
    private val DECOR = Regex("[*_~#=|<>^`•●○◆◇■□▪▫★☆♥♡❤♪♫※→←↑↓⇒➤►▶✦✧✨〜—–-]{2,}|[*_~#=|<>^`•●○◆◇■□▪▫★☆♥♡❤♪♫※→←↑↓⇒➤►▶✦✧✨]|[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]")
    private val SQUARE = Regex("\\[[^\\]]{0,200}]|【[^】]{0,200}】")
    private const val SITE = "(?:(?:sitio|p[aá]gina) web|website|webnovel|telegram|discord|patreon|ko-?fi|\\.\\s?(?:com|net|org|me|io|cc|xyz)\\b)"
    // Hace falta que nombren un sitio: «lee la carta en el sitio acordado» es parte de la historia.
    private val ADS = listOf(
        "\\b(?:visita|visite|visiten|lee|lea|lean|l[eé]el[oa]|leer|encuentra|sigue|busca|s[ií]gue(?:nos|me)|[uú]nete|apoya|ap[oó]ya(?:nos|me)|dona|suscr[ií]b\\p{L}*)\\b.{0,90}$SITE",
        "\\b(?:este|el) (?:cap[ií]tulo|contenido)\\b.{0,30}\\b(?:actualiz|public|subi|sub[eo]|toma|roba|copia|alojad)\\p{L}*.{0,60}$SITE",
        "\\bsi (?:encuentras?|ves|notas?|detectas?|hay)\\b.{0,30}\\b(?:error|errores)\\b.{0,80}\\b(?:enlaces?|cap[ií]tulo|av[ií]sa|h[aá]z|inf[oó]rma|report|corregir)",
        "\\b(?:[uú]ltimos?|nuevos?) cap[ií]tulos?\\b.{0,80}$SITE",
        "^\\s*[\\[(【]?\\s*(?:traductor|traductora|traducci[oó]n|traducido por|editora?|editado por|corrector|translator|translated by|edited by|proofread(?:er)?|tl|tlc)\\s*[:：].{0,60}$",
        "\\b(?:visit|read|follow|find|search|join|support|donate)\\b.{0,90}$SITE",
        "\\b(?:this|the) (?:chapter|content)\\b.{0,30}\\b(?:updated|uploaded|published|stolen|hosted)\\b.{0,20}\\b(?:by|from|at|on)\\b",
        "\\bif you (?:find|see|notice) any (?:errors?|broken)",
        "(?:请|請)?(?:记住|記住|收藏|访问|訪問).{0,20}(?:本站|网址|網址|域名)", "(?:最新章节|最新章節|手机用户|手機用戶).{0,30}(?:阅读|閱讀|访问|訪問)",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    val on: Boolean get() = Prefs.getString("vfOn", "1") == "1"
    val square: Boolean get() = Prefs.getString("vfCorchetes", "0") == "1"
    fun mine(): List<String> = Prefs.getString("vfFrases", "").split('\n').map { it.trim().lowercase() }.filter { it.length >= 2 }

    /** Cambia lo que no se lee por espacios del mismo largo: así el resaltado sigue cayendo en su palabra. */
    fun mask(s: String): String {
        var t = s
        fun hide(r: Regex) { t = r.replace(t) { " ".repeat(it.value.length) } }
        if (on) { hide(LINK); hide(DECOR) }
        if (square) hide(SQUARE)
        return t
    }

    fun skip(s: String, own: List<String> = mine()): Boolean {
        val l = s.lowercase()
        if (own.any { it in l }) return true
        if (on && s.length < 260 && ADS.any { it.containsMatchIn(s) }) return true
        return mask(s).none { it.isLetterOrDigit() }
    }

    /** Quita las frases que no se leen. Si no quedara ninguna, las deja todas. */
    fun units(paras: List<String>, all: List<Utt>): List<Utt> {
        if (!on && !square && mine().isEmpty()) return all
        val own = mine()
        return all.filterNot { skip(paras[it.para].substring(it.start, it.end), own) }.ifEmpty { all }
    }

    /** Lo mismo para el MP3. */
    fun paragraphs(paras: List<String>): List<String> {
        val u = units(paras, splitUnits(paras))
        return u.groupBy { it.para }.toSortedMap().map { (p, l) -> l.joinToString(" ") { mask(paras[p].substring(it.start, it.end)).trim() }.replace(Regex(" {2,}"), " ") }.filter { t -> t.any { it.isLetterOrDigit() } }
    }
}

@Composable
fun VoiceFilterSettings() {
    var on by remember { mutableStateOf(VoiceFilter.on) }
    var sq by remember { mutableStateOf(VoiceFilter.square) }
    var mine by remember { mutableStateOf(Prefs.getString("vfFrases", "")) }
    Column(Modifier.fillMaxWidth()) {
        Text(L("Lo que la voz no lee", "What the voice skips"), style = MaterialTheme.typography.titleMedium)
        SwitchRow(L("Saltar enlaces, adornos y avisos", "Skip links, decorations and notices"), on,
            L("Como «***», «visita tal sitio.com» o «si encuentras errores…». En pantalla se siguen viendo.", "Like \"***\", \"visit site.com\" or \"if you find any errors…\". They stay on screen.")) { on = it; Prefs.setString("vfOn", if (it) "1" else "0"); Speech.refilter() }
        SwitchRow(L("Saltar lo que va entre corchetes", "Skip text in brackets"), sq, L("Notas del traductor como [N/T: …]", "Translator notes like [TN: …]")) { sq = it; Prefs.setString("vfCorchetes", if (it) "1" else "0"); Speech.refilter() }
        OutlinedTextField(mine, { mine = it; Prefs.setString("vfFrases", it) }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 6,
            label = { Text(L("Frases que no quieres oír", "Phrases you don't want to hear")) }, supportingText = { Text(L("Una por línea. Se salta la frase completa que la contenga; vale desde el siguiente capítulo.", "One per line. Any sentence containing it is skipped, from the next chapter on.")) })
    }
}
