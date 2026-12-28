package dev.xdark.aethertv.vidda

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.res.ResourcesCompat
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.xdark.aethertv.R
import dev.xdark.aethertv.model.ThermalHudPosition
import dev.xdark.aethertv.platform.DevicePlatform

/**
 * Native Apple tvOS 27 Liquid Glass system-wide OSD overlays hosted inside AetherAccessibilityService
 * (TYPE_ACCESSIBILITY_OVERLAY -> renders over LAMPA, TizenTube, HDMI, Home and survives Vidda STR sleep):
 * 1. CEC Volume Pill (bottom-center, auto-hides after 2.4s): shows exact real soundbar volume digits & mute state
 * 2. Optional Thermal HUD Pill (top-left): shows live CPU °C + Laser °C + Fan level
 */
class ViddaSystemOsdOverlay(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var destroyed = false

    // --- 1. CEC Volume Pill ---
    private val useJmgoVerticalStyle: Boolean = DevicePlatform.isJmgo(context)
    private var volumeRoot: View? = null
    private var jmgoVerticalBar: JmgoVerticalVolumeView? = null
    private var volumeIconView: TextView? = null
    private var volumeBar: ProgressBar? = null
    private var volumeValueView: TextView? = null
    @Volatile
    private var volumeVisible = false
    @Volatile
    private var displayedVolume: Int? = null
    @Volatile
    private var displayedFromCec: Boolean = false
    @Volatile
    private var displayedAtMs = 0L
    private val hideVolumeRunnable = Runnable { hideVolumePill() }

    // --- 2. Thermal HUD Pill ---
    private var thermalRoot: LinearLayout? = null
    private var thermalDotHalo: View? = null
    private var thermalDotView: View? = null
    private var thermalTextView: TextView? = null
    private var thermalAttached = false
    private var thermalPositionId: String = ThermalHudPosition.TOP_CENTER.id

    fun showCecVolume(
        volume: Int,
        muted: Boolean,
        onlyIfVisibleOrDifferent: Boolean = false,
        fromCec: Boolean = true,
    ) {
        if (destroyed) return
        val clamped = volume.coerceIn(0, 100)
        if (onlyIfVisibleOrDifferent && !volumeVisible && displayedVolume == clamped) {
            return
        }
        displayedVolume = clamped
        displayedFromCec = fromCec
        displayedAtMs = System.currentTimeMillis()
        handler.post {
            if (destroyed) return@post
            ensureVolumeView()
            updateVolumeWidgets(clamped, muted)

            val root = volumeRoot ?: return@post
            if (!volumeVisible && !root.isAttachedToWindow) {
                root.alpha = 0f
                runCatching {
                    val lp = if (useJmgoVerticalStyle) {
                        createOverlayParams(Gravity.END or Gravity.CENTER_VERTICAL, dp(22), 0)
                    } else {
                        createOverlayParams(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, dp(36))
                    }
                    wm.addView(root, lp)
                    volumeVisible = true
                    root.animate().alpha(1f).setDuration(140L).start()
                }
            } else {
                volumeVisible = root.isAttachedToWindow
                root.animate().cancel()
                root.alpha = 1f
            }

            handler.removeCallbacks(hideVolumeRunnable)
            handler.postDelayed(hideVolumeRunnable, VOLUME_TIMEOUT_MS)
        }
    }

    /**
     * Quietly reconciles internal volume baseline with a real CEC OP 0x7A <ReportAudioStatus>
     * reply without popping the OSD pill up if it is already hidden. If the pill is currently
     * visible on screen, updates its digits/bar smoothly in place.
     */
    fun syncCecVolumeSilently(volume: Int, muted: Boolean) {
        if (destroyed) return
        val clamped = volume.coerceIn(0, 100)
        displayedVolume = clamped
        displayedFromCec = true
        displayedAtMs = System.currentTimeMillis()
        if (!volumeVisible) return
        handler.post {
            if (destroyed || !volumeVisible) return@post
            updateVolumeWidgets(clamped, muted)
        }
    }

    private fun updateVolumeWidgets(volume: Int, muted: Boolean) {
        jmgoVerticalBar?.setVolumeState(volume = volume, muted = muted)
        volumeIconView?.text = if (muted || volume == 0) "🔇" else "🔊"
        volumeBar?.progress = if (muted) 0 else volume
        volumeValueView?.text = if (muted) "MUTE" else "$volume"
        volumeValueView?.setTextColor(if (muted) Color.parseColor("#FFFF6961") else Color.WHITE)
    }

    /**
     * Exact +/-1 step driven solely by successful `hsTVsetArcVolumeControl result=: 0, sIsPress=:1`.
     * Updates ViddaTelemetryHub optimistically so subsequent presses step cleanly by exactly 1,
     * and never falls back to Android STREAM_MUSIC (which Hisense pins at 15 during ARC).
     */
    fun onArcVolumeStep(delta: Int) {
        val now = System.currentTimeMillis()
        val snap = ViddaTelemetryHub.state.value
        val cecVol = snap.cecVolume
        val baseVol = when {
            displayedFromCec && displayedVolume != null && (now - displayedAtMs) < 3_000L -> displayedVolume
            cecVol != null -> cecVol
            else -> null
        } ?: return
        val nextVol = (baseVol + delta).coerceIn(0, 100)
        ViddaTelemetryHub.updateCecAudio(nextVol, muted = false)
        showCecVolume(nextVol, muted = false, fromCec = true)
    }

    /**
     * Used ONLY for internal projector speakers (when HDMI ARC is not active) or Mute toggle.
     */
    fun onRemoteVolumeKey(delta: Int, toggleMute: Boolean, preferArcFallback: Boolean = false) {
        val now = System.currentTimeMillis()
        val snap = ViddaTelemetryHub.state.value
        val cecVol = snap.cecVolume
        if (cecVol != null || preferArcFallback) {
            val knownBase = cecVol ?: displayedVolume ?: 10
            val baseVol = if (displayedFromCec && displayedVolume != null && (now - displayedAtMs) < 3_000L) {
                displayedVolume ?: knownBase
            } else {
                knownBase
            }
            val nextVol = (baseVol + delta).coerceIn(0, 100)
            val nextMute = if (toggleMute) !snap.cecMuted else false
            ViddaTelemetryHub.updateCecAudio(nextVol, nextMute)
            showCecVolume(nextVol, nextMute, fromCec = true)
        } else {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val pct = (((cur + delta).coerceIn(0, max) * 100f) / max).toInt()
            val muted = if (toggleMute) !audioManager.isStreamMute(AudioManager.STREAM_MUSIC) else false
            showCecVolume(pct, muted, fromCec = false)
        }
    }

    fun updateThermalHud(
        enabled: Boolean,
        telemetry: ViddaTelemetryState,
        positionId: String = thermalPositionId,
    ) {
        handler.post {
            if (destroyed) return@post
            if (!enabled) {
                hideThermalHud()
                return@post
            }
            ensureThermalView()
            val posChanged = thermalPositionId != positionId
            thermalPositionId = positionId

            val sb = SpannableStringBuilder()
            fun appendMetric(label: String, value: String) {
                if (sb.isNotEmpty()) {
                    val sepStart = sb.length
                    sb.append("  ·  ")
                    sb.setSpan(
                        ForegroundColorSpan(Color.parseColor("#55FFFFFF")),
                        sepStart,
                        sb.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
                val lStart = sb.length
                sb.append(label)
                sb.setSpan(
                    ForegroundColorSpan(Color.parseColor("#99D8E4F8")),
                    lStart,
                    sb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                val vStart = sb.length
                sb.append(value)
                sb.setSpan(
                    ForegroundColorSpan(Color.WHITE),
                    vStart,
                    sb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                sb.setSpan(
                    StyleSpan(Typeface.BOLD),
                    vStart,
                    sb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }

            telemetry.cpuTempC?.let { appendMetric("CPU ", "${it}°") }
            telemetry.laserTempC?.let { appendMetric("ЛАЗЕР ", "${it}°") }
            telemetry.fanLevel?.let { appendMetric("КУЛЕР ", "$it") }
            if (sb.isEmpty()) {
                sb.append("Vidda · чтение…")
            }
            thermalTextView?.text = sb

            val maxTemp = maxOf(telemetry.cpuTempC ?: 0, telemetry.laserTempC ?: 0)
            val (dotColor, haloColor) = when {
                maxTemp >= 78 -> Color.parseColor("#FFFF453A") to Color.parseColor("#55FF453A")
                maxTemp >= 65 -> Color.parseColor("#FFFFD60A") to Color.parseColor("#55FFD60A")
                else -> Color.parseColor("#FF30D158") to Color.parseColor("#5530D158")
            }
            (thermalDotView?.background as? GradientDrawable)?.setColor(dotColor)
            (thermalDotHalo?.background as? GradientDrawable)?.setColor(haloColor)

            val root = thermalRoot ?: return@post
            val lp = thermalOverlayParams(positionId)
            if (!thermalAttached && !root.isAttachedToWindow) {
                runCatching {
                    wm.addView(root, lp)
                    thermalAttached = true
                }
            } else if (posChanged && root.isAttachedToWindow) {
                runCatching { wm.updateViewLayout(root, lp) }
            }
        }
    }

    private fun thermalOverlayParams(positionId: String): WindowManager.LayoutParams =
        when (ThermalHudPosition.byId(positionId)) {
            ThermalHudPosition.TOP_LEFT -> createOverlayParams(Gravity.TOP or Gravity.START, dp(22), dp(16))
            ThermalHudPosition.TOP_RIGHT -> createOverlayParams(Gravity.TOP or Gravity.END, dp(22), dp(16))
            ThermalHudPosition.TOP_CENTER -> createOverlayParams(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, dp(14))
        }

    fun hideAll() {
        val action = Runnable {
            handler.removeCallbacks(hideVolumeRunnable)
            hideVolumePillImmediate()
            hideThermalHud()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            handler.post(action)
        }
    }

    fun destroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        hideAll()
    }

    private fun hideVolumePill() {
        val root = volumeRoot ?: return
        if (!volumeVisible) return
        root.animate()
            .alpha(0f)
            .setDuration(180L)
            .withEndAction { hideVolumePillImmediate() }
            .start()
    }

    private fun hideVolumePillImmediate() {
        val root = volumeRoot ?: return
        root.animate().cancel()
        if (volumeVisible || root.isAttachedToWindow) {
            runCatching { wm.removeViewImmediate(root) }
            volumeVisible = root.isAttachedToWindow
        }
    }

    private fun hideThermalHud() {
        val root = thermalRoot ?: return
        if (thermalAttached || root.isAttachedToWindow) {
            runCatching { wm.removeViewImmediate(root) }
            thermalAttached = root.isAttachedToWindow
        }
    }

    private fun ensureVolumeView() {
        if (volumeRoot != null) return

        if (useJmgoVerticalStyle) {
            val barView = JmgoVerticalVolumeView(context)
            jmgoVerticalBar = barView
            volumeRoot = barView
            return
        }

        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(28).toFloat()
            setColor(Color.parseColor("#D9141824"))
            setStroke(dp(1), Color.parseColor("#55FFFFFF"))
        }

        val icon = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val barTrack = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setColor(Color.parseColor("#38FFFFFF"))
        }
        val barFill = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setColor(Color.parseColor("#F5FFFFFF"))
        }
        val layerDrawable = LayerDrawable(
            arrayOf(
                barTrack,
                ClipDrawable(barFill, Gravity.START, ClipDrawable.HORIZONTAL),
            ),
        ).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }

        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable = layerDrawable
            layoutParams = LinearLayout.LayoutParams(dp(190), dp(7)).apply {
                marginStart = dp(12)
                marginEnd = dp(14)
            }
        }

        val value = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = dp(42)
        }

        volumeIconView = icon
        volumeBar = bar
        volumeValueView = value
        volumeRoot = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            setPadding(dp(18), dp(11), dp(18), dp(11))
            addView(icon)
            addView(bar)
            addView(value)
        }
    }

    private fun ensureThermalView() {
        if (thermalRoot != null) return

        // Apple tvOS 27 Liquid Glass translucent capsule
        val pillBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#D4141B2B"),
                Color.parseColor("#C20A0F1A"),
            ),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.parseColor("#44FFFFFF"))
        }

        val dotBox = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                marginEnd = dp(8)
            }
        }
        val halo = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#5530D158"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER)
        }
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF30D158"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER)
        }
        dotBox.addView(halo)
        dotBox.addView(dot)

        val label = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.parseColor("#F2FFFFFF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.03f
        }

        thermalDotHalo = halo
        thermalDotView = dot
        thermalTextView = label
        thermalRoot = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            elevation = dp(8).toFloat()
            setPadding(dp(11), dp(6), dp(14), dp(6))
            addView(dotBox)
            addView(label)
        }
    }

    private fun createOverlayParams(gravity: Int, x: Int, y: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            this.x = x
            this.y = y
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    /**
     * Native JMGO-styled vertical volume bar (`VerticalVolumeBar` geometry: 52x300dp right capsule,
     * translucent dark glass, #0D81F3 JMGO blue bar fill, white thumb dot, vector speaker icon,
     * plus crisp real soundbar digits at top). Zero layout thrashing — single Canvas pass.
     */
    private class JmgoVerticalVolumeView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val widthPx = (52f * density).toInt()
        private val heightPx = (300f * density).toInt()
        private val cornerRadius = 15f * density
        private val barWidth = 9f * density
        private val barRadius = 4.5f * density
        private val thumbRadius = 7.5f * density

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C60B111C")
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3DFFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5EFFFFFF")
            style = Paint.Style.FILL
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF0D81F3")
            style = Paint.Style.FILL
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15.5f * density
            textAlign = Paint.Align.CENTER
            typeface = runCatching {
                ResourcesCompat.getFont(context, R.font.inter)?.let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Typeface.create(it, 600, false)
                    } else {
                        Typeface.create(it, Typeface.BOLD)
                    }
                }
            }.getOrNull() ?: Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val speakerPath = Path()
        private val bgRect = RectF()
        private val trackRect = RectF()
        private val fillRect = RectF()
        private val waveRect = RectF()

        private var volume: Int = 0
        private var muted: Boolean = false

        fun setVolumeState(volume: Int, muted: Boolean) {
            this.volume = volume.coerceIn(0, 100)
            this.muted = muted
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(widthPx, heightPx)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val halfStroke = borderPaint.strokeWidth / 2f
            bgRect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
            canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)
            canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, borderPaint)

            val effectiveVol = if (muted) 0 else volume
            // Top exact soundbar volume digits
            textPaint.color = if (muted) Color.parseColor("#FFFF6961") else Color.WHITE
            val label = if (muted) "×" else effectiveVol.toString()
            canvas.drawText(label, w / 2f, 26f * density, textPaint)

            // Vertical track matching JMGO VerticalVolumeBar
            val barTop = 38f * density
            val barBottom = h - 46f * density
            val barLeft = (w - barWidth) / 2f
            val barRight = barLeft + barWidth
            val barHeight = (barBottom - barTop).coerceAtLeast(1f)
            trackRect.set(barLeft, barTop, barRight, barBottom)
            canvas.drawRoundRect(trackRect, barRadius, barRadius, trackPaint)

            // Blue bottom-up fill
            val fillTop = barTop + barHeight * (1f - effectiveVol / 100f)
            if (effectiveVol > 0) {
                fillRect.set(barLeft, fillTop, barRight, barBottom)
                canvas.drawRoundRect(fillRect, barRadius, barRadius, fillPaint)
            }

            // Crisp white thumb dot
            val thumbY = (barTop + barRadius) + (barHeight - barRadius * 2f) * (1f - effectiveVol / 100f)
            canvas.drawCircle(w / 2f, thumbY, thumbRadius, thumbPaint)

            // Vector speaker / mute icon at bottom
            drawSpeakerIcon(canvas, w / 2f, h - 22f * density, isMuted = muted || effectiveVol == 0)
        }

        private fun drawSpeakerIcon(canvas: Canvas, cx: Float, cy: Float, isMuted: Boolean) {
            val u = density
            val color = if (isMuted) Color.parseColor("#FFFF6961") else Color.WHITE
            iconPaint.color = color
            iconPaint.style = Paint.Style.FILL
            speakerPath.reset()
            speakerPath.moveTo(cx - 8.5f * u, cy - 3.5f * u)
            speakerPath.lineTo(cx - 4.5f * u, cy - 3.5f * u)
            speakerPath.lineTo(cx + 0.5f * u, cy - 7.5f * u)
            speakerPath.lineTo(cx + 0.5f * u, cy + 7.5f * u)
            speakerPath.lineTo(cx - 4.5f * u, cy + 3.5f * u)
            speakerPath.lineTo(cx - 8.5f * u, cy + 3.5f * u)
            speakerPath.close()
            canvas.drawPath(speakerPath, iconPaint)

            iconPaint.style = Paint.Style.STROKE
            iconPaint.strokeWidth = 1.8f * u
            if (isMuted) {
                canvas.drawLine(cx + 3.5f * u, cy - 3.5f * u, cx + 9.5f * u, cy + 3.5f * u, iconPaint)
                canvas.drawLine(cx + 9.5f * u, cy - 3.5f * u, cx + 3.5f * u, cy + 3.5f * u, iconPaint)
            } else {
                waveRect.set(cx - 1.5f * u, cy - 4.5f * u, cx + 5.5f * u, cy + 4.5f * u)
                canvas.drawArc(waveRect, -45f, 90f, false, iconPaint)
                waveRect.set(cx - 3.5f * u, cy - 7.5f * u, cx + 9.0f * u, cy + 7.5f * u)
                canvas.drawArc(waveRect, -45f, 90f, false, iconPaint)
            }
        }
    }

    private companion object {
        const val VOLUME_TIMEOUT_MS = 2_400L
    }
}
