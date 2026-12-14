package dev.nestorida.readex

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.LibrarySnapshot
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.ui.account.AccountDialog
import dev.nestorida.readex.ui.components.MainTab
import dev.nestorida.readex.ui.components.ReadexBottomBar
import dev.nestorida.readex.ui.components.ReadexTopBar
import dev.nestorida.readex.ui.downloads.DownloadsScreen
import dev.nestorida.readex.ui.explore.ExploreScreen
import dev.nestorida.readex.ui.home.HomeScreen
import dev.nestorida.readex.ui.library.LibraryScreen
import dev.nestorida.readex.ui.manga.MangaDetailScreen
import dev.nestorida.readex.ui.reader.ReaderLaunchArgs
import dev.nestorida.readex.ui.reader.ReaderScreen
import dev.nestorida.readex.ui.rules.RulesScreen
import dev.nestorida.readex.ui.theme.ReadexColors
import dev.nestorida.readex.ui.theme.ReadexTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(ReadexColors.Paper.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(ReadexColors.Paper.toArgb()),
        )
        val container = (application as ReadexApp).container
        setContent {
            ReadexTheme {
                ReadexRoot(container)
            }
        }
    }
}

@Composable
private fun ReadexRoot(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val preferences by container.preferencesRepository.preferences.collectAsState(initial = AppPreferences())
    val identity by container.accountRepository.identity.collectAsState()
    val sessionWarning by container.accountRepository.sessionWarning.collectAsState()
    val latestProgress by container.readerRepository.observeLatestProgress().collectAsState(initial = null)
    val downloadedBytes by container.downloadRepository.observeCompletedBytes().collectAsState(initial = 0L)
    val downloadItems by container.downloadRepository.observeAllDownloads().collectAsState(initial = emptyList())
    val readChapterIds by remember(identity?.id) {
        container.downloadRepository.observeReadChapterIds(identity?.id)
    }.collectAsState(initial = emptySet())

    val library by remember(identity?.id) {
        container.accountRepository.observeLibrary(identity?.id)
    }.collectAsState(initial = LibrarySnapshot(emptyList(), emptyList(), emptyMap(), 0))

    LaunchedEffect(Unit) {
        container.accountRepository.initialize()
        container.downloadRepository.reconcileStorage()
    }

    LaunchedEffect(identity?.id) {
        val owner = identity ?: return@LaunchedEffect
        runCatching { container.accountRepository.flushPending(owner.id) }
    }

    LaunchedEffect(sessionWarning) {
        val msg = sessionWarning ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        container.accountRepository.dismissSessionWarning()
    }

    var currentTabName by rememberSaveable { mutableStateOf(MainTab.HOME.name) }
    val currentTab = MainTab.entries.firstOrNull { it.name == currentTabName } ?: MainTab.HOME

    var exploreInitialQuery by rememberSaveable { mutableStateOf("") }
    var showAccountDialog by rememberSaveable { mutableStateOf(false) }

    var activeMangaId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeMangaPreview by remember { mutableStateOf<Manga?>(null) }
    var activeReader by remember { mutableStateOf<ReaderLaunchArgs?>(null) }

    // Fullscreen Reader overlay
    activeReader?.let { readerArgs ->
        BackHandler { activeReader = null }
        ReaderScreen(
            args = readerArgs,
            preferences = preferences,
            preferencesRepository = container.preferencesRepository,
            readerRepository = container.readerRepository,
            onSwitchChapter = { target ->
                activeReader = readerArgs.copy(
                    chapterId = target.id,
                    chapterLabel = target.displayLabel,
                    languageCode = target.languageCode,
                    scanlationGroup = target.scanlationGroup,
                    startAtBeginning = true,
                )
            },
            onFinishChapter = { chapterId, mangaId ->
                val owner = identity
                if (owner != null) {
                    scope.launch {
                        try {
                            val resolvedMangaId = mangaId.ifBlank {
                                container.readerRepository.resolveParentMangaId(chapterId)
                            }
                            container.accountRepository.setChapterRead(owner.id, resolvedMangaId, chapterId, read = true)
                            Toast.makeText(context, "Chapter marked as read.", Toast.LENGTH_SHORT).show()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Toast.makeText(context, "Saved offline; will sync when online.", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    Toast.makeText(context, "Chapter marked as finished.", Toast.LENGTH_SHORT).show()
                }
                activeReader = null
            },
            onExit = { activeReader = null },
        )
        return
    }

    // Series Detail screen
    activeMangaId?.let { mangaId ->
        BackHandler {
            activeMangaId = null
            activeMangaPreview = null
        }
        MangaDetailScreen(
            mangaId = mangaId,
            initialManga = activeMangaPreview,
            identity = identity,
            preferences = preferences,
            preferencesRepository = container.preferencesRepository,
            catalogRepository = container.catalogRepository,
            accountRepository = container.accountRepository,
            downloadRepository = container.downloadRepository,
            onBack = {
                activeMangaId = null
                activeMangaPreview = null
            },
            onOpenChapter = { manga, chapter, siblings ->
                activeReader = ReaderLaunchArgs(
                    chapterId = chapter.id,
                    mangaId = manga.id,
                    mangaTitle = manga.title,
                    coverUrl = manga.coverUrl,
                    chapterLabel = chapter.displayLabel,
                    languageCode = chapter.languageCode,
                    scanlationGroup = chapter.scanlationGroup,
                    siblingChapters = siblings,
                )
            },
        )
        return
    }

    // Top-level 5-tab navigation shell
    BackHandler(enabled = currentTab != MainTab.HOME) {
        currentTabName = MainTab.HOME.name
    }

    Scaffold(
        containerColor = ReadexColors.Paper,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ReadexTopBar(
                identity = identity,
                pendingSyncCount = library.pendingMutationsCount,
                onBrandClick = { currentTabName = MainTab.HOME.name },
                onAccountClick = { showAccountDialog = true },
            )
        },
        bottomBar = {
            ReadexBottomBar(
                currentTab = currentTab,
                onSelect = { currentTabName = it.name },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (currentTab) {
                MainTab.HOME -> HomeScreen(
                    preferences = preferences,
                    latestProgress = latestProgress,
                    library = library,
                    downloadedBytes = downloadedBytes,
                    downloadedCount = downloadItems.count { it.state == DownloadState.COMPLETED },
                    catalogRepository = container.catalogRepository,
                    onSearchCatalog = { query ->
                        exploreInitialQuery = query
                        currentTabName = MainTab.EXPLORE.name
                    },
                    onResumeChapter = { progress ->
                        activeReader = ReaderLaunchArgs(
                            chapterId = progress.chapterId,
                            mangaId = progress.mangaId,
                            mangaTitle = progress.mangaTitle,
                            coverUrl = progress.coverUrl,
                            chapterLabel = progress.chapterLabel,
                            languageCode = progress.languageCode,
                            scanlationGroup = progress.scanlationGroup,
                            startAtBeginning = progress.finished,
                        )
                    },
                    onOpenManga = { manga ->
                        activeMangaPreview = manga
                        activeMangaId = manga.id
                    },
                    onOpenMangaId = { id ->
                        activeMangaPreview = library.mangaById[id]
                        activeMangaId = id
                    },
                    onNavigateExplore = { currentTabName = MainTab.EXPLORE.name },
                    onNavigateLibrary = { currentTabName = MainTab.LIBRARY.name },
                    onNavigateDownloads = { currentTabName = MainTab.DOWNLOADS.name },
                )

                MainTab.EXPLORE -> ExploreScreen(
                    initialQuery = exploreInitialQuery,
                    onInitialQueryConsumed = { exploreInitialQuery = "" },
                    preferences = preferences,
                    catalogRepository = container.catalogRepository,
                    onOpenManga = { manga ->
                        activeMangaPreview = manga
                        activeMangaId = manga.id
                    },
                )

                MainTab.LIBRARY -> LibraryScreen(
                    identity = identity,
                    library = library,
                    accountRepository = container.accountRepository,
                    onOpenAccountDialog = { showAccountDialog = true },
                    onOpenManga = { manga ->
                        activeMangaPreview = manga
                        activeMangaId = manga.id
                    },
                )

                MainTab.DOWNLOADS -> DownloadsScreen(
                    preferences = preferences,
                    preferencesRepository = container.preferencesRepository,
                    downloadRepository = container.downloadRepository,
                    downloads = downloadItems,
                    readChapterIds = readChapterIds,
                    ownerId = identity?.id,
                    downloadedBytes = downloadedBytes,
                    onOpenDownloadedChapter = { item ->
                        val offlineSiblings = downloadItems
                            .filter { it.mangaId == item.mangaId && it.state == DownloadState.COMPLETED }
                            .sortedByDescending { it.chapterNumber?.toDoubleOrNull() ?: -1.0 }
                            .map { dl ->
                                Chapter(
                                    id = dl.chapterId,
                                    mangaId = dl.mangaId,
                                    volume = dl.volume,
                                    chapter = dl.chapterNumber,
                                    title = null,
                                    languageCode = dl.languageCode,
                                    scanlationGroup = dl.scanlationGroup,
                                    externalUrl = null,
                                    pagesCount = dl.pageCount,
                                    publishedAt = null,
                                )
                            }
                        activeReader = ReaderLaunchArgs(
                            chapterId = item.chapterId,
                            mangaId = item.mangaId,
                            mangaTitle = item.mangaTitle,
                            coverUrl = item.coverUrl,
                            chapterLabel = item.chapterLabel,
                            languageCode = item.languageCode,
                            scanlationGroup = item.scanlationGroup,
                            siblingChapters = offlineSiblings,
                        )
                    },
                    onNavigateRules = { currentTabName = MainTab.RULES.name },
                )

                MainTab.RULES -> RulesScreen(
                    preferences = preferences,
                    preferencesRepository = container.preferencesRepository,
                )
            }
        }
    }

    if (showAccountDialog) {
        AccountDialog(
            identity = identity,
            pendingSyncCount = library.pendingMutationsCount,
            accountRepository = container.accountRepository,
            onDismiss = { showAccountDialog = false },
            onSignedIn = {
                val owner = container.accountRepository.identity.value
                if (owner != null) {
                    scope.launch { runCatching { container.accountRepository.syncLibrary(owner.id) } }
                }
            },
        )
    }
}
