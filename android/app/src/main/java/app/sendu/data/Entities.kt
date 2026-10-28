package app.sendu.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MemoryStatus {
    const val LIVE = "live"
    const val ENDED = "ended"
}

/** buffered → uploading → ready, or removed at any point. `processing` only while being encrypted. */
object ItemState {
    const val PROCESSING = "processing"
    const val BUFFERED = "buffered"
    const val UPLOADING = "uploading"
    const val READY = "ready"
    /** Removed by the user after upload; the server copy still has to be deleted. */
    const val REMOVING = "removing"
    const val REMOVED = "removed"
}

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMs: Long,
    /** MediaStore DATE_ADDED cutoff, seconds. */
    val startedAtSec: Long,
    val status: String,
    /** Per-memory key, wrapped with the Android Keystore. */
    val wrappedKey: ByteArray,
    val serverId: String? = null,
    val endedAtMs: Long? = null,
    /** Last thing the user should know, e.g. a skipped long video. */
    val notice: String? = null,
    /** Last manifest version this device published; 0 = none yet. */
    val manifestVersion: Int = 0,
    /** Items changed since the last manifest upload. */
    val manifestDirty: Boolean = false,
    /** The server has been told the memory ended. */
    val serverEnded: Boolean = false,
)

@Entity(
    tableName = "items",
    indices = [Index(value = ["memoryId", "mediaStoreId"], unique = true), Index("memoryId", "state")],
)
data class ItemEntity(
    /** UUID v4, bound into the ciphertext's associated data. */
    @PrimaryKey val id: String,
    val memoryId: String,
    val mediaStoreId: Long,
    val kind: String,
    val mime: String,
    val takenAtMs: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long?,
    val originalSize: Long = 0,
    val cipherSize: Long = 0,
    val thumbCipherSize: Long = 0,
    val state: String,
    val addedAtMs: Long,
    val sendAfterMs: Long,
)

data class MemorySummary(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val status: String,
    val itemCount: Int,
)
