package app.sendu.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SenduDao {
    @Insert
    suspend fun insertMemory(m: MemoryEntity)

    @Query("SELECT * FROM memories WHERE status = 'live' ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun liveMemory(): MemoryEntity?

    @Query("SELECT * FROM memories WHERE status = 'live' ORDER BY createdAtMs DESC LIMIT 1")
    fun observeLiveMemory(): Flow<MemoryEntity?>

    @Query("SELECT * FROM memories WHERE id = :id")
    suspend fun memory(id: String): MemoryEntity?

    @Query("SELECT * FROM memories WHERE id = :id")
    fun observeMemory(id: String): Flow<MemoryEntity?>

    @Query(
        """SELECT m.id, m.name, m.createdAtMs, m.status,
           (SELECT count(*) FROM items i WHERE i.memoryId = m.id AND i.state NOT IN ('removed', 'removing', 'processing')) AS itemCount
           FROM memories m ORDER BY m.createdAtMs DESC""",
    )
    fun observeMemories(): Flow<List<MemorySummary>>

    @Query("UPDATE memories SET status = 'ended', endedAtMs = :now WHERE id = :id AND status = 'live'")
    suspend fun endMemory(id: String, now: Long): Int

    @Query("UPDATE memories SET notice = :notice WHERE id = :id")
    suspend fun setNotice(id: String, notice: String?)

    /** Returns -1 when this MediaStore row is already known for the memory (the dedupe guarantee). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItem(item: ItemEntity): Long

    @Query("SELECT mediaStoreId FROM items WHERE memoryId = :memoryId")
    suspend fun knownMediaIds(memoryId: String): List<Long>

    @Query("SELECT * FROM items WHERE memoryId = :memoryId AND state NOT IN ('removed', 'removing', 'processing') ORDER BY takenAtMs")
    fun observeItems(memoryId: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE memoryId = :memoryId AND state NOT IN ('removed', 'removing', 'processing') ORDER BY takenAtMs")
    suspend fun visibleItems(memoryId: String): List<ItemEntity>

    @Query("SELECT * FROM items WHERE memoryId = :memoryId AND state IN ('buffered', 'uploading') AND (sendAfterMs <= :now OR :flush) ORDER BY takenAtMs")
    suspend fun dueForUpload(memoryId: String, now: Long, flush: Boolean): List<ItemEntity>

    @Query("SELECT min(sendAfterMs) FROM items WHERE memoryId = :memoryId AND state = 'buffered'")
    suspend fun nextSendAfter(memoryId: String): Long?

    @Query("SELECT * FROM memories ORDER BY createdAtMs DESC")
    suspend fun allMemories(): List<MemoryEntity>

    @Query("UPDATE memories SET serverId = :serverId WHERE id = :id AND serverId IS NULL")
    suspend fun setServerId(id: String, serverId: String)

    @Query("UPDATE memories SET manifestDirty = 1 WHERE id = :id")
    suspend fun markManifestDirty(id: String)

    @Query("UPDATE memories SET manifestVersion = :version, manifestDirty = 0 WHERE id = :id")
    suspend fun manifestPublished(id: String, version: Int)

    @Query("UPDATE memories SET serverEnded = 1 WHERE id = :id")
    suspend fun markServerEnded(id: String)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteMemory(id: String)

    @Query("DELETE FROM items WHERE memoryId = :id")
    suspend fun deleteItemsOf(id: String)

    @Query("SELECT * FROM items WHERE memoryId = :memoryId AND state = :state")
    suspend fun itemsInState(memoryId: String, state: String): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun item(id: String): ItemEntity?

    @Query(
        """UPDATE items SET state = 'buffered', originalSize = :originalSize, cipherSize = :cipherSize,
           thumbCipherSize = :thumbCipherSize WHERE id = :id AND state = 'processing'""",
    )
    suspend fun markBuffered(id: String, originalSize: Long, cipherSize: Long, thumbCipherSize: Long): Int

    @Query("UPDATE items SET state = :state WHERE id = :id")
    suspend fun setState(id: String, state: String)

    /**
     * Compare-and-set on item state. Every transition goes through this so a user's removal can never be
     * overwritten by an upload that was already in flight. Returns rows changed (0 = state had moved on).
     */
    @Query("UPDATE items SET state = :to WHERE id = :id AND state IN (:from)")
    suspend fun transition(id: String, from: List<String>, to: String): Int

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun deleteItem(id: String)
}
