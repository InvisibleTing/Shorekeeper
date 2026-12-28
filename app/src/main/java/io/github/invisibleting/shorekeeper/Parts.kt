package io.github.invisibleting.shorekeeper

/** Una novela, o varias partes de la misma juntas. */
data class ShelfEntry(val key: String, val title: String, val parts: List<LibNovel>) {
    val single: Boolean get() = parts.size == 1
    /** La parte que se abrió hace menos (o la primera). */
    val latest: LibNovel get() = parts.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt } ?: parts.first()
    /** Ficha para los carruseles: la parte más reciente con la mejor portada del grupo. */
    val face: LibNovel get() = if (single) parts[0] else latest.copy(cover = CoverCare.best(parts))
}

/**
 * Partes de una misma novela: «Título (1-200)», «Título (201-400)», «Título parte 2», «Título vol. 3»…
 * Se juntan solas si solo cambia ese número. A mano también se puede: LibNovel.group = nombre del grupo, o "-" para no juntarla nunca.
 */
object Parts {
    private const val WORD = "cap(?:[ií]tulos?|s)?|ch(?:apters?|s)?|c"
    private val RANGE = Regex("[\\s_.,:–—-]*[(\\[【（]?\\s*(?:(?:$WORD)\\.?\\s*)?(\\d{1,5})\\s*(?:-|–|—|~|_|a|al|to)\\s*(\\d{1,5})\\s*[)\\]】）]?\\s*$", RegexOption.IGNORE_CASE)
    private val PART = Regex("[\\s_.,:–—-]*[(\\[【（]?\\b(?:parte|part|pt|volumen|volume|vol|tomo|libro|book|temporada|arco)\\b\\.?\\s*(\\d{1,4}|[ivx]{1,5})\\b\\s*[)\\]】）]?\\s*$", RegexOption.IGNORE_CASE)
    private val ZH = Regex("[\\s(（【]*第?\\s*(\\d{1,4})\\s*[卷部册]\\s*[)）】]?\\s*$")
    private val EXT = Regex("\\.(epub|txt|pdf)$", RegexOption.IGNORE_CASE)

    private fun roman(s: String): Int {
        val v = mapOf('i' to 1, 'v' to 5, 'x' to 10); var r = 0
        s.lowercase().forEachIndexed { i, c -> val a = v[c] ?: return 0; r += if (i + 1 < s.length && (v[s[i + 1].lowercaseChar()] ?: 0) > a) -a else a }
        return r
    }

    /** Título sin la parte, y qué número de parte es (null si no lleva). */
    fun split(title: String): Pair<String, Int?> {
        val t = title.trim().replace(EXT, "").trim()
        RANGE.find(t)?.let { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            if (m.range.first > 0 && b > a) return t.substring(0, m.range.first).trim() to a
        }
        for (r in listOf(PART, ZH)) r.find(t)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: roman(m.groupValues[1])
            if (m.range.first > 0 && n > 0) return t.substring(0, m.range.first).trim() to n
        }
        return t to null
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private val order = compareBy<LibNovel>({ split(it.title).second ?: 0 }, { it.title.lowercase() }, { it.addedAt })

    /** Junta las partes sin cambiar el orden de la lista: el grupo sale donde saldría su primera novela. */
    fun entries(list: List<LibNovel>): List<ShelfEntry> {
        val cut = list.associate { it.key to split(it.title) }
        val numbered = cut.values.filter { it.second != null }.mapTo(HashSet()) { norm(it.first) }
        val groups = LinkedHashMap<String, MutableList<LibNovel>>()
        for (n in list) {
            val (base, num) = cut.getValue(n.key); val b = norm(base)
            val id = when {
                n.group == "-" -> n.key
                n.group.isNotEmpty() -> "g:" + n.group
                b.isNotEmpty() && (num != null || b in numbered) -> "a:$b"
                else -> n.key
            }
            groups.getOrPut(id) { ArrayList() } += n
        }
        return groups.map { (id, l) ->
            if (l.size == 1) ShelfEntry(l[0].key, l[0].title, l)
            else ShelfEntry(id, if (id.startsWith("g:")) id.drop(2) else cut.getValue(l[0].key).first, l.sortedWith(order))
        }
    }

    fun groupOf(key: String): ShelfEntry? = entries(Library.novels.values.filter { it.inLibrary }).firstOrNull { e -> !e.single && e.parts.any { it.key == key } }

    /** La parte que sigue a esta novela, si la tienes. */
    fun next(key: String): LibNovel? {
        val p = groupOf(key)?.parts ?: return null
        val i = p.indexOfFirst { it.key == key }; val num = split(p[i].title).second
        // Dos copias de la misma parte no son «la siguiente».
        return p.drop(i + 1).firstOrNull { val m = split(it.title).second; (num == null || m == null || m > num) && Library.chapters(it.key).isNotEmpty() }
    }

    fun join(keys: Collection<String>, name: String) = keys.forEach { k -> Library.update(k) { it.copy(group = name.trim().trimStart('-').ifBlank { "Grupo" }) } }
    fun separate(keys: Collection<String>) = keys.forEach { k -> Library.update(k) { it.copy(group = "-") } }
}
