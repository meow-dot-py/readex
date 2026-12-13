package dev.nestorida.readex.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nestorida.readex.data.repository.CatalogRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.LibrarySnapshot
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.ReadingProgress
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.ErrorBanner
import dev.nestorida.readex.ui.components.MangaCoverImage
import dev.nestorida.readex.ui.components.MangaGridCard
import dev.nestorida.readex.ui.components.ReadexSearchBar
import dev.nestorida.readex.ui.components.SectionHeader
import dev.nestorida.readex.ui.theme.InstrumentSerif
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

@Composable
fun HomeScreen(
    preferences: AppPreferences,
    latestProgress: ReadingProgress?,
    library: LibrarySnapshot,
    downloadedBytes: Long,
    downloadedCount: Int,
    catalogRepository: CatalogRepository,
    onSearchCatalog: (String) -> Unit,
    onResumeChapter: (ReadingProgress) -> Unit,
    onOpenManga: (Manga) -> Unit,
    onOpenMangaId: (String) -> Unit,
    onNavigateExplore: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateDownloads: () -> Unit,
) {
    var searchText by remember { mutableStateOf("") }
    var retryTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var popular by remember { mutableStateOf<List<Manga>>(emptyList()) }
    var recent by remember { mutableStateOf<List<Manga>>(emptyList()) }

    LaunchedEffect(preferences.enabledLanguages, preferences.enabledContentRatings, retryTick) {
        loading = true
        error = null
        try {
            coroutineScope {
                val popJob = async {
                    catalogRepository.browse(
                        query = "",
                        sort = CatalogSort.POPULAR,
                        offset = 0,
                        limit = 12,
                        languages = preferences.enabledLanguages,
                        contentRatings = preferences.enabledContentRatings,
                    ).items
                }
                val recJob = async {
                    catalogRepository.browse(
                        query = "",
                        sort = CatalogSort.RECENTLY_UPDATED,
                        offset = 0,
                        limit = 12,
                        languages = preferences.enabledLanguages,
                        contentRatings = preferences.enabledContentRatings,
                    ).items
                }
                popular = popJob.await()
                recent = recJob.await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not load MangaDex catalog."
        } finally {
            loading = false
        }
    }

    val libraryIds = remember(library.entries) { library.entries.map { it.manga.id }.toSet() }
    val beyondLibrary = remember(popular, libraryIds) {
        popular.filterNot { it.id in libraryIds }.take(6)
    }
    val recentlyUpdated = remember(recent) { recent.take(6) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "intro") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Home",
                    style = MaterialTheme.typography.displayLarge,
                    color = ReadexColors.Ink,
                )
                Text(
                    text = "Pick up where you left off or find something new.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReadexColors.Muted,
                )
                Spacer(Modifier.height(12.dp))
                ReadexSearchBar(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = "Search the manga catalog",
                    onSearch = {
                        val trimmed = searchText.trim()
                        if (trimmed.isNotEmpty()) {
                            onSearchCatalog(trimmed)
                            searchText = ""
                        } else {
                            onNavigateExplore()
                        }
                    },
                )
            }
        }

        if (latestProgress != null) {
            item(key = "hero") {
                ContinueReadingHero(
                    progress = latestProgress,
                    onContinue = { onResumeChapter(latestProgress) },
                    onChapters = { onOpenMangaId(latestProgress.mangaId) },
                )
            }
        }

        if (library.entries.isNotEmpty()) {
            item(key = "library-preview") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = "In your library",
                        actionLabel = "View library",
                        onAction = onNavigateLibrary,
                    )
                    val shelf = library.entries.take(4)
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        shelf.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowItems.forEach { entry ->
                                    MangaGridCard(
                                        manga = entry.manga,
                                        status = entry.status,
                                        onClick = { onOpenManga(entry.manga) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        item(key = "downloads-summary") {
            val usedMb = downloadedBytes / (1024.0 * 1024.0)
            val quotaMb = preferences.storageQuotaMb.coerceAtLeast(1)
            val ratio = (usedMb / quotaMb).toFloat().coerceIn(0f, 1f)
            EditorialCard(onClick = onNavigateDownloads) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ReadexColors.Ink,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = ReadexColors.AccentSoft,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ReadexColors.CoverPlaceholder),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .height(7.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(ReadexColors.Accent),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${"%.1f".format(usedMb)} MB used out of $quotaMb MB · $downloadedCount chapter${if (downloadedCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Manage chapters",
                        style = MaterialTheme.typography.labelLarge,
                        color = ReadexColors.AccentSoft,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = ReadexColors.AccentSoft,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (loading && popular.isEmpty()) {
            item(key = "loading") {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ReadexColors.Accent,
                    trackColor = ReadexColors.Border,
                )
            }
        }

        error?.let { msg ->
            item(key = "error") {
                ErrorBanner(message = msg, onRetry = { retryTick++ })
            }
        }

        if (beyondLibrary.isNotEmpty()) {
            item(key = "beyond") {
                ShelfSection(
                    title = "Beyond your library",
                    actionLabel = "Explore",
                    onAction = onNavigateExplore,
                    items = beyondLibrary,
                    onOpenManga = onOpenManga,
                )
            }
        }

        if (recentlyUpdated.isNotEmpty()) {
            item(key = "recent") {
                ShelfSection(
                    title = "Recently updated",
                    items = recentlyUpdated,
                    onOpenManga = onOpenManga,
                )
            }
        }

        item(key = "footer") {
            Text(
                text = "Catalog, chapters & cover art provided by MangaDex.",
                style = MaterialTheme.typography.bodySmall,
                color = ReadexColors.Muted.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun ContinueReadingHero(
    progress: ReadingProgress,
    onContinue: () -> Unit,
    onChapters: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(ReadexColors.HeroStart, ReadexColors.HeroEnd),
                ),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(ReadexColors.HeroGlow.copy(alpha = 0.65f), Color.Transparent),
                    radius = 540f,
                ),
            )
            .border(1.dp, ReadexColors.HeroBorder, shape)
            .padding(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        tint = ReadexColors.Eyebrow,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (progress.finished) "LAST READ" else "CONTINUE READING",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.4.sp,
                        color = ReadexColors.Eyebrow,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = progress.mangaTitle,
                    fontFamily = InstrumentSerif,
                    fontSize = 31.sp,
                    lineHeight = 32.sp,
                    color = Color(0xFFFFF2E8),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${progress.chapterLabel} · ${ReadingLanguage.labelFor(progress.languageCode)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFDED2D3),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ReadexColors.ProgressTrack),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.progressFraction)
                            .height(4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(ReadexColors.Accent),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        progress.finished -> "Chapter finished"
                        progress.pageCount > 0 -> "Page ${progress.pageIndex + 1} of ${progress.pageCount}"
                        else -> "Page ${progress.pageIndex + 1}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFDED2D3),
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onContinue,
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ReadexColors.Accent,
                            contentColor = ReadexColors.OnAccent,
                        ),
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (progress.finished) "Read again" else "Continue",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                    OutlinedButton(
                        onClick = onChapters,
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ReadexColors.HeroBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Text("Chapters", color = ReadexColors.Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }

            MangaCoverImage(
                url = progress.coverUrl,
                title = progress.mangaTitle,
                cornerRadius = 7.dp,
                borderColor = ReadexColors.HeroCoverBorder,
                modifier = Modifier
                    .width(98.dp)
                    .aspectRatio(0.69f)
                    .rotate(6f)
                    .shadow(12.dp, RoundedCornerShape(7.dp)),
            )
        }
    }
}

@Composable
private fun ShelfSection(
    title: String,
    items: List<Manga>,
    onOpenManga: (Manga) -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = title, actionLabel = actionLabel, onAction = onAction)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowItems.forEach { manga ->
                        MangaGridCard(
                            manga = manga,
                            subtitle = manga.year?.toString(),
                            onClick = { onOpenManga(manga) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
