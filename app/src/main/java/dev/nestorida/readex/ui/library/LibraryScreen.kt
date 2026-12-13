package dev.nestorida.readex.ui.library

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nestorida.readex.data.repository.AccountRepository
import dev.nestorida.readex.domain.model.CustomList
import dev.nestorida.readex.domain.model.LibrarySnapshot
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingStatus
import dev.nestorida.readex.domain.model.UserIdentity
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.components.MangaCoverImage
import dev.nestorida.readex.ui.components.MangaGridCard
import dev.nestorida.readex.ui.components.TagPill
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException

private enum class LibraryTab(val label: String) {
    STATUS("Reading status"),
    FOLLOWING("Following"),
    LISTS("My lists"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    identity: UserIdentity?,
    library: LibrarySnapshot,
    accountRepository: AccountRepository,
    onOpenAccountDialog: () -> Unit,
    onOpenManga: (Manga) -> Unit,
) {
    if (identity == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Library", style = MaterialTheme.typography.displayLarge, color = ReadexColors.Ink)
            Text(
                text = "Sync your MangaDex reading statuses, follows, custom lists, and read chapters.",
                style = MaterialTheme.typography.bodyMedium,
                color = ReadexColors.Muted,
            )
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Connect your MangaDex account",
                    style = MaterialTheme.typography.headlineMedium,
                    color = ReadexColors.Ink,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Use a personal API client from mangadex.org/settings. Your credentials stay encrypted on this device with Android Keystore, and offline edits sync automatically when you're back online.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReadexColors.Muted,
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onOpenAccountDialog,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ReadexColors.Accent,
                        contentColor = ReadexColors.OnAccent,
                    ),
                ) {
                    Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("Connect MangaDex", fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    var activeTabName by rememberSaveable(identity.id) { mutableStateOf(LibraryTab.STATUS.name) }
    var statusFilterApi by rememberSaveable(identity.id) { mutableStateOf("") }
    var activeListId by rememberSaveable(identity.id) { mutableStateOf("") }
    var searchTerm by rememberSaveable(identity.id) { mutableStateOf("") }
    var syncTick by remember { mutableIntStateOf(0) }
    var syncing by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<String?>(null) }

    val activeTab = LibraryTab.entries.firstOrNull { it.name == activeTabName } ?: LibraryTab.STATUS
    val statusFilter = ReadingStatus.fromApi(statusFilterApi)

    LaunchedEffect(identity.id, syncTick) {
        syncing = true
        syncError = null
        try {
            accountRepository.syncLibrary(identity.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            syncError = e.localizedMessage ?: "Sync failed. Showing cached library."
        } finally {
            syncing = false
        }
    }

    val statusEntries = remember(library.entries) { library.entries.filter { it.status != null } }
    val activeList = remember(library.customLists, activeListId) {
        library.customLists.firstOrNull { it.id == activeListId }
    }

    if (activeTab == LibraryTab.LISTS && activeList == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                LibraryHeader(
                    identity = identity,
                    pendingCount = library.pendingMutationsCount,
                    syncing = syncing,
                    syncError = syncError,
                    activeTab = activeTab,
                    onSelectTab = {
                        activeTabName = it.name
                        activeListId = ""
                    },
                    onSync = { syncTick++ },
                )
            }
            if (library.customLists.isEmpty() && !syncing) {
                item(key = "empty") {
                    EmptyStateBox("No custom lists on your MangaDex account yet.")
                }
            }
            items(library.customLists, key = { it.id }) { customList ->
                CustomListCard(
                    customList = customList,
                    mangaById = library.mangaById,
                    onClick = { activeListId = customList.id },
                )
            }
        }
        return
    }

    val displayedEntries = remember(activeTab, statusEntries, library, statusFilter, activeList, searchTerm) {
        val needle = searchTerm.trim().lowercase()
        val base = when (activeTab) {
            LibraryTab.STATUS -> statusEntries.filter { statusFilter == null || it.status == statusFilter }
            LibraryTab.FOLLOWING -> library.entries.filter { it.isFollowed }
            LibraryTab.LISTS -> activeList?.mangaIds.orEmpty().mapNotNull { id ->
                library.entries.firstOrNull { it.manga.id == id }
                    ?: library.mangaById[id]?.let { dev.nestorida.readex.domain.model.LibraryEntryView(it, null, false) }
            }
        }
        if (needle.isBlank()) base else base.filter { it.manga.title.lowercase().contains(needle) }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(2) }, key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                LibraryHeader(
                    identity = identity,
                    pendingCount = library.pendingMutationsCount,
                    syncing = syncing,
                    syncError = syncError,
                    activeTab = activeTab,
                    onSelectTab = {
                        activeTabName = it.name
                        activeListId = ""
                    },
                    onSync = { syncTick++ },
                )

