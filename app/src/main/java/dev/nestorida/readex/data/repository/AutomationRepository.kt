package dev.nestorida.readex.data.repository

import android.content.Context
import dev.nestorida.readex.data.local.db.DownloadDao
import dev.nestorida.readex.data.local.db.LibraryDao
import dev.nestorida.readex.data.local.db.MangaDao
import dev.nestorida.readex.data.local.db.ReadingProgressDao
import dev.nestorida.readex.data.local.db.SeriesRuleEntity
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.SeriesAutoRule
import dev.nestorida.readex.domain.rules.BaselineInference
import dev.nestorida.readex.domain.rules.NextChapterDecision
import dev.nestorida.readex.domain.rules.NextChapterRuleEngine
import dev.nestorida.readex.worker.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant

interface ChapterReleaseSource {
    suspend fun findNextChapterCandidates(
        mangaId: String,
        targetChapter: Int,
        languages: Collection<ReadingLanguage>,
        contentRatings: Set<ContentRating>,
    ): List<Chapter>

    suspend fun getMangaDetail(mangaId: String): Manga
}

class MangaDexChapterReleaseSource(private val api: MangaDexApi) : ChapterReleaseSource {
    override suspend fun findNextChapterCandidates(
        mangaId: String,
        targetChapter: Int,
        languages: Collection<ReadingLanguage>,
        contentRatings: Set<ContentRating>,
    ): List<Chapter> = api.findNextChapterCandidates(mangaId, targetChapter, languages, contentRatings)

    override suspend fun getMangaDetail(mangaId: String): Manga = api.getMangaDetail(mangaId)
}

interface ReleaseNotifier {
    fun notifyRelease(manga: Manga, chapter: Chapter, statusNote: String): Boolean
}

class AndroidReleaseNotifier(private val context: Context) : ReleaseNotifier {
    override fun notifyRelease(manga: Manga, chapter: Chapter, statusNote: String): Boolean =
        NotificationHelper.notifyChapterRelease(context, manga, chapter, statusNote)
}

sealed interface EnableRuleResult {
    data class Enabled(val baselineChapter: Int) : EnableRuleResult
    data class NeedsManualBaseline(val reason: String) : EnableRuleResult
}

data class ReleaseCheckSummary(
    val checkedSeriesCount: Int,
    val newlyFoundCount: Int,
    val notifiedCount: Int,
    val queuedDownloadCount: Int,
    val failedSeriesCount: Int = 0,
    val pausedGlobally: Boolean = false,
)

