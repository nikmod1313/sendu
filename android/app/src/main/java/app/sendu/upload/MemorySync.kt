package app.sendu.upload

import app.sendu.capture.BufferFiles
import app.sendu.crypto.Ad
import app.sendu.crypto.KeyWrapper
import app.sendu.crypto.SenduCrypto
import app.sendu.data.ItemEntity
import app.sendu.data.ItemState
import app.sendu.data.MemoryEntity
import app.sendu.data.MemoryStatus
import app.sendu.data.SenduDao
import app.sendu.net.BlobUploader
import app.sendu.net.CreateItemRequest
import app.sendu.net.ManifestRequest
import app.sendu.net.SenduApi
import app.sendu.net.UploadException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

/**
 * Brings one memory's server copy up to date with Room: creates it, uploads due items, deletes removed ones,
 * publishes the encrypted manifest, and tells the server when it ended. Idempotent: safe to rerun after any crash.
 */
class MemorySync(
    private val dao: SenduDao,
    private val api: SenduApi,
    private val blobs: BlobUploader,
    private val files: BufferFiles,
    private val crypto: SenduCrypto,
    private val keys: KeyWrapper,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** When to run again for items still waiting in the buffer, or null if nothing is waiting. */
    data class Result(val nextRunAtMs: Long?)

    suspend fun sync(memoryId: String): Result = lock.withLock {
        val memory = dao.memory(memoryId) ?: return Result(null)
        val serverId = ensureServerId(memory)
        val flush = memory.status == MemoryStatus.ENDED

        val key = keys.unwrap(memory.wrappedKey)
        try {
            for (item in dao.dueForUpload(memoryId, now(), flush)) uploadItem(memory, serverId, item)

            for (item in dao.itemsInState(memoryId, ItemState.REMOVING)) {
                val r = api.deleteItem(serverId, item.id)
                if (r.isSuccessful || r.code() == 404) {
                    dao.transition(item.id, listOf(ItemState.REMOVING), ItemState.REMOVED)
                    dao.markManifestDirty(memoryId)
                } else {
                    throw httpError(r)
                }
            }

            val fresh = dao.memory(memoryId)!!
            if (fresh.manifestDirty || fresh.manifestVersion == 0) publishManifest(fresh, serverId, key)
        } finally {
            key.fill(0)
        }

        if (flush && !memory.serverEnded) {
            val r = api.endMemory(serverId)
            if (!r.isSuccessful) throw httpError(r)
            dao.markServerEnded(memoryId)
        }
        val next = if (flush) null else dao.nextSendAfter(memoryId)?.takeIf { it != Long.MAX_VALUE }
        Result(next)
    }

    /** The server id is created lazily so starting a memory works offline. */
    suspend fun ensureServerId(memory: MemoryEntity): String {
        memory.serverId?.let { return it }
        val created = api.createMemory().memoryId
        dao.setServerId(memory.id, created)
        return dao.memory(memory.id)!!.serverId!! // another run may have won the race
    }

    suspend fun deleteOnServer(serverId: String) {
        val r = api.deleteMemory(serverId)
        if (!r.isSuccessful && r.code() != 404) throw httpError(r)
    }

    private suspend fun uploadItem(memory: MemoryEntity, serverId: String, item: ItemEntity) {
        if (dao.transition(item.id, listOf(ItemState.BUFFERED, ItemState.UPLOADING), ItemState.UPLOADING) == 0) return // removed meanwhile
        val r = api.createItem(serverId, CreateItemRequest(item.id, item.kind, item.cipherSize, item.thumbCipherSize))
        if (!r.isSuccessful) throw httpError(r)
        val body = r.body()!!
        if (!body.alreadyComplete) {
            blobs.put(body.thumbUpload!!, files.thumb(memory.id, item.id))
            blobs.put(body.originalUpload!!, files.original(memory.id, item.id))
            val c = api.completeItem(serverId, item.id)
            if (!c.isSuccessful) throw httpError(c)
        }
        // The original's ciphertext now lives on the server; keep the small thumbnail for the in-app grid.
        files.original(memory.id, item.id).delete()
        // If the user removed it during the upload it is now `removing`; the removal pass below deletes it.
        if (dao.transition(item.id, listOf(ItemState.UPLOADING), ItemState.READY) == 1) dao.markManifestDirty(memory.id)
    }

    private suspend fun publishManifest(memory: MemoryEntity, serverId: String, key: ByteArray) {
        val ready = dao.visibleItems(memory.id).filter { it.state == ItemState.READY }
        val plain = ManifestBuilder.encode(ManifestBuilder.build(memory, memory.manifestVersion + 1, ready))
        val cipher = crypto.encryptBytes(plain, key, Ad.manifest())
        val r = api.requestManifest(serverId, ManifestRequest(cipher.size.toLong()))
        if (!r.isSuccessful) throw httpError(r)
        val target = r.body()!!
        blobs.put(target.upload, cipher)
        val c = api.completeManifest(serverId, target.version)
        if (!c.isSuccessful) throw httpError(c)
        dao.manifestPublished(memory.id, target.version)
    }

    private fun httpError(r: Response<*>): IOException {
        val retryable = r.code() >= 500 || r.code() == 429 || r.code() == 409
        return UploadException("api ${r.code()}", retryable)
    }

    companion object {
        /** One sync at a time per process; WorkManager may overlap a flush with a timed run. */
        private val lock = Mutex()

        fun isRetryable(e: Throwable): Boolean = when (e) {
            is UploadException -> e.retryable
            is HttpException -> e.code() >= 500 || e.code() == 429
            is IOException -> true // network
            else -> false
        }
    }
}
