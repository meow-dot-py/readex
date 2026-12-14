package dev.nestorida.readex.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 2,
    exportSchema = true,
)
abstract class ReadexDatabase : RoomDatabase() {
    abstract fun mangaDao(): MangaDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun libraryDao(): LibraryDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_record ADD COLUMN downloadedPages INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_record ADD COLUMN errorMessage TEXT")
                db.execSQL("ALTER TABLE download_record ADD COLUMN scanlationGroup TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE download_record ADD COLUMN coverUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE download_record ADD COLUMN volume TEXT")
                db.execSQL("ALTER TABLE download_record ADD COLUMN chapterNumber TEXT")
                db.execSQL("ALTER TABLE download_record ADD COLUMN isAutomatic INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): ReadexDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ReadexDatabase::class.java,
                "readex.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
