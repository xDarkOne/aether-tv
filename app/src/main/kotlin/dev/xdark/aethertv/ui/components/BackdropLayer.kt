package dev.xdark.aethertv.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import android.net.Uri
import dev.xdark.aethertv.data.BingWallpaper
import dev.xdark.aethertv.data.CinemaScene
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.model.WallpaperPreset
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTypography
import java.io.File
import kotlin.math.roundToInt

private val DynamicBaseBrush = Brush.verticalGradient(
    0.0f to Color(0xFF14161D),
    0.55f to Color(0xFF11131A),
    1.0f to Color(0xFF0B0C10),
)

private val HeroBannerSheenBrush = Brush.linearGradient(
    0.0f to Color(0x28FFFFFF),
    0.45f to Color.Transparent,
    1.0f to Color(0x14000000),
)

private val ShieldHeaderEdgeOnlyColors = listOf(Color(0x4D041023), Color(0x00041023))
private val ShieldHeaderMergedColors = listOf(Color(0x63051120), Color(0x00051120))
private val ShieldDockBottomEdgeStops = arrayOf(
    0.00f to Color(0x00020712),
    0.35f to Color(0x48020712),
    1.00f to Color(0xD4030611),
)

internal data class EffectiveBackdropState(
    val preset: WallpaperPreset,
    val aerialVideoUri: String?,
    val cinemaScene: CinemaScene?,
    val isScrolledIntoGrid: Boolean,
    val dimForOverlay: Boolean,
    val enableDrift: Boolean,
    val suppressBrandHero: Boolean,
    val pauseVideo: Boolean,
)

/**
 * Resolves the single shared BackdropLayer configuration for Home and AmbientScreensaver.
 * Keeping one BackdropLayer alive across screensaver open/dismiss guarantees the active
 * Aerial/Cinema ExoPlayer and SurfaceView/TextureView are never torn down or recreated.
 */
internal fun resolveEffectiveBackdrop(
    wallpaperPreset: WallpaperPreset,
    activeAerialVideoUri: String?,
    activeCinemaScene: CinemaScene?,
    isScreensaverOpen: Boolean,
    useAerialVideoScreensaver: Boolean,
    isScrolledIntoGrid: Boolean,
    hasAnyModalOpen: Boolean,
    isControlCenterOpen: Boolean,
    hasActiveTopShelf: Boolean,
): EffectiveBackdropState {
    if (isScreensaverOpen) {
        val screensaverPreset = when {
            useAerialVideoScreensaver && !activeAerialVideoUri.isNullOrBlank() -> WallpaperPreset.AERIAL_VIDEO
            wallpaperPreset == WallpaperPreset.DYNAMIC_TVOS -> WallpaperPreset.AERIAL_BING
            else -> wallpaperPreset
        }
        return EffectiveBackdropState(
            preset = screensaverPreset,
            aerialVideoUri = activeAerialVideoUri,
            cinemaScene = activeCinemaScene,
            isScrolledIntoGrid = false,
            dimForOverlay = false,
            enableDrift = true,
            suppressBrandHero = true,
            pauseVideo = false,
        )
    }
    return EffectiveBackdropState(
        preset = wallpaperPreset,
        aerialVideoUri = activeAerialVideoUri,
        cinemaScene = activeCinemaScene,
        isScrolledIntoGrid = isScrolledIntoGrid,
        dimForOverlay = hasAnyModalOpen && !isControlCenterOpen,
        enableDrift = false,
        suppressBrandHero = hasActiveTopShelf,
        pauseVideo = hasActiveTopShelf || hasAnyModalOpen,
    )
}

/**
 * Zero-recomposition-per-frame atmospheric backdrop:
 * - On Home, enableDrift=false prevents continuous 60Hz full-screen GPU redraws while browsing.
 * - On AmbientScreensaver, enableDrift=true runs silky Ken Burns strictly in graphicsLayer/draw phase.
 * - All animated states (blurBlend, scrimAlpha, ambientAccent) are read exclusively inside
 *   graphicsLayer / drawBehind / Canvas so Compose skips composition on every animation frame.
 */
