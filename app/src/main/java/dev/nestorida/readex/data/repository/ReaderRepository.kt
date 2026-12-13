package dev.nestorida.readex.data.repository

import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.db.ReadingProgressEntity
import dev.nestorida.readex.data.remote.AtHomePageLoader
import dev.nestorida.readex.data.remote.DecodedPage
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.ReadingProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ReaderRepository(
    private val api: MangaDexApi,
    private val pageLoader: AtHomePageLoader,
    private val progressDao: ReadingProgressDao,
) {
    fun observeLatestProgress(): Flow<ReadingProgress?> =
        progressDao.observeLatest().map { it?.toDomain() }

    fun observeRecentProgress(limit: Int = 10): Flow<List<ReadingProgress>> =
        progressDao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    suspend fun getChapterProgress(chapterId: String): ReadingProgress? =
        progressDao.getByChapter(chapterId)?.toDomain()

    suspend fun saveProgress(progress: ReadingProgress) {
        progressDao.upsert(progress.toEntity())
    }

    suspend fun getManifest(chapterId: String): ChapterManifest = api.getChapterManifest(chapterId)

    suspend fun resolveParentMangaId(chapterId: String): String = api.getParentMangaId(chapterId)

    fun setPageConcurrency(limit: Int) = pageLoader.setConcurrencyLimit(limit)

    fun cachedPage(url: String): DecodedPage? = pageLoader.cachedBitmap(url)

    fun knownAspectRatio(url: String): Float? = pageLoader.knownAspectRatio(url)

    suspend fun loadPage(url: String, forceReload: Boolean = false): DecodedPage =
        pageLoader.loadPage(url, forceReload)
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
