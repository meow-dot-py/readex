package dev.nestorida.readex.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * MangaDex content ratings supported by Readex.
 * `pornographic` is permanently excluded across catalog, library, and downloads.
 */
enum class ContentRating(val apiValue: String, val label: String) {
    SAFE("safe", "Safe"),
    SUGGESTIVE("suggestive", "Suggestive"),
    EROTICA("erotica", "Erotica");

    companion object {
        const val BLOCKED_RATING = "pornographic"

        val defaultEnabled: Set<ContentRating> = entries.toSet()

        fun fromApi(raw: String?): ContentRating? =
            entries.firstOrNull { it.apiValue.equals(raw, ignoreCase = true) }

        fun isPermitted(rawRating: String?): Boolean {
            if (rawRating.isNullOrBlank()) return true
            return !rawRating.equals(BLOCKED_RATING, ignoreCase = true)
        }

        fun sanitize(selected: Set<ContentRating>): List<ContentRating> =
            selected.ifEmpty { setOf(SAFE) }.sortedBy { it.ordinal }
    }
}

enum class ReadingLanguage(
    val apiCode: String,
    val label: String,
    val shortLabel: String,
) {
    ENGLISH("en", "English", "EN"),
    SPANISH_ES("es", "Spanish (Spain)", "ES"),
    SPANISH_LATAM("es-la", "Spanish (Latin America)", "ES-LATAM");

    companion object {
        val defaultEnabled: List<ReadingLanguage> = entries.toList()

        fun fromApi(code: String?): ReadingLanguage? =
            entries.firstOrNull { it.apiCode.equals(code, ignoreCase = true) }

        fun shortLabelFor(code: String): String =
            fromApi(code)?.shortLabel ?: code.uppercase()

        fun labelFor(code: String): String =
            fromApi(code)?.label ?: code.uppercase()
    }
}

enum class ReadingStatus(val apiValue: String, val label: String) {
    READING("reading", "Reading"),
    PLAN_TO_READ("plan_to_read", "Plan to read"),
    ON_HOLD("on_hold", "On hold"),
    REREADING("re_reading", "Rereading"),
    COMPLETED("completed", "Completed"),
    DROPPED("dropped", "Dropped");

    companion object {
        fun fromApi(raw: String?): ReadingStatus? =
            entries.firstOrNull { it.apiValue == raw }
    }
}

enum class ReaderMode(val id: String, val label: String) {
    VERTICAL_SCROLL("scroll", "Vertical scroll"),
    RIGHT_TO_LEFT("rtl", "Right to left"),
    LEFT_TO_RIGHT("ltr", "Left to right");

    companion object {
        fun fromId(id: String?): ReaderMode =
            entries.firstOrNull { it.id == id } ?: VERTICAL_SCROLL
    }
}

enum class PageFit(val id: String, val label: String) {
    FIT_WIDTH("width", "Fit width"),
    FIT_PAGE("page", "Fit page"),
    ORIGINAL("original", "Original size");

    companion object {
        fun fromId(id: String?): PageFit =
            entries.firstOrNull { it.id == id } ?: FIT_WIDTH
    }
}

enum class CatalogSort(
    val label: String,
    val orderKey: String,
    val orderDir: String,
) {
    POPULAR("Popular", "order[followedCount]", "desc"),
    RECENTLY_UPDATED("Recently updated", "order[latestUploadedChapter]", "desc"),
    RELEVANCE("Relevance", "order[relevance]", "desc"),
    HIGHEST_RATED("Highest rated", "order[rating]", "desc"),
    NEWEST_ADDED("Newest added", "order[createdAt]", "desc"),
    YEAR_DESC("Release year", "order[year]", "desc"),
    TITLE_ASC("Title A–Z", "order[title]", "asc");

    companion object {
        fun fromKeyword(raw: String): CatalogSort? = when (raw.trim().lowercase()) {
            "popular", "follows", "followed" -> POPULAR
            "updated", "recent", "latest" -> RECENTLY_UPDATED
            "relevance", "relevant" -> RELEVANCE
            "rating", "rated", "top" -> HIGHEST_RATED
            "newest", "created", "new" -> NEWEST_ADDED
            "year" -> YEAR_DESC
            "title", "az", "alpha" -> TITLE_ASC
            else -> null
        }
    }
}

enum class PublicationStatus(val apiValue: String, val label: String) {
    ONGOING("ongoing", "Ongoing"),
    COMPLETED("completed", "Completed"),
    HIATUS("hiatus", "Hiatus"),
    CANCELLED("cancelled", "Cancelled");

