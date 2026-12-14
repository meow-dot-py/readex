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

enum class CatalogSort(val label: String) {
    POPULAR("Popular"),
    RECENTLY_UPDATED("Recently updated"),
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
