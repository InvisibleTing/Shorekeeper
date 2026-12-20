package io.github.invisibleting.shorekeeper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.io.ByteArrayOutputStream

/** Portada ya normalizada a JPEG (los tres formatos de salida la aceptan sin problemas). */
class CoverImage(val jpeg: ByteArray, val width: Int, val height: Int)

object Covers {
    private const val MAX_SIDE = 1600

    /**
     * Convierte cualquier imagen (png, webp, jpg…) a JPEG sobre fondo blanco y la reduce
     * si es enorme. Devuelve null si los bytes no son una imagen válida.
     */
    fun normalize(raw: ByteArray?): CoverImage? {
        if (raw == null || raw.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val src = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return null

            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(src.width, src.height))
            val w = maxOf(1, Math.round(src.width * scale))
            val h = maxOf(1, Math.round(src.height * scale))

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(src, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            src.recycle()

            val bos = ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.JPEG, 90, bos)
            out.recycle()
            CoverImage(bos.toByteArray(), w, h)
        } catch (e: Throwable) {
            null
        }
    }
}

/** Quita los caracteres que son ilegales en XML 1.0 (rompen DOCX/EPUB al abrirlos). */
fun stripInvalidXml(s: String): String {
    val sb = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c == '\t' || c == '\n' || c == '\r' -> sb.append(c)
            c.code in 0x20..0xD7FF -> sb.append(c)
            c.code in 0xE000..0xFFFD -> sb.append(c)
            Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> {
                sb.append(c).append(s[i + 1]); i++
            }
        }
        i++
    }
    return sb.toString()
}
