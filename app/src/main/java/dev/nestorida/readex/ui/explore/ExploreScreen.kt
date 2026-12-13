package dev.nestorida.readex.ui.explore

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nestorida.readex.data.repository.CatalogRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.components.ErrorBanner
import dev.nestorida.readex.ui.components.MangaGridCard
import dev.nestorida.readex.ui.components.ReadexSearchBar
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException

@Composable
fun ExploreScreen(
    initialQuery: String,
    onInitialQueryConsumed: () -> Unit,
    preferences: AppPreferences,
    catalogRepository: CatalogRepository,
    onOpenManga: (Manga) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var inputQuery by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(CatalogSort.POPULAR.name) }
    var selectedGenreId by rememberSaveable { mutableStateOf("") }
    var selectedLanguageCode by rememberSaveable { mutableStateOf("") }
    var pageOffset by rememberSaveable { mutableIntStateOf(0) }
    var retryTick by remember { mutableIntStateOf(0) }

    val sort = remember(sortName) {
        CatalogSort.entries.firstOrNull { it.name == sortName } ?: CatalogSort.POPULAR
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            inputQuery = initialQuery
            submittedQuery = initialQuery
            pageOffset = 0
            onInitialQueryConsumed()
        }
    }

    var genres by remember { mutableStateOf<List<MangaTag>>(emptyList()) }
    LaunchedEffect(Unit) {
        runCatching { catalogRepository.getGenres() }.onSuccess { genres = it }
    }

    var items by remember { mutableStateOf<List<Manga>>(emptyList()) }
    var hasMore by remember { mutableStateOf(false) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    val activeLanguages = remember(selectedLanguageCode, preferences.enabledLanguages) {
        ReadingLanguage.fromApi(selectedLanguageCode)?.let { listOf(it) }
            ?: preferences.enabledLanguages.toList()
    }

    LaunchedEffect(
        submittedQuery,
        sort,
        selectedGenreId,
        activeLanguages,
        preferences.enabledContentRatings,
        pageOffset,
        retryTick,
    ) {
        loading = true
        error = null
        try {
            val result = catalogRepository.browse(
                query = submittedQuery,
                sort = sort,
                offset = pageOffset,
                limit = 20,
                languages = activeLanguages,
                contentRatings = preferences.enabledContentRatings,
                genreTagId = selectedGenreId.ifBlank { null },
            )
            items = if (pageOffset == 0) result.items else (items + result.items).distinctBy { it.id }
            hasMore = result.hasMore
            total = result.total
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not load catalog."
        } finally {
            loading = false
        }
    }

    fun submitSearch() {
        submittedQuery = inputQuery.trim()
        pageOffset = 0
        keyboard?.hide()
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(2) }, key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Explore",
                        style = MaterialTheme.typography.displayLarge,
                        color = ReadexColors.Ink,
                    )
                    Text(
                        text = "Search MangaDex and discover manga beyond your library.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ReadexColors.Muted,
                    )
                }

                ReadexSearchBar(
                    value = inputQuery,
                    onValueChange = {
                        inputQuery = it
                        if (it.isBlank() && submittedQuery.isNotBlank()) {
                            submittedQuery = ""
                            pageOffset = 0
                        }
                    },
                    placeholder = "Title or alternate title",
                    onSearch = ::submitSearch,
                    primaryButton = true,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DropdownPicker(
                        label = "Genre",
                        currentLabel = genres.firstOrNull { it.id == selectedGenreId }?.name ?: "All",
                        options = listOf("" to "All genres") + genres.map { it.id to it.name },
                        onSelect = {
                            selectedGenreId = it
                            pageOffset = 0
                        },
                        modifier = Modifier.weight(1f),
                    )
                    DropdownPicker(
                        label = "Language",
                        currentLabel = ReadingLanguage.fromApi(selectedLanguageCode)?.label ?: "All",
                        options = listOf("" to "All enabled") + ReadingLanguage.entries.map { it.apiCode to it.label },
                        onSelect = {
                            selectedLanguageCode = it
                            pageOffset = 0
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CatalogSort.entries.forEach { option ->
                        val selected = sort == option && submittedQuery.isBlank()
                        FilterChip(
                            selected = selected,
                            onClick = {
                                sortName = option.name
                                inputQuery = ""
                                submittedQuery = ""
                                pageOffset = 0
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
                }

                if (submittedQuery.isNotBlank() || selectedGenreId.isNotBlank()) {
                    Text(
                        text = if (loading && items.isEmpty()) "Searching..." else "$total result${if (total == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ReadexColors.Muted,
                    )
                }

                if (loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = ReadexColors.Accent,
                        trackColor = ReadexColors.Border,
                    )
                }
            }
        }

        error?.let { msg ->
            item(span = { GridItemSpan(2) }, key = "error") {
                ErrorBanner(message = msg, onRetry = { retryTick++ })
            }
        }

        if (!loading && error == null && items.isEmpty()) {
            item(span = { GridItemSpan(2) }, key = "empty") {
                EmptyStateBox("No manga match these filters.")
            }
        }

        items(items, key = { it.id }) { manga ->
            val meta = listOfNotNull(
                manga.year?.toString(),
                manga.publicationStatus.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() },
            ).joinToString(" · ")
            MangaGridCard(
                manga = manga,
                subtitle = meta.ifBlank { null },
                onClick = { onOpenManga(manga) },
            )
        }

        if (hasMore && !loading) {
            item(span = { GridItemSpan(2) }, key = "load-more") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    OutlinedButton(
                        onClick = { pageOffset += 20 },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ReadexColors.Border),
                    ) {
                        Text("Load more", color = ReadexColors.AccentSoft, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DropdownPicker(
    label: String,
    currentLabel: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = ReadexColors.Ink,
        )
        Box {
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = ReadexColors.Card,
                border = BorderStroke(1.dp, ReadexColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ReadexColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = ReadexColors.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 340.dp),
            ) {
                options.forEach { (id, title) ->
                    DropdownMenuItem(
                        text = { Text(title) },
                        onClick = {
                            onSelect(id)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}
