package io.github.invisibleting.shorekeeper

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Añade enlaces internos (índice → capítulo) a un PDF ya generado por Android (Skia):
 * una «actualización incremental» al final del archivo, sin tocar el contenido original.
 */
object PdfLinks {
    /** page/target: índices de página desde 0. Coordenadas PDF (origen abajo a la izquierda). */
    class Link(val page: Int, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val target: Int, val targetY: Float)

    fun apply(src: ByteArray, links: List<Link>): ByteArray {
        if (links.isEmpty()) return src
        try {
            val s = String(src, Charsets.ISO_8859_1)
            val pageRe = Regex("(\\d+) 0 obj\\n<<(/Type /Page\\n.*?)>>\\nendobj", RegexOption.DOT_MATCHES_ALL)
            val pages = pageRe.findAll(s).map { it.groupValues[1].toInt() to it.groupValues[2] }.toList()
            if (links.any { it.page !in pages.indices || it.target !in pages.indices }) return src
            val tr = s.substring(s.lastIndexOf("trailer"))
            val size = Regex("/Size (\\d+)").find(tr)?.groupValues?.get(1)?.toInt() ?: return src
            val root = Regex("/Root (\\d+) 0 R").find(tr)?.groupValues?.get(1) ?: return src
            val info = Regex("/Info (\\d+) 0 R").find(tr)?.groupValues?.get(1)
            val prev = Regex("startxref\\s+(\\d+)").findAll(s).last().groupValues[1]

            val out = ByteArrayOutputStream(); out.write(src)
            val ents = ArrayList<Pair<Int, Int>>()
            var nid = size
            fun put(id: Int, txt: String) { ents += id to out.size(); out.write(txt.toByteArray(Charsets.ISO_8859_1)) }
            fun f(v: Float) = String.format(Locale.US, "%.2f", v)

            for ((pi, ls) in links.groupBy { it.page }.toSortedMap()) {
                val ids = ArrayList<Int>()
                for (l in ls) {
                    put(nid, "$nid 0 obj\n<</Type /Annot /Subtype /Link /Rect [${f(l.x1)} ${f(l.y1)} ${f(l.x2)} ${f(l.y2)}] " +
                        "/Border [0 0 0] /Dest [${pages[l.target].first} 0 R /XYZ 0 ${f(l.targetY)} null]>>\nendobj\n")
                    ids += nid; nid++
                }
                val (pid, dict) = pages[pi]
                put(pid, "$pid 0 obj\n<</Type /Page\n/Annots [${ids.joinToString(" ") { "$it 0 R" }}]\n" +
                    dict.removePrefix("/Type /Page\n") + ">>\nendobj\n")
            }
            ents.sortBy { it.first }
            val xrefAt = out.size()
            val sb = StringBuilder("xref\n")
            var i = 0
            while (i < ents.size) {
                var j = i
                while (j + 1 < ents.size && ents[j + 1].first == ents[j].first + 1) j++
                sb.append(ents[i].first).append(' ').append(j - i + 1).append('\n')
                for (k in i..j) sb.append(String.format(Locale.US, "%010d 00000 n \n", ents[k].second))
                i = j + 1
            }
            sb.append("trailer\n<</Size $nid /Root $root 0 R")
            if (info != null) sb.append(" /Info $info 0 R")
            sb.append(" /Prev $prev>>\nstartxref\n$xrefAt\n%%EOF\n")
            out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            return out.toByteArray()
        } catch (e: Exception) {
            return src          // si algo falla, el PDF queda como estaba (sin enlaces)
        }
    }
}
