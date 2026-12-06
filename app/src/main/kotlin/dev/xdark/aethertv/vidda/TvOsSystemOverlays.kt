package dev.xdark.aethertv.vidda

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.model.InputStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SwitcherAppEntry(
    val packageName: String,
    val label: String,
    val banner: Drawable?,
    val icon: Drawable?,
)

/**
 * Authentic Apple tvOS App Switcher overlay (Reference Screenshot 3) rendered in
 * TYPE_ACCESSIBILITY_OVERLAY over any app:
 * - Horizontal carousel of large rounded Liquid Glass cards
 * - Left/Right to choose app, OK to switch, UP to close (force-stop), BACK to dismiss.
 */
class TvOsAppSwitcherOverlay(
    private val context: Context,
    private val onSwitchTo: (String) -> Unit,
    private val onCloseApp: (String) -> Unit,
    private val onOpenHome: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var rootView: View? = null
    private var items: List<SwitcherAppEntry> = emptyList()
    private var selectedIndex: Int = 0
    private var cardViews: List<LinearLayout> = emptyList()
    private var scrollView: HorizontalScrollView? = null
    private var sawOkDown = false

    val isShowing: Boolean get() = rootView != null

    fun show(packages: List<String>, initialIndex: Int = 0) {
        hide()
        items = resolveEntries(packages)
        selectedIndex = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        sawOkDown = false

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(215, 6, 8, 14))
            alpha = 0f
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(36), dp(54), dp(36), dp(36))
        }

        val header = TextView(context).apply {
            text = "Недавние приложения"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        container.addView(header)

        val subtitle = TextView(context).apply {
            text = if (items.isEmpty()) {
                "Пока нет открытых приложений · OK — на главный экран"
            } else {
                "◀ ▶ выбор  ·  OK открыть  ·  ▲ закрыть приложение  ·  Назад выход"
            }
            setTextColor(Color.argb(170, 230, 236, 246))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(28))
        }
        container.addView(subtitle)

        if (items.isNotEmpty()) {
            val hScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipChildren = false
                clipToPadding = false
            }
            scrollView = hScroll

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(44), dp(24), dp(44), dp(24))
                clipChildren = false
                clipToPadding = false
            }

            val created = mutableListOf<LinearLayout>()
            items.forEachIndexed { idx, entry ->
                val card = buildAppCard(entry, ::dp)
                val lp = LinearLayout.LayoutParams(dp(236), dp(176)).apply {
                    marginEnd = if (idx < items.lastIndex) dp(22) else 0
                }
                row.addView(card, lp)
                created += card
            }
            cardViews = created
            hScroll.addView(row)
            container.addView(
                hScroll,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            updateSelection(animate = false)
        }

        val centerLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
        root.addView(container, centerLp)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )

        runCatching {
            wm.addView(root, params)
            rootView = root
            root.animate().alpha(1f).setDuration(170).start()
        }
    }

    private fun buildAppCard(entry: SwitcherAppEntry, dp: (Int) -> Int): LinearLayout {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
        }

        val frame = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(220, 28, 34, 48), Color.argb(235, 14, 18, 28)),
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
            clipToOutline = true
        }

        val img = ImageView(context).apply {
            if (entry.banner != null) {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(entry.banner)
            } else if (entry.icon != null) {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(44), dp(24), dp(44), dp(24))
                setImageDrawable(entry.icon)
            }
        }
        frame.addView(
            img,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        wrapper.addView(frame, LinearLayout.LayoutParams(dp(236), dp(138)))

        val label = TextView(context).apply {
            text = entry.label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(10), dp(6), 0)
        }
        wrapper.addView(label)
        return wrapper
    }

    private fun updateSelection(animate: Boolean) {
        val density = context.resources.displayMetrics.density
        val strokeFocused = (2.5f * density).toInt()
        val strokeNormal = (1f * density).toInt()

        cardViews.forEachIndexed { idx, card ->
            val selected = idx == selectedIndex
            val frame = card.getChildAt(0)
            val bg = frame.background as? GradientDrawable
            bg?.setStroke(
                if (selected) strokeFocused else strokeNormal,
                if (selected) Color.WHITE else Color.argb(75, 255, 255, 255),
            )
            val targetScale = if (selected) 1.09f else 0.94f
            val targetAlpha = if (selected) 1.0f else 0.68f
            if (animate) {
                card.animate().scaleX(targetScale).scaleY(targetScale).alpha(targetAlpha).setDuration(150).start()
            } else {
                card.scaleX = targetScale
                card.scaleY = targetScale
                card.alpha = targetAlpha
            }
        }

        cardViews.getOrNull(selectedIndex)?.let { chosen ->
            scrollView?.post {
                val targetX = (chosen.left - (scrollView?.width ?: 0) / 2 + chosen.width / 2).coerceAtLeast(0)
                scrollView?.smoothScrollTo(targetX, 0)
            }
        }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isShowing) return false
        val code = event.keyCode
        val action = event.action

        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (action == KeyEvent.ACTION_UP) hide()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (action == KeyEvent.ACTION_DOWN && items.isNotEmpty()) {
                    selectedIndex = (selectedIndex - 1).coerceAtLeast(0)
                    updateSelection(animate = true)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (action == KeyEvent.ACTION_DOWN && items.isNotEmpty()) {
                    selectedIndex = (selectedIndex + 1).coerceAtMost(items.lastIndex)
                    updateSelection(animate = true)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (action == KeyEvent.ACTION_UP && items.isNotEmpty()) {
                    val pkg = items[selectedIndex].packageName
                    onCloseApp(pkg)
                    val remaining = items.map { it.packageName }.filterNot { it == pkg }
                    if (remaining.isEmpty()) {
                        hide()
                    } else {
                        show(remaining, selectedIndex.coerceAtMost(remaining.lastIndex))
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    sawOkDown = true
                } else if (action == KeyEvent.ACTION_UP && sawOkDown) {
                    sawOkDown = false
                    val pkg = items.getOrNull(selectedIndex)?.packageName
                    hide()
                    if (pkg != null) onSwitchTo(pkg) else onOpenHome()
                }
                return true
            }
        }
        return false
    }

    fun hide() {
        val view = rootView ?: return
        rootView = null
        cardViews = emptyList()
        scrollView = null
        runCatching { wm.removeViewImmediate(view) }
    }

    private fun resolveEntries(packages: List<String>): List<SwitcherAppEntry> {
        val pm = context.packageManager
        return packages.mapNotNull { pkg ->
            runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(appInfo).toString().ifBlank { pkg }
                val banner = runCatching { pm.getApplicationBanner(appInfo) }.getOrNull()
                val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
                SwitcherAppEntry(pkg, label, banner, icon)
            }.getOrNull()
        }
    }
}

