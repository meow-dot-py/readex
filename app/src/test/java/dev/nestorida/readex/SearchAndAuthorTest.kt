package dev.nestorida.readex

import dev.nestorida.readex.data.remote.ApiRateLimiter
import dev.nestorida.readex.data.remote.AuthorAttributesDto
import dev.nestorida.readex.data.remote.AuthorDataDto
import dev.nestorida.readex.data.remote.MangaAttributesDto
import dev.nestorida.readex.data.remote.MangaDataDto
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.data.remote.MangaDexMappers
import dev.nestorida.readex.data.remote.RelationshipDto
import dev.nestorida.readex.data.remote.TagAttributesDto
import dev.nestorida.readex.data.remote.TagDto
import dev.nestorida.readex.domain.model.CatalogFilter
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.OriginalLanguage
import dev.nestorida.readex.domain.model.PublicationDemographic
import dev.nestorida.readex.domain.model.PublicationStatus
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.TagCombineMode
import dev.nestorida.readex.domain.rules.SearchQueryParser
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAndAuthorTest {

    @Test
    fun parsesComplexOperatorsQuotesAndBlocksPornographic() {
        val parsed = SearchQueryParser.parse(
            """author:"Kentaro Miura" artist:'Yusuke Murata' +tag:action tag:"slice of life" -tag:harem mode:or exmode:and status:completed,hiatus demo:seinen orig:ja,ko lang:es-la year:2024 sort:rating chapters:yes rating:pornographic rating:safe golden age""",
        )

        assertEquals("golden age", parsed.titleText)
        assertEquals(listOf("Kentaro Miura"), parsed.authorNames)
        assertEquals(listOf("Yusuke Murata"), parsed.artistNames)
        assertEquals(listOf("action", "slice of life"), parsed.includedTagNames)
        assertEquals(listOf("harem"), parsed.excludedTagNames)
        assertEquals(TagCombineMode.OR, parsed.includedTagsMode)
        assertEquals(TagCombineMode.AND, parsed.excludedTagsMode)
        assertEquals(setOf(PublicationStatus.COMPLETED, PublicationStatus.HIATUS), parsed.statuses)
        assertEquals(setOf(PublicationDemographic.SEINEN), parsed.demographics)
        assertEquals(setOf(OriginalLanguage.JAPANESE, OriginalLanguage.KOREAN), parsed.originalLanguages)
        assertEquals(setOf(ReadingLanguage.SPANISH_LATAM), parsed.translatedLanguages)
        assertEquals(setOf(ContentRating.SAFE), parsed.contentRatings)
        assertEquals(2024, parsed.year)
        assertEquals(CatalogSort.HIGHEST_RATED, parsed.sort)
        assertEquals(true, parsed.hasAvailableChapters)
        assertTrue(parsed.warnings.any { it.contains("Pornographic", ignoreCase = true) })
    }

    @Test
    fun browseMangaSendsFullAdvancedQueryParamsToMangaDex() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":[],"total":0}"""))
        server.start()
        try {
            val api = MangaDexApi(
                rateLimiter = ApiRateLimiter(minIntervalMillis = 0L),
                apiBaseUrl = server.url("/").toString(),
            )
            val filter = CatalogFilter(
                titleQuery = "chainsaw",
                sort = CatalogSort.HIGHEST_RATED,
                includedTagIds = setOf("tag-1", "tag-2"),
                includedTagsMode = TagCombineMode.OR,
                excludedTagIds = setOf("tag-3"),
                excludedTagsMode = TagCombineMode.AND,
                statuses = setOf(PublicationStatus.ONGOING, PublicationStatus.COMPLETED),
                demographics = setOf(PublicationDemographic.SHOUNEN),
                originalLanguages = setOf(OriginalLanguage.JAPANESE),
                translatedLanguages = setOf(ReadingLanguage.ENGLISH),
                contentRatings = setOf(ContentRating.SAFE, ContentRating.SUGGESTIVE),
                year = 2018,
                hasAvailableChapters = true,
                authorIds = setOf("auth-1"),
                artistIds = setOf("art-2"),
            )

            api.browseManga(
                filter = filter,
                defaultLanguages = ReadingLanguage.defaultEnabled,
                defaultContentRatings = ContentRating.defaultEnabled,
                offset = 20,
                limit = 20,
            )

            val url = server.takeRequest().requestUrl!!
            assertEquals("/manga", url.encodedPath)
            assertEquals("chainsaw", url.queryParameter("title"))
            assertEquals(listOf("tag-1", "tag-2"), url.queryParameterValues("includedTags[]"))
            assertEquals("OR", url.queryParameter("includedTagsMode"))
            assertEquals(listOf("tag-3"), url.queryParameterValues("excludedTags[]"))
            assertEquals("AND", url.queryParameter("excludedTagsMode"))
            assertEquals(listOf("ongoing", "completed"), url.queryParameterValues("status[]"))
            assertEquals(listOf("shounen"), url.queryParameterValues("publicationDemographic[]"))
            assertEquals(listOf("ja"), url.queryParameterValues("originalLanguage[]"))
            assertEquals(listOf("en"), url.queryParameterValues("availableTranslatedLanguage[]"))
            assertEquals("2018", url.queryParameter("year"))
            assertEquals("true", url.queryParameter("hasAvailableChapters"))
            assertEquals(listOf("auth-1"), url.queryParameterValues("authors[]"))
            assertEquals(listOf("art-2"), url.queryParameterValues("artists[]"))
            assertEquals("desc", url.queryParameter("order[rating]"))
            assertFalse(url.queryParameterValues("contentRating[]").contains("pornographic"))
            assertTrue(url.queryParameterValues("includes[]").contains("artist"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun mapsAuthorProfileSafelyAndExtractsAuthorsArtistsAndTagItems() {
        val authorDto = AuthorDataDto(
            id = "auth-99",
            attributes = AuthorAttributesDto(
                name = "Tatsuki Fujimoto",
                biography = mapOf("en" to "Creator of Chainsaw Man."),
                twitter = "https://twitter.com/nagayama_koharu",
                pixiv = "javascript:alert(1)",
                website = "  ",
            ),
        )
        val profile = MangaDexMappers.toAuthorProfile(authorDto)
        assertEquals("Tatsuki Fujimoto", profile.name)
        assertEquals("Creator of Chainsaw Man.", profile.biography)
        assertEquals(1, profile.links.size)
        assertEquals("Twitter / X", profile.links.single().label)

        val mangaDto = MangaDataDto(
            id = "m-1",
            attributes = MangaAttributesDto(
                title = mapOf("en" to "Look Back"),
                contentRating = "safe",
                status = "completed",
                tags = listOf(
                    TagDto(id = "t-1", attributes = TagAttributesDto(name = mapOf("en" to "Drama"), group = "genre")),
                    TagDto(id = "t-2", attributes = TagAttributesDto(name = mapOf("en" to "Oneshot"), group = "format")),
                ),
            ),
            relationships = listOf(
                RelationshipDto(id = "a-1", type = "author", attributes = buildJsonObject { put("name", "Author One") }),
                RelationshipDto(id = "a-2", type = "artist", attributes = buildJsonObject { put("name", "Artist Two") }),
            ),
        )
        val manga = MangaDexMappers.toManga(mangaDto)!!
        assertEquals(1, manga.authors.size)
        assertEquals("Author One", manga.authors.single().name)
        assertEquals(1, manga.artists.size)
        assertEquals("Artist Two", manga.artists.single().name)
        assertEquals(listOf("t-1", "t-2"), manga.tagItems.map { it.id })
    }

    @Test
    fun parsesApostrophesInTitlesAndUnclosedQuotesCleanly() {
        val komi = SearchQueryParser.parse("Komi Can't Communicate status:ongoing")
        assertEquals("Komi Can't Communicate", komi.titleText)
        assertEquals(setOf(PublicationStatus.ONGOING), komi.statuses)

        val jojo = SearchQueryParser.parse("JoJo's Bizarre Adventure demo:seinen")
        assertEquals("JoJo's Bizarre Adventure", jojo.titleText)
        assertEquals(setOf(PublicationDemographic.SEINEN), jojo.demographics)

        val unclosed = SearchQueryParser.parse("""author:"Kentaro Miura""")
        assertEquals(listOf("Kentaro Miura"), unclosed.authorNames)
    }

    @Test
    fun deserializesEmptyPhpArrayLocalizedMapsFromAuthorAndMangaEndpoints() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"id":"auth-empty-bio","attributes":{"name":"Eiichiro Oda","biography":[],"twitter":"https://twitter.com/eiichiro_staff"}}}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"data":[{"id":"m-empty","attributes":{"title":{"en":"Test"},"altTitles":[[]],"description":[],"status":"ongoing","contentRating":"safe","tags":[]},"relationships":[]}],"total":1}""",
            ),
        )
        server.start()
        try {
            val api = MangaDexApi(
                rateLimiter = ApiRateLimiter(minIntervalMillis = 0L),
                apiBaseUrl = server.url("/").toString(),
            )
            val profile = api.getAuthorProfile("auth-empty-bio")
            assertEquals("Eiichiro Oda", profile.name)
            assertEquals("", profile.biography)
            assertEquals(1, profile.links.size)

            val page = api.browseManga(
                filter = CatalogFilter(),
                defaultLanguages = ReadingLanguage.defaultEnabled,
                defaultContentRatings = ContentRating.defaultEnabled,
                offset = 0,
            )
            assertEquals(1, page.items.size)
            assertEquals("Test", page.items.single().title)
            assertEquals("", page.items.single().description)
        } finally {
            server.shutdown()
        }
    }
}
