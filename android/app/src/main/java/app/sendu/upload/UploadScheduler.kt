package app.sendu.upload

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * One unique upload chain per memory. A run covers every item due at that moment and schedules the next run
 * itself, so we only ever need the earliest pending run.
 */
class UploadScheduler(context: Context) {
    private val wm = WorkManager.getInstance(context)

    /** Upload whatever is due now (End, removals). */
    suspend fun flushNow(memoryId: String) = enqueue(memoryId, 0L)

    /** Make sure a run happens no later than [atMs]. */
    suspend fun scheduleAt(memoryId: String, atMs: Long) {
        if (atMs == Long.MAX_VALUE) return // manual buffer: wait for End
        enqueue(memoryId, maxOf(0L, atMs - System.currentTimeMillis()))
    }

    fun cancel(memoryId: String) {
        wm.cancelUniqueWork(name(memoryId))
    }

    private suspend fun enqueue(memoryId: String, delayMs: Long) = withContext(Dispatchers.IO) {
        val infos = wm.getWorkInfosForUniqueWork(name(memoryId)).get()
        val at = System.currentTimeMillis() + delayMs
        // An earlier (or equal) pending run already covers this; it will reschedule for anything left.
        if (infos.any { it.state == WorkInfo.State.ENQUEUED && it.nextScheduleTimeMillis <= at }) return@withContext
        val running = infos.any { it.state == WorkInfo.State.RUNNING }
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(UploadWorker.KEY_MEMORY_ID to memoryId))
            .addTag(TAG)
            .build()
        // Never cancel a run mid-upload: queue behind it instead.
        val policy = if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        wm.enqueueUniqueWork(name(memoryId), policy, request)
    }

    companion object {
        const val TAG = "upload"
        fun name(memoryId: String) = "upload-$memoryId"
    }
}
