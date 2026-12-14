package dev.nestorida.readex.domain.rules

import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ReadingLanguage
import java.time.Instant
import java.time.OffsetDateTime

data class ParsedChapterNumber(
    val major: Int,
    val minor: String? = null,
) {
    val isPureInteger: Boolean get() = minor == null
}

sealed interface BaselineInference {
    data class Inferred(val chapterNumber: Int, val chapterId: String) : BaselineInference
    data object Missing : BaselineInference
    data object AmbiguousVolumeReset : BaselineInference
}

sealed interface NextChapterDecision {
    /** Exact N + 1 eligible chapter to notify and auto-download (one edition pinned). */
    data class Eligible(val chapter: Chapter, val newlyPinned: Boolean) : NextChapterDecision

    /** The earliest/pinned N + 1 edition was deliberately deleted; do not sneak in another group's edition. */
    data class SuppressedByTombstone(val chapterId: String, val targetChapter: Int) : NextChapterDecision

    /** N + 2 (or higher) appeared before N + 1; defer until N + 1 arrives or finishes. */
    data class DeferredGap(val expectedChapter: Int, val aheadChapter: Int) : NextChapterDecision

    /** Multiple distinct volumes share N + 1 (volume-based numbering reset); leave manual. */
    data class AmbiguousVolumeReset(val targetChapter: Int) : NextChapterDecision

    /** The pinned edition was already downloaded or handled; do not substitute a duplicate edition. */
    data class AlreadyHandledPinned(val chapterId: String, val targetChapter: Int) : NextChapterDecision

    /** No eligible next chapter yet. */
    data class UpToDate(val expectedChapter: Int) : NextChapterDecision
}

/**
 * Pure Kotlin rule engine implementing Readex's strict "next chapter only" (`60 -> 61`) policy:
 * - Only integer chapters (`60`, `61`, ...) advance the baseline and qualify for auto-download;
 *   decimal extras (`60.5`, `60.7`), unnumbered specials, and volume-reset numbering stay manual.
 * - Accepts `N + 1` in any enabled language, picking the earliest published edition and sticking to it.
 * - Ignores older reuploads (`43`), extra scanlations of `N + 1`, external links, zero-page entries,
 *   future-dated entries, and tombstoned deletions (never substituting another group after deletion).
 * - Defers gaps (`N + 2` before `N + 1`) until `N + 1` arrives and finishes.
 */
object NextChapterRuleEngine {
    private val CHAPTER_REGEX = Regex("^(\\d+)(?:[.,](\\d+))?$")

