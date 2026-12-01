package dev.xdark.aethertv.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object TvOsColors {
    val DeepBlack = Color(0xFF06080E)
    val GlassSurface = Color(0xFF141824)
    val GlassFillTop = Color(0x2BFFFFFF)
    val GlassFillBottom = Color(0x12FFFFFF)
    val GlassDarkFillTop = Color(0xB8141824)
    val GlassDarkFillBottom = Color(0xD90B0E17)
    val GlassBorderTop = Color(0x52FFFFFF)
    val GlassBorderMid = Color(0x18FFFFFF)
    val GlassBorderBottom = Color(0x26FFFFFF)
    val FocusedRimTop = Color(0x99FFFFFF)
    val FocusedRimBottom = Color(0x2EFFFFFF)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xB3E8ECF4)
    val TextMuted = Color(0x73DDE4F0)
    val ActiveGreen = Color(0xFF32D74B)
    val AccentBlue = Color(0xFF0A84FF)
}

object TvOsTokens {
    val ScreenHorizontalPadding = 32.dp
    val DockInnerHorizontalPadding = 18.dp
    val DockCardWidth = 132.dp
    val DockCardHeight = 82.dp
    val GridCardWidth = 132.dp
    val GridCardHeight = 76.dp
    val CardGap = 14.dp
    val DockCornerRadius = 34.dp
    val DockCardCornerRadius = 20.dp
    val GridCardCornerRadius = 16.dp

    fun <T> focusSpring() = spring<T>(
        dampingRatio = 0.82f,
        stiffness = 560f,
    )

    val GlassBorderBrush: Brush = Brush.verticalGradient(
        0.0f to TvOsColors.GlassBorderTop,
        0.45f to TvOsColors.GlassBorderMid,
        1.0f to TvOsColors.GlassBorderBottom,
    )

    val FocusedRimBrush: Brush = Brush.verticalGradient(
        0.0f to TvOsColors.FocusedRimTop,
        0.55f to Color(0x38FFFFFF),
        1.0f to TvOsColors.FocusedRimBottom,
    )

    val SpecularSheenBrush: Brush = Brush.linearGradient(
        0.0f to Color(0x30FFFFFF),
        0.38f to Color(0x0DFFFFFF),
        0.65f to Color.Transparent,
        1.0f to Color.Transparent,
    )
}

object TvOsTypography {
    val HeroTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.5).sp,
        color = TvOsColors.TextPrimary,
    )

    val HeroSubtitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        color = TvOsColors.TextSecondary,
    )

    val SectionHeader = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.3.sp,
        color = TvOsColors.TextSecondary,
    )

    val CardLabel = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.1.sp,
        color = TvOsColors.TextPrimary,
    )

    val StatusClock = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
    )

    val ControlCenterClock = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 42.sp,
        lineHeight = 46.sp,
        letterSpacing = (-1.0).sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
    )

    val ScreensaverClock = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Thin,
        fontSize = 64.sp,
        lineHeight = 68.sp,
        letterSpacing = (-1.8).sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
    )
}

private val AetherDarkScheme = darkColorScheme(
    primary = TvOsColors.TextPrimary,
    onPrimary = TvOsColors.DeepBlack,
    surface = TvOsColors.GlassSurface,
    onSurface = TvOsColors.TextPrimary,
    background = TvOsColors.DeepBlack,
    onBackground = TvOsColors.TextPrimary,
)

@Composable
fun TvOsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AetherDarkScheme,
        content = content,
    )
}
