package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Text
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens
import dev.xdark.aethertv.ui.theme.TvOsTypography
import kotlinx.coroutines.delay

private val FocusedSheenBrush = Brush.linearGradient(
    0.0f to Color(0x42FFFFFF),
    0.36f to Color(0x14FFFFFF),
    0.65f to Color.Transparent,
    1.0f to Color(0x18FFFFFF),
)

private val FocusedRimBrush = Brush.verticalGradient(
    0.0f to Color(0xD8FFFFFF),
    0.45f to Color(0x52FFFFFF),
    1.0f to Color(0x90FFFFFF),
)

private val UnfocusedRimBrush = Brush.verticalGradient(
    0.0f to Color(0x2EFFFFFF),
    1.0f to Color(0x10FFFFFF),
)

/**
 * 60fps Zero-Recomposition Apple tvOS 27 App Card:
 * - All animated focus values (scale, lift, glow, label fade) are read strictly inside
 *   graphicsLayer / drawBehind / drawWithContent — Compose NEVER recomposes the card during animation.
 * - Eliminates expensive RenderNode Modifier.shadow() on every card; draws soft GPU ambient
 *   halo + specular sheen + dual-lit rim in one lightweight draw pass.
 */
@Composable
fun TvOsAppCard(
    app: LauncherApp,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = TvOsTokens.DockCardWidth,
    cardHeight: Dp = TvOsTokens.DockCardHeight,
    cornerRadius: Dp = TvOsTokens.DockCardCornerRadius,
    showLabel: Boolean = true,
    showLabelOnlyWhenFocused: Boolean = false,
    isMoving: Boolean = false,
) {
    var isFocused by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            longPressTriggered = false
            delay(460L)
            if (isPressed) {
                longPressTriggered = true
                isPressed = false
                onLongPress()
            }
        }
    }

    val density = LocalDensity.current
    val liftTargetPx = with(density) { (if (isMoving) -8 else -4).dp.toPx() }
    val labelOffsetTargetPx = with(density) { 5.dp.toPx() }

    val jiggleAngleState = if (isMoving) {
        val inf = rememberInfiniteTransition(label = "tvosJiggle")
        inf.animateFloat(
            initialValue = -1.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "jiggleRot",
        )
    } else {
        null
    }

    val scaleState = animateFloatAsState(
        targetValue = when {
            isMoving -> 1.15f
            isPressed -> 1.04f
            isFocused -> 1.12f
            else -> 1.0f
        },
        animationSpec = TvOsTokens.focusSpring(),
        label = "cardScale",
    )

    val liftPxState = animateFloatAsState(
        targetValue = if (isFocused || isMoving) liftTargetPx else 0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "cardLift",
    )

    val labelOffsetPxState = animateFloatAsState(
        targetValue = if (isFocused || isMoving) labelOffsetTargetPx else 0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "labelOffset",
    )

    val glowAlphaState = animateFloatAsState(
        targetValue = if (isMoving) 0.72f else if (isFocused) 0.46f else 0f,
        animationSpec = tween(durationMillis = 190),
        label = "glowAlpha",
    )

    val labelAlphaState = animateFloatAsState(
        targetValue = when {
            isFocused -> 1f
            showLabelOnlyWhenFocused -> 0f
            else -> 0.72f
        },
        animationSpec = tween(durationMillis = 160),
        label = "labelAlpha",
    )

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val accentColor = remember(app.accentColor) { Color(app.accentColor) }
    val secondaryColor = remember(app.secondaryColor) { Color(app.secondaryColor) }
    val imageBitmap = app.artworkImage

    val cardBgBrush = remember(secondaryColor) {
        Brush.linearGradient(
            0.0f to secondaryColor,
            1.0f to Color(0xFF0E121D),
        )
    }
    val sideloadBgBrush = remember(accentColor, secondaryColor) {
        Brush.radialGradient(
            colors = listOf(
                accentColor.copy(alpha = 0.55f),
                secondaryColor.copy(alpha = 0.92f),
                Color(0xFF0B0E18),
            ),
            center = Offset(120f, 35f),
            radius = 260f,
        )
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (isFocused || isMoving) 10f else 0f)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (!state.isFocused) {
                    isPressed = false
                } else {
                    onFocused()
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val isOkKey = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOkKey) return@onPreviewKeyEvent false

                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) {
                            isPressed = true
                            longPressTriggered = false
                        } else if (native.isLongPress && isPressed && !longPressTriggered) {
                            longPressTriggered = true
                            isPressed = false
                            onLongPress()
                        }
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val wasPressed = isPressed
                        val wasLong = longPressTriggered
                        isPressed = false
                        longPressTriggered = false
                        if (wasPressed && !wasLong) {
                            onClick()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        Box(
            modifier = Modifier
                .size(width = cardWidth, height = cardHeight)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                    translationY = liftPxState.value
                    rotationZ = jiggleAngleState?.value ?: 0f
                }
                .drawBehind {
                    val glow = glowAlphaState.value
                    if (glow > 0.01f) {
                        val cr = cornerRadius.toPx()
                        // Fast flat-color layered elevation halo (zero per-frame RadialGradient shader on TV GPU)
                        val outer = 10.dp.toPx()
                        drawRoundRect(
                            color = accentColor.copy(alpha = glow * 0.26f),
                            topLeft = Offset(-outer, -outer * 0.35f),
                            size = Size(size.width + outer * 2f, size.height + outer * 1.65f),
                            cornerRadius = CornerRadius(cr + outer),
                        )
                        val inner = 4.dp.toPx()
                        drawRoundRect(
                            color = Color.Black.copy(alpha = glow * 0.65f),
                            topLeft = Offset(-inner, inner * 0.8f),
                            size = Size(size.width + inner * 2f, size.height + inner * 1.4f),
                            cornerRadius = CornerRadius(cr + inner),
                        )
                    }
                }
                .clip(shape)
                .background(cardBgBrush)
                .drawWithContent {
                    drawContent()
                    val cr = CornerRadius(cornerRadius.toPx())
                    if (isFocused || isMoving) {
                        drawRect(brush = FocusedSheenBrush)
                    }
                    val strokePx = (if (isMoving) 2.5.dp else if (isFocused) 1.5.dp else 0.75.dp).toPx()
                    if (isMoving) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(strokePx / 2f, strokePx / 2f),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = cr,
                            style = Stroke(width = strokePx),
                        )
                    } else {
                        drawRoundRect(
                            brush = if (isFocused) FocusedRimBrush else UnfocusedRimBrush,
                            topLeft = Offset(strokePx / 2f, strokePx / 2f),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = cr,
                            style = Stroke(width = strokePx),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (imageBitmap != null && app.isTvBanner) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = app.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(sideloadBgBrush),
                    contentAlignment = Alignment.Center,
                ) {
                    if (imageBitmap != null) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = app.label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Text(
                            text = app.label.take(2).uppercase(),
                            style = TvOsTypography.HeroTitle,
                        )
                    }
                }
            }

            if (isMoving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f)),
                ) {
                    Text(
                        text = "◀",
                        color = Color.White,
                        style = TvOsTypography.CardLabel,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                    Text(
                        text = "▶",
                        color = Color.White,
                        style = TvOsTypography.CardLabel,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }

        if (showLabel) {
            Spacer(modifier = Modifier.height(7.dp))
            Text(
                text = app.label,
                color = TvOsColors.TextPrimary,
                style = TvOsTypography.CardLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .width(cardWidth + 8.dp)
                    .graphicsLayer {
                        alpha = labelAlphaState.value
                        translationY = labelOffsetPxState.value
                    },
            )
        }
    }
}
