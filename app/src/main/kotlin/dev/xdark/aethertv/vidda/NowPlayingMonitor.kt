package dev.xdark.aethertv.vidda

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.KeyEvent
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import dev.xdark.aethertv.model.NowPlayingInfo
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoAccessibilityController
import dev.xdark.aethertv.platform.JmgoStrLifecycleGuard
import dev.xdark.aethertv.platform.JmgoVoiceAssistantGuard
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

class AetherNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        // Both Hisense and JMGO keep NotificationListenerService alive/rebound across cold boots
        // and STR sleep — use it as a rock-solid zero-delay heal hook for the active platform.
        if (DevicePlatform.isJmgo(applicationContext)) {
            JmgoStrLifecycleGuard.install(applicationContext)
            if (JmgoAccessibilityController.isLauncherOverrideEnabled(applicationContext)) {
                AetherHealJob.schedulePeriodic(applicationContext)
                JmgoAccessibilityController.ensureBoundAsync(applicationContext, delayMs = 800L)
                JmgoVoiceAssistantGuard.syncSuppressionAsync(applicationContext, suppress = true)
            }
        } else if (DevicePlatform.isVidda(applicationContext)) {
            AetherHealJob.schedulePeriodic(applicationContext)
            AccessibilityHealer.ensureRunningAsync(applicationContext, delayMs = 800L)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set
    }
}

class NowPlayingMonitor(private val context: Context) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, AetherNotificationListener::class.java)
    private val handler = Handler(Looper.getMainLooper())

    fun observe(): Flow<NowPlayingInfo?> = callbackFlow {
        var watched = emptyList<MediaController>()
        val cb = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                trySend(extractCurrent(watched))
            }

            override fun onMetadataChanged(metadata: MediaMetadata?) {
                trySend(extractCurrent(watched))
            }
        }
        val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            watched.forEach { it.unregisterCallback(cb) }
            watched = controllers.orEmpty()
            watched.forEach { it.registerCallback(cb, handler) }
            trySend(extractCurrent(watched))
        }
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            sessionsListener.onActiveSessionsChanged(manager.getActiveSessions(listener))
        } catch (_: SecurityException) {
            trySend(null)
        }
        awaitClose {
            runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
            watched.forEach { it.unregisterCallback(cb) }
        }
    }.distinctUntilChanged()

    fun playPause() {
        val ctrl = activeController()
        if (ctrl != null) {
            if (ctrl.playbackState?.state == PlaybackState.STATE_PLAYING) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
            return
        }
        // Fallback when Notification Listener isn't granted or player doesn't publish a MediaSession
        val am = context.getSystemService(AudioManager::class.java) ?: return
        val now = SystemClock.uptimeMillis()
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        }
    }

    fun skipNext() {
        activeController()?.transportControls?.skipToNext()
    }

    fun skipPrevious() {
        activeController()?.transportControls?.skipToPrevious()
    }

    fun stopPlayback() {
        val ctrl = activeController() ?: return
        runCatching { ctrl.transportControls.pause() }
    }

    private fun activeController(): MediaController? {
        val list = runCatching { manager.getActiveSessions(listener) }.getOrNull().orEmpty()
        return pickController(list)
    }

    private fun pickController(list: List<MediaController>): MediaController? =
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED }

    private fun extractCurrent(list: List<MediaController>): NowPlayingInfo? {
        val ctrl = pickController(list) ?: return null
        val meta = ctrl.metadata ?: return null
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }
            ?: return null
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf { it.isNotBlank() }
        return NowPlayingInfo(
            title = title,
            artist = artist,
            packageName = ctrl.packageName,
            isPlaying = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING,
        )
    }
}
