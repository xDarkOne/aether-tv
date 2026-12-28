package dev.xdark.aethertv.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.xdark.aethertv.model.GlassStyle
import kotlin.math.roundToInt

val LocalGlassStyle = compositionLocalOf { GlassStyle.LIQUID }

private class BoundsHolder {
    var rect: Rect = Rect.Zero
}

// SHIELD-calibrated luminous rim: crisp top highlight + consistent glass edge all around
private val LiquidRimBrush = Brush.verticalGradient(
    0.0f to Color(0x88FFFFFF),
    0.22f to Color(0x52FFFFFF),
    0.78f to Color(0x46FFFFFF),
    1.0f to Color(0x6CFFFFFF),
)

/**
 * High-performance single-pass Apple tvOS 26/27 Liquid Glass surface tuned for locked 60fps
 * on Android 11 (API 30) TV GPUs (MT9653/Mali-G52):
 * - Zero recompositions on scroll (bounds stored in a non-state holder read only in drawBehind)
 * - Zero nested Box layers or expensive RenderNode cast shadows
 * - Single drawBehind pass: optical blurred wallpaper slice + depth tint + specular frost
 */
@Composable
fun LiquidGlassPanel(
    shape: Shape,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    modifier: Modifier = Modifier,
    darkTintAlpha: Float = 0.24f,
    frostAlpha: Float = 0.18f,
    shadowElevation: Dp = 0.dp,
    borderWidth: Dp = 1.25.dp,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val glassStyle = LocalGlassStyle.current
    val effectiveDark = when (glassStyle) {
        GlassStyle.LIQUID -> darkTintAlpha
        GlassStyle.FROSTED -> (darkTintAlpha + 0.18f).coerceAtMost(0.86f)
        GlassStyle.TINTED -> (darkTintAlpha + 0.42f).coerceAtMost(0.94f)
    }
    val effectiveFrost = when (glassStyle) {
        GlassStyle.LIQUID -> frostAlpha
        GlassStyle.FROSTED -> (frostAlpha * 1.15f).coerceAtMost(0.36f)
        GlassStyle.TINTED -> (frostAlpha * 0.45f)
    }

    val boundsHolder = remember { BoundsHolder() }
    // Single merged sapphire-slate glass gradient (SHIELD optical tone + 3-stop cool frost in 1 GPU pass)
    val combinedGlassBrush = remember(effectiveDark, effectiveFrost) {
        val topDark = (effectiveDark * 0.78f).coerceIn(0f, 0.88f)
        val midDark = (effectiveDark * 0.92f).coerceIn(0f, 0.92f)
        val botDark = (effectiveDark * 1.04f).coerceIn(0f, 0.95f)
        val topSpec = (effectiveFrost * 1.12f).coerceIn(0f, 0.38f)
        val midSpec = (effectiveFrost * 0.34f).coerceIn(0f, 0.16f)
        val botSpec = (effectiveFrost * 0.72f).coerceIn(0f, 0.28f)
        Brush.verticalGradient(
            0.0f to blendOver(Color.White.copy(alpha = topSpec), Color(0xFF162432).copy(alpha = topDark)),
            0.43f to blendOver(Color(0xFFC0C7D2).copy(alpha = midSpec), Color(0xFF121E2C).copy(alpha = midDark)),
            1.0f to blendOver(Color(0xFFB7C2D5).copy(alpha = botSpec), Color(0xFF0C1420).copy(alpha = botDark)),
        )
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                boundsHolder.rect = coords.boundsInRoot()
            }
            .clip(shape)
            .drawBehind {
                val bounds = boundsHolder.rect
                // 1. Optical frosted backdrop slice aligned to exact screen coordinates
                if (glassStyle != GlassStyle.TINTED &&
                    blurredBackdrop != null &&
                    rootWidthPx > 1f &&
                    rootHeightPx > 1f &&
                    bounds.width > 1f &&
                    bounds.height > 1f
                ) {
                    val bmpW = blurredBackdrop.width
                    val bmpH = blurredBackdrop.height

                    val normLeft = (bounds.left / rootWidthPx).coerceIn(0f, 0.98f)
                    val normTop = (bounds.top / rootHeightPx).coerceIn(0f, 0.98f)
                    val normRight = (bounds.right / rootWidthPx).coerceIn(normLeft + 0.02f, 1f)
                    val normBottom = (bounds.bottom / rootHeightPx).coerceIn(normTop + 0.02f, 1f)

                    val srcX = (normLeft * bmpW).roundToInt().coerceIn(0, bmpW - 1)
                    val srcY = (normTop * bmpH).roundToInt().coerceIn(0, bmpH - 1)
                    val srcW = ((normRight - normLeft) * bmpW).roundToInt().coerceIn(1, bmpW - srcX)
                    val srcH = ((normBottom - normTop) * bmpH).roundToInt().coerceIn(1, bmpH - srcY)

                    drawImage(
                        image = blurredBackdrop,
                        srcOffset = IntOffset(srcX, srcY),
                        srcSize = IntSize(srcW, srcH),
                        dstSize = IntSize(
                            size.width.roundToInt().coerceAtLeast(1),
                            size.height.roundToInt().coerceAtLeast(1),
                        ),
                    )
                }

                // 2. Single-pass combined depth tint + Liquid Glass specular frost
                drawRect(brush = combinedGlassBrush)
            }
            .border(
                width = borderWidth,
                brush = LiquidRimBrush,
                shape = shape,
            ),
        content = content,
    )
}

private fun blendOver(fg: Color, bg: Color): Color {
    val outA = fg.alpha + bg.alpha * (1f - fg.alpha)
    if (outA <= 0.001f) return Color.Transparent
    val r = (fg.red * fg.alpha + bg.red * bg.alpha * (1f - fg.alpha)) / outA
    val g = (fg.green * fg.alpha + bg.green * bg.alpha * (1f - fg.alpha)) / outA
    val b = (fg.blue * fg.alpha + bg.blue * bg.alpha * (1f - fg.alpha)) / outA
    return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), outA.coerceIn(0f, 1f))
}
