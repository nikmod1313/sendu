package app.sendu.upload

import app.sendu.data.ItemEntity
import app.sendu.data.MemoryEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

/** Mirrors `Manifest` in shared/src/index.ts. Encrypted before upload; the server never sees it. */
@Serializable
data class Manifest(val version: Int, val memoryName: String, val createdAt: String, val items: List<ManifestItem>)

@Serializable
data class ManifestItem(
    val itemId: String,
    val type: String,
    val takenAt: String,
    val width: Int,
    val height: Int,
    val durationSec: Double? = null,
    val originalSize: Long,
    val mime: String,
)

object ManifestBuilder {
    private val json = Json { explicitNulls = false; encodeDefaults = true }

    fun build(memory: MemoryEntity, version: Int, items: List<ItemEntity>) = Manifest(
        version = version,
        memoryName = memory.name,
        createdAt = Instant.ofEpochMilli(memory.createdAtMs).toString(),
        items = items.sortedBy { it.takenAtMs }.map {
            ManifestItem(
                itemId = it.id, type = it.kind, takenAt = Instant.ofEpochMilli(it.takenAtMs).toString(),
                width = it.width, height = it.height, durationSec = it.durationMs?.let { ms -> ms / 1000.0 },
                originalSize = it.originalSize, mime = it.mime,
            )
        },
    )

    fun encode(m: Manifest): ByteArray = json.encodeToString(m).toByteArray()
}
