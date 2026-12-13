package dev.nestorida.readex.data.repository

import dev.nestorida.readex.data.local.db.MangaDao
import dev.nestorida.readex.data.local.db.MangaEntity
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.data.remote.PagedResult
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.ReadingLanguage
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class CatalogRepository(
    private val api: MangaDexApi,
    private val mangaDao: MangaDao,
) {
    private val genreMutex = Mutex()
    private var cachedGenres: List<MangaTag>? = null

    suspend fun getGenres(forceRefresh: Boolean = false): List<MangaTag> = genreMutex.withLock {
        if (!forceRefresh) cachedGenres?.let { return it }
        api.getGenres().also { cachedGenres = it }
    }

    suspend fun browse(
        query: String,
        sort: CatalogSort,
        offset: Int,
        limit: Int = 20,
        languages: Collection<ReadingLanguage>,
        contentRatings: Set<ContentRating>,
        genreTagId: String? = null,
    ): PagedResult<Manga> {
        val result = api.browseManga(
            query = query,
            sort = sort,
            offset = offset,
            limit = limit,
            languages = languages,
            contentRatings = contentRatings,
            genreTagId = genreTagId,
        )
        if (result.items.isNotEmpty()) {
            mangaDao.upsertAll(result.items.map { it.toEntity() })
        }
        return result
    }

    suspend fun getCachedManga(mangaId: String): Manga? = mangaDao.getById(mangaId)?.toDomain()

    suspend fun getMangaDetail(mangaId: String): Manga {
        val fresh = api.getMangaDetail(mangaId)
        mangaDao.upsert(fresh.toEntity())
        return fresh
    }

    suspend fun getChapters(
        mangaId: String,
        languages: Collection<ReadingLanguage>,
        contentRatings: Set<ContentRating>,
        offset: Int = 0,
        limit: Int = 60,
    ): PagedResult<Chapter> = api.getChapters(
        mangaId = mangaId,
        languages = languages,
        contentRatings = contentRatings,
        offset = offset,
        limit = limit,
    )
}

internal fun Manga.toEntity(now: Long = System.currentTimeMillis()): MangaEntity = MangaEntity(
    id = id,
    title = title,
    coverUrl = coverUrl,
    description = description,
    contentRating = contentRating.apiValue,
    publicationStatus = publicationStatus,
    year = year,
    author = author,
    tagsJoined = tags.joinToString("\u001F"),
    updatedAt = now,
)

internal fun MangaEntity.toDomain(): Manga = Manga(
    id = id,
    title = title,
    coverUrl = coverUrl,
    description = description,
    contentRating = ContentRating.fromApi(contentRating) ?: ContentRating.SAFE,
    publicationStatus = publicationStatus,
    year = year,
    author = author,
    tags = tagsJoined.split("\u001F").filter { it.isNotBlank() },
)
