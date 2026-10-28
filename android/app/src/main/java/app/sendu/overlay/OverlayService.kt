package app.sendu.overlay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.sendu.R
import app.sendu.capture.CameraPackages
import app.sendu.capture.MemoryController
import app.sendu.capture.PickedRecipient
import app.sendu.capture.ThumbnailLoader
import app.sendu.data.ItemEntity
import app.sendu.data.MemoryEntity
import app.sendu.data.Person
import app.sendu.data.RecipientDao
import app.sendu.data.RecipientEntity
import app.sendu.data.SavedGroup
import app.sendu.data.SenduDao
import app.sendu.device.Heat
import app.sendu.device.ThermalGuard
import app.sendu.people.ContactsSource
import app.sendu.send.SendCoordinator
import app.sendu.settings.Settings
import app.sendu.ui.MainActivity
import app.sendu.ui.SenduTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

enum class OverlayMode { HIDDEN, HANDLE, PICKER, PILL, REVIEW, SENDING }

data class SendingState(
    val memoryId: String,
    val memoryName: String,
    val next: RecipientEntity?,
    val opened: Int,
    val total: Int,
    val busy: Boolean = false,
    val error: String? = null,
)

/**
 * The Sendu handle that floats beside the camera's shutter. Swipe it up to pick who the memory is for and start;
 * while live it becomes a pill with the photo count; after End it walks through each chat on top of WhatsApp.
 * It never covers the camera's own controls and never touches another app's buttons.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@AndroidEntryPoint
class OverlayService : LifecycleService() {
    @Inject lateinit var controller: MemoryController
    @Inject lateinit var dao: SenduDao
    @Inject lateinit var recipientDao: RecipientDao
    @Inject lateinit var contactsSource: ContactsSource
    @Inject lateinit var sender: SendCoordinator
    @Inject lateinit var settings: Settings
    @Inject lateinit var thumbs: ThumbnailLoader
    @Inject lateinit var thermal: ThermalGuard

    private lateinit var wm: WindowManager
    private lateinit var detector: ForegroundAppDetector
    private var attachedMode: OverlayMode? = null
    private var cameraPackages: Set<String> = emptySet()

    val mode = MutableStateFlow(OverlayMode.HIDDEN)
    val sending = MutableStateFlow<SendingState?>(null)
    val people = MutableStateFlow<List<Person>>(emptyList())
    val recents = MutableStateFlow<List<Person>>(emptyList())
    val groups = MutableStateFlow<List<SavedGroup>>(emptyList())
    val contactsAllowed = MutableStateFlow(false)
    lateinit var live: StateFlow<MemoryEntity?>
    lateinit var liveItems: StateFlow<List<ItemEntity>>
    lateinit var liveRecipients: StateFlow<List<RecipientEntity>>

    /** Shown because the user opened the camera through Sendu (tile / app), even without usage access. */
    private var forced = false
    private var onCamera: Boolean? = null
    private var userPanel: OverlayMode? = null // PICKER or REVIEW while the user has it open

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        detector = ForegroundAppDetector(this)
        cameraPackages = CameraPackages.resolve(this)
        live = dao.observeLiveMemory().stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        liveItems = dao.observeLiveMemory()
            .flatMapLatest { m -> if (m == null) flowOf(emptyList()) else dao.observeItems(m.id) }
            .stateIn(lifecycleScope, SharingStarted.Eagerly, emptyList())
        liveRecipients = dao.observeLiveMemory()
            .flatMapLatest { m -> if (m == null) flowOf(emptyList()) else recipientDao.observeRecipients(m.id) }
            .stateIn(lifecycleScope, SharingStarted.Eagerly, emptyList())
        lifecycleScope.launch { mode.collect { applyWindow(it) } }
    }

    private var loopStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        goForeground()
        when (intent?.action) {
            ACTION_SHOW -> forced = true
            ACTION_SEND -> intent.getStringExtra(EXTRA_MEMORY_ID)?.let { id -> lifecycleScope.launch { beginSending(id) } }
            ACTION_STOP -> { stopEverything(); return START_NOT_STICKY }
        }
        // Started only after startForeground() and the intent's action are applied: deciding "nothing to do,
        // stop" any earlier would stop the service before it is in the foreground, which Android treats as a crash.
        if (!loopStarted) {
            loopStarted = true
            lifecycleScope.launch { loop() }
        }
        lifecycleScope.launch { refreshMode() }
        return START_STICKY
    }

    override fun onDestroy() {
        removeView()
        super.onDestroy()
    }

    // ---- what to show ----

    private suspend fun loop() {
        val power = getSystemService(PowerManager::class.java)
        var wasOnCamera = false
        var access = detector.hasAccess()
        var accessCheckedAt = System.currentTimeMillis()
        while (true) {
            if (System.currentTimeMillis() - accessCheckedAt > ACCESS_RECHECK_MS) {
                access = detector.hasAccess()
                accessCheckedAt = System.currentTimeMillis()
            }
            // Only look for the camera when it can change something: usage access granted, screen on, and either
            // auto-show is on or the button/pill is in use. Otherwise just idle.
            val worthChecking = access && power.isInteractive &&
                (settings.autoDetect.value || forced || live.value != null || sending.value != null)
            if (worthChecking) {
                val pkg = withContext(Dispatchers.Default) { detector.current() }
                onCamera = pkg?.let { it in cameraPackages }
                if (wasOnCamera && onCamera == false) forced = false // the user left the camera
                wasOnCamera = onCamera == true
            } else if (!access) {
                onCamera = null
            }
            refreshMode()
            delay(
                when {
                    !worthChecking -> IDLE_POLL_MS
                    thermal.level.value != Heat.NORMAL -> HOT_POLL_MS
                    else -> POLL_MS
                },
            )
        }
    }

    private fun refreshMode() {
        val canDraw = AndroidSettings.canDrawOverlays(this)
        val sendingNow = sending.value
        val liveNow = live.value
        val visibleOverCamera = forced || onCamera == true || (liveNow != null && onCamera == null)
        val next = when {
            !canDraw -> OverlayMode.HIDDEN
            sendingNow != null -> OverlayMode.SENDING
            userPanel != null -> userPanel!!
            liveNow != null -> if (visibleOverCamera) OverlayMode.PILL else OverlayMode.HIDDEN
            visibleOverCamera -> OverlayMode.HANDLE
            else -> OverlayMode.HIDDEN
        }
        mode.value = next
        val keepRunning = next != OverlayMode.HIDDEN || liveNow != null || settings.autoDetect.value || forced
        if (!keepRunning) stopEverything()
    }

    // ---- actions from the UI ----

    fun openPicker() {
        userPanel = OverlayMode.PICKER
        contactsAllowed.value = contactsSource.hasPermission()
        lifecycleScope.launch {
            recents.value = recipientDao.recentPeople(8)
            groups.value = withContext(Dispatchers.IO) {
                recipientDao.groups().map { g -> SavedGroup(g.id, g.name, recipientDao.members(g.id).map { Person(it.name, it.phoneE164) }) }
            }
            search("")
        }
        refreshMode()
    }

    fun closePanel() {
        userPanel = null
        refreshMode()
    }

    fun search(query: String) {
        lifecycleScope.launch { people.value = withContext(Dispatchers.IO) { contactsSource.search(query) } }
    }

    fun askContactsPermission() {
        closePanel()
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_CONTACTS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun saveGroup(name: String, members: List<Person>) {
        lifecycleScope.launch(Dispatchers.IO) {
            recipientDao.saveGroup(UUID.randomUUID().toString(), name.trim().ifEmpty { "Group" }, members, System.currentTimeMillis())
            groups.value = recipientDao.groups().map { g -> SavedGroup(g.id, g.name, recipientDao.members(g.id).map { Person(it.name, it.phoneE164) }) }
        }
    }

    fun start(picked: List<PickedRecipient>) {
        lifecycleScope.launch {
            val name = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date())
            controller.start(name, picked)
            userPanel = null
            refreshMode()
        }
    }

    fun openReview() {
        userPanel = OverlayMode.REVIEW
        refreshMode()
    }

    fun removeItem(itemId: String) {
        lifecycleScope.launch { controller.removeItem(itemId) }
    }

    /** Ends the memory; if people were picked, walks through them on top of WhatsApp, else opens the app to share. */
    fun endAndSend() {
        val m = live.value ?: return
        lifecycleScope.launch {
            controller.end(m.id)
            userPanel = null
            if (recipientDao.recipients(m.id).isEmpty()) {
                forced = false
                startActivity(
                    Intent(this@OverlayService, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_MEMORY, m.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                refreshMode()
            } else {
                beginSending(m.id)
            }
        }
    }

    private suspend fun beginSending(memoryId: String) {
        val m = dao.memory(memoryId) ?: return
        val (opened, total) = sender.progress(memoryId)
        sending.value = SendingState(memoryId, m.name, sender.next(memoryId), opened, total)
        refreshMode()
    }

    fun sendNext() {
        val s = sending.value ?: return
        val r = s.next ?: return finishSending()
        sending.value = s.copy(busy = true, error = null)
        lifecycleScope.launch {
            try {
                sender.open(r)
                val (opened, total) = sender.progress(s.memoryId)
                sending.value = s.copy(next = sender.next(s.memoryId), opened = opened, total = total, busy = false)
            } catch (e: Exception) {
                sending.value = s.copy(busy = false, error = "Couldn't create the link. Check your internet and try again.")
            }
        }
    }

    fun finishSending() {
        sending.value = null
        forced = false
        refreshMode()
    }

    fun dismissHandle() {
        forced = false
        userPanel = null
        refreshMode()
    }

    // ---- handle position ----

    private var dragX = 0
    private var dragY = 0

    fun dragHandle(dx: Float, dy: Float) {
        val v = small ?: return
        val p = v.layoutParams as? WindowManager.LayoutParams ?: return
        if (p.gravity != (Gravity.TOP or Gravity.START)) {
            val (x, y) = handleOrigin()
            dragX = x; dragY = y
            p.gravity = Gravity.TOP or Gravity.START
        }
        dragX = (dragX + dx).toInt()
        dragY = (dragY + dy).toInt().coerceIn(dp(80), screenH() - dp(160))
        p.x = dragX; p.y = dragY
        wm.updateViewLayout(v, p)
    }

    /** Snaps to whichever side is closer, like chat heads. */
    fun dropHandle() {
        val side = if (dragX + dp(22) < screenW() / 2) 0 else 1
        settings.setHandlePosition(side, dragY)
        applyWindow(mode.value)
    }

    private fun handleOrigin(): Pair<Int, Int> {
        val (side, y) = settings.handlePosition() ?: (1 to (screenH() * 0.62f).toInt())
        val x = if (side == 0) dp(MARGIN_DP) else screenW() - dp(MARGIN_DP) - dp(HANDLE_DP)
        return x to y
    }

    // ---- windows ----
    //
    // Two long-lived windows: a small one (handle, pill, send card) that wraps its content, and a full-screen
    // panel (picker, review) created once and then only shown or hidden. Resizing one window between the two
    // shapes left stale frames on screen and rebuilt the UI each time.

    private var small: View? = null
    private var panel: View? = null
    private val hostOf = HashMap<View, OverlayHost>()

    /**
     * The small window (button, pill, send card) stays attached; it is only made invisible and untouchable while
     * the panel is open. The full-screen panel exists only while open and is removed when it closes: a
     * full-screen layer left over a live camera preview, even transparent, can make the GPU blend every frame.
     */
    private fun applyWindow(m: OverlayMode) {
        if (m == OverlayMode.HIDDEN) return removeView()
        if (isFullScreen(m)) {
            small?.let { wm.updateViewLayout(it, smallParams(m).apply { alpha = 0f; flags = flags or NOT_TOUCHABLE }) }
            if (panel == null) panel = createView(panelContent = true).also { wm.addView(it, panelParams()) }
        } else {
            closePanelWindow()
            val v = small ?: createView(panelContent = false).also { small = it; wm.addView(it, smallParams(m)) }
            wm.updateViewLayout(v, smallParams(m))
        }
        attachedMode = m
    }

    private fun closePanelWindow() {
        val p = panel ?: return
        runCatching { wm.removeView(p) }
        hostOf.remove(p)?.destroy()
        panel = null
    }

    private fun isFullScreen(m: OverlayMode) = m == OverlayMode.PICKER || m == OverlayMode.REVIEW

    private fun panelParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE }

    private fun smallParams(m: OverlayMode): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        )
        if (m == OverlayMode.SENDING) {
            // Full width at the top of the screen, so it never covers WhatsApp's message box or send button.
            p.width = WindowManager.LayoutParams.MATCH_PARENT
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.y = dp(56)
        } else {
            val (side, y) = settings.handlePosition() ?: (1 to (screenH() * 0.62f).toInt())
            p.gravity = Gravity.TOP or (if (side == 0) Gravity.START else Gravity.END)
            p.x = dp(MARGIN_DP)
            p.y = y
        }
        return p
    }

    private fun createView(panelContent: Boolean): View {
        val h = OverlayHost()
        val compose = ComposeView(this).apply {
            setContent { SenduTheme { if (panelContent) OverlayPanel(this@OverlayService) else OverlaySmall(this@OverlayService) } }
        }
        // Overlay windows have no Activity to handle Back, so the panel catches it: Back closes the picker/review.
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) closePanel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        root.addView(compose)
        h.attach(root)
        hostOf[root] = h
        return root
    }

    private fun removeView() {
        closePanelWindow()
        small?.let { v -> runCatching { wm.removeView(v) }; hostOf.remove(v)?.destroy() }
        small = null
        attachedMode = null
    }

    private fun stopEverything() {
        removeView()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    suspend fun thumbnail(item: ItemEntity) = live.value?.let { thumbs.load(it, item) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun screenW() = resources.displayMetrics.widthPixels
    private fun screenH() = resources.displayMetrics.heightPixels

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Camera button", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Shows while the Sendu button is available on your camera"
                    setShowBadge(false)
                },
            )
        }
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sendu)
            .setContentTitle("Sendu button is on")
            .setContentText("Swipe up the green button on your camera to start a memory")
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Turn off", stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
    }

    companion object {
        const val ACTION_SHOW = "app.sendu.overlay.SHOW"
        const val ACTION_SEND = "app.sendu.overlay.SEND"
        const val ACTION_STOP = "app.sendu.overlay.STOP"
        const val ACTION_WATCH = "app.sendu.overlay.WATCH"
        const val EXTRA_MEMORY_ID = "memoryId"
        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 3
        private const val POLL_MS = 750L
        private const val IDLE_POLL_MS = 3_000L
        private const val HOT_POLL_MS = 2_000L
        private const val ACCESS_RECHECK_MS = 15_000L
        const val HANDLE_DP = 48
        private const val MARGIN_DP = 12
        private const val NOT_FOCUSABLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        private const val NOT_TOUCHABLE = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        fun canShow(context: Context) = AndroidSettings.canDrawOverlays(context)

        fun start(context: Context, action: String, memoryId: String? = null) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, OverlayService::class.java).setAction(action).apply { memoryId?.let { putExtra(EXTRA_MEMORY_ID, it) } },
            )
        }
    }
}