/**
 * Floating tvOS 27 Bento Control Center rendered in TYPE_ACCESSIBILITY_OVERLAY over ANY app
 * when long-pressing the Vidda Home button (like Apple TV Control Center & Monet Action Dock!).
 */
class GlobalControlCenterOverlay(
    private val context: Context,
    private val onOpenHome: () -> Unit,
    private val onOpenSwitcher: () -> Unit,
    private val onSelectInput: (InputSource) -> Unit,
    private val onVolumeDelta: (Int) -> Unit,
    private val onToggleMute: () -> Unit,
    private val onOpenProjectorSettings: () -> Unit,
    private val onSleepProjector: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var rootView: View? = null
    private var actionViews: List<LinearLayout> = emptyList()
    private var actions: List<Pair<String, () -> Unit>> = emptyList()
    private var selectedIndex = 0
    private var sawOkDown = false
    private var showingHdmi = false
    private var cachedInputs: List<InputSource> = emptyList()

    val isShowing: Boolean get() = rootView != null

    fun show(inputs: List<InputSource>, openHdmiPage: Boolean = false) {
        hide()
        cachedInputs = inputs
        showingHdmi = openHdmiPage
        selectedIndex = 0
        sawOkDown = false

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(115, 4, 6, 12))
            alpha = 0f
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(232, 22, 28, 42), Color.argb(242, 12, 15, 24)),
            ).apply {
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.argb(100, 255, 255, 255))
            }
        }

        val timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val header = TextView(context).apply {
            text = if (showingHdmi) "Входы HDMI · $timeText" else "Aether TV · $timeText"
            setTextColor(Color.argb(235, 245, 248, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(6), 0, dp(6), dp(12))
        }
        panel.addView(header)

        val builtActions: List<Pair<String, () -> Unit>> = if (showingHdmi) {
            cachedInputs.map { src ->
                val badge = when (val s = src.status) {
                    is InputStatus.Working -> "🟢  ${src.name}  ·  ${s.deviceName ?: "Активно"}"
                    InputStatus.Connected -> "🟡  ${src.name}  ·  Кабель / спит"
                    InputStatus.Empty -> "⚪  ${src.name}  ·  Пусто"
                    InputStatus.Unknown -> "📺  ${src.name}"
                }
                badge to {
                    hide()
                    onSelectInput(src)
                }
            } + ("← Назад" to { show(cachedInputs, openHdmiPage = false) })
        } else {
            val working = cachedInputs.firstOrNull { it.status is InputStatus.Working }
            val connected = cachedInputs.firstOrNull { it.status is InputStatus.Connected }
            val activeHdmi = when {
                working != null -> "🟢 ${(working.status as InputStatus.Working).deviceName ?: working.name}"
                connected != null -> "🟡 ${connected.name}"
                else -> "Переключить"
            }
            listOf(
                "🏠  Главный экран Aether TV" to {
                    hide()
                    onOpenHome()
                },
                "🗂  Недавние приложения" to {
                    hide()
                    onOpenSwitcher()
                },
                "📺  HDMI  ·  $activeHdmi" to {
                    if (cachedInputs.isNotEmpty()) show(cachedInputs, openHdmiPage = true)
                },
                "🔊  Громкость +" to { onVolumeDelta(+1) },
                "🔉  Громкость −" to { onVolumeDelta(-1) },
                "🔇  Без звука (Mute)" to { onToggleMute() },
                "⚙  Настройки проектора" to {
                    hide()
                    onOpenProjectorSettings()
                },
                "⏻  Выключить проектор" to {
                    hide()
                    onSleepProjector()
                },
            )
        }

        actions = builtActions
        val rows = mutableListOf<LinearLayout>()
        builtActions.forEachIndexed { idx, (title, _) ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.argb(38, 255, 255, 255))
                }
            }
            val tv = TextView(context).apply {
                text = title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(tv)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = if (idx < builtActions.lastIndex) dp(7) else 0
            }
            panel.addView(row, lp)
            rows += row
        }
        actionViews = rows
        updateSelection()

        val lp = FrameLayout.LayoutParams(dp(296), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(24)
            rightMargin = dp(28)
        }
        root.addView(panel, lp)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )

        runCatching {
            wm.addView(root, params)
            rootView = root
            root.animate().alpha(1f).setDuration(150).start()
        }
    }

    private fun updateSelection() {
        actionViews.forEachIndexed { idx, row ->
            val focused = idx == selectedIndex
            val bg = row.background as? GradientDrawable
            bg?.setColor(if (focused) Color.argb(245, 245, 248, 253) else Color.argb(34, 255, 255, 255))
            val tv = row.getChildAt(0) as? TextView
            tv?.setTextColor(if (focused) Color.rgb(10, 13, 20) else Color.WHITE)
        }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isShowing) return false
        val code = event.keyCode
        val action = event.action

        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (action == KeyEvent.ACTION_UP) {
                    if (showingHdmi) show(cachedInputs, openHdmiPage = false) else hide()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (action == KeyEvent.ACTION_DOWN && actions.isNotEmpty()) {
                    selectedIndex = (selectedIndex - 1).coerceAtLeast(0)
                    updateSelection()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (action == KeyEvent.ACTION_DOWN && actions.isNotEmpty()) {
                    selectedIndex = (selectedIndex + 1).coerceAtMost(actions.lastIndex)
                    updateSelection()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    sawOkDown = true
                } else if (action == KeyEvent.ACTION_UP && sawOkDown) {
                    sawOkDown = false
                    actions.getOrNull(selectedIndex)?.second?.invoke()
                }
                return true
            }
        }
        return false
    }

    fun hide() {
        val view = rootView ?: return
        rootView = null
        actionViews = emptyList()
        actions = emptyList()
        runCatching { wm.removeViewImmediate(view) }
    }
}
