package dev.nestorida.readex.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MangaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MangaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MangaEntity)

    @Query("SELECT * FROM manga_cache WHERE id = :id")
    suspend fun getById(id: String): MangaEntity?

    @Query("SELECT * FROM manga_cache WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<MangaEntity>

    @Query("SELECT * FROM manga_cache")
    fun observeAll(): Flow<List<MangaEntity>>
}

@Dao
interface ReadingProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ReadingProgressEntity)

    @Query("SELECT * FROM reading_progress WHERE chapterId = :chapterId")
    suspend fun getByChapter(chapterId: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress ORDER BY updatedAt DESC LIMIT 1")
    fun observeLatest(): Flow<ReadingProgressEntity?>

    @Query("SELECT * FROM reading_progress WHERE mangaId = :mangaId ORDER BY updatedAt DESC LIMIT 1")
    fun observeLatestForManga(mangaId: String): Flow<ReadingProgressEntity?>

    @Query("SELECT * FROM reading_progress ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 10): Flow<List<ReadingProgressEntity>>

    @Query("SELECT chapterId FROM reading_progress WHERE finished = 1")
    fun observeFinishedChapterIds(): Flow<List<String>>

    @Query("SELECT chapterId FROM reading_progress WHERE finished = 1")
    suspend fun getFinishedChapterIds(): List<String>

    @Query("SELECT chapterId FROM reading_progress WHERE mangaId = :mangaId AND finished = 1")
    fun observeFinishedChapterIdsForManga(mangaId: String): Flow<List<String>>
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_entry WHERE ownerId = :ownerId")
    fun observeEntries(ownerId: String): Flow<List<LibraryEntryEntity>>

    @Query("SELECT * FROM library_entry WHERE ownerId = :ownerId")
    suspend fun getEntries(ownerId: String): List<LibraryEntryEntity>

    @Query("SELECT * FROM library_entry WHERE ownerId = :ownerId AND mangaId = :mangaId")
    fun observeEntry(ownerId: String, mangaId: String): Flow<LibraryEntryEntity?>

    @Query("SELECT * FROM library_entry WHERE ownerId = :ownerId AND mangaId = :mangaId")
    suspend fun getEntry(ownerId: String, mangaId: String): LibraryEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<LibraryEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: LibraryEntryEntity)

    @Query("DELETE FROM library_entry WHERE ownerId = :ownerId")
    suspend fun clearEntries(ownerId: String)

    @Query("SELECT * FROM custom_list WHERE ownerId = :ownerId ORDER BY name COLLATE NOCASE ASC")
    fun observeCustomLists(ownerId: String): Flow<List<CustomListEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomLists(lists: List<CustomListEntity>)

    @Query("DELETE FROM custom_list WHERE ownerId = :ownerId")
    suspend fun clearCustomLists(ownerId: String)

    @Query("SELECT chapterId FROM read_marker WHERE ownerId = :ownerId")
    suspend fun getAllReadMarkers(ownerId: String): List<String>

    @Query("SELECT chapterId FROM read_marker WHERE ownerId = :ownerId")
    fun observeAllReadMarkers(ownerId: String): Flow<List<String>>

    @Query("SELECT chapterId FROM read_marker WHERE ownerId = :ownerId AND mangaId = :mangaId")
    fun observeReadMarkers(ownerId: String, mangaId: String): Flow<List<String>>

    @Query("SELECT chapterId FROM read_marker WHERE ownerId = :ownerId AND mangaId = :mangaId")
    suspend fun getReadMarkers(ownerId: String, mangaId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReadMarkers(markers: List<ReadMarkerEntity>)

    @Query("DELETE FROM read_marker WHERE ownerId = :ownerId AND mangaId = :mangaId")
    suspend fun clearReadMarkersForManga(ownerId: String, mangaId: String)

    @Query("DELETE FROM read_marker WHERE ownerId = :ownerId AND mangaId = :mangaId AND chapterId = :chapterId")
    suspend fun deleteReadMarker(ownerId: String, mangaId: String, chapterId: String)

    @Query("SELECT * FROM pending_mutation WHERE ownerId = :ownerId ORDER BY createdAt ASC")
    suspend fun getPendingMutations(ownerId: String): List<PendingMutationEntity>

    @Query("SELECT COUNT(*) FROM pending_mutation WHERE ownerId = :ownerId")
    fun observePendingCount(ownerId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMutation(mutation: PendingMutationEntity)

    @Query("DELETE FROM pending_mutation WHERE ownerId = :ownerId AND dedupeKey = :dedupeKey AND payload = :payload")
    suspend fun acknowledgeMutation(ownerId: String, dedupeKey: String, payload: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_record ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DownloadRecordEntity>>

    @Query("SELECT * FROM download_record")
    suspend fun getAll(): List<DownloadRecordEntity>

    @Query("SELECT * FROM download_record WHERE mangaId = :mangaId ORDER BY updatedAt DESC")
    fun observeByManga(mangaId: String): Flow<List<DownloadRecordEntity>>

    @Query("SELECT * FROM download_record WHERE chapterId = :chapterId")
    suspend fun getByChapterId(chapterId: String): DownloadRecordEntity?

    @Query("SELECT * FROM download_record WHERE state = :state ORDER BY updatedAt ASC")
    suspend fun getByState(state: String): List<DownloadRecordEntity>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM download_record WHERE state = 'COMPLETED'")
    fun observeTotalBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM download_record WHERE state = 'COMPLETED'")
    suspend fun getTotalCompletedBytes(): Long

    @Query("SELECT relativePath FROM download_record WHERE mangaId = :mangaId AND chapterId != :excludeChapterId")
    suspend fun getRelativePathsForManga(mangaId: String, excludeChapterId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: DownloadRecordEntity)

    @Query(
        "UPDATE download_record SET downloadedPages = :downloadedPages, pageCount = :pageCount, " +
            "updatedAt = :updatedAt WHERE chapterId = :chapterId AND state = 'DOWNLOADING'",
    )
    suspend fun updateProgressIfDownloading(
        chapterId: String,
        downloadedPages: Int,
        pageCount: Int,
        updatedAt: Long,
    ): Int

    @Query("UPDATE download_record SET state = :state, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE chapterId = :chapterId")
    suspend fun updateState(chapterId: String, state: String, errorMessage: String?, updatedAt: Long)

    @Query("DELETE FROM download_record WHERE chapterId = :chapterId")
    suspend fun delete(chapterId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstone(tombstone: DeletedChapterTombstoneEntity)

    @Query("DELETE FROM deleted_chapter_tombstone WHERE chapterId = :chapterId")
    suspend fun deleteTombstone(chapterId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM deleted_chapter_tombstone WHERE chapterId = :chapterId)")
    suspend fun isTombstoned(chapterId: String): Boolean

    @Query("SELECT chapterId FROM deleted_chapter_tombstone")
    suspend fun getAllTombstoneIds(): List<String>

    @Query("SELECT * FROM series_rule WHERE mangaId = :mangaId")
    fun observeRule(mangaId: String): Flow<SeriesRuleEntity?>

    @Query("SELECT * FROM series_rule WHERE mangaId = :mangaId")
    suspend fun getRule(mangaId: String): SeriesRuleEntity?

    @Query("SELECT * FROM series_rule WHERE autoDownloadEnabled = 1 ORDER BY updatedAt DESC")
    suspend fun getEnabledRules(): List<SeriesRuleEntity>

    @Query("SELECT * FROM series_rule WHERE autoDownloadEnabled = 1 ORDER BY updatedAt DESC")
    fun observeEnabledRules(): Flow<List<SeriesRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: SeriesRuleEntity)

    @Query("DELETE FROM series_rule WHERE mangaId = :mangaId")
    suspend fun deleteRule(mangaId: String)
}
