package dev.xdark.aethertv.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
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
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    var resumeHoldBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var resumeHoldUri by remember { mutableStateOf<String?>(null) }
    var resumeHoldBuffer by remember { mutableStateOf<Bitmap?>(null) }
    var lastPlaybackPositionMs by remember { mutableStateOf(0L) }
    val holdAlpha = remember { Animatable(0f) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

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

    LaunchedEffect(firstFrameReady, holdFrameBitmap, resumeHoldBitmap) {
        if (firstFrameReady && holdFrameBitmap != null) {
            holdAlpha.animateTo(0f, animationSpec = tween(durationMillis = 220))
            holdFrameBitmap = null
        }
        if (!firstFrameReady) {
            textureRef?.isOpaque = false
            // Keep BackdropLayer's fallback hidden while we hold a frozen video frame or cached poster
            onVideoOpaqueRef?.invoke(holdFrameBitmap != null || resumeHoldBitmap != null)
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

    // Load cached video poster frame (or extract once on IO) so returning from full-screen apps
    // or cold-launching never flashes an unrelated static Bing wallpaper.
    LaunchedEffect(uri, firstFrameReady) {
        if (resumeHoldUri == uri && resumeHoldBitmap != null) return@LaunchedEffect
        val posterFile = aerialPosterFile(context, uri)
        val cached = withContext(Dispatchers.IO) {
            if (posterFile.isFile && posterFile.length() > 1024L) {
                runCatching { BitmapFactory.decodeFile(posterFile.absolutePath)?.asImageBitmap() }.getOrNull()
            } else {
                null
            }
        }
        if (cached != null) {
            resumeHoldBitmap = cached
            resumeHoldUri = uri
            return@LaunchedEffect
        }
        if (!firstFrameReady) return@LaunchedEffect
        // Wait briefly for hardware decoder to present a frame, try fast PixelCopy/TextureView first,
        // then fall back to MediaMetadataRetriever if the HWC plane is protected/unreadable.
        delay(600L)
        if (resumeHoldUri == uri && resumeHoldBitmap != null) return@LaunchedEffect
        var captured: Bitmap? = null
        if (useHardwareSurface) {
            val sv = surfaceRef
            if (sv != null && sv.width > 0 && sv.height > 0 && sv.holder.surface.isValid) {
                val buf = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
                var ok = false
                val latch = java.util.concurrent.CountDownLatch(1)
                runCatching {
                    PixelCopy.request(sv, buf, { res ->
                        ok = (res == PixelCopy.SUCCESS)
                        latch.countDown()
                    }, mainHandler)
                }.onFailure { latch.countDown() }
                withContext(Dispatchers.IO) { latch.await(400L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                if (ok) captured = buf else buf.recycle()
            }
        } else {
            val tv = textureRef
            if (tv != null && tv.isAvailable) {
                val buf = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
                val snap = runCatching { tv.getBitmap(buf) }.getOrNull()
                if (snap != null) captured = snap else buf.recycle()
            }
        }
        if (captured == null) {
            captured = withContext(Dispatchers.IO) { extractVideoPosterBitmap(uri) }
        }
        if (captured != null) {
            val bmp = captured
            resumeHoldBitmap = bmp.asImageBitmap()
            resumeHoldUri = uri
            withContext(Dispatchers.IO) {
                runCatching {
                    posterFile.parentFile?.mkdirs()
                    FileOutputStream(posterFile).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                }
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
            resumeHoldBuffer?.let { if (!it.isRecycled) it.recycle() }
            resumeHoldBuffer = null
            resumeHoldBitmap = null
        }
    }

    LaunchedEffect(uri) {
        retryCount = 0
        retryToken = 0
        lastPlaybackPositionMs = 0L
    }

    LaunchedEffect(uri, retryToken) {
        if (retryToken > 0) {
            delay(1_200L)
        }
        val resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        // Seamless video-to-video freeze frame: keep the last rendered frame visible while the next clip prepares
        // (works for both SurfaceView on Vidda and TextureView, and for both Aerial loops and Cinema Scenes).
        if (firstFrameReady) {
            var snap: ImageBitmap? = null
            val buf = holdBuffer?.takeIf { !it.isRecycled }
                ?: Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).also { holdBuffer = it }
            if (useHardwareSurface) {
                val sv = surfaceRef
                if (sv != null && sv.width > 0 && sv.height > 0 && sv.holder.surface.isValid) {
                    var ok = false
                    val latch = java.util.concurrent.CountDownLatch(1)
                    runCatching {
                        PixelCopy.request(sv, buf, { copyRes ->
                            ok = (copyRes == PixelCopy.SUCCESS)
                            latch.countDown()
                        }, mainHandler)
                    }.onFailure { latch.countDown() }
                    withContext(Dispatchers.IO) { latch.await(160L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                    if (ok && !buf.isRecycled) snap = buf.asImageBitmap()
                }
            } else {
                val tv = textureRef
                if (tv != null && tv.isAvailable) {
                    snap = runCatching { tv.getBitmap(buf)?.asImageBitmap() }.getOrNull()
                }
            }
            val cover = snap ?: resumeHoldBitmap
            if (cover != null) {
                holdFrameBitmap = cover
                holdAlpha.snapTo(1f)
            }
        } else if (holdFrameBitmap == null && resumeHoldBitmap != null) {
            holdFrameBitmap = resumeHoldBitmap
            holdAlpha.snapTo(1f)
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
                Lifecycle.Event.ON_PAUSE -> {
                    val pos = runCatching { player.currentPosition }.getOrDefault(0L)
                    if (pos > 0L) lastPlaybackPositionMs = pos
                    if (firstFrameReady) {
                        val buf = resumeHoldBuffer?.takeIf { !it.isRecycled }
                            ?: Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).also { resumeHoldBuffer = it }
                        if (useHardwareSurface) {
                            val sv = surfaceRef
                            if (sv != null && sv.width > 0 && sv.height > 0 && sv.holder.surface.isValid) {
                                runCatching {
                                    PixelCopy.request(sv, buf, { copyRes ->
                                        if (copyRes == PixelCopy.SUCCESS && !buf.isRecycled) {
                                            resumeHoldBitmap = buf.asImageBitmap()
                                            resumeHoldUri = uriRef
                                        }
                                    }, mainHandler)
                                }
                            }
                        } else {
                            val tv = textureRef
                            if (tv != null && tv.isAvailable) {
                                val snap = runCatching { tv.getBitmap(buf) }.getOrNull()
                                if (snap != null) {
                                    resumeHoldBitmap = snap.asImageBitmap()
                                    resumeHoldUri = uriRef
                                }
                            }
                        }
                    }
                    player.pause()
                }
                // Release hardware 4K MediaCodec & buffers on ON_STOP so foreground players (Kodi/LAMPA/YouTube) aren't starved
                Lifecycle.Event.ON_STOP -> {
                    firstFrameReady = false
                    player.stop()
                    player.clearMediaItems()
                }
                Lifecycle.Event.ON_RESUME -> if (activeRef) {
                    if (player.mediaItemCount == 0) {
                        player.setMediaItem(MediaItem.fromUri(uriRef))
                        if (lastPlaybackPositionMs > 0L) {
                            player.seekTo(lastPlaybackPositionMs)
                        }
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

        val resumeFrozen = resumeHoldBitmap
        if (resumeFrozen != null && holdFrameBitmap == null && !firstFrameReady) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawImage(
                    image = resumeFrozen,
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

private fun aerialPosterFile(context: android.content.Context, uri: String): File {
    val key = uri.hashCode().toUInt().toString(16)
    return File(File(context.cacheDir, "aerial_posters"), "poster_$key.jpg")
}

private fun extractVideoPosterBitmap(uri: String): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        if (uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true)) {
            retriever.setDataSource(uri, emptyMap())
        } else {
            retriever.setDataSource(uri.removePrefix("file://"))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 540)
        } else {
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}
