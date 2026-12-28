package dev.xdark.aethertv.vidda

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Compact fixed Liquid Glass translation card shown while navigating stock Chinese JMGO
 * Bonfire OS settings (`com.jmgo.setting.x`).
 *
 * Keeps a single persistent overlay window attached (`VISIBLE` / `GONE`) instead of calling
 * `WindowManager.addView` / `removeViewImmediate` repeatedly — avoiding Android 14
 * `AccessibilityManagerService: wait for adding window timeout` (500ms) stalls during D-pad input.
 */
class JmgoSettingsTranslatorOverlay(private val context: Context) {

    data class CardModel(
        val sectionRu: String?,
        val titleRu: String,
        val valueRu: String?,
        val subtitleRu: String?,
        val originalZh: String,
        val dockLeft: Boolean,
    )

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var root: LinearLayout? = null
    private var headerView: TextView? = null
    private var titleView: TextView? = null
    private var valuePillView: TextView? = null
    private var subtitleView: TextView? = null
    private var originalView: TextView? = null

    private var attached = false
    private var visible = false
    private var dockedLeft = false
    private var lastModel: CardModel? = null
    private var destroyed = false

    /** Pre-attach the hidden overlay once after service startup so first show never stalls input. */
    fun warmUp() {
        handler.postDelayed({
            if (destroyed || attached) return@postDelayed
            ensureAttached(dockLeft = false, startHidden = true)
        }, WARMUP_DELAY_MS)
    }

    fun show(model: CardModel) {
        handler.post {
            if (destroyed) return@post
            if (visible && model == lastModel) return@post
            ensureAttached(dockLeft = model.dockLeft, startHidden = false)
            val view = root ?: return@post
            bind(model)
            if (dockedLeft != model.dockLeft && attached) {
                val gravity = (if (model.dockLeft) Gravity.START else Gravity.END) or Gravity.BOTTOM
                runCatching { wm.updateViewLayout(view, createLayoutParams(gravity)) }
                dockedLeft = model.dockLeft
            }
            if (!visible) {
                view.animate().cancel()
                view.alpha = 0f
                view.visibility = View.VISIBLE
                view.animate().alpha(1f).setDuration(FADE_IN_MS).start()
                visible = true
            }
            lastModel = model
        }
    }

    fun hide() {
        handler.post {
            lastModel = null
            val view = root ?: return@post
            if (!visible && view.visibility != View.VISIBLE) return@post
            visible = false
            view.animate().cancel()
            view.animate()
                .alpha(0f)
                .setDuration(FADE_OUT_MS)
                .withEndAction {
                    if (!visible) view.visibility = View.GONE
                }
                .start()
        }
    }

    fun destroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        lastModel = null
        visible = false
        val view = root ?: return
        view.animate().cancel()
        if (attached || view.isAttachedToWindow) {
            runCatching { wm.removeViewImmediate(view) }
            attached = view.isAttachedToWindow
        }
    }

    private fun ensureAttached(dockLeft: Boolean, startHidden: Boolean) {
        ensureView()
        val view = root ?: return
        if (attached || view.isAttachedToWindow) {
            attached = true
            return
        }
        view.visibility = if (startHidden) View.GONE else View.VISIBLE
        view.alpha = if (startHidden) 0f else 1f
        val gravity = (if (dockLeft) Gravity.START else Gravity.END) or Gravity.BOTTOM
        runCatching { wm.addView(view, createLayoutParams(gravity)) }
        attached = view.isAttachedToWindow
        dockedLeft = dockLeft
    }

    private fun bind(model: CardModel) {
        val section = model.sectionRu?.takeIf { it.isNotBlank() }
        headerView?.text = if (section != null) {
            "ПЕРЕВОД JMGO  ·  ${section.uppercase()}"
        } else {
            "ПЕРЕВОД JMGO"
        }

        titleView?.text = model.titleRu

        val valueText = model.valueRu?.takeIf { it.isNotBlank() }
        valuePillView?.apply {
            if (valueText != null) {
                visibility = View.VISIBLE
                text = valueText
                applyValuePillStyle(this, valueText)
            } else {
                visibility = View.GONE
            }
        }

        val subText = model.subtitleRu?.takeIf { it.isNotBlank() }
        subtitleView?.apply {
            if (subText != null) {
                visibility = View.VISIBLE
                text = subText
            } else {
                visibility = View.GONE
            }
        }

        val orig = model.originalZh.takeIf { it.isNotBlank() }
        originalView?.apply {
            if (orig != null) {
                visibility = View.VISIBLE
                text = orig
            } else {
                visibility = View.GONE
            }
        }
    }

    private fun applyValuePillStyle(view: TextView, value: String) {
        val lower = value.lowercase()
        val (bgHex, strokeHex, textHex) = when {
            lower == "вкл" || lower == "включено" || lower == "подключено" || lower == "активно" ->
                Triple("#2E30D158", "#6630D158", "#FF6BF08C")
            lower == "выкл" || lower == "выключено" || lower == "отключено" || lower == "нет" ->
                Triple("#24FFFFFF", "#40FFFFFF", "#FFC4CEDE")
            else ->
                Triple("#2B5AC8FA", "#595AC8FA", "#FF9CE0FF")
        }
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(bgHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
        view.setTextColor(Color.parseColor(textHex))
    }

    private fun ensureView() {
        if (root != null) return

        val cardBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#EA121929"),
                Color.parseColor("#DF0A0F1B"),
            ),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.parseColor("#4CFFFFFF"))
        }

        val dotBox = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                marginEnd = dp(7)
            }
        }
        dotBox.addView(
            View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#4D5AC8FA"))
                }
                layoutParams = FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER)
            },
        )
        dotBox.addView(
            View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#FF5AC8FA"))
                }
                layoutParams = FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER)
            },
        )

        val header = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(Color.parseColor("#A6BFE3FF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(dotBox)
            addView(header)
        }

        val title = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(7)
            }
        }

        val valuePill = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(11), dp(4), dp(11), dp(4))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
            }
        }

        val subtitle = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#CCD8E4F8"))
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1.0f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(7)
            }
        }

        val original = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#66FFFFFF"))
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(9)
            }
        }

        headerView = header
        titleView = title
        valuePillView = valuePill
        subtitleView = subtitle
        originalView = original

        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            elevation = dp(12).toFloat()
            minimumWidth = dp(240)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            addView(headerRow)
            addView(title)
            addView(valuePill)
            addView(subtitle)
            addView(original)
        }
    }

    private fun createLayoutParams(gravity: Int): WindowManager.LayoutParams = WindowManager.LayoutParams(
        dp(CARD_MAX_WIDTH_DP),
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        this.x = dp(MARGIN_X_DP)
        this.y = dp(MARGIN_Y_DP)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    private companion object {
        const val CARD_MAX_WIDTH_DP = 410
        const val MARGIN_X_DP = 32
        const val MARGIN_Y_DP = 30
        const val FADE_IN_MS = 120L
        const val FADE_OUT_MS = 110L
        const val WARMUP_DELAY_MS = 1_200L
    }
}
