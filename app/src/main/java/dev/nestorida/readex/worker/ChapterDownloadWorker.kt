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
import dev.nestorida.readex.data.repository.DownloadScheduler
import java.util.concurrent.TimeUnit

class ChapterDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? ReadexApp)?.container ?: return Result.failure()
        val isFinalAttempt = runAttemptCount >= MAX_AUTO_RETRIES
        val shouldRetry = container.downloadRepository.processQueuedDownloads(isFinalAttempt = isFinalAttempt)
        return if (shouldRetry && !isFinalAttempt) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val MAX_AUTO_RETRIES = 3
        private const val UNIQUE_WORK_MANUAL = "readex_chapter_downloads_manual"
        private const val UNIQUE_WORK_WIFI = "readex_chapter_downloads_wifi"

        fun enqueue(context: Context, requireUnmetered: Boolean) {
            val networkType = if (requireUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED
            val workName = if (requireUnmetered) UNIQUE_WORK_WIFI else UNIQUE_WORK_MANUAL
            val request = OneTimeWorkRequestBuilder<ChapterDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(networkType)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(workName, ExistingWorkPolicy.KEEP, request)
        }
    }
}

class WorkManagerDownloadScheduler(private val context: Context) : DownloadScheduler {
    override fun scheduleQueue(requireUnmetered: Boolean) {
        ChapterDownloadWorker.enqueue(context, requireUnmetered = requireUnmetered)
    }
}
