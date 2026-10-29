package app.sendu.capture

import android.content.Context
import androidx.core.content.ContextCompat
import android.content.Intent
import app.sendu.crypto.KeyWrapper
import app.sendu.crypto.SenduCrypto
import app.sendu.data.ItemState
import app.sendu.data.MemoryEntity
import app.sendu.data.MemoryStatus
import app.sendu.data.RecipientDao
import app.sendu.device.Heat
import app.sendu.device.ThermalGuard
import app.sendu.data.RecipientEntity
import app.sendu.data.SenduDao
import app.sendu.settings.Settings
import app.sendu.upload.MemorySync
import app.sendu.upload.UploadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Single entry point for starting, scanning, editing and ending memories. Room is the source of truth. */
class MemoryController(
    private val context: Context,
    private val dao: SenduDao,
    private val crypto: SenduCrypto,
    private val keys: KeyWrapper,
    private val source: MediaStoreSource,
    private val processor: ItemProcessor,
    private val files: BufferFiles,
    private val settings: Settings,
    private val scheduler: UploadScheduler,
    private val sync: MemorySync,
    private val recipientDao: RecipientDao,
    val thermal: ThermalGuard,
    private val server: app.sendu.settings.ServerConfig,
) {
    private val scanLock = Mutex()
    private var cameraPackages: Set<String>? = null


    // Everything below touches disk, MediaStore, the Keystore or crypto: never on the main thread.
    suspend fun start(name: String, recipients: List<PickedRecipient> = emptyList()): MemoryEntity =
        withContext(Dispatchers.IO) { startInternal(name, recipients) }

    private suspend fun startInternal(name: String, picked: List<PickedRecipient>): MemoryEntity {
        dao.liveMemory()?.let { return it }
        val now = System.currentTimeMillis()
        val m = MemoryEntity(
            id = UUID.randomUUID().toString(), name = name.trim().ifEmpty { "Memory" }, createdAtMs = now,
            startedAtSec = now / 1000, status = MemoryStatus.LIVE, wrappedKey = keys.wrap(crypto.newKey()),
        )
        dao.insertMemory(m)
        if (picked.isNotEmpty()) {
            recipientDao.insertRecipients(picked.mapIndexed { i, p -> RecipientEntity(m.id, i, p.kind, p.name, p.phoneE164) })
        }
        ensureServiceRunning()
        return m
    }

    fun ensureServiceRunning() {
        ContextCompat.startForegroundService(context, Intent(context, CaptureService::class.java))
    }

    fun keyFor(memory: MemoryEntity): ByteArray = keys.unwrap(memory.wrappedKey)

    /** Crash recovery: half-processed items are dropped (and their plaintext wiped) so the next scan redoes them. */
    suspend fun recover(memory: MemoryEntity) = withContext(Dispatchers.IO) { recoverInternal(memory) }

    private suspend fun recoverInternal(memory: MemoryEntity) = scanLock.withLock {
        files.clearTemp()
        for (item in dao.itemsInState(memory.id, ItemState.PROCESSING)) {
            files.deleteItem(memory.id, item.id)
            dao.deleteItem(item.id)
        }
    }

    /** Finds new camera captures since the memory started and buffers them. Safe to call repeatedly and concurrently. */
    suspend fun scan(memory: MemoryEntity): Int = withContext(Dispatchers.IO) { scanInternal(memory) }

    private suspend fun scanInternal(memory: MemoryEntity): Int = scanLock.withLock {
        val packages = cameraPackages ?: CameraPackages.resolve(context).also { cameraPackages = it }
        val known = dao.knownMediaIds(memory.id).toMutableSet()
        val key = keyFor(memory)
        var added = 0
        // Too hot: leave new photos where they are. Scans always look back to the memory's start, so the next
        // scan after the phone cools picks up everything; nothing is lost.
        if (thermal.refresh() == Heat.HOT) return@withLock 0
        val rows = source.recent(memory.startedAtSec) ?: return@withLock 0
        dropVanished(memory, rows)
        for (row in rows) {
            when (val d = MediaFilter.decide(row, memory.startedAtSec, packages, known)) {
                Decision.Accept -> {
                    if (thermal.level.value == Heat.HOT) break // got hot mid-batch: stop, the next scan resumes
                    if (runCatching { processor.process(memory, key, row, settings.sendAfter(System.currentTimeMillis())) }.getOrDefault(false)) added++
                    known += row.id
                    // Warm: give the CPU a breather between photos instead of encrypting a burst back to back.
                    if (thermal.refresh() == Heat.WARM) kotlinx.coroutines.delay(WARM_GAP_MS)
                }
                is Decision.Skip -> {
                    dao.setNotice(memory.id, d.userMessage)
                    known += row.id
                }
                is Decision.Ignore -> Unit
            }
        }
        key.fill(0)
        if (added > 0) dao.nextSendAfter(memory.id)?.let { scheduler.scheduleAt(memory.id, it) }
        added
    }

    /**
     * A photo deleted (or trashed) in the camera or gallery while it is still in the buffer is dropped too:
     * the user clearly didn't want it, and it must not leave the phone. Already-uploaded items are left alone.
     */
    private suspend fun dropVanished(memory: MemoryEntity, rows: List<MediaRow>) {
        val present = rows.mapTo(HashSet()) { it.id }
        for (item in dao.itemsInState(memory.id, ItemState.BUFFERED)) {
            if (item.mediaStoreId !in present && dao.transition(item.id, listOf(ItemState.BUFFERED), ItemState.REMOVED) == 1) {
                files.deleteItem(memory.id, item.id)
            }
        }
    }

    /** Rows are kept as `removed` (never deleted) so a rescan can't bring the photo back. */
    suspend fun removeItem(itemId: String) = withContext(Dispatchers.IO) { removeItemInternal(itemId) }

    private suspend fun removeItemInternal(itemId: String) {
        val item = dao.item(itemId) ?: return
        if (dao.transition(itemId, listOf(ItemState.BUFFERED), ItemState.REMOVED) == 1) {
            files.deleteItem(item.memoryId, item.id) // never left the phone
            return
        }
        if (dao.transition(itemId, listOf(ItemState.UPLOADING, ItemState.READY), ItemState.REMOVING) == 1) {
            dao.markManifestDirty(item.memoryId)
            scheduler.flushNow(item.memoryId) // delete the server copy and republish the manifest
        }
    }

    /** After the server address changes: push anything still waiting, for every memory. */
    suspend fun retryAllUploads() = withContext(Dispatchers.IO) {
        for (m in dao.allMemories()) scheduler.flushNow(m.id)
    }

    suspend fun end(memoryId: String) {
        dao.endMemory(memoryId, System.currentTimeMillis())
        scheduler.flushNow(memoryId)
    }

    fun shouldAutoEnd(memory: MemoryEntity, now: Long = System.currentTimeMillis()) = now - memory.createdAtMs > settings.autoEndMs()

    /** Full share link. Needs the network once if the memory hasn't reached the server yet. */
    suspend fun shareLink(memory: MemoryEntity): String = withContext(Dispatchers.IO) { shareLinkInternal(memory) }

    private suspend fun shareLinkInternal(memory: MemoryEntity): String {
        val serverId = sync.ensureServerId(memory)
        val key = keyFor(memory)
        val k = android.util.Base64.encodeToString(key, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
        key.fill(0)
        return "${server.webBase()}/m/$serverId#k=$k&v=1"
    }

    /** Deletes the memory everywhere: server ciphertext first, then local buffer and rows. */
    suspend fun delete(memoryId: String) = withContext(Dispatchers.IO) { deleteInternal(memoryId) }

    private suspend fun deleteInternal(memoryId: String) {
        val memory = dao.memory(memoryId) ?: return
        memory.serverId?.let { sync.deleteOnServer(it) }
        scheduler.cancel(memoryId)
        files.deleteMemory(memoryId)
        dao.deleteItemsOf(memoryId)
        recipientDao.deleteFor(memoryId)
        dao.deleteMemory(memoryId)
    }
}

private const val WARM_GAP_MS = 1_500L

/** A person (or WhatsApp's picker) chosen in the bubble picker before the memory starts. */
data class PickedRecipient(val kind: String, val name: String, val phoneE164: String?)
