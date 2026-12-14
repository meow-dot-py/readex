package dev.nestorida.readex

import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.rules.CbzArchive
import dev.nestorida.readex.domain.rules.CbzNaming
import dev.nestorida.readex.domain.rules.CbzPageInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.zip.ZipFile

class CbzNamingAndArchiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun buildsCleanVisibleCbzPathsAndDisambiguatesCollisions() {
        val ch61 = sampleChapter(id = "ch-61-a", volume = null, chapter = "61", lang = "en", group = "AlphaScans")
        val loc1 = CbzNaming.buildLocation("Berserk: Golden Age?", ch61)
        assertEquals("Readex/Berserk Golden Age/Ch 061 [EN].cbz", loc1.relativePath)

        val chWithVol = sampleChapter(id = "ch-61-v", volume = "5", chapter = "61.5", lang = "es-la", group = "LatamTeam")
        val loc2 = CbzNaming.buildLocation("One Piece", chWithVol)
        assertEquals("Readex/One Piece/Vol 05 Ch 061.5 [ES-LATAM].cbz", loc2.relativePath)

        val oneshot = sampleChapter(id = "ch-os", volume = null, chapter = null, title = null, lang = "es", group = "No group")
        assertEquals("Readex/Short Story/Oneshot [ES].cbz", CbzNaming.buildLocation("Short Story", oneshot).relativePath)

        // Second edition of same chapter/language must not overwrite the first.
        val ch61Alt = sampleChapter(id = "ch-61-b", volume = null, chapter = "61", lang = "en", group = "BetaTeam")
        val unique = CbzNaming.buildUniqueLocation(
            mangaTitle = "Berserk: Golden Age?",
            chapter = ch61Alt,
            existingRelativePaths = setOf(loc1.relativePath),
        )
        assertEquals("Readex/Berserk Golden Age/Ch 061 [EN] (BetaTeam).cbz", unique.relativePath)
    }

    @Test
    fun buildsVerifiesAndExtractsStoredCbzInExactOrder() {
        val page1 = tempFolder.newFile("p1.raw").apply { writeBytes(fakeJpeg(1)) }
        val page2 = tempFolder.newFile("p2.raw").apply { writeBytes(fakePng(2)) }
        val page3 = tempFolder.newFile("p3.raw").apply { writeBytes(fakeWebp(3)) }

        val target = File(tempFolder.root, "out.cbz")
        val result = CbzArchive.buildAndVerify(
            pages = listOf(
                CbzPageInput(index = 2, file = page3),
                CbzPageInput(index = 0, file = page1),
                CbzPageInput(index = 1, file = page2),
            ),
            targetFile = target,
        )

        assertEquals(3, result.pageCount)
        assertTrue(result.sizeBytes > 0L)

        ZipFile(target).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            assertEquals(listOf("001.jpg", "002.png", "003.webp"), names)
        }

        val extractDir = File(tempFolder.root, "extracted")
        val extracted = FileInputStream(target).use { CbzArchive.extractImagesFromStream(it, extractDir) }
        assertEquals(listOf("001.jpg", "002.png", "003.webp"), extracted.map { it.name })
        assertTrue(extracted.all { CbzArchive.isValidImageFile(it) })
    }

    @Test
    fun rejectsCorruptImageBytesAndMissingPages() {
        assertNull(CbzArchive.detectImageExtension("<html>404 Not Found</html>".toByteArray()))
        assertFalse(CbzArchive.isValidImageBytes("not an image".toByteArray()))

        val badPage = tempFolder.newFile("bad.raw").apply { writeBytes("<html>error</html>".toByteArray()) }
        val target = File(tempFolder.root, "bad.cbz")
        val failed = runCatching {
            CbzArchive.buildAndVerify(listOf(CbzPageInput(0, badPage)), target)
        }.exceptionOrNull()
        assertTrue(failed is IOException)
        assertFalse(target.exists())
    }

    private fun sampleChapter(
        id: String,
        volume: String?,
        chapter: String?,
        lang: String,
        group: String,
        title: String? = null,
    ) = Chapter(
        id = id,
        mangaId = "m1",
        volume = volume,
        chapter = chapter,
        title = title,
        languageCode = lang,
        scanlationGroup = group,
        externalUrl = null,
        pagesCount = 12,
        publishedAt = null,
    )

    companion object {
        fun fakeJpeg(seed: Int): ByteArray =
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(28) { seed.toByte() }

        fun fakePng(seed: Int): ByteArray =
            byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            ) + ByteArray(24) { seed.toByte() }

        fun fakeWebp(seed: Int): ByteArray =
            "RIFF".toByteArray() + byteArrayOf(0x10, 0, 0, 0) + "WEBP".toByteArray() + ByteArray(20) { seed.toByte() }
    }
}