class AutomationRepository(
    private val downloadDao: DownloadDao,
    private val mangaDao: MangaDao,
    private val readingProgressDao: ReadingProgressDao,
    private val libraryDao: LibraryDao,
    private val downloadRepository: DownloadRepository,
    private val releaseSource: ChapterReleaseSource,
    private val notifier: ReleaseNotifier,
    private val preferencesFlow: Flow<AppPreferences>,
    private val isNetworkMetered: () -> Boolean = { false },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val nowInstant: () -> Instant = { Instant.now() },
) {
    private val checkMutex = Mutex()
    @Volatile
    private var lastBatchCheckMs: Long = 0L

    fun observeRule(mangaId: String): Flow<SeriesAutoRule?> =
        downloadDao.observeRule(mangaId).map { it?.toDomain() }

    fun observeEnabledRules(): Flow<List<SeriesAutoRule>> =
        downloadDao.observeEnabledRules().map { list -> list.map { it.toDomain() } }

    suspend fun enableAutoDownload(
        manga: Manga,
        loadedChapters: List<Chapter>,
        ownerId: String?,
    ): EnableRuleResult = withContext(Dispatchers.IO) {
        if (!ContentRating.isPermitted(manga.contentRating.apiValue)) {
            return@withContext EnableRuleResult.NeedsManualBaseline("Pornographic titles are excluded.")
        }
        mangaDao.upsert(manga.toEntity(nowMillis()))

        val finishedIds = buildSet {
            addAll(readingProgressDao.getFinishedChapterIds())
            if (!ownerId.isNullOrBlank()) {
                addAll(libraryDao.getReadMarkers(ownerId, manga.id))
            }
        }
        val inferred = NextChapterRuleEngine.inferBaseline(loadedChapters, finishedIds)

        val existing = downloadDao.getRule(manga.id)
        if (existing?.baselineChapterNumber != null) {
            val savedBase = existing.baselineChapterNumber.toInt()
            // If the user read further while the rule was disabled, advance the stale baseline.
            val effectiveBase = if (inferred is BaselineInference.Inferred && inferred.chapterNumber > savedBase) {
                inferred.chapterNumber
            } else {
                savedBase
            }
            val advanced = effectiveBase > savedBase
            downloadDao.upsertRule(
                existing.copy(
                    autoDownloadEnabled = true,
                    baselineChapterNumber = effectiveBase.toDouble(),
                    baselineChapterId = if (advanced && inferred is BaselineInference.Inferred) inferred.chapterId else existing.baselineChapterId,
                    pendingEditionChapterId = if (advanced) null else existing.pendingEditionChapterId,
                    baselineIsManual = if (advanced) false else existing.baselineIsManual,
                    lastNote = if (advanced) "Watching for Ch. ${effectiveBase + 1}" else existing.lastNote,
                    updatedAt = nowMillis(),
                ),
            )
            runCatching { checkSingleSeries(manga.id) }
            return@withContext EnableRuleResult.Enabled(effectiveBase)
        }

        when (inferred) {
            is BaselineInference.Inferred -> {
                downloadDao.upsertRule(
                    SeriesRuleEntity(
                        mangaId = manga.id,
                        autoDownloadEnabled = true,
                        baselineChapterNumber = inferred.chapterNumber.toDouble(),
                        baselineChapterId = inferred.chapterId,
                        pendingEditionChapterId = null,
                        updatedAt = nowMillis(),
                        lastNotifiedChapterId = null,
                        baselineIsManual = false,
                        lastCheckedAt = 0L,
                        lastNote = "Watching for Ch. ${inferred.chapterNumber + 1}",
                    ),
                )
                runCatching { checkSingleSeries(manga.id) }
                EnableRuleResult.Enabled(inferred.chapterNumber)
            }
            BaselineInference.AmbiguousVolumeReset -> {
                EnableRuleResult.NeedsManualBaseline(
                    "Chapter numbering resets across volumes. Choose the last chapter you finished.",
                )
            }
            BaselineInference.Missing -> {
                EnableRuleResult.NeedsManualBaseline(
                    "No finished chapter history yet. Pick the last chapter you finished.",
                )
            }
        }
    }

    suspend fun setManualBaseline(
        manga: Manga,
        baselineChapter: Int,
        baselineChapterId: String? = null,
    ) = withContext(Dispatchers.IO) {
        val safeBase = baselineChapter.coerceAtLeast(0)
        mangaDao.upsert(manga.toEntity(nowMillis()))
        val existing = downloadDao.getRule(manga.id)
        downloadDao.upsertRule(
            SeriesRuleEntity(
                mangaId = manga.id,
                autoDownloadEnabled = true,
                baselineChapterNumber = safeBase.toDouble(),
                baselineChapterId = baselineChapterId,
                pendingEditionChapterId = null,
                updatedAt = nowMillis(),
                lastNotifiedChapterId = existing?.lastNotifiedChapterId,
                baselineIsManual = true,
                lastCheckedAt = 0L,
                lastNote = "Watching for Ch. ${safeBase + 1}",
            ),
        )
        runCatching { checkSingleSeries(manga.id) }
    }

    suspend fun disableAutoDownload(mangaId: String) = withContext(Dispatchers.IO) {
        val existing = downloadDao.getRule(mangaId) ?: return@withContext
        downloadDao.upsertRule(
            existing.copy(
                autoDownloadEnabled = false,
                updatedAt = nowMillis(),
            ),
        )
    }

    /**
     * Called when the user finishes a chapter in ReaderScreen.
     * Advances the series baseline if this is a newer integer chapter (ignoring re-reads of old chapters
     * and decimal extras like `60.7`) and immediately checks if the next chapter (`N + 1`) is already out.
     */
    suspend fun onChapterFinished(
        mangaId: String,
        chapterNumber: String?,
        chapterLabelFallback: String,
        chapterId: String,
    ) = withContext(Dispatchers.IO) {
        if (mangaId.isBlank()) return@withContext
        val rule = downloadDao.getRule(mangaId) ?: return@withContext
        if (!rule.autoDownloadEnabled) return@withContext

        val rawToken = chapterNumber?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractChapterToken(chapterLabelFallback)
        val currentBase = rule.baselineChapterNumber?.toInt()
        val nextBase = NextChapterRuleEngine.nextBaselineOnFinish(currentBase, rawToken)
        if (nextBase != null && nextBase != currentBase) {
            downloadDao.upsertRule(
                rule.copy(
                    baselineChapterNumber = nextBase.toDouble(),
                    baselineChapterId = chapterId,
                    pendingEditionChapterId = null,
                    baselineIsManual = false,
                    lastNote = "Watching for Ch. ${nextBase + 1}",
                    updatedAt = nowMillis(),
                ),
            )
            runCatching { checkSingleSeries(mangaId) }
        }
    }

    suspend fun checkAllEnabledSeries(force: Boolean = false): ReleaseCheckSummary = withContext(Dispatchers.IO) {
        val prefs = preferencesFlow.first()
        if (!prefs.autoDownloadNextChapter) {
            return@withContext ReleaseCheckSummary(0, 0, 0, 0, pausedGlobally = true)
        }
        val now = nowMillis()
        if (!force && lastBatchCheckMs > 0L && (now - lastBatchCheckMs) < APP_OPEN_THROTTLE_MS) {
            return@withContext ReleaseCheckSummary(0, 0, 0, 0)
        }

        checkMutex.withLock {
            val rules = downloadDao.getEnabledRules()
            if (rules.isEmpty()) {
                lastBatchCheckMs = nowMillis()
                return@withContext ReleaseCheckSummary(0, 0, 0, 0)
            }
            var checked = 0
            var found = 0
            var notified = 0
            var queued = 0
            var failed = 0
            for (rule in rules) {
                try {
                    val outcome = checkRuleLocked(rule, prefs)
                    checked++
                    if (outcome.foundEligible) found++
                    if (outcome.notified) notified++
                    if (outcome.queuedDownload) queued++
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed++
                }
            }
            if (checked > 0) {
                lastBatchCheckMs = nowMillis()
            }
            ReleaseCheckSummary(
                checkedSeriesCount = checked,
                newlyFoundCount = found,
                notifiedCount = notified,
                queuedDownloadCount = queued,
                failedSeriesCount = failed,
            )
        }
    }

    suspend fun checkSingleSeries(mangaId: String): ReleaseCheckSummary = withContext(Dispatchers.IO) {
        val prefs = preferencesFlow.first()
        if (!prefs.autoDownloadNextChapter) {
            return@withContext ReleaseCheckSummary(0, 0, 0, 0, pausedGlobally = true)
        }
        checkMutex.withLock {
            val rule = downloadDao.getRule(mangaId)
                ?.takeIf { it.autoDownloadEnabled }
                ?: return@withContext ReleaseCheckSummary(0, 0, 0, 0)
            val outcome = checkRuleLocked(rule, prefs)
            ReleaseCheckSummary(
                checkedSeriesCount = 1,
                newlyFoundCount = if (outcome.foundEligible) 1 else 0,
                notifiedCount = if (outcome.notified) 1 else 0,
                queuedDownloadCount = if (outcome.queuedDownload) 1 else 0,
            )
        }
    }

    private data class SingleCheckOutcome(
        val foundEligible: Boolean = false,
        val notified: Boolean = false,
        val queuedDownload: Boolean = false,
    )

    private suspend fun checkRuleLocked(
        rule: SeriesRuleEntity,
        prefs: AppPreferences,
    ): SingleCheckOutcome {
        val baseline = rule.baselineChapterNumber?.toInt() ?: return SingleCheckOutcome()
        val manga = mangaDao.getById(rule.mangaId)?.toDomain()
            ?: runCatching { releaseSource.getMangaDetail(rule.mangaId).also { mangaDao.upsert(it.toEntity(nowMillis())) } }
                .getOrNull()
            ?: return SingleCheckOutcome()

        if (!ContentRating.isPermitted(manga.contentRating.apiValue)) {
            return SingleCheckOutcome()
        }

        val targetChapter = baseline + 1
        val ratings = prefs.enabledContentRatings + manga.contentRating
        val candidates = releaseSource.findNextChapterCandidates(
            mangaId = manga.id,
            targetChapter = targetChapter,
            languages = prefs.enabledLanguages,
            contentRatings = ratings,
        )
        val tombstones = downloadDao.getAllTombstoneIds().toSet()
        val pinnedDownload = rule.pendingEditionChapterId?.let { downloadDao.getByChapterId(it) }
        val pinnedAlreadyDownloaded = pinnedDownload != null

        val decision = NextChapterRuleEngine.evaluate(
            baselineChapter = baseline,
            pinnedEditionChapterId = rule.pendingEditionChapterId,
            candidates = candidates,
            enabledLanguages = prefs.enabledLanguages,
            tombstonedChapterIds = tombstones,
            now = nowInstant(),
            pinnedAlreadyDownloaded = pinnedAlreadyDownloaded,
        )

        // Re-read the rule right before mutating so concurrent user edits (disable / baseline change) are never clobbered.
        val latestRule = downloadDao.getRule(rule.mangaId)
        if (latestRule == null || !latestRule.autoDownloadEnabled || latestRule.baselineChapterNumber != rule.baselineChapterNumber) {
            return SingleCheckOutcome()
        }

        val now = nowMillis()
        return when (decision) {
            is NextChapterDecision.Eligible -> {
                val chapter = decision.chapter
                val enqueueResult = downloadRepository.enqueueAutomaticDownload(manga, chapter)

                val statusNote = when (enqueueResult) {
                    is EnqueueDownloadResult.Queued -> {
                        if (prefs.wifiOnlyDownloads && isNetworkMetered()) {
                            "Waiting for Wi-Fi"
                        } else {
                            "Downloading offline .cbz"
                        }
                    }
                    EnqueueDownloadResult.AlreadyCompleted -> "Saved offline"
                    EnqueueDownloadResult.AlreadyQueued -> {
                        if (prefs.wifiOnlyDownloads && isNetworkMetered()) "Waiting for Wi-Fi" else "Queued for download"
                    }
                    EnqueueDownloadResult.NeedsFolder -> "Choose download folder"
                    is EnqueueDownloadResult.Blocked -> enqueueResult.reason
                    EnqueueDownloadResult.SkippedTombstoned -> "Skipped (deleted)"
                }

                // Decoupled notification: alert once per chapter even when download waits for Wi-Fi.
                var didNotify = false
                val newNotifiedId = if (prefs.notificationsEnabled && latestRule.lastNotifiedChapterId != chapter.id) {
                    didNotify = notifier.notifyRelease(manga, chapter, statusNote)
                    if (didNotify) chapter.id else latestRule.lastNotifiedChapterId
                } else {
                    latestRule.lastNotifiedChapterId
                }

                downloadDao.upsertRule(
                    latestRule.copy(
                        pendingEditionChapterId = chapter.id,
                        lastNotifiedChapterId = newNotifiedId,
                        lastCheckedAt = now,
                        lastNote = "${chapter.shortNumber} [${ReadingLanguage.shortLabelFor(chapter.languageCode)}] · $statusNote",
                        updatedAt = now,
                    ),
                )

                SingleCheckOutcome(
                    foundEligible = true,
                    notified = didNotify,
                    queuedDownload = enqueueResult is EnqueueDownloadResult.Queued,
                )
            }

            is NextChapterDecision.AlreadyHandledPinned -> {
                downloadDao.upsertRule(
                    latestRule.copy(
                        lastCheckedAt = now,
                        lastNote = "Ch. ${decision.targetChapter} already saved",
                        updatedAt = now,
                    ),
                )
                SingleCheckOutcome()
            }

            is NextChapterDecision.SuppressedByTombstone -> {
                downloadDao.upsertRule(
                    latestRule.copy(
                        pendingEditionChapterId = decision.chapterId,
                        lastCheckedAt = now,
                        lastNote = "Ch. ${decision.targetChapter} was deleted — won't auto-redownload",
                        updatedAt = now,
                    ),
                )
                SingleCheckOutcome()
            }

            is NextChapterDecision.DeferredGap -> {
                downloadDao.upsertRule(
                    latestRule.copy(
                        lastCheckedAt = now,
                        lastNote = "Ch. ${decision.aheadChapter} is out — waiting for Ch. ${decision.expectedChapter}",
                        updatedAt = now,
                    ),
                )
                SingleCheckOutcome()
            }

            is NextChapterDecision.AmbiguousVolumeReset -> {
                downloadDao.upsertRule(
                    latestRule.copy(
                        lastCheckedAt = now,
                        lastNote = "Volume numbering reset on Ch. ${decision.targetChapter} — select manually",
                        updatedAt = now,
                    ),
                )
                SingleCheckOutcome()
            }

            is NextChapterDecision.UpToDate -> {
                downloadDao.upsertRule(
                    latestRule.copy(
                        lastCheckedAt = now,
                        lastNote = "Watching for Ch. ${decision.expectedChapter}",
                        updatedAt = now,
                    ),
                )
                SingleCheckOutcome()
            }
        }
    }

    companion object {
        private const val APP_OPEN_THROTTLE_MS = 10L * 60L * 1000L
        // Matches standalone "Ch. 61" or "Vol. 5 · Ch. 61 · Title" without matching suffixes like "61a".
        private val CH_LABEL_REGEX = Regex("(?:^|·\\s*)Ch\\.\\s*(\\d+(?:[.,]\\d+)?)(?:\\s*·|\\s*$)", RegexOption.IGNORE_CASE)

        fun extractChapterToken(raw: String): String? {
            val trimmed = raw.trim()
            if (NextChapterRuleEngine.parseChapterNumber(trimmed) != null) return trimmed
            return CH_LABEL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        }
    }
}

private fun SeriesRuleEntity.toDomain() = SeriesAutoRule(
    mangaId = mangaId,
    enabled = autoDownloadEnabled,
    baselineChapter = baselineChapterNumber?.toInt(),
    baselineChapterId = baselineChapterId,
    baselineIsManual = baselineIsManual,
    pendingEditionChapterId = pendingEditionChapterId,
    lastNotifiedChapterId = lastNotifiedChapterId,
    lastCheckedAt = lastCheckedAt,
    lastNote = lastNote,
    updatedAt = updatedAt,
)
