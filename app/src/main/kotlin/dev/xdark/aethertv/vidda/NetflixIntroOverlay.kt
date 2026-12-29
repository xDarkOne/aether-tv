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
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * Fullscreen native 4K ExoPlayer + SurfaceView Netflix intro rendered in
 * TYPE_ACCESSIBILITY_OVERLAY so Lampa startup ("Поиск зеркал", WebView boot, Home rails)
 * runs completely hidden underneath. Holds pure #000000 black after the video ends until
 * LampaReforged signals readiness over http://127.0.0.1:47891/ready (or safety timeout).
 */
@OptIn(UnstableApi::class)
class NetflixIntroOverlay(private val context: Context) {
    companion object {
        private const val TAG = "AetherNetflixIntro"
        private const val READY_PORT = 47891
        private const val LAUNCH_FALLBACK_MS = 450L
        private const val FADE_OUT_MS = 320L
        private const val SAFETY_TIMEOUT_MS = 14_000L
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var rootView: FrameLayout? = null
    private var surfaceView: SurfaceView? = null
    private var player: ExoPlayer? = null
    private var readyServer: ServerSocket? = null
    private var sessionId = 0
    private var dismissing = false
    private var appLaunched = false
    private var videoEnded = false
    private var homeReady = false
    private var startedAtMs = 0L
    private var safetyRunnable: Runnable? = null
    private var launchRunnable: Runnable? = null

    val isShowing: Boolean get() = rootView != null

    fun playAndLaunch(onLaunchApp: () -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { playAndLaunch(onLaunchApp) }
            return
        }
        dismissImmediate()
        val currentSession = ++sessionId
        dismissing = false
        appLaunched = false
        videoEnded = false
        homeReady = false
        startedAtMs = android.os.SystemClock.elapsedRealtime()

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
        startReadyServer(currentSession)

        val triggerLaunch = {
            if (!appLaunched && sessionId == currentSession) {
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
            if (sessionId != currentSession) return@Runnable
            Log.w(TAG, "Safety timeout reached (videoEnded=$videoEnded homeReady=$homeReady), fading out intro")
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
                        if (sessionId != currentSession) return
                        Log.i(TAG, "First frame rendered (${videoSize.width}x${videoSize.height}) at +${elapsedMs()}ms")
                        triggerLaunch()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (sessionId != currentSession) return
                        if (playbackState == Player.STATE_ENDED) {
                            val c = videoDecoderCounters
                            Log.i(
                                TAG,
                                "Intro ended at +${elapsedMs()}ms: rendered=${c?.renderedOutputBufferCount ?: -1} dropped=${c?.droppedBufferCount ?: -1}",
                            )
                            onVideoFinished()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (sessionId != currentSession) return
                        Log.w(TAG, "ExoPlayer error: ${error.errorCodeName}: ${error.message}")
                        triggerLaunch()
                        onVideoFinished()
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
            triggerLaunch()
            onVideoFinished()
        }
    }

    private fun elapsedMs(): Long = android.os.SystemClock.elapsedRealtime() - startedAtMs

    private fun startReadyServer(currentSession: Int) {
        closeReadyServer()
        val server = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                soTimeout = 1000
                bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), READY_PORT), 4)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to bind ready server on 127.0.0.1:$READY_PORT: ${err.message}")
            homeReady = true
        }.getOrNull() ?: return
        readyServer = server

        thread(start = true, isDaemon = true, name = "AetherNetflixReady-$currentSession") {
            try {
                while (!server.isClosed) {
                    val client = try {
                        server.accept()
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    var signaled = false
                    runCatching {
                        client.soTimeout = 500
                        val line = BufferedReader(InputStreamReader(client.getInputStream())).readLine().orEmpty()
                        val response = "HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
                        client.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
                        client.getOutputStream().flush()
                        signaled = line.isEmpty() || line.contains("/ready") || line.startsWith("GET ")
                    }
                    runCatching { client.close() }
                    if (signaled) {
                        handler.post { onHomeReady(currentSession) }
                        break
                    }
                }
            } catch (_: Throwable) {
                // Closed during dismiss
            } finally {
                runCatching { server.close() }
            }
        }
    }

    private fun closeReadyServer() {
        val s = readyServer ?: return
        readyServer = null
        runCatching { s.close() }
    }

    private fun onVideoFinished() {
        if (videoEnded) return
        videoEnded = true
        // Video ends on pure #000000 black; hide SurfaceView so rootView holds pure black seamlessly.
        releasePlayer()
        surfaceView?.visibility = View.GONE
        tryFadeOut()
    }

    private fun onHomeReady(currentSession: Int) {
        if (sessionId != currentSession || homeReady) return
        homeReady = true
        Log.i(TAG, "Home ready signal received at +${elapsedMs()}ms (videoEnded=$videoEnded)")
        closeReadyServer()
        tryFadeOut()
    }

    private fun tryFadeOut() {
        if (dismissing) return
        if (videoEnded && homeReady) {
            fadeOutAndDismiss()
        } else if (videoEnded) {
            Log.i(TAG, "Video ended at +${elapsedMs()}ms, holding black until LampaReforged is ready")
        }
    }

    private fun fadeOutAndDismiss() {
        if (dismissing) return
        dismissing = true
        val c = player?.videoDecoderCounters
        if (c != null) {
            Log.i(TAG, "Dismiss stats: rendered=${c.renderedOutputBufferCount} dropped=${c.droppedBufferCount}")
        }
        Log.i(TAG, "Fading out overlay at +${elapsedMs()}ms (videoEnded=$videoEnded homeReady=$homeReady)")
        safetyRunnable?.let { handler.removeCallbacks(it) }
        safetyRunnable = null
        closeReadyServer()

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
        sessionId++
        launchRunnable?.let { handler.removeCallbacks(it) }
        launchRunnable = null
        safetyRunnable?.let { handler.removeCallbacks(it) }
        safetyRunnable = null
        closeReadyServer()
        releasePlayer()
        val root = rootView
        rootView = null
        surfaceView = null
        dismissing = false
        videoEnded = false
        homeReady = false
        if (root != null) {
            runCatching { root.animate().cancel() }
            runCatching { wm.removeViewImmediate(root) }
        }
    }
}
