package app.sendu.upload

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class UploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: MemorySync,
    private val scheduler: UploadScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val memoryId = inputData.getString(KEY_MEMORY_ID) ?: return Result.failure()
        return try {
            sync.sync(memoryId).nextRunAtMs?.let { scheduler.scheduleAt(memoryId, it) }
            Result.success()
        } catch (e: Exception) {
            if (MemorySync.isRetryable(e) && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_MEMORY_ID = "memoryId"
        private const val MAX_ATTEMPTS = 12
    }
}