@Composable
fun BackdropLayer(
    preset: WallpaperPreset,
    bingWallpaper: BingWallpaper?,
    focusedApp: LauncherApp?,
    focusedAccentColor: Color,
    focusedInDock: Boolean,
    isScrolledIntoGrid: Boolean,
    dimForOverlay: Boolean,
    modifier: Modifier = Modifier,
    enableDrift: Boolean = false,
    aerialVideoUri: String? = null,
    cinemaScene: CinemaScene? = null,
    onAdvanceCinemaScene: (() -> Unit)? = null,
    suppressBrandHero: Boolean = false,
    pauseVideo: Boolean = false,
) {
    val driftState: State<Float> = if (enableDrift) {
        val infinite = rememberInfiniteTransition(label = "backdropDrift")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 28_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "kenBurns",
        )
    } else {
        remember { mutableFloatStateOf(0.5f) }
    }

    val blurBlendState = animateFloatAsState(
        targetValue = when {
            dimForOverlay -> 0.92f
            isScrolledIntoGrid -> 0.86f
            else -> 0f
        },
        animationSpec = tween(durationMillis = 320),
        label = "blurBlend",
    )

    val scrimAlphaState = animateFloatAsState(
        targetValue = when {
            dimForOverlay -> 0.44f
            isScrolledIntoGrid -> 0.62f
            else -> 0f
        },
        animationSpec = tween(durationMillis = 300),
        label = "scrimAlpha",
    )

    val animatedAccentState: State<Color> = if (preset == WallpaperPreset.DYNAMIC_TVOS) {
        animateColorAsState(
            targetValue = focusedAccentColor,
            animationSpec = tween(durationMillis = 420),
            label = "ambientAccent",
        )
    } else {
        remember { mutableStateOf(Color.Transparent) }
    }

    val animatedSecondaryState: State<Color> = if (preset == WallpaperPreset.DYNAMIC_TVOS) {
        animateColorAsState(
            targetValue = focusedApp?.let { Color(it.secondaryColor) } ?: Color(0xFF141C2E),
            animationSpec = tween(durationMillis = 420),
            label = "ambientSecondary",
        )
    } else {
        remember { mutableStateOf(Color.Transparent) }
    }
    var videoFullyOpaque by remember(preset) { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            preset == WallpaperPreset.DYNAMIC_TVOS -> {
                DynamicTvOsTopShelfStage(
                    focusedApp = focusedApp,
                    accentColorState = animatedAccentState,
                    secondaryColorState = animatedSecondaryState,
                    driftState = driftState,
                    showHero = focusedInDock && !isScrolledIntoGrid && !suppressBrandHero,
                    isScrolledIntoGrid = isScrolledIntoGrid,
                )
            }

            preset == WallpaperPreset.AERIAL_VIDEO && !aerialVideoUri.isNullOrBlank() -> {
                AerialVideoSurface(
                    uri = aerialVideoUri,
                    active = !dimForOverlay && !isScrolledIntoGrid && !pauseVideo,
                    onVideoOpaqueChanged = { videoFullyOpaque = it },
                    modifier = Modifier.fillMaxSize(),
                )
                // Never flash an unrelated Bing stock photo on top of Aerial video mode:
                // AerialVideoSurface holds the last video frame / cached video poster itself,
                // and only before any video frame is ever available we show a calm dark night backdrop.
                if (!videoFullyOpaque) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF070C1A)),
                    )
                }
            }

            preset == WallpaperPreset.CINEMA_SCENES && cinemaScene != null -> {
                // Keep crisp Bing/fallback photo underneath so transitions between clips never flash black
                val fallbackImg = cinemaScene.wallpaper?.crispImage ?: bingWallpaper?.crispImage
                if (fallbackImg != null && !(cinemaScene.isVideo && videoFullyOpaque)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val dst = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                        drawImage(image = fallbackImg, dstSize = dst)
                    }
                }
                if (cinemaScene.isVideo) {
                    AerialVideoSurface(
                        uri = Uri.fromFile(File(cinemaScene.localFilePath)).toString(),
                        active = !dimForOverlay && !isScrolledIntoGrid && !pauseVideo,
                        pictureHeightFraction = cinemaScene.pictureHeightFraction,
                        loopSingle = false,
                        onVideoEnded = onAdvanceCinemaScene,
                        onVideoOpaqueChanged = { videoFullyOpaque = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (cinemaScene.wallpaper != null) {
                    AnimatedContent(
                        targetState = cinemaScene,
                        transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(240)) },
                        label = "cinemaStillCrossfade",
                    ) { scene ->
                        val wp = scene.wallpaper
                        if (wp != null) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        if (enableDrift) {
                                            val d = driftState.value
                                            val s = 1.0f + d * 0.045f
                                            scaleX = s
                                            scaleY = s
                                            translationX = (d - 0.5f) * 18f
                                        }
                                    },
                            ) {
                                val dst = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                                val blurA = blurBlendState.value
                                if (blurA < 0.99f) {
                                    drawImage(image = wp.crispImage, dstSize = dst)
                                }
                                if (blurA > 0.01f) {
                                    drawImage(image = wp.blurredImage, dstSize = dst, alpha = blurA)
                                }
                            }
                        }
                    }
                }
            }

            preset == WallpaperPreset.AERIAL_BING && bingWallpaper != null -> {
                // Single-pass 60fps GPU backdrop:
                // - Crisp RGB_565 wallpaper already has cinematic vignette pre-baked (1 opaque pass!)
                // - Blurred overlay is ONLY drawn when blurBlend > 0.01 (0 cost in Dock!)
                // - Flat scrim is ONLY drawn when scrim > 0.01 (0 cost in Dock!)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (enableDrift) {
                                val d = driftState.value
                                val s = 1.0f + d * 0.045f
                                scaleX = s
                                scaleY = s
                                translationX = (d - 0.5f) * 18f
                            }
                        },
                ) {
                    val dst = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                    val blurA = blurBlendState.value
                    if (blurA < 0.99f) {
                        drawImage(
                            image = bingWallpaper.crispImage,
                            dstSize = dst,
                        )
                    }
                    if (blurA > 0.01f) {
                        drawImage(
                            image = bingWallpaper.blurredImage,
                            dstSize = dst,
                            alpha = blurA,
                        )
                    }
                    val scrim = scrimAlphaState.value
                    if (scrim > 0.01f) {
                        drawRect(color = Color(0xFF0A0B0E).copy(alpha = scrim))
                    }
                }
            }

            else -> {
                val effectivePreset = if (preset == WallpaperPreset.AERIAL_BING || preset == WallpaperPreset.CINEMA_SCENES) {
                    WallpaperPreset.TAHOE_TWILIGHT
                } else {
                    preset
                }
                ProceduralAerialCanvas(
                    preset = effectivePreset,
                    driftState = driftState,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Scrim pass ONLY for non-Bing presets (Bing handles its own scrim inside the single Canvas pass!)
        val isBingHandled = preset == WallpaperPreset.AERIAL_BING && bingWallpaper != null
        val scrimCache = remember {
            object {
                var lastH = -1f
                var topMerged: Brush? = null
                var topEdgeOnly: Brush? = null
                var bottomEdge: Brush? = null
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    // Compact edge-only cinema scrims: shade ONLY top 22% and bottom 28% (zero overdraw in middle 50%)
                    if (preset != WallpaperPreset.DYNAMIC_TVOS) {
                        val topH = size.height * 0.22f
                        val botY = size.height * 0.68f
                        if (scrimCache.lastH != size.height) {
                            scrimCache.lastH = size.height
                            scrimCache.topMerged = Brush.verticalGradient(
                                colors = ShieldHeaderMergedColors,
                                startY = 0f,
                                endY = topH,
                            )
                            scrimCache.topEdgeOnly = Brush.verticalGradient(
                                colors = ShieldHeaderEdgeOnlyColors,
                                startY = 0f,
                                endY = topH,
                            )
                            scrimCache.bottomEdge = Brush.verticalGradient(
                                colorStops = ShieldDockBottomEdgeStops,
                                startY = botY,
                                endY = size.height,
                            )
                        }
                        if (!isBingHandled) {
                            drawRect(
                                brush = scrimCache.topMerged!!,
                                topLeft = Offset.Zero,
                                size = Size(size.width, topH),
                            )
                            drawRect(
                                brush = scrimCache.bottomEdge!!,
                                topLeft = Offset(0f, botY),
                                size = Size(size.width, size.height - botY),
                            )
                        } else {
                            drawRect(
                                brush = scrimCache.topEdgeOnly!!,
                                topLeft = Offset.Zero,
                                size = Size(size.width, topH),
                            )
                        }
                    }
                    if (!isBingHandled) {
                        val scrim = scrimAlphaState.value
                        if (scrim > 0.01f) {
                            drawRect(color = Color(0xFF0A0B0E).copy(alpha = scrim))
                        }
                    }
                },
        )
    }
}

