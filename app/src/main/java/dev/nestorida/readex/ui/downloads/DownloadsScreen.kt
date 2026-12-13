package dev.nestorida.readex.ui.downloads

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nestorida.readex.data.local.prefs.UserPreferencesRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.components.EmptyStateBox
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(
    preferences: AppPreferences,
    preferencesRepository: UserPreferencesRepository,
    downloadedBytes: Long,
    downloadedCount: Int,
    onNavigateRules: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            scope.launch { preferencesRepository.setStorageFolderUri(uri.toString()) }
        }
    }

    val usedMb = downloadedBytes / (1024.0 * 1024.0)
    val quotaMb = preferences.storageQuotaMb.coerceAtLeast(1)
    val ratio = (usedMb / quotaMb).toFloat().coerceIn(0f, 1f)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Downloads", style = MaterialTheme.typography.displayLarge, color = ReadexColors.Ink)
                Text(
                    text = "Offline .cbz chapters saved in your chosen folder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReadexColors.Muted,
                )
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
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = ReadexColors.AccentSoft, modifier = Modifier.size(20.dp))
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
                Text(
                    text = preferences.storageFolderUri.ifBlank { "No download folder chosen yet" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.AccentSoft,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { folderPicker.launch(null) },
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ReadexColors.Border),
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = ReadexColors.AccentSoft, modifier = Modifier.size(16.dp))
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
            }
        }

        item(key = "saved") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text("Saved chapters", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                Spacer(Modifier.height(12.dp))
                EmptyStateBox(
                    "No offline .cbz chapters saved yet. Manual & automatic CBZ downloads land in Phase 3 right on top of this folder and Room schema.",
                )
            }
        }
    }
}
