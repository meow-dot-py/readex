package dev.nestorida.readex.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MangaEntity::class,
        ReadingProgressEntity::class,
        LibraryEntryEntity::class,
        CustomListEntity::class,
        ReadMarkerEntity::class,
        PendingMutationEntity::class,
        DownloadRecordEntity::class,
        SeriesRuleEntity::class,
        DeletedChapterTombstoneEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ReadexDatabase : RoomDatabase() {
    abstract fun mangaDao(): MangaDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun libraryDao(): LibraryDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun build(context: Context): ReadexDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ReadexDatabase::class.java,
                "readex.db",
            ).build()
    }
}
