package dev.nestorida.readex.data.repository

import dev.nestorida.readex.data.local.db.DownloadDao
import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.db.ReadingProgressEntity
import dev.nestorida.readex.data.local.storage.DownloadStorage
import dev.nestorida.readex.data.remote.AtHomePageLoader
import dev.nestorida.readex.data.remote.DecodedPage
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.ReadingProgress
import dev.nestorida.readex.domain.rules.CbzArchive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

interface ReaderRemoteSource {
    suspend fun getChapterManifest(chapterId: String): ChapterManifest
    suspend fun getParentMangaId(chapterId: String): String
}

interface ReaderPageLoader {
    fun setConcurrencyLimit(limit: Int)
    fun cachedBitmap(url: String): DecodedPage?
    fun knownAspectRatio(url: String): Float?
    suspend fun loadPage(url: String, forceReload: Boolean = false): DecodedPage
    suspend fun loadLocalFile(cacheKey: String, file: File): DecodedPage
}

class MangaDexReaderRemoteSource(private val api: MangaDexApi) : ReaderRemoteSource {
    override suspend fun getChapterManifest(chapterId: String): ChapterManifest = api.getChapterManifest(chapterId)
    override suspend fun getParentMangaId(chapterId: String): String = api.getParentMangaId(chapterId)
}

class AtHomeReaderPageLoader(private val loader: AtHomePageLoader) : ReaderPageLoader {
    override fun setConcurrencyLimit(limit: Int) = loader.setConcurrencyLimit(limit)
    override fun cachedBitmap(url: String): DecodedPage? = loader.cachedBitmap(url)
    override fun knownAspectRatio(url: String): Float? = loader.knownAspectRatio(url)
    override suspend fun loadPage(url: String, forceReload: Boolean): DecodedPage = loader.loadPage(url, forceReload)
    override suspend fun loadLocalFile(cacheKey: String, file: File): DecodedPage = loader.loadLocalFile(cacheKey, file)
}

