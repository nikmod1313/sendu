package app.sendu.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MemoryEntity::class, ItemEntity::class, RecipientEntity::class, SavedGroupEntity::class, SavedGroupMemberEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class SenduDatabase : RoomDatabase() {
    abstract fun dao(): SenduDao
    abstract fun recipients(): RecipientDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memories ADD COLUMN manifestVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memories ADD COLUMN manifestDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memories ADD COLUMN serverEnded INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS memory_recipients (memoryId TEXT NOT NULL, position INTEGER NOT NULL, " +
                        "kind TEXT NOT NULL, name TEXT NOT NULL, phoneE164 TEXT, openedAtMs INTEGER, PRIMARY KEY(memoryId, position))",
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS saved_groups (id TEXT NOT NULL, name TEXT NOT NULL, createdAtMs INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS saved_group_members (groupId TEXT NOT NULL, position INTEGER NOT NULL, " +
                        "name TEXT NOT NULL, phoneE164 TEXT NOT NULL, PRIMARY KEY(groupId, position))",
                )
            }
        }
    }
}
