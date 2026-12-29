package dev.xdark.aethertv.vidda

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import dev.xdark.aethertv.R

/**
 * Fullscreen native 4K60 ExoPlayer + SurfaceView Netflix intro rendered in
 * TYPE_ACCESSIBILITY_OVERLAY so Lampa startup ("Поиск зеркал", WebView boot, Home rails)
 * runs completely hidden underneath with zero dropped frames and zero grey placeholder.
 */
@OptIn(UnstableApi::class)
class NetflixIntroOverlay(private val context: Context) {
    companion object {
        private const val TAG = "AetherNetflixIntro"
        private const val LAUNCH_FALLBACK_MS = 450L
        private const val FADE_OUT_MS = 320L
        private const val SAFETY_TIMEOUT_MS = 7200L
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var rootView: FrameLayout? = null
    private var surfaceView: SurfaceView? = null
    private var player: ExoPlayer? = null
    private var dismissing = false
    private var appLaunched = false
    private var safetyRunnable: Runnable? = null
    private var launchRunnable: Runnable? = null

    val isShowing: Boolean get() = rootView != null

    fun playAndLaunch(onLaunchApp: () -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { playAndLaunch(onLaunchApp) }
            return
        }
        dismissImmediate()
        dismissing = false
        appLaunched = false

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 1f
        }
        val surface = SurfaceView(context).apply {
            setZOrderMediaOverlay(true)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER,
            )
        }
        root.addView(surface)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "AetherNetflixIntro"
        }

        val added = runCatching {
            wm.addView(root, lp)
            true
        }.getOrElse { err ->
            Log.w(TAG, "Failed to add intro overlay: ${err.message}")
            false
        }
        if (!added) {
            onLaunchApp()
            return
        }
        rootView = root
        surfaceView = surface

        val triggerLaunch = {
            if (!appLaunched) {
                appLaunched = true
                launchRunnable?.let { handler.removeCallbacks(it) }
                launchRunnable = null
                runCatching { onLaunchApp() }
            }
        }
        val launchTask = Runnable { triggerLaunch() }
        launchRunnable = launchTask
        handler.postDelayed(launchTask, LAUNCH_FALLBACK_MS)

        val timeoutTask = Runnable {
            Log.w(TAG, "Safety timeout reached, fading out intro")
            fadeOutAndDismiss()
        }
        safetyRunnable = timeoutTask
        handler.postDelayed(timeoutTask, SAFETY_TIMEOUT_MS)

        runCatching {
            val exo = ExoPlayer.Builder(context).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    false,
                )
                repeatMode = Player.REPEAT_MODE_OFF
                volume = 1f
                setVideoSurfaceView(surface)
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        Log.i(TAG, "First frame rendered (${videoSize.width}x${videoSize.height})")
                        triggerLaunch()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) {
                            val c = videoDecoderCounters
                            Log.i(
                                TAG,
                                "Intro ended: rendered=${c?.renderedOutputBufferCount ?: -1} dropped=${c?.droppedBufferCount ?: -1}",
                            )
                            fadeOutAndDismiss()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "ExoPlayer error: ${error.errorCodeName}: ${error.message}")
                        fadeOutAndDismiss()
                    }
                })
                val uri = RawResourceDataSource.buildRawResourceUri(R.raw.netflix_intro)
                setMediaItem(MediaItem.fromUri(uri))
                playWhenReady = true
                prepare()
            }
            player = exo
        }.onFailure { err ->
            Log.w(TAG, "Failed to start ExoPlayer: ${err.message}")
            fadeOutAndDismiss()
        }
    }

    private fun fadeOutAndDismiss() {
        if (dismissing) return
        dismissing = true
        val c = player?.videoDecoderCounters
        if (c != null) {
            Log.i(TAG, "Dismiss stats: rendered=${c.renderedOutputBufferCount} dropped=${c.droppedBufferCount}")
        }
        safetyRunnable?.let { handler.removeCallbacks(it) }
        safetyRunnable = null

        // Video ends on pure #000000 black, so hide SurfaceView first and fade the black container cleanly.
        releasePlayer()
        surfaceView?.visibility = View.GONE
        val root = rootView ?: return
        root.animate().cancel()
        root.animate()
            .alpha(0f)
            .setDuration(FADE_OUT_MS)
            .withEndAction { dismissImmediate() }
            .start()
    }

    private fun releasePlayer() {
        val p = player ?: return
        player = null
        runCatching {
            p.clearVideoSurfaceView(surfaceView)
            p.stop()
            p.release()
        }
    }

    fun dismissImmediate() {
        launchRunnable?.let { handler.removeCallbacks(it) }
        launchRunnable = null
        safetyRunnable?.let { handler.removeCallbacks(it) }
        safetyRunnable = null
        releasePlayer()
        val root = rootView
        rootView = null
        surfaceView = null
        dismissing = false
        if (root != null) {
            runCatching { root.animate().cancel() }
            runCatching { wm.removeViewImmediate(root) }
        }
    }
}
