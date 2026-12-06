package dev.xdark.aethertv.vidda

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * System-wide Sleep Timer & Idle Auto-Sleep watcher running inside AetherAccessibilityService (:remote).
 * - Survives app switches (works over LAMPA, TizenTube, HDMI, Home).
 * - Tracks real remote keypress activity and ignores time spent in STR sleep (SCREEN_OFF -> SCREEN_ON).
 * - Shows a Liquid Glass corner warning card 60s before sleep; pressing any remote key cancels/postpones.
 */
class ViddaSleepWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onStateChanged: (sleepEndsAtMs: Long) -> Unit,
    private val onTriggerSleep: () -> Unit,
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var sleepEndsAtMs: Long = 0L
        private set

    @Volatile
    private var sleepEndsElapsedMs: Long = 0L

    @Volatile
    private var autoSleepMinutes: Int = 0

    @Volatile
    private var lastActivityElapsedMs: Long = SystemClock.elapsedRealtime()

    @Volatile
    private var screenOn: Boolean = true

    @Volatile
    private var destroyed: Boolean = false

    @Volatile
    var isWarningVisible: Boolean = false
        private set

    @Volatile
    private var warningKind: WarningKind? = null
    private var tickerJob: Job? = null

    private var cardRoot: LinearLayout? = null
    private var titleView: TextView? = null
    private var subtitleView: TextView? = null
    private var cardAttached = false

    private enum class WarningKind { TIMER, AUTO_IDLE }

    fun configureAutoSleep(minutes: Int) {
        autoSleepMinutes = minutes.coerceAtLeast(0)
        lastActivityElapsedMs = SystemClock.elapsedRealtime()
        if (autoSleepMinutes == 0 && warningKind == WarningKind.AUTO_IDLE) {
            hideWarningCard()
        }
        ensureTicker()
    }

    fun setSleepTimerEndsAt(endsAtMs: Long) {
        val nowWall = System.currentTimeMillis()
        val remMs = endsAtMs - nowWall
        if (remMs > 0L) {
            sleepEndsAtMs = endsAtMs
            sleepEndsElapsedMs = SystemClock.elapsedRealtime() + remMs
        } else {
            sleepEndsAtMs = 0L
            sleepEndsElapsedMs = 0L
            if (warningKind == WarningKind.TIMER) {
                hideWarningCard()
            }
        }
        onStateChanged(sleepEndsAtMs)
        ensureTicker()
    }

    fun cycleSleepTimerQuick(): Int? {
        val nowElapsed = SystemClock.elapsedRealtime()
        val remainingMin = if (sleepEndsElapsedMs > nowElapsed) {
            ((sleepEndsElapsedMs - nowElapsed + 59_999L) / 60_000L).toInt()
        } else {
            0
        }
        val nextMinutes: Int? = when {
            remainingMin <= 0 -> 30
            remainingMin <= 30 -> 60
            remainingMin <= 60 -> 90
            remainingMin <= 90 -> 120
            else -> null
        }
        val nowWall = System.currentTimeMillis()
        setSleepTimerEndsAt(if (nextMinutes != null) nowWall + nextMinutes * 60_000L else 0L)
        return nextMinutes
    }

    fun onScreenOff() {
        screenOn = false
        tickerJob?.cancel()
        tickerJob = null
        hideWarningCard()
    }

    fun onScreenOn() {
        screenOn = true
        // Hours in STR standby must never count as idle time
        lastActivityElapsedMs = SystemClock.elapsedRealtime()
        // If an old explicit sleep timer expired while already asleep, clear it cleanly
        if (sleepEndsElapsedMs in 1..SystemClock.elapsedRealtime()) {
            sleepEndsAtMs = 0L
            sleepEndsElapsedMs = 0L
            onStateChanged(0L)
        }
        hideWarningCard()
        ensureTicker()
    }

    /**
     * Records user remote activity. Returns true if the keypress cancelled an active 60s sleep warning
     * (so the caller can optionally consume that one key instead of accidentally clicking underneath).
     */
    fun onRemoteActivity(): Boolean {
        lastActivityElapsedMs = SystemClock.elapsedRealtime()
        if (!isWarningVisible) return false
        when (warningKind) {
            WarningKind.TIMER -> {
                sleepEndsAtMs = 0L
                sleepEndsElapsedMs = 0L
                onStateChanged(0L)
            }
            WarningKind.AUTO_IDLE -> {
                // Idle clock already reset above -> postpones auto-sleep cleanly
            }
            null -> Unit
        }
        hideWarningCard()
        return true
    }

    fun destroy() {
        destroyed = true
        tickerJob?.cancel()
        tickerJob = null
        isWarningVisible = false
        warningKind = null
        handler.removeCallbacksAndMessages(null)
        val removeNow = Runnable {
            val root = cardRoot ?: return@Runnable
            root.animate().cancel()
            if (cardAttached || root.isAttachedToWindow) {
                runCatching { wm.removeViewImmediate(root) }
                cardAttached = false
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeNow.run()
        } else {
            handler.post(removeNow)
        }
    }

    private fun ensureTicker() {
        val needed = screenOn && !destroyed && (sleepEndsElapsedMs > 0L || autoSleepMinutes > 0)
        if (!needed) {
            tickerJob?.cancel()
            tickerJob = null
            if (!screenOn || destroyed || (sleepEndsElapsedMs == 0L && autoSleepMinutes == 0)) {
                hideWarningCard()
            }
            return
        }
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch(Dispatchers.Default) {
            while (isActive && screenOn && !destroyed && (sleepEndsElapsedMs > 0L || autoSleepMinutes > 0)) {
                evaluate()
                delay(if (isWarningVisible) 1_000L else 5_000L)
            }
        }
    }

    private fun evaluate() {
        val nowElapsed = SystemClock.elapsedRealtime()

        // Monotonic elapsedRealtime avoids NTP clock jumps triggering premature sleep
        val timerRemMs = if (sleepEndsElapsedMs > 0L) sleepEndsElapsedMs - nowElapsed else Long.MAX_VALUE
        val idleRemMs = if (autoSleepMinutes > 0) {
            (autoSleepMinutes * 60_000L) - (nowElapsed - lastActivityElapsedMs)
        } else {
            Long.MAX_VALUE
        }

        val (kind, remMs) = if (timerRemMs <= idleRemMs) {
            WarningKind.TIMER to timerRemMs
        } else {
            WarningKind.AUTO_IDLE to idleRemMs
        }

        if (remMs == Long.MAX_VALUE) {
            hideWarningCard()
            return
        }

        if (remMs <= 0L) {
            // Re-check activity right before sleeping so a concurrent remote press cancels sleep
            if (kind == WarningKind.AUTO_IDLE && (SystemClock.elapsedRealtime() - lastActivityElapsedMs) < autoSleepMinutes * 60_000L) {
                hideWarningCard()
                return
            }
            if (kind == WarningKind.TIMER) {
                sleepEndsAtMs = 0L
                sleepEndsElapsedMs = 0L
                onStateChanged(0L)
            } else {
                lastActivityElapsedMs = SystemClock.elapsedRealtime()
            }
            hideWarningCard()
            onTriggerSleep()
            return
        }

        if (remMs <= WARNING_WINDOW_MS) {
            val sec = ((remMs + 999L) / 1_000L).toInt().coerceAtLeast(1)
            warningKind = kind
            showWarningCard(kind, sec)
        } else if (isWarningVisible) {
            hideWarningCard()
        }
    }

    private fun showWarningCard(kind: WarningKind, secondsLeft: Int) {
        if (destroyed || !screenOn) return
        isWarningVisible = true
        handler.post {
            // Re-check inside Main-thread runnable so a concurrent onRemoteActivity()/destroy() never leaves a stuck card
            if (destroyed || !screenOn || !isWarningVisible) return@post
            ensureCardView()
            val header = if (kind == WarningKind.TIMER) {
                "Таймер сна · $secondsLeft с"
            } else {
                "Автосон · $secondsLeft с"
            }
            titleView?.text = header
            subtitleView?.text = "Нажмите любую кнопку пульта для отмены"
            val root = cardRoot ?: return@post
            if (!cardAttached && !root.isAttachedToWindow) {
                root.alpha = 0f
                runCatching {
                    wm.addView(
                        root,
                        WindowManager.LayoutParams(
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                            PixelFormat.TRANSLUCENT,
                        ).apply {
                            gravity = Gravity.BOTTOM or Gravity.END
                            x = dp(28)
                            y = dp(28)
                        },
                    )
                    cardAttached = true
                    root.animate().alpha(1f).setDuration(180L).start()
                }
            }
        }
    }

    private fun hideWarningCard() {
        isWarningVisible = false
        warningKind = null
        val remove = Runnable {
            val root = cardRoot ?: return@Runnable
            root.animate().cancel()
            if (cardAttached || root.isAttachedToWindow) {
                runCatching { wm.removeViewImmediate(root) }
                cardAttached = false
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            remove.run()
        } else {
            handler.post(remove)
        }
    }

    private fun ensureCardView() {
        if (cardRoot != null) return
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#E6141824"))
            setStroke(dp(1), Color.parseColor("#88FFD60A"))
        }
        val title = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.parseColor("#FFFFD60A"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val sub = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#D8FFFFFF"))
            setPadding(0, dp(3), 0, 0)
        }
        titleView = title
        subtitleView = sub
        cardRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(18), dp(13), dp(18), dp(13))
            addView(title)
            addView(sub)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    private companion object {
        const val WARNING_WINDOW_MS = 60_000L
    }
}