                if (activeTab == LibraryTab.STATUS) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        CountPill(
                            label = "All",
                            count = statusEntries.size,
                            selected = statusFilter == null,
                            onClick = { statusFilterApi = "" },
                        )
                        ReadingStatus.entries.forEach { status ->
                            val count = statusEntries.count { it.status == status }
                            CountPill(
                                label = status.label,
                                count = count,
                                selected = statusFilter == status,
                                onClick = { statusFilterApi = status.apiValue },
                            )
                        }
                    }
                } else if (activeTab == LibraryTab.LISTS && activeList != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { activeListId = "" },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = null,
                                tint = ReadexColors.AccentSoft,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Back to my lists", color = ReadexColors.AccentSoft)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = activeList.name,
                                style = MaterialTheme.typography.headlineMedium,
                                color = ReadexColors.Ink,
                                modifier = Modifier.weight(1f),
                            )
                            TagPill(activeList.visibility)
                        }
                    }
                }

                OutlinedTextField(
                    value = searchTerm,
                    onValueChange = { searchTerm = it },
                    placeholder = { Text("Search your library", color = ReadexColors.Muted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ReadexColors.Card,
                        unfocusedContainerColor = ReadexColors.Card,
                        focusedBorderColor = ReadexColors.AccentSoft,
                        unfocusedBorderColor = ReadexColors.Border,
                        focusedTextColor = ReadexColors.Ink,
                        unfocusedTextColor = ReadexColors.Ink,
                    ),
                    trailingIcon = if (searchTerm.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchTerm = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = ReadexColors.Muted)
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (displayedEntries.isEmpty() && !syncing) {
            item(span = { GridItemSpan(2) }, key = "empty") {
                EmptyStateBox(
                    if (searchTerm.isNotBlank()) "No results for \"$searchTerm\"." else "No manga in this shelf yet.",
                )
            }
        }

        items(displayedEntries, key = { it.manga.id }) { entry ->
            MangaGridCard(
                manga = entry.manga,
                status = entry.status,
                onClick = { onOpenManga(entry.manga) },
            )
        }
    }
}

@Composable
private fun LibraryHeader(
    identity: UserIdentity,
    pendingCount: Int,
    syncing: Boolean,
    syncError: String?,
    activeTab: LibraryTab,
    onSelectTab: (LibraryTab) -> Unit,
    onSync: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Library", style = MaterialTheme.typography.displayLarge, color = ReadexColors.Ink)
                Text(
                    text = "Synced with ${identity.username}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReadexColors.Muted,
                )
            }
            OutlinedButton(
                onClick = onSync,
                enabled = !syncing,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, ReadexColors.Border),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.Sync, contentDescription = null, tint = ReadexColors.AccentSoft, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Sync", color = ReadexColors.Ink, fontWeight = FontWeight.Bold)
            }
        }

        if (syncing) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = ReadexColors.Accent,
                trackColor = ReadexColors.Border,
            )
        }
        if (pendingCount > 0) {
            TagPill(
                text = "$pendingCount change${if (pendingCount == 1) "" else "s"} waiting to sync",
                background = ReadexColors.WarnBg,
                foreground = ReadexColors.WarnText,
            )
        }
        syncError?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = ReadexColors.Muted)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibraryTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onSelectTab(tab) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) ReadexColors.Ink else ReadexColors.Muted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(2.dp)
                            .background(if (selected) ReadexColors.Accent else Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun CountPill(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) ReadexColors.PillActiveBg else ReadexColors.SurfaceVariant,
        border = BorderStroke(1.dp, if (selected) ReadexColors.PillActiveBorder else ReadexColors.Border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) ReadexColors.AccentLight else ReadexColors.Ink,
            )
            Text(
                text = count.toString(),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) ReadexColors.AccentLight else ReadexColors.Muted,
            )
        }
    }
}

@Composable
private fun CustomListCard(
    customList: CustomList,
    mangaById: Map<String, Manga>,
    onClick: () -> Unit,
) {
    val previewManga = remember(customList.mangaIds, mangaById) {
        customList.mangaIds.mapNotNull { mangaById[it] }.take(3)
    }
    EditorialCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                TagPill(customList.visibility)
                Text(
                    text = customList.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = ReadexColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${customList.mangaIds.size} manga",
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                )
            }
            if (previewManga.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .width((38 + (previewManga.size - 1) * 24).dp)
                        .height(58.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    previewManga.forEachIndexed { idx, manga ->
                        MangaCoverImage(
                            url = manga.coverUrl,
                            title = manga.title,
                            cornerRadius = 5.dp,
                            modifier = Modifier
                                .offset(x = (idx * 24).dp, y = if (idx % 2 == 1) (-3).dp else 2.dp)
                                .size(width = 38.dp, height = 52.dp),
                        )
                    }
                }
            }
        }
    }
}
