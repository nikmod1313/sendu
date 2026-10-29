package app.sendu.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sendu.auth.AccountManager
import app.sendu.capture.BufferFiles
import app.sendu.capture.ThumbnailLoader
import app.sendu.data.RecipientDao
import app.sendu.data.RecipientEntity
import app.sendu.send.SendCoordinator
import app.sendu.overlay.OverlayService
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import app.sendu.capture.MemoryController
import app.sendu.crypto.Ad
import app.sendu.crypto.SenduCrypto
import app.sendu.data.ItemEntity
import app.sendu.data.MemoryEntity
import app.sendu.data.MemorySummary
import app.sendu.data.SenduDao
import app.sendu.settings.BufferMode
import app.sendu.settings.Settings
import app.sendu.share.ShareManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

sealed interface ShareState {
    data object Idle : ShareState
    data object Preparing : ShareState
    data class Failed(val message: String) : ShareState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val dao: SenduDao,
    private val controller: MemoryController,
    private val crypto: SenduCrypto,
    private val files: BufferFiles,
    private val shareManager: ShareManager,
    val settings: Settings,
    val account: AccountManager,
    private val thumbs: ThumbnailLoader,
    private val recipientDao: RecipientDao,
    private val sender: SendCoordinator,
    @ApplicationContext private val appContext: Context,
    private val server: app.sendu.settings.ServerConfig,
) : ViewModel() {

    fun recipients(memoryId: String): Flow<List<RecipientEntity>> = recipientDao.observeRecipients(memoryId)

    /** Opens that person's WhatsApp chat with the link typed in (the user taps send). */
    fun openChat(r: RecipientEntity) = viewModelScope.launch {
        runCatching { sender.open(r) }
            .onFailure { _share.value = ShareState.Failed("Couldn't create the link. Check your internet connection and try again.") }
    }


    val live: StateFlow<MemoryEntity?> = dao.observeLiveMemory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val liveItems: StateFlow<List<ItemEntity>> = dao.observeLiveMemory()
        .flatMapLatest { m -> if (m == null) flowOf(emptyList()) else dao.observeItems(m.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memories: StateFlow<List<MemorySummary>> = dao.observeMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun memory(id: String): Flow<MemoryEntity?> = dao.observeMemory(id)
    fun items(id: String): Flow<List<ItemEntity>> = dao.observeItems(id)

    private val _share = MutableStateFlow<ShareState>(ShareState.Idle)
    val share: StateFlow<ShareState> = _share

    fun defaultName(): String = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date())

    fun start(name: String, then: () -> Unit) = viewModelScope.launch {
        controller.start(name)
        then()
    }

    fun end(memoryId: String) = viewModelScope.launch { controller.end(memoryId) }

    fun remove(itemId: String) = viewModelScope.launch { controller.removeItem(itemId) }

    fun resumeIfLive() = viewModelScope.launch { if (dao.liveMemory() != null) controller.ensureServiceRunning() }

    fun shareToWhatsApp(memoryId: String) = viewModelScope.launch {
        _share.value = ShareState.Preparing
        _share.value = try {
            shareManager.launch(shareManager.prepare(memoryId))
            ShareState.Idle
        } catch (e: Exception) {
            ShareState.Failed("Couldn't create the link. Check your internet connection and try again.")
        }
    }

    suspend fun link(memoryId: String): String? = runCatching {
        withContext(Dispatchers.IO) { controller.shareLink(dao.memory(memoryId)!!) }
    }.getOrNull()

    fun delete(memoryId: String, then: () -> Unit) = viewModelScope.launch {
        runCatching { controller.delete(memoryId) }
            .onSuccess { then() }
            .onFailure { _share.value = ShareState.Failed("Couldn't delete from the server. Check your connection and try again.") }
    }

    fun clearShareError() {
        _share.value = ShareState.Idle
    }

    fun signOut(then: () -> Unit) = viewModelScope.launch {
        account.signOut()
        then()
    }

    fun deleteAccount(then: () -> Unit, onError: (String) -> Unit) = viewModelScope.launch {
        runCatching { account.deleteAccount() }
            .onSuccess { then() }
            .onFailure { onError("Couldn't delete your account. Check your connection and try again.") }
    }

    fun serverAddress(): String = server.override() ?: ""

    /** Saves the server address and retries waiting uploads. Returns false if it isn't a valid address. */
    fun setServerAddress(raw: String): Boolean {
        val ok = server.set(raw)
        if (ok) viewModelScope.launch { controller.retryAllUploads() }
        return ok
    }

    fun setAutoDetect(on: Boolean) {
        settings.setAutoDetect(on)
        if (on) OverlayService.start(appContext, OverlayService.ACTION_WATCH)
    }

    fun setBufferMode(m: BufferMode) = settings.setBufferMode(m)
    fun setAutoEndHours(h: Int) = settings.setAutoEndHours(h)

    suspend fun thumbnail(memory: MemoryEntity, item: ItemEntity): Bitmap? = thumbs.load(memory, item)
}
