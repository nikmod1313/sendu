package app.sendu.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.sendu.data.SenduDao
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Resumes a live memory after reboot or app update. A rescan from the memory's start catches anything missed. */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var dao: SenduDao
    @Inject lateinit var controller: MemoryController

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (dao.liveMemory() != null) controller.ensureServiceRunning()
            } finally {
                pending.finish()
            }
        }
    }
}
