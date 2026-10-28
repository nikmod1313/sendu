package app.sendu.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.sendu.R
import app.sendu.data.ItemEntity
import app.sendu.data.MemoryEntity
import app.sendu.data.SenduDao
import app.sendu.device.Heat
import app.sendu.data.RecipientDao
import app.sendu.overlay.OverlayService
import app.sendu.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Runs only while a memory is live. Watches MediaStore for new camera captures (ContentObserver
 * plus a 30 s rescan in case events are batched or dropped) and keeps the memory notification current.
 */
@AndroidEntryPoint
class CaptureService : LifecycleService() {
    @Inject lateinit var controller: MemoryController
    @Inject lateinit var dao: SenduDao
    @Inject lateinit var source: MediaStoreSource
    @Inject lateinit var recipientDao: RecipientDao

    private var watchJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        goForeground(baseNotification("Sendu memory", "Starting…").build())
        if (intent?.action == ACTION_END) {
            val id = intent.getStringExtra(EXTRA_MEMORY_ID)
            if (id != null) lifecycleScope.launch {
                controller.end(id)
                // People were picked at the start: walk through their chats; otherwise point to the share screen.
                if (recipientDao.recipients(id).isNotEmpty() && OverlayService.canShow(this@CaptureService)) {
                    OverlayService.start(this@CaptureService, OverlayService.ACTION_SEND, id)
                } else {
                    dao.memory(id)?.let { notifyReadyToShare(it) }
                }
            }
        }
        if (watchJob == null) watchJob = lifecycleScope.launch { watch() }
        return START_STICKY
    }

    private suspend fun watch() {
        dao.observeLiveMemory().distinctUntilChangedBy { it?.id }.collectLatest { memory ->
            if (memory == null) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@collectLatest
            }
            runMemory(memory)
        }
    }

    private suspend fun runMemory(memory: MemoryEntity) = coroutineScope {
        controller.recover(memory)
        val trigger = Channel<Unit>(Channel.CONFLATED)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trigger.trySend(Unit)
            }
        }
        contentResolver.registerContentObserver(source.imagesUri, true, observer)
        contentResolver.registerContentObserver(source.videosUri, true, observer)
        try {
            launch {
                dao.observeMemory(memory.id).filterNotNull().combine(dao.observeItems(memory.id)) { m, items -> m to items }
                    .collect { (m, items) -> notify(m, items) }
            }
            launch {
                while (true) {
                    delay(RESCAN_MS)
                    trigger.trySend(Unit)
                }
            }
            launch {
                // Catch up right away when the phone cools after a pause.
                controller.thermal.level.collect { if (it != Heat.HOT) trigger.trySend(Unit) }
            }
            trigger.trySend(Unit)
            for (t in trigger) {
                delay(DEBOUNCE_MS) // cameras write a burst of rows per shot
                if (controller.shouldAutoEnd(memory)) {
                    controller.end(memory.id)
                    break
                }
                runCatching { controller.scan(memory) }
            }
        } finally {
            contentResolver.unregisterContentObserver(observer)
        }
    }

    private fun notify(m: MemoryEntity, items: List<ItemEntity>) {
        val photos = items.count { it.kind == "photo" }
        val videos = items.size - photos
        val counts = buildList {
            add("$photos photo${if (photos == 1) "" else "s"}")
            if (videos > 0) add("$videos video${if (videos == 1) "" else "s"}")
        }.joinToString(" · ")
        val endIntent = PendingIntent.getService(
            this, 1,
            Intent(this, CaptureService::class.java).setAction(ACTION_END).putExtra(EXTRA_MEMORY_ID, m.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = baseNotification("Sendu memory: ${m.name}", listOfNotNull(counts, m.notice).joinToString(" · "))
            .addAction(0, "Review", reviewIntent())
            .addAction(0, "End", endIntent)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, n)
    }

    /** After ending from the notification, the next step (sharing) is one tap away. */
    private fun notifyReadyToShare(m: MemoryEntity) {
        val open = PendingIntent.getActivity(
            this, m.id.hashCode(),
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_MEMORY, m.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sendu)
            .setContentTitle("${m.name} is ready to share")
            .setContentText("Tap to send the link on WhatsApp")
            .setContentIntent(open)
            .addAction(0, "Share", open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(READY_NOTIFICATION_ID, n)
    }

    private fun reviewIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun baseNotification(title: String, text: String): NotificationCompat.Builder {
        ensureChannel(this)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sendu)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(reviewIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
    }

    private fun goForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
    }

    companion object {
        const val ACTION_END = "app.sendu.action.END"
        const val EXTRA_MEMORY_ID = "memoryId"
        private const val CHANNEL_ID = "memory"
        private const val NOTIFICATION_ID = 1
        private const val READY_NOTIFICATION_ID = 2
        private const val RESCAN_MS = 30_000L
        private const val DEBOUNCE_MS = 500L

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Live memory", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Shows while a memory is collecting photos"
                        setShowBadge(false)
                    },
                )
            }
        }
    }
}
