package dev.nestorida.readex.data.remote

import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.CustomList
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class MangaListResponse(
    val data: List<MangaDataDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class MangaSingleResponse(
    val data: MangaDataDto,
)

@Serializable
data class MangaDataDto(
    val id: String,
    val attributes: MangaAttributesDto = MangaAttributesDto(),
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
data class MangaAttributesDto(
    val title: Map<String, String> = emptyMap(),
    val altTitles: List<Map<String, String>> = emptyList(),
    val description: Map<String, String> = emptyMap(),
    val status: String? = null,
    val year: Int? = null,
    val contentRating: String? = null,
    val tags: List<TagDto> = emptyList(),
)

@Serializable
data class TagListResponse(
    val data: List<TagDto> = emptyList(),
)

@Serializable
data class TagDto(
    val id: String,
    val attributes: TagAttributesDto = TagAttributesDto(),
)

@Serializable
data class TagAttributesDto(
    val name: Map<String, String> = emptyMap(),
    val group: String = "",
)

@Serializable
data class RelationshipDto(
    val id: String = "",
    val type: String = "",
    val attributes: JsonObject? = null,
)

@Serializable
data class ChapterFeedResponse(
    val data: List<ChapterDataDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class ChapterSingleResponse(
    val data: ChapterDataDto,
)

@Serializable
data class ChapterDataDto(
    val id: String,
    val attributes: ChapterAttributesDto = ChapterAttributesDto(),
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
data class ChapterAttributesDto(
    val volume: String? = null,
    val chapter: String? = null,
    val title: String? = null,
    val translatedLanguage: String = "",
    val externalUrl: String? = null,
    val pages: Int = 0,
    val publishAt: String? = null,
    val readableAt: String? = null,
)

@Serializable
data class AtHomeResponse(
    val baseUrl: String = "",
    val chapter: AtHomeChapterDto = AtHomeChapterDto(),
)

@Serializable
data class AtHomeChapterDto(
    val hash: String = "",
    val data: List<String> = emptyList(),
)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 900L,
)

@Serializable
data class UserMeResponse(
    val data: UserDataDto,
)

@Serializable
data class UserDataDto(
    val id: String,
    val attributes: UserAttributesDto = UserAttributesDto(),
)

@Serializable
data class UserAttributesDto(
    val username: String = "",
)

@Serializable
data class AllStatusesResponse(
    val statuses: Map<String, String> = emptyMap(),
)

@Serializable
data class SingleStatusResponse(
    val status: String? = null,
)

@Serializable
data class ReadMarkersResponse(
    val data: List<String> = emptyList(),
)

@Serializable
data class CustomListResponse(
    val data: List<CustomListDataDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class CustomListDataDto(
    val id: String,
    val attributes: CustomListAttributesDto = CustomListAttributesDto(),
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
data class CustomListAttributesDto(
    val name: String = "",
    val visibility: String = "private",
)

@Serializable
data class StatusUpdateRequest(
    val status: String?,
)

@Serializable
data class ReadMarkerUpdateRequest(
    val chapterIdsRead: List<String>? = null,
    val chapterIdsUnread: List<String>? = null,
)

@Serializable
data class AtHomeReportRequest(
    val url: String,
    val success: Boolean,
    val cached: Boolean,
    val bytes: Long,
    val duration: Long,
)

object MangaDexMappers {
    fun Map<String, String>.localized(preferred: String = "en"): String =
        this[preferred]?.takeIf { it.isNotBlank() }
            ?: values.firstOrNull { it.isNotBlank() }
            ?: ""

    private fun JsonObject?.stringField(key: String): String =
        (this?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun toManga(dto: MangaDataDto): Manga? {
        if (!ContentRating.isPermitted(dto.attributes.contentRating)) return null
        val rating = ContentRating.fromApi(dto.attributes.contentRating) ?: ContentRating.SAFE

        val coverFile = dto.relationships
            .firstOrNull { it.type == "cover_art" }
            ?.attributes
            .stringField("fileName")
        val coverUrl = if (coverFile.isBlank()) {
            ""
        } else {
            "https://uploads.mangadex.org/covers/${dto.id}/$coverFile.512.jpg"
        }

        val englishAlt = dto.attributes.altTitles
            .firstOrNull { !it["en"].isNullOrBlank() }
            ?.get("en")
        val title = dto.attributes.title["en"]?.takeIf { it.isNotBlank() }
            ?: englishAlt
            ?: dto.attributes.title.localized()
            .ifBlank { "Untitled" }

        val author = dto.relationships
            .firstOrNull { it.type == "author" }
            ?.attributes
            .stringField("name")

        val tags = dto.attributes.tags
            .mapNotNull { it.attributes.name.localized().takeIf(String::isNotBlank) }
            .take(8)

        return Manga(
            id = dto.id,
            title = title,
            coverUrl = coverUrl,
            description = dto.attributes.description.localized(),
            contentRating = rating,
            publicationStatus = dto.attributes.status.orEmpty(),
            year = dto.attributes.year,
            author = author,
            tags = tags,
        )
    }

    fun toChapter(mangaId: String, dto: ChapterDataDto): Chapter {
        val groups = dto.relationships
            .filter { it.type == "scanlation_group" }
            .mapNotNull { it.attributes.stringField("name").takeIf(String::isNotBlank) }
            .distinct()
        return Chapter(
            id = dto.id,
            mangaId = mangaId,
            volume = dto.attributes.volume,
            chapter = dto.attributes.chapter,
            title = dto.attributes.title,
            languageCode = dto.attributes.translatedLanguage,
            scanlationGroup = groups.joinToString(", ").ifBlank { "No group" },
            externalUrl = dto.attributes.externalUrl,
            pagesCount = dto.attributes.pages,
            publishedAt = dto.attributes.readableAt ?: dto.attributes.publishAt,
        )
    }

    fun toTag(dto: TagDto): MangaTag = MangaTag(
        id = dto.id,
        name = dto.attributes.name.localized(),
        group = dto.attributes.group,
    )

    fun toCustomList(dto: CustomListDataDto): CustomList = CustomList(
        id = dto.id,
        name = dto.attributes.name.ifBlank { "Untitled list" },
        visibility = dto.attributes.visibility.replaceFirstChar { it.uppercase() },
        mangaIds = dto.relationships
            .filter { it.type == "manga" && it.id.isNotBlank() }
            .map { it.id }
            .distinct(),
    )
}
