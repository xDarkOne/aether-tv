package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import dev.xdark.aethertv.data.AerialVideo
import dev.xdark.aethertv.data.BingWallpaper
import dev.xdark.aethertv.data.CinemaScene
import dev.xdark.aethertv.model.NowPlayingInfo
import dev.xdark.aethertv.model.WallpaperPreset
import dev.xdark.aethertv.model.WeatherInfo
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTypography

@Composable
fun AmbientScreensaver(
    visible: Boolean,
    preset: WallpaperPreset,
    bingWallpaper: BingWallpaper?,
    cinemaScene: CinemaScene? = null,
    useAerialVideo: Boolean,
    aerialVideo: AerialVideo?,
    aerialAutoRotateMinutes: Int,
    timeText: String,
    dateText: String,
    caption: String,
    weather: WeatherInfo?,
    nowPlaying: NowPlayingInfo?,
    onCycleAerialVideo: () -> Unit,
    onAdvanceCinemaScene: (() -> Unit)? = null,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onDismiss: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusRequester = remember { FocusRequester() }
    var sawDown by remember(visible) { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (visible) {
            delay(40L)
            runCatching { focusRequester.requestFocus() }
        }
    }

    // Lifecycle-gated auto-rotate so backgrounded screensaver never starts 4K decoding while another app is active
    LaunchedEffect(lifecycleOwner, visible, useAerialVideo, aerialAutoRotateMinutes, aerialVideo?.id) {
        if (visible && useAerialVideo && aerialAutoRotateMinutes > 0) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(aerialAutoRotateMinutes * 60_000L)
                onCycleAerialVideo()
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(500)),
        exit = fadeOut(tween(260)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                        if (native.action == AndroidKeyEvent.ACTION_UP) onPlayPause()
                        return@onPreviewKeyEvent true
                    }
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_NEXT) {
                        if (native.action == AndroidKeyEvent.ACTION_UP) onSkipNext()
                        return@onPreviewKeyEvent true
                    }
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT && useAerialVideo) {
                        if (native.action == AndroidKeyEvent.ACTION_UP) onCycleAerialVideo()
                        return@onPreviewKeyEvent true
                    }
                    when (native.action) {
                        AndroidKeyEvent.ACTION_DOWN -> {
                            sawDown = true
                            true
                        }
                        AndroidKeyEvent.ACTION_UP -> {
                            if (sawDown) {
                                sawDown = false
                                onDismiss()
                            }
                            true
                        }
                        else -> true
                    }
                },
        ) {
            BackdropLayer(
                preset = when {
                    useAerialVideo && aerialVideo != null -> WallpaperPreset.AERIAL_VIDEO
                    preset == WallpaperPreset.DYNAMIC_TVOS -> WallpaperPreset.AERIAL_BING
                    else -> preset
                },
                bingWallpaper = bingWallpaper,
                cinemaScene = cinemaScene,
                onAdvanceCinemaScene = onAdvanceCinemaScene,
                focusedApp = null,
                focusedAccentColor = Color.Transparent,
                focusedInDock = false,
                isScrolledIntoGrid = false,
                dimForOverlay = false,
                enableDrift = true,
                aerialVideoUri = aerialVideo?.uri,
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.62f to Color.Transparent,
                            1.0f to Color(0xAA04060A),
                        ),
                    ),
            )

            // Bottom-left Apple TV clock + date + weather
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 52.dp, bottom = 46.dp),
            ) {
                Text(
                    text = timeText,
                    style = TvOsTypography.ScreensaverClock,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = dateText,
                        style = TvOsTypography.HeroSubtitle.copy(
                            fontSize = 16.sp,
                            color = TvOsColors.TextPrimary.copy(alpha = 0.86f),
                        ),
                    )
                    weather?.let { w ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            TvOsIcon(symbol = TvOsSymbol.Cloud, tint = Color.White, size = 14.dp)
                            Text(
                                text = "${w.tempCelsius}° · ${w.conditionText}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.92f),
                            )
                        }
                    }
                }
                val displayCaption = if (useAerialVideo && aerialVideo != null) {
                    "${aerialVideo.title} · ${aerialVideo.location}  (▶ — следующий полёт)"
                } else {
                    caption
                }
                if (displayCaption.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = displayCaption,
                        style = TvOsTypography.CardLabel.copy(
                            fontSize = 12.sp,
                            color = TvOsColors.TextSecondary.copy(alpha = 0.72f),
                        ),
                    )
                }
            }

            // Bottom-right subtle Now Playing glass card (Monet best practice)
            nowPlaying?.let { np ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 52.dp, bottom = 50.dp)
                        .widthIn(max = 320.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0x880B0F18))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(22.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    TvOsIcon(
                        symbol = if (np.isPlaying) TvOsSymbol.Pause else TvOsSymbol.Play,
                        tint = Color.White,
                        size = 18.dp,
                    )
                    Column {
                        Text(
                            text = np.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        np.artist?.let { artist ->
                            Text(
                                text = artist,
                                fontSize = 11.sp,
                                color = TvOsColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
