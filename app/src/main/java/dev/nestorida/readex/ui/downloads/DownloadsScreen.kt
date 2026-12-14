package dev.nestorida.readex.ui.downloads

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nestorida.readex.data.local.prefs.UserPreferencesRepository
import dev.nestorida.readex.data.local.storage.FolderAccessState
import dev.nestorida.readex.data.repository.AutomationRepository
import dev.nestorida.readex.data.repository.DownloadRepository
import dev.nestorida.readex.data.repository.EnqueueDownloadResult
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.DownloadItem
import dev.nestorida.readex.domain.model.DownloadState
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.security.AppLockGuard
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DownloadsScreen(
    preferences: AppPreferences,
    preferencesRepository: UserPreferencesRepository,
    downloadRepository: DownloadRepository,
    automationRepository: AutomationRepository,
    trackedSeriesCount: Int,
    downloads: List<DownloadItem>,
    readChapterIds: Set<String>,
    ownerId: String?,
    downloadedBytes: Long,
    onOpenDownloadedChapter: (DownloadItem) -> Unit,
    onNavigateRules: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var folderCheckTick by remember { mutableIntStateOf(0) }
    var folderAccess by remember { mutableStateOf<FolderAccessState>(FolderAccessState.NotConfigured) }
    var confirmDeleteAllRead by remember { mutableStateOf(false) }
    var pendingDeleteItem by remember { mutableStateOf<DownloadItem?>(null) }
    var checkingReleases by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        downloadRepository.reconcileStorage()
        folderCheckTick++
    }

    LaunchedEffect(preferences.storageFolderUri, folderCheckTick) {
        folderAccess = withContext(Dispatchers.IO) {
            downloadRepository.checkFolderAccess(preferences.storageFolderUri)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        AppLockGuard.clearSuppression()
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            scope.launch {
                preferencesRepository.setStorageFolderUri(uri.toString())
                downloadRepository.onFolderPermissionUpdated()
                folderCheckTick++
            }
        }
    }

    val completedItems = remember(downloads) {
        downloads.filter { it.state == DownloadState.COMPLETED }
    }
    val queueItems = remember(downloads) {
        downloads.filter { it.state != DownloadState.COMPLETED }
    }
    val readCompletedItems = remember(completedItems, readChapterIds) {
        completedItems.filter { it.chapterId in readChapterIds }
    }
    val readBytes = remember(readCompletedItems) {
        readCompletedItems.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    }

    val usedMb = downloadedBytes / (1024.0 * 1024.0)
    val quotaMb = preferences.storageQuotaMb.coerceAtLeast(1)
    val overQuota = usedMb >= quotaMb
    val ratio = (usedMb / quotaMb).toFloat().coerceIn(0f, 1f)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Downloads", style = MaterialTheme.typography.displayLarge, color = ReadexColors.Ink)
                    Text(
                        text = if (trackedSeriesCount > 0) {
                            "Offline .cbz chapters · tracking $trackedSeriesCount series for next chapter."
                        } else {
                            "Offline .cbz chapters saved in your chosen folder."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ReadexColors.Muted,
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (trackedSeriesCount == 0) {
                            Toast.makeText(
                                context,
                                "Open a manga and enable Auto-download next chapter first.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            checkingReleases = true
                            scope.launch {
                                try {
                                    val summary = automationRepository.checkAllEnabledSeries(force = true)
                                    val msg = when {
                                        summary.pausedGlobally -> "Automatic downloads are disabled in Rules."
                                        summary.failedSeriesCount > 0 && summary.checkedSeriesCount == 0 ->
                                            "Could not reach MangaDex. Check your connection."
                                        summary.newlyFoundCount > 0 ->
                                            "Checked ${summary.checkedSeriesCount} series · ${summary.newlyFoundCount} new chapter(s) found."
                                        summary.failedSeriesCount > 0 ->
                                            "Checked ${summary.checkedSeriesCount} series (${summary.failedSeriesCount} failed)."
                                        else ->
                                            "Checked ${summary.checkedSeriesCount} series · all up to date."
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                } finally {
                                    checkingReleases = false
                                }
                            }
                        }
                    },
                    enabled = !checkingReleases,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, ReadexColors.Border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = ReadexColors.AccentSoft, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (checkingReleases) "Checking…" else "Check",
                        color = ReadexColors.AccentSoft,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        item(key = "storage") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Storage", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                    Icon(
                        Icons.Outlined.Folder,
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
                            .background(if (overQuota) ReadexColors.WarnText else ReadexColors.Accent),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${formatMb(downloadedBytes)} used out of $quotaMb MB · ${completedItems.size} chapter${if (completedItems.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overQuota) ReadexColors.WarnText else ReadexColors.Muted,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = downloadRepository.formatFolderDisplayName(preferences.storageFolderUri),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.AccentSoft,
                )

                when (val access = folderAccess) {
                    FolderAccessState.NotConfigured -> {
                        Spacer(Modifier.height(10.dp))
                        StorageNoticeBanner(
                            text = "Choose a visible folder so Readex can save .cbz files under Readex/<Manga>/.",
                        )
                    }
                    is FolderAccessState.PermissionLost -> {
                        Spacer(Modifier.height(10.dp))
                        StorageNoticeBanner(
                            text = "Folder permission was lost for ${access.displayPath}. Choose the folder again to resume downloads.",
                        )
                    }
                    is FolderAccessState.Ready -> Unit
                }

                if (overQuota) {
                    Spacer(Modifier.height(10.dp))
                    StorageNoticeBanner(
                        text = "Storage limit reached ($quotaMb MB). Manual downloads still work, but automatic downloads will wait until you free space or raise the limit.",
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            AppLockGuard.suppressNextResumeLock()
                            folderPicker.launch(null)
                        },
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ReadexColors.Border),
                    ) {
                        Icon(
                            Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = ReadexColors.AccentSoft,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (preferences.storageFolderUri.isBlank()) "Choose folder" else "Change folder",
                            color = ReadexColors.Ink,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    TextButton(onClick = onNavigateRules) {
                        Text("Change limit", color = ReadexColors.AccentSoft)
                    }
                }

                if (readCompletedItems.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = ReadexColors.Border)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { confirmDeleteAllRead = true },
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ReadexColors.Danger.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = ReadexColors.Danger,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Delete all read (${readCompletedItems.size} · ${formatMb(readBytes)})",
                            color = ReadexColors.Danger,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        if (queueItems.isNotEmpty()) {
            item(key = "queue-header") {
                Text(
                    text = "Active & paused (${queueItems.size})",
                    style = MaterialTheme.typography.headlineMedium,
                    color = ReadexColors.Ink,
                )
            }
            items(queueItems, key = { "q:${it.chapterId}" }) { item ->
                QueueDownloadRow(
                    item = item,
                    onPause = { scope.launch { downloadRepository.pauseDownload(item.chapterId) } },
                    onResume = {
                        scope.launch {
                            when (val res = downloadRepository.resumeDownload(item.chapterId)) {
                                EnqueueDownloadResult.NeedsFolder -> {
                                    AppLockGuard.suppressNextResumeLock()
                                    folderPicker.launch(null)
                                }
                                is EnqueueDownloadResult.Queued -> {
                                    if (res.overQuotaWarning) {
                                        Toast.makeText(
                                            context,
                                            "Over storage limit — downloading anyway.",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                                is EnqueueDownloadResult.Blocked -> {
                                    Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                }
                                else -> Unit
                            }
                        }
                    },
                    onPickFolder = {
                        AppLockGuard.suppressNextResumeLock()
                        folderPicker.launch(null)
                    },
                    onCancel = { scope.launch { downloadRepository.cancelDownload(item.chapterId) } },
                )
            }
        }

        item(key = "saved-header") {
            Text(
                text = "Saved chapters (${completedItems.size})",
                style = MaterialTheme.typography.headlineMedium,
                color = ReadexColors.Ink,
            )
        }

        if (completedItems.isEmpty()) {
            item(key = "saved-empty") {
                EmptyStateBox(
                    "No offline .cbz chapters saved yet. Open any manga and tap the download button on a chapter.",
                )
            }
        } else {
            items(completedItems, key = { "c:${it.chapterId}" }) { item ->
                SavedDownloadRow(
                    item = item,
                    isRead = item.chapterId in readChapterIds,
                    onOpen = { onOpenDownloadedChapter(item) },
                    onDelete = { pendingDeleteItem = item },
                )
            }
        }
    }

    if (confirmDeleteAllRead) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAllRead = false },
            containerColor = ReadexColors.Card,
            titleContentColor = ReadexColors.Ink,
            textContentColor = ReadexColors.Muted,
            title = { Text("Delete all read chapters?") },
            text = {
                Text(
                    "This removes ${readCompletedItems.size} finished .cbz file${if (readCompletedItems.size == 1) "" else "s"} " +
                        "(${formatMb(readBytes)}) from your folder. Readex will remember these deletions so automatic downloads won't re-fetch them.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteAllRead = false
                        scope.launch {
                            val result = downloadRepository.deleteAllRead(ownerId)
                            Toast.makeText(
                                context,
                                "Deleted ${result.deletedCount} chapter${if (result.deletedCount == 1) "" else "s"} (${formatMb(result.freedBytes)} freed).",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                ) {
                    Text("Delete", color = ReadexColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAllRead = false }) {
                    Text("Cancel", color = ReadexColors.Muted)
                }
            },
        )
    }

    pendingDeleteItem?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            containerColor = ReadexColors.Card,
            titleContentColor = ReadexColors.Ink,
            textContentColor = ReadexColors.Muted,
            title = { Text("Delete offline chapter?") },
            text = {
                Text(
                    "Remove ${target.mangaTitle} — ${target.chapterLabel} (${formatMb(target.sizeBytes)}) from ${target.relativePath}?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteItem = null
                        scope.launch {
                            downloadRepository.deleteDownload(target.chapterId, recordTombstone = true)
                            Toast.makeText(context, "Chapter deleted.", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("Delete", color = ReadexColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItem = null }) {
                    Text("Cancel", color = ReadexColors.Muted)
                }
            },
        )
    }
}

@Composable
private fun StorageNoticeBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ReadexColors.WarnBg,
        border = BorderStroke(1.dp, ReadexColors.WarnText.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = ReadexColors.WarnText,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = ReadexColors.WarnText,
            )
        }
    }
}

