package app.sendu.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.sendu.crypto.Ad
import app.sendu.crypto.SenduCrypto
import app.sendu.data.ItemEntity
import app.sendu.data.MemoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decrypts buffered thumbnails for the app and the camera overlay, with a small in-memory cache. */
class ThumbnailLoader(
    private val controller: MemoryController,
    private val crypto: SenduCrypto,
    private val files: BufferFiles,
) {
    private val cache = LruCache<String, Bitmap>(60)

    suspend fun load(memory: MemoryEntity, item: ItemEntity): Bitmap? {
        cache.get(item.id)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val key = controller.keyFor(memory)
                val jpeg = crypto.decryptBytes(files.thumb(memory.id, item.id).readBytes(), key, Ad.thumb(item.id))
                key.fill(0)
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            }.getOrNull()?.also { cache.put(item.id, it) }
        }
    }
}
