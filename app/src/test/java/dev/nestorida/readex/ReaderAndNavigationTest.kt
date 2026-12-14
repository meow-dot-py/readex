package dev.nestorida.readex

import dev.nestorida.readex.data.local.db.DeletedChapterTombstoneEntity
import dev.nestorida.readex.data.local.db.DownloadDao
import dev.nestorida.readex.data.local.db.DownloadRecordEntity
import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.db.ReadingProgressEntity
import dev.nestorida.readex.data.local.db.SeriesRuleEntity
import dev.nestorida.readex.data.local.storage.DownloadStorage
import dev.nestorida.readex.data.local.storage.FolderAccessState
import dev.nestorida.readex.data.local.storage.PublishedCbz
import dev.nestorida.readex.data.remote.DecodedPage
import dev.nestorida.readex.data.repository.ReaderPageLoader
import dev.nestorida.readex.data.repository.ReaderRemoteSource
import dev.nestorida.readex.data.repository.ReaderRepository
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.CreatorRef
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.rules.CbzArchive
import dev.nestorida.readex.domain.rules.CbzLocation
import dev.nestorida.readex.domain.rules.CbzPageInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

class ReaderAndNavigationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detailRouteRoundTripsSeriesAndAuthorNamesContainingPipes() {
        val series = DetailRoute.Series("manga-123")
        val author = DetailRoute.Author(CreatorRef("auth-456", "Studio A | Alias B"))

        val sRestored = DetailRoute.deserialize(DetailRoute.serialize(series))
        val aRestored = DetailRoute.deserialize(DetailRoute.serialize(author))

