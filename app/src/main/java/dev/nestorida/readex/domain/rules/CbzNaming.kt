package dev.nestorida.readex.domain.rules

import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ReadingLanguage
import java.util.Locale

data class CbzLocation(
    val rootDir: String,
    val mangaDir: String,
    val fileName: String,
) {
    val relativePath: String
        get() = "$rootDir/$mangaDir/$fileName"
}

/**
 * Deterministic, filesystem-safe naming rules for visible `.cbz` downloads:
 * `Readex/<SanitizedManga>/Ch 061 [EN].cbz` (including volume when present).
 */
object CbzNaming {
    const val ROOT_FOLDER = "Readex"
    private const val MAX_DIR_LEN = 72
    private const val MAX_FILE_BASE_LEN = 96

    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")
    private val MULTI_SPACE = Regex("\\s+")
    private val NUMERIC_PART = Regex("^(\\d+)([.,](\\d+))?(.*)$")

    fun buildLocation(
        mangaTitle: String,
        chapter: Chapter,
        disambiguateWithGroup: Boolean = false,
    ): CbzLocation = buildLocation(
        mangaTitle = mangaTitle,
        volume = chapter.volume,
        chapterNumber = chapter.chapter,
        chapterTitle = chapter.title,
        languageCode = chapter.languageCode,
        scanlationGroup = chapter.scanlationGroup,
        chapterId = chapter.id,
        disambiguateWithGroup = disambiguateWithGroup,
    )

    fun buildLocation(
        mangaTitle: String,
        volume: String?,
        chapterNumber: String?,
        chapterTitle: String?,
        languageCode: String,
        scanlationGroup: String,
        chapterId: String,
        disambiguateWithGroup: Boolean = false,
    ): CbzLocation {
        val safeManga = sanitizeSegment(mangaTitle, fallback = "Manga", maxLen = MAX_DIR_LEN)
        val langTag = ReadingLanguage.shortLabelFor(languageCode)
            .uppercase(Locale.ROOT)
            .let { sanitizeSegment(it, fallback = "LANG", maxLen = 12) }

        val volPart = volume?.trim()?.takeIf { it.isNotEmpty() }?.let { "Vol ${padNumeric(it, 2)}" }
        val chPart = chapterNumber?.trim()?.takeIf { it.isNotEmpty() }?.let { "Ch ${padNumeric(it, 3)}" }

        val coreLabel = when {
            volPart != null && chPart != null -> "$volPart $chPart"
            chPart != null -> chPart
            volPart != null -> volPart
            !chapterTitle.isNullOrBlank() -> sanitizeSegment(chapterTitle, fallback = "Oneshot", maxLen = 40)
            else -> "Oneshot"
        }

        val suffix = if (disambiguateWithGroup) {
            val safeGroup = sanitizeSegment(scanlationGroup, fallback = "", maxLen = 24)
            val shortId = chapterId.replace(Regex("[^a-zA-Z0-9]"), "").take(6)
            when {
                safeGroup.isNotBlank() && !safeGroup.equals("No group", ignoreCase = true) -> " ($safeGroup)"
                shortId.isNotBlank() -> " ($shortId)"
                else -> ""
            }
        } else {
            ""
        }

        val rawBase = "$coreLabel [$langTag]$suffix"
        val safeBase = sanitizeSegment(rawBase, fallback = "Chapter_${chapterId.take(8)}", maxLen = MAX_FILE_BASE_LEN)
        return CbzLocation(
            rootDir = ROOT_FOLDER,
            mangaDir = safeManga,
            fileName = "$safeBase.cbz",
        )
    }

    /**
     * Resolves a unique [CbzLocation] against already-taken relative paths (case-insensitive)
     * so downloading a second edition/group of the same chapter never overwrites the first.
     */
    fun buildUniqueLocation(
        mangaTitle: String,
        chapter: Chapter,
        existingRelativePaths: Set<String>,
    ): CbzLocation {
        val taken = existingRelativePaths.map { it.lowercase(Locale.ROOT) }.toSet()
        val base = buildLocation(mangaTitle, chapter, disambiguateWithGroup = false)
        if (base.relativePath.lowercase(Locale.ROOT) !in taken) return base

        val withGroup = buildLocation(mangaTitle, chapter, disambiguateWithGroup = true)
        if (withGroup.relativePath.lowercase(Locale.ROOT) !in taken) return withGroup

        val shortId = chapter.id.replace(Regex("[^a-zA-Z0-9]"), "").take(8).ifBlank { "alt" }
        val stem = base.fileName.removeSuffix(".cbz").take(MAX_FILE_BASE_LEN - 11)
        return base.copy(fileName = "$stem ($shortId).cbz")
    }

    fun sanitizeSegment(raw: String, fallback: String, maxLen: Int): String {
        val cleaned = raw
            .replace(ILLEGAL_CHARS, " ")
            .replace(MULTI_SPACE, " ")
            .trim(' ', '.', '_')
        if (cleaned.isEmpty()) return fallback
        val capped = cleaned.take(maxLen).trim(' ', '.', '_')
        return capped.ifEmpty { fallback }
    }

    private fun padNumeric(raw: String, width: Int): String {
        val trimmed = raw.trim()
        val match = NUMERIC_PART.matchEntire(trimmed) ?: return sanitizeSegment(trimmed, fallback = "0", maxLen = 16)
        val intPart = match.groupValues[1].padStart(width, '0')
        val fracPart = match.groupValues[3]
        val tail = sanitizeSegment(match.groupValues[4], fallback = "", maxLen = 12)
        return buildString {
            append(intPart)
            if (fracPart.isNotEmpty()) {
                append('.')
                append(fracPart)
            }
            if (tail.isNotEmpty()) {
                append(tail)
            }
        }
    }
}
