package dev.xdark.aethertv.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import android.view.SurfaceView
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.xdark.aethertv.data.AerialVideoCache
import dev.xdark.aethertv.platform.DevicePlatform
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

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
    pictureHeightFraction: Float = 1.0f,
    loopSingle: Boolean = true,
    onVideoEnded: (() -> Unit)? = null,
    onVideoOpaqueChanged: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeRef by rememberUpdatedState(active)
    val uriRef by rememberUpdatedState(uri)
    val pictureHeightRef by rememberUpdatedState(pictureHeightFraction)
    val onVideoEndedRef by rememberUpdatedState(onVideoEnded)
    val onVideoOpaqueRef by rememberUpdatedState(onVideoOpaqueChanged)
    var firstFrameReady by remember { mutableStateOf(false) }
    var retryToken by remember { mutableIntStateOf(0) }
    var retryCount by remember { mutableIntStateOf(0) }
    var textureRef by remember { mutableStateOf<TextureView?>(null) }
    var surfaceRef by remember { mutableStateOf<SurfaceView?>(null) }
    // On Hisense Vidda (MT9653/Mali-G52), TextureView costs ~14ms GPU per frame on 1080p60.
    // Use zero-GPU HWC SurfaceView when looping Aerial video (and static cover fades out on top).
    val useHardwareSurface = remember(context, loopSingle) { loopSingle && DevicePlatform.isVidda(context) }
    var holdFrameBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var holdBuffer by remember { mutableStateOf<Bitmap?>(null) }
    val holdAlpha = remember { Animatable(0f) }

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
                repeatMode = if (loopSingle) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
                volume = 0f
                playWhenReady = true
            }
    }

    LaunchedEffect(loopSingle) {
        player.repeatMode = if (loopSingle) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    LaunchedEffect(firstFrameReady) {
        if (firstFrameReady && holdFrameBitmap != null) {
            holdAlpha.animateTo(0f, animationSpec = tween(durationMillis = 220))
            holdFrameBitmap = null
        }
        if (!firstFrameReady) {
            textureRef?.isOpaque = false
            onVideoOpaqueRef?.invoke(false)
        } else {
            if (!useHardwareSurface) {
                // Wait for the 420ms fade-in to complete, then mark TextureView opaque so
                // Mali GPU skips full-screen alpha blending & hidden wallpaper overdraw.
                delay(460L)
            }
            if (firstFrameReady) {
                textureRef?.isOpaque = true
                onVideoOpaqueRef?.invoke(true)
            }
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
                } else if (playbackState == Player.STATE_ENDED) {
                    onVideoEndedRef?.invoke()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val tv = textureRef ?: return
                applyCenterCropTransform(tv, videoSize.width, videoSize.height, pictureHeightRef)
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
            if (useHardwareSurface) {
                player.clearVideoSurfaceView(surfaceRef)
            } else {
                player.clearVideoTextureView(textureRef)
            }
            player.release()
            onVideoOpaqueRef?.invoke(false)
            holdBuffer?.let { if (!it.isRecycled) it.recycle() }
            holdBuffer = null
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
        // SHIELD-style freeze-frame capture: keep the last rendered video frame visible while the next clip prepares
        val tv = textureRef
        if (!loopSingle && firstFrameReady && tv != null && tv.isAvailable) {
            val buf = holdBuffer?.takeIf { !it.isRecycled } ?: Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).also {
                holdBuffer = it
            }
            val snap = runCatching { tv.getBitmap(buf) }.getOrNull()
            if (snap != null) {
                holdFrameBitmap = snap.asImageBitmap()
                holdAlpha.snapTo(1f)
            }
        }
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

    Box(modifier = modifier.fillMaxSize()) {
        if (useHardwareSurface) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        surfaceRef = this
                        player.setVideoSurfaceView(this)
                    }
                },
                update = { sv ->
                    surfaceRef = sv
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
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
                                applyCenterCropTransform(this, vs.width, vs.height, pictureHeightRef)
                            }
                        }
                        player.setVideoTextureView(this)
                    }
                },
                update = { tv ->
                    textureRef = tv
                    val vs = player.videoSize
                    if (vs.width > 0 && vs.height > 0) {
                        applyCenterCropTransform(tv, vs.width, vs.height, pictureHeightRef)
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (holdFrameBitmap != null) 1f else videoAlphaState.value
                    },
            )
        }

        val frozen = holdFrameBitmap
        if (frozen != null) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = holdAlpha.value },
            ) {
                drawImage(
                    image = frozen,
                    dstSize = IntSize(
                        size.width.roundToInt().coerceAtLeast(1),
                        size.height.roundToInt().coerceAtLeast(1),
                    ),
                )
            }
        }
    }
}

private fun applyCenterCropTransform(
    tv: TextureView,
    videoW: Int,
    videoH: Int,
    pictureHeightFraction: Float = 1.0f,
) {
    val viewW = tv.width.toFloat()
    val viewH = tv.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoW <= 0 || videoH <= 0) return

    val videoAspect = videoW.toFloat() / videoH.toFloat()
    val viewAspect = viewW / viewH
    val safeFraction = pictureHeightFraction.coerceIn(0.62f, 1.0f)
    val scaleX: Float
    val scaleY: Float
    if (videoAspect > viewAspect) {
        val zoom = maxOf(1f, 1f / safeFraction)
        scaleX = (videoAspect / viewAspect) * zoom
        scaleY = zoom
    } else {
        val baseY = viewAspect / videoAspect
        val zoom = maxOf(baseY, 1f / safeFraction)
        scaleX = (videoAspect / viewAspect) * zoom
        scaleY = zoom
    }
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
    tv.setTransform(matrix)
}
