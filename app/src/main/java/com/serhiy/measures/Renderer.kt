package com.serhiy.measures

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** Draws measurement lines. [s] = imageWidth / 1000 so the look is the same at any resolution. */
object Renderer {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val halo = Paint(txt).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeJoin = Paint.Join.ROUND }

    fun draw(c: Canvas, lines: List<MLine>, s: Float) {
        for (l in lines) {
            val dx = l.x2 - l.x1
            val dy = l.y2 - l.y1
            val len = hypot(dx, dy)
            if (len < 1f) continue
            val ux = dx / len
            val uy = dy / len
            val h = minOf(16f * s * (0.6f + 0.4f * l.thickness), len / 3f)
            stroke.color = l.color; stroke.strokeWidth = 3f * s * l.thickness
            c.drawLine(l.x1, l.y1, l.x2, l.y2, stroke)
            fill.color = l.color
            head(c, l.x2, l.y2, ux, uy, h)
            head(c, l.x1, l.y1, -ux, -uy, h)

            val size = 22f * s * l.textScale
            txt.textSize = size; txt.color = l.color
            halo.textSize = size; halo.strokeWidth = size * 0.22f
            var ang = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
            if (ang > 90f || ang < -90f) ang += 180f   // keep text upright
            c.save()
            c.translate((l.x1 + l.x2) / 2, (l.y1 + l.y2) / 2)
            c.rotate(ang)
            val y = -4f * s - size * 0.1f
            c.drawText(l.label, 0f, y, halo)
            c.drawText(l.label, 0f, y, txt)
            c.restore()
        }
    }

    private fun head(c: Canvas, x: Float, y: Float, ux: Float, uy: Float, h: Float) {
        val p = Path()
        p.moveTo(x, y)
        p.lineTo(x - ux * h + uy * h * 0.4f, y - uy * h - ux * h * 0.4f)
        p.lineTo(x - ux * h - uy * h * 0.4f, y - uy * h + ux * h * 0.4f)
        p.close()
        c.drawPath(p, fill)
    }
}

object Exporter {
    /** Full-resolution photo with all lines burned in. */
    fun render(p: Photo): Bitmap {
        val b = BitmapFactory.decodeFile(Store.file(p).path, BitmapFactory.Options().apply { inMutable = true })
        Renderer.draw(Canvas(b), p.lines, b.width / 1000f)
        return b
    }


    /** Photo with lines burned in, downscaled so its longer side is roughly [maxSide]..2*[maxSide] px. */
    fun renderScaled(p: Photo, maxSide: Int): Bitmap {
        val f = Store.file(p).path
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
        val b = BitmapFactory.decodeFile(f, BitmapFactory.Options().apply { inSampleSize = s; inMutable = true })
            ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.scale(1f / s, 1f / s)
        Renderer.draw(cv, p.lines.toList(), o.outWidth / 1000f)
        return b
    }

    /**
     * One A4 PDF for a whole group: [perPage] photos (2, 3 or 4) per page, each with its name as a caption.
     * 2 and 3 = one column (wide photos), 4 = 2x2 grid.
     */
    fun groupPdf(c: Context, name: String, photos: List<Photo>, perPage: Int): File {
        val pw = 595; val ph = 842
        val margin = 36f; val gap = 14f; val capH = 24f
        val cols = if (perPage >= 4) 2 else 1
        val rows = if (perPage >= 4) 2 else perPage
        val cw = (pw - 2 * margin - gap * (cols - 1)) / cols
        val ch = (ph - 2 * margin - gap * (rows - 1)) / rows
        val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = Color.BLACK; textAlign = Paint.Align.CENTER }
        val doc = PdfDocument()
        photos.chunked(perPage).forEachIndexed { pi, chunk ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, pi + 1).create())
            chunk.forEachIndexed { i, p ->
                val x = margin + (i % cols) * (cw + gap)
                val y = margin + (i / cols) * (ch + gap)
                val bmp = renderScaled(p, 1600)
                val availH = ch - capH
                val sc = min(cw / bmp.width, availH / bmp.height)
                val w = bmp.width * sc; val h = bmp.height * sc
                val left = x + (cw - w) / 2; val top = y + (availH - h) / 2
                page.canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), bmpPaint)
                bmp.recycle()
                val cap = TextUtils.ellipsize(p.title, tp, cw, TextUtils.TruncateAt.END).toString()
                page.canvas.drawText(cap, x + cw / 2, top + h + 16f, tp)
            }
            doc.finishPage(page)
        }
        val f = File(c.cacheDir, "${safe(name)}.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    private fun safe(n: String) = n.replace(Regex("[^\\p{L}\\p{N}._-]"), "_")

    fun saveToGallery(c: Context, bmp: Bitmap, name: String): Boolean {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${safe(name)}_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Photo measures")
        }
        val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        c.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return true
    }

    fun shareImage(c: Context, bmp: Bitmap, name: String) {
        val f = File(c.cacheDir, "${safe(name)}.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        send(c, f, "image/jpeg")
    }

    fun sharePdf(c: Context, bmp: Bitmap, name: String) {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(bmp.width, bmp.height, 1).create())
        page.canvas.drawBitmap(bmp, 0f, 0f, null)
        doc.finishPage(page)
        val f = File(c.cacheDir, "${safe(name)}.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        send(c, f, "application/pdf")
    }

    fun send(c: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.fileprovider", f)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        c.startActivity(Intent.createChooser(i, null))
    }
}
