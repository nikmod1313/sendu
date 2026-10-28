package app.sendu.capture

import android.content.Context
import java.io.File

/** On-disk layout. Only ciphertext lives in the buffer; plaintext only ever exists briefly in tmp/. */
class BufferFiles(context: Context) {
    private val root = File(context.filesDir, "buffer")
    private val tmp = File(context.noBackupFilesDir, "tmp")

    fun memoryDir(memoryId: String) = File(root, memoryId).apply { mkdirs() }
    fun original(memoryId: String, itemId: String) = File(memoryDir(memoryId), "$itemId.o")
    fun thumb(memoryId: String, itemId: String) = File(memoryDir(memoryId), "$itemId.t")
    fun tempFor(itemId: String) = File(tmp.apply { mkdirs() }, "$itemId.plain")

    fun deleteItem(memoryId: String, itemId: String) {
        original(memoryId, itemId).delete()
        thumb(memoryId, itemId).delete()
        tempFor(itemId).delete()
    }

    fun deleteMemory(memoryId: String) {
        File(root, memoryId).deleteRecursively()
    }

    /** Plaintext left behind by a crash is never kept. */
    fun clearTemp() {
        tmp.listFiles()?.forEach { it.delete() }
    }
}
