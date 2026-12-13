package dev.nestorida.readex.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.nestorida.readex.R
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingStatus
import dev.nestorida.readex.domain.model.UserIdentity
import dev.nestorida.readex.ui.theme.InstrumentSerif
import dev.nestorida.readex.ui.theme.ReadexColors

enum class MainTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    HOME("home", "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    EXPLORE("explore", "Explore", Icons.Outlined.Search, Icons.Rounded.Search),
    LIBRARY("library", "Library", Icons.Outlined.AutoStories, Icons.Rounded.AutoStories),
    DOWNLOADS("downloads", "Downloads", Icons.Outlined.Download, Icons.Rounded.Download),
    RULES("rules", "Rules", Icons.Outlined.Tune, Icons.Rounded.Tune),
}

@Composable
fun ReadexTopBar(
    identity: UserIdentity?,
    pendingSyncCount: Int,
    onBrandClick: () -> Unit,
    onAccountClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ReadexColors.Paper)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onBrandClick)
                    .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ReadexColors.Elevated)
                        .border(1.dp, ReadexColors.Border, RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_readex_mark),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = "Readex",
                    fontFamily = InstrumentSerif,
                    fontSize = 27.sp,
                    color = ReadexColors.Ink,
                )
            }

            Surface(
                onClick = onAccountClick,
                color = ReadexColors.Card,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ReadexColors.Border),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        tint = if (identity != null) ReadexColors.AccentSoft else ReadexColors.Ink,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = identity?.username ?: "Connect MangaDex",
                        style = MaterialTheme.typography.labelLarge,
                        color = ReadexColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (pendingSyncCount > 0) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(ReadexColors.Accent),
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = ReadexColors.Border, thickness = 1.dp)
    }
}

@Composable
fun ReadexBottomBar(
    currentTab: MainTab,
    onSelect: (MainTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ReadexColors.Paper)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = ReadexColors.Border, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MainTab.entries.forEach { tab ->
                val selected = tab == currentTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) ReadexColors.AccentContainer else Color.Transparent)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 7.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) ReadexColors.AccentLight else ReadexColors.Muted,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = tab.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) ReadexColors.AccentLight else ReadexColors.Muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun EditorialCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val baseModifier = if (onClick != null) {
        modifier.clip(shape).clickable(onClick = onClick)
    } else {
        modifier
    }
    Surface(
        modifier = baseModifier,
        shape = shape,
        color = ReadexColors.Card,
        border = BorderStroke(1.dp, ReadexColors.Border),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = ReadexColors.Ink,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = ReadexColors.AccentSoft,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = ReadexColors.AccentSoft,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
fun MangaCoverImage(
    url: String,
    title: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 9.dp,
    borderColor: Color = ReadexColors.BorderSubtle,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(ReadexColors.CoverPlaceholder)
            .border(1.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title.take(1).uppercase(),
            fontFamily = InstrumentSerif,
            fontSize = 30.sp,
            color = ReadexColors.AccentSoft.copy(alpha = 0.7f),
        )
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun StatusPill(
    status: ReadingStatus,
    modifier: Modifier = Modifier,
) {
    val (bg, fg) = when (status) {
        ReadingStatus.READING -> ReadexColors.StatusReadingBg to ReadexColors.StatusReadingText
        ReadingStatus.COMPLETED -> ReadexColors.StatusCompletedBg to ReadexColors.StatusCompletedText
        else -> ReadexColors.StatusNeutralBg to ReadexColors.StatusNeutralText
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun TagPill(
    text: String,
    background: Color = ReadexColors.StatusNeutralBg,
    foreground: Color = ReadexColors.StatusNeutralText,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = background,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun MangaGridCard(
    manga: Manga,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    status: ReadingStatus? = null,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp),
    ) {
        MangaCoverImage(
            url = manga.coverUrl,
            title = manga.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.71f),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = manga.title,
            style = MaterialTheme.typography.titleSmall,
            color = ReadexColors.Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ReadexColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (status != null) {
            Spacer(Modifier.height(6.dp))
            StatusPill(status)
        }
    }
}

@Composable
fun ReadexSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    primaryButton: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = ReadexColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = ReadexColors.Card,
                unfocusedContainerColor = ReadexColors.Card,
                focusedBorderColor = ReadexColors.AccentSoft,
                unfocusedBorderColor = ReadexColors.Border,
                focusedTextColor = ReadexColors.Ink,
                unfocusedTextColor = ReadexColors.Ink,
                cursorColor = ReadexColors.Accent,
            ),
            trailingIcon = if (value.isNotEmpty()) {
                {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = ReadexColors.Muted, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.weight(1f),
        )
        if (primaryButton) {
            Button(
                onClick = onSearch,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ReadexColors.Accent,
                    contentColor = ReadexColors.OnAccent,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Search", fontWeight = FontWeight.Bold)
            }
        } else {
            OutlinedButton(
                onClick = onSearch,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ReadexColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = ReadexColors.Card,
                    contentColor = ReadexColors.Ink,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 15.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Search", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun ErrorBanner(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    EditorialCard(modifier = modifier.fillMaxWidth()) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = ReadexColors.Muted,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onRetry,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, ReadexColors.Border),
            ) {
                Text("Retry", color = ReadexColors.AccentSoft)
            }
        }
    }
}

@Composable
fun EmptyStateBox(
    message: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = ReadexColors.Elevated,
        border = BorderStroke(1.dp, ReadexColors.Border),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = ReadexColors.Muted,
            modifier = Modifier.padding(18.dp),
        )
    }
}
