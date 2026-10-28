package app.sendu.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.text.TextPaint

/** The 1080×1080 preview image sent with the link: up to 6 thumbnails, the memory name and the count. */
object Collage {
    const val SIZE = 1080
    private const val MAX_TILES = 6
    private const val GAP = 6f
    private const val BAND = 200f

    fun render(name: String, countLabel: String, thumbs: List<Bitmap>): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)

        val tiles = thumbs.take(MAX_TILES)
        val area = RectF(0f, 0f, SIZE.toFloat(), SIZE - BAND)
        if (tiles.isEmpty()) {
            c.drawRect(area, Paint().apply { color = Color.rgb(0xEE, 0xEE, 0xEE) })
        } else {
            // 1–2 tiles: one row. 3–6: two rows, the bottom row gets the extra tile.
            val rows = if (tiles.size <= 2) listOf(tiles.size) else listOf(tiles.size / 2, tiles.size - tiles.size / 2)
            val rowH = (area.height() - GAP * (rows.size - 1)) / rows.size
            var i = 0
            rows.forEachIndexed { r, cols ->
                val cellW = (area.width() - GAP * (cols - 1)) / cols
                for (col in 0 until cols) {
                    val left = col * (cellW + GAP)
                    val top = r * (rowH + GAP)
                    drawCenterCrop(c, tiles[i++], RectF(left, top, left + cellW, top + rowH))
                }
            }
        }

        val pad = 56f
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0x11, 0x11, 0x11); textSize = 64f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0x6B, 0x6B, 0x6B); textSize = 40f }
        val fitted = TextUtils.ellipsize(name, title, SIZE - 2 * pad, TextUtils.TruncateAt.END).toString()
        c.drawText(fitted, pad, SIZE - BAND + 92f, title)
        c.drawText(countLabel, pad, SIZE - BAND + 152f, sub)
        return out
    }

    private fun drawCenterCrop(c: Canvas, b: Bitmap, dst: RectF) {
        val dstRatio = dst.width() / dst.height()
        val srcRatio = b.width.toFloat() / b.height
        val src = if (srcRatio > dstRatio) {
            val w = (b.height * dstRatio).toInt()
            Rect((b.width - w) / 2, 0, (b.width + w) / 2, b.height)
        } else {
            val h = (b.width / dstRatio).toInt()
            Rect(0, (b.height - h) / 2, b.width, (b.height + h) / 2)
        }
        c.drawBitmap(b, src, dst, Paint(Paint.FILTER_BITMAP_FLAG))
    }
}
