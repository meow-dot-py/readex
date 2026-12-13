package dev.nestorida.readex.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.nestorida.readex.ReadexApp
import dev.nestorida.readex.data.remote.SessionExpiredException
import dev.nestorida.readex.data.repository.SyncScheduler
import java.io.IOException
import java.util.concurrent.TimeUnit

class LibrarySyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as? ReadexApp)?.container ?: return Result.failure()
        return try {
            container.accountRepository.initialize()
            val owner = container.accountRepository.identity.value ?: return Result.success()
            container.accountRepository.flushPending(owner.id)
            Result.success()
        } catch (_: SessionExpiredException) {
            // Retrying cannot help; the queued changes wait until the account reconnects.
            Result.success()
        } catch (_: IOException) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "readex_library_sync_flush"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

class WorkManagerSyncScheduler(private val context: Context) : SyncScheduler {
    override fun scheduleLibraryFlush() {
        LibrarySyncWorker.enqueue(context)
    }
}
