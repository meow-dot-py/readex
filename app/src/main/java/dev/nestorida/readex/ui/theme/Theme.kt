package dev.nestorida.readex.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.nestorida.readex.R

object ReadexColors {
    val Paper = Color(0xFF17181C)
    val Elevated = Color(0xFF1C1D22)
    val Card = Color(0xFF222329)
    val SurfaceVariant = Color(0xFF25262C)
    val ReaderPanel = Color(0xFF25262D)
    val CoverPlaceholder = Color(0xFF31323A)
    val Border = Color(0xFF393A43)
    val BorderSubtle = Color(0x42656373)

    val Ink = Color(0xFFF2EFEC)
    val Muted = Color(0xFFB5B3BC)

    val Accent = Color(0xFFFF8953)
    val AccentSoft = Color(0xFFFF9B69)
    val AccentLight = Color(0xFFFFAD84)
    val Eyebrow = Color(0xFFFFAE82)
    val OnAccent = Color(0xFF211610)

    val AccentContainer = Color(0xFF392A26)
    val PillActiveBg = Color(0xFF422D28)
    val PillActiveBorder = Color(0xFF805442)

    val HeroStart = Color(0xFF27262D)
    val HeroEnd = Color(0xFF332A31)
    val HeroGlow = Color(0xFF573E38)
    val HeroBorder = Color(0xFF514047)
    val HeroCoverBorder = Color(0xFFE5A98B)
    val ProgressTrack = Color(0xFF4A424A)

    val StatusReadingBg = Color(0xFF422F2A)
    val StatusReadingText = Color(0xFFFFB38B)
    val StatusCompletedBg = Color(0xFF263B35)
    val StatusCompletedText = Color(0xFFADE0C6)
    val StatusNeutralBg = Color(0xFF36323E)
    val StatusNeutralText = Color(0xFFE6DCE8)

    val WarnBg = Color(0xFF463329)
    val WarnText = Color(0xFFFFC597)
    val Danger = Color(0xFFFF9A92)
    val ReaderCanvas = Color(0xFF101115)
}

val InstrumentSerif = FontFamily(
    Font(R.font.instrument_serif_regular, FontWeight.Normal),
)

val DmSans = FontFamily(
    Font(R.font.dm_sans_regular, FontWeight.Normal),
    Font(R.font.dm_sans_medium, FontWeight.Medium),
    Font(R.font.dm_sans_semibold, FontWeight.SemiBold),
    Font(R.font.dm_sans_bold, FontWeight.Bold),
    Font(R.font.dm_sans_extrabold, FontWeight.ExtraBold),
)

private val ReadexColorScheme = darkColorScheme(
    primary = ReadexColors.Accent,
    onPrimary = ReadexColors.OnAccent,
    primaryContainer = ReadexColors.AccentContainer,
    onPrimaryContainer = ReadexColors.AccentLight,
    secondary = ReadexColors.AccentSoft,
    onSecondary = ReadexColors.OnAccent,
    background = ReadexColors.Paper,
    onBackground = ReadexColors.Ink,
    surface = ReadexColors.Card,
    onSurface = ReadexColors.Ink,
    surfaceVariant = ReadexColors.SurfaceVariant,
    onSurfaceVariant = ReadexColors.Muted,
    outline = ReadexColors.Border,
    error = ReadexColors.Danger,
    onError = ReadexColors.OnAccent,
)

private val ReadexTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1.2).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = InstrumentSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 34.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.9).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = InstrumentSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 27.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = DmSans,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
    ),
)

@Composable
fun ReadexTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ReadexColorScheme,
        typography = ReadexTypography,
        content = content,
    )
}
