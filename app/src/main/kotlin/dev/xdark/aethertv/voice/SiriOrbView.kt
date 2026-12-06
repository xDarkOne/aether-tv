package dev.xdark.aethertv.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

/**
 * 1:1 Apple tvOS / iOS Siri glowing fluid glass orb rendered on hardware-accelerated Canvas.
 *
 * Uses additive SCREEN-blended rotating luminous color waves (electric cyan, vibrant magenta,
 * cobalt blue, neon violet, and pearl-white core) clipped inside a specular 3D glass sphere,
 * smoothly reacting to live microphone RMS energy.
 */
class SiriOrbView(context: Context) : View(context) {

    enum class OrbState { CONNECTING, LISTENING, WORKING, SUCCESS, ERROR }

    private var orbState = OrbState.CONNECTING
    private var phase = 0f
    private var targetEnergy = 0.18f
    private var smoothEnergy = 0.18f

    private val clipPath = Path()
    private val shaderMatrix = Matrix()

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class WaveBlob(
        val colorCenter: Int,
        val colorMid: Int,
        val orbitX: Float,
        val orbitY: Float,
        val speed: Float,
        val phaseOffset: Float,
        val rxRatio: Float,
        val ryRatio: Float,
    )

    // Authentic Apple Siri palette: Electric Cyan, Magenta, Cobalt Blue, Neon Violet, Pearl Core
    private val siriBlobs = listOf(
        WaveBlob(
            colorCenter = Color.argb(235, 0, 240, 255),
            colorMid = Color.argb(120, 0, 170, 255),
            orbitX = 0.28f,
            orbitY = 0.22f,
            speed = 1.0f,
            phaseOffset = 0.0f,
            rxRatio = 0.72f,
            ryRatio = 0.56f,
        ),
        WaveBlob(
            colorCenter = Color.argb(235, 255, 45, 149),
            colorMid = Color.argb(125, 224, 30, 120),
            orbitX = 0.26f,
            orbitY = 0.26f,
            speed = -1.25f,
            phaseOffset = 1.7f,
            rxRatio = 0.68f,
            ryRatio = 0.58f,
        ),
        WaveBlob(
            colorCenter = Color.argb(225, 56, 114, 255),
            colorMid = Color.argb(115, 36, 70, 225),
            orbitX = 0.22f,
            orbitY = 0.28f,
            speed = 0.82f,
            phaseOffset = 3.2f,
            rxRatio = 0.76f,
            ryRatio = 0.64f,
        ),
        WaveBlob(
            colorCenter = Color.argb(220, 175, 82, 255),
            colorMid = Color.argb(110, 125, 42, 235),
            orbitX = 0.25f,
            orbitY = 0.20f,
            speed = -0.95f,
            phaseOffset = 4.6f,
            rxRatio = 0.66f,
            ryRatio = 0.54f,
        ),
        WaveBlob(
            colorCenter = Color.argb(200, 225, 252, 255),
            colorMid = Color.argb(85, 145, 235, 255),
            orbitX = 0.14f,
            orbitY = 0.14f,
            speed = 1.55f,
            phaseOffset = 2.4f,
            rxRatio = 0.44f,
            ryRatio = 0.36f,
        ),
    )

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 10_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            smoothEnergy += (targetEnergy - smoothEnergy) * 0.16f
            val step = when (orbState) {
                OrbState.LISTENING -> 0.045f + smoothEnergy * 0.09f
                OrbState.WORKING -> 0.085f
                OrbState.CONNECTING -> 0.032f
                OrbState.SUCCESS -> 0.03f
                OrbState.ERROR -> 0.02f
            }
            phase += step
            invalidate()
        }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE && !animator.isRunning) animator.start()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            if (isAttachedToWindow && !animator.isRunning) animator.start()
        } else {
            if (animator.isRunning) animator.cancel()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    fun setState(state: OrbState) {
        orbState = state
        targetEnergy = when (state) {
            OrbState.CONNECTING -> 0.22f
            OrbState.LISTENING -> 0.35f
            OrbState.WORKING -> 0.62f
            OrbState.SUCCESS -> 0.45f
            OrbState.ERROR -> 0.25f
        }
    }

    fun setRmsDb(rmsdB: Float) {
        if (orbState != OrbState.LISTENING) return
        val norm = ((rmsdB + 2f) / 11f).coerceIn(0f, 1f)
        targetEnergy = 0.24f + norm * 0.76f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxR = minOf(w, h) * 0.5f
        val baseOrbR = maxR * 0.74f
        val orbR = baseOrbR * (0.97f + smoothEnergy * 0.09f)

        // 1. Soft atmospheric outer Siri glow halo
        val haloR = maxR * (0.90f + smoothEnergy * 0.10f)
        val haloColor = when (orbState) {
            OrbState.ERROR -> Color.argb(115, 255, 69, 58)
            OrbState.SUCCESS -> Color.argb(120, 48, 209, 88)
            else -> Color.argb((85 + smoothEnergy * 65).toInt().coerceIn(0, 175), 88, 166, 255)
        }
        haloPaint.shader = RadialGradient(
            cx,
            cy,
            haloR.coerceAtLeast(1f),
            intArrayOf(haloColor, Color.argb(35, 190, 75, 255), Color.TRANSPARENT),
            floatArrayOf(0.50f, 0.78f, 1.0f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, haloR, haloPaint)

        // 2. Clip inside the 3D glass orb
        val saveCount = canvas.saveLayer(cx - orbR - 2f, cy - orbR - 2f, cx + orbR + 2f, cy + orbR + 2f, null)
        clipPath.reset()
        clipPath.addCircle(cx, cy, orbR, Path.Direction.CW)
        canvas.clipPath(clipPath)

        // Deep obsidian-sapphire glass core background
        val coreDark = when (orbState) {
            OrbState.ERROR -> Color.rgb(36, 12, 18)
            OrbState.SUCCESS -> Color.rgb(10, 34, 28)
            else -> Color.rgb(10, 14, 34)
        }
        basePaint.shader = RadialGradient(
            cx,
            cy,
            orbR.coerceAtLeast(1f),
            intArrayOf(Color.rgb(22, 32, 74), coreDark),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, orbR, basePaint)

        // 3. Additive SCREEN-blended rotating Siri fluid ribbons
        val energyBoost = 0.82f + smoothEnergy * 0.42f
        for (blob in siriBlobs) {
            val t = phase * blob.speed + blob.phaseOffset
            val bx = cx + cos(t.toDouble()).toFloat() * orbR * blob.orbitX * energyBoost
            val by = cy + sin((t * 1.18f).toDouble()).toFloat() * orbR * blob.orbitY * energyBoost

            val c1 = tintForState(blob.colorCenter)
            val c2 = tintForState(blob.colorMid)
            val grad = RadialGradient(
                0f,
                0f,
                orbR.coerceAtLeast(1f),
                intArrayOf(c1, c2, Color.TRANSPARENT),
                floatArrayOf(0f, 0.48f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            shaderMatrix.reset()
            shaderMatrix.postScale(blob.rxRatio * energyBoost, blob.ryRatio * energyBoost)
            shaderMatrix.postRotate(Math.toDegrees(t.toDouble()).toFloat())
            shaderMatrix.postTranslate(bx, by)
            grad.setLocalMatrix(shaderMatrix)
            wavePaint.shader = grad
            canvas.drawCircle(cx, cy, orbR, wavePaint)
        }

        // 4. Specular 3D glass dome highlight (top-left crescent)
        specPaint.shader = RadialGradient(
            cx - orbR * 0.30f,
            cy - orbR * 0.34f,
            (orbR * 0.85f).coerceAtLeast(1f),
            intArrayOf(Color.argb(140, 255, 255, 255), Color.argb(32, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.35f, 1.0f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, orbR, specPaint)

        canvas.restoreToCount(saveCount)

        // 5. Crisp Liquid Glass rim border
        rimPaint.strokeWidth = (orbR * 0.045f).coerceAtLeast(1.5f)
        rimPaint.color = Color.argb(135, 235, 245, 255)
        canvas.drawCircle(cx, cy, orbR - rimPaint.strokeWidth * 0.5f, rimPaint)
    }

    private fun tintForState(argb: Int): Int {
        return when (orbState) {
            OrbState.ERROR -> Color.argb(Color.alpha(argb), 255, (Color.green(argb) * 0.35f).toInt(), 70)
            OrbState.SUCCESS -> Color.argb(Color.alpha(argb), (Color.red(argb) * 0.25f).toInt(), 235, (Color.blue(argb) * 0.8f).toInt())
            else -> argb
        }
    }
}