class ReaderRepository(
    private val remote: ReaderRemoteSource,
    private val pageLoader: ReaderPageLoader,
    private val progressDao: ReadingProgressDao,
    private val downloadDao: DownloadDao,
    private val downloadStorage: DownloadStorage,
    cacheDir: File,
) {
    constructor(
        api: MangaDexApi,
        pageLoader: AtHomePageLoader,
        progressDao: ReadingProgressDao,
        downloadDao: DownloadDao,
        downloadStorage: DownloadStorage,
        cacheDir: File,
    ) : this(
        remote = MangaDexReaderRemoteSource(api),
        pageLoader = AtHomeReaderPageLoader(pageLoader),
        progressDao = progressDao,
        downloadDao = downloadDao,
        downloadStorage = downloadStorage,
        cacheDir = cacheDir,
    )

    private val cbzCacheRoot = File(cacheDir, "cbz_reader").apply { mkdirs() }
    private val cbzUnpackMutex = Mutex()

    fun observeLatestProgress(): Flow<ReadingProgress?> =
        progressDao.observeLatest().map { it?.toDomain() }

    fun observeRecentProgress(limit: Int = 10): Flow<List<ReadingProgress>> =
        progressDao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    suspend fun getChapterProgress(chapterId: String): ReadingProgress? =
        progressDao.getByChapter(chapterId)?.toDomain()

    suspend fun saveProgress(progress: ReadingProgress) {
        progressDao.upsert(progress.toEntity())
    }

    /**
     * Resolves a chapter manifest from a local downloaded `.cbz` first (zero network calls,
     * works in airplane mode). If a local `.cbz` record exists but cannot be opened and online
     * fallback also fails (e.g. airplane mode), surfaces a clear local-file error instead of a
     * misleading network error.
     */
    suspend fun getManifest(chapterId: String): ChapterManifest = withContext(Dispatchers.IO) {
        val localRecord = downloadDao.getByChapterId(chapterId)
        var localCbzFailure: String? = null

        if (localRecord != null && DownloadState.fromDb(localRecord.state) == DownloadState.COMPLETED) {
            val uri = localRecord.documentUri.orEmpty()
            if (uri.isNotBlank()) {
                val opened = tryOpenLocalCbz(chapterId, uri, localRecord.updatedAt)
                if (opened.isSuccess) {
                    val localPages = opened.getOrThrow()
                    if (localPages.isNotEmpty()) {
                        val rev = localRecord.updatedAt
                        return@withContext ChapterManifest(
                            chapterId = chapterId,
                            pageUrls = localPages.map { "$LOCAL_SCHEME${it.absolutePath}?v=$rev" },
                            isLocalOffline = true,
                        )
                    }
                } else {
                    val err = opened.exceptionOrNull()
                    if (err is CancellationException) throw err
                    localCbzFailure = err?.message
                        ?: "Could not open the offline .cbz file. Check download folder permission or re-download this chapter."
                }
            }
        }

        try {
            remote.getChapterManifest(chapterId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (localCbzFailure != null) {
                throw IOException(localCbzFailure, e)
            }
            throw e
        }
    }

    suspend fun resolveParentMangaId(chapterId: String): String = remote.getParentMangaId(chapterId)

    fun setPageConcurrency(limit: Int) = pageLoader.setConcurrencyLimit(limit)

    fun cachedPage(url: String): DecodedPage? = pageLoader.cachedBitmap(url)

    fun knownAspectRatio(url: String): Float? = pageLoader.knownAspectRatio(url)

    suspend fun loadPage(url: String, forceReload: Boolean = false): DecodedPage {
        if (url.startsWith(LOCAL_SCHEME)) {
            val path = url.removePrefix(LOCAL_SCHEME).substringBefore('?')
            val file = File(path)
            return pageLoader.loadLocalFile(cacheKey = url, file = file)
        }
        return pageLoader.loadPage(url, forceReload)
    }

    private suspend fun tryOpenLocalCbz(
        chapterId: String,
        documentUri: String,
        recordUpdatedAt: Long,
    ): Result<List<File>> = cbzUnpackMutex.withLock {
        val safeId = chapterId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val chapterDir = File(cbzCacheRoot, safeId)
        val stampFile = File(chapterDir, ".stamp")

        if (chapterDir.isDirectory && stampFile.isFile && stampFile.readText().trim() == recordUpdatedAt.toString()) {
            val cachedPages = chapterDir.listFiles()
                ?.filter { it.isFile && !it.name.startsWith(".") }
                ?.sortedBy { it.name }
                .orEmpty()
            if (cachedPages.isNotEmpty()) {
                chapterDir.setLastModified(System.currentTimeMillis())
                return@withLock Result.success(cachedPages)
            }
        }

        val input = downloadStorage.openInputStream(documentUri)
            ?: return@withLock Result.failure(
                IOException("Offline .cbz could not be read. Check download folder permission or re-download this chapter."),
            )
        return@withLock try {
            input.use { stream ->
                val files = CbzArchive.extractImagesFromStream(stream, chapterDir)
                stampFile.writeText(recordUpdatedAt.toString())
                chapterDir.setLastModified(System.currentTimeMillis())
                trimCbzCache(keepDirName = safeId)
                Result.success(files)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IOException("Offline .cbz file appears corrupted or unreadable. Delete and re-download this chapter.", e),
            )
        }
    }

    private fun trimCbzCache(keepDirName: String, maxChapters: Int = 2) {
        val dirs = cbzCacheRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.endsWith(".extracting") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        var kept = 0
        for (dir in dirs) {
            if (dir.name == keepDirName || kept < maxChapters) {
                kept++
            } else {
                runCatching { dir.deleteRecursively() }
            }
        }
    }

    companion object {
        private const val LOCAL_SCHEME = "local://"
    }
}

private fun ReadingProgressEntity.toDomain() = ReadingProgress(
    chapterId = chapterId,
    mangaId = mangaId,
    mangaTitle = mangaTitle,
    coverUrl = coverUrl,
    chapterLabel = chapterLabel,
    languageCode = languageCode,
    scanlationGroup = scanlationGroup,
    pageIndex = pageIndex,
    pageCount = pageCount,
    scrollOffsetFraction = scrollOffsetFraction,
    finished = finished,
    updatedAt = updatedAt,
)

private fun ReadingProgress.toEntity() = ReadingProgressEntity(
    chapterId = chapterId,
    mangaId = mangaId,
    mangaTitle = mangaTitle,
    coverUrl = coverUrl,
    chapterLabel = chapterLabel,
    languageCode = languageCode,
    scanlationGroup = scanlationGroup,
    pageIndex = pageIndex,
    pageCount = pageCount,
    scrollOffsetFraction = scrollOffsetFraction,
    finished = finished,
    updatedAt = updatedAt,
)
