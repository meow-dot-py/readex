package dev.nestorida.readex.data.repository

import dev.nestorida.readex.data.local.db.MangaDao
import dev.nestorida.readex.data.local.db.MangaEntity
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.data.remote.PagedResult
import dev.nestorida.readex.domain.model.AuthorProfile
import dev.nestorida.readex.domain.model.CatalogFilter
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.CreatorRef
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.rules.SearchQueryParser
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

data class CatalogSearchResult(
    val page: PagedResult<Manga>,
    val warnings: List<String> = emptyList(),
    val matchedCreators: List<CreatorRef> = emptyList(),
)

class CatalogRepository(
    private val api: MangaDexApi,
    private val mangaDao: MangaDao,
) {
    private val tagMutex = Mutex()
    private var cachedTags: List<MangaTag>? = null
    private val authorSearchCache = ConcurrentHashMap<String, List<CreatorRef>>()

    suspend fun getAllTags(forceRefresh: Boolean = false): List<MangaTag> = tagMutex.withLock {
        if (!forceRefresh) cachedTags?.let { return it }
        api.getAllTags().also { cachedTags = it }
    }

    suspend fun getGenres(forceRefresh: Boolean = false): List<MangaTag> =
        getAllTags(forceRefresh).filter { it.group == "genre" }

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

    /**
     * Merges operator-rich search bar text (`author:"..."`, `tag:isekai`, `-tag:harem`, `status:completed`, etc.)
     * with the visual [CatalogFilter] from the Advanced Filter sheet and executes `/manga`.
     */
    suspend fun searchCatalog(
        rawQuery: String,
        uiFilter: CatalogFilter,
        defaultLanguages: Collection<ReadingLanguage>,
        defaultContentRatings: Set<ContentRating>,
        offset: Int,
        limit: Int = 20,
    ): CatalogSearchResult {
        val parsed = SearchQueryParser.parse(rawQuery)
        val warnings = parsed.warnings.toMutableList()

        val allTags = if (parsed.includedTagNames.isNotEmpty() || parsed.excludedTagNames.isNotEmpty()) {
            getAllTags()
        } else {
            emptyList()
        }

        val extraIncludedTags = linkedSetOf<String>()
        for (name in parsed.includedTagNames) {
            val match = findTagByName(allTags, name)
            if (match != null) {
                extraIncludedTags += match.id
            } else {
                warnings += "Unknown tag '$name'"
            }
        }

        val extraExcludedTags = linkedSetOf<String>()
        for (name in parsed.excludedTagNames) {
            val match = findTagByName(allTags, name)
            if (match != null) {
                extraExcludedTags += match.id
            } else {
                warnings += "Unknown tag '$name'"
            }
        }

        val resolvedAuthorIds = linkedSetOf<String>().apply { addAll(uiFilter.authorIds) }
        val resolvedArtistIds = linkedSetOf<String>().apply { addAll(uiFilter.artistIds) }
        var resolvedCreatorId = uiFilter.authorOrArtistId
        val matchedCreators = mutableListOf<CreatorRef>()
        var creatorLookupMissed = false

        for (authorName in parsed.authorNames) {
            val matches = resolveAuthorsByName(authorName)
            if (matches.isEmpty()) {
                warnings += "No author found matching '$authorName'"
                creatorLookupMissed = true
            } else {
                matches.take(3).forEach {
                    resolvedAuthorIds += it.id
                    matchedCreators += it
                }
            }
        }

        for (artistName in parsed.artistNames) {
            val matches = resolveAuthorsByName(artistName)
            if (matches.isEmpty()) {
                warnings += "No artist found matching '$artistName'"
                creatorLookupMissed = true
            } else {
                matches.take(3).forEach {
                    resolvedArtistIds += it.id
                    matchedCreators += it
                }
            }
        }

        for (creatorName in parsed.creatorNames) {
            val matches = resolveAuthorsByName(creatorName)
            if (matches.isEmpty()) {
                warnings += "No creator found matching '$creatorName'"
                creatorLookupMissed = true
            } else if (resolvedCreatorId == null) {
                val best = matches.first()
                resolvedCreatorId = best.id
                matchedCreators += best
            } else {
                // MangaDex `authorOrArtist` only accepts a single UUID; add extra creators to `authors[]`.
                val best = matches.first()
                resolvedAuthorIds += best.id
                matchedCreators += best
            }
        }

        if (creatorLookupMissed) {
            return CatalogSearchResult(
                page = PagedResult(items = emptyList(), total = 0, hasMore = false),
                warnings = warnings.distinct(),
                matchedCreators = matchedCreators.distinctBy { it.id },
            )
        }

        val effectiveSort = parsed.sort ?: uiFilter.sort

        val combinedFilter = uiFilter.copy(
            titleQuery = parsed.titleText,
            sort = effectiveSort,
            includedTagIds = (uiFilter.includedTagIds + extraIncludedTags) - extraExcludedTags,
            includedTagsMode = parsed.includedTagsMode ?: uiFilter.includedTagsMode,
            excludedTagIds = (uiFilter.excludedTagIds + extraExcludedTags) - extraIncludedTags,
            excludedTagsMode = parsed.excludedTagsMode ?: uiFilter.excludedTagsMode,
            statuses = uiFilter.statuses + parsed.statuses,
            demographics = uiFilter.demographics + parsed.demographics,
            originalLanguages = uiFilter.originalLanguages + parsed.originalLanguages,
            translatedLanguages = uiFilter.translatedLanguages + parsed.translatedLanguages,
            contentRatings = uiFilter.contentRatings + parsed.contentRatings,
            year = parsed.year ?: uiFilter.year,
            hasAvailableChapters = parsed.hasAvailableChapters ?: uiFilter.hasAvailableChapters,
            authorIds = resolvedAuthorIds,
            artistIds = resolvedArtistIds,
            authorOrArtistId = resolvedCreatorId,
        )

        val page = api.browseManga(
            filter = combinedFilter,
            defaultLanguages = defaultLanguages,
            defaultContentRatings = defaultContentRatings,
            offset = offset,
            limit = limit,
        )
        if (page.items.isNotEmpty()) {
            mangaDao.upsertAll(page.items.map { it.toEntity() })
        }
        return CatalogSearchResult(
            page = page,
            warnings = warnings.distinct(),
            matchedCreators = matchedCreators.distinctBy { it.id },
        )
    }

    suspend fun getAuthorProfile(authorId: String): AuthorProfile =
        api.getAuthorProfile(authorId)

    suspend fun getAuthorWorks(
        authorId: String,
        sort: CatalogSort,
        languages: Collection<ReadingLanguage>,
        applyLanguageFilter: Boolean,
        contentRatings: Set<ContentRating>,
        offset: Int,
        limit: Int = 20,
    ): PagedResult<Manga> {
        val page = api.browseManga(
            filter = CatalogFilter(
                sort = sort,
                authorOrArtistId = authorId,
            ),
            defaultLanguages = languages,
            defaultContentRatings = contentRatings,
            offset = offset,
            limit = limit,
            applyLanguageFilter = applyLanguageFilter,
        )
        if (page.items.isNotEmpty()) {
            mangaDao.upsertAll(page.items.map { it.toEntity() })
        }
        return page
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

    private suspend fun resolveAuthorsByName(name: String): List<CreatorRef> {
        val trimmed = name.trim()
        val key = trimmed.lowercase()
        authorSearchCache[key]?.let { return it }
        val results = api.searchAuthors(name = trimmed, limit = 25)
        val exact = results.filter { it.name.equals(trimmed, ignoreCase = true) }
        val wordMatch = if (exact.isEmpty()) {
            val wordRegex = Regex("\\b${Regex.escape(trimmed)}\\b", RegexOption.IGNORE_CASE)
            results.filter { wordRegex.containsMatchIn(it.name) }
        } else {
            emptyList()
        }
        val best = exact.ifEmpty { wordMatch }.ifEmpty { results }
        authorSearchCache[key] = best
        return best
    }

    private fun findTagByName(allTags: List<MangaTag>, query: String): MangaTag? {
        val norm = normalizeTagKey(query)
        return allTags.firstOrNull { normalizeTagKey(it.name) == norm }
            ?: allTags.firstOrNull { normalizeTagKey(it.name).startsWith(norm) && norm.length >= 3 }
    }

    private fun normalizeTagKey(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]"), "")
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
