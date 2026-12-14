package dev.nestorida.readex.ui.reader

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.nestorida.readex.data.local.prefs.UserPreferencesRepository
import dev.nestorida.readex.data.remote.DecodedPage
import dev.nestorida.readex.data.repository.ReaderRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.PageFit
import dev.nestorida.readex.domain.model.ReaderMode
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.ReadingProgress
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class ReaderLaunchArgs(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val coverUrl: String,
    val chapterLabel: String,
    val chapterNumber: String? = null,
    val languageCode: String,
    val scanlationGroup: String,
    val startAtBeginning: Boolean = false,
    val siblingChapters: List<Chapter> = emptyList(),
)

private sealed interface PageLoadState {
    data object Loading : PageLoadState
    data class Ready(val page: DecodedPage) : PageLoadState
    data class Failed(val message: String) : PageLoadState
}

@OptIn(FlowPreview::class)
@Composable
fun ReaderScreen(
    args: ReaderLaunchArgs,
    preferences: AppPreferences,
    preferencesRepository: UserPreferencesRepository,
    readerRepository: ReaderRepository,
    onSwitchChapter: (Chapter) -> Unit,
    onFinishChapter: (chapterId: String, mangaId: String, exitReader: Boolean) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    SideEffect {
        readerRepository.setPageConcurrency(preferences.simultaneousPageLoads)
    }

    var menuVisible by rememberSaveable { mutableStateOf(false) }
    var settingsVisible by rememberSaveable { mutableStateOf(false) }
    var manifestRetry by remember(args.chapterId) { mutableIntStateOf(0) }
    var manifestLoading by remember(args.chapterId) { mutableStateOf(true) }
    var manifestError by remember(args.chapterId) { mutableStateOf<String?>(null) }
    var pageUrls by remember(args.chapterId) { mutableStateOf<List<String>>(emptyList()) }
    var isLocalOffline by remember(args.chapterId) { mutableStateOf(false) }

    var restoredPosition by remember(args.chapterId) { mutableStateOf(false) }
    var currentPage by rememberSaveable(args.chapterId) { mutableIntStateOf(0) }
    var scrollFraction by rememberSaveable(args.chapterId) { mutableFloatStateOf(0f) }
    var chapterFinished by remember(args.chapterId) { mutableStateOf(false) }
    val saveScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    var zoom by rememberSaveable { mutableFloatStateOf(preferences.zoom) }
    var panOffset by remember(args.chapterId) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(preferences.zoom) {
        if (kotlin.math.abs(zoom - preferences.zoom) > 0.01f) {
            zoom = preferences.zoom
        }
    }

    LaunchedEffect(args.chapterId, manifestRetry) {
        manifestLoading = true
        manifestError = null
        try {
            if (!restoredPosition) {
                val saved = readerRepository.getChapterProgress(args.chapterId)
                if (saved != null) {
                    chapterFinished = saved.finished
                }
                if (saved != null && !args.startAtBeginning) {
                    currentPage = saved.pageIndex.coerceAtLeast(0)
                    scrollFraction = saved.scrollOffsetFraction.coerceAtLeast(0f)
                } else {
                    currentPage = 0
                    scrollFraction = 0f
                }
                restoredPosition = true
            }
            val manifest = readerRepository.getManifest(args.chapterId)
            pageUrls = manifest.pageUrls
            isLocalOffline = manifest.isLocalOffline
            if (currentPage >= manifest.pageUrls.size) {
                currentPage = (manifest.pageUrls.size - 1).coerceAtLeast(0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            manifestError = e.localizedMessage ?: "Could not load chapter pages."
        } finally {
            manifestLoading = false
        }
    }

    fun persistProgress(finished: Boolean = false) {
        if (pageUrls.isEmpty()) return
        if (finished) chapterFinished = true
        val effectiveFinished = finished || chapterFinished
        val progress = ReadingProgress(
            chapterId = args.chapterId,
            mangaId = args.mangaId,
            mangaTitle = args.mangaTitle,
            coverUrl = args.coverUrl,
            chapterLabel = args.chapterLabel,
            languageCode = args.languageCode,
            scanlationGroup = args.scanlationGroup,
            pageIndex = currentPage.coerceIn(0, pageUrls.lastIndex),
            pageCount = pageUrls.size,
            scrollOffsetFraction = scrollFraction,
            finished = effectiveFinished,
            updatedAt = System.currentTimeMillis(),
        )
        saveScope.launch {
            withContext(NonCancellable) {
                readerRepository.saveProgress(progress)
            }
        }
    }

    DisposableEffect(lifecycleOwner, args.chapterId, pageUrls.size) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                persistProgress()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            persistProgress()
        }
    }

    LaunchedEffect(args.chapterId, pageUrls) {
        if (pageUrls.isEmpty()) return@LaunchedEffect
        snapshotFlow { currentPage to scrollFraction }
            .debounce(400)
            .collect { persistProgress() }
    }

    LaunchedEffect(pageUrls, currentPage, preferences.pagesToPreload) {
        if (pageUrls.isEmpty() || preferences.pagesToPreload <= 0) return@LaunchedEffect
        delay(150)
        val end = minOf(currentPage + preferences.pagesToPreload, pageUrls.lastIndex)
        for (idx in (currentPage + 1)..end) {
            launch {
                runCatching { readerRepository.loadPage(pageUrls[idx]) }
            }
        }
    }

    // Sibling chapter navigation (ordered descending in MangaDex feed: index - 1 is next chapter, index + 1 is prev)
    val sameLangSiblings = remember(args.siblingChapters, args.languageCode) {
        args.siblingChapters.filter { !it.isExternal && it.languageCode == args.languageCode }
    }
    val currentSiblingIdx = remember(sameLangSiblings, args.chapterId) {
        sameLangSiblings.indexOfFirst { it.id == args.chapterId }
    }
    val nextChapter = remember(sameLangSiblings, currentSiblingIdx) {
        if (currentSiblingIdx > 0) sameLangSiblings[currentSiblingIdx - 1] else null
    }
    val prevChapter = remember(sameLangSiblings, currentSiblingIdx) {
        if (currentSiblingIdx in 0 until sameLangSiblings.lastIndex) sameLangSiblings[currentSiblingIdx + 1] else null
    }

    fun updateZoom(newZoom: Float) {
        val clamped = newZoom.coerceIn(0.75f, 3.0f)
        zoom = clamped
        if (clamped <= 1.01f) panOffset = Offset.Zero
        scope.launch { preferencesRepository.setZoom(clamped) }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ReadexColors.ReaderCanvas),
    ) {
        val viewportW = maxWidth
        val viewportH = maxHeight
        val density = LocalDensity.current
        val viewportWPx = with(density) { viewportW.toPx().coerceAtLeast(1f) }
        val viewportHPx = with(density) { viewportH.toPx().coerceAtLeast(1f) }

        when {
            manifestLoading && pageUrls.isEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = ReadexColors.Accent)
                    Text("Loading chapter...", color = ReadexColors.Muted, style = MaterialTheme.typography.bodySmall)
                }
            }

            manifestError != null && pageUrls.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = manifestError.orEmpty(),
                        color = ReadexColors.Muted,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { manifestRetry++ },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ReadexColors.Accent,
                                contentColor = ReadexColors.OnAccent,
                            ),
                        ) {
                            Text("Retry", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = onExit) {
                            Text("Back", color = ReadexColors.Ink)
                        }
                    }
                }
            }

            pageUrls.isNotEmpty() -> {
                val pageCount = pageUrls.size
                val mode = preferences.readerMode
                val fit = preferences.pageFit

                androidx.compose.runtime.key(mode, args.chapterId) {
                    val safeFirst = currentPage.coerceIn(0, pageCount - 1)
                    val listState = rememberLazyListState(
                        initialFirstVisibleItemIndex = safeFirst,
                        initialFirstVisibleItemScrollOffset = (scrollFraction * viewportWPx).roundToInt().coerceAtLeast(0),
                    )
                    val pagerState = rememberPagerState(initialPage = safeFirst) { pageCount + 1 }
                    val isOnEndCard = mode != ReaderMode.VERTICAL_SCROLL && pagerState.currentPage >= pageCount

                    if (mode == ReaderMode.VERTICAL_SCROLL) {
                        LaunchedEffect(listState, viewportWPx) {
                            snapshotFlow {
                                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                            }.collect { (idx, off) ->
                                if (idx < pageCount) {
                                    currentPage = idx
                                    scrollFraction = (off / viewportWPx).coerceAtLeast(0f)
                                }
                            }
                        }
                    } else {
                        LaunchedEffect(pagerState) {
                            snapshotFlow { pagerState.settledPage }.collect { idx ->
                                currentPage = idx.coerceIn(0, pageCount - 1)
                                scrollFraction = 0f
                                panOffset = Offset.Zero
                            }
                        }
                    }

                    fun jumpTo(targetIndex: Int) {
                        val maxIdx = if (mode == ReaderMode.VERTICAL_SCROLL) pageCount - 1 else pageCount
                        val clamped = targetIndex.coerceIn(0, maxIdx)
                        scope.launch {
                            if (mode == ReaderMode.VERTICAL_SCROLL) {
                                listState.scrollToItem(clamped, 0)
                            } else {
                                pagerState.scrollToPage(clamped)
                            }
                        }
                    }

                    val onStageTap: (Float) -> Unit = { xFraction ->
                        if (mode == ReaderMode.VERTICAL_SCROLL || isOnEndCard || zoom > 1.05f || xFraction in 0.28f..0.72f) {
                            menuVisible = !menuVisible
                            if (!menuVisible) settingsVisible = false
                        } else {
                            val forward = (xFraction < 0.28f) == (mode == ReaderMode.RIGHT_TO_LEFT)
                            val basePage = pagerState.currentPage
                            jumpTo(basePage + if (forward) 1 else -1)
                        }
                    }

                    val latestZoom by rememberUpdatedState(zoom)
                    val latestTap by rememberUpdatedState(onStageTap)
                    val latestOnEndCard by rememberUpdatedState(isOnEndCard)

                    val gestureModifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .pointerInput(mode) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (!latestOnEndCard) {
                                        updateZoom(if (latestZoom > 1.1f) 1f else 1.85f)
                                    }
                                },
                                onTap = { tapOffset ->
                                    latestTap(tapOffset.x / size.width.coerceAtLeast(1))
                                },
                            )
                        }
                        .pointerInput(mode) {
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                val startZoom = latestZoom
                                var localZoom = startZoom
                                var accumX = 0f
                                var accumY = 0f
                                // 0 = undecided, 1 = locked horizontal pan, -1 = locked vertical scroll
                                var verticalScrollAxisLock = 0
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2 && !latestOnEndCard) {
                                        val zoomFactor = event.calculateZoom()
                                        val panDelta = event.calculatePan()
                                        if (zoomFactor != 1f) {
                                            localZoom = (localZoom * zoomFactor).coerceIn(0.75f, 3.0f)
                                            zoom = localZoom
                                        }
                                        if (localZoom > 1.01f) {
                                            val maxX = viewportWPx * (localZoom - 1f) * 0.5f
                                            val maxY = viewportHPx * (localZoom - 1f) * 0.5f
                                            panOffset = Offset(
                                                x = (panOffset.x + panDelta.x).coerceIn(-maxX, maxX),
                                                y = (panOffset.y + panDelta.y).coerceIn(-maxY, maxY),
                                            )
                                        } else {
                                            panOffset = Offset.Zero
                                        }
                                        event.changes.forEach { it.consume() }
                                    } else if (pressedCount == 1 && zoom > 1.05f && !latestOnEndCard) {
                                        val panDelta = event.calculatePan()
                                        if (mode != ReaderMode.VERTICAL_SCROLL) {
                                            if (panDelta != Offset.Zero) {
                                                val maxX = viewportWPx * (zoom - 1f) * 0.5f
                                                val maxY = viewportHPx * (zoom - 1f) * 0.5f
                                                panOffset = Offset(
                                                    x = (panOffset.x + panDelta.x).coerceIn(-maxX, maxX),
                                                    y = (panOffset.y + panDelta.y).coerceIn(-maxY, maxY),
                                                )
                                                event.changes.forEach { it.consume() }
                                            }
                                        } else if (panDelta != Offset.Zero) {
                                            if (verticalScrollAxisLock == 0) {
                                                accumX += panDelta.x
                                                accumY += panDelta.y
                                                if (kotlin.math.abs(accumX) > slop || kotlin.math.abs(accumY) > slop) {
                                                    verticalScrollAxisLock =
                                                        if (kotlin.math.abs(accumX) > kotlin.math.abs(accumY)) 1 else -1
                                                }
                                            }
                                            if (verticalScrollAxisLock == 1) {
                                                val maxX = viewportWPx * (zoom - 1f) * 0.5f
                                                panOffset = panOffset.copy(
                                                    x = (panOffset.x + panDelta.x).coerceIn(-maxX, maxX),
                                                )
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                if (kotlin.math.abs(localZoom - startZoom) > 0.01f) {
                                    scope.launch { preferencesRepository.setZoom(localZoom) }
                                }
                            }
                        }

                    val handleEndFinish: () -> Unit = {
                        persistProgress(finished = true)
                        onFinishChapter(args.chapterId, args.mangaId, true)
                    }
                    val handleSwitchChapter: (Chapter) -> Unit = { target ->
                        val advancingNext = nextChapter != null && target.id == nextChapter.id
                        persistProgress(finished = advancingNext)
                        if (advancingNext) {
                            onFinishChapter(args.chapterId, args.mangaId, false)
                        }
                        onSwitchChapter(target)
                    }

                    Box(modifier = gestureModifier) {
                        if (mode == ReaderMode.VERTICAL_SCROLL) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = panOffset.x
                                    },
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                items(pageCount, key = { it }) { index ->
                                    ReaderPageItem(
                                        url = pageUrls[index],
                                        pageNumber = index + 1,
                                        viewportW = viewportW,
                                        viewportH = viewportH,
                                        fit = fit,
                                        readerRepository = readerRepository,
                                    )
                                }
                                item(key = "chapter-end") {
                                    ChapterEndCard(
                                        chapterLabel = args.chapterLabel,
                                        nextChapter = nextChapter,
                                        prevChapter = prevChapter,
                                        onFinish = handleEndFinish,
                                        onSwitchChapter = handleSwitchChapter,
                                    )
                                }
                            }
                        } else {
                            HorizontalPager(
                                state = pagerState,
                                reverseLayout = mode == ReaderMode.RIGHT_TO_LEFT,
                                userScrollEnabled = zoom <= 1.05f || isOnEndCard,
                                modifier = Modifier.fillMaxSize(),
                            ) { index ->
                                if (index >= pageCount) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        ChapterEndCard(
                                            chapterLabel = args.chapterLabel,
                                            nextChapter = nextChapter,
                                            prevChapter = prevChapter,
                                            onFinish = handleEndFinish,
                                            onSwitchChapter = handleSwitchChapter,
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                scaleX = zoom
                                                scaleY = zoom
                                                translationX = panOffset.x
                                                translationY = panOffset.y
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        ReaderPageItem(
                                            url = pageUrls[index],
                                            pageNumber = index + 1,
                                            viewportW = viewportW,
                                            viewportH = viewportH,
                                            fit = fit,
                                            readerRepository = readerRepository,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Reader Chrome Overlay
                    if (menuVisible) {
                        // Top toolbar
                        Surface(
                            color = ReadexColors.Paper.copy(alpha = 0.96f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter),
                        ) {
                            Column(modifier = Modifier.statusBarsPadding()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            persistProgress()
                                            onExit()
                                        },
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, ReadexColors.Border),
                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp),
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = ReadexColors.Ink, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Exit", color = ReadexColors.Ink, fontWeight = FontWeight.Bold)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = args.mangaTitle,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = ReadexColors.Ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (isLocalOffline) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = ReadexColors.StatusCompletedBg,
                                                ) {
                                                    Text(
                                                        text = "Offline · CBZ",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = ReadexColors.StatusCompletedText,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        val sourceTag = if (isLocalOffline) "Local CBZ" else "MangaDex"
                                        val groupPart = args.scanlationGroup.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                        Text(
                                            text = "${args.chapterLabel} · ${ReadingLanguage.shortLabelFor(args.languageCode)}$groupPart · $sourceTag",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ReadexColors.Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        onClick = { settingsVisible = !settingsVisible },
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (settingsVisible) ReadexColors.PillActiveBg else Color.Transparent,
                                        border = BorderStroke(1.dp, if (settingsVisible) ReadexColors.PillActiveBorder else ReadexColors.Border),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Tune,
                                            contentDescription = "Reader settings",
                                            tint = if (settingsVisible) ReadexColors.AccentLight else ReadexColors.Ink,
                                            modifier = Modifier.padding(9.dp).size(19.dp),
                                        )
                                    }
                                }
                                HorizontalDivider(color = ReadexColors.Border)
                            }
                        }

                        // Floating Settings Panel
                        if (settingsVisible) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(start = 12.dp, end = 12.dp, bottom = 74.dp)
                                    .fillMaxWidth()
                                    .heightIn(max = viewportH * 0.62f),
                                shape = RoundedCornerShape(14.dp),
                                color = ReadexColors.ReaderPanel,
                                border = BorderStroke(1.dp, Color(0xFF55545C)),
                                shadowElevation = 16.dp,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text("Reader settings", style = MaterialTheme.typography.titleMedium, color = ReadexColors.Ink)

                                    SettingChipGroup(
                                        label = "Mode",
                                        options = ReaderMode.entries.map { it to it.label },
                                        selected = preferences.readerMode,
                                        onSelect = { scope.launch { preferencesRepository.setReaderMode(it) } },
                                    )

                                    HorizontalDivider(color = ReadexColors.Border)

                                    SettingChipGroup(
                                        label = "Fit",
                                        options = PageFit.entries.map { it to it.label },
                                        selected = preferences.pageFit,
                                        onSelect = { scope.launch { preferencesRepository.setPageFit(it) } },
                                    )

                                    HorizontalDivider(color = ReadexColors.Border)

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("Zoom", style = MaterialTheme.typography.labelLarge, color = ReadexColors.Ink)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = { updateZoom(zoom - 0.25f) },
                                                enabled = zoom > 0.76f,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, ReadexColors.Border),
                                                contentPadding = PaddingValues(0.dp),
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Icon(Icons.Rounded.Remove, contentDescription = "Zoom out", tint = ReadexColors.Ink, modifier = Modifier.size(16.dp))
                                            }
                                            Text(
                                                text = "${(zoom * 100).roundToInt()}%",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = ReadexColors.Ink,
                                                modifier = Modifier.width(44.dp),
                                                textAlign = TextAlign.Center,
                                            )
                                            OutlinedButton(
                                                onClick = { updateZoom(zoom + 0.25f) },
                                                enabled = zoom < 2.99f,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, ReadexColors.Border),
                                                contentPadding = PaddingValues(0.dp),
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = "Zoom in", tint = ReadexColors.Ink, modifier = Modifier.size(16.dp))
                                            }
                                            OutlinedButton(
                                                onClick = { updateZoom(1f) },
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, ReadexColors.Border),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                Text("Reset", color = ReadexColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }

                                    HorizontalDivider(color = ReadexColors.Border)

                                    SettingChipGroup(
                                        label = "Simultaneous loads",
                                        options = (1..4).map { it to it.toString() },
                                        selected = preferences.simultaneousPageLoads,
                                        onSelect = { scope.launch { preferencesRepository.setSimultaneousLoads(it) } },
                                    )

                                    SettingChipGroup(
                                        label = "Pages to preload",
                                        options = (0..4).map { it to it.toString() },
                                        selected = preferences.pagesToPreload,
                                        onSelect = { scope.launch { preferencesRepository.setPagesToPreload(it) } },
                                    )
                                }
                            }
                        }

                        // Bottom Scrub Bar
                        Surface(
                            color = ReadexColors.Paper.copy(alpha = 0.96f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter),
                        ) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                HorizontalDivider(color = ReadexColors.Border)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val canGoPrev = if (isOnEndCard) pageCount > 0 else currentPage > 0
                                    OutlinedButton(
                                        onClick = {
                                            if (isOnEndCard) jumpTo(pageCount - 1) else jumpTo(currentPage - 1)
                                        },
                                        enabled = canGoPrev,
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, ReadexColors.Border),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    ) {
                                        Text("Prev", color = if (canGoPrev) ReadexColors.Ink else ReadexColors.Muted, fontSize = 12.sp)
                                    }

                                    Text(
                                        text = "${currentPage + 1} / $pageCount",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ReadexColors.Ink,
                                    )

                                    if (pageCount > 1) {
                                        var scrub by remember(currentPage) { mutableFloatStateOf(currentPage.toFloat()) }
                                        Slider(
                                            value = scrub,
                                            onValueChange = { scrub = it },
                                            onValueChangeFinished = { jumpTo(scrub.roundToInt()) },
                                            valueRange = 0f..(pageCount - 1).toFloat(),
                                            colors = SliderDefaults.colors(
                                                thumbColor = ReadexColors.Accent,
                                                activeTrackColor = ReadexColors.Accent,
                                                inactiveTrackColor = ReadexColors.Border,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        )
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                    }

                                    val onLastPage = currentPage >= pageCount - 1
                                    if (onLastPage) {
                                        Button(
                                            onClick = handleEndFinish,
                                            shape = RoundedCornerShape(9.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = ReadexColors.Accent,
                                                contentColor = ReadexColors.OnAccent,
                                            ),
                                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                                        ) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Finish", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { jumpTo(currentPage + 1) },
                                            shape = RoundedCornerShape(9.dp),
                                            border = BorderStroke(1.dp, ReadexColors.Border),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        ) {
                                            Text("Next", color = ReadexColors.Ink, fontSize = 12.sp)
                                            Spacer(Modifier.width(4.dp))
                                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = ReadexColors.Ink, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // Subtle idle wake pill
                        Surface(
                            onClick = { menuVisible = true },
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xDA18191C),
                            border = BorderStroke(1.dp, Color(0x6BE8E1E3)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .navigationBarsPadding()
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "${currentPage + 1} / $pageCount · Menu",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPageItem(
    url: String,
    pageNumber: Int,
    viewportW: Dp,
    viewportH: Dp,
    fit: PageFit,
    readerRepository: ReaderRepository,
) {
    var retryAttempt by remember(url) { mutableIntStateOf(0) }
    var state by remember(url) {
        val warm = readerRepository.cachedPage(url)
        mutableStateOf<PageLoadState>(if (warm != null) PageLoadState.Ready(warm) else PageLoadState.Loading)
    }

    LaunchedEffect(url, retryAttempt) {
        if (retryAttempt == 0 && state is PageLoadState.Ready) return@LaunchedEffect
        state = PageLoadState.Loading
        state = try {
            PageLoadState.Ready(readerRepository.loadPage(url, forceReload = retryAttempt > 0))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PageLoadState.Failed(e.localizedMessage ?: "Failed to load page.")
        }
    }

    val decoded = (state as? PageLoadState.Ready)?.page
    val aspectRatio = decoded?.aspectRatio ?: readerRepository.knownAspectRatio(url) ?: 0.67f
    val density = LocalDensity.current

    val pageWidth = when (fit) {
        PageFit.FIT_WIDTH -> viewportW
        PageFit.FIT_PAGE -> minOf(viewportW, viewportH * aspectRatio)
        PageFit.ORIGINAL -> if (decoded != null) {
            with(density) { decoded.sourceWidth.toDp() }.coerceAtMost(viewportW * 2.5f)
        } else {
            viewportW
        }
    }
    val pageHeight = (pageWidth / aspectRatio).coerceAtLeast(120.dp)

    Box(
        modifier = Modifier
            .width(pageWidth)
            .height(pageHeight),
        contentAlignment = Alignment.Center,
    ) {
        when (val s = state) {
            PageLoadState.Loading -> {
                var showSpinner by remember(url) { mutableStateOf(false) }
                LaunchedEffect(url) {
                    delay(180)
                    showSpinner = true
                }
                if (showSpinner) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            color = ReadexColors.Accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "Page $pageNumber",
                            style = MaterialTheme.typography.bodySmall,
                            color = ReadexColors.Muted,
                        )
                    }
                }
            }

            is PageLoadState.Failed -> {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Page $pageNumber failed to load",
                        style = MaterialTheme.typography.titleSmall,
                        color = ReadexColors.Ink,
                    )
                    Text(
                        text = s.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = ReadexColors.Muted,
                        textAlign = TextAlign.Center,
                    )
                    OutlinedButton(
                        onClick = { retryAttempt++ },
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ReadexColors.Border),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = ReadexColors.AccentSoft, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry page", color = ReadexColors.AccentSoft, fontWeight = FontWeight.Bold)
                    }
                }
            }

            is PageLoadState.Ready -> {
                Image(
                    bitmap = s.page.bitmap.asImageBitmap(),
                    contentDescription = "Page $pageNumber",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun ChapterEndCard(
    chapterLabel: String,
    nextChapter: Chapter?,
    prevChapter: Chapter?,
    onFinish: () -> Unit,
    onSwitchChapter: (Chapter) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Finished $chapterLabel",
            style = MaterialTheme.typography.titleMedium,
            color = ReadexColors.Ink,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (prevChapter != null) {
                OutlinedButton(
                    onClick = { onSwitchChapter(prevChapter) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ReadexColors.Border),
                ) {
                    Text("Prev: ${prevChapter.shortNumber}", color = ReadexColors.Ink)
                }
            }
            if (nextChapter != null) {
                Button(
                    onClick = { onSwitchChapter(nextChapter) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ReadexColors.Accent,
                        contentColor = ReadexColors.OnAccent,
                    ),
                ) {
                    Text("Next: ${nextChapter.shortNumber}", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(5.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            } else {
                Button(
                    onClick = onFinish,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ReadexColors.Accent,
                        contentColor = ReadexColors.OnAccent,
                    ),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Mark finished", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun <T> SettingChipGroup(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = ReadexColors.Ink)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, title) ->
                val active = value == selected
                FilterChip(
                    selected = active,
                    onClick = { onSelect(value) },
                    label = { Text(title, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = ReadexColors.SurfaceVariant,
                        labelColor = ReadexColors.Ink,
                        selectedContainerColor = ReadexColors.PillActiveBg,
                        selectedLabelColor = ReadexColors.AccentLight,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = active,
                        borderColor = ReadexColors.Border,
                        selectedBorderColor = ReadexColors.PillActiveBorder,
                    ),
                )
            }
        }
    }
}
