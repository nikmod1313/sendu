package app.sendu.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

object RecipientKind {
    /** A person from the phone's contacts; opened directly in their WhatsApp chat. */
    const val CONTACT = "contact"
    /** WhatsApp's own chat picker, for real WhatsApp groups (no app can list those). */
    const val WHATSAPP_PICKER = "whatsapp_picker"
}

/** Who a memory is for, in the order the user picked them. Chosen at start so the end is one tap per person. */
@Entity(tableName = "memory_recipients", primaryKeys = ["memoryId", "position"])
data class RecipientEntity(
    val memoryId: String,
    val position: Int,
    val kind: String,
    val name: String,
    /** E.164 with leading +, null for the WhatsApp picker. */
    val phoneE164: String?,
    /** When Sendu opened this chat with the link. WhatsApp doesn't tell us whether it was actually sent. */
    val openedAtMs: Long? = null,
)

/** A saved Sendu group ("Goa trip"): a reusable bubble that expands to its members. */
@Entity(tableName = "saved_groups")
data class SavedGroupEntity(@PrimaryKey val id: String, val name: String, val createdAtMs: Long)

@Entity(tableName = "saved_group_members", primaryKeys = ["groupId", "position"])
data class SavedGroupMemberEntity(val groupId: String, val position: Int, val name: String, val phoneE164: String)

data class Person(val name: String, val phoneE164: String)

data class SavedGroup(val id: String, val name: String, val members: List<Person>)

@Dao
interface RecipientDao {
    @Insert
    suspend fun insertRecipients(r: List<RecipientEntity>)

    @Query("SELECT * FROM memory_recipients WHERE memoryId = :memoryId ORDER BY position")
    suspend fun recipients(memoryId: String): List<RecipientEntity>

    @Query("SELECT * FROM memory_recipients WHERE memoryId = :memoryId ORDER BY position")
    fun observeRecipients(memoryId: String): Flow<List<RecipientEntity>>

    @Query("UPDATE memory_recipients SET openedAtMs = :at WHERE memoryId = :memoryId AND position = :position")
    suspend fun markOpened(memoryId: String, position: Int, at: Long)

    @Query("DELETE FROM memory_recipients WHERE memoryId = :memoryId")
    suspend fun deleteFor(memoryId: String)

    /** People this user has shared with, most recent first: the first bubbles shown. */
    @Query(
        """SELECT r.name AS name, r.phoneE164 AS phoneE164 FROM memory_recipients r JOIN memories m ON m.id = r.memoryId
           WHERE r.kind = 'contact' AND r.phoneE164 IS NOT NULL
           GROUP BY r.phoneE164 ORDER BY max(m.createdAtMs) DESC LIMIT :limit""",
    )
    suspend fun recentPeople(limit: Int): List<Person>

    @Insert
    suspend fun insertGroup(g: SavedGroupEntity)

    @Insert
    suspend fun insertMembers(m: List<SavedGroupMemberEntity>)

    @Query("SELECT * FROM saved_groups ORDER BY createdAtMs DESC")
    suspend fun groups(): List<SavedGroupEntity>

    @Query("SELECT * FROM saved_group_members WHERE groupId = :groupId ORDER BY position")
    suspend fun members(groupId: String): List<SavedGroupMemberEntity>

    @Query("DELETE FROM saved_groups WHERE id = :id")
    suspend fun deleteGroupRow(id: String)

    @Query("DELETE FROM saved_group_members WHERE groupId = :id")
    suspend fun deleteMembers(id: String)

    @Transaction
    suspend fun saveGroup(id: String, name: String, people: List<Person>, now: Long) {
        insertGroup(SavedGroupEntity(id, name, now))
        insertMembers(people.mapIndexed { i, p -> SavedGroupMemberEntity(id, i, p.name, p.phoneE164) })
    }

    @Transaction
    suspend fun deleteGroup(id: String) {
        deleteMembers(id)
        deleteGroupRow(id)
    }
}
