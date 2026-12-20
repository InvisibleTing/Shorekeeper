package io.github.invisibleting.shorekeeper

import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object EpubBuilder {
    private fun esc(s: String) = stripInvalidXml(s).replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;")

    /** Una página del libro (portada, sinopsis o capítulo). */
    private class Page(val id: String, val href: String, val title: String)

    fun build(
        out: OutputStream, title: String, author: String, lang: String,
        cover: CoverImage?, synopsis: String, chapters: List<Chapter>,
        sourceUrl: String = "",
    ) {
        val zip = ZipOutputStream(out)
        val id = "urn:uuid:" + UUID.randomUUID()

        // 'mimetype' debe ir primero y sin comprimir.
        val mt = "application/epub+zip".toByteArray()
        val e = ZipEntry("mimetype").apply {
            method = ZipEntry.STORED; size = mt.size.toLong(); compressedSize = size
            crc = CRC32().also { it.update(mt) }.value
        }
        zip.putNextEntry(e); zip.write(mt); zip.closeEntry()

        fun add(name: String, data: ByteArray) {
            zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
        }
        fun add(name: String, text: String) = add(name, text.toByteArray(Charsets.UTF_8))

        add("META-INF/container.xml", """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""")

        val pages = mutableListOf<Page>()
        fun xhtml(pageTitle: String, body: String) = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$lang"><head><title>${esc(pageTitle)}</title></head>
<body>
$body
</body></html>"""

        // Portada: imagen + título + autor
        val front = buildString {
            append("<div style=\"text-align:center\">\n")
            if (cover != null) {
                append("<p><img src=\"cover.jpg\" alt=\"Portada\" style=\"max-width:100%;max-height:75%\"/></p>\n")
            }
            append("<h1>${esc(title)}</h1>\n<p><b>${esc(author)}</b></p>\n")
            if (sourceUrl.isNotBlank()) append("<p style=\"font-size:0.8em;word-break:break-all\"><a href=\"${esc(sourceUrl)}\">${esc(sourceUrl)}</a></p>\n")
            append("<p style=\"margin-top:4em\"><i>Creado con Shorekeeper</i></p>\n</div>")
        }
        add("OEBPS/front.xhtml", xhtml(title, front))
        pages += Page("front", "front.xhtml", "Portada")

        // Sinopsis
        val synLines = synopsis.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (synLines.isNotEmpty()) {
            val body = "<h2>Sinopsis</h2>\n" + synLines.joinToString("\n") { "<p>${esc(it)}</p>" }
            add("OEBPS/synopsis.xhtml", xhtml("Sinopsis", body))
            pages += Page("synopsis", "synopsis.xhtml", "Sinopsis")
        }

        // Índice dentro del libro, con enlaces a cada capítulo
        val tocBody = "<h2>Índice</h2>\n<ol style=\"list-style:none;padding:0\">\n" +
            chapters.mapIndexed { i, c -> "<li><a href=\"ch${i + 1}.xhtml\">${esc(c.title)}</a></li>" }.joinToString("\n") + "\n</ol>"
        add("OEBPS/contents.xhtml", xhtml("Índice", tocBody))
        pages += Page("contents", "contents.xhtml", "Índice")

        chapters.forEachIndexed { i, c ->
            val body = "<h2>${esc(c.title)}</h2>\n" + c.paragraphs.joinToString("\n") { "<p>${esc(it)}</p>" }
            add("OEBPS/ch${i + 1}.xhtml", xhtml(c.title, body))
            pages += Page("c${i + 1}", "ch${i + 1}.xhtml", c.title)
        }

        val navItems = pages.joinToString("\n") { "<li><a href=\"${it.href}\">${esc(it.title)}</a></li>" }
        add("OEBPS/nav.xhtml", """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>Índice</title></head>
<body><nav epub:type="toc"><h1>Índice</h1><ol>
$navItems
</ol></nav></body></html>""")

        val ncxPoints = pages.mapIndexed { i, p ->
            "<navPoint id=\"n${i + 1}\" playOrder=\"${i + 1}\"><navLabel><text>${esc(p.title)}</text></navLabel>" +
                "<content src=\"${p.href}\"/></navPoint>"
        }.joinToString("\n")
        add("OEBPS/toc.ncx", """<?xml version="1.0" encoding="utf-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
<head><meta name="dtb:uid" content="$id"/></head>
<docTitle><text>${esc(title)}</text></docTitle>
<navMap>
$ncxPoints
</navMap></ncx>""")

        if (cover != null) add("OEBPS/cover.jpg", cover.jpeg)

        val manifest = buildString {
            append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
            append("<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\n")
            if (cover != null) append("<item id=\"cover\" href=\"cover.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\"/>\n")
            pages.forEach {
                append("<item id=\"${it.id}\" href=\"${it.href}\" media-type=\"application/xhtml+xml\"/>\n")
            }
        }
        val spine = pages.joinToString("\n") { "<itemref idref=\"${it.id}\"/>" }
        val date = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

        add("OEBPS/content.opf", """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="bookid">$id</dc:identifier>
<dc:title>${esc(title)}</dc:title>
<dc:creator>${esc(author)}</dc:creator>
<dc:language>$lang</dc:language>
${if (synLines.isNotEmpty()) "<dc:description>${esc(synLines.joinToString(" "))}</dc:description>" else ""}
<meta property="dcterms:modified">$date</meta>
${if (cover != null) "<meta name=\"cover\" content=\"cover\"/>" else ""}
</metadata>
<manifest>
$manifest</manifest>
<spine toc="ncx">
$spine
</spine>
</package>""")

        zip.finish()
        zip.flush()
    }
}
