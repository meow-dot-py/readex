package dev.nestorida.readex.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "manga_cache")
data class MangaEntity(
    @PrimaryKey val id: String,
    val title: String,
    val coverUrl: String,
    val description: String,
    val contentRating: String,
    val publicationStatus: String,
    val year: Int?,
    val author: String,
    val tagsJoined: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "reading_progress",
    indices = [Index("mangaId"), Index("updatedAt")],
)
data class ReadingProgressEntity(
    @PrimaryKey val chapterId: String,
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
)

@Entity(
    tableName = "library_entry",
    primaryKeys = ["ownerId", "mangaId"],
    indices = [Index("ownerId")],
)
data class LibraryEntryEntity(
    val ownerId: String,
    val mangaId: String,
    val readingStatus: String?,
    val isFollowed: Boolean,
    val updatedAt: Long,
)

@Entity(
    tableName = "custom_list",
    primaryKeys = ["ownerId", "listId"],
    indices = [Index("ownerId")],
)
data class CustomListEntity(
    val ownerId: String,
    val listId: String,
    val name: String,
    val visibility: String,
    val memberIdsJoined: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "read_marker",
    primaryKeys = ["ownerId", "mangaId", "chapterId"],
    indices = [Index(value = ["ownerId", "mangaId"])],
)
data class ReadMarkerEntity(
    val ownerId: String,
    val mangaId: String,
    val chapterId: String,
)

@Entity(
    tableName = "pending_mutation",
    primaryKeys = ["ownerId", "dedupeKey"],
    indices = [Index("ownerId"), Index("createdAt")],
)
data class PendingMutationEntity(
    val ownerId: String,
    val dedupeKey: String, // "status:<mangaId>" or "read:<mangaId>:<chapterId>"
    val mutationType: String, // "STATUS" or "READ_MARKER"
    val mangaId: String,
    val chapterId: String?,
    val payload: String, // status string or "" for clear; "1" / "0" for read marker
    val createdAt: Long,
)

@Entity(
    tableName = "download_record",
    primaryKeys = ["chapterId"],
    indices = [Index("mangaId"), Index("state")],
)
data class DownloadRecordEntity(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterLabel: String,
    val languageCode: String,
    val relativePath: String,
    val documentUri: String?,
    val sizeBytes: Long,
    val pageCount: Int,
    val state: String, // QUEUED, DOWNLOADING, COMPLETED, PAUSED, PAUSED_QUOTA, PAUSED_FOLDER, FAILED
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0") val downloadedPages: Int = 0,
    val errorMessage: String? = null,
    @ColumnInfo(defaultValue = "") val scanlationGroup: String = "",
    @ColumnInfo(defaultValue = "") val coverUrl: String = "",
    val volume: String? = null,
    val chapterNumber: String? = null,
    @ColumnInfo(defaultValue = "0") val isAutomatic: Boolean = false,
)

@Entity(
    tableName = "series_rule",
    primaryKeys = ["mangaId"],
)
data class SeriesRuleEntity(
    val mangaId: String,
    val autoDownloadEnabled: Boolean,
    val baselineChapterNumber: Double?,
    val baselineChapterId: String?,
    val pendingEditionChapterId: String?,
    val updatedAt: Long,
    val lastNotifiedChapterId: String? = null,
    @ColumnInfo(defaultValue = "0") val baselineIsManual: Boolean = false,
    @ColumnInfo(defaultValue = "0") val lastCheckedAt: Long = 0L,
    val lastNote: String? = null,
)

@Entity(
    tableName = "deleted_chapter_tombstone",
    primaryKeys = ["chapterId"],
)
data class DeletedChapterTombstoneEntity(
    val chapterId: String,
    val mangaId: String,
    val deletedAt: Long,
)
