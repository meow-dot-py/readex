package dev.nestorida.readex.domain.rules

import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.OriginalLanguage
import dev.nestorida.readex.domain.model.PublicationDemographic
import dev.nestorida.readex.domain.model.PublicationStatus
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.TagCombineMode

data class ParsedSearchQuery(
    val titleText: String = "",
    val authorNames: List<String> = emptyList(),
    val artistNames: List<String> = emptyList(),
    val creatorNames: List<String> = emptyList(),
    val includedTagNames: List<String> = emptyList(),
    val excludedTagNames: List<String> = emptyList(),
    val includedTagsMode: TagCombineMode? = null,
    val excludedTagsMode: TagCombineMode? = null,
    val statuses: Set<PublicationStatus> = emptySet(),
    val demographics: Set<PublicationDemographic> = emptySet(),
    val originalLanguages: Set<OriginalLanguage> = emptySet(),
    val translatedLanguages: Set<ReadingLanguage> = emptySet(),
    val contentRatings: Set<ContentRating> = emptySet(),
    val year: Int? = null,
    val hasAvailableChapters: Boolean? = null,
    val sort: CatalogSort? = null,
    val warnings: List<String> = emptyList(),
) {
    val hasOperators: Boolean
        get() = authorNames.isNotEmpty() ||
            artistNames.isNotEmpty() ||
            creatorNames.isNotEmpty() ||
            includedTagNames.isNotEmpty() ||
            excludedTagNames.isNotEmpty() ||
            includedTagsMode != null ||
            excludedTagsMode != null ||
            statuses.isNotEmpty() ||
            demographics.isNotEmpty() ||
            originalLanguages.isNotEmpty() ||
            translatedLanguages.isNotEmpty() ||
            contentRatings.isNotEmpty() ||
            year != null ||
            hasAvailableChapters != null ||
            sort != null
}

/**
 * Parses advanced search bar operators while preserving free-text title terms.
 *
 * Examples:
 * - `author:"Kentaro Miura" status:hiatus`
 * - `tag:isekai tag:"slice of life" -tag:harem mode:or`
 * - `demo:seinen orig:ja year:2023 sort:rating berserk`
 */
object SearchQueryParser {
    private val OPERATOR_KEYS = setOf(
        "author", "artist", "creator",
        "tag", "+tag", "-tag", "exclude",
        "status", "demo", "demographic",
        "orig", "origin", "lang", "language",
        "year", "rating", "mode", "tags", "exmode",
        "sort", "order", "chapters",
    )

