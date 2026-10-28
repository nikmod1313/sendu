package app.sendu.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import app.sendu.capture.BufferFiles
import app.sendu.capture.MemoryController
import app.sendu.crypto.Ad
import app.sendu.crypto.SenduCrypto
import app.sendu.data.ItemEntity
import app.sendu.data.SenduDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class SharePayload(val collage: File, val caption: String, val link: String)

/**
 * Builds what goes to WhatsApp and hands it over with a share intent. Sendu never sends anything itself:
 * the user picks the chat and taps send in WhatsApp.
 */
class ShareManager(
    private val context: Context,
    private val dao: SenduDao,
    private val controller: MemoryController,
    private val crypto: SenduCrypto,
    private val files: BufferFiles,
) {
    suspend fun prepare(memoryId: String): SharePayload = withContext(Dispatchers.IO) {
        val memory = dao.memory(memoryId) ?: error("memory not found")
        val items = dao.visibleItems(memoryId)
        val link = controller.shareLink(memory)

        val key = controller.keyFor(memory)
        val thumbs = items.take(6).mapNotNull { decodeThumb(memoryId, it, key) }
        key.fill(0)

        val label = countLabel(items)
        val bmp = Collage.render(memory.name, "$label · full quality", thumbs)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // never leave old collages around
        val file = File(dir, "sendu-${memoryId.take(8)}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }

        SharePayload(file, "${memory.name} — $label in full quality: $link", link)
    }

    /** Text-only message for a direct chat ("<name> — 4 photos in full quality: <link>"). */
    suspend fun caption(memoryId: String): String = withContext(Dispatchers.IO) {
        val memory = dao.memory(memoryId) ?: error("memory not found")
        "${memory.name} — ${countLabel(dao.visibleItems(memoryId))} in full quality: ${controller.shareLink(memory)}"
    }

    /** WhatsApp, then WhatsApp Business, then the system chooser. */
    fun launch(payload: SharePayload) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", payload.collage)
        fun intent(pkg: String?) = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, payload.caption)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            pkg?.let { setPackage(it) }
        }
        for (pkg in WHATSAPP_PACKAGES) {
            try {
                context.startActivity(intent(pkg))
                return
            } catch (_: ActivityNotFoundException) {
                // not installed; try the next one
            }
        }
        context.startActivity(
            Intent.createChooser(intent(null), "Share memory").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    private fun decodeThumb(memoryId: String, item: ItemEntity, key: ByteArray): Bitmap? = runCatching {
        val jpeg = crypto.decryptBytes(files.thumb(memoryId, item.id).readBytes(), key, Ad.thumb(item.id))
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    }.getOrNull()

    companion object {
        val WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

        fun countLabel(items: List<ItemEntity>): String {
            val photos = items.count { it.kind == "photo" }
            val videos = items.size - photos
            return listOfNotNull(
                if (photos > 0 || videos == 0) "$photos photo${if (photos == 1) "" else "s"}" else null,
                if (videos > 0) "$videos video${if (videos == 1) "" else "s"}" else null,
            ).joinToString(" · ")
        }
    }
}
