package dev.nestorida.readex

import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.CreatorRef
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.LibrarySnapshot
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.ui.account.AccountDialog
import dev.nestorida.readex.ui.author.AuthorProfileScreen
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
import dev.nestorida.readex.ui.security.AppLockGuard
import dev.nestorida.readex.ui.security.AppLockOverlay
import dev.nestorida.readex.ui.security.BiometricAuthHelper
import dev.nestorida.readex.ui.security.WindowPrivacyHelper
import dev.nestorida.readex.ui.theme.ReadexColors
import dev.nestorida.readex.ui.theme.ReadexTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apply screen privacy before the first frame so Recents/captures never catch a cold-start flash.
        WindowPrivacyHelper.applyScreenPrivacy(this, secure = true)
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

internal sealed interface DetailRoute {
    data class Series(val mangaId: String, val preview: Manga? = null) : DetailRoute
    data class Author(val creator: CreatorRef) : DetailRoute

    companion object {
        fun serialize(route: DetailRoute): String = when (route) {
            is Series -> "s:${route.mangaId}"
            is Author -> "a:${route.creator.id}|${route.creator.name}"
        }

        fun deserialize(raw: String): DetailRoute? = when {
            raw.startsWith("s:") -> {
                val id = raw.removePrefix("s:")
                if (id.isBlank()) null else Series(mangaId = id, preview = null)
            }
            raw.startsWith("a:") -> {
                val rest = raw.removePrefix("a:")
                val id = rest.substringBefore('|', "")
                val name = rest.substringAfter('|', "")
                if (id.isBlank()) null else Author(CreatorRef(id = id, name = name.ifBlank { "Creator" }))
            }
            else -> null
        }

        val StackSaver = listSaver<List<DetailRoute>, String>(
            save = { stack -> stack.map(::serialize) },
            restore = { saved -> saved.mapNotNull(::deserialize) },
        )
    }
}

