package app.sendu.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [MemoryEntity::class, ItemEntity::class], version = 2, exportSchema = false)
abstract class SenduDatabase : RoomDatabase() {
    abstract fun dao(): SenduDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memories ADD COLUMN manifestVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memories ADD COLUMN manifestDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memories ADD COLUMN serverEnded INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
