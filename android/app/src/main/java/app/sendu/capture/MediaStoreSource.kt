package app.sendu.capture

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns

/** Reads recent rows from MediaStore. Never writes to the user's media. */
class MediaStoreSource(private val resolver: ContentResolver) {

    val imagesUri: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val videosUri: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    fun uriFor(row: MediaRow): Uri = ContentUris.withAppendedId(if (row.isVideo) videosUri else imagesUri, row.id)

    /** Rows added since [sinceSec], or null if MediaStore couldn't be read (never confuse that with "nothing there"). */
    fun recent(sinceSec: Long): List<MediaRow>? {
        val images = query(imagesUri, false, sinceSec) ?: return null
        val videos = query(videosUri, true, sinceSec) ?: return null
        return images + videos
    }

    private fun query(uri: Uri, isVideo: Boolean, sinceSec: Long): List<MediaRow>? {
        val cols = buildList {
            add(MediaColumns._ID); add(MediaColumns.RELATIVE_PATH); add(MediaColumns.MIME_TYPE); add(MediaColumns.SIZE)
            add(MediaColumns.DATE_ADDED); add(MediaColumns.DATE_TAKEN); add(MediaColumns.IS_PENDING)
            add(MediaColumns.OWNER_PACKAGE_NAME); add(MediaColumns.WIDTH); add(MediaColumns.HEIGHT)
            add(MediaColumns.ORIENTATION); add(MediaColumns.DURATION)
            if (Build.VERSION.SDK_INT >= 30) add(MediaColumns.IS_TRASHED)
        }.toTypedArray()
        val out = mutableListOf<MediaRow>()
        val cursor = resolver.query(
            uri, cols, "${MediaColumns.DATE_ADDED} >= ?",
            arrayOf((sinceSec - MediaFilter.START_TOLERANCE_SEC).toString()), "${MediaColumns.DATE_ADDED} ASC",
        ) ?: return null
        cursor.use { c ->
            fun idx(name: String) = c.getColumnIndex(name)
            val iId = idx(MediaColumns._ID); val iPath = idx(MediaColumns.RELATIVE_PATH); val iMime = idx(MediaColumns.MIME_TYPE)
            val iSize = idx(MediaColumns.SIZE); val iAdded = idx(MediaColumns.DATE_ADDED); val iTaken = idx(MediaColumns.DATE_TAKEN)
            val iPending = idx(MediaColumns.IS_PENDING); val iOwner = idx(MediaColumns.OWNER_PACKAGE_NAME)
            val iW = idx(MediaColumns.WIDTH); val iH = idx(MediaColumns.HEIGHT); val iOr = idx(MediaColumns.ORIENTATION)
            val iDur = idx(MediaColumns.DURATION); val iTrash = idx(MediaColumns.IS_TRASHED)
            while (c.moveToNext()) {
                out += MediaRow(
                    id = c.getLong(iId),
                    isVideo = isVideo,
                    relativePath = c.getString(iPath),
                    mime = c.getString(iMime),
                    sizeBytes = c.getLong(iSize),
                    dateAddedSec = c.getLong(iAdded),
                    dateTakenMs = if (c.isNull(iTaken)) null else c.getLong(iTaken),
                    isPending = c.getInt(iPending) != 0,
                    isTrashed = iTrash >= 0 && c.getInt(iTrash) != 0,
                    ownerPackage = c.getString(iOwner),
                    durationMs = if (iDur < 0 || c.isNull(iDur)) null else c.getLong(iDur),
                    width = c.getInt(iW),
                    height = c.getInt(iH),
                    orientation = if (iOr < 0) 0 else c.getInt(iOr),
                )
            }
        }
        return out
    }
}
