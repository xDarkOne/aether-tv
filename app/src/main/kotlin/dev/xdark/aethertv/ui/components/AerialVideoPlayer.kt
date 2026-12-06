package dev.xdark.aethertv.ui.components

import android.graphics.Matrix
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.xdark.aethertv.data.AerialVideoCache
import kotlinx.coroutines.delay

/**
 * Hardware-accelerated Apple TV Aerial slow-motion video surface powered by Media3 ExoPlayer
 * rendered onto a TextureView (so it composes cleanly underneath Compose Liquid Glass overlays
 * and never punches a black SurfaceView hole while buffering).
 *
 * Key stability guarantees:
 * - Single non-keyed `firstFrameReady` state so Player.Listener never writes to a stale state
 *   object when switching between Aerial videos.
 * - Extended HTTP connect/read timeouts + cross-protocol redirects + automatic retry on transient error.
 */
@OptIn(UnstableApi::class)
@Composable
fun AerialVideoSurface(
    uri: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeRef by rememberUpdatedState(active)
    val uriRef by rememberUpdatedState(uri)
    var firstFrameReady by remember { mutableStateOf(false) }
    var retryToken by remember { mutableIntStateOf(0) }
    var retryCount by remember { mutableIntStateOf(0) }
    var textureRef by remember { mutableStateOf<TextureView?>(null) }

    val videoAlphaState = animateFloatAsState(
        targetValue = if (firstFrameReady) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "aerialVideoFade",
    )

    val player = remember(context) {
        val dataSourceFactory = AerialVideoCache.buildDataSourceFactory(context)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0f
                playWhenReady = true
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameReady = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && player.videoSize.width > 0) {
                    firstFrameReady = true
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val tv = textureRef ?: return
                applyCenterCropTransform(tv, videoSize.width, videoSize.height)
            }

            override fun onPlayerError(error: PlaybackException) {
                firstFrameReady = false
                if (retryCount < 2) {
                    retryCount++
                    retryToken++
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(textureRef)
            player.release()
        }
    }

    LaunchedEffect(uri) {
        retryCount = 0
        retryToken = 0
    }

    LaunchedEffect(uri, retryToken) {
        if (retryToken > 0) {
            delay(1_200L)
        }
        val resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        firstFrameReady = false
        player.stop()
        player.clearMediaItems()
        if (!resumed) return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        val shouldPlay = activeRef && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        player.playWhenReady = shouldPlay
        if (shouldPlay) player.play()
    }

    LaunchedEffect(active) {
        val resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val shouldPlay = active && resumed
        player.playWhenReady = shouldPlay
        if (shouldPlay) {
            if (player.mediaItemCount == 0) {
                player.setMediaItem(MediaItem.fromUri(uriRef))
            }
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        } else {
            player.pause()
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                // Release hardware 4K MediaCodec & buffers on ON_STOP so foreground players (Kodi/LAMPA/YouTube) aren't starved
                Lifecycle.Event.ON_STOP -> {
                    firstFrameReady = false
                    player.stop()
                    player.clearMediaItems()
                }
                Lifecycle.Event.ON_RESUME -> if (activeRef) {
                    if (player.mediaItemCount == 0) {
                        player.setMediaItem(MediaItem.fromUri(uriRef))
                    }
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.playWhenReady = true
                    player.play()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                isOpaque = false
                textureRef = this
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    val vs = player.videoSize
                    if (vs.width > 0 && vs.height > 0) {
                        applyCenterCropTransform(this, vs.width, vs.height)
                    }
                }
                player.setVideoTextureView(this)
            }
        },
        update = { tv ->
            textureRef = tv
            val vs = player.videoSize
            if (vs.width > 0 && vs.height > 0) {
                applyCenterCropTransform(tv, vs.width, vs.height)
            }
        },
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = videoAlphaState.value },
    )
}

private fun applyCenterCropTransform(tv: TextureView, videoW: Int, videoH: Int) {
    val viewW = tv.width.toFloat()
    val viewH = tv.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoW <= 0 || videoH <= 0) return

    val videoAspect = videoW.toFloat() / videoH.toFloat()
    val viewAspect = viewW / viewH
    val scaleX: Float
    val scaleY: Float
    if (videoAspect > viewAspect) {
        scaleX = videoAspect / viewAspect
        scaleY = 1f
    } else {
        scaleX = 1f
        scaleY = viewAspect / videoAspect
    }
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
    tv.setTransform(matrix)
}
