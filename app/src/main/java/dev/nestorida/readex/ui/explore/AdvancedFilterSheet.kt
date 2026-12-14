package dev.nestorida.readex.ui.explore

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nestorida.readex.domain.model.CatalogFilter
import dev.nestorida.readex.domain.model.CatalogSort
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.MangaTag
import dev.nestorida.readex.domain.model.OriginalLanguage
import dev.nestorida.readex.domain.model.PublicationDemographic
import dev.nestorida.readex.domain.model.PublicationStatus
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.domain.model.TagCombineMode
import dev.nestorida.readex.ui.theme.ReadexColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedFilterSheet(
    currentFilter: CatalogFilter,
    allTags: List<MangaTag>,
    onApply: (CatalogFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(currentFilter) { mutableStateOf(currentFilter) }
    var yearInput by remember(currentFilter) { mutableStateOf(currentFilter.year?.toString().orEmpty()) }
    var tagSearch by remember { mutableStateOf("") }

    val groupedTags = remember(allTags, tagSearch) {
        val needle = tagSearch.trim()
        val filtered = if (needle.isBlank()) {
            allTags
        } else {
            allTags.filter { it.name.contains(needle, ignoreCase = true) }
        }
        val order = listOf("genre" to "Genres", "theme" to "Themes", "format" to "Format", "content" to "Content")
        order.mapNotNull { (key, label) ->
            val list = filtered.filter { it.group.equals(key, ignoreCase = true) }
            if (list.isEmpty()) null else label to list
        }
    }

    // Bottom-anchored Dialog avoids Material3 ModalBottomSheet nested-scroll drag stealing upward scrolls.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .fillMaxHeight(0.92f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = ReadexColors.Card,
                contentColor = ReadexColors.Ink,
                border = BorderStroke(1.dp, ReadexColors.Border),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Advanced filters", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                    Text(
                        text = if (draft.activeFilterCount == 0) "No active filters" else "${draft.activeFilterCount} filter(s) selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = ReadexColors.Muted,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = ReadexColors.Muted)
                }
            }
            HorizontalDivider(color = ReadexColors.Border)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Sort
                FilterSectionTitle("Sort by")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CatalogSort.entries.forEach { option ->
                        SimpleToggleChip(
                            label = option.label,
                            selected = draft.sort == option,
                            onClick = { draft = draft.copy(sort = option) },
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Publication Status
                FilterSectionTitle("Publication status")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PublicationStatus.entries.forEach { status ->
                        val selected = status in draft.statuses
                        SimpleToggleChip(
                            label = status.label,
                            selected = selected,
                            onClick = {
                                val next = if (selected) draft.statuses - status else draft.statuses + status
                                draft = draft.copy(statuses = next)
                            },
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Demographic
                FilterSectionTitle("Demographic")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PublicationDemographic.entries.forEach { demo ->
                        val selected = demo in draft.demographics
                        SimpleToggleChip(
                            label = demo.label,
                            selected = selected,
                            onClick = {
                                val next = if (selected) draft.demographics - demo else draft.demographics + demo
                                draft = draft.copy(demographics = next)
                            },
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Original Language
                FilterSectionTitle("Original language")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OriginalLanguage.entries.forEach { lang ->
                        val selected = lang in draft.originalLanguages
                        SimpleToggleChip(
                            label = lang.label,
                            selected = selected,
                            onClick = {
                                val next = if (selected) draft.originalLanguages - lang else draft.originalLanguages + lang
                                draft = draft.copy(originalLanguages = next)
                            },
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Translated Language
                FilterSectionTitle("Translated language (empty = Rules default)")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReadingLanguage.entries.forEach { lang ->
                        val selected = lang in draft.translatedLanguages
                        SimpleToggleChip(
                            label = lang.label,
                            selected = selected,
                            onClick = {
                                val next = if (selected) draft.translatedLanguages - lang else draft.translatedLanguages + lang
                                draft = draft.copy(translatedLanguages = next)
                            },
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Content Rating
                FilterSectionTitle("Content rating (empty = Rules default)")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ContentRating.entries.forEach { rating ->
                        val selected = rating in draft.contentRatings
                        SimpleToggleChip(
                            label = rating.label,
                            selected = selected,
                            onClick = {
                                val next = if (selected) draft.contentRatings - rating else draft.contentRatings + rating
                                draft = draft.copy(contentRatings = next)
                            },
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Release Year + Has available chapters
                val yearIsIncomplete = yearInput.isNotEmpty() && yearInput.length < 4
                val yearOutOfRange = yearInput.length == 4 && draft.year == null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = yearInput,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit).take(4)
                            yearInput = digits
                            draft = draft.copy(
                                year = if (digits.length == 4) {
                                    digits.toIntOrNull()?.takeIf { it in 1900..2100 }
                                } else {
                                    null
                                },
                            )
                        },
                        label = { Text("Release year") },
                        placeholder = { Text("e.g. 2024") },
                        isError = yearOutOfRange,
                        supportingText = when {
                            yearOutOfRange -> {
                                { Text("Enter a year between 1900 and 2100", color = ReadexColors.Danger) }
                            }
                            yearIsIncomplete -> {
                                { Text("Enter 4 digits (e.g. 2024)", color = ReadexColors.Muted) }
                            }
                            else -> null
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        trailingIcon = {
                            if (yearInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    yearInput = ""
                                    draft = draft.copy(year = null)
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear year", tint = ReadexColors.Muted)
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ReadexColors.Elevated,
                            unfocusedContainerColor = ReadexColors.Elevated,
                            focusedBorderColor = ReadexColors.AccentSoft,
                            unfocusedBorderColor = ReadexColors.Border,
                            errorBorderColor = ReadexColors.Danger,
                            focusedTextColor = ReadexColors.Ink,
                            unfocusedTextColor = ReadexColors.Ink,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    )
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text("Has chapters", style = MaterialTheme.typography.labelLarge, color = ReadexColors.Ink)
                        Switch(
                            checked = draft.hasAvailableChapters,
                            onCheckedChange = { draft = draft.copy(hasAvailableChapters = it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ReadexColors.OnAccent,
                                checkedTrackColor = ReadexColors.Accent,
                                uncheckedThumbColor = ReadexColors.Muted,
                                uncheckedTrackColor = ReadexColors.SurfaceVariant,
                            ),
                        )
                    }
                }

                HorizontalDivider(color = ReadexColors.Border)

                // Tags section with AND/OR modes and tri-state chips
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterSectionTitle("Tags (${draft.includedTagIds.size} included · ${draft.excludedTagIds.size} excluded)")
                    Text(
                        text = "Tap once to include (+), tap again to exclude (-), third tap to clear.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ReadexColors.Muted,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ModeSelector(
                            label = "Include mode",
                            selected = draft.includedTagsMode,
                            onSelect = { draft = draft.copy(includedTagsMode = it) },
                            modifier = Modifier.weight(1f),
                        )
                        ModeSelector(
                            label = "Exclude mode",
                            selected = draft.excludedTagsMode,
                            onSelect = { draft = draft.copy(excludedTagsMode = it) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    OutlinedTextField(
                        value = tagSearch,
                        onValueChange = { tagSearch = it },
                        placeholder = { Text("Filter tags by name...") },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = ReadexColors.Muted, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (tagSearch.isNotEmpty()) {
                                IconButton(onClick = { tagSearch = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = ReadexColors.Muted)
                                }
                            }
                        },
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

                    if (groupedTags.isEmpty()) {
                        Text(
                            text = if (allTags.isEmpty()) "Loading MangaDex tags..." else "No tags match \"$tagSearch\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = ReadexColors.Muted,
                        )
                    } else {
                        groupedTags.forEach { (groupLabel, groupTags) ->
                            Text(
                                text = groupLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = ReadexColors.AccentSoft,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                groupTags.forEach { tag ->
                                    val state = when {
                                        tag.id in draft.includedTagIds -> TriTagState.INCLUDE
                                        tag.id in draft.excludedTagIds -> TriTagState.EXCLUDE
                                        else -> TriTagState.NEUTRAL
                                    }
                                    TriStateTagChip(
                                        name = tag.name,
                                        state = state,
                                        onClick = {
                                            draft = when (state) {
                                                TriTagState.NEUTRAL -> draft.copy(
                                                    includedTagIds = draft.includedTagIds + tag.id,
                                                    excludedTagIds = draft.excludedTagIds - tag.id,
                                                )
                                                TriTagState.INCLUDE -> draft.copy(
                                                    includedTagIds = draft.includedTagIds - tag.id,
                                                    excludedTagIds = draft.excludedTagIds + tag.id,
                                                )
                                                TriTagState.EXCLUDE -> draft.copy(
                                                    includedTagIds = draft.includedTagIds - tag.id,
                                                    excludedTagIds = draft.excludedTagIds - tag.id,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = ReadexColors.Border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        draft = CatalogFilter()
                        yearInput = ""
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ReadexColors.Border),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Reset all", color = ReadexColors.Ink, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = {
                        onApply(draft)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ReadexColors.Accent,
                        contentColor = ReadexColors.OnAccent,
                    ),
                    modifier = Modifier.weight(1.4f),
                ) {
                    Text("Apply filters", fontWeight = FontWeight.Bold)
                }
            }
        }
            }
        }
    }
}

private enum class TriTagState { NEUTRAL, INCLUDE, EXCLUDE }

@Composable
private fun FilterSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = ReadexColors.Ink,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun SimpleToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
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

@Composable
private fun ModeSelector(
    label: String,
    selected: TagCombineMode,
    onSelect: (TagCombineMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = ReadexColors.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TagCombineMode.entries.forEach { mode ->
                SimpleToggleChip(
                    label = mode.label,
                    selected = selected == mode,
                    onClick = { onSelect(mode) },
                )
            }
        }
    }
}

@Composable
private fun TriStateTagChip(
    name: String,
    state: TriTagState,
    onClick: () -> Unit,
) {
    val container = when (state) {
        TriTagState.NEUTRAL -> ReadexColors.SurfaceVariant
        TriTagState.INCLUDE -> ReadexColors.PillActiveBg
        TriTagState.EXCLUDE -> ReadexColors.Danger.copy(alpha = 0.16f)
    }
    val borderColor = when (state) {
        TriTagState.NEUTRAL -> ReadexColors.Border
        TriTagState.INCLUDE -> ReadexColors.PillActiveBorder
        TriTagState.EXCLUDE -> ReadexColors.Danger.copy(alpha = 0.65f)
    }
    val contentColor = when (state) {
        TriTagState.NEUTRAL -> ReadexColors.Ink
        TriTagState.INCLUDE -> ReadexColors.AccentLight
        TriTagState.EXCLUDE -> ReadexColors.Danger
    }

    FilterChip(
        selected = state != TriTagState.NEUTRAL,
        onClick = onClick,
        leadingIcon = when (state) {
            TriTagState.NEUTRAL -> null
            TriTagState.INCLUDE -> {
                { Icon(Icons.Rounded.Add, contentDescription = null, tint = contentColor, modifier = Modifier.size(15.dp)) }
            }
            TriTagState.EXCLUDE -> {
                { Icon(Icons.Rounded.Remove, contentDescription = null, tint = contentColor, modifier = Modifier.size(15.dp)) }
            }
        },
        label = { Text(name, fontWeight = if (state == TriTagState.NEUTRAL) FontWeight.Normal else FontWeight.SemiBold) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = container,
            labelColor = contentColor,
            selectedContainerColor = container,
            selectedLabelColor = contentColor,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = state != TriTagState.NEUTRAL,
            borderColor = borderColor,
            selectedBorderColor = borderColor,
        ),
    )
}