    fun parse(rawInput: String): ParsedSearchQuery {
        if (rawInput.isBlank()) return ParsedSearchQuery()
        val tokens = tokenize(rawInput)

        val titleParts = mutableListOf<String>()
        val authors = mutableListOf<String>()
        val artists = mutableListOf<String>()
        val creators = mutableListOf<String>()
        val includeTags = mutableListOf<String>()
        val excludeTags = mutableListOf<String>()
        var incMode: TagCombineMode? = null
        var excMode: TagCombineMode? = null
        val statuses = linkedSetOf<PublicationStatus>()
        val demographics = linkedSetOf<PublicationDemographic>()
        val origLangs = linkedSetOf<OriginalLanguage>()
        val transLangs = linkedSetOf<ReadingLanguage>()
        val ratings = linkedSetOf<ContentRating>()
        var year: Int? = null
        var hasChapters: Boolean? = null
        var sort: CatalogSort? = null
        val warnings = mutableListOf<String>()

        for (token in tokens) {
            val colonIdx = token.indexOf(':')
            if (colonIdx <= 0) {
                val plain = stripOuterQuotes(token)
                if (plain.isNotBlank()) titleParts += plain
                continue
            }

            val rawKey = token.substring(0, colonIdx).lowercase()
            val rawValue = stripOuterQuotes(token.substring(colonIdx + 1)).trim()
            if (rawKey !in OPERATOR_KEYS || rawValue.isBlank()) {
                val plain = stripOuterQuotes(token)
                if (plain.isNotBlank()) titleParts += plain
                continue
            }

            when (rawKey) {
                "author" -> authors += rawValue
                "artist" -> artists += rawValue
                "creator" -> creators += rawValue
                "tag", "+tag" -> {
                    splitValues(rawValue).forEach { includeTags += it }
                }
                "-tag", "exclude" -> {
                    splitValues(rawValue).forEach { excludeTags += it }
                }
                "status" -> {
                    splitValues(rawValue).forEach { item ->
                        val parsed = PublicationStatus.fromApi(item)
                        if (parsed != null) statuses += parsed else warnings += "Unknown status '$item'"
                    }
                }
                "demo", "demographic" -> {
                    splitValues(rawValue).forEach { item ->
                        val parsed = PublicationDemographic.fromApi(item)
                        if (parsed != null) demographics += parsed else warnings += "Unknown demographic '$item'"
                    }
                }
                "orig", "origin" -> {
                    splitValues(rawValue).forEach { item ->
                        val parsed = OriginalLanguage.fromApi(item)
                        if (parsed != null) origLangs += parsed else warnings += "Unknown original language '$item'"
                    }
                }
                "lang", "language" -> {
                    splitValues(rawValue).forEach { item ->
                        val parsed = ReadingLanguage.fromApi(item)
                        if (parsed != null) transLangs += parsed else warnings += "Unsupported language '$item'"
                    }
                }
                "rating" -> {
                    splitValues(rawValue).forEach { item ->
                        if (item.equals(ContentRating.BLOCKED_RATING, ignoreCase = true)) {
                            warnings += "Pornographic titles are permanently excluded"
                        } else {
                            val parsed = ContentRating.fromApi(item)
                            if (parsed != null) ratings += parsed else warnings += "Unknown rating '$item'"
                        }
                    }
                }
                "year" -> {
                    val parsed = rawValue.toIntOrNull()?.takeIf { it in 1900..2100 }
                    if (parsed != null) year = parsed else warnings += "Invalid year '$rawValue'"
                }
                "mode", "tags" -> {
                    val parsed = TagCombineMode.fromApi(rawValue)
                    if (parsed != null) incMode = parsed else warnings += "Tag mode must be AND or OR"
                }
                "exmode" -> {
                    val parsed = TagCombineMode.fromApi(rawValue)
                    if (parsed != null) excMode = parsed else warnings += "Exclude mode must be AND or OR"
                }
                "sort", "order" -> {
                    val parsed = CatalogSort.fromKeyword(rawValue)
                    if (parsed != null) sort = parsed else warnings += "Unknown sort '$rawValue'"
                }
                "chapters" -> {
                    when (rawValue.lowercase()) {
                        "yes", "true", "1", "available" -> hasChapters = true
                        "no", "false", "0", "any" -> hasChapters = false
                        else -> warnings += "Use chapters:yes or chapters:any"
                    }
                }
            }
        }

        return ParsedSearchQuery(
            titleText = titleParts.joinToString(" ").trim(),
            authorNames = authors.distinct(),
            artistNames = artists.distinct(),
            creatorNames = creators.distinct(),
            includedTagNames = includeTags.distinct(),
            excludedTagNames = excludeTags.distinct(),
            includedTagsMode = incMode,
            excludedTagsMode = excMode,
            statuses = statuses,
            demographics = demographics,
            originalLanguages = origLangs,
            translatedLanguages = transLangs,
            contentRatings = ratings,
            year = year,
            hasAvailableChapters = hasChapters,
            sort = sort,
            warnings = warnings.distinct(),
        )
    }

    /**
     * Splits input on whitespace while keeping quoted segments intact, including `key:"multi word"`.
     * Apostrophes inside words (`Komi Can't Communicate`, `JoJo's`) are NOT treated as quote delimiters.
     */
    private fun tokenize(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quoteChar: Char? = null

        for (i in input.indices) {
            val ch = input[i]
            val prev = if (i > 0) input[i - 1] else null
            when {
                quoteChar != null -> {
                    current.append(ch)
                    if (ch == quoteChar) quoteChar = null
                }
                ch == '"' -> {
                    quoteChar = ch
                    current.append(ch)
                }
                ch == '\'' && (prev == null || prev.isWhitespace() || prev == ':') -> {
                    quoteChar = ch
                    current.append(ch)
                }
                ch.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        result += current.toString()
                        current.clear()
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) {
            result += current.toString()
        }
        return result
    }

    private fun stripOuterQuotes(value: String): String {
        if (value.isEmpty()) return value
        if (value.length >= 2) {
            val first = value.first()
            val last = value.last()
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length - 1)
            }
        }
        // Gracefully handle an unclosed leading quote like `author:"Kentaro Miura`.
        return if (value.first() == '"' || value.first() == '\'') value.substring(1) else value
    }

    private fun splitValues(value: String): List<String> =
        value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}
