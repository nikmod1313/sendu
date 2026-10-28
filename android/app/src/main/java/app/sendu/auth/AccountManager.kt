package app.sendu.auth

import android.content.Context
import androidx.work.WorkManager
import app.sendu.BuildConfig
import app.sendu.capture.CaptureService
import app.sendu.data.SenduDatabase
import app.sendu.capture.BufferFiles
import app.sendu.net.SenduApi
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Sign-in state, sign out and account deletion. Dev builds (no Firebase config) are always "signed in". */
class AccountManager(
    private val context: Context,
    private val api: SenduApi,
    private val db: SenduDatabase,
    private val files: BufferFiles,
) {
    val usesFirebase = BuildConfig.FIREBASE_AUTH

    fun isSignedIn(): Boolean = !usesFirebase || FirebaseAuth.getInstance().currentUser != null

    fun phoneNumber(): String? = if (usesFirebase) FirebaseAuth.getInstance().currentUser?.phoneNumber else null

    /** Signing out ends any live memory and wipes this phone's Sendu data: keys and buffers belong to the account. */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        wipeLocal()
        if (usesFirebase) FirebaseAuth.getInstance().signOut()
    }

    /** Deletes every memory on the server (all links stop working), then the account, then local data. */
    suspend fun deleteAccount() = withContext(Dispatchers.IO) {
        val r = api.deleteAccount()
        if (!r.isSuccessful) throw IOException("delete account failed: ${r.code()}")
        wipeLocal()
        if (usesFirebase) {
            // Firebase may ask for a recent login before deleting the user; the server side is already gone.
            runCatching { FirebaseAuth.getInstance().currentUser?.delete()?.await() }
            FirebaseAuth.getInstance().signOut()
        }
    }

    private fun wipeLocal() {
        context.stopService(android.content.Intent(context, CaptureService::class.java))
        WorkManager.getInstance(context).cancelAllWork()
        db.clearAllTables()
        File(context.filesDir, "buffer").deleteRecursively()
        files.clearTemp()
    }
}
