package app.sendu.send

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.sendu.data.RecipientDao
import app.sendu.data.RecipientEntity
import app.sendu.data.RecipientKind
import app.sendu.share.ShareManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Walks the user through sending one memory: each person's WhatsApp chat opens with the link typed in, the user
 * taps send, then Sendu offers the next person. Sendu itself never sends anything.
 */
class SendCoordinator(
    private val context: Context,
    private val recipients: RecipientDao,
    private val share: ShareManager,
) {
    /** The next person not yet opened, or null when everyone has been offered. */
    suspend fun next(memoryId: String): RecipientEntity? =
        recipients.recipients(memoryId).firstOrNull { it.openedAtMs == null }

    suspend fun progress(memoryId: String): Pair<Int, Int> {
        val all = recipients.recipients(memoryId)
        return all.count { it.openedAtMs != null } to all.size
    }

    /** Opens the chat (or WhatsApp's picker) for [r]. Needs the network once if the memory isn't on the server yet. */
    suspend fun open(r: RecipientEntity) = withContext(Dispatchers.IO) {
        if (r.kind == RecipientKind.WHATSAPP_PICKER || r.phoneE164 == null) {
            share.launch(share.prepare(r.memoryId)) // collage + link, the user picks the group in WhatsApp
        } else {
            val text = share.caption(r.memoryId)
            openChat(WhatsAppLinks.chat(r.phoneE164, text))
        }
        recipients.markOpened(r.memoryId, r.position, System.currentTimeMillis())
    }

    private fun openChat(url: String) {
        val base = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        for (pkg in ShareManager.WHATSAPP_PACKAGES) {
            try {
                context.startActivity(Intent(base).setPackage(pkg))
                return
            } catch (_: ActivityNotFoundException) {
                // try the next one
            }
        }
        context.startActivity(base) // no WhatsApp: wa.me in the browser explains and offers the install
    }
}
