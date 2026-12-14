package dev.nestorida.readex.data.repository

import dev.nestorida.readex.data.local.db.DeletedChapterTombstoneEntity
import dev.nestorida.readex.data.local.db.DownloadDao
import dev.nestorida.readex.data.local.db.DownloadRecordEntity
import dev.nestorida.readex.data.local.db.LibraryDao
import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.storage.DownloadStorage
import dev.nestorida.readex.data.local.storage.FolderAccessException
import dev.nestorida.readex.data.local.storage.FolderAccessState
import dev.nestorida.readex.data.remote.AtHomePageLoader
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.DownloadItem
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.rules.CbzArchive
import dev.nestorida.readex.domain.rules.CbzLocation
import dev.nestorida.readex.domain.rules.CbzNaming
import dev.nestorida.readex.domain.rules.CbzPageInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

interface DownloadScheduler {
    fun scheduleQueue(requireUnmetered: Boolean)
}

interface ChapterDownloadFetcher {
    suspend fun getChapterManifest(chapterId: String): ChapterManifest
    suspend fun fetchPageBytes(url: String, forceReload: Boolean = false): ByteArray
}

class MangaDexChapterDownloadFetcher(
    private val api: MangaDexApi,
    private val pageLoader: AtHomePageLoader,
) : ChapterDownloadFetcher {
    override suspend fun getChapterManifest(chapterId: String): ChapterManifest =
        api.getChapterManifest(chapterId)

    override suspend fun fetchPageBytes(url: String, forceReload: Boolean): ByteArray =
        pageLoader.fetchPageBytes(url, forceReload)
}

sealed interface EnqueueDownloadResult {
    data class Queued(val overQuotaWarning: Boolean = false) : EnqueueDownloadResult
    data object AlreadyCompleted : EnqueueDownloadResult
    data object AlreadyQueued : EnqueueDownloadResult
    data object NeedsFolder : EnqueueDownloadResult
    data class Blocked(val reason: String) : EnqueueDownloadResult
    data object SkippedTombstoned : EnqueueDownloadResult
}

data class DeleteReadResult(
    val deletedCount: Int,
    val freedBytes: Long,
)