        assertEquals(series, sRestored)
        assertEquals(author, aRestored)
    }

    @Test
    fun readerOpensLocalCbzOfflineWithVersionedKeyAndSurfacesLocalErrorInAirplaneMode() = runBlocking {
        val page1 = tempFolder.newFile("p1.raw").apply { writeBytes(CbzNamingAndArchiveTest.fakeJpeg(1)) }
        val cbzFile = File(tempFolder.root, "ch001.cbz")
        CbzArchive.buildAndVerify(listOf(CbzPageInput(0, page1)), cbzFile)

        val record = DownloadRecordEntity(
            chapterId = "ch-offline",
            mangaId = "m1",
            mangaTitle = "Test",
            chapterLabel = "Ch. 1",
            languageCode = "en",
            relativePath = "Readex/Test/Ch 001 [EN].cbz",
            documentUri = cbzFile.absolutePath,
            sizeBytes = cbzFile.length(),
            pageCount = 1,
            state = DownloadState.COMPLETED.dbValue,
            updatedAt = 42_000L,
        )

        var remoteCalls = 0
        var remoteOnline = false
        val remote = object : ReaderRemoteSource {
            override suspend fun getChapterManifest(chapterId: String): ChapterManifest {
                remoteCalls++
                if (!remoteOnline) throw IOException("Unable to resolve host api.mangadex.org")
                return ChapterManifest(chapterId, listOf("https://online/p1.jpg"), isLocalOffline = false)
            }

            override suspend fun getParentMangaId(chapterId: String): String = "m1"
        }

        val dao = SingleRecordDownloadDao(record)
        val storage = FileStorage(tempFolder.root)
        val repo = ReaderRepository(
            remote = remote,
            pageLoader = NoOpPageLoader(),
            progressDao = NoOpProgressDao(),
            downloadDao = dao,
            downloadStorage = storage,
            cacheDir = File(tempFolder.root, "cache").apply { mkdirs() },
        )

        // 1) Valid local CBZ opens with zero network calls and embeds updatedAt revision in key.
        val offlineManifest = repo.getManifest("ch-offline")
        assertTrue(offlineManifest.isLocalOffline)
        assertEquals(0, remoteCalls)
        assertTrue(offlineManifest.pageUrls.single().endsWith("?v=42000"))

        // 2) Corrupt / missing local CBZ while offline surfaces the local CBZ error, not a DNS error.
        cbzFile.delete()
        File(tempFolder.root, "cache/cbz_reader").deleteRecursively()
        val offlineErr = runCatching { repo.getManifest("ch-offline") }.exceptionOrNull()
        assertTrue(offlineErr is IOException)
        assertTrue(
            "Expected local CBZ error, got: ${offlineErr?.message}",
            offlineErr?.message.orEmpty().contains(".cbz", ignoreCase = true),
        )

        // 3) If network is available when local CBZ is missing, falls back cleanly to online manifest.
        remoteOnline = true
        val fallbackManifest = repo.getManifest("ch-offline")
        assertFalse(fallbackManifest.isLocalOffline)
        assertEquals(listOf("https://online/p1.jpg"), fallbackManifest.pageUrls)
    }

    private class SingleRecordDownloadDao(private val record: DownloadRecordEntity) : DownloadDao {
        override fun observeAll(): Flow<List<DownloadRecordEntity>> = flowOf(listOf(record))
        override suspend fun getAll(): List<DownloadRecordEntity> = listOf(record)
        override fun observeByManga(mangaId: String): Flow<List<DownloadRecordEntity>> = flowOf(listOf(record))
        override suspend fun getByChapterId(chapterId: String): DownloadRecordEntity? =
            record.takeIf { it.chapterId == chapterId }

        override suspend fun getByState(state: String): List<DownloadRecordEntity> = emptyList()
        override fun observeTotalBytes(): Flow<Long> = flowOf(record.sizeBytes)
        override suspend fun getTotalCompletedBytes(): Long = record.sizeBytes
        override suspend fun getRelativePathsForManga(mangaId: String, excludeChapterId: String): List<String> = emptyList()
        override suspend fun upsert(record: DownloadRecordEntity) = Unit
        override suspend fun updateProgressIfDownloading(chapterId: String, downloadedPages: Int, pageCount: Int, updatedAt: Long): Int = 0
        override suspend fun updateState(chapterId: String, state: String, errorMessage: String?, updatedAt: Long) = Unit
        override suspend fun delete(chapterId: String) = Unit
        override suspend fun upsertTombstone(tombstone: DeletedChapterTombstoneEntity) = Unit
        override suspend fun deleteTombstone(chapterId: String) = Unit
        override suspend fun isTombstoned(chapterId: String): Boolean = false
        override suspend fun getAllTombstoneIds(): List<String> = emptyList()
        override fun observeRule(mangaId: String): Flow<SeriesRuleEntity?> = flowOf(null)
        override suspend fun getRule(mangaId: String): SeriesRuleEntity? = null
        override suspend fun getEnabledRules(): List<SeriesRuleEntity> = emptyList()
        override fun observeEnabledRules(): Flow<List<SeriesRuleEntity>> = flowOf(emptyList())
        override suspend fun upsertRule(rule: SeriesRuleEntity) = Unit
        override suspend fun deleteRule(mangaId: String) = Unit
    }

    private class FileStorage(private val root: File) : DownloadStorage {
        override fun stagingDirFor(chapterId: String): File = File(root, chapterId).apply { mkdirs() }
        override fun deleteStaging(chapterId: String) = Unit
        override fun cleanupOrphanStaging(activeChapterIds: Set<String>) = Unit
        override fun checkFolderAccess(treeUriString: String): FolderAccessState = FolderAccessState.Ready("Test")
        override suspend fun publishCbz(treeUriString: String, location: CbzLocation, localCbzFile: File): PublishedCbz =
            throw UnsupportedOperationException()

        override suspend fun exists(documentUri: String): Boolean = File(documentUri).isFile
        override suspend fun openInputStream(documentUri: String): InputStream? =
            File(documentUri).takeIf { it.isFile }?.let { FileInputStream(it) }

        override suspend fun deleteDocument(documentUri: String): Boolean = File(documentUri).delete()
        override fun formatFolderDisplayName(treeUriString: String): String = "Test"
    }

    private class NoOpPageLoader : ReaderPageLoader {
        override fun setConcurrencyLimit(limit: Int) = Unit
        override fun cachedBitmap(url: String): DecodedPage? = null
        override fun knownAspectRatio(url: String): Float? = null
        override suspend fun loadPage(url: String, forceReload: Boolean): DecodedPage = throw UnsupportedOperationException()
        override suspend fun loadLocalFile(cacheKey: String, file: File): DecodedPage = throw UnsupportedOperationException()
    }

    private class NoOpProgressDao : ReadingProgressDao {
        override suspend fun upsert(progress: ReadingProgressEntity) = Unit
        override suspend fun getByChapter(chapterId: String): ReadingProgressEntity? = null
        override fun observeLatest(): Flow<ReadingProgressEntity?> = flowOf(null)
        override fun observeLatestForManga(mangaId: String): Flow<ReadingProgressEntity?> = flowOf(null)
        override fun observeRecent(limit: Int): Flow<List<ReadingProgressEntity>> = flowOf(emptyList())
        override fun observeFinishedChapterIds(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun getFinishedChapterIds(): List<String> = emptyList()
        override fun observeFinishedChapterIdsForManga(mangaId: String): Flow<List<String>> = flowOf(emptyList())
    }
}
