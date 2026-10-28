package app.sendu.capture

/** One MediaStore row, reduced to what the filter needs. Pure data so the filter is unit-testable. */
data class MediaRow(
    val id: Long,
    val isVideo: Boolean,
    val relativePath: String?,
    val mime: String?,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val dateTakenMs: Long?,
    val isPending: Boolean,
    val isTrashed: Boolean,
    val ownerPackage: String?,
    val durationMs: Long?,
    val width: Int,
    val height: Int,
    val orientation: Int,
)

sealed interface Decision {
    data object Accept : Decision
    data class Ignore(val reason: String) : Decision
    /** Looks like a camera capture but can't be added; the user is told why. */
    data class Skip(val userMessage: String) : Decision
}

/**
 * Decides whether a new MediaStore row is a camera capture that belongs in the live memory.
 * When in doubt it ignores: sharing the wrong photo is the worst possible bug.
 */
object MediaFilter {
    const val START_TOLERANCE_SEC = 2L
    /** Floor for files with no recorded owner, where size is our main evidence of a real camera photo. */
    const val MIN_PHOTO_BYTES = 300L * 1024
    /** Floor for files a camera app saved itself (any real capture; excludes stray tiny artefacts). */
    const val MIN_CAMERA_OWNED_BYTES = 20L * 1024
    const val MAX_VIDEO_MS = 60_000L
    private const val VIDEO_GRACE_MS = 999L // a "60 s" clip is often stored as 60.4 s

    /** First folder under DCIM that camera apps write to, lowercased (Samsung, Pixel, Xiaomi, OnePlus, Oppo, older OEMs). */
    private val CAMERA_DIRS = setOf("camera", "100andro", "100media", "100_cfv5")

    fun decide(row: MediaRow, sessionStartSec: Long, cameraPackages: Set<String>, known: Set<Long>): Decision {
        if (row.id in known) return Decision.Ignore("already seen")
        if (row.isPending) return Decision.Ignore("still being written")
        if (row.isTrashed) return Decision.Ignore("trashed")
        if (row.dateAddedSec < sessionStartSec - START_TOLERANCE_SEC) return Decision.Ignore("taken before the memory started")

        val mime = row.mime.orEmpty()
        if (row.isVideo != mime.startsWith("video/") || !(mime.startsWith("image/") || mime.startsWith("video/"))) {
            return Decision.Ignore("unexpected type $mime")
        }
        if (isScreenCapture(row.relativePath)) return Decision.Ignore("screen capture")
        // Who saved the file is the strongest signal. A camera app's own capture is accepted wherever that
        // camera puts it (some write to Pictures/). Any other app is never accepted, even inside DCIM/Camera,
        // so a gallery editor or messenger can't slip a photo in. With no recorded owner (media scan),
        // fall back to the camera folder plus a size typical of a real photo.
        val minPhotoBytes = when (row.ownerPackage) {
            null -> {
                if (!isCameraFolder(row.relativePath)) return Decision.Ignore("not a camera folder: ${row.relativePath}")
                MIN_PHOTO_BYTES
            }
            in cameraPackages -> MIN_CAMERA_OWNED_BYTES
            else -> return Decision.Ignore("written by ${row.ownerPackage}")
        }

        if (!row.isVideo && row.sizeBytes < minPhotoBytes) return Decision.Ignore("too small to be a camera photo")
        if (row.isVideo) {
            val d = row.durationMs ?: return Decision.Ignore("video without duration")
            if (d > MAX_VIDEO_MS + VIDEO_GRACE_MS) return Decision.Skip("A video over 60 seconds wasn't added")
            if (row.sizeBytes <= 0) return Decision.Ignore("empty video")
        }
        return Decision.Accept
    }

    private fun isScreenCapture(relativePath: String?): Boolean {
        val p = relativePath.orEmpty().lowercase()
        return "screenshot" in p || "screenrecord" in p || "screen recording" in p
    }

    fun isCameraFolder(relativePath: String?): Boolean {
        val parts = relativePath.orEmpty().trim('/').lowercase().split('/')
        return parts.size >= 2 && parts[0] == "dcim" && parts[1] in CAMERA_DIRS
    }
}
