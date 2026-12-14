package dev.nestorida.readex.ui.manga

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nestorida.readex.data.local.prefs.UserPreferencesRepository
import dev.nestorida.readex.data.repository.AccountRepository
import dev.nestorida.readex.data.repository.AutomationRepository
import dev.nestorida.readex.data.repository.CatalogRepository
import dev.nestorida.readex.data.repository.DownloadRepository
import dev.nestorida.readex.data.repository.EnableRuleResult
import dev.nestorida.readex.data.repository.EnqueueDownloadResult
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.CreatorRef
import dev.nestorida.readex.domain.model.DownloadItem
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.ReadingStatus
import dev.nestorida.readex.domain.model.SeriesAutoRule
import dev.nestorida.readex.domain.model.UserIdentity
import dev.nestorida.readex.domain.rules.NextChapterRuleEngine
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.components.ErrorBanner
import dev.nestorida.readex.ui.components.MangaCoverImage
import dev.nestorida.readex.ui.components.TagPill
import dev.nestorida.readex.ui.security.AppLockGuard
import dev.nestorida.readex.ui.theme.ReadexColors
import dev.nestorida.readex.worker.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MangaDetailScreen(
    mangaId: String,
    initialManga: Manga?,
    identity: UserIdentity?,
    preferences: AppPreferences,
    preferencesRepository: UserPreferencesRepository,
    catalogRepository: CatalogRepository,
    accountRepository: AccountRepository,
    downloadRepository: DownloadRepository,
    automationRepository: AutomationRepository,
    onBack: () -> Unit,
    onOpenAuthor: (CreatorRef) -> Unit = {},
    onOpenTag: (MangaTag) -> Unit = {},
    onOpenChapter: (manga: Manga, chapter: Chapter, allLoadedChapters: List<Chapter>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var manga by remember(mangaId) { mutableStateOf(initialManga) }
    var detailError by remember(mangaId) { mutableStateOf<String?>(null) }
    var selectedLangCode by rememberSaveable(mangaId) { mutableStateOf("") }
    var chapters by remember(mangaId) { mutableStateOf<List<Chapter>>(emptyList()) }
    var hasMoreChapters by remember(mangaId) { mutableStateOf(false) }
    var chapterOffset by remember(mangaId) { mutableIntStateOf(0) }
    var loadingChapters by remember(mangaId) { mutableStateOf(true) }
    var chaptersError by remember(mangaId) { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    var synopsisExpanded by rememberSaveable(mangaId) { mutableStateOf(false) }
    var statusNotice by remember(mangaId) { mutableStateOf<String?>(null) }

    val readingStatus by accountRepository
        .observeReadingStatus(identity?.id, mangaId)
        .collectAsState(initial = null)
    val readMarkers by accountRepository
        .observeReadMarkers(identity?.id, mangaId)
        .collectAsState(initial = emptySet())
    val localFinishedIds by downloadRepository
        .observeFinishedChaptersForManga(mangaId)
        .collectAsState(initial = emptySet())
    val downloadsByChapter by downloadRepository
        .observeDownloadsForManga(mangaId)
        .collectAsState(initial = emptyMap())
    val seriesRule by automationRepository
        .observeRule(mangaId)
        .collectAsState(initial = null)

    var pendingChapterForFolder by remember(mangaId) { mutableStateOf<Chapter?>(null) }
    var showBaselineDialog by remember(mangaId) { mutableStateOf(false) }
    var baselinePromptReason by remember(mangaId) { mutableStateOf<String?>(null) }
    var checkingAuto by remember(mangaId) { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        AppLockGuard.clearSuppression()
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            preferences.notificationsEnabled &&
            !NotificationHelper.hasNotificationPermission(context)
        ) {
            AppLockGuard.suppressNextResumeLock()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun handleEnqueueResult(result: EnqueueDownloadResult, chapter: Chapter) {
        when (result) {
            is EnqueueDownloadResult.Queued -> {
                val msg = if (result.overQuotaWarning) {
                    "Over storage limit — downloading ${chapter.shortNumber} anyway."
                } else {
                    "Queued ${chapter.shortNumber} for download."
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
            EnqueueDownloadResult.AlreadyCompleted -> {
                Toast.makeText(context, "${chapter.shortNumber} is already saved offline.", Toast.LENGTH_SHORT).show()
            }
            EnqueueDownloadResult.AlreadyQueued -> {
                Toast.makeText(context, "${chapter.shortNumber} is already in the download queue.", Toast.LENGTH_SHORT).show()
            }
            EnqueueDownloadResult.NeedsFolder -> Unit
            is EnqueueDownloadResult.Blocked -> {
                Toast.makeText(context, result.reason, Toast.LENGTH_SHORT).show()
            }
            EnqueueDownloadResult.SkippedTombstoned -> Unit
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        AppLockGuard.clearSuppression()
        val chapterToQueue = pendingChapterForFolder
        pendingChapterForFolder = null
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            scope.launch {
                preferencesRepository.setStorageFolderUri(uri.toString())
                downloadRepository.onFolderPermissionUpdated()
                if (chapterToQueue != null) {
                    val currentManga = manga ?: Manga(id = mangaId, title = "Series", coverUrl = "")
                    val res = downloadRepository.enqueueManualDownload(currentManga, chapterToQueue)
                    handleEnqueueResult(res, chapterToQueue)
                }
            }
        }
    }

    LaunchedEffect(mangaId, retryTick) {
        if (manga == null) {
            manga = catalogRepository.getCachedManga(mangaId)
        }
        try {
            manga = catalogRepository.getMangaDetail(mangaId)
            detailError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (manga == null) detailError = e.localizedMessage ?: "Could not load manga details."
        }
    }

    LaunchedEffect(mangaId, identity?.id, retryTick) {
        if (identity != null) {
            try {
                accountRepository.refreshMangaState(identity.id, mangaId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                statusNotice = "Showing locally cached read markers."
            }
        }
    }

    val activeLanguages = remember(selectedLangCode, preferences.enabledLanguages) {
        ReadingLanguage.fromApi(selectedLangCode)?.let { listOf(it) }
            ?: preferences.enabledLanguages.toList()
    }

    val chapterContentRatings = remember(preferences.enabledContentRatings, manga?.contentRating) {
        val currentRating = manga?.contentRating
        if (currentRating != null) preferences.enabledContentRatings + currentRating else preferences.enabledContentRatings
    }

    LaunchedEffect(mangaId, activeLanguages, chapterContentRatings, chapterOffset, retryTick) {
        loadingChapters = true
        chaptersError = null
        try {
            val page = catalogRepository.getChapters(
                mangaId = mangaId,
                languages = activeLanguages,
                contentRatings = chapterContentRatings,
                offset = chapterOffset,
                limit = 60,
            )
            chapters = if (chapterOffset == 0) page.items else (chapters + page.items).distinctBy { it.id }
            hasMoreChapters = page.hasMore
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            chaptersError = e.localizedMessage ?: "Could not load chapters."
            if (chapterOffset > 0 && chapters.isNotEmpty()) {
                chapterOffset = (chapterOffset - 60).coerceAtLeast(0)
            }
        } finally {
            loadingChapters = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ReadexColors.Paper)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ReadexColors.Ink)
            }
            Text(
                text = manga?.title ?: "Series",
                style = MaterialTheme.typography.titleMedium,
                color = ReadexColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(color = ReadexColors.Border)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            detailError?.let { msg ->
                item(key = "detail-error") {
                    ErrorBanner(message = msg, onRetry = { retryTick++ })
                }
            }

            manga?.let { currentManga ->
                item(key = "hero-meta") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            MangaCoverImage(
                                url = currentManga.coverUrl,
                                title = currentManga.title,
                                cornerRadius = 10.dp,
                                modifier = Modifier
                                    .width(108.dp)
                                    .aspectRatio(0.71f),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = currentManga.title,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = ReadexColors.Ink,
                                )
                                val creators = remember(currentManga.authors, currentManga.artists) {
                                    val byId = LinkedHashMap<String, Pair<CreatorRef, MutableList<String>>>()
                                    currentManga.authors.forEach { ref ->
                                        byId.getOrPut(ref.id) { ref to mutableListOf() }.second.add("Author")
                                    }
                                    currentManga.artists.forEach { ref ->
                                        byId.getOrPut(ref.id) { ref to mutableListOf() }.second.add("Artist")
                                    }
                                    byId.values.map { (ref, roles) ->
                                        val roleLabel = if (roles.size == 1 && (currentManga.authors.isNotEmpty() && currentManga.artists.isNotEmpty())) {
                                            " (${roles.first()})"
                                        } else {
                                            ""
                                        }
                                        ref to "${ref.name}$roleLabel"
                                    }
                                }
                                if (creators.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        creators.forEach { (creatorRef, label) ->
                                            Surface(
                                                onClick = { onOpenAuthor(creatorRef) },
                                                shape = RoundedCornerShape(8.dp),
                                                color = ReadexColors.PillActiveBg,
                                                border = BorderStroke(1.dp, ReadexColors.PillActiveBorder),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Person,
                                                        contentDescription = null,
                                                        tint = ReadexColors.AccentLight,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = ReadexColors.AccentLight,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else if (currentManga.author.isNotBlank()) {
                                    Text(
                                        text = currentManga.author,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ReadexColors.AccentSoft,
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    currentManga.publicationStatus.takeIf { it.isNotBlank() }?.let {
                                        TagPill(it.replaceFirstChar { ch -> ch.uppercase() })
                                    }
                                    currentManga.year?.let { TagPill(it.toString()) }
                                    TagPill(currentManga.contentRating.label)
                                }

                                if (identity != null) {
                                    Spacer(Modifier.height(2.dp))
                                    ReadingStatusPicker(
                                        currentStatus = readingStatus,
                                        onSelect = { newStatus ->
                                            scope.launch {
                                                statusNotice = "Saving..."
                                                try {
                                                    accountRepository.setReadingStatus(identity.id, currentManga, newStatus)
                                                    statusNotice = if (newStatus == null) "Removed status." else "Saved as ${newStatus.label}."
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    statusNotice = e.localizedMessage ?: "Saved offline (will sync)."
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        statusNotice?.let {
                            Text(text = it, style = MaterialTheme.typography.bodySmall, color = ReadexColors.Muted)
                        }

                        if (currentManga.description.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { synopsisExpanded = !synopsisExpanded },
                            ) {
                                Text(
                                    text = currentManga.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ReadexColors.Muted,
                                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (synopsisExpanded) "Show less" else "Read synopsis",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ReadexColors.AccentSoft,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }

                        if (currentManga.tagItems.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                currentManga.tagItems.forEach { tagItem ->
                                    Surface(
                                        onClick = { onOpenTag(tagItem) },
                                        shape = RoundedCornerShape(20.dp),
                                        color = ReadexColors.SurfaceVariant,
                                        border = BorderStroke(1.dp, ReadexColors.Border),
                                    ) {
                                        Text(
                                            text = tagItem.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ReadexColors.Ink,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        } else if (currentManga.tags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                currentManga.tags.forEach { tag -> TagPill(tag) }
                            }
                        }
                    }
                }
            }

            item(key = "auto-download-rule") {
                SeriesAutomationCard(
                    rule = seriesRule,
                    globalEnabled = preferences.autoDownloadNextChapter,
                    checking = checkingAuto,
                    onToggle = { enable ->
                        val currentManga = manga ?: Manga(id = mangaId, title = "Series", coverUrl = "")
                        if (enable) {
                            scope.launch {
                                when (val res = automationRepository.enableAutoDownload(currentManga, chapters, identity?.id)) {
                                    is EnableRuleResult.Enabled -> {
                                        requestNotificationsIfNeeded()
                                        Toast.makeText(
                                            context,
                                            "Auto-download enabled (watching for Ch. ${res.baselineChapter + 1}).",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    is EnableRuleResult.NeedsManualBaseline -> {
                                        baselinePromptReason = res.reason
                                        showBaselineDialog = true
                                    }
                                }
                            }
                        } else {
                            scope.launch { automationRepository.disableAutoDownload(mangaId) }
                        }
                    },
                    onPickBaseline = {
                        baselinePromptReason = "Choose the last chapter you finished:"
                        showBaselineDialog = true
                    },
                    onCheckNow = {
                        checkingAuto = true
                        scope.launch {
                            try {
                                val summary = automationRepository.checkSingleSeries(mangaId)
                                val msg = when {
                                    summary.pausedGlobally -> "Automatic downloads are disabled in Rules."
                                    summary.newlyFoundCount > 0 -> "Found the next eligible chapter."
                                    else -> "Checked — up to date."
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    e.localizedMessage ?: "Could not check MangaDex right now.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } finally {
                                checkingAuto = false
                            }
                        }
                    },
                )
            }

            item(key = "chapter-filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = ReadexColors.Border)
                    Text(
                        text = "Chapters",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ReadexColors.Ink,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val chips = listOf("" to "All") + ReadingLanguage.entries.map { it.apiCode to it.shortLabel }
                        chips.forEach { (code, label) ->
                            val selected = selectedLangCode == code
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedLangCode = code
                                    chapterOffset = 0
                                },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ReadexColors.SurfaceVariant,
                                    labelColor = ReadexColors.Ink,
                                    selectedContainerColor = ReadexColors.PillActiveBg,
                                    selectedLabelColor = ReadexColors.AccentLight,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = ReadexColors.Border,
                                    selectedBorderColor = ReadexColors.PillActiveBorder,
                                ),
                            )
                        }
                    }
                    if (loadingChapters) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = ReadexColors.Accent,
                            trackColor = ReadexColors.Border,
                        )
                    }
                }
            }

            chaptersError?.let { msg ->
                item(key = "chapter-error") {
                    ErrorBanner(message = msg, onRetry = { retryTick++ })
                }
            }

            if (!loadingChapters && chaptersError == null && chapters.isEmpty()) {
                item(key = "chapter-empty") {
                    EmptyStateBox("No chapters available in these languages.")
                }
            }

            itemsIndexed(chapters, key = { _, c -> c.id }) { _, chapter ->
                val isRead = (chapter.id in readMarkers) || (chapter.id in localFinishedIds)
                val downloadItem = downloadsByChapter[chapter.id]
                ChapterRow(
                    chapter = chapter,
                    isRead = isRead,
                    showReadToggle = identity != null,
                    downloadItem = downloadItem,
                    onOpen = {
                        if (chapter.isExternal) {
                            val uri = Uri.parse(chapter.externalUrl)
                            if (uri.scheme?.lowercase() in listOf("https", "http")) {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                    .onFailure {
                                        Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        } else {
                            val currentManga = manga ?: Manga(id = mangaId, title = "Series", coverUrl = "")
                            onOpenChapter(currentManga, chapter, chapters)
                        }
                    },
                    onToggleRead = {
                        if (identity != null) {
                            scope.launch {
                                runCatching {
                                    accountRepository.setChapterRead(identity.id, mangaId, chapter.id, !isRead)
                                }
                            }
                        }
                    },
                    onStartDownload = {
                        val currentManga = manga ?: Manga(id = mangaId, title = "Series", coverUrl = "")
                        scope.launch {
                            val res = downloadRepository.enqueueManualDownload(currentManga, chapter)
                            if (res == EnqueueDownloadResult.NeedsFolder) {
                                pendingChapterForFolder = chapter
                                Toast.makeText(
                                    context,
                                    "Choose a download folder to save .cbz files.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                AppLockGuard.suppressNextResumeLock()
                                folderPicker.launch(null)
                            } else {
                                handleEnqueueResult(res, chapter)
                            }
                        }
                    },
                    onPauseDownload = {
                        scope.launch { downloadRepository.pauseDownload(chapter.id) }
                    },
                    onResumeDownload = {
                        scope.launch {
                            val res = downloadRepository.resumeDownload(chapter.id)
                            if (res == EnqueueDownloadResult.NeedsFolder) {
                                pendingChapterForFolder = chapter
                                AppLockGuard.suppressNextResumeLock()
                                folderPicker.launch(null)
                            } else {
                                handleEnqueueResult(res, chapter)
                            }
                        }
                    },
                    onCancelDownload = {
                        scope.launch { downloadRepository.cancelDownload(chapter.id) }
                    },
                    onDeleteDownload = {
                        scope.launch {
                            downloadRepository.deleteDownload(chapter.id, recordTombstone = true)
                            Toast.makeText(context, "Deleted offline ${chapter.shortNumber}.", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
                HorizontalDivider(color = ReadexColors.Border.copy(alpha = 0.6f))
            }

            if (hasMoreChapters && !loadingChapters) {
                item(key = "more-chapters") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OutlinedButton(
                            onClick = { chapterOffset += 60 },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ReadexColors.Border),
                        ) {
                            Text("Load older chapters", color = ReadexColors.AccentSoft, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (showBaselineDialog) {
        BaselinePickerDialog(
            reason = baselinePromptReason,
            currentBaseline = seriesRule?.baselineChapter,
            chapters = chapters,
            onConfirm = { number, chapterId ->
                showBaselineDialog = false
                val currentManga = manga ?: Manga(id = mangaId, title = "Series", coverUrl = "")
                requestNotificationsIfNeeded()
                scope.launch {
                    automationRepository.setManualBaseline(currentManga, number, chapterId)
                    Toast.makeText(
                        context,
                        "Watching for Ch. ${number + 1}.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onDismiss = { showBaselineDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesAutomationCard(
    rule: SeriesAutoRule?,
    globalEnabled: Boolean,
    checking: Boolean,
    onToggle: (Boolean) -> Unit,
    onPickBaseline: () -> Unit,
    onCheckNow: () -> Unit,
) {
    val active = rule?.enabled == true
    EditorialCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Auto-download next chapter",
                    style = MaterialTheme.typography.titleSmall,
                    color = ReadexColors.Ink,
                    fontWeight = FontWeight.Bold,
                )
                val subtitle = when {
                    !globalEnabled -> "Paused globally in Rules -> Automatic downloads."
                    active && rule?.baselineChapter != null ->
                        "Finished Ch. ${rule.baselineChapter} · Watching for Ch. ${rule.baselineChapter + 1}"
                    else -> "Notify and queue only the next integer chapter when released."
                }
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = ReadexColors.Muted)
            }
            Switch(
                checked = active,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ReadexColors.OnAccent,
                    checkedTrackColor = ReadexColors.Accent,
                    uncheckedThumbColor = ReadexColors.Muted,
                    uncheckedTrackColor = ReadexColors.SurfaceVariant,
                ),
            )
        }
        if (active) {
            rule?.lastNote?.takeIf { it.isNotBlank() }?.let { note ->
                Spacer(Modifier.height(6.dp))
                Text(text = note, style = MaterialTheme.typography.bodySmall, color = ReadexColors.AccentSoft)
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = onPickBaseline,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, ReadexColors.Border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text("I've finished chapter…", color = ReadexColors.Ink, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onCheckNow,
                    enabled = !checking && globalEnabled,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, ReadexColors.Border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = ReadexColors.AccentSoft, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (checking) "Checking..." else "Check now",
                        color = ReadexColors.AccentSoft,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BaselinePickerDialog(
    reason: String?,
    currentBaseline: Int?,
    chapters: List<Chapter>,
    onConfirm: (Int, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember(currentBaseline) { mutableStateOf(currentBaseline?.toString().orEmpty()) }
    val integerChoices = remember(chapters) {
        chapters
            .mapNotNull { ch ->
                val parsed = NextChapterRuleEngine.parseChapterNumber(ch.chapter)
                if (parsed != null && parsed.isPureInteger) parsed.major to ch.id else null
            }
            .distinctBy { it.first }
            .take(8)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ReadexColors.Card,
        titleContentColor = ReadexColors.Ink,
        textContentColor = ReadexColors.Muted,
        title = { Text("I've finished chapter…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!reason.isNullOrBlank()) {
                    Text(reason, style = MaterialTheme.typography.bodySmall, color = ReadexColors.Muted)
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { raw -> input = raw.filter(Char::isDigit).take(5) },
                    label = { Text("Last finished chapter number") },
                    placeholder = { Text("e.g. 60 (or 0 to watch for Ch. 1)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ReadexColors.Elevated,
                        unfocusedContainerColor = ReadexColors.Elevated,
                        focusedBorderColor = ReadexColors.AccentSoft,
                        unfocusedBorderColor = ReadexColors.Border,
                        focusedTextColor = ReadexColors.Ink,
                        unfocusedTextColor = ReadexColors.Ink,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (integerChoices.isNotEmpty()) {
                    Text("Or tap a chapter:", style = MaterialTheme.typography.labelMedium, color = ReadexColors.Muted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        integerChoices.forEach { (num, chId) ->
                            FilterChip(
                                selected = input == num.toString(),
                                onClick = { onConfirm(num, chId) },
                                label = { Text("Ch. $num") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ReadexColors.SurfaceVariant,
                                    labelColor = ReadexColors.Ink,
                                    selectedContainerColor = ReadexColors.PillActiveBg,
                                    selectedLabelColor = ReadexColors.AccentLight,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = input == num.toString(),
                                    borderColor = ReadexColors.Border,
                                    selectedBorderColor = ReadexColors.PillActiveBorder,
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val parsed = input.toIntOrNull()
            TextButton(
                onClick = {
                    if (parsed != null) {
                        val matchedId = integerChoices.firstOrNull { it.first == parsed }?.second
                        onConfirm(parsed, matchedId)
                    }
                },
                enabled = parsed != null,
            ) {
                Text("Save", color = ReadexColors.AccentSoft, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ReadexColors.Muted)
            }
        },
    )
}

@Composable
private fun ReadingStatusPicker(
    currentStatus: ReadingStatus?,
    onSelect: (ReadingStatus?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(9.dp),
            color = if (currentStatus != null) ReadexColors.PillActiveBg else ReadexColors.Card,
            border = BorderStroke(1.dp, if (currentStatus != null) ReadexColors.PillActiveBorder else ReadexColors.Border),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = currentStatus?.label ?: "Add to library",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (currentStatus != null) ReadexColors.AccentLight else ReadexColors.Ink,
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (currentStatus != null) ReadexColors.AccentLight else ReadexColors.Muted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("No reading status") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            ReadingStatus.entries.forEach { status ->
                DropdownMenuItem(
                    text = { Text(status.label) },
                    onClick = {
                        onSelect(status)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: Chapter,
    isRead: Boolean,
    showReadToggle: Boolean,
    downloadItem: DownloadItem?,
    onOpen: () -> Unit,
    onToggleRead: () -> Unit,
    onStartDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = chapter.displayLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isRead) ReadexColors.Muted else ReadexColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!showReadToggle && isRead) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = "Finished",
                        tint = ReadexColors.StatusCompletedText,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            val dateText = remember(chapter.publishedAt) { chapter.formattedDate() }
            val meta = listOfNotNull(
                ReadingLanguage.shortLabelFor(chapter.languageCode),
                chapter.scanlationGroup,
                chapter.pagesCount.takeIf { it > 0 && !chapter.isExternal }?.let { "${it}p" },
                if (downloadItem?.state == DownloadState.COMPLETED) "Offline" else null,
                if (chapter.isExternal) "External" else null,
            ).joinToString(" · ")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!dateText.isNullOrBlank()) {
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodySmall,
                        color = ReadexColors.Muted.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
        }
        if (chapter.isExternal) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open external chapter",
                tint = ReadexColors.AccentSoft,
                modifier = Modifier.size(19.dp),
            )
        } else {
            ChapterDownloadAction(
                downloadItem = downloadItem,
                onStart = onStartDownload,
                onOpen = onOpen,
                onPause = onPauseDownload,
                onResume = onResumeDownload,
                onCancel = onCancelDownload,
                onDelete = onDeleteDownload,
            )
        }
        if (showReadToggle) {
            IconButton(onClick = onToggleRead) {
                Icon(
                    imageVector = if (isRead) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = if (isRead) "Mark unread" else "Mark read",
                    tint = if (isRead) ReadexColors.StatusCompletedText else ReadexColors.Muted,
                )
            }
        }
    }
}

@Composable
private fun ChapterDownloadAction(
    downloadItem: DownloadItem?,
    onStart: () -> Unit,
    onOpen: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    Box {
        when (downloadItem?.state) {
            null -> {
                IconButton(onClick = onStart) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = "Download chapter",
                        tint = ReadexColors.Muted,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                IconButton(onClick = { menuOpen = true }) {
                    if (downloadItem.state == DownloadState.DOWNLOADING && downloadItem.pageCount > 0) {
                        CircularProgressIndicator(
                            progress = { downloadItem.progressFraction },
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.4.dp,
                            color = ReadexColors.Accent,
                            trackColor = ReadexColors.Border,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.4.dp,
                            color = ReadexColors.Accent,
                        )
                    }
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Pause download") },
                        onClick = {
                            menuOpen = false
                            onPause()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Cancel download", color = ReadexColors.Danger) },
                        onClick = {
                            menuOpen = false
                            onCancel()
                        },
                    )
                }
            }
            DownloadState.PAUSED, DownloadState.PAUSED_QUOTA, DownloadState.PAUSED_FOLDER -> {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Rounded.PauseCircleOutline,
                        contentDescription = "Paused download",
                        tint = ReadexColors.WarnText,
                        modifier = Modifier.size(21.dp),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Resume download") },
                        onClick = {
                            menuOpen = false
                            onResume()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Cancel download", color = ReadexColors.Danger) },
                        onClick = {
                            menuOpen = false
                            onCancel()
                        },
                    )
                }
            }
            DownloadState.FAILED -> {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Download failed",
                        tint = ReadexColors.Danger,
                        modifier = Modifier.size(21.dp),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Retry download") },
                        onClick = {
                            menuOpen = false
                            onResume()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Cancel download", color = ReadexColors.Danger) },
                        onClick = {
                            menuOpen = false
                            onCancel()
                        },
                    )
                }
            }
            DownloadState.COMPLETED -> {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Saved offline",
                        tint = ReadexColors.StatusCompletedText,
                        modifier = Modifier.size(21.dp),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Read offline") },
                        onClick = {
                            menuOpen = false
                            onOpen()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete offline file", color = ReadexColors.Danger) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
