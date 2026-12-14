package dev.nestorida.readex.ui.rules

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.nestorida.readex.data.local.prefs.UserPreferencesRepository
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.ui.components.EditorialCard
import dev.nestorida.readex.ui.security.AppLockGuard
import dev.nestorida.readex.ui.security.BiometricAuthHelper
import dev.nestorida.readex.ui.theme.ReadexColors
import dev.nestorida.readex.worker.NotificationHelper
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulesScreen(
    preferences: AppPreferences,
    preferencesRepository: UserPreferencesRepository,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var notifCheckTick by remember { mutableIntStateOf(0) }
    val hasNotifPermission = remember(notifCheckTick, preferences.notificationsEnabled) {
        NotificationHelper.hasNotificationPermission(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifCheckTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        AppLockGuard.clearSuppression()
        notifCheckTick++
        if (!granted) {
            Toast.makeText(
                context,
                "Notification permission denied. You can enable it in Android Settings.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun openSystemNotificationSettings() {
        AppLockGuard.suppressNextResumeLock()
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Rules", style = MaterialTheme.typography.displayLarge, color = ReadexColors.Ink)
                Text(
                    text = "Choose your privacy lock, languages, content ratings, reader defaults, and download limits.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReadexColors.Muted,
                )
            }
        }

        item(key = "privacy") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text("Privacy & security", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = "App lock (fingerprint / PIN)",
                    subtitle = "Require your fingerprint or device screen lock when opening or returning to Readex.",
                    checked = preferences.appLockEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            val host = activity
                            if (host == null || !BiometricAuthHelper.canAuthenticate(context)) {
                                Toast.makeText(
                                    context,
                                    "Set up a fingerprint or screen lock in Android Settings first.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            } else {
                                BiometricAuthHelper.authenticate(
                                    activity = host,
                                    title = "Enable Readex lock",
                                    subtitle = "Confirm your fingerprint or device screen lock",
                                    onSuccess = {
                                        scope.launch { preferencesRepository.setAppLockEnabled(true) }
                                    },
                                    onError = { err ->
                                        if (!err.isNullOrBlank()) {
                                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            }
                        } else {
                            val host = activity
                            if (host != null && BiometricAuthHelper.canAuthenticate(context)) {
                                BiometricAuthHelper.authenticate(
                                    activity = host,
                                    title = "Disable Readex lock",
                                    subtitle = "Confirm your fingerprint or device screen lock",
                                    onSuccess = {
                                        scope.launch { preferencesRepository.setAppLockEnabled(false) }
                                    },
                                    onError = { err ->
                                        if (!err.isNullOrBlank()) {
                                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            } else {
                                scope.launch { preferencesRepository.setAppLockEnabled(false) }
                            }
                        }
                    },
                )
                if (preferences.appLockEnabled) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Lock after leaving app",
                        style = MaterialTheme.typography.labelLarge,
                        color = ReadexColors.Ink,
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            0 to "Immediately",
                            60 to "1 min",
                            300 to "5 min",
                        ).forEach { (seconds, label) ->
                            RuleChip(
                                label = label,
                                selected = preferences.lockTimeoutSeconds == seconds,
                                onClick = { scope.launch { preferencesRepository.setLockTimeoutSeconds(seconds) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                HorizontalDivider(color = ReadexColors.Border)
                ToggleRow(
                    title = "Block screenshots & recents preview",
                    subtitle = "Prevents screenshots, screen recording, and hides Readex's thumbnail in the recent apps switcher.",
                    checked = preferences.secureScreenEnabled,
                    onCheckedChange = { scope.launch { preferencesRepository.setSecureScreenEnabled(it) } },
                )
            }
        }

        item(key = "languages") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text("Reading languages", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Used for catalog browsing, chapter feeds, and next-chapter automation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReadingLanguage.entries.forEach { lang ->
                        val selected = lang in preferences.enabledLanguages
                        RuleChip(
                            label = lang.label,
                            selected = selected,
                            onClick = { scope.launch { preferencesRepository.toggleLanguage(lang, !selected) } },
                        )
                    }
                }
            }
        }

        item(key = "ratings") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text("Content ratings", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Choose which MangaDex ratings appear in Home and Explore. Pornographic titles are permanently excluded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Muted,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ContentRating.entries.forEach { rating ->
                        val selected = rating in preferences.enabledContentRatings
                        RuleChip(
                            label = rating.label,
                            selected = selected,
                            onClick = { scope.launch { preferencesRepository.toggleContentRating(rating, !selected) } },
                        )
                    }
                }
            }
        }

        item(key = "reader-network") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text("Page loading", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Simultaneous page loads: ${preferences.simultaneousPageLoads}",
                    style = MaterialTheme.typography.labelLarge,
                    color = ReadexColors.Ink,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..4).forEach { count ->
                        RuleChip(
                            label = count.toString(),
                            selected = preferences.simultaneousPageLoads == count,
                            onClick = { scope.launch { preferencesRepository.setSimultaneousLoads(count) } },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Pages to preload ahead: ${preferences.pagesToPreload}",
                    style = MaterialTheme.typography.labelLarge,
                    color = ReadexColors.Ink,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..4).forEach { count ->
                        RuleChip(
                            label = count.toString(),
                            selected = preferences.pagesToPreload == count,
                            onClick = { scope.launch { preferencesRepository.setPagesToPreload(count) } },
                        )
                    }
                }
            }
        }

        item(key = "downloads") {
            EditorialCard(modifier = Modifier.fillMaxWidth()) {
                Text("Automatic downloads", style = MaterialTheme.typography.headlineMedium, color = ReadexColors.Ink)
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    title = "Next chapter only",
                    subtitle = "After finishing chapter 60, only one edition of 61 is downloaded. Reuploads and gaps are skipped.",
                    checked = preferences.autoDownloadNextChapter,
                    onCheckedChange = { scope.launch { preferencesRepository.setAutoDownload(it) } },
                )
                HorizontalDivider(color = ReadexColors.Border)
                ToggleRow(
                    title = "Wi-Fi only",
                    subtitle = "Applies to automatic downloads. Notifications can still arrive on mobile data.",
                    checked = preferences.wifiOnlyDownloads,
                    onCheckedChange = { scope.launch { preferencesRepository.setWifiOnly(it) } },
                )
                HorizontalDivider(color = ReadexColors.Border)
                ToggleRow(
                    title = "Release notifications",
                    subtitle = "Notify when the next eligible chapter appears.",
                    checked = preferences.notificationsEnabled,
                    onCheckedChange = { enable ->
                        scope.launch { preferencesRepository.setNotificationsEnabled(enable) }
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                            AppLockGuard.suppressNextResumeLock()
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
                if (preferences.notificationsEnabled && !hasNotifPermission) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ReadexColors.WarnBg,
                        border = BorderStroke(1.dp, ReadexColors.WarnText.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = ReadexColors.WarnText,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Android notification permission is not granted yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ReadexColors.WarnText,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        val canPrompt = activity?.shouldShowRequestPermissionRationale(
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) == true
                                        if (canPrompt || notifCheckTick <= 1) {
                                            AppLockGuard.suppressNextResumeLock()
                                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            openSystemNotificationSettings()
                                        }
                                    } else {
                                        openSystemNotificationSettings()
                                    }
                                },
                            ) {
                                Text("Allow", color = ReadexColors.AccentSoft, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                HorizontalDivider(color = ReadexColors.Border)
                Spacer(Modifier.height(10.dp))
                val committedQuota = preferences.storageQuotaMb.toFloat().coerceIn(50f, 2000f)
                var sliderQuota by remember(committedQuota) { mutableFloatStateOf(committedQuota) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Storage limit", style = MaterialTheme.typography.titleSmall, color = ReadexColors.Ink)
                    Text(
                        text = "${((sliderQuota / 50f).roundToInt() * 50)} MB",
                        style = MaterialTheme.typography.labelLarge,
                        color = ReadexColors.AccentSoft,
                    )
                }
                Slider(
                    value = sliderQuota,
                    onValueChange = { value ->
                        sliderQuota = ((value / 50f).roundToInt() * 50).toFloat()
                    },
                    onValueChangeFinished = {
                        val snapped = (sliderQuota / 50f).roundToInt() * 50
                        scope.launch { preferencesRepository.setStorageQuotaMb(snapped) }
                    },
                    valueRange = 50f..2000f,
                    colors = SliderDefaults.colors(
                        thumbColor = ReadexColors.Accent,
                        activeTrackColor = ReadexColors.Accent,
                        inactiveTrackColor = ReadexColors.Border,
                    ),
                )
            }
        }
    }
}

@Composable
private fun RuleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = FontWeight.SemiBold) },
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
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = ReadexColors.Ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ReadexColors.Muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ReadexColors.OnAccent,
                checkedTrackColor = ReadexColors.Accent,
                uncheckedThumbColor = ReadexColors.Muted,
                uncheckedTrackColor = ReadexColors.SurfaceVariant,
            ),
        )
    }
}
