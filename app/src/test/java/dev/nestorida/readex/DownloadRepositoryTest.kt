package dev.nestorida.readex

import dev.nestorida.readex.data.local.db.CustomListEntity
import dev.nestorida.readex.data.local.db.DeletedChapterTombstoneEntity
import dev.nestorida.readex.data.local.db.DownloadDao
import dev.nestorida.readex.data.local.db.DownloadRecordEntity
import dev.nestorida.readex.data.local.db.LibraryDao
import dev.nestorida.readex.data.local.db.LibraryEntryEntity
import dev.nestorida.readex.data.local.db.PendingMutationEntity
import dev.nestorida.readex.data.local.db.ReadMarkerEntity
import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.db.ReadingProgressEntity
import dev.nestorida.readex.data.local.db.SeriesRuleEntity
import dev.nestorida.readex.data.local.storage.DownloadStorage
import dev.nestorida.readex.data.local.storage.FolderAccessState
import dev.nestorida.readex.data.local.storage.PublishedCbz
import dev.nestorida.readex.data.repository.ChapterDownloadFetcher
import dev.nestorida.readex.data.repository.DownloadRepository
import dev.nestorida.readex.data.repository.DownloadScheduler
import dev.nestorida.readex.data.repository.EnqueueDownloadResult
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.rules.CbzLocation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

class DownloadRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun manualDownloadWarnsWhenOverQuotaButStillCompletesAndAutoPauses() = runBlocking {
        val dao = InMemoryDownloadDao()
        val progressDao = InMemoryProgressDao()
        val storage = TempDownloadStorage(tempFolder.root)
        val fetcher = FakeFetcher()
        val prefs = MutableStateFlow(AppPreferences(storageFolderUri = "content://tree/test", storageQuotaMb = 50))
        val scheduler = RecordingScheduler()