@Composable
private fun DynamicTvOsTopShelfStage(
    focusedApp: LauncherApp?,
    accentColorState: State<Color>,
    secondaryColorState: State<Color>,
    driftState: State<Float>,
    showHero: Boolean,
    isScrolledIntoGrid: Boolean,
) {
    val heroAlphaState = animateFloatAsState(
        targetValue = if (showHero) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "dynamicHeroAlpha",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val drift = driftState.value
            val accentColor = accentColorState.value
            val secondaryColor = secondaryColorState.value

            drawRect(brush = DynamicBaseBrush)

            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isScrolledIntoGrid) 0.14f else 0.34f),
                        secondaryColor.copy(alpha = if (isScrolledIntoGrid) 0.12f else 0.28f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.48f + (drift - 0.5f) * 0.08f), h * 0.34f),
                    radius = w * 0.62f,
                ),
            )

            if (!isScrolledIntoGrid) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.40f),
                            accentColor.copy(alpha = 0.14f),
                            Color.Transparent,
                        ),
                        center = Offset(w * (0.28f + drift * 0.44f), h * 0.80f),
                        radius = w * 0.44f,
                    ),
                )

                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            secondaryColor.copy(alpha = 0.48f),
                            Color.Transparent,
                        ),
                        center = Offset(w * (0.76f - drift * 0.32f), h * 0.78f),
                        radius = w * 0.46f,
                    ),
                )
            }
        }

        if (focusedApp != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(352.dp)
                    .padding(top = 24.dp)
                    .graphicsLayer { alpha = heroAlphaState.value },
            ) {
                AnimatedContent(
                    targetState = focusedApp,
                    transitionSpec = {
                        fadeIn(tween(260)) togetherWith fadeOut(tween(140))
                    },
                    label = "topShelfBrandHero",
                ) { app ->
                    val bmp = app.artworkImage
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (bmp != null && app.isTvBanner) {
                            Box(
                                modifier = Modifier
                                    .size(width = 276.dp, height = 155.dp)
                                    .clip(RoundedCornerShape(28.dp)),
                            ) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = app.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(HeroBannerSheenBrush),
                                )
                            }
                        } else if (bmp != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(132.dp)
                                    .clip(RoundedCornerShape(30.dp))
                                    .background(Color(app.secondaryColor)),
                            ) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = app.label,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(92.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = app.label,
                            color = TvOsColors.TextPrimary.copy(alpha = 0.92f),
                            style = TvOsTypography.HeroTitle.copy(
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = (-0.2).sp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProceduralAerialCanvas(
    preset: WallpaperPreset,
    driftState: State<Float>,
    modifier: Modifier = Modifier,
) {
    val palette = remember(preset) {
        when (preset) {
            WallpaperPreset.TAHOE_TWILIGHT,
            WallpaperPreset.AERIAL_BING,
            WallpaperPreset.AERIAL_VIDEO,
            WallpaperPreset.CINEMA_SCENES,
            WallpaperPreset.DYNAMIC_TVOS,
            -> listOf(
                Color(0xFF070C1A),
                Color(0xFF102042),
                Color(0xFF28467A),
                Color(0xFF7D5348),
                Color(0xFF0A1020),
            )
            WallpaperPreset.DEEP_AURORA -> listOf(
                Color(0xFF050B12),
                Color(0xFF0A2430),
                Color(0xFF145C5A),
                Color(0xFF2B3B78),
                Color(0xFF060B14),
            )
            WallpaperPreset.MIDNIGHT_DUNE -> listOf(
                Color(0xFF0C0807),
                Color(0xFF261712),
                Color(0xFF6B3A24),
                Color(0xFF34223A),
                Color(0xFF09070B),
            )
            WallpaperPreset.OBSIDIAN_OCEAN -> listOf(
                Color(0xFF050811),
                Color(0xFF0D1D36),
                Color(0xFF1C4E78),
                Color(0xFF172D4D),
                Color(0xFF05070E),
            )
        }
    }

    val baseBrush = remember(palette) {
        Brush.verticalGradient(
            0.0f to palette[0],
            0.55f to palette[1],
            1.0f to palette[4],
        )
    }
    val horizonBrush = remember(palette) {
        Brush.horizontalGradient(
            0.0f to Color.Transparent,
            0.5f to palette[2].copy(alpha = 0.12f),
            1.0f to Color.Transparent,
        )
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val drift = driftState.value

        drawRect(brush = baseBrush)

        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette[2].copy(alpha = 0.78f),
                    palette[2].copy(alpha = 0.24f),
                    Color.Transparent,
                ),
                center = Offset(w * (0.28f + drift * 0.14f), h * (0.26f + drift * 0.05f)),
                radius = w * 0.68f,
            ),
        )

        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette[3].copy(alpha = 0.62f),
                    palette[3].copy(alpha = 0.18f),
                    Color.Transparent,
                ),
                center = Offset(w * (0.78f - drift * 0.12f), h * (0.42f - drift * 0.06f)),
                radius = w * 0.58f,
            ),
        )

        drawRect(
            brush = horizonBrush,
            topLeft = Offset(0f, h * 0.34f),
            size = Size(w, h * 0.24f),
        )
    }
}