@Composable
private fun QueueDownloadRow(
    item: DownloadItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPickFolder: () -> Unit,
    onCancel: () -> Unit,
) {
    EditorialCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.mangaTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = ReadexColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${item.chapterLabel} · ${ReadingLanguage.shortLabelFor(item.languageCode)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (item.state) {
                DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                    IconButton(onClick = onPause) {
                        Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = ReadexColors.Ink)
                    }
                }
                DownloadState.PAUSED_FOLDER -> {
                    IconButton(onClick = onPickFolder) {
                        Icon(Icons.Outlined.Folder, contentDescription = "Choose folder", tint = ReadexColors.WarnText)
                    }
                }
                DownloadState.PAUSED, DownloadState.PAUSED_QUOTA -> {
                    IconButton(onClick = onResume) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = ReadexColors.AccentSoft)
                    }
                }
                DownloadState.FAILED -> {
                    IconButton(onClick = onResume) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Retry", tint = ReadexColors.AccentSoft)
                    }
                }
                DownloadState.COMPLETED -> Unit
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = ReadexColors.Muted)
            }
        }

        Spacer(Modifier.height(8.dp))
        if (item.state == DownloadState.DOWNLOADING && item.pageCount <= 0) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(6.dp)),
                color = ReadexColors.Accent,
                trackColor = ReadexColors.CoverPlaceholder,
            )
        } else {
            LinearProgressIndicator(
                progress = { item.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(6.dp)),
                color = if (item.state == DownloadState.FAILED || item.state == DownloadState.PAUSED_FOLDER || item.state == DownloadState.PAUSED_QUOTA) {
                    ReadexColors.WarnText
                } else {
                    ReadexColors.Accent
                },
                trackColor = ReadexColors.CoverPlaceholder,
            )
        }

        Spacer(Modifier.height(6.dp))
        val statusText = when (item.state) {
            DownloadState.QUEUED -> item.errorMessage ?: "Queued…"
            DownloadState.DOWNLOADING -> if (item.pageCount > 0) {
                "Downloading · ${item.downloadedPages} / ${item.pageCount} pages"
            } else {
                "Starting download…"
            }
            DownloadState.PAUSED -> if (item.pageCount > 0) {
                "Paused · ${item.downloadedPages} / ${item.pageCount} pages saved"
            } else {
                "Paused"
            }
            DownloadState.PAUSED_QUOTA -> item.errorMessage ?: "Storage limit reached"
            DownloadState.PAUSED_FOLDER -> item.errorMessage ?: "Folder permission needed"
            DownloadState.FAILED -> item.errorMessage ?: "Download failed"
            DownloadState.COMPLETED -> "Completed"
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (item.state == DownloadState.FAILED) ReadexColors.Danger else ReadexColors.Muted,
        )
    }
}

@Composable
private fun SavedDownloadRow(
    item: DownloadItem,
    isRead: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ReadexColors.Card,
        border = BorderStroke(1.dp, ReadexColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.mangaTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isRead) ReadexColors.Muted else ReadexColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isRead) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ReadexColors.StatusCompletedBg,
                        ) {
                            Text(
                                text = "Read",
                                style = MaterialTheme.typography.labelSmall,
                                color = ReadexColors.StatusCompletedText,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = item.chapterLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReadexColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    ReadingLanguage.shortLabelFor(item.languageCode),
                    formatMb(item.sizeBytes),
                    item.pageCount.takeIf { it > 0 }?.let { "${it}p" },
                    item.scanlationGroup.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.relativePath,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    color = ReadexColors.AccentSoft.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete download",
                    tint = ReadexColors.Danger,
                )
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return if (mb < 0.1 && bytes > 0L) "<0.1 MB" else "${"%.1f".format(mb)} MB"
}