        val repo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = progressDao,
            libraryDao = StubLibraryDao(),
            storage = storage,
            fetcher = fetcher,
            preferencesFlow = prefs,
            scheduler = scheduler,
        )

        // Pretend 60 MB is already used (above 50 MB quota).
        dao.upsert(
            DownloadRecordEntity(
                chapterId = "ch-existing",
                mangaId = "m1",
                mangaTitle = "Existing",
                chapterLabel = "Ch. 1",
                languageCode = "en",
                relativePath = "Readex/Existing/Ch 001 [EN].cbz",
                documentUri = storage.createFakePublished("existing.cbz").toURI().toString(),
                sizeBytes = 60L * 1024L * 1024L,
                pageCount = 10,
                state = DownloadState.COMPLETED.dbValue,
                updatedAt = 1L,
            ),
        )

        val manga = Manga(id = "m1", title = "Vagabond", coverUrl = "", contentRating = ContentRating.SAFE)
        val chAuto = sampleChapter("ch-auto", "2")
        val autoRes = repo.enqueueAutomaticDownload(manga, chAuto)
        assertTrue(autoRes is EnqueueDownloadResult.Blocked)
        assertEquals(DownloadState.PAUSED_QUOTA.dbValue, dao.getByChapterId("ch-auto")?.state)

        // Manual download should warn about quota but still queue & finish!
        val chManual = sampleChapter("ch-manual", "3")
        val manualRes = repo.enqueueManualDownload(manga, chManual)
        assertEquals(EnqueueDownloadResult.Queued(overQuotaWarning = true), manualRes)

        repo.processQueuedDownloads()
        val done = dao.getByChapterId("ch-manual")
        assertNotNull(done)
        assertEquals(DownloadState.COMPLETED.dbValue, done!!.state)
        assertEquals(3, done.pageCount)
        assertTrue(storage.exists(done.documentUri!!))
        // Staging folder must be cleaned after publish.
        assertFalse(File(storage.stagingRoot, "ch-manual").exists())
    }

    @Test
    fun interruptedDownloadResumesWithoutRedownloadingAlreadyStagedPages() = runBlocking {
        val dao = InMemoryDownloadDao()
        val storage = TempDownloadStorage(tempFolder.root)
        val fetcher = FakeFetcher(failOnUrl = "https://img/p2.jpg")
        val prefs = MutableStateFlow(AppPreferences(storageFolderUri = "content://tree/test"))

        val repo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = InMemoryProgressDao(),
            libraryDao = StubLibraryDao(),
            storage = storage,
            fetcher = fetcher,
            preferencesFlow = prefs,
        )

        val manga = Manga(id = "m1", title = "Dungeon Meshi", coverUrl = "")
        val ch = sampleChapter("ch-resume", "10")
        repo.enqueueManualDownload(manga, ch)

        // First pass downloads p1, then fails on p2.
        repo.processQueuedDownloads()
        val afterFail = dao.getByChapterId("ch-resume")!!
        assertEquals(DownloadState.FAILED.dbValue, afterFail.state)
        assertEquals(1, afterFail.downloadedPages)
        assertEquals(1, fetcher.fetchCounts["https://img/p1.jpg"])

        // Resume after network recovers: p1 must NOT be fetched again!
        fetcher.failOnUrl = null
        repo.resumeDownload("ch-resume")
        repo.processQueuedDownloads()

        val done = dao.getByChapterId("ch-resume")!!
        assertEquals(DownloadState.COMPLETED.dbValue, done.state)
        assertEquals(1, fetcher.fetchCounts["https://img/p1.jpg"])
        assertEquals(1, fetcher.fetchCounts["https://img/p3.jpg"])
    }

    @Test
    fun deleteAndDeleteAllReadRecordTombstonesAndManualRedownloadClearsTombstone() = runBlocking {
        val dao = InMemoryDownloadDao()
        val progressDao = InMemoryProgressDao()
        val storage = TempDownloadStorage(tempFolder.root)
        val fetcher = FakeFetcher()
        val prefs = MutableStateFlow(AppPreferences(storageFolderUri = "content://tree/test"))

        val repo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = progressDao,
            libraryDao = StubLibraryDao(),
            storage = storage,
            fetcher = fetcher,
            preferencesFlow = prefs,
        )

        val manga = Manga(id = "m1", title = "Frieren", coverUrl = "")
        val ch1 = sampleChapter("ch-1", "1")
        val ch2 = sampleChapter("ch-2", "2")
        repo.enqueueManualDownload(manga, ch1)
        repo.enqueueManualDownload(manga, ch2)
        repo.processQueuedDownloads()

        // Mark only ch-1 locally finished (no MangaDex account needed).
        progressDao.finishedIds.value = listOf("ch-1")
        val deleted = repo.deleteAllRead(ownerId = null)
        assertEquals(1, deleted.deletedCount)
        assertTrue(deleted.freedBytes > 0L)
        assertNull(dao.getByChapterId("ch-1"))
        assertNotNull(dao.getByChapterId("ch-2"))
        assertTrue(dao.isTombstoned("ch-1"))

        // Auto download must skip tombstoned ch-1, while manual download clears tombstone and succeeds.
        assertEquals(EnqueueDownloadResult.SkippedTombstoned, repo.enqueueAutomaticDownload(manga, ch1))
        val manualAgain = repo.enqueueManualDownload(manga, ch1)
        assertEquals(EnqueueDownloadResult.Queued(overQuotaWarning = false), manualAgain)
        assertFalse(dao.isTombstoned("ch-1"))
    }

    @Test
    fun reconcileCleansOrphanStagingAndRecoversStuckDownloadingRows() = runBlocking {
        val dao = InMemoryDownloadDao()
        val storage = TempDownloadStorage(tempFolder.root)
        val scheduler = RecordingScheduler()
        val prefs = MutableStateFlow(AppPreferences(storageFolderUri = "content://tree/test"))

        val orphanDir = storage.stagingDirFor("orphan-999")
        File(orphanDir, "partial.tmp").writeText("leftover")

        dao.upsert(
            DownloadRecordEntity(
                chapterId = "ch-interrupted",
                mangaId = "m1",
                mangaTitle = "Test",
                chapterLabel = "Ch. 4",
                languageCode = "en",
                relativePath = "Readex/Test/Ch 004 [EN].cbz",
                documentUri = null,
                sizeBytes = 0L,
                pageCount = 10,
                state = DownloadState.DOWNLOADING.dbValue,
                updatedAt = 1L,
                downloadedPages = 4,
            ),
        )
        val activeStaging = storage.stagingDirFor("ch-interrupted")
        File(activeStaging, "page_0000.img").writeBytes(CbzNamingAndArchiveTest.fakeJpeg(1))

        val repo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = InMemoryProgressDao(),
            libraryDao = StubLibraryDao(),
            storage = storage,
            fetcher = FakeFetcher(),
            preferencesFlow = prefs,
            scheduler = scheduler,
        )

        repo.reconcileStorage()
        assertFalse(orphanDir.exists())
        assertTrue(activeStaging.exists())
        assertEquals(DownloadState.QUEUED.dbValue, dao.getByChapterId("ch-interrupted")?.state)
        assertEquals(1, scheduler.calls.size)
    }

    @Test
    fun rejectsExternalChaptersAndMissingFolder() = runBlocking {
        val dao = InMemoryDownloadDao()
        val storage = TempDownloadStorage(tempFolder.root)
        val prefs = MutableStateFlow(AppPreferences(storageFolderUri = ""))
        val repo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = InMemoryProgressDao(),
            libraryDao = StubLibraryDao(),
            storage = storage,
            fetcher = FakeFetcher(),
            preferencesFlow = prefs,
        )
        val manga = Manga(id = "m1", title = "Test", coverUrl = "")
        val ext = sampleChapter("ch-ext", "5").copy(externalUrl = "https://mangaplus.shueisha.co.jp/1")
        assertTrue(repo.enqueueManualDownload(manga, ext) is EnqueueDownloadResult.Blocked)
        assertEquals(EnqueueDownloadResult.NeedsFolder, repo.enqueueManualDownload(manga, sampleChapter("ch-ok", "6")))
    }

    @Test
    fun pauseMidPageCancelsInFlightFetchAndStaysPausedUntilResumed() = runBlocking {
        val dao = InMemoryDownloadDao()
        val storage = TempDownloadStorage(tempFolder.root)
        val enteredPage2 = CompletableDeferred<Unit>()
        val releasePage2 = CompletableDeferred<Unit>()

        val blockingFetcher = object : ChapterDownloadFetcher {
            val counts = mutableMapOf<String, Int>()
            override suspend fun getChapterManifest(chapterId: String) = ChapterManifest(
                chapterId = chapterId,
                pageUrls = listOf("https://img/p1.jpg", "https://img/p2.jpg", "https://img/p3.jpg"),
            )

            override suspend fun fetchPageBytes(url: String, forceReload: Boolean): ByteArray {
                counts[url] = (counts[url] ?: 0) + 1
                if (url == "https://img/p2.jpg" && !releasePage2.isCompleted) {
                    enteredPage2.complete(Unit)
                    releasePage2.await()
                }
                return CbzNamingAndArchiveTest.fakeJpeg(counts[url] ?: 1)
            }
        }

        val prefs = MutableStateFlow(AppPreferences(storageFolderUri = "content://tree/test"))
        val repo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = InMemoryProgressDao(),
            libraryDao = StubLibraryDao(),
            storage = storage,
            fetcher = blockingFetcher,
            preferencesFlow = prefs,
        )

        val manga = Manga(id = "m1", title = "Vagabond", coverUrl = "")
        val ch = sampleChapter("ch-pause", "7")
        repo.enqueueManualDownload(manga, ch)

        val workerJob = async(Dispatchers.Default) { repo.processQueuedDownloads() }
        enteredPage2.await()

        // User taps Pause while page 2 is actively in-flight!
        repo.pauseDownload("ch-pause")
        workerJob.await()

        val paused = dao.getByChapterId("ch-pause")!!
        assertEquals(DownloadState.PAUSED.dbValue, paused.state)
        assertEquals(1, paused.downloadedPages)
        assertEquals(0, blockingFetcher.counts["https://img/p3.jpg"] ?: 0)

        // Now resume: p1 must NOT be fetched again, and chapter completes cleanly.
        releasePage2.complete(Unit)
        repo.resumeDownload("ch-pause")
        repo.processQueuedDownloads()

        val done = dao.getByChapterId("ch-pause")!!
        assertEquals(DownloadState.COMPLETED.dbValue, done.state)
        assertEquals(1, blockingFetcher.counts["https://img/p1.jpg"])
        assertEquals(1, blockingFetcher.counts["https://img/p3.jpg"])
    }

    private fun sampleChapter(id: String, num: String) = Chapter(
        id = id,
        mangaId = "m1",
        volume = null,
        chapter = num,
        title = null,
        languageCode = "en",
        scanlationGroup = "ScanTeam",
        externalUrl = null,
        pagesCount = 3,
        publishedAt = null,
    )

    private class RecordingScheduler : DownloadScheduler {
        val calls = mutableListOf<Boolean>()
        override fun scheduleQueue(requireUnmetered: Boolean) {
            calls += requireUnmetered
        }
    }

    private class FakeFetcher(var failOnUrl: String? = null) : ChapterDownloadFetcher {
        val fetchCounts = mutableMapOf<String, Int>()
        override suspend fun getChapterManifest(chapterId: String) = ChapterManifest(
            chapterId = chapterId,
            pageUrls = listOf("https://img/p1.jpg", "https://img/p2.jpg", "https://img/p3.jpg"),
        )

        override suspend fun fetchPageBytes(url: String, forceReload: Boolean): ByteArray {
            fetchCounts[url] = (fetchCounts[url] ?: 0) + 1
            if (url == failOnUrl) throw IOException("Simulated network drop")
            return CbzNamingAndArchiveTest.fakeJpeg(fetchCounts[url] ?: 1)
        }
    }

    private class TempDownloadStorage(root: File) : DownloadStorage {
        val stagingRoot = File(root, "staging").apply { mkdirs() }
        private val safRoot = File(root, "saf").apply { mkdirs() }

        fun createFakePublished(name: String): File = File(safRoot, name).apply { writeBytes(ByteArray(32) { 1 }) }

        override fun stagingDirFor(chapterId: String): File = File(stagingRoot, chapterId).apply { mkdirs() }
        override fun deleteStaging(chapterId: String) {
            File(stagingRoot, chapterId).deleteRecursively()
        }

        override fun cleanupOrphanStaging(activeChapterIds: Set<String>) {
            stagingRoot.listFiles()?.forEach { if (it.name !in activeChapterIds) it.deleteRecursively() }
        }

        override fun checkFolderAccess(treeUriString: String): FolderAccessState =
            if (treeUriString.isBlank()) FolderAccessState.NotConfigured else FolderAccessState.Ready("Documents/Readex")

        override suspend fun publishCbz(treeUriString: String, location: CbzLocation, localCbzFile: File): PublishedCbz {
            val dest = File(safRoot, location.relativePath)
            dest.parentFile?.mkdirs()
            localCbzFile.copyTo(dest, overwrite = true)
            return PublishedCbz(dest.absolutePath, location.relativePath, dest.length())
        }

        override suspend fun exists(documentUri: String): Boolean = File(documentUri).let { it.isFile && it.length() > 0L }
        override suspend fun openInputStream(documentUri: String): InputStream? =
            File(documentUri).takeIf { it.isFile }?.let { FileInputStream(it) }

        override suspend fun deleteDocument(documentUri: String): Boolean = File(documentUri).delete()
        override fun formatFolderDisplayName(treeUriString: String): String = "Documents/Readex"
    }

    private class InMemoryDownloadDao : DownloadDao {
        private val rows = MutableStateFlow<Map<String, DownloadRecordEntity>>(emptyMap())
        private val tombstones = mutableMapOf<String, DeletedChapterTombstoneEntity>()

        override fun observeAll(): Flow<List<DownloadRecordEntity>> = rows.map { it.values.toList() }
        override suspend fun getAll(): List<DownloadRecordEntity> = rows.value.values.toList()
        override fun observeByManga(mangaId: String): Flow<List<DownloadRecordEntity>> =
            rows.map { it.values.filter { r -> r.mangaId == mangaId } }

        override suspend fun getByChapterId(chapterId: String): DownloadRecordEntity? = rows.value[chapterId]
        override suspend fun getByState(state: String): List<DownloadRecordEntity> =
            rows.value.values.filter { it.state == state }.sortedBy { it.updatedAt }

        override fun observeTotalBytes(): Flow<Long> =
            rows.map { it.values.filter { r -> r.state == "COMPLETED" }.sumOf { r -> r.sizeBytes } }

        override suspend fun getTotalCompletedBytes(): Long =
            rows.value.values.filter { it.state == "COMPLETED" }.sumOf { it.sizeBytes }

        override suspend fun getRelativePathsForManga(mangaId: String, excludeChapterId: String): List<String> =
            rows.value.values.filter { it.mangaId == mangaId && it.chapterId != excludeChapterId }.map { it.relativePath }

        override suspend fun upsert(record: DownloadRecordEntity) {
            rows.value = rows.value + (record.chapterId to record)
        }

        override suspend fun updateProgressIfDownloading(
            chapterId: String,
            downloadedPages: Int,
            pageCount: Int,
            updatedAt: Long,
        ): Int {
            val cur = rows.value[chapterId] ?: return 0
            if (cur.state != DownloadState.DOWNLOADING.dbValue) return 0
            upsert(cur.copy(downloadedPages = downloadedPages, pageCount = pageCount, updatedAt = updatedAt))
            return 1
        }

        override suspend fun updateState(chapterId: String, state: String, errorMessage: String?, updatedAt: Long) {
            val cur = rows.value[chapterId] ?: return
            upsert(cur.copy(state = state, errorMessage = errorMessage, updatedAt = updatedAt))
        }

        override suspend fun delete(chapterId: String) {
            rows.value = rows.value - chapterId
        }

        override suspend fun upsertTombstone(tombstone: DeletedChapterTombstoneEntity) {
            tombstones[tombstone.chapterId] = tombstone
        }

        override suspend fun deleteTombstone(chapterId: String) {
            tombstones.remove(chapterId)
        }

        override suspend fun isTombstoned(chapterId: String): Boolean = chapterId in tombstones
        override suspend fun getAllTombstoneIds(): List<String> = tombstones.keys.toList()
        override fun observeRule(mangaId: String): Flow<SeriesRuleEntity?> = flowOf(null)
        override suspend fun getRule(mangaId: String): SeriesRuleEntity? = null
        override suspend fun getEnabledRules(): List<SeriesRuleEntity> = emptyList()
        override fun observeEnabledRules(): Flow<List<SeriesRuleEntity>> = flowOf(emptyList())
        override suspend fun upsertRule(rule: SeriesRuleEntity) = Unit
        override suspend fun deleteRule(mangaId: String) = Unit
    }

    private class InMemoryProgressDao : ReadingProgressDao {
        val finishedIds = MutableStateFlow<List<String>>(emptyList())
        override suspend fun upsert(progress: ReadingProgressEntity) = Unit
        override suspend fun getByChapter(chapterId: String): ReadingProgressEntity? = null
        override fun observeLatest(): Flow<ReadingProgressEntity?> = flowOf(null)
        override fun observeLatestForManga(mangaId: String): Flow<ReadingProgressEntity?> = flowOf(null)
        override fun observeRecent(limit: Int): Flow<List<ReadingProgressEntity>> = flowOf(emptyList())
        override fun observeFinishedChapterIds(): Flow<List<String>> = finishedIds
        override suspend fun getFinishedChapterIds(): List<String> = finishedIds.value
        override fun observeFinishedChapterIdsForManga(mangaId: String): Flow<List<String>> = finishedIds
    }

    private class StubLibraryDao : LibraryDao {
        override fun observeEntries(ownerId: String): Flow<List<LibraryEntryEntity>> = flowOf(emptyList())
        override suspend fun getEntries(ownerId: String): List<LibraryEntryEntity> = emptyList()
        override fun observeEntry(ownerId: String, mangaId: String): Flow<LibraryEntryEntity?> = flowOf(null)
        override suspend fun getEntry(ownerId: String, mangaId: String): LibraryEntryEntity? = null
        override suspend fun upsertEntries(entries: List<LibraryEntryEntity>) = Unit
        override suspend fun upsertEntry(entry: LibraryEntryEntity) = Unit
        override suspend fun clearEntries(ownerId: String) = Unit
        override fun observeCustomLists(ownerId: String): Flow<List<CustomListEntity>> = flowOf(emptyList())
        override suspend fun upsertCustomLists(lists: List<CustomListEntity>) = Unit
        override suspend fun clearCustomLists(ownerId: String) = Unit
        override suspend fun getAllReadMarkers(ownerId: String): List<String> = emptyList()
        override fun observeAllReadMarkers(ownerId: String): Flow<List<String>> = flowOf(emptyList())
        override fun observeReadMarkers(ownerId: String, mangaId: String): Flow<List<String>> = flowOf(emptyList())
        override suspend fun getReadMarkers(ownerId: String, mangaId: String): List<String> = emptyList()
        override suspend fun upsertReadMarkers(markers: List<ReadMarkerEntity>) = Unit
        override suspend fun clearReadMarkersForManga(ownerId: String, mangaId: String) = Unit
        override suspend fun deleteReadMarker(ownerId: String, mangaId: String, chapterId: String) = Unit
        override suspend fun getPendingMutations(ownerId: String): List<PendingMutationEntity> = emptyList()
        override fun observePendingCount(ownerId: String): Flow<Int> = flowOf(0)
        override suspend fun upsertMutation(mutation: PendingMutationEntity) = Unit
        override suspend fun acknowledgeMutation(ownerId: String, dedupeKey: String, payload: String) = Unit
    }
}
