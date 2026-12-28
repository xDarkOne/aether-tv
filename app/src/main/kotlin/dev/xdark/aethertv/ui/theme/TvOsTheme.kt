package dev.xdark.aethertv.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import dev.xdark.aethertv.R

val InterFontFamily = FontFamily(
    Font(
        resId = R.font.inter,
        weight = FontWeight.Thin,
        variationSettings = FontVariation.Settings(FontVariation.weight(200)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.Light,
        variationSettings = FontVariation.Settings(FontVariation.weight(300)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.inter,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

object TvOsColors {
    val DeepBlack = Color(0xFF070E19)
    val GlassSurface = Color(0xFF141824)
    val GlassFillTop = Color(0x2BFFFFFF)
    val GlassFillBottom = Color(0x12FFFFFF)
    val GlassDarkFillTop = Color(0xD23C5164)
    val GlassDarkFillBottom = Color(0xE10C1420)
    val GlassBorderTop = Color(0x52FFFFFF)
    val GlassBorderMid = Color(0x18FFFFFF)
    val GlassBorderBottom = Color(0x26FFFFFF)
    val FocusedRimTop = Color(0xFAFFFFFF)
    val FocusedRimBottom = Color(0xD9FFFFFF)
    val FocusedPorcelainTop = Color(0xFFFFFFFF)
    val FocusedPorcelainBottom = Color(0xFFE4EDF5)
    val FocusedInk = Color(0xFF0F1B28)
    val FocusedSubInk = Color(0xB30F1B28)
    val TileSlateTop = Color(0xFF283344)
    val TileSlateBottom = Color(0xFF141E2E)
    val HeaderDateText = Color(0xF0FFFFFF)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xCCD5E0ED)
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

    /** SHIELD Cinema crisp deceleration curve: snappy expand, zero overshoot wobble. */
    val ShieldFocusEase = CubicBezierEasing(0.18f, 0.80f, 0.22f, 1.0f)

    fun <T> focusSpring() = spring<T>(
        dampingRatio = 0.82f,
        stiffness = 560f,
    )

    fun <T> focusTween(focused: Boolean): TweenSpec<T> = tween(
        durationMillis = if (focused) 180 else 145,
        easing = ShieldFocusEase,
    )

    val FocusedPorcelainBrush: Brush = Brush.verticalGradient(
        0.0f to TvOsColors.FocusedPorcelainTop,
        1.0f to TvOsColors.FocusedPorcelainBottom,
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
    @Suppress("DEPRECATION")
    private val TightPlatformStyle = PlatformTextStyle(includeFontPadding = false)

    val HeroTitle = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.6).sp,
        color = TvOsColors.TextPrimary,
        platformStyle = TightPlatformStyle,
    )

    val HeroSubtitle = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.1).sp,
        color = TvOsColors.TextSecondary,
        platformStyle = TightPlatformStyle,
    )

    val SectionHeader = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.15).sp,
        color = TvOsColors.TextSecondary,
        platformStyle = TightPlatformStyle,
    )

    val CardLabel = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        letterSpacing = (-0.15).sp,
        color = TvOsColors.TextPrimary,
        platformStyle = TightPlatformStyle,
    )

    val StatusClock = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = (-0.35).sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
        platformStyle = TightPlatformStyle,
    )

    val HeaderDate = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        letterSpacing = (-0.32).sp,
        color = TvOsColors.HeaderDateText,
        shadow = Shadow(
            color = Color(0x88000000),
            offset = Offset(0f, 1.5f),
            blurRadius = 0f,
        ),
        platformStyle = TightPlatformStyle,
    )

    val HeaderClock = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        letterSpacing = (-0.55).sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
        shadow = Shadow(
            color = Color(0x99000000),
            offset = Offset(0f, 1.5f),
            blurRadius = 0f,
        ),
        platformStyle = TightPlatformStyle,
    )

    val DockCaption = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        letterSpacing = (-0.28).sp,
        color = Color.White,
        shadow = Shadow(
            color = Color(0x99000000),
            offset = Offset(0f, 1.5f),
            blurRadius = 0f,
        ),
        platformStyle = TightPlatformStyle,
    )

    val ControlCenterClock = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Light,
        fontSize = 42.sp,
        lineHeight = 46.sp,
        letterSpacing = (-1.0).sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
        platformStyle = TightPlatformStyle,
    )

    val ScreensaverClock = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Thin,
        fontSize = 64.sp,
        lineHeight = 68.sp,
        letterSpacing = (-1.8).sp,
        fontFeatureSettings = "tnum",
        color = TvOsColors.TextPrimary,
        platformStyle = TightPlatformStyle,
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