    companion object {
        fun fromApi(raw: String?): PublicationStatus? =
            entries.firstOrNull { it.apiValue.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class PublicationDemographic(val apiValue: String, val label: String) {
    SHOUNEN("shounen", "Shounen"),
    SHOUJO("shoujo", "Shoujo"),
    SEINEN("seinen", "Seinen"),
    JOSEI("josei", "Josei"),
    NONE("none", "None");

    companion object {
        fun fromApi(raw: String?): PublicationDemographic? =
            entries.firstOrNull { it.apiValue.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class OriginalLanguage(val apiCode: String, val label: String, val shortLabel: String) {
    JAPANESE("ja", "Japanese (Manga)", "JP"),
    KOREAN("ko", "Korean (Manhwa)", "KR"),
    CHINESE("zh", "Chinese (Manhua)", "ZH"),
    CHINESE_HK("zh-hk", "Chinese HK", "ZH-HK"),
    ENGLISH("en", "English", "EN"),
    SPANISH("es", "Spanish", "ES");

    companion object {
        fun fromApi(raw: String?): OriginalLanguage? = when (raw?.trim()?.lowercase()) {
            "ja", "jp", "japanese", "manga" -> JAPANESE
            "ko", "kr", "korean", "manhwa" -> KOREAN
            "zh", "cn", "chinese", "manhua" -> CHINESE
            "zh-hk", "hk" -> CHINESE_HK
            "en", "english" -> ENGLISH
            "es", "spanish" -> SPANISH
            else -> null
        }
    }
}

enum class TagCombineMode(val apiValue: String, val label: String) {
    AND("AND", "AND"),
    OR("OR", "OR");

    companion object {
        fun fromApi(raw: String?): TagCombineMode? =
            entries.firstOrNull { it.apiValue.equals(raw?.trim(), ignoreCase = true) }
    }
}

data class CreatorRef(
    val id: String,
    val name: String,
)

data class AuthorLink(
    val label: String,
    val url: String,
)

data class AuthorProfile(
    val id: String,
    val name: String,
    val biography: String,
    val links: List<AuthorLink>,
)

data class CatalogFilter(
    val titleQuery: String = "",
    val sort: CatalogSort = CatalogSort.POPULAR,
    val includedTagIds: Set<String> = emptySet(),
    val includedTagsMode: TagCombineMode = TagCombineMode.AND,
    val excludedTagIds: Set<String> = emptySet(),
    val excludedTagsMode: TagCombineMode = TagCombineMode.OR,
    val statuses: Set<PublicationStatus> = emptySet(),
    val demographics: Set<PublicationDemographic> = emptySet(),
    val originalLanguages: Set<OriginalLanguage> = emptySet(),
    val translatedLanguages: Set<ReadingLanguage> = emptySet(),
    val contentRatings: Set<ContentRating> = emptySet(),
    val year: Int? = null,
    val hasAvailableChapters: Boolean = false,
    val authorIds: Set<String> = emptySet(),
    val artistIds: Set<String> = emptySet(),
    val authorOrArtistId: String? = null,
) {
    val activeFilterCount: Int
        get() = includedTagIds.size +
            excludedTagIds.size +
            statuses.size +
            demographics.size +
            originalLanguages.size +
            translatedLanguages.size +
            contentRatings.size +
            (if (year != null) 1 else 0) +
            (if (hasAvailableChapters) 1 else 0) +
            authorIds.size +
            artistIds.size +
            (if (!authorOrArtistId.isNullOrBlank()) 1 else 0)

    val hasNonDefaultFilters: Boolean
        get() = activeFilterCount > 0 || sort != CatalogSort.POPULAR
}

data class MangaTag(
    val id: String,
    val name: String,
    val group: String,
)

data class Manga(
    val id: String,
    val title: String,
    val coverUrl: String,
    val description: String = "",
    val contentRating: ContentRating = ContentRating.SAFE,
    val publicationStatus: String = "",
    val year: Int? = null,
    val author: String = "",
    val tags: List<String> = emptyList(),
    val authors: List<CreatorRef> = emptyList(),
    val artists: List<CreatorRef> = emptyList(),
    val tagItems: List<MangaTag> = emptyList(),
)

data class Chapter(
    val id: String,
    val mangaId: String,
    val volume: String?,
    val chapter: String?,
    val title: String?,
    val languageCode: String,
    val scanlationGroup: String,
    val externalUrl: String?,
    val pagesCount: Int,
    val publishedAt: String?,
) {
    val isExternal: Boolean get() = !externalUrl.isNullOrBlank()

    val shortNumber: String
        get() = when {
            !chapter.isNullOrBlank() -> "Ch. $chapter"
            !volume.isNullOrBlank() -> "Vol. $volume"
            else -> "Oneshot"
        }

    val displayLabel: String
        get() = listOfNotNull(
            volume?.takeIf { it.isNotBlank() }?.let { "Vol. $it" },
            chapter?.takeIf { it.isNotBlank() }?.let { "Ch. $it" },
            title?.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { "Unnumbered chapter" }

    fun formattedDate(
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId),
    ): String? = formatIsoChapterDate(publishedAt, zoneId, today)
}

fun formatIsoChapterDate(
    isoTimestamp: String?,
    zoneId: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zoneId),
): String? {
    if (isoTimestamp.isNullOrBlank()) return null
    val instant = runCatching { OffsetDateTime.parse(isoTimestamp).toInstant() }
        .recoverCatching { Instant.parse(isoTimestamp) }
        .getOrNull() ?: return null
    val date = instant.atZone(zoneId).toLocalDate()
    val daysAgo = ChronoUnit.DAYS.between(date, today)
    return when {
        daysAgo == 0L -> "Today"
        daysAgo == 1L -> "Yesterday"
        daysAgo in 2L..6L -> "${daysAgo}d ago"
        date.year == today.year -> date.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
        else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH))
    }
}

data class ChapterManifest(
    val chapterId: String,
    val pageUrls: List<String>,
    val isLocalOffline: Boolean = false,
)

enum class DownloadState(val dbValue: String) {
    QUEUED("QUEUED"),
    DOWNLOADING("DOWNLOADING"),
    COMPLETED("COMPLETED"),
    PAUSED("PAUSED"),
    PAUSED_QUOTA("PAUSED_QUOTA"),
    PAUSED_FOLDER("PAUSED_FOLDER"),
    FAILED("FAILED");

    val isTerminalComplete: Boolean get() = this == COMPLETED
    val isInFlight: Boolean get() = this == QUEUED || this == DOWNLOADING
    val isPausedOrFailed: Boolean get() = this == PAUSED || this == PAUSED_QUOTA || this == PAUSED_FOLDER || this == FAILED

    companion object {
        fun fromDb(raw: String?): DownloadState =
            entries.firstOrNull { it.dbValue == raw } ?: FAILED
    }
}

data class DownloadItem(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val coverUrl: String,
    val chapterLabel: String,
    val volume: String?,
    val chapterNumber: String?,
    val languageCode: String,
    val scanlationGroup: String,
    val relativePath: String,
    val documentUri: String?,
    val sizeBytes: Long,
    val pageCount: Int,
    val downloadedPages: Int,
    val state: DownloadState,
    val errorMessage: String?,
    val isAutomatic: Boolean,
    val updatedAt: Long,
) {
    val progressFraction: Float
        get() = when {
            state == DownloadState.COMPLETED -> 1f
            pageCount <= 0 -> 0f
            else -> (downloadedPages.toFloat() / pageCount.toFloat()).coerceIn(0f, 1f)
        }
}

data class SeriesAutoRule(
    val mangaId: String,
    val enabled: Boolean,
    val baselineChapter: Int?,
    val baselineChapterId: String?,
    val baselineIsManual: Boolean,
    val pendingEditionChapterId: String?,
    val lastNotifiedChapterId: String?,
    val lastCheckedAt: Long,
    val lastNote: String?,
    val updatedAt: Long,
)

data class ReadingProgress(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val coverUrl: String,
    val chapterLabel: String,
    val languageCode: String,
    val scanlationGroup: String,
    val pageIndex: Int,
    val pageCount: Int,
    val scrollOffsetFraction: Float,
    val finished: Boolean,
    val updatedAt: Long,
) {
    val progressFraction: Float
        get() = when {
            finished -> 1f
            pageCount <= 0 -> 0f
            else -> ((pageIndex + 1).toFloat() / pageCount.toFloat()).coerceIn(0f, 1f)
        }
}

data class UserIdentity(
    val id: String,
    val username: String,
)

data class CustomList(
    val id: String,
    val name: String,
    val visibility: String,
    val mangaIds: List<String>,
)

data class LibraryEntryView(
    val manga: Manga,
    val status: ReadingStatus?,
    val isFollowed: Boolean,
)

data class LibrarySnapshot(
    val entries: List<LibraryEntryView>,
    val customLists: List<CustomList>,
    val mangaById: Map<String, Manga>,
    val pendingMutationsCount: Int,
)

data class AppPreferences(
    val readerMode: ReaderMode = ReaderMode.VERTICAL_SCROLL,
    val pageFit: PageFit = PageFit.FIT_WIDTH,
    val zoom: Float = 1f,
    val simultaneousPageLoads: Int = 2,
    val pagesToPreload: Int = 2,
    val enabledLanguages: Set<ReadingLanguage> = ReadingLanguage.defaultEnabled.toSet(),
    val enabledContentRatings: Set<ContentRating> = ContentRating.defaultEnabled,
    val autoDownloadNextChapter: Boolean = true,
    val wifiOnlyDownloads: Boolean = true,
    val storageQuotaMb: Int = 250,
    val notificationsEnabled: Boolean = true,
    val storageFolderUri: String = "",
    val appLockEnabled: Boolean = false,
    val lockTimeoutSeconds: Int = 0,
    val secureScreenEnabled: Boolean = true,
)
