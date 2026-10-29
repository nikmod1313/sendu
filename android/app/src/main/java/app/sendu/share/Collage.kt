package app.sendu.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import app.sendu.R

/**
 * The 1080×1080 card sent with the link, in the app's plate style: cream paper, up to 6 photos laid down
 * as hand-placed prints (the first pinned), and a slate watercolour band with the condensed title.
 */
object Collage {
    const val SIZE = 1080
    private const val MAX_TILES = 6
    private const val BAND = 250f

    fun render(context: Context, name: String, countLabel: String, thumbs: List<Bitmap>): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val res = context.resources
        cover(c, BitmapFactory.decodeResource(res, R.drawable.paper), RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()))

        val tiles = thumbs.take(MAX_TILES)
        val area = RectF(60f, 60f, SIZE - 60f, SIZE - BAND - 40f)
        if (tiles.isNotEmpty()) {
            val rows = if (tiles.size <= 2) listOf(tiles.size) else listOf(tiles.size / 2, tiles.size - tiles.size / 2)
            val gap = 28f
            val rowH = (area.height() - gap * (rows.size - 1)) / rows.size
            var i = 0
            rows.forEachIndexed { r, cols ->
                val cellW = (area.width() - gap * (cols - 1)) / cols
                for (col in 0 until cols) {
                    val left = area.left + col * (cellW + gap)
                    val top = area.top + r * (rowH + gap)
                    print(c, tiles[i], RectF(left, top, left + cellW, top + rowH), tilt = ((i * 37) % 7 - 3).toFloat(), pinned = i == 0)
                    i++
                }
            }
        }

        // Slate watercolour band with the title, like the moodboard's blue slides
        val band = RectF(0f, SIZE - BAND, SIZE.toFloat(), SIZE.toFloat())
        cover(c, BitmapFactory.decodeResource(res, R.drawable.wash), band)
        val cream = Color.rgb(0xF3, 0xEC, 0xDC)
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cream; textSize = 118f; typeface = ResourcesCompat.getFont(context, R.font.big_shoulders)
        }
        val script = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cream; textSize = 50f; typeface = ResourcesCompat.getFont(context, R.font.marck_script)
        }
        val pad = 60f
        c.drawText(TextUtils.ellipsize(name.uppercase(), title, SIZE - 2 * pad, TextUtils.TruncateAt.END).toString(), pad, SIZE - BAND + 132f, title)
        c.drawText("$countLabel, in full quality", pad + 40f, SIZE - BAND + 200f, script)
        return out
    }

    private fun cover(c: Canvas, b: Bitmap, dst: RectF) {
        val dstRatio = dst.width() / dst.height()
        val srcRatio = b.width.toFloat() / b.height
        val src = if (srcRatio > dstRatio) {
            val w = (b.height * dstRatio).toInt(); Rect((b.width - w) / 2, 0, (b.width + w) / 2, b.height)
        } else {
            val h = (b.width / dstRatio).toInt(); Rect(0, (b.height - h) / 2, b.width, (b.height + h) / 2)
        }
        c.drawBitmap(b, src, dst, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    /** A print: cream border, hairline edge, slight tilt; optionally a red pin at the top. */
    private fun print(c: Canvas, b: Bitmap, cell: RectF, tilt: Float, pinned: Boolean) {
        c.save()
        c.rotate(tilt, cell.centerX(), cell.centerY())
        val frame = RectF(cell.left + 8f, cell.top + 8f, cell.right - 8f, cell.bottom - 8f)
        c.drawRect(frame, Paint().apply { color = Color.rgb(0xFB, 0xF7, 0xEE) })
        c.drawRect(frame, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.argb(60, 52, 72, 95) })
        val photo = RectF(frame.left + 14f, frame.top + 14f, frame.right - 14f, frame.bottom - 34f)
        cover(c, b, photo)
        if (pinned) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xB4, 0x43, 0x2F) }
            c.drawCircle(frame.centerX(), frame.top + 6f, 15f, p)
            c.drawCircle(frame.centerX() - 4f, frame.top + 2f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) })
        }
        c.restore()
    }
}