    fun parseChapterNumber(raw: String?): ParsedChapterNumber? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = CHAPTER_REGEX.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minorRaw = match.groupValues[2].takeIf { it.isNotEmpty() }
        // Treat "60.0" as pure integer 60, while "60.5" / "60.7" are non-integer specials.
        val normalizedMinor = minorRaw?.trimEnd('0')?.takeIf { it.isNotEmpty() }
        return ParsedChapterNumber(major = major, minor = normalizedMinor)
    }

    /**
     * Infers the starting baseline chapter from finished chapter IDs among [chapters].
     * Returns [BaselineInference.AmbiguousVolumeReset] if finished or loaded integer numbering
     * resets across multiple volumes (e.g. Vol. 1 Ch. 1 and Vol. 2 Ch. 1).
     */
    fun inferBaseline(
        chapters: List<Chapter>,
        finishedChapterIds: Set<String>,
    ): BaselineInference {
        if (finishedChapterIds.isEmpty()) return BaselineInference.Missing

        val integerFinished = chapters
            .filter { it.id in finishedChapterIds }
            .mapNotNull { ch ->
                val parsed = parseChapterNumber(ch.chapter)
                if (parsed != null && parsed.isPureInteger) ch to parsed.major else null
            }
        if (integerFinished.isEmpty()) return BaselineInference.Missing

        // Detect volume-reset ambiguity in the loaded feed for the candidate baseline number or ch 1.
        if (hasVolumeResetAmbiguity(chapters)) {
            return BaselineInference.AmbiguousVolumeReset
        }

        val highest = integerFinished.maxWithOrNull(
            compareBy<Pair<Chapter, Int>> { it.second }
                .thenBy { parsePublishedInstant(it.first.publishedAt) ?: Instant.EPOCH }
                .thenBy { it.first.id },
        ) ?: return BaselineInference.Missing

        return BaselineInference.Inferred(
            chapterNumber = highest.second,
            chapterId = highest.first.id,
        )
    }

    /**
     * Evaluates whether a chapter should be notified & auto-downloaded given [baselineChapter].
     */
    fun evaluate(
        baselineChapter: Int,
        pinnedEditionChapterId: String?,
        candidates: List<Chapter>,
        enabledLanguages: Set<ReadingLanguage>,
        tombstonedChapterIds: Set<String>,
        now: Instant = Instant.now(),
        pinnedAlreadyDownloaded: Boolean = false,
    ): NextChapterDecision {
        val target = baselineChapter + 1
        val enabledLangCodes = enabledLanguages.map { it.apiCode.lowercase() }.toSet()

        val validCandidates = candidates.filter { ch ->
            !ch.isExternal &&
                ch.pagesCount > 0 &&
                ch.languageCode.lowercase() in enabledLangCodes &&
                isReleasedBy(ch.publishedAt, now)
        }

        val targetEditions = mutableListOf<Chapter>()
        var earliestAheadMajor: Int? = null

        for (ch in validCandidates) {
            val parsed = parseChapterNumber(ch.chapter) ?: continue
            if (!parsed.isPureInteger) continue
            when {
                parsed.major == target -> targetEditions += ch
                parsed.major > target -> {
                    earliestAheadMajor = if (earliestAheadMajor == null) {
                        parsed.major
                    } else {
                        minOf(earliestAheadMajor, parsed.major)
                    }
                }
            }
        }

        if (targetEditions.isEmpty()) {
            return if (earliestAheadMajor != null) {
                NextChapterDecision.DeferredGap(expectedChapter = target, aheadChapter = earliestAheadMajor)
            } else {
                NextChapterDecision.UpToDate(expectedChapter = target)
            }
        }

        // Check volume-reset ambiguity per language (avoids false positives when EN and ES disagree on tankobon boundaries).
        if (hasVolumeResetAmbiguity(targetEditions)) {
            return NextChapterDecision.AmbiguousVolumeReset(targetChapter = target)
        }

        // Sticky edition: if we already picked an edition for N + 1, stick to it (even if tombstoned or already saved!).
        if (!pinnedEditionChapterId.isNullOrBlank()) {
            if (pinnedEditionChapterId in tombstonedChapterIds) {
                return NextChapterDecision.SuppressedByTombstone(
                    chapterId = pinnedEditionChapterId,
                    targetChapter = target,
                )
            }
            val pinned = targetEditions.firstOrNull { it.id == pinnedEditionChapterId }
            if (pinned != null) {
                return NextChapterDecision.Eligible(chapter = pinned, newlyPinned = false)
            }
            if (pinnedAlreadyDownloaded) {
                return NextChapterDecision.AlreadyHandledPinned(
                    chapterId = pinnedEditionChapterId,
                    targetChapter = target,
                )
            }
        }

        // Pick earliest published edition (deterministic tie-break by chapter ID).
        val earliest = targetEditions.minWith(
            compareBy<Chapter> { parsePublishedInstant(it.publishedAt) ?: Instant.MAX }
                .thenBy { it.id },
        )

        if (earliest.id in tombstonedChapterIds) {
            return NextChapterDecision.SuppressedByTombstone(
                chapterId = earliest.id,
                targetChapter = target,
            )
        }

        return NextChapterDecision.Eligible(chapter = earliest, newlyPinned = true)
    }

    /**
     * Determines whether finishing [finishedChapterRaw] should advance [currentBaseline].
     * Re-reading an older chapter (`43`) or finishing a decimal special (`60.7`) keeps baseline intact.
     */
    fun nextBaselineOnFinish(currentBaseline: Int?, finishedChapterRaw: String?): Int? {
        val parsed = parseChapterNumber(finishedChapterRaw) ?: return currentBaseline
        if (!parsed.isPureInteger) return currentBaseline
        return if (currentBaseline == null || parsed.major > currentBaseline) {
            parsed.major
        } else {
            currentBaseline
        }
    }

    private fun hasVolumeResetAmbiguity(chapters: List<Chapter>): Boolean {
        val volumesByLangAndChapter = HashMap<Pair<String, Int>, MutableSet<String>>()
        for (ch in chapters) {
            val parsed = parseChapterNumber(ch.chapter) ?: continue
            if (!parsed.isPureInteger) continue
            val vol = ch.volume?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val key = ch.languageCode.lowercase() to parsed.major
            val set = volumesByLangAndChapter.getOrPut(key) { mutableSetOf() }
            set += vol
            if (set.size >= 2) return true
        }
        return false
    }

    private fun isReleasedBy(isoTimestamp: String?, now: Instant): Boolean {
        val instant = parsePublishedInstant(isoTimestamp) ?: return true
        return !instant.isAfter(now)
    }

    private fun parsePublishedInstant(isoTimestamp: String?): Instant? {
        if (isoTimestamp.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(isoTimestamp).toInstant() }
            .recoverCatching { Instant.parse(isoTimestamp) }
            .getOrNull()
    }
}
