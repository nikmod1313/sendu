package app.sendu.capture

import android.content.ContentResolver
import android.graphics.Bitmap
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import app.sendu.crypto.Ad
import app.sendu.crypto.SenduCrypto
import app.sendu.data.ItemEntity
import app.sendu.data.ItemState
import app.sendu.data.MemoryEntity
import app.sendu.data.SenduDao
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Turns one accepted MediaStore row into an encrypted buffered item:
 * copy → strip identifying EXIF → thumbnail → encrypt both → record in Room → delete plaintext.
 *
 * GPS is already gone: Sendu does not hold ACCESS_MEDIA_LOCATION, so Android redacts location
 * from every photo and video stream we open (MediaProvider does this for both JPEG EXIF and MP4).
 */
class ItemProcessor(
    private val resolver: ContentResolver,
    private val source: MediaStoreSource,
    private val dao: SenduDao,
    private val crypto: SenduCrypto,
    private val files: BufferFiles,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Returns true if a new item was buffered. */
    suspend fun process(memory: MemoryEntity, key: ByteArray, row: MediaRow, sendAfterMs: Long): Boolean {
        val itemId = UUID.randomUUID().toString()
        val added = now()
        val (w, h) = if (row.orientation == 90 || row.orientation == 270) row.height to row.width else row.width to row.height
        val inserted = dao.insertItem(
            ItemEntity(
                id = itemId, memoryId = memory.id, mediaStoreId = row.id,
                kind = if (row.isVideo) "video" else "photo", mime = row.mime.orEmpty(),
                takenAtMs = row.dateTakenMs ?: (row.dateAddedSec * 1000), width = w, height = h,
                durationMs = row.durationMs, state = ItemState.PROCESSING, addedAtMs = added, sendAfterMs = sendAfterMs,
            ),
        )
        if (inserted == -1L) return false // already known: dedupe by MediaStore _ID

        val uri = source.uriFor(row)
        val plain = files.tempFor(itemId)
        try {
            resolver.openInputStream(uri)!!.use { input -> plain.outputStream().use { input.copyTo(it) } }
            if (row.mime == "image/jpeg") stripIdentifyingExif(plain)

            val thumbJpeg = thumbnail(uri)
            val origOut = files.original(memory.id, itemId)
            plain.inputStream().use { input -> origOut.outputStream().use { crypto.encrypt(input, it, key, Ad.original(itemId)) } }
            val thumbOut = files.thumb(memory.id, itemId)
            thumbOut.outputStream().use { crypto.encrypt(ByteArrayInputStream(thumbJpeg), it, key, Ad.thumb(itemId)) }

            dao.markBuffered(itemId, plain.length(), origOut.length(), thumbOut.length())
            return true
        } catch (e: Exception) {
            // Forget the row so the next scan can retry it cleanly.
            files.deleteItem(memory.id, itemId)
            dao.deleteItem(itemId)
            throw e
        } finally {
            plain.delete()
        }
    }

    private fun thumbnail(uri: android.net.Uri): ByteArray {
        val bmp = resolver.loadThumbnail(uri, Size(THUMB_EDGE, THUMB_EDGE), null)
        val scaled = scaleDown(bmp, THUMB_EDGE)
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    private fun scaleDown(bmp: Bitmap, edge: Int): Bitmap {
        val long = maxOf(bmp.width, bmp.height)
        if (long <= edge) return bmp
        val f = edge.toFloat() / long
        return Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
    }

    companion object {
        const val THUMB_EDGE = 480

        /** Device- and person-identifying tags. Orientation and capture time are kept so the photo still displays correctly. */
        private val IDENTIFYING_TAGS = listOf(
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_LENS_SERIAL_NUMBER, ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_CAMERA_OWNER_NAME, ExifInterface.TAG_IMAGE_UNIQUE_ID,
            ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_MAKER_NOTE, ExifInterface.TAG_IMAGE_DESCRIPTION,
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_AREA_INFORMATION,
        )

        /** Rewrites only the EXIF segment; image data is never re-encoded. */
        fun stripIdentifyingExif(file: File) {
            val exif = ExifInterface(file)
            for (t in IDENTIFYING_TAGS) exif.setAttribute(t, null)
            exif.saveAttributes()
        }
    }
}
