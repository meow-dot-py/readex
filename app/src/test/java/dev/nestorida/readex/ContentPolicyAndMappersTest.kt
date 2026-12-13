package dev.nestorida.readex

import dev.nestorida.readex.data.remote.ChapterAttributesDto
import dev.nestorida.readex.data.remote.ChapterDataDto
import dev.nestorida.readex.data.remote.MangaAttributesDto
import dev.nestorida.readex.data.remote.MangaDataDto
import dev.nestorida.readex.data.remote.MangaDexMappers
import dev.nestorida.readex.data.remote.RelationshipDto
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.formatIsoChapterDate
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ContentPolicyAndMappersTest {

    @Test
    fun pornographicContentIsAlwaysRejected() {
        assertFalse(ContentRating.isPermitted("pornographic"))
        assertFalse(ContentRating.isPermitted("PORNOGRAPHIC"))
        assertTrue(ContentRating.isPermitted("safe"))
        assertTrue(ContentRating.isPermitted("suggestive"))
        assertTrue(ContentRating.isPermitted("erotica"))

        val blocked = MangaDataDto(
            id = "blocked-id",
            attributes = MangaAttributesDto(
                title = mapOf("en" to "Blocked"),
                contentRating = "pornographic",
            ),
        )
        assertNull(MangaDexMappers.toManga(blocked))

        val erotica = MangaDataDto(
            id = "ok-erotica",
            attributes = MangaAttributesDto(
                title = mapOf("en" to "Allowed Erotica"),
                contentRating = "erotica",
            ),
        )
        val mapped = MangaDexMappers.toManga(erotica)
        assertNotNull(mapped)
        assertEquals(ContentRating.EROTICA, mapped!!.contentRating)
    }

    @Test
    fun sanitizeNeverReturnsEmptyAndExcludesBlocked() {
        val sanitized = ContentRating.sanitize(emptySet())
        assertEquals(listOf(ContentRating.SAFE), sanitized)
        assertTrue(ContentRating.defaultEnabled.containsAll(listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE, ContentRating.EROTICA)))
        assertFalse(ContentRating.entries.any { it.apiValue == ContentRating.BLOCKED_RATING })
    }

    @Test
    fun mangaMapperExtractsEnglishAltTitleCoverAndAuthor() {
        val dto = MangaDataDto(
            id = "m-1",
            attributes = MangaAttributesDto(
                title = mapOf("ja-ro" to "Tongari Boushi no Atelier"),
                altTitles = listOf(mapOf("en" to "Witch Hat Atelier")),
                description = mapOf("en" to "Magic & ink"),
                contentRating = "suggestive",
                status = "ongoing",
                year = 2016,
            ),
            relationships = listOf(
                RelationshipDto(
                    id = "c-1",
                    type = "cover_art",
                    attributes = buildJsonObject { put("fileName", "cover.jpg") },
                ),
                RelationshipDto(
                    id = "a-1",
                    type = "author",
                    attributes = buildJsonObject { put("name", "Kamome Shirahama") },
                ),
            ),
        )
        val manga = MangaDexMappers.toManga(dto)!!
        assertEquals("Witch Hat Atelier", manga.title)
        assertEquals("https://uploads.mangadex.org/covers/m-1/cover.jpg.512.jpg", manga.coverUrl)
        assertEquals("Kamome Shirahama", manga.author)
        assertEquals(ContentRating.SUGGESTIVE, manga.contentRating)
    }

    @Test
    fun chapterMapperFormatsDisplayLabelAndGroups() {
        val dto = ChapterDataDto(
            id = "ch-1",
            attributes = ChapterAttributesDto(
                volume = "10",
                chapter = "61",
                title = "Starlight",
                translatedLanguage = "es-la",
                pages = 28,
            ),
            relationships = listOf(
                RelationshipDto(
                    id = "g-1",
                    type = "scanlation_group",
                    attributes = buildJsonObject { put("name", "Glasshouse Scans") },
                ),
            ),
        )
        val chapter = MangaDexMappers.toChapter("m-1", dto)
        assertEquals("Vol. 10 · Ch. 61 · Starlight", chapter.displayLabel)
        assertEquals("Ch. 61", chapter.shortNumber)
        assertEquals("Glasshouse Scans", chapter.scanlationGroup)
        assertFalse(chapter.isExternal)
    }

    @Test
    fun chapterDateFormatsRelativeAndAbsoluteDates() {
        val today = LocalDate.of(2026, 12, 13)
        val utc = ZoneOffset.UTC
        assertEquals("Today", formatIsoChapterDate("2026-12-13T03:00:00+00:00", utc, today))
        assertEquals("Yesterday", formatIsoChapterDate("2026-12-12T18:30:00+00:00", utc, today))
        assertEquals("4d ago", formatIsoChapterDate("2026-12-09T12:00:00+00:00", utc, today))
        assertEquals("Oct 5", formatIsoChapterDate("2026-10-05T12:00:00+00:00", utc, today))
        assertEquals("Nov 18, 2024", formatIsoChapterDate("2024-11-18T12:00:00+00:00", utc, today))
        assertNull(formatIsoChapterDate(null, utc, today))
    }
}