class DownloadRepository(
    private val downloadDao: DownloadDao,
    private val readingProgressDao: ReadingProgressDao,
    private val libraryDao: LibraryDao,
    private val storage: DownloadStorage,
    private val fetcher: ChapterDownloadFetcher,
    private val preferencesFlow: Flow<AppPreferences>,
    private val scheduler: DownloadScheduler = object : DownloadScheduler {
        override fun scheduleQueue(requireUnmetered: Boolean) = Unit
    },
    private val isNetworkMetered: () -> Boolean = { false },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val processMutex = Mutex()
    private val enqueueMutex = Mutex()
    private val inFlightJobs = ConcurrentHashMap<String, Job>()

    fun observeAllDownloads(): Flow<List<DownloadItem>> =
        downloadDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeDownloadsForManga(mangaId: String): Flow<Map<String, DownloadItem>> =
        downloadDao.observeByManga(mangaId).map { list ->
            list.associate { it.chapterId to it.toDomain() }
        }

    fun observeCompletedBytes(): Flow<Long> = downloadDao.observeTotalBytes()

    fun observeReadChapterIds(ownerId: String?): Flow<Set<String>> {
        val localFinished = readingProgressDao.observeFinishedChapterIds()
        val remoteRead = if (ownerId.isNullOrBlank()) {
            flowOf(emptyList())
        } else {
            libraryDao.observeAllReadMarkers(ownerId)
        }
        return combine(localFinished, remoteRead) { local, remote ->
            (local + remote).toSet()
        }
    }

    fun observeFinishedChaptersForManga(mangaId: String): Flow<Set<String>> =
        readingProgressDao.observeFinishedChapterIdsForManga(mangaId).map { it.toSet() }

    fun checkFolderAccess(storageFolderUri: String): FolderAccessState =
        storage.checkFolderAccess(storageFolderUri)

    fun formatFolderDisplayName(storageFolderUri: String): String =
        storage.formatFolderDisplayName(storageFolderUri)

    suspend fun getCompletedDownload(chapterId: String): DownloadItem? = withContext(Dispatchers.IO) {
        downloadDao.getByChapterId(chapterId)
            ?.takeIf { DownloadState.fromDb(it.state) == DownloadState.COMPLETED }
            ?.toDomain()
    }

    suspend fun enqueueManualDownload(
        manga: Manga,
        chapter: Chapter,
    ): EnqueueDownloadResult = enqueueDownload(manga = manga, chapter = chapter, isAutomatic = false)

    suspend fun enqueueAutomaticDownload(
        manga: Manga,
        chapter: Chapter,
    ): EnqueueDownloadResult = enqueueDownload(manga = manga, chapter = chapter, isAutomatic = true)

    private suspend fun enqueueDownload(
        manga: Manga,
        chapter: Chapter,
        isAutomatic: Boolean,
    ): EnqueueDownloadResult = withContext(Dispatchers.IO) {
        enqueueMutex.withLock {
            enqueueDownloadLocked(manga, chapter, isAutomatic)
        }
    }

    private suspend fun enqueueDownloadLocked(
        manga: Manga,
        chapter: Chapter,
        isAutomatic: Boolean,
    ): EnqueueDownloadResult {
        if (!ContentRating.isPermitted(manga.contentRating.apiValue)) {
            return EnqueueDownloadResult.Blocked("Pornographic titles cannot be downloaded.")
        }
        if (chapter.isExternal) {
            return EnqueueDownloadResult.Blocked("Externally hosted chapters cannot be downloaded.")
        }
        if (isAutomatic && downloadDao.isTombstoned(chapter.id)) {
            return EnqueueDownloadResult.SkippedTombstoned
        }

        val prefs = preferencesFlow.first()
        when (storage.checkFolderAccess(prefs.storageFolderUri)) {
            FolderAccessState.NotConfigured -> return EnqueueDownloadResult.NeedsFolder
            is FolderAccessState.PermissionLost -> return EnqueueDownloadResult.NeedsFolder
            is FolderAccessState.Ready -> Unit
        }

        val existing = downloadDao.getByChapterId(chapter.id)
        var keepExistingProgress = false
        if (existing != null) {
            when (DownloadState.fromDb(existing.state)) {
                DownloadState.COMPLETED -> {
                    val uri = existing.documentUri.orEmpty()
                    if (uri.isNotBlank() && storage.exists(uri)) {
                        return EnqueueDownloadResult.AlreadyCompleted
                    }
                    // Externally deleted CBZ: reset progress to 0 instead of showing 100% while queued.
                    storage.deleteReaderCache(chapter.id)
                }
                DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                    if (!isAutomatic) {
                        scheduler.scheduleQueue(requireUnmetered = false)
                    }
                    return EnqueueDownloadResult.AlreadyQueued
                }
                DownloadState.PAUSED -> {
                    if (isAutomatic) {
                        return EnqueueDownloadResult.Blocked("Paused by user")
                    }
                    keepExistingProgress = true
                }
                DownloadState.FAILED -> {
                    if (isAutomatic) {
                        return EnqueueDownloadResult.Blocked(existing.errorMessage ?: "Download failed")
                    }
                    keepExistingProgress = true
                }
                else -> keepExistingProgress = true
            }
        }

        val usedBytes = downloadDao.getTotalCompletedBytes()
        val quotaBytes = prefs.storageQuotaMb.toLong() * BYTES_PER_MB
        val overQuota = usedBytes >= quotaBytes

        if (isAutomatic && overQuota) {
            val location = resolveLocation(manga.title, chapter)
            downloadDao.upsert(
                DownloadRecordEntity(
                    chapterId = chapter.id,
                    mangaId = manga.id,
                    mangaTitle = manga.title,
                    chapterLabel = chapter.displayLabel,
                    languageCode = chapter.languageCode,
                    relativePath = location.relativePath,
                    documentUri = null,
                    sizeBytes = 0L,
                    pageCount = chapter.pagesCount.coerceAtLeast(0),
                    state = DownloadState.PAUSED_QUOTA.dbValue,
                    updatedAt = nowMillis(),
                    downloadedPages = if (keepExistingProgress) existing?.downloadedPages ?: 0 else 0,
                    errorMessage = quotaMessage(usedBytes, prefs.storageQuotaMb),
                    scanlationGroup = chapter.scanlationGroup,
                    coverUrl = manga.coverUrl,
                    volume = chapter.volume,
                    chapterNumber = chapter.chapter,
                    isAutomatic = true,
                ),
            )
            return EnqueueDownloadResult.Blocked(quotaMessage(usedBytes, prefs.storageQuotaMb))
        }

        // Manual re-download clears any prior deliberate-delete tombstone.
        if (!isAutomatic) {
            downloadDao.deleteTombstone(chapter.id)
        }

        val location = resolveLocation(manga.title, chapter)
        downloadDao.upsert(
            DownloadRecordEntity(
                chapterId = chapter.id,
                mangaId = manga.id,
                mangaTitle = manga.title,
                chapterLabel = chapter.displayLabel,
                languageCode = chapter.languageCode,
                relativePath = location.relativePath,
                documentUri = null,
                sizeBytes = 0L,
                pageCount = chapter.pagesCount.coerceAtLeast(if (keepExistingProgress) existing?.pageCount ?: 0 else 0),
                state = DownloadState.QUEUED.dbValue,
                updatedAt = nowMillis(),
                downloadedPages = if (keepExistingProgress) existing?.downloadedPages ?: 0 else 0,
                errorMessage = null,
                scanlationGroup = chapter.scanlationGroup,
                coverUrl = manga.coverUrl,
                volume = chapter.volume,
                chapterNumber = chapter.chapter,
                isAutomatic = isAutomatic,
            ),
        )
        scheduler.scheduleQueue(requireUnmetered = isAutomatic && prefs.wifiOnlyDownloads)
        return EnqueueDownloadResult.Queued(overQuotaWarning = overQuota)
    }

    suspend fun pauseDownload(chapterId: String) = withContext(Dispatchers.IO) {
        val current = downloadDao.getByChapterId(chapterId) ?: return@withContext
        val state = DownloadState.fromDb(current.state)
        if (state == DownloadState.QUEUED || state == DownloadState.DOWNLOADING) {
            downloadDao.updateState(
                chapterId = chapterId,
                state = DownloadState.PAUSED.dbValue,
                errorMessage = "Paused by user",
                updatedAt = nowMillis(),
            )
            inFlightJobs[chapterId]?.cancel(CancellationException("Paused by user"))
        }
    }

    suspend fun resumeDownload(chapterId: String): EnqueueDownloadResult = withContext(Dispatchers.IO) {
        val current = downloadDao.getByChapterId(chapterId)
            ?: return@withContext EnqueueDownloadResult.Blocked("Download no longer exists.")
        val prefs = preferencesFlow.first()
        when (storage.checkFolderAccess(prefs.storageFolderUri)) {
            FolderAccessState.NotConfigured, is FolderAccessState.PermissionLost -> {
                downloadDao.updateState(
                    chapterId = chapterId,
                    state = DownloadState.PAUSED_FOLDER.dbValue,
                    errorMessage = "Folder access lost. Choose your download folder again.",
                    updatedAt = nowMillis(),
                )
                return@withContext EnqueueDownloadResult.NeedsFolder
            }
            is FolderAccessState.Ready -> Unit
        }
        val usedBytes = downloadDao.getTotalCompletedBytes()
        val quotaBytes = prefs.storageQuotaMb.toLong() * BYTES_PER_MB
        val overQuota = usedBytes >= quotaBytes

        // Resuming explicitly converts to manual priority so the user can proceed past quota with a warning.
        downloadDao.upsert(
            current.copy(
                state = DownloadState.QUEUED.dbValue,
                errorMessage = null,
                isAutomatic = false,
                updatedAt = nowMillis(),
            ),
        )
        scheduler.scheduleQueue(requireUnmetered = false)
        EnqueueDownloadResult.Queued(overQuotaWarning = overQuota)
    }

    suspend fun cancelDownload(chapterId: String) = withContext(Dispatchers.IO) {
        downloadDao.delete(chapterId)
        inFlightJobs[chapterId]?.cancel(CancellationException("Cancelled by user"))
        storage.deleteStaging(chapterId)
    }

    suspend fun deleteDownload(chapterId: String, recordTombstone: Boolean = true) = withContext(Dispatchers.IO) {
        val existing = downloadDao.getByChapterId(chapterId)
        if (existing != null) {
            existing.documentUri?.takeIf { it.isNotBlank() }?.let { uri ->
                storage.deleteDocument(uri)
            }
            downloadDao.delete(chapterId)
            if (recordTombstone) {
                downloadDao.upsertTombstone(
                    DeletedChapterTombstoneEntity(
                        chapterId = chapterId,
                        mangaId = existing.mangaId,
                        deletedAt = nowMillis(),
                    ),
                )
            }
        }
        storage.deleteStaging(chapterId)
        storage.deleteReaderCache(chapterId)
    }

    suspend fun deleteAllRead(ownerId: String?): DeleteReadResult = withContext(Dispatchers.IO) {
        val finishedIds = buildSet {
            addAll(readingProgressDao.getFinishedChapterIds())
            if (!ownerId.isNullOrBlank()) {
                addAll(libraryDao.getAllReadMarkers(ownerId))
            }
        }
        if (finishedIds.isEmpty()) return@withContext DeleteReadResult(0, 0L)

        val completed = downloadDao.getByState(DownloadState.COMPLETED.dbValue)
        var count = 0
        var freed = 0L
        for (item in completed) {
            if (item.chapterId in finishedIds) {
                item.documentUri?.takeIf { it.isNotBlank() }?.let { storage.deleteDocument(it) }
                downloadDao.delete(item.chapterId)
                storage.deleteStaging(item.chapterId)
                storage.deleteReaderCache(item.chapterId)
                downloadDao.upsertTombstone(
                    DeletedChapterTombstoneEntity(
                        chapterId = item.chapterId,
                        mangaId = item.mangaId,
                        deletedAt = nowMillis(),
                    ),
                )
                count++
                freed += item.sizeBytes.coerceAtLeast(0L)
            }
        }
        DeleteReadResult(deletedCount = count, freedBytes = freed)
    }

    /**
     * Reconciles Room state with SAF storage and cache staging.
     * Skips reconciling active downloads if the queue processor currently holds [processMutex].
     */
    suspend fun reconcileStorage() = withContext(Dispatchers.IO) {
        if (!processMutex.tryLock()) return@withContext
        try {
            val prefs = preferencesFlow.first()
            val folderState = storage.checkFolderAccess(prefs.storageFolderUri)
            val all = downloadDao.getAll()

            val activeIds = mutableSetOf<String>()
            var needsManualReschedule = false
            var needsAutoReschedule = false

            for (item in all) {
                val state = DownloadState.fromDb(item.state)
                when (state) {
                    DownloadState.DOWNLOADING -> {
                        downloadDao.updateState(
                            chapterId = item.chapterId,
                            state = DownloadState.QUEUED.dbValue,
                            errorMessage = null,
                            updatedAt = nowMillis(),
                        )
                        if (item.isAutomatic) needsAutoReschedule = true else needsManualReschedule = true
                        activeIds += item.chapterId
                    }
                    DownloadState.QUEUED -> {
                        activeIds += item.chapterId
                        if (item.isAutomatic) needsAutoReschedule = true else needsManualReschedule = true
                    }
                    DownloadState.PAUSED, DownloadState.PAUSED_QUOTA, DownloadState.PAUSED_FOLDER -> {
                        activeIds += item.chapterId
                    }
                    DownloadState.COMPLETED -> {
                        if (folderState is FolderAccessState.Ready) {
                            val uri = item.documentUri.orEmpty()
                            if (uri.isBlank() || !storage.exists(uri)) {
                                downloadDao.delete(item.chapterId)
                                storage.deleteReaderCache(item.chapterId)
                                downloadDao.upsertTombstone(
                                    DeletedChapterTombstoneEntity(
                                        chapterId = item.chapterId,
                                        mangaId = item.mangaId,
                                        deletedAt = nowMillis(),
                                    ),
                                )
                            }
                        }
                    }
                    DownloadState.FAILED -> {
                        activeIds += item.chapterId
                    }
                }
            }

            storage.cleanupOrphanStaging(activeIds)

            if (folderState is FolderAccessState.Ready) {
                if (needsManualReschedule) {
                    scheduler.scheduleQueue(requireUnmetered = false)
                } else if (needsAutoReschedule) {
                    scheduler.scheduleQueue(requireUnmetered = prefs.wifiOnlyDownloads)
                }
            }
        } finally {
            processMutex.unlock()
        }
    }

    /**
     * Called when the user picks or re-grants a SAF folder: automatically re-queues any downloads
     * that were paused due to missing folder permission.
     */
    suspend fun onFolderPermissionUpdated() = withContext(Dispatchers.IO) {
        val prefs = preferencesFlow.first()
        if (storage.checkFolderAccess(prefs.storageFolderUri) !is FolderAccessState.Ready) return@withContext
        val pausedForFolder = downloadDao.getByState(DownloadState.PAUSED_FOLDER.dbValue)
        if (pausedForFolder.isEmpty()) return@withContext
        var anyManual = false
        for (item in pausedForFolder) {
            downloadDao.updateState(
                chapterId = item.chapterId,
                state = DownloadState.QUEUED.dbValue,
                errorMessage = null,
                updatedAt = nowMillis(),
            )
            if (!item.isAutomatic) anyManual = true
        }
        scheduler.scheduleQueue(requireUnmetered = !anyManual && prefs.wifiOnlyDownloads)
    }

    /**
     * Sequentially processes all `QUEUED` downloads. Returns `true` if any automatic download
     * hit a transient network error and should be retried by WorkManager (when `!isFinalAttempt`).
     */
    suspend fun processQueuedDownloads(isFinalAttempt: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        processMutex.withLock {
            var shouldRetryTransient = false
            var needsUnmeteredReschedule = false
            val skippedThisRun = mutableSetOf<String>()
            while (true) {
                val prefs = preferencesFlow.first()
                val metered = isNetworkMetered()
                val queued = downloadDao.getByState(DownloadState.QUEUED.dbValue)
                    .filterNot { it.chapterId in skippedThisRun }
                if (queued.isEmpty()) break
                val next = queued.first()
                if (next.isAutomatic && prefs.wifiOnlyDownloads && metered) {
                    // Do not drain Wi-Fi-only automatic downloads when running on cellular.
                    skippedThisRun += next.chapterId
                    needsUnmeteredReschedule = true
                    continue
                }
                val retry = processSingleRecord(next, isFinalAttempt = isFinalAttempt)
                if (retry) {
                    shouldRetryTransient = true
                    skippedThisRun += next.chapterId
                }
            }
            if (needsUnmeteredReschedule) {
                scheduler.scheduleQueue(requireUnmetered = true)
            }
            shouldRetryTransient
        }
    }

    private suspend fun processSingleRecord(
        initial: DownloadRecordEntity,
        isFinalAttempt: Boolean,
    ): Boolean {
        val chapterId = initial.chapterId
        val prefs = preferencesFlow.first()

        // Verify folder permission before doing network work.
        if (storage.checkFolderAccess(prefs.storageFolderUri) !is FolderAccessState.Ready) {
            downloadDao.updateState(
                chapterId = chapterId,
                state = DownloadState.PAUSED_FOLDER.dbValue,
                errorMessage = "Folder access lost. Choose your download folder again.",
                updatedAt = nowMillis(),
            )
            return false
        }

        // Automatic downloads respect strict quota; manual downloads warn-only and proceed.
        val quotaBytes = prefs.storageQuotaMb.toLong() * BYTES_PER_MB
        if (initial.isAutomatic) {
            val usedBytes = downloadDao.getTotalCompletedBytes()
            if (usedBytes >= quotaBytes) {
                downloadDao.updateState(
                    chapterId = chapterId,
                    state = DownloadState.PAUSED_QUOTA.dbValue,
                    errorMessage = quotaMessage(usedBytes, prefs.storageQuotaMb),
                    updatedAt = nowMillis(),
                )
                return false
            }
        }

        // Re-check right before starting in case the user paused/cancelled while waiting in queue.
        val currentBeforeStart = downloadDao.getByChapterId(chapterId) ?: return false
        if (DownloadState.fromDb(currentBeforeStart.state) != DownloadState.QUEUED) return false

        downloadDao.updateState(
            chapterId = chapterId,
            state = DownloadState.DOWNLOADING.dbValue,
            errorMessage = null,
            updatedAt = nowMillis(),
        )

        var transientFailure = false
        val parentContext = currentCoroutineContext()
        try {
            coroutineScope {
                val chapterJob = launch {
                    runChapterDownload(chapterId, prefs, quotaBytes)
                }
                inFlightJobs[chapterId] = chapterJob
                try {
                    chapterJob.join()
                } finally {
                    inFlightJobs.remove(chapterId, chapterJob)
                }
            }
        } catch (e: CancellationException) {
            if (!parentContext.isActive) {
                // Worker itself was stopped by Android/WorkManager: persist QUEUED under NonCancellable!
                withContext(NonCancellable) {
                    val current = downloadDao.getByChapterId(chapterId)
                    if (current != null && DownloadState.fromDb(current.state) == DownloadState.DOWNLOADING) {
                        downloadDao.updateState(
                            chapterId = chapterId,
                            state = DownloadState.QUEUED.dbValue,
                            errorMessage = null,
                            updatedAt = nowMillis(),
                        )
                    }
                }
                throw e
            }
            // Otherwise, this was an explicit user pause or cancel — DB state is already PAUSED or deleted.
            if (downloadDao.getByChapterId(chapterId) == null) {
                storage.deleteStaging(chapterId)
            }
        } catch (e: FolderAccessException) {
            downloadDao.updateState(
                chapterId = chapterId,
                state = DownloadState.PAUSED_FOLDER.dbValue,
                errorMessage = e.message ?: "Folder permission lost. Choose folder again.",
                updatedAt = nowMillis(),
            )
        } catch (e: SerializationException) {
            val latest = downloadDao.getByChapterId(chapterId)
            if (latest != null && DownloadState.fromDb(latest.state) == DownloadState.DOWNLOADING) {
                downloadDao.updateState(
                    chapterId = chapterId,
                    state = DownloadState.FAILED.dbValue,
                    errorMessage = "Unexpected response from MangaDex. Tap retry when connected.",
                    updatedAt = nowMillis(),
                )
            }
        } catch (e: IOException) {
            val latest = downloadDao.getByChapterId(chapterId)
            if (latest != null && DownloadState.fromDb(latest.state) == DownloadState.DOWNLOADING) {
                if (latest.isAutomatic && !isFinalAttempt) {
                    downloadDao.updateState(
                        chapterId = chapterId,
                        state = DownloadState.QUEUED.dbValue,
                        errorMessage = "Temporary network error — will retry automatically.",
                        updatedAt = nowMillis(),
                    )
                    transientFailure = true
                } else {
                    downloadDao.updateState(
                        chapterId = chapterId,
                        state = DownloadState.FAILED.dbValue,
                        errorMessage = e.message ?: "Download failed. Tap retry to continue.",
                        updatedAt = nowMillis(),
                    )
                }
            }
        }
        return transientFailure
    }

    private suspend fun runChapterDownload(
        chapterId: String,
        prefs: AppPreferences,
        quotaBytes: Long,
    ) {
        val stagingDir = storage.stagingDirFor(chapterId)
        val manifest = fetcher.getChapterManifest(chapterId)
        val totalPages = manifest.pageUrls.size
        if (totalPages == 0) {
            throw IOException("MangaDex returned zero pages for this chapter.")
        }

        val pageInputs = ArrayList<CbzPageInput>(totalPages)
        var completedCount = 0

        // Count already-staged valid pages first so UI immediately reflects resumed progress.
        for (idx in 0 until totalPages) {
            val stagedFile = stagedPageFile(stagingDir, idx)
            if (CbzArchive.isValidImageFile(stagedFile)) {
                completedCount++
            }
        }
        if (downloadDao.updateProgressIfDownloading(chapterId, completedCount, totalPages, nowMillis()) == 0) {
            return
        }

        for (idx in 0 until totalPages) {
            val latest = downloadDao.getByChapterId(chapterId)
            if (latest == null) {
                storage.deleteStaging(chapterId)
                return
            }
            if (DownloadState.fromDb(latest.state) != DownloadState.DOWNLOADING) {
                return
            }

            val targetFile = stagedPageFile(stagingDir, idx)
            if (!CbzArchive.isValidImageFile(targetFile)) {
                var bytes = fetcher.fetchPageBytes(manifest.pageUrls[idx], forceReload = false)
                if (!CbzArchive.isValidImageBytes(bytes)) {
                    bytes = fetcher.fetchPageBytes(manifest.pageUrls[idx], forceReload = true)
                }
                if (!CbzArchive.isValidImageBytes(bytes)) {
                    throw IOException("Page ${idx + 1} was not a valid image.")
                }
                val tmpPage = File(stagingDir, "${targetFile.name}.tmp")
                tmpPage.writeBytes(bytes)
                if (targetFile.exists()) targetFile.delete()
                if (!tmpPage.renameTo(targetFile)) {
                    tmpPage.copyTo(targetFile, overwrite = true)
                    tmpPage.delete()
                }
                completedCount++
                // Guarded update: never overwrites PAUSED/deleted back to DOWNLOADING!
                if (downloadDao.updateProgressIfDownloading(chapterId, completedCount, totalPages, nowMillis()) == 0) {
                    return
                }
            }
            pageInputs += CbzPageInput(index = idx, file = targetFile, sourceHint = manifest.pageUrls[idx])
        }

        val beforePublish = downloadDao.getByChapterId(chapterId)
        if (beforePublish == null) {
            storage.deleteStaging(chapterId)
            return
        }
        if (DownloadState.fromDb(beforePublish.state) != DownloadState.DOWNLOADING) {
            return
        }

        val cbzFile = File(stagingDir, "chapter.cbz.part")
        val built = CbzArchive.buildAndVerify(pages = pageInputs, targetFile = cbzFile)

        if (beforePublish.isAutomatic) {
            val usedBytes = downloadDao.getTotalCompletedBytes()
            if (usedBytes + built.sizeBytes > quotaBytes) {
                downloadDao.updateState(
                    chapterId = chapterId,
                    state = DownloadState.PAUSED_QUOTA.dbValue,
                    errorMessage = quotaMessage(usedBytes, prefs.storageQuotaMb),
                    updatedAt = nowMillis(),
                )
                return
            }
        }

        // Final check before writing to SAF so a last-second pause doesn't publish.
        val stillDownloading = downloadDao.getByChapterId(chapterId)
        if (stillDownloading == null || DownloadState.fromDb(stillDownloading.state) != DownloadState.DOWNLOADING) {
            return
        }

        val location = locationFromRelativePath(stillDownloading.relativePath)
        val published = storage.publishCbz(
            treeUriString = prefs.storageFolderUri,
            location = location,
            localCbzFile = built.archiveFile,
        )

        // Guard against a pause/cancel arriving while SAF was copying the CBZ.
        val afterPublish = downloadDao.getByChapterId(chapterId)
        if (afterPublish == null || DownloadState.fromDb(afterPublish.state) != DownloadState.DOWNLOADING) {
            storage.deleteDocument(published.documentUri)
            if (afterPublish == null) storage.deleteStaging(chapterId)
            return
        }

        downloadDao.upsert(
            afterPublish.copy(
                relativePath = published.relativePath,
                documentUri = published.documentUri,
                sizeBytes = published.sizeBytes,
                pageCount = built.pageCount,
                downloadedPages = built.pageCount,
                state = DownloadState.COMPLETED.dbValue,
                errorMessage = null,
                updatedAt = nowMillis(),
            ),
        )
        storage.deleteStaging(chapterId)
    }

    private suspend fun resolveLocation(mangaTitle: String, chapter: Chapter): CbzLocation {
        val existingPaths = downloadDao.getRelativePathsForManga(chapter.mangaId, chapter.id).toSet()
        return CbzNaming.buildUniqueLocation(
            mangaTitle = mangaTitle,
            chapter = chapter,
            existingRelativePaths = existingPaths,
        )
    }

    private fun locationFromRelativePath(relativePath: String): CbzLocation {
        val parts = relativePath.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 3) {
            CbzLocation(rootDir = parts[0], mangaDir = parts[1], fileName = parts.drop(2).joinToString("_"))
        } else {
            CbzLocation(
                rootDir = CbzNaming.ROOT_FOLDER,
                mangaDir = parts.getOrNull(0) ?: "Manga",
                fileName = parts.lastOrNull()?.takeIf { it.endsWith(".cbz") } ?: "Chapter.cbz",
            )
        }
    }

    private fun stagedPageFile(stagingDir: File, index: Int): File =
        File(stagingDir, "page_${index.toString().padStart(4, '0')}.img")

    private fun quotaMessage(usedBytes: Long, quotaMb: Int): String {
        val usedMb = "%.1f".format(usedBytes / (1024.0 * 1024.0))
        return "Storage limit reached ($usedMb / $quotaMb MB). Free space or raise limit in Rules."
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
    }
}

private fun DownloadRecordEntity.toDomain() = DownloadItem(
    chapterId = chapterId,
    mangaId = mangaId,
    mangaTitle = mangaTitle,
    coverUrl = coverUrl,
    chapterLabel = chapterLabel,
    volume = volume,
    chapterNumber = chapterNumber,
    languageCode = languageCode,
    scanlationGroup = scanlationGroup,
    relativePath = relativePath,
    documentUri = documentUri,
    sizeBytes = sizeBytes,
    pageCount = pageCount,
    downloadedPages = downloadedPages,
    state = DownloadState.fromDb(state),
    errorMessage = errorMessage,
    isAutomatic = isAutomatic,
    updatedAt = updatedAt,
)
