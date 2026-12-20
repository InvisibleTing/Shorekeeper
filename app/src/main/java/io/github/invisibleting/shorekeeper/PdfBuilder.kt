package io.github.invisibleting.shorekeeper

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

/** Genera un PDF (A4) con las APIs de Android, sin librerías externas. */
object PdfBuilder {
    private const val W = 595
    private const val H = 842
    private const val M = 56

    fun build(
        out: OutputStream, title: String, author: String, synopsis: String,
        cover: CoverImage?, chapters: List<Chapter>,
        sourceUrl: String = "",
    ) {
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f
        val width = W - 2 * M

        val body = TextPaint().apply { isAntiAlias = true; textSize = 11f; color = Color.BLACK }
        val h1 = TextPaint(body).apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
        val big = TextPaint(body).apply { textSize = 28f; typeface = Typeface.DEFAULT_BOLD }
        val mid = TextPaint(body).apply { textSize = 22f; typeface = Typeface.DEFAULT_BOLD }
        val sub = TextPaint(body).apply { textSize = 14f }
        val credit = TextPaint(body).apply { textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC) }

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            canvas = page!!.canvas
            y = M.toFloat()
        }

        fun write(text: String, paint: TextPaint, after: Float, center: Boolean = false) {
            if (text.isBlank()) return
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setLineSpacing(0f, 1.25f).build()
            for (i in 0 until layout.lineCount) {
                val top = layout.getLineTop(i)
                val bottom = layout.getLineBottom(i)
                if (page == null || y + (bottom - top) > H - M) newPage()
                val base = y + (layout.getLineBaseline(i) - top)
                val x = if (center) M + (width - layout.getLineWidth(i)) / 2f else M.toFloat()
                canvas!!.drawText(text, layout.getLineStart(i), layout.getLineEnd(i), x, base, paint)
                y += (bottom - top)
            }
            y += after
        }

        // Página 1: portada + título + autor
        newPage()
        val bmp = cover?.let { BitmapFactory.decodeByteArray(it.jpeg, 0, it.jpeg.size) }
        if (bmp != null) {
            val maxW = 300f; val maxH = 430f
            val scale = minOf(maxW / bmp.width, maxH / bmp.height)
            val w = bmp.width * scale; val h = bmp.height * scale
            val left = (W - w) / 2f
            canvas!!.drawBitmap(bmp, null, RectF(left, y, left + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
            y += h + 24f
            bmp.recycle()
        } else {
            y += 200f
        }
        write(title, if (bmp != null) mid else big, 12f, center = true)
        write(author, sub, 0f, center = true)
        if (sourceUrl.isNotBlank()) write(sourceUrl, TextPaint(sub).apply { textSize = 9f; color = Color.rgb(45, 77, 155) }, 0f, center = true)
        // Crédito centrado, abajo en la portada (≈91 % de la altura de la página)
        y = maxOf(y + 20f, H * 0.91f - 14f)
        write("Creado con Shorekeeper", credit, 0f, center = true)

        // Página 2: sinopsis
        val synLines = synopsis.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (synLines.isNotEmpty()) {
            newPage()
            write("Sinopsis", h1, 12f)
            synLines.forEach { write(it, body, 6f) }
        }

        newPage()
        write("Índice", h1, 12f)
        // (página del índice, y arriba, y abajo) de cada entrada, para convertirlas en enlaces
        val entries = ArrayList<Triple<Int, Float, Float>>()
        chapters.forEach {
            if (y + 40f > H - M) newPage()
            val y0 = y
            write(it.title, body, 0f)
            entries += Triple(pageNo - 1, y0, y)
            y += 4f
        }

        val starts = ArrayList<Int>()
        chapters.forEach { c ->
            newPage()
            starts += pageNo - 1
            write(c.title, h1, 14f)
            c.paragraphs.forEach { write(it, body, 6f) }
        }

        page?.let { doc.finishPage(it) }
        val buf = java.io.ByteArrayOutputStream()
        doc.writeTo(buf)
        doc.close()
        val links = entries.mapIndexed { i, e ->
            PdfLinks.Link(e.first, M.toFloat(), H - e.third, (W - M).toFloat(), H - e.second, starts[i], (H - M + 14).toFloat())
        }
        out.write(PdfLinks.apply(buf.toByteArray(), links))
    }
}
