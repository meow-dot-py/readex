package dev.nestorida.readex

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.nestorida.readex.data.local.db.ReadexDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseMigrationInstrumentationTest {

    @Test
    fun migration1To2PreservesReadingProgressAndDownloadRecords() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "readex_migration_test.db"
        ctx.deleteDatabase(dbName)

        // Create a minimal version-1 database matching schema v1.
        val helper = object : SQLiteOpenHelper(ctx, dbName, null, 1) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `manga_cache` (
                        `id` TEXT NOT NULL, `title` TEXT NOT NULL, `coverUrl` TEXT NOT NULL,
                        `description` TEXT NOT NULL, `contentRating` TEXT NOT NULL,
                        `publicationStatus` TEXT NOT NULL, `year` INTEGER, `author` TEXT NOT NULL,
                        `tagsJoined` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_progress` (
                        `chapterId` TEXT NOT NULL, `mangaId` TEXT NOT NULL, `mangaTitle` TEXT NOT NULL,
                        `coverUrl` TEXT NOT NULL, `chapterLabel` TEXT NOT NULL, `languageCode` TEXT NOT NULL,
                        `scanlationGroup` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL,
                        `scrollOffsetFraction` REAL NOT NULL, `finished` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`chapterId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_progress_mangaId` ON `reading_progress` (`mangaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_progress_updatedAt` ON `reading_progress` (`updatedAt`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `library_entry` (
                        `ownerId` TEXT NOT NULL, `mangaId` TEXT NOT NULL, `readingStatus` TEXT,
                        `isFollowed` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`ownerId`, `mangaId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_entry_ownerId` ON `library_entry` (`ownerId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_list` (
                        `ownerId` TEXT NOT NULL, `listId` TEXT NOT NULL, `name` TEXT NOT NULL,
                        `visibility` TEXT NOT NULL, `memberIdsJoined` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerId`, `listId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_custom_list_ownerId` ON `custom_list` (`ownerId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `read_marker` (
                        `ownerId` TEXT NOT NULL, `mangaId` TEXT NOT NULL, `chapterId` TEXT NOT NULL,
                        PRIMARY KEY(`ownerId`, `mangaId`, `chapterId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_read_marker_ownerId_mangaId` ON `read_marker` (`ownerId`, `mangaId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_mutation` (
                        `ownerId` TEXT NOT NULL, `dedupeKey` TEXT NOT NULL, `mutationType` TEXT NOT NULL,
                        `mangaId` TEXT NOT NULL, `chapterId` TEXT, `payload` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerId`, `dedupeKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_mutation_ownerId` ON `pending_mutation` (`ownerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_mutation_createdAt` ON `pending_mutation` (`createdAt`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_record` (
                        `chapterId` TEXT NOT NULL, `mangaId` TEXT NOT NULL, `mangaTitle` TEXT NOT NULL,
                        `chapterLabel` TEXT NOT NULL, `languageCode` TEXT NOT NULL, `relativePath` TEXT NOT NULL,
                        `documentUri` TEXT, `sizeBytes` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL,
                        `state` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`chapterId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_record_mangaId` ON `download_record` (`mangaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_record_state` ON `download_record` (`state`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `series_rule` (
                        `mangaId` TEXT NOT NULL, `autoDownloadEnabled` INTEGER NOT NULL,
                        `baselineChapterNumber` REAL, `baselineChapterId` TEXT,
                        `pendingEditionChapterId` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`mangaId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deleted_chapter_tombstone` (
                        `chapterId` TEXT NOT NULL, `mangaId` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`chapterId`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    INSERT INTO reading_progress VALUES
                    ('ch-saved', 'm-1', 'Berserk', '', 'Ch. 1', 'en', 'Group', 14, 42, 0.25, 0, 1000)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO download_record VALUES
                    ('ch-dl', 'm-1', 'Berserk', 'Ch. 1', 'en', 'Readex/Berserk/Ch 001 [EN].cbz', NULL, 1024, 12, 'QUEUED', 2000)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO series_rule VALUES
                    ('m-1', 1, 60.0, 'ch-60', NULL, 3000)
                    """.trimIndent(),
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.close()

        val migrated = Room.databaseBuilder(ctx, ReadexDatabase::class.java, dbName)
            .addMigrations(ReadexDatabase.MIGRATION_1_2, ReadexDatabase.MIGRATION_2_3)
            .build()
        try {
            val progress = migrated.readingProgressDao().getByChapter("ch-saved")
            assertNotNull(progress)
            assertEquals(14, progress!!.pageIndex)
            assertEquals("Berserk", progress.mangaTitle)

            val dl = migrated.downloadDao().getByChapterId("ch-dl")
            assertNotNull(dl)
            assertEquals(0, dl!!.downloadedPages)
            assertEquals(false, dl.isAutomatic)

            val rule = migrated.downloadDao().getRule("m-1")
            assertNotNull(rule)
            assertEquals(true, rule!!.autoDownloadEnabled)
            assertEquals(60.0, rule.baselineChapterNumber ?: 0.0, 0.001)
            assertEquals(false, rule.baselineIsManual)
            assertEquals(0L, rule.lastCheckedAt)
        } finally {
            migrated.close()
            ctx.deleteDatabase(dbName)
        }
    }
}
