package dev.nestorida.readex.ui.author

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nestorida.readex.data.repository.CatalogRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.AuthorProfile
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.CreatorRef
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.components.ErrorBanner
import dev.nestorida.readex.ui.components.MangaGridCard
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuthorProfileScreen(
    creator: CreatorRef,
    preferences: AppPreferences,
    catalogRepository: CatalogRepository,
    onBack: () -> Unit,
    onOpenManga: (Manga) -> Unit,
) {
    val context = LocalContext.current

    var profile by remember(creator.id) { mutableStateOf<AuthorProfile?>(null) }
    var profileError by remember(creator.id) { mutableStateOf<String?>(null) }
    var bioExpanded by rememberSaveable(creator.id) { mutableStateOf(false) }

    var sortName by rememberSaveable(creator.id) { mutableStateOf(CatalogSort.POPULAR.name) }
    var filterByMyLanguages by rememberSaveable(creator.id) { mutableStateOf(true) }
    var offset by rememberSaveable(creator.id) { mutableIntStateOf(0) }
    var retryTick by remember { mutableIntStateOf(0) }

    val sort = remember(sortName) {
        CatalogSort.entries.firstOrNull { it.name == sortName } ?: CatalogSort.POPULAR
    }

    var works by remember(creator.id) { mutableStateOf<List<Manga>>(emptyList()) }
    var totalWorks by remember(creator.id) { mutableIntStateOf(0) }
    var hasMore by remember(creator.id) { mutableStateOf(false) }
    var loadingWorks by remember(creator.id) { mutableStateOf(true) }
    var worksError by remember(creator.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(creator.id, retryTick) {
        profileError = null
        try {
            profile = catalogRepository.getAuthorProfile(creator.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            profileError = e.localizedMessage ?: "Could not load creator profile."
        }
    }

    LaunchedEffect(
        creator.id,
        sort,
        filterByMyLanguages,
        preferences.enabledLanguages,
        preferences.enabledContentRatings,
        offset,
        retryTick,
    ) {
        loadingWorks = true
        worksError = null
        try {
            val page = catalogRepository.getAuthorWorks(
                authorId = creator.id,
                sort = sort,
                languages = preferences.enabledLanguages,
                applyLanguageFilter = filterByMyLanguages,
                contentRatings = preferences.enabledContentRatings,
                offset = offset,
                limit = 20,
            )
            works = if (offset == 0) page.items else (works + page.items).distinctBy { it.id }
            totalWorks = page.total
            hasMore = page.hasMore
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            worksError = e.localizedMessage ?: "Could not load works for this creator."
            if (offset > 0 && works.isNotEmpty()) {
                offset = (offset - 20).coerceAtLeast(0)
            }
        } finally {
            loadingWorks = false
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
                text = profile?.name ?: creator.name,
                style = MaterialTheme.typography.titleMedium,
                color = ReadexColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(color = ReadexColors.Border)

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(2) }, key = "profile-card") {
                EditorialCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ReadexColors.PillActiveBg,
                            border = BorderStroke(1.dp, ReadexColors.PillActiveBorder),
                            modifier = Modifier.size(46.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = ReadexColors.AccentLight,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = profile?.name ?: creator.name,
                                style = MaterialTheme.typography.headlineMedium,
                                color = ReadexColors.Ink,
                            )
                            Text(
                                text = if (loadingWorks && works.isEmpty()) "Loading bibliography..." else "$totalWorks title${if (totalWorks == 1) "" else "s"} on MangaDex",
                                style = MaterialTheme.typography.bodySmall,
                                color = ReadexColors.Muted,
                            )
                        }
                    }

                    profileError?.let { err ->
                        Spacer(Modifier.size(10.dp))
                        ErrorBanner(message = err, onRetry = { retryTick++ })
                    }

                    val bio = profile?.biography.orEmpty()
                    if (bio.isNotBlank()) {
                        Spacer(Modifier.size(12.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { bioExpanded = !bioExpanded },
                        ) {
                            Text(
                                text = bio,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ReadexColors.Muted,
                                maxLines = if (bioExpanded) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (bio.length > 160) {
                                Text(
                                    text = if (bioExpanded) "Show less" else "Read full bio",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ReadexColors.AccentSoft,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    } else if (profile != null) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "No biography listed on MangaDex.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ReadexColors.Muted,
                        )
                    }

                    val links = profile?.links.orEmpty()
                    if (links.isNotEmpty()) {
                        Spacer(Modifier.size(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            links.forEach { link ->
                                Surface(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                                        }.onFailure {
                                            Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(9.dp),
                                    color = ReadexColors.SurfaceVariant,
                                    border = BorderStroke(1.dp, ReadexColors.Border),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = link.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ReadexColors.AccentSoft,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = ReadexColors.AccentSoft,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(span = { GridItemSpan(2) }, key = "works-controls") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Works",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ReadexColors.Ink,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            CatalogSort.POPULAR,
                            CatalogSort.RECENTLY_UPDATED,
                            CatalogSort.YEAR_DESC,
                            CatalogSort.TITLE_ASC,
                        ).forEach { option ->
                            val selected = sort == option
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    sortName = option.name
                                    offset = 0
                                },
                                label = { Text(option.label) },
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
                        FilterChip(
                            selected = !filterByMyLanguages,
                            onClick = {
                                filterByMyLanguages = !filterByMyLanguages
                                offset = 0
                            },
                            label = { Text(if (filterByMyLanguages) "My languages" else "All languages") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ReadexColors.SurfaceVariant,
                                labelColor = ReadexColors.Ink,
                                selectedContainerColor = ReadexColors.PillActiveBg,
                                selectedLabelColor = ReadexColors.AccentLight,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = !filterByMyLanguages,
                                borderColor = ReadexColors.Border,
                                selectedBorderColor = ReadexColors.PillActiveBorder,
                            ),
                        )
                    }

                    if (loadingWorks) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = ReadexColors.Accent,
                            trackColor = ReadexColors.Border,
                        )
                    }

                    worksError?.let { msg ->
                        ErrorBanner(message = msg, onRetry = { retryTick++ })
                    }
                }
            }

            if (!loadingWorks && worksError == null && works.isEmpty()) {
                item(span = { GridItemSpan(2) }, key = "works-empty") {
                    EmptyStateBox(
                        if (filterByMyLanguages) {
                            "No works found in your enabled languages. Tap \"My languages\" above to include all languages."
                        } else {
                            "No eligible works found for this creator."
                        },
                    )
                }
            }

            items(works, key = { it.id }) { manga ->
                MangaGridCard(
                    manga = manga,
                    subtitle = listOfNotNull(
                        manga.year?.toString(),
                        manga.publicationStatus.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() },
                    ).joinToString(" · "),
                    onClick = { onOpenManga(manga) },
                )
            }

            if (hasMore && !loadingWorks) {
                item(span = { GridItemSpan(2) }, key = "works-more") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OutlinedButton(
                            onClick = { offset += 20 },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ReadexColors.Border),
                        ) {
                            Spacer(Modifier.width(4.dp))
                            Text("Load more", color = ReadexColors.AccentSoft, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
