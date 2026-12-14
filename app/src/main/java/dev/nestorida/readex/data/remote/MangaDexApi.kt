package dev.nestorida.readex.data.remote

import dev.nestorida.readex.BuildConfig
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ChapterManifest
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.CustomList
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.ReadingLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PagedResult<T>(
    val items: List<T>,
    val total: Int,
    val hasMore: Boolean,
)

interface MangaDexGateway {
    suspend fun requestToken(form: Map<String, String>): TokenResponse
    suspend fun getMe(accessToken: String): UserDataDto
    suspend fun getAllReadingStatuses(accessToken: String): Map<String, String>
    suspend fun getSingleReadingStatus(accessToken: String, mangaId: String): String?
    suspend fun getFollowedManga(accessToken: String): List<Manga>
    suspend fun getCustomLists(accessToken: String): List<CustomList>
    suspend fun getMangaByIds(ids: List<String>, ratings: Set<ContentRating>): List<Manga>
    suspend fun getReadMarkers(accessToken: String, mangaId: String): List<String>
    suspend fun updateReadingStatus(accessToken: String, mangaId: String, status: String?)
    suspend fun updateReadMarker(accessToken: String, mangaId: String, chapterId: String, read: Boolean)
}

class MangaDexApi(
    private val httpClient: OkHttpClient = defaultOkHttpClient(),
    private val rateLimiter: ApiRateLimiter = ApiRateLimiter(),
    private val apiBaseUrl: String = DEFAULT_API_BASE,
    private val authTokenUrl: String = DEFAULT_AUTH_URL,
) : MangaDexGateway {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = true
        encodeDefaults = false
    }

    private suspend inline fun <reified T> executeJson(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        accessToken: String? = null,
        postJsonBody: String? = null,
    ): T = withContext(Dispatchers.IO) {
        rateLimiter.acquire()
        val urlBuilder = (apiBaseUrl.trimEnd('/') + path).toHttpUrl().newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val requestBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")

        if (accessToken != null) {
            requestBuilder.header("Authorization", "Bearer $accessToken")
        }
        if (postJsonBody != null) {
            requestBuilder.post(postJsonBody.toRequestBody(JSON_MEDIA_TYPE))
        }

        val client = if (accessToken != null) {
            httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
        } else {
            httpClient
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val code = response.code
            val bodyString = response.body?.string().orEmpty()
            if (code !in 200..299) {
                throw RemoteApiException(
                    statusCode = code,
                    retryAfterSeconds = response.header("Retry-After")?.toLongOrNull(),
                    apiDetail = OAuthErrorMapper.extractApiDetail(bodyString),
                )
            }
            if (T::class == Unit::class) {
                @Suppress("UNCHECKED_CAST")
                return@withContext Unit as T
            }
            json.decodeFromString<T>(bodyString)
        }
    }

    suspend fun getGenres(): List<MangaTag> {
        val response: TagListResponse = executeJson("/manga/tag")
        return response.data
            .map(MangaDexMappers::toTag)
            .filter { it.group == "genre" && it.name.isNotBlank() }
            .sortedBy { it.name }
    }

    suspend fun browseManga(
        query: String,
        sort: CatalogSort,
        offset: Int,
        limit: Int = 20,
        languages: Collection<ReadingLanguage>,
        contentRatings: Set<ContentRating>,
        genreTagId: String? = null,
    ): PagedResult<Manga> {
        val params = mutableListOf(
            "limit" to limit.toString(),
            "offset" to offset.toString(),
            "includes[]" to "cover_art",
            "includes[]" to "author",
        )
        ContentRating.sanitize(contentRatings).forEach { rating ->
            params += "contentRating[]" to rating.apiValue
        }
        languages.ifEmpty { ReadingLanguage.defaultEnabled }.forEach { lang ->
            params += "availableTranslatedLanguage[]" to lang.apiCode
        }
        if (!genreTagId.isNullOrBlank()) {
            params += "includedTags[]" to genreTagId
        }
        if (query.isNotBlank()) {
            params += "title" to query.trim()
        } else {
            val orderKey = when (sort) {
                CatalogSort.POPULAR -> "order[followedCount]"
                CatalogSort.RECENTLY_UPDATED -> "order[latestUploadedChapter]"
            }
            params += orderKey to "desc"
        }

        val response: MangaListResponse = executeJson("/manga", params)
        val items = response.data.mapNotNull(MangaDexMappers::toManga)
        val hasMore = offset + response.data.size < response.total && response.data.isNotEmpty()
        return PagedResult(items = items, total = response.total, hasMore = hasMore)
    }

    suspend fun getMangaDetail(mangaId: String): Manga {
        val response: MangaSingleResponse = executeJson(
            path = "/manga/$mangaId",
            params = listOf("includes[]" to "cover_art", "includes[]" to "author"),
        )
        return MangaDexMappers.toManga(response.data)
            ?: throw IOException("This title is excluded by Readex content policy.")
    }

    suspend fun getChapters(
        mangaId: String,
        languages: Collection<ReadingLanguage>,
        contentRatings: Set<ContentRating>,
        offset: Int = 0,
        limit: Int = 60,
    ): PagedResult<Chapter> {
        val params = mutableListOf(
            "limit" to limit.toString(),
            "offset" to offset.toString(),
            "order[volume]" to "desc",
            "order[chapter]" to "desc",
            "includes[]" to "scanlation_group",
        )
        ContentRating.sanitize(contentRatings).forEach { rating ->
            params += "contentRating[]" to rating.apiValue
        }
        languages.ifEmpty { ReadingLanguage.defaultEnabled }.forEach { lang ->
            params += "translatedLanguage[]" to lang.apiCode
        }
        val response: ChapterFeedResponse = executeJson("/manga/$mangaId/feed", params)
        val chapters = response.data.map { MangaDexMappers.toChapter(mangaId, it) }
        val hasMore = offset + response.data.size < response.total && response.data.isNotEmpty()
        return PagedResult(items = chapters, total = response.total, hasMore = hasMore)
    }

    suspend fun getChapterManifest(chapterId: String): ChapterManifest {
        val response: AtHomeResponse = executeJson(
            path = "/at-home/server/$chapterId",
            params = listOf("forcePort443" to "true"),
        )
        val baseUrl = response.baseUrl.trimEnd('/')
        val hash = response.chapter.hash
        val files = response.chapter.data
        if (baseUrl.isBlank() || hash.isBlank() || files.isEmpty()) {
            throw IOException("This chapter has no hosted pages available on MangaDex.")
        }
        val urls = files.map { fileName ->
            val encoded = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
            "$baseUrl/data/$hash/$encoded"
        }
        return ChapterManifest(chapterId = chapterId, pageUrls = urls)
    }

    suspend fun getParentMangaId(chapterId: String): String {
        val response: ChapterSingleResponse = executeJson("/chapter/$chapterId")
        return response.data.relationships
            .firstOrNull { it.type == "manga" && it.id.isNotBlank() }
            ?.id
            ?: throw IOException("Could not identify this chapter's manga.")
    }

    override suspend fun requestToken(form: Map<String, String>): TokenResponse =
        withContext(Dispatchers.IO) {
            val formBody = FormBody.Builder().apply {
                form.forEach { (k, v) -> add(k, v) }
            }.build()
            val request = Request.Builder()
                .url(authTokenUrl)
                .header("User-Agent", USER_AGENT)
                .post(formBody)
                .build()
            val noRedirectClient = httpClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

            noRedirectClient.newCall(request).execute().use { response ->
                val status = response.code
                val body = response.body?.string().orEmpty().take(4096)
                if (status !in 200..299) {
                    throw OAuthErrorMapper.mapTokenFailure(
                        status = status,
                        rawBody = body,
                        refreshing = form["grant_type"] == "refresh_token",
                    )
                }
                json.decodeFromString<TokenResponse>(body)
            }
        }

    override suspend fun getMe(accessToken: String): UserDataDto {
        val response: UserMeResponse = executeJson("/user/me", accessToken = accessToken)
        return response.data
    }

    override suspend fun getAllReadingStatuses(accessToken: String): Map<String, String> {
        val response: AllStatusesResponse = executeJson("/manga/status", accessToken = accessToken)
        return response.statuses
    }

    override suspend fun getSingleReadingStatus(accessToken: String, mangaId: String): String? {
        return try {
            val response: SingleStatusResponse = executeJson("/manga/$mangaId/status", accessToken = accessToken)
            response.status
        } catch (e: RemoteApiException) {
            if (e.statusCode == 404) null else throw e
        }
    }

    override suspend fun getFollowedManga(accessToken: String): List<Manga> {
        val all = mutableListOf<Manga>()
        var offset = 0
        do {
            val response: MangaListResponse = executeJson(
                path = "/user/follows/manga",
                params = listOf(
                    "limit" to "100",
                    "offset" to offset.toString(),
                    "includes[]" to "cover_art",
                    "includes[]" to "author",
                ),
                accessToken = accessToken,
            )
            all += response.data.mapNotNull(MangaDexMappers::toManga)
            offset += response.data.size
        } while (response.data.isNotEmpty() && offset < response.total)
        return all
    }

    override suspend fun getCustomLists(accessToken: String): List<CustomList> {
        val all = mutableListOf<CustomList>()
        var offset = 0
        do {
            val response: CustomListResponse = executeJson(
                path = "/user/list",
                params = listOf("limit" to "100", "offset" to offset.toString()),
                accessToken = accessToken,
            )
            all += response.data.map(MangaDexMappers::toCustomList)
            offset += response.data.size
        } while (response.data.isNotEmpty() && offset < response.total)
        return all
    }

    override suspend fun getMangaByIds(ids: List<String>, ratings: Set<ContentRating>): List<Manga> {
        if (ids.isEmpty()) return emptyList()
        val result = mutableListOf<Manga>()
        for (batch in ids.distinct().chunked(80)) {
            val params = mutableListOf(
                "limit" to "100",
                "includes[]" to "cover_art",
                "includes[]" to "author",
            )
            batch.forEach { params += "ids[]" to it }
            // Always allow all non-pornographic ratings when hydrating user's library titles.
            ContentRating.entries.forEach { params += "contentRating[]" to it.apiValue }
            val response: MangaListResponse = executeJson("/manga", params)
            result += response.data.mapNotNull(MangaDexMappers::toManga)
        }
        return result
    }

    override suspend fun getReadMarkers(accessToken: String, mangaId: String): List<String> {
        val response: ReadMarkersResponse = executeJson("/manga/$mangaId/read", accessToken = accessToken)
        return response.data
    }

    override suspend fun updateReadingStatus(accessToken: String, mangaId: String, status: String?) {
        val payload = json.encodeToString(StatusUpdateRequest(status = status))
        executeJson<Unit>("/manga/$mangaId/status", accessToken = accessToken, postJsonBody = payload)
    }

    override suspend fun updateReadMarker(
        accessToken: String,
        mangaId: String,
        chapterId: String,
        read: Boolean,
    ) {
        val body = if (read) {
            ReadMarkerUpdateRequest(chapterIdsRead = listOf(chapterId))
        } else {
            ReadMarkerUpdateRequest(chapterIdsUnread = listOf(chapterId))
        }
        executeJson<Unit>(
            path = "/manga/$mangaId/read",
            accessToken = accessToken,
            postJsonBody = json.encodeToString(body),
        )
    }

    companion object {
        const val DEFAULT_API_BASE = "https://api.mangadex.org"
        const val DEFAULT_AUTH_URL = "https://auth.mangadex.org/realms/mangadex/protocol/openid-connect/token"
        val USER_AGENT = "Readex/${BuildConfig.VERSION_NAME} (personal Android reader)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
