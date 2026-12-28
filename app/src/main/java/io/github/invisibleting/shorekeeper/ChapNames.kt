package io.github.invisibleting.shorekeeper

/** «Capítulo Tres», «Capítulo siete» y «Capítulo XVII» pasan a «Capítulo 3», «Capítulo 7» y «Capítulo 17». */
object ChapNames {
    // El número debe terminar el título o ir seguido de un signo: «Capítulo dos mundos» no se toca.
    private val HEAD = Regex("^(\\s*)(cap[ií]tulo|chapter)\\s+(\\p{L}[\\p{L}\\s-]{0,60}?)\\s*(?=$|[:.,;–—|(\\[]|\\s-\\s)", RegexOption.IGNORE_CASE)
    private val ES = mapOf("cero" to 0, "un" to 1, "uno" to 1, "una" to 1, "primero" to 1, "primer" to 1, "dos" to 2, "segundo" to 2, "tres" to 3, "tercero" to 3, "tercer" to 3, "cuatro" to 4, "cuarto" to 4,
        "cinco" to 5, "quinto" to 5, "seis" to 6, "sexto" to 6, "siete" to 7, "septimo" to 7, "ocho" to 8, "octavo" to 8, "nueve" to 9, "noveno" to 9, "diez" to 10, "decimo" to 10, "once" to 11, "doce" to 12,
        "trece" to 13, "catorce" to 14, "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18, "diecinueve" to 19, "veinte" to 20, "veintiun" to 21, "veintiuno" to 21, "veintiuna" to 21,
        "veintidos" to 22, "veintitres" to 23, "veinticuatro" to 24, "veinticinco" to 25, "veintiseis" to 26, "veintisiete" to 27, "veintiocho" to 28, "veintinueve" to 29, "treinta" to 30, "cuarenta" to 40,
        "cincuenta" to 50, "sesenta" to 60, "setenta" to 70, "ochenta" to 80, "noventa" to 90, "cien" to 100, "ciento" to 100, "doscientos" to 200, "trescientos" to 300, "cuatrocientos" to 400,
        "quinientos" to 500, "seiscientos" to 600, "setecientos" to 700, "ochocientos" to 800, "novecientos" to 900)
    private val EN = mapOf("zero" to 0, "one" to 1, "first" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val ROMAN = Regex("M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})")

    private fun roman(s: String): Int? {
        if (s.isEmpty() || !ROMAN.matches(s)) return null
        val v = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        var t = 0
        for (i in s.indices) { val a = v.getValue(s[i]); if (i + 1 < s.length && a < v.getValue(s[i + 1])) t -= a else t += a }
        return t
    }

    private fun words(s: String): Int? {
        val w = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").split(Regex("[\\s-]+")).filter { it.isNotEmpty() }
        if (w.isEmpty()) return null
        var total = 0; var part = 0; var last = Int.MAX_VALUE; var any = false
        for ((i, x) in w.withIndex()) {
            when {
                (x == "y" || x == "and") && any && i < w.lastIndex -> continue
                x == "mil" || x == "thousand" -> { total += (if (part == 0) 1 else part) * 1000; part = 0; last = Int.MAX_VALUE }
                x == "hundred" -> { if (part !in 1..9) return null; part *= 100; last = 100 }
                else -> {
                    val v = ES[x] ?: EN[x] ?: return null
                    // Cada número va de mayor a menor («ciento veinte y tres»); «dos tres» no es un número.
                    if (any && last != Int.MAX_VALUE && (v >= last || (last < 20 || last % 10 != 0))) return null
                    part += v; last = v
                }
            }
            any = true
        }
        return total + part
    }

    fun fix(name: String): String {
        val m = HEAD.find(name) ?: return name
        val num = m.groupValues[3].trim()
        val v = roman(num) ?: words(num) ?: return name
        val rest = name.substring(m.range.last + 1)
        return (m.groupValues[1] + m.groupValues[2] + " " + v + (if (rest.trim().all { it in ":.,;–—-|" }) "" else rest))
    }
}
