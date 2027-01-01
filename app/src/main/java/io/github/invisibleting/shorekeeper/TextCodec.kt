package io.github.invisibleting.shorekeeper

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Los TXT no dicen en qué codificación están: se averigua probando (muchos chinos y antiguos no son UTF-8). */
object TextCodec {
    private const val ZH = "的一是不了在人有我他这這来來说說到们們着著她你就道个個地大上下中里裡"
    private const val KO = "이다는을의가에고하지를은도로한그나서"
    private const val RU = "оеаинтсрвлк"

    private fun strict(b: ByteArray, cs: String): String? = try {
        Charset.forName(cs).newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    } catch (_: Exception) { null }

    /** Un trozo del principio, sin la última línea (podría quedar un carácter cortado). */
    private fun sample(b: ByteArray): ByteArray {
        if (b.size <= 40_000) return b
        var i = 40_000; while (i > 1000 && b[i - 1] != 10.toByte()) i--
        return if (i > 1000) b.copyOf(i) else b
    }

    /** Qué parte de las letras que no son inglesas son de las más usadas en ese idioma. */
    private fun score(s: String, cs: String): Float {
        var n = 0; var hit = 0
        for (c in s) { if (c.code < 128 || c.isWhitespace()) continue; n++
            if (when (cs) { "Shift_JIS" -> c in 'ぁ'..'ん' || c in 'ァ'..'ヶ'; "EUC-KR" -> c in KO; "windows-1251" -> c in RU; else -> c in ZH }) hit++ }
        if (n == 0) return 0f
        // Esas letras no pesan lo mismo en cada idioma: se compara con lo que suele salir en un texto normal.
        return hit / n.toFloat() / when (cs) { "Shift_JIS" -> 0.5f; "EUC-KR" -> 0.28f; "windows-1251" -> 0.6f; else -> 0.17f }
    }

    fun name(b: ByteArray): String {
        fun at(i: Int) = if (i < b.size) b[i].toInt() and 255 else -1
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return "UTF-8"
        if (at(0) == 0xFF && at(1) == 0xFE) return "UTF-16LE"
        if (at(0) == 0xFE && at(1) == 0xFF) return "UTF-16BE"
        if (strict(b, "UTF-8") != null) {
            // UTF-16 sin marca: uno de cada dos bytes es cero.
            val m = minOf(b.size, 4000); val z0 = (0 until m step 2).count { at(it) == 0 }; val z1 = (1 until m step 2).count { at(it) == 0 }
            if (m > 8 && z1 > m / 5) return "UTF-16LE"
            if (m > 8 && z0 > m / 5) return "UTF-16BE"
            return "UTF-8"
        }
        val s = sample(b)
        // UTF-8 con algún byte dañado: sigue siendo UTF-8.
        val u = s.toString(Charsets.UTF_8); val bad = u.count { it == '\uFFFD' }; val good = u.count { it.code > 127 && it != '\uFFFD' }
        if (good > bad * 20) return "UTF-8"
        // Pocas letras fuera del inglés: español, francés, portugués…
        if (s.count { it < 0 } < s.size * 0.15f) return "windows-1252"
        return listOf("GB18030", "Big5", "Shift_JIS", "EUC-KR", "windows-1251").mapNotNull { cs -> strict(s, cs)?.let { cs to score(it, cs) } }
            .maxByOrNull { it.second }?.takeIf { it.second > 0.25f }?.first ?: "GB18030"
    }

    fun decode(b: ByteArray): String = (try { b.toString(Charset.forName(name(b))) } catch (_: Exception) { b.toString(Charsets.UTF_8) }).removePrefix("\uFEFF")
}