@Composable
private fun ReadexRoot(container: AppContainer) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val loadedPreferences by container.preferencesRepository.preferences.collectAsState(initial = null)
    val preferences = loadedPreferences ?: AppPreferences()

    var lockInitialized by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var lockError by remember { mutableStateOf<String?>(null) }
    var promptInFlight by remember { mutableStateOf(false) }
    var lastBackgroundElapsed by remember { mutableStateOf<Long?>(null) }

    fun triggerBiometricUnlock() {
        val host = activity ?: return
        if (promptInFlight) return
        if (!BiometricAuthHelper.canAuthenticate(host)) {
            // Device removed all screen locks since enabling: avoid permanent lockout.
            isLocked = false
            lockError = null
            scope.launch { container.preferencesRepository.setAppLockEnabled(false) }
            return
        }
        promptInFlight = true
        lockError = null
        BiometricAuthHelper.authenticate(
            activity = host,
            onSuccess = {
                promptInFlight = false
                isLocked = false
                lockError = null
            },
            onError = { err ->
                promptInFlight = false
                lockError = err
            },
        )
    }

    LaunchedEffect(loadedPreferences) {
        val prefs = loadedPreferences ?: return@LaunchedEffect
        if (!lockInitialized) {
            lockInitialized = true
            if (prefs.appLockEnabled) {
                isLocked = true
                triggerBiometricUnlock()
            }
        } else if (!prefs.appLockEnabled && isLocked) {
            isLocked = false
            lockError = null
        }
    }

    LaunchedEffect(loadedPreferences?.secureScreenEnabled, loadedPreferences?.appLockEnabled, isLocked) {
        val host = activity ?: return@LaunchedEffect
        val prefs = loadedPreferences ?: return@LaunchedEffect
        WindowPrivacyHelper.applyScreenPrivacy(
            host,
            secure = prefs.secureScreenEnabled || prefs.appLockEnabled || isLocked,
        )
    }

    val latestPrefs by rememberUpdatedState(loadedPreferences)
    val latestIsLocked by rememberUpdatedState(isLocked)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    promptInFlight = false
                    lastBackgroundElapsed = SystemClock.elapsedRealtime()
                }
                Lifecycle.Event.ON_START -> {
                    val bgAt = lastBackgroundElapsed ?: return@LifecycleEventObserver
                    lastBackgroundElapsed = null
                    val prefs = latestPrefs ?: return@LifecycleEventObserver
                    if (!prefs.appLockEnabled) return@LifecycleEventObserver
                    if (AppLockGuard.consumeSuppression()) return@LifecycleEventObserver
                    val elapsedMs = (SystemClock.elapsedRealtime() - bgAt).coerceAtLeast(0L)
                    val timeoutMs = prefs.lockTimeoutSeconds.toLong() * 1000L
                    if (latestIsLocked || elapsedMs >= timeoutMs) {
                        isLocked = true
                        triggerBiometricUnlock()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Hold a neutral dark frame until DataStore delivers initial preferences (~5ms) so locked content never flashes.
    if (loadedPreferences == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ReadexColors.Paper),
        )
        return
    }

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
    var exploreInitialTagId by rememberSaveable { mutableStateOf("") }
    var showAccountDialog by rememberSaveable { mutableStateOf(false) }

    var detailStack by rememberSaveable(stateSaver = DetailRoute.StackSaver) {
        mutableStateOf<List<DetailRoute>>(emptyList())
    }
    var activeReader by remember { mutableStateOf<ReaderLaunchArgs?>(null) }

    fun pushSeries(mangaId: String, preview: Manga? = null) {
        detailStack = detailStack + DetailRoute.Series(mangaId = mangaId, preview = preview)
    }

    fun pushAuthor(creator: CreatorRef) {
        detailStack = detailStack + DetailRoute.Author(creator = creator)
    }

    fun popDetail() {
        if (detailStack.isNotEmpty()) detailStack = detailStack.dropLast(1)
    }

    // Layered Box keeps the 5-tab shell, detail backstack, and open dialogs alive across
    // forward/back navigation and biometric lock/unlock so filters and scroll positions never reset.
    Box(modifier = Modifier.fillMaxSize()) {
        // Top-level 5-tab navigation shell
        BackHandler(enabled = !isLocked && activeReader == null && detailStack.isEmpty() && currentTab != MainTab.HOME) {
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
                        onOpenManga = { manga -> pushSeries(manga.id, manga) },
                        onOpenMangaId = { id -> pushSeries(id, library.mangaById[id]) },
                        onNavigateExplore = { currentTabName = MainTab.EXPLORE.name },
                        onNavigateLibrary = { currentTabName = MainTab.LIBRARY.name },
                        onNavigateDownloads = { currentTabName = MainTab.DOWNLOADS.name },
                    )

                    MainTab.EXPLORE -> ExploreScreen(
                        initialQuery = exploreInitialQuery,
                        onInitialQueryConsumed = { exploreInitialQuery = "" },
                        initialTagId = exploreInitialTagId,
                        onInitialTagConsumed = { exploreInitialTagId = "" },
                        preferences = preferences,
                        catalogRepository = container.catalogRepository,
                        onOpenManga = { manga -> pushSeries(manga.id, manga) },
                        onOpenAuthor = { creator -> pushAuthor(creator) },
                    )

                    MainTab.LIBRARY -> LibraryScreen(
                        identity = identity,
                        library = library,
                        accountRepository = container.accountRepository,
                        onOpenAccountDialog = { showAccountDialog = true },
                        onOpenManga = { manga -> pushSeries(manga.id, manga) },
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

        // Detail backstack layered on top so underlying screens preserve state on back navigation.
        detailStack.forEachIndexed { index, route ->
            val isTopDetail = index == detailStack.lastIndex && activeReader == null && !isLocked
            androidx.compose.runtime.key(index, route) {
                BackHandler(enabled = isTopDetail) { popDetail() }
                when (route) {
                    is DetailRoute.Series -> {
                        MangaDetailScreen(
                            mangaId = route.mangaId,
                            initialManga = route.preview,
                            identity = identity,
                            preferences = preferences,
                            preferencesRepository = container.preferencesRepository,
                            catalogRepository = container.catalogRepository,
                            accountRepository = container.accountRepository,
                            downloadRepository = container.downloadRepository,
                            onBack = { popDetail() },
                            onOpenAuthor = { creator -> pushAuthor(creator) },
                            onOpenTag = { tag ->
                                detailStack = emptyList()
                                exploreInitialTagId = tag.id
                                currentTabName = MainTab.EXPLORE.name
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
                    }
                    is DetailRoute.Author -> {
                        AuthorProfileScreen(
                            creator = route.creator,
                            preferences = preferences,
                            catalogRepository = container.catalogRepository,
                            onBack = { popDetail() },
                            onOpenManga = { manga -> pushSeries(manga.id, manga) },
                        )
                    }
                }
            }
        }

        // Fullscreen Reader overlay
        activeReader?.let { readerArgs ->
            BackHandler(enabled = !isLocked) { activeReader = null }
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
                onFinishChapter = { chapterId, mangaId, exitReader ->
                    val owner = identity
                    if (owner != null) {
                        scope.launch {
                            try {
                                val resolvedMangaId = mangaId.ifBlank {
                                    container.readerRepository.resolveParentMangaId(chapterId)
                                }
                                container.accountRepository.setChapterRead(owner.id, resolvedMangaId, chapterId, read = true)
                                if (exitReader) {
                                    Toast.makeText(context, "Chapter marked as read.", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                if (exitReader) {
                                    Toast.makeText(context, "Saved offline; will sync when online.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    } else if (exitReader) {
                        Toast.makeText(context, "Chapter marked as finished.", Toast.LENGTH_SHORT).show()
                    }
                    if (exitReader) {
                        activeReader = null
                    }
                },
                onExit = { activeReader = null },
            )
        }

        if (showAccountDialog && !isLocked) {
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

        if (isLocked) {
            AppLockOverlay(
                errorMessage = lockError,
                onRequestUnlock = { triggerBiometricUnlock() },
                onMoveToBackground = { activity?.moveTaskToBack(true) },
            )
        }
    }
}
