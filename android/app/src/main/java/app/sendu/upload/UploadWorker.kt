package app.sendu.upload

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import app.sendu.data.MemoryStatus
import app.sendu.data.SenduDao
import app.sendu.device.Heat
import app.sendu.device.ThermalGuard

@HiltWorker
class UploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: MemorySync,
    private val scheduler: UploadScheduler,
    private val thermal: ThermalGuard,
    private val dao: SenduDao,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val memoryId = inputData.getString(KEY_MEMORY_ID) ?: return Result.failure()
        // The radio and encryption add heat. Hot: always wait. Warm: wait unless the memory has ended and the
        // user is waiting to share. Rescheduling (not retry) so cooling-off never uses up retry attempts.
        val heat = thermal.refresh()
        val ended = dao.memory(memoryId)?.status == MemoryStatus.ENDED
        if (heat == Heat.HOT || (heat == Heat.WARM && !ended)) {
            scheduler.scheduleAt(memoryId, System.currentTimeMillis() + COOL_DOWN_MS)
            return Result.success()
        }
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
        private const val COOL_DOWN_MS = 2 * 60_000L
    }
}
