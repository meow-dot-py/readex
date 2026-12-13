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

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM download_record WHERE state = 'COMPLETED'")
    fun observeTotalBytes(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: DownloadRecordEntity)

    @Query("DELETE FROM download_record WHERE chapterId = :chapterId")
    suspend fun delete(chapterId: String)

    @Query("SELECT * FROM series_rule WHERE mangaId = :mangaId")
    fun observeRule(mangaId: String): Flow<SeriesRuleEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: SeriesRuleEntity)
}
