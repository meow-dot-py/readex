package dev.nestorida.readex.ui.explore

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nestorida.readex.data.repository.CatalogRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.CatalogFilter
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.CreatorRef
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.TagCombineMode
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.components.ErrorBanner
import dev.nestorida.readex.ui.components.MangaGridCard
import dev.nestorida.readex.ui.components.ReadexSearchBar
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(
    initialQuery: String,
    onInitialQueryConsumed: () -> Unit,
    initialTagId: String = "",
    onInitialTagConsumed: () -> Unit = {},
    preferences: AppPreferences,
    catalogRepository: CatalogRepository,
    onOpenManga: (Manga) -> Unit,
    onOpenAuthor: (CreatorRef) -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var inputQuery by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf(CatalogFilter()) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showSyntaxHelp by rememberSaveable { mutableStateOf(false) }
    var pageOffset by remember { mutableIntStateOf(0) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            inputQuery = initialQuery
            submittedQuery = initialQuery
            pageOffset = 0
            onInitialQueryConsumed()
        }
    }

    LaunchedEffect(initialTagId) {
        if (initialTagId.isNotBlank()) {
            filter = CatalogFilter(includedTagIds = setOf(initialTagId))
            inputQuery = ""
            submittedQuery = ""
            pageOffset = 0
            onInitialTagConsumed()
        }
    }

    var allTags by remember { mutableStateOf<List<MangaTag>>(emptyList()) }
    var tagLoadTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tagLoadTick) {
        if (allTags.isEmpty()) {
            runCatching { catalogRepository.getAllTags() }.onSuccess { allTags = it }
        }
    }
    val tagById = remember(allTags) { allTags.associateBy { it.id } }

    var items by remember { mutableStateOf<List<Manga>>(emptyList()) }
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var matchedCreators by remember { mutableStateOf<List<CreatorRef>>(emptyList()) }
    var hasMore by remember { mutableStateOf(false) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        initialQuery,
        initialTagId,
        submittedQuery,
        filter,
        preferences.enabledLanguages,
        preferences.enabledContentRatings,
        pageOffset,
        retryTick,
    ) {
        // Wait for pending hand-off from Home search or MangaDetail tag tap so we don't fire a wasted default request.
        if (initialQuery.isNotBlank() || initialTagId.isNotBlank()) return@LaunchedEffect
        loading = true
        error = null
        try {
            val result = catalogRepository.searchCatalog(
                rawQuery = submittedQuery,
                uiFilter = filter,
                defaultLanguages = preferences.enabledLanguages,
                defaultContentRatings = preferences.enabledContentRatings,
                offset = pageOffset,
                limit = 20,
            )
            items = if (pageOffset == 0) result.page.items else (items + result.page.items).distinctBy { it.id }
            hasMore = result.page.hasMore
            total = result.page.total
            warnings = result.warnings
            matchedCreators = result.matchedCreators
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not load catalog."
            if (pageOffset > 0 && items.isNotEmpty()) {
                pageOffset = (pageOffset - 20).coerceAtLeast(0)
            }
        } finally {
            loading = false
        }
    }

    fun submitSearch() {
        submittedQuery = inputQuery.trim()
        pageOffset = 0
        keyboard?.hide()
    }

    fun updateFilter(next: CatalogFilter) {
        filter = next
        pageOffset = 0
    }

    fun appendOperatorToken(token: String) {
        val current = inputQuery.trimEnd()
        inputQuery = if (current.isEmpty()) "$token " else "$current $token "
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Explore",
                            style = MaterialTheme.typography.displayLarge,
                            color = ReadexColors.Ink,
                        )
                        Text(
                            text = "Search titles, tags, status, or operators like author:\"Name\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ReadexColors.Muted,
                        )
                    }
                    IconButton(onClick = { showSyntaxHelp = !showSyntaxHelp }) {
                        Icon(
                            imageVector = Icons.Outlined.HelpOutline,
                            contentDescription = "Search syntax help",
                            tint = if (showSyntaxHelp) ReadexColors.AccentSoft else ReadexColors.Muted,
                        )
                    }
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
                    placeholder = "Title, author:\"Name\", tag:isekai, -tag:harem",
                    onSearch = ::submitSearch,
                    primaryButton = true,
                )

                if (showSyntaxHelp) {
                    SearchSyntaxHelpCard(
                        onInsert = ::appendOperatorToken,
                        onClose = { showSyntaxHelp = false },
                    )
                }

                // Filters button + quick sort pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val activeCount = filter.activeFilterCount
                    Surface(
                        onClick = { showFilterSheet = true },
                        shape = RoundedCornerShape(10.dp),
                        color = if (activeCount > 0) ReadexColors.PillActiveBg else ReadexColors.Card,
                        border = BorderStroke(
                            1.dp,
                            if (activeCount > 0) ReadexColors.PillActiveBorder else ReadexColors.Border,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = if (activeCount > 0) ReadexColors.AccentLight else ReadexColors.Ink,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (activeCount > 0) "Filters ($activeCount)" else "Filters",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (activeCount > 0) ReadexColors.AccentLight else ReadexColors.Ink,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    val quickSorts = if (submittedQuery.isNotBlank()) {
                        listOf(
                            CatalogSort.RELEVANCE,
                            CatalogSort.POPULAR,
                            CatalogSort.RECENTLY_UPDATED,
                            CatalogSort.HIGHEST_RATED,
                            CatalogSort.NEWEST_ADDED,
                        )
                    } else {
                        listOf(
                            CatalogSort.POPULAR,
                            CatalogSort.RECENTLY_UPDATED,
                            CatalogSort.HIGHEST_RATED,
                            CatalogSort.NEWEST_ADDED,
                        )
                    }
                    quickSorts.forEach { option ->
                        val selected = filter.sort == option
                        FilterChip(
                            selected = selected,
                            onClick = { updateFilter(filter.copy(sort = option)) },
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

                // Active visual filter chips with 1-tap removal
                if (filter.activeFilterCount > 0) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        filter.includedTagIds.forEach { tagId ->
                            val name = tagById[tagId]?.name ?: "Tag"
                            ActiveChip(
                                label = "+ $name",
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(includedTagIds = filter.includedTagIds - tagId)) },
                            )
                        }
                        if (filter.includedTagIds.size > 1 && filter.includedTagsMode == TagCombineMode.OR) {
                            ActiveChip(
                                label = "Include: OR",
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(includedTagsMode = TagCombineMode.AND)) },
                            )
                        }
                        filter.excludedTagIds.forEach { tagId ->
                            val name = tagById[tagId]?.name ?: "Tag"
                            ActiveChip(
                                label = "− $name",
                                isExclude = true,
                                onRemove = { updateFilter(filter.copy(excludedTagIds = filter.excludedTagIds - tagId)) },
                            )
                        }
                        if (filter.excludedTagIds.size > 1 && filter.excludedTagsMode == TagCombineMode.AND) {
                            ActiveChip(
                                label = "Exclude: AND",
                                isExclude = true,
                                onRemove = { updateFilter(filter.copy(excludedTagsMode = TagCombineMode.OR)) },
                            )
                        }
                        filter.statuses.forEach { st ->
                            ActiveChip(
                                label = st.label,
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(statuses = filter.statuses - st)) },
                            )
                        }
                        filter.demographics.forEach { demo ->
                            ActiveChip(
                                label = demo.label,
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(demographics = filter.demographics - demo)) },
                            )
                        }
                        filter.originalLanguages.forEach { orig ->
                            ActiveChip(
                                label = orig.shortLabel,
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(originalLanguages = filter.originalLanguages - orig)) },
                            )
                        }
                        filter.translatedLanguages.forEach { lang ->
                            ActiveChip(
                                label = "TL: ${lang.shortLabel}",
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(translatedLanguages = filter.translatedLanguages - lang)) },
                            )
                        }
                        filter.contentRatings.forEach { rating ->
                            ActiveChip(
                                label = rating.label,
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(contentRatings = filter.contentRatings - rating)) },
                            )
                        }
                        filter.year?.let { yr ->
                            ActiveChip(
                                label = "Year $yr",
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(year = null)) },
                            )
                        }
                        if (filter.hasAvailableChapters) {
                            ActiveChip(
                                label = "Has chapters",
                                isExclude = false,
                                onRemove = { updateFilter(filter.copy(hasAvailableChapters = false)) },
                            )
                        }
                        TextButton(
                            onClick = { updateFilter(CatalogFilter()) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Clear all", color = ReadexColors.AccentSoft, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                // Matched creators from `author:` / `artist:` / `creator:` operators
                if (matchedCreators.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        matchedCreators.forEach { creator ->
                            Surface(
                                onClick = { onOpenAuthor(creator) },
                                shape = RoundedCornerShape(9.dp),
                                color = ReadexColors.PillActiveBg,
                                border = BorderStroke(1.dp, ReadexColors.PillActiveBorder),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = ReadexColors.AccentLight,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "Profile: ${creator.name}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ReadexColors.AccentLight,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                if (warnings.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ReadexColors.WarnBg,
                        border = BorderStroke(1.dp, ReadexColors.WarnText.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = ReadexColors.WarnText,
                                modifier = Modifier.size(17.dp),
                            )
                            Text(
                                text = warnings.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = ReadexColors.WarnText,
                            )
                        }
                    }
                }

                if (submittedQuery.isNotBlank() || filter.hasNonDefaultFilters) {
                    Text(
                        text = if (loading) "Searching..." else "$total result${if (total == 1) "" else "s"}",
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

                error?.let { msg ->
                    ErrorBanner(message = msg, onRetry = { retryTick++ })
                }
            }
        }

        if (!loading && error == null && items.isEmpty()) {
            item(span = { GridItemSpan(2) }, key = "empty") {
                EmptyStateBox("No manga matched these filters. Try adjusting tags, status, or search operators.")
            }
        }

        items(items, key = { it.id }) { manga ->
            MangaGridCard(
                manga = manga,
                subtitle = listOfNotNull(
                    manga.author.takeIf { it.isNotBlank() },
                    manga.publicationStatus.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() },
                ).joinToString(" · ").ifBlank { manga.year?.toString().orEmpty() },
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

    if (showFilterSheet) {
        LaunchedEffect(Unit) {
            if (allTags.isEmpty()) tagLoadTick++
        }
        AdvancedFilterSheet(
            currentFilter = filter,
            allTags = allTags,
            onApply = ::updateFilter,
            onDismiss = { showFilterSheet = false },
        )
    }
}

@Composable
private fun ActiveChip(
    label: String,
    isExclude: Boolean,
    onRemove: () -> Unit,
) {
    val container = if (isExclude) ReadexColors.Danger.copy(alpha = 0.16f) else ReadexColors.PillActiveBg
    val content = if (isExclude) ReadexColors.Danger else ReadexColors.AccentLight
    val borderColor = if (isExclude) ReadexColors.Danger.copy(alpha = 0.55f) else ReadexColors.PillActiveBorder
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        trailingIcon = {
            Icon(Icons.Rounded.Close, contentDescription = "Remove $label", tint = content, modifier = Modifier.size(14.dp))
        },
        colors = InputChipDefaults.inputChipColors(
            selectedContainerColor = container,
            selectedLabelColor = content,
        ),
        border = InputChipDefaults.inputChipBorder(
            enabled = true,
            selected = true,
            selectedBorderColor = borderColor,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchSyntaxHelpCard(
    onInsert: (String) -> Unit,
    onClose: () -> Unit,
) {
    EditorialCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Search bar operators", style = MaterialTheme.typography.titleSmall, color = ReadexColors.Ink, fontWeight = FontWeight.Bold)
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close help", tint = ReadexColors.Muted, modifier = Modifier.size(16.dp))
            }
        }
        Text(
            text = "Combine operators with title text. Tap any example to insert it:",
            style = MaterialTheme.typography.bodySmall,
            color = ReadexColors.Muted,
        )
        Spacer(Modifier.size(8.dp))
        val examples = listOf(
            "author:\"Kentaro Miura\"",
            "artist:\"Yusuke Murata\"",
            "tag:isekai",
            "-tag:harem",
            "mode:or",
            "status:completed",
            "demo:seinen",
            "orig:ja",
            "year:2024",
            "sort:rating",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            examples.forEach { sample ->
                Surface(
                    onClick = { onInsert(sample) },
                    shape = RoundedCornerShape(8.dp),
                    color = ReadexColors.SurfaceVariant,
                    border = BorderStroke(1.dp, ReadexColors.Border),
                ) {
                    Text(
                        text = sample,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = ReadexColors.AccentSoft,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
