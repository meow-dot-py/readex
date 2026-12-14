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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class ReaderRepository(
    private val api: MangaDexApi,
    private val pageLoader: AtHomePageLoader,
    private val progressDao: ReadingProgressDao,
    private val downloadDao: DownloadDao,
    private val downloadStorage: DownloadStorage,
    cacheDir: File,
) {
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
     * works in airplane mode), falling back to MangaDex@Home when no valid local archive exists.
     */
    suspend fun getManifest(chapterId: String): ChapterManifest = withContext(Dispatchers.IO) {
        val localRecord = downloadDao.getByChapterId(chapterId)
        if (localRecord != null && DownloadState.fromDb(localRecord.state) == DownloadState.COMPLETED) {
            val uri = localRecord.documentUri.orEmpty()
            if (uri.isNotBlank()) {
                val localPages = tryOpenLocalCbz(chapterId, uri, localRecord.updatedAt)
                if (!localPages.isNullOrEmpty()) {
                    // Embed recordUpdatedAt in the local key so re-downloaded chapters never reuse stale RAM bitmaps.
                    val rev = localRecord.updatedAt
                    return@withContext ChapterManifest(
                        chapterId = chapterId,
                        pageUrls = localPages.map { "$LOCAL_SCHEME${it.absolutePath}?v=$rev" },
                        isLocalOffline = true,
                    )
                }
            }
        }
        api.getChapterManifest(chapterId)
    }

    suspend fun resolveParentMangaId(chapterId: String): String = api.getParentMangaId(chapterId)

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
    ): List<File>? = cbzUnpackMutex.withLock {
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
                return@withLock cachedPages
            }
        }

        val input = downloadStorage.openInputStream(documentUri) ?: return@withLock null
        return@withLock runCatching {
            input.use { stream ->
                val files = CbzArchive.extractImagesFromStream(stream, chapterDir)
                stampFile.writeText(recordUpdatedAt.toString())
                chapterDir.setLastModified(System.currentTimeMillis())
                trimCbzCache(keepDirName = safeId)
                files
            }
        }.getOrNull()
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
