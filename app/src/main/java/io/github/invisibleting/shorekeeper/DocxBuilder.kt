package io.github.invisibleting.shorekeeper

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Genera un .docx mínimo (portada con imagen, sinopsis, índice y un capítulo por página) sin librerías externas. */
object DocxBuilder {
    private fun clean(s: String): String =
        stripInvalidXml(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun link(text: String, anchor: String) =
        "<w:p><w:hyperlink w:anchor=\"$anchor\" w:history=\"1\"><w:r><w:rPr><w:color w:val=\"0563C1\"/><w:u w:val=\"single\"/></w:rPr>" +
            "<w:t xml:space=\"preserve\">${clean(text)}</w:t></w:r></w:hyperlink></w:p>"

    private fun heading(text: String, id: Int, name: String) =
        "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/><w:pageBreakBefore/></w:pPr><w:bookmarkStart w:id=\"$id\" w:name=\"$name\"/>" +
            "<w:r><w:t xml:space=\"preserve\">${clean(text)}</w:t></w:r><w:bookmarkEnd w:id=\"$id\"/></w:p>"

    private fun p(text: String, style: String? = null, pageBreak: Boolean = false): String {
        val ppr = if (style != null || pageBreak) buildString {
            append("<w:pPr>")
            if (style != null) append("<w:pStyle w:val=\"$style\"/>")
            if (pageBreak) append("<w:pageBreakBefore/>")
            append("</w:pPr>")
        } else ""
        return "<w:p>$ppr<w:r><w:t xml:space=\"preserve\">${clean(text)}</w:t></w:r></w:p>"
    }

    private const val EMU_PER_INCH = 914400L

    /** Párrafo centrado con la imagen incrustada (tamaño máx. 3.9" x 6"). */
    private fun coverParagraph(c: CoverImage): String {
        val maxW = (3.9 * EMU_PER_INCH); val maxH = (6.0 * EMU_PER_INCH)
        val scale = minOf(maxW / c.width, maxH / c.height)
        val cx = (c.width * scale).toLong(); val cy = (c.height * scale).toLong()
        return "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"240\"/><w:jc w:val=\"center\"/></w:pPr><w:r><w:drawing>" +
            "<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/>" +
            "<wp:docPr id=\"1\" name=\"Portada\"/>" +
            "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">" +
            "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:nvPicPr><pic:cNvPr id=\"0\" name=\"cover.jpg\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdCover\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
    }

    fun build(
        out: OutputStream, title: String, author: String, synopsis: String,
        cover: CoverImage?, chapters: List<Chapter>,
        sourceUrl: String = "",
    ) {
        val zip = ZipOutputStream(out)
        fun add(name: String, text: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(text.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val hdr = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val ns = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
            "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""

        add("[Content_Types].xml", """$hdr
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="jpg" ContentType="image/jpeg"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>""")

        add("_rels/.rels", """$hdr
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>""")

        add("word/_rels/document.xml.rels", """$hdr
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
${if (cover != null) "<Relationship Id=\"rIdCover\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/cover.jpg\"/>" else ""}
</Relationships>""")
        if (cover != null) {
            zip.putNextEntry(ZipEntry("word/media/cover.jpg"))
            zip.write(cover.jpeg)
            zip.closeEntry()
        }

        add("word/styles.xml", """$hdr
<w:styles $ns>
<w:docDefaults>
<w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:eastAsia="Calibri" w:cs="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault>
<w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault>
</w:docDefaults>
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>
<w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:qFormat/>
<w:pPr><w:spacing w:before="2400" w:after="240"/><w:jc w:val="center"/></w:pPr><w:rPr><w:b/><w:sz w:val="56"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>
<w:pPr><w:keepNext/><w:spacing w:before="240" w:after="240"/><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/><w:sz w:val="36"/></w:rPr></w:style>
</w:styles>""")

        val credit = "<w:p><w:pPr><w:framePr w:w=\"7000\" w:hSpace=\"0\" w:wrap=\"around\" w:vAnchor=\"page\" w:hAnchor=\"page\" w:x=\"2453\" w:y=\"15200\"/><w:spacing w:before=\"0\" w:after=\"0\"/><w:jc w:val=\"center\"/></w:pPr>" +
            "<w:r><w:rPr><w:i/><w:sz w:val=\"24\"/></w:rPr><w:t xml:space=\"preserve\">Creado con Shorekeeper</w:t></w:r></w:p>"
        val body = StringBuilder()
        // Página 1: portada + título + autor
        if (cover != null) {
            body.append(coverParagraph(cover))
            body.append("<w:p><w:pPr><w:pStyle w:val=\"Title\"/><w:spacing w:before=\"120\" w:after=\"120\"/></w:pPr>" +
                "<w:r><w:t xml:space=\"preserve\">${clean(title)}</w:t></w:r></w:p>")
        } else {
            body.append(p(title, "Title"))
        }
        body.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:sz w:val=\"28\"/></w:rPr>" +
            "<w:t xml:space=\"preserve\">${clean(author)}</w:t></w:r></w:p>")
        if (sourceUrl.isNotBlank()) body.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:color w:val=\"2D4D9B\"/><w:sz w:val=\"18\"/></w:rPr>" +
            "<w:t xml:space=\"preserve\">${clean(sourceUrl)}</w:t></w:r></w:p>")
        body.append(credit)
        // Página 2: sinopsis
        val synLines = synopsis.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (synLines.isNotEmpty()) {
            body.append(p("Sinopsis", "Heading1", pageBreak = true))
            synLines.forEach { body.append(p(it)) }
        }
        // Índice y capítulos
        body.append(p("Índice", "Heading1", pageBreak = true))
        chapters.forEachIndexed { i, c -> body.append(link(c.title, "cap${i + 1}")) }
        chapters.forEachIndexed { i, c ->
            body.append(heading(c.title, i + 1, "cap${i + 1}"))
            c.paragraphs.forEach { body.append(p(it)) }
        }
        body.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" " +
            "w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>")

        add("word/document.xml", "$hdr\n<w:document $ns><w:body>$body</w:body></w:document>")
        zip.finish()
        zip.flush()
    }
}
