package app.sendu.overlay

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Which app is on screen, from usage events (needs the user to grant Usage access in Settings).
 * Used only to show the Sendu handle over the camera and hide it elsewhere; nothing is stored or sent.
 */
class ForegroundAppDetector(private val context: Context) {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var last: String? = null
    private var lastQueryEnd = 0L

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    /** The package of the most recently resumed activity, or null if unknown. Cheap enough to call every ~750 ms. */
    fun current(): String? {
        if (!hasAccess()) return null
        val now = System.currentTimeMillis()
        val from = if (lastQueryEnd == 0L) now - 60_000 else lastQueryEnd - 1_000
        val events = usage.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        lastQueryEnd = now
        return last
    }
}
