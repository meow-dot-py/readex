package dev.nestorida.readex

import dev.nestorida.readex.data.local.db.CustomListEntity
import dev.nestorida.readex.data.local.db.DeletedChapterTombstoneEntity
import dev.nestorida.readex.data.local.db.DownloadDao
import dev.nestorida.readex.data.local.db.DownloadRecordEntity
import dev.nestorida.readex.data.local.db.LibraryDao
import dev.nestorida.readex.data.local.db.LibraryEntryEntity
import dev.nestorida.readex.data.local.db.MangaDao
import dev.nestorida.readex.data.local.db.MangaEntity
import dev.nestorida.readex.data.local.db.PendingMutationEntity
import dev.nestorida.readex.data.local.db.ReadMarkerEntity
import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.db.ReadingProgressEntity
import dev.nestorida.readex.data.local.db.SeriesRuleEntity
import dev.nestorida.readex.data.local.storage.DownloadStorage
import dev.nestorida.readex.data.local.storage.FolderAccessState
import dev.nestorida.readex.data.local.storage.PublishedCbz
import dev.nestorida.readex.data.repository.AutomationRepository
import dev.nestorida.readex.data.repository.ChapterDownloadFetcher
import dev.nestorida.readex.data.repository.ChapterReleaseSource
import dev.nestorida.readex.data.repository.DownloadRepository
import dev.nestorida.readex.data.repository.DownloadScheduler
import dev.nestorida.readex.data.repository.ReleaseNotifier
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.rules.BaselineInference
import dev.nestorida.readex.domain.rules.CbzLocation
import dev.nestorida.readex.domain.rules.NextChapterDecision
import dev.nestorida.readex.domain.rules.NextChapterRuleEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Instant

class NextChapterRuleEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val now = Instant.parse("2026-12-14T05:00:00Z")

    @Test
    fun reproduces60To61WithTwoLanguagesReupload43Extra61AndEarly62() {
        val reupload43 = chapter("ch-43", "43", "en", "2026-12-14T01:00:00Z")
        val ch61EsFirst = chapter("ch-61-es", "61", "es", "2026-12-14T02:00:00Z")
        val ch61EnSecond = chapter("ch-61-en", "61", "en", "2026-12-14T03:00:00Z")
        val ch62Early = chapter("ch-62-en", "62", "en", "2026-12-14T01:30:00Z")

        val decision = NextChapterRuleEngine.evaluate(
            baselineChapter = 60,
            pinnedEditionChapterId = null,
            candidates = listOf(reupload43, ch61EnSecond, ch61EsFirst, ch62Early),
            enabledLanguages = setOf(ReadingLanguage.ENGLISH, ReadingLanguage.SPANISH_ES),
            tombstonedChapterIds = emptySet(),
            now = now,
        )

        assertEquals(NextChapterDecision.Eligible(ch61EsFirst, newlyPinned = true), decision)

        // Subsequent checks stick to ch-61-es even if an earlier-dated edition appears later.
        val ch61EsOlder = chapter("ch-61-other", "61", "en", "2026-12-13T00:00:00Z")
        val sticky = NextChapterRuleEngine.evaluate(
            baselineChapter = 60,
            pinnedEditionChapterId = ch61EsFirst.id,
            candidates = listOf(ch61EsOlder, ch61EsFirst, ch61EnSecond),
            enabledLanguages = setOf(ReadingLanguage.ENGLISH, ReadingLanguage.SPANISH_ES),
            tombstonedChapterIds = emptySet(),
            now = now,
        )
        assertEquals(NextChapterDecision.Eligible(ch61EsFirst, newlyPinned = false), sticky)

        // Once the pinned 61 is deliberately deleted (tombstoned), do NOT sneak in ch-61-en!
        val suppressed = NextChapterRuleEngine.evaluate(
            baselineChapter = 60,
            pinnedEditionChapterId = ch61EsFirst.id,
            candidates = listOf(ch61EsFirst, ch61EnSecond),
            enabledLanguages = setOf(ReadingLanguage.ENGLISH, ReadingLanguage.SPANISH_ES),
            tombstonedChapterIds = setOf(ch61EsFirst.id),
            now = now,
        )
        assertEquals(NextChapterDecision.SuppressedByTombstone(ch61EsFirst.id, 61), suppressed)
    }

    @Test
    fun defersGap62Before61AndKeepsBaselineSafeAcrossDecimalChapters() {
        val ch605 = chapter("ch-60-5", "60.5", "en", "2026-12-14T01:00:00Z")
        val ch607 = chapter("ch-60-7", "60.7", "en", "2026-12-14T01:30:00Z")
        val ch62 = chapter("ch-62", "62", "en", "2026-12-14T02:00:00Z")

        // Moving 60 -> 60.5 -> 60.7 never corrupts baseline 60!
        assertEquals(60, NextChapterRuleEngine.nextBaselineOnFinish(60, "60.5"))
        assertEquals(60, NextChapterRuleEngine.nextBaselineOnFinish(60, "60.7"))
        assertEquals(60, NextChapterRuleEngine.nextBaselineOnFinish(60, "43"))
        assertEquals(61, NextChapterRuleEngine.nextBaselineOnFinish(60, "61"))

        val gap = NextChapterRuleEngine.evaluate(
            baselineChapter = 60,
            pinnedEditionChapterId = null,
            candidates = listOf(ch605, ch607, ch62),
            enabledLanguages = setOf(ReadingLanguage.ENGLISH),
            tombstonedChapterIds = emptySet(),
            now = now,
        )
        assertEquals(NextChapterDecision.DeferredGap(expectedChapter = 61, aheadChapter = 62), gap)

        // Once 61 finishes, baseline becomes 61 and 62 is immediately eligible.
        val after61 = NextChapterRuleEngine.evaluate(
            baselineChapter = 61,
            pinnedEditionChapterId = null,
            candidates = listOf(ch62),
            enabledLanguages = setOf(ReadingLanguage.ENGLISH),
            tombstonedChapterIds = emptySet(),
            now = now,
        )
        assertEquals(NextChapterDecision.Eligible(ch62, newlyPinned = true), after61)
    }

    @Test
    fun detectsVolumeResetAmbiguityAndIgnoresExternalZeroPageAndFutureChapters() {
        val vol1Ch1 = chapter("c1-v1", "1", "en", "2026-12-14T01:00:00Z", volume = "1")
        val vol2Ch1 = chapter("c1-v2", "1", "en", "2026-12-14T02:00:00Z", volume = "2")
        assertEquals(
            BaselineInference.AmbiguousVolumeReset,
            NextChapterRuleEngine.inferBaseline(listOf(vol1Ch1, vol2Ch1), setOf("c1-v1")),
        )
        assertEquals(
            NextChapterDecision.AmbiguousVolumeReset(1),
            NextChapterRuleEngine.evaluate(0, null, listOf(vol1Ch1, vol2Ch1), setOf(ReadingLanguage.ENGLISH), emptySet(), now),
        )

        val external = chapter("c-ext", "61", "en", "2026-12-14T01:00:00Z").copy(externalUrl = "https://example.com")
        val zeroPages = chapter("c-zero", "61", "en", "2026-12-14T01:00:00Z").copy(pagesCount = 0)
        val future = chapter("c-future", "61", "en", "2026-12-15T01:00:00Z")
        assertEquals(
            NextChapterDecision.UpToDate(61),
            NextChapterRuleEngine.evaluate(60, null, listOf(external, zeroPages, future), setOf(ReadingLanguage.ENGLISH), emptySet(), now),
        )
    }

    @Test
    fun automationNotifiesOnceWhileWaitingForWifiAndRetriesAutoDownloadSafely() = runBlocking {
        val dao = FakeDownloadDao()
        val mangaDao = FakeMangaDao()
        val manga = Manga(id = "m1", title = "Dungeon Meshi", coverUrl = "", contentRating = ContentRating.SAFE)
        val ch61 = chapter("ch-61", "61", "en", "2026-12-14T01:00:00Z")
        val prefs = MutableStateFlow(
            AppPreferences(
                storageFolderUri = "content://tree/test",
                autoDownloadNextChapter = true,
                wifiOnlyDownloads = true,
                notificationsEnabled = true,
            ),
        )
        var metered = true
        val scheduledUnmetered = mutableListOf<Boolean>()
        val notifications = mutableListOf<Pair<String, String>>()

        val failingFetcher = object : ChapterDownloadFetcher {
            override suspend fun getChapterManifest(chapterId: String) =
                ChapterManifest(chapterId, listOf("https://img/p1.jpg"))

            override suspend fun fetchPageBytes(url: String, forceReload: Boolean): ByteArray =
                throw IOException("Simulated temporary outage")
        }

        val downloadRepo = DownloadRepository(
            downloadDao = dao,
            readingProgressDao = StubProgressDao(),
            libraryDao = StubLibraryDao(),
            storage = FakeStorage(tempFolder.root),
            fetcher = failingFetcher,
            preferencesFlow = prefs,
            scheduler = object : DownloadScheduler {
                override fun scheduleQueue(requireUnmetered: Boolean) {
                    scheduledUnmetered += requireUnmetered
                }
            },
            isNetworkMetered = { metered },
        )

        val automation = AutomationRepository(
            downloadDao = dao,
            mangaDao = mangaDao,
            readingProgressDao = StubProgressDao(),
            libraryDao = StubLibraryDao(),
            downloadRepository = downloadRepo,
            releaseSource = object : ChapterReleaseSource {
                override suspend fun findNextChapterCandidates(
                    mangaId: String,
                    targetChapter: Int,
                    languages: Collection<ReadingLanguage>,
                    contentRatings: Set<ContentRating>,
                ) = listOf(ch61)

                override suspend fun getMangaDetail(mangaId: String) = manga
            },
            notifier = object : ReleaseNotifier {
                override fun notifyRelease(manga: Manga, chapter: Chapter, statusNote: String): Boolean {
                    notifications += chapter.id to statusNote
                    return true
                }
            },
            preferencesFlow = prefs,
            isNetworkMetered = { metered },
            nowInstant = { now },
        )

        // Setting baseline 60 checks immediately: notifies once on cellular while queuing for Wi-Fi.
        automation.setManualBaseline(manga, 60)
        assertEquals(1, notifications.size)
        assertTrue(notifications.single().second.contains("Wi-Fi", ignoreCase = true))
        assertEquals(listOf(true), scheduledUnmetered)

        // Second hourly check must NOT send a duplicate notification!
        automation.checkAllEnabledSeries(force = true)
        assertEquals(1, notifications.size)

        // On cellular, processQueuedDownloads must skip the Wi-Fi-only auto download.
        downloadRepo.processQueuedDownloads(isFinalAttempt = false)
        assertEquals(DownloadState.QUEUED.dbValue, dao.getByChapterId("ch-61")?.state)

        // Switch to Wi-Fi: first transient failure returns true (retry) and keeps QUEUED without infinite loop.
        metered = false
        val shouldRetry = downloadRepo.processQueuedDownloads(isFinalAttempt = false)
        assertTrue(shouldRetry)
        assertEquals(DownloadState.QUEUED.dbValue, dao.getByChapterId("ch-61")?.state)

        // Final attempt transitions to FAILED so it never sticks in zombie QUEUED.
        val retryOnFinal = downloadRepo.processQueuedDownloads(isFinalAttempt = true)
        assertEquals(false, retryOnFinal)
        assertEquals(DownloadState.FAILED.dbValue, dao.getByChapterId("ch-61")?.state)
    }

    private fun chapter(
        id: String,
        num: String?,
        lang: String,
        publishedAt: String?,
        volume: String? = null,
    ) = Chapter(
        id = id,
        mangaId = "m1",
        volume = volume,
        chapter = num,
        title = null,
        languageCode = lang,
        scanlationGroup = "ScanTeam",
        externalUrl = null,
        pagesCount = 18,
        publishedAt = publishedAt,
    )

    private class FakeDownloadDao : DownloadDao {
        private val rows = MutableStateFlow<Map<String, DownloadRecordEntity>>(emptyMap())
        private val rules = MutableStateFlow<Map<String, SeriesRuleEntity>>(emptyMap())
        private val tombstones = mutableMapOf<String, DeletedChapterTombstoneEntity>()

        override fun observeAll(): Flow<List<DownloadRecordEntity>> = rows.map { it.values.toList() }
        override suspend fun getAll(): List<DownloadRecordEntity> = rows.value.values.toList()
        override fun observeByManga(mangaId: String): Flow<List<DownloadRecordEntity>> = flowOf(emptyList())
        override suspend fun getByChapterId(chapterId: String): DownloadRecordEntity? = rows.value[chapterId]
        override suspend fun getByState(state: String): List<DownloadRecordEntity> =
            rows.value.values.filter { it.state == state }

        override fun observeTotalBytes(): Flow<Long> = flowOf(0L)
        override suspend fun getTotalCompletedBytes(): Long = 0L
        override suspend fun getRelativePathsForManga(mangaId: String, excludeChapterId: String): List<String> = emptyList()
        override suspend fun upsert(record: DownloadRecordEntity) {
            rows.value = rows.value + (record.chapterId to record)
        }

        override suspend fun updateProgressIfDownloading(chapterId: String, downloadedPages: Int, pageCount: Int, updatedAt: Long): Int = 1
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
        override fun observeRule(mangaId: String): Flow<SeriesRuleEntity?> = rules.map { it[mangaId] }
        override suspend fun getRule(mangaId: String): SeriesRuleEntity? = rules.value[mangaId]
        override suspend fun getEnabledRules(): List<SeriesRuleEntity> = rules.value.values.filter { it.autoDownloadEnabled }
        override fun observeEnabledRules(): Flow<List<SeriesRuleEntity>> = rules.map { it.values.filter { r -> r.autoDownloadEnabled } }
        override suspend fun upsertRule(rule: SeriesRuleEntity) {
            rules.value = rules.value + (rule.mangaId to rule)
        }

        override suspend fun deleteRule(mangaId: String) {
            rules.value = rules.value - mangaId
        }
    }

    private class FakeMangaDao : MangaDao {
        private val map = mutableMapOf<String, MangaEntity>()
        override suspend fun upsertAll(items: List<MangaEntity>) = items.forEach { map[it.id] = it }
        override suspend fun upsert(item: MangaEntity) {
            map[item.id] = item
        }

        override suspend fun getById(id: String): MangaEntity? = map[id]
        override suspend fun getByIds(ids: List<String>): List<MangaEntity> = ids.mapNotNull { map[it] }
        override fun observeAll(): Flow<List<MangaEntity>> = flowOf(map.values.toList())
    }

    private class FakeStorage(private val root: File) : DownloadStorage {
        override fun stagingDirFor(chapterId: String): File = File(root, chapterId).apply { mkdirs() }
        override fun deleteStaging(chapterId: String) = Unit
        override fun cleanupOrphanStaging(activeChapterIds: Set<String>) = Unit
        override fun checkFolderAccess(treeUriString: String): FolderAccessState = FolderAccessState.Ready("Documents/Readex")
        override suspend fun publishCbz(treeUriString: String, location: CbzLocation, localCbzFile: File): PublishedCbz =
            PublishedCbz(localCbzFile.absolutePath, location.relativePath, localCbzFile.length())

        override suspend fun exists(documentUri: String): Boolean = false
        override suspend fun openInputStream(documentUri: String): InputStream? = null
        override suspend fun deleteDocument(documentUri: String): Boolean = true
        override fun formatFolderDisplayName(treeUriString: String): String = "Documents/Readex"
    }

    private class StubProgressDao : ReadingProgressDao {
        override suspend fun upsert(progress: ReadingProgressEntity) = Unit
        override suspend fun getByChapter(chapterId: String): ReadingProgressEntity? = null
        override fun observeLatest(): Flow<ReadingProgressEntity?> = flowOf(null)
        override fun observeLatestForManga(mangaId: String): Flow<ReadingProgressEntity?> = flowOf(null)
        override fun observeRecent(limit: Int): Flow<List<ReadingProgressEntity>> = flowOf(emptyList())
        override fun observeFinishedChapterIds(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun getFinishedChapterIds(): List<String> = emptyList()
        override fun observeFinishedChapterIdsForManga(mangaId: String): Flow<List<String>> = flowOf(emptyList())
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
