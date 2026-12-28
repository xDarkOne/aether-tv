package dev.xdark.aethertv.vidda

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import dev.xdark.aethertv.platform.JmgoSettingsTranslator

/**
 * Non-blocking focus tracker for stock Chinese JMGO settings (`com.jmgo.setting.x`).
 *
 * All Accessibility Binder IPC (`windows`, `findFocus`, tree traversal, dictionary lookup) runs
 * strictly off the main AccessibilityService thread on a dedicated [HandlerThread], and never
 * mutates `service.serviceInfo` at runtime so `onKeyEvent` stays sub-millisecond with zero key repeats.
 */
class JmgoSettingsAccessibilityTracker(
    private val service: AccessibilityService,
) {
    private val overlay = JmgoSettingsTranslatorOverlay(service)
    private val workerThread = HandlerThread("AetherJmgoTranslator").apply { start() }
    private val workerHandler = Handler(workerThread.looper)

    @Volatile
    private var enabled = true
    @Volatile
    private var settingsVisible = false
    @Volatile
    private var destroyed = false
    private var lastSectionZh: String? = null

    private val refreshRunnable = Runnable { refreshOnWorker() }

    fun warmUp() {
        if (!destroyed && enabled) {
            overlay.warmUp()
        }
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        if (!on) {
            deactivate()
        } else {
            overlay.warmUp()
            scheduleRefresh(50L)
        }
    }

    fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (destroyed || !enabled) return
        val pkg = event.packageName?.toString().orEmpty()
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_SELECTED -> {
                if (pkg == TARGET_PACKAGE) {
                    settingsVisible = true
                    scheduleRefresh(25L)
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (pkg == TARGET_PACKAGE) {
                    settingsVisible = true
                    scheduleRefresh(60L)
                } else if (settingsVisible) {
                    scheduleRefresh(80L)
                }
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                if (pkg == TARGET_PACKAGE || settingsVisible) {
                    scheduleRefresh(60L)
                }
            }
        }
    }

    fun onKeyEvent(event: KeyEvent) {
        if (destroyed || !enabled || !settingsVisible) return
        if (event.action != KeyEvent.ACTION_UP) return
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BACK -> scheduleRefresh(65L)
        }
    }

    fun onScreenOff() {
        deactivate()
    }

    fun onHideAll() {
        deactivate()
    }

    fun destroy() {
        destroyed = true
        settingsVisible = false
        workerHandler.removeCallbacksAndMessages(null)
        runCatching { workerThread.quitSafely() }
        overlay.destroy()
    }

    private fun deactivate() {
        settingsVisible = false
        lastSectionZh = null
        workerHandler.removeCallbacks(refreshRunnable)
        overlay.hide()
    }

    private fun scheduleRefresh(delayMs: Long) {
        if (destroyed || !enabled) return
        workerHandler.removeCallbacks(refreshRunnable)
        workerHandler.postDelayed(refreshRunnable, delayMs)
    }

    private fun findTargetWindowRoot(): AccessibilityNodeInfo? {
        val active = runCatching { service.rootInActiveWindow }.getOrNull()
        if (active != null && active.packageName?.toString() == TARGET_PACKAGE) {
            return active
        }
        val wins = runCatching { service.windows }.getOrNull() ?: return null
        return wins
            .filter { w -> runCatching { w.root?.packageName?.toString() == TARGET_PACKAGE }.getOrDefault(false) }
            .maxByOrNull { it.layer }
            ?.root
    }

    private fun refreshOnWorker() {
        if (destroyed || !enabled) return
        val root = findTargetWindowRoot()
        if (root == null) {
            if (settingsVisible) {
                settingsVisible = false
                overlay.hide()
            }
            return
        }
        settingsVisible = true

        val focused = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        val targetNode = resolveFocusedItem(focused, root)
        if (targetNode == null) {
            overlay.hide()
            return
        }

        val isLeftModuleItem = isInsideId(targetNode, "list_module")
        val extracted = extractItemFields(targetNode, root, isLeftModuleItem)
        if (extracted == null) {
            overlay.hide()
            return
        }
        if (isLeftModuleItem && JmgoSettingsTranslator.containsCjk(extracted.title)) {
            lastSectionZh = extracted.title
        }

        val translator = JmgoSettingsTranslator.getInstance(service)
        val sectionRes = extracted.section?.let { translator.translate(it) }
        val titleRes = translator.translate(extracted.title)
        val valueRes = extracted.value?.let { translator.translate(it) }
        val subtitleRes = extracted.subtitle?.let { translator.translate(it) }

        val hasAnyCjk = JmgoSettingsTranslator.containsCjk(extracted.title) ||
            (extracted.value != null && JmgoSettingsTranslator.containsCjk(extracted.value)) ||
            (extracted.subtitle != null && JmgoSettingsTranslator.containsCjk(extracted.subtitle)) ||
            (extracted.section != null && JmgoSettingsTranslator.containsCjk(extracted.section))

        if (!hasAnyCjk) {
            overlay.hide()
            return
        }

        val origParts = buildList {
            if (JmgoSettingsTranslator.containsCjk(extracted.title)) add(extracted.title)
            val v = extracted.value
            if (v != null && v != extracted.title && JmgoSettingsTranslator.containsCjk(v)) add(v)
        }

        val screenWidth = service.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val bounds = Rect()
        targetNode.getBoundsInScreen(bounds)
        val dockLeft = !bounds.isEmpty && bounds.centerX() > (screenWidth * 0.56f).toInt()

        overlay.show(
            JmgoSettingsTranslatorOverlay.CardModel(
                sectionRu = sectionRes?.text?.takeIf { it != titleRes.text },
                titleRu = titleRes.text,
                valueRu = valueRes?.text?.takeIf { it != titleRes.text },
                subtitleRu = subtitleRes?.text?.takeIf { it != titleRes.text && it != valueRes?.text },
                originalZh = origParts.joinToString("  ·  "),
                dockLeft = dockLeft,
            ),
        )
    }

    /**
     * Resolves the real item row when focus lands on a list container (such as JMGO's left
     * category `list_module`, where the container is `focused=true` and the active row is
     * `selected=true`), or climbs from a leaf TextView up to its parent ConfigItem row.
     */
    private fun resolveFocusedItem(focused: AccessibilityNodeInfo?, root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (focused == null) {
            return findDirectSelectedRow(root, depth = 0)
        }
        val resId = focused.viewIdResourceName?.substringAfterLast('/').orEmpty()
        if (resId == "list_module" || looksLikeListContainer(focused)) {
            findDirectSelectedRow(focused, depth = 0)?.let { return it }
        }
        if (focused.childCount == 0) {
            var cur: AccessibilityNodeInfo = focused
            repeat(3) {
                val parent = cur.parent ?: return focused
                val cls = parent.className?.toString().orEmpty()
                if (cls.contains("ConfigItem") || parent.isFocusable || parent.isClickable) {
                    return parent
                }
                cur = parent
            }
        }
        return focused
    }

    private fun looksLikeListContainer(node: AccessibilityNodeInfo): Boolean {
        val cls = node.className?.toString().orEmpty()
        if (cls.contains("RecyclerView") || cls.contains("ListView") || cls.contains("GridView")) return true
        // JMGO's left menu `list_module` is a LinearLayout with 4+ sibling row children
        if (node.childCount >= 4) {
            var hasSelectedChild = false
            for (i in 0 until node.childCount) {
                val ch = runCatching { node.getChild(i) }.getOrNull() ?: continue
                if (ch.isSelected) {
                    hasSelectedChild = true
                    break
                }
            }
            if (hasSelectedChild) return true
        }
        return false
    }

    private fun findDirectSelectedRow(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 3) return null
        val count = node.childCount
        for (i in 0 until count) {
            val ch = runCatching { node.getChild(i) }.getOrNull() ?: continue
            if (!ch.isVisibleToUser) continue
            if (ch.isSelected) return ch
            findDirectSelectedRow(ch, depth + 1)?.let { return it }
        }
        return null
    }

    private fun isInsideId(node: AccessibilityNodeInfo, targetId: String): Boolean {
        var cur: AccessibilityNodeInfo? = node
        repeat(6) {
            val n = cur ?: return false
            if (n.viewIdResourceName?.substringAfterLast('/') == targetId) return true
            cur = n.parent
        }
        return false
    }

    private data class RawItem(
        val section: String?,
        val title: String,
        val value: String?,
        val subtitle: String?,
    )

    private data class TextPiece(
        val text: String,
        val resId: String,
        val bounds: Rect,
    )

    private fun extractItemFields(
        container: AccessibilityNodeInfo,
        root: AccessibilityNodeInfo,
        isLeftModuleItem: Boolean,
    ): RawItem? {
        val pieces = ArrayList<TextPiece>(6)
        collectTextPieces(container, pieces, depth = 0, maxDepth = 4)
        if (pieces.isEmpty()) return null

        var title: String? = null
        var value: String? = null
        var subtitle: String? = null

        for (p in pieces) {
            val id = p.resId.lowercase()
            when {
                title == null && (id.contains("title") && !id.contains("sub")) -> title = p.text
                subtitle == null && (id.contains("sub") || id.contains("tip") || id.contains("summary") || id.contains("desc")) -> subtitle = p.text
                value == null && (id.contains("value") || id.contains("status") || id.contains("select") || id.contains("switch") || id.contains("right")) -> value = p.text
            }
        }

        val used = HashSet<String>().apply {
            title?.let(::add)
            value?.let(::add)
            subtitle?.let(::add)
        }
        for (p in pieces) {
            if (!used.add(p.text)) continue
            when {
                title == null -> title = p.text
                value == null && p.text.length <= 32 -> value = p.text
                subtitle == null -> subtitle = p.text
            }
        }

        val finalTitle = title ?: return null

        if (!isLeftModuleItem && value == null) {
            val checked = findCheckableState(container, depth = 0)
            if (checked != null) {
                value = if (checked) "开启" else "关闭"
            }
        }

        val section = if (isLeftModuleItem) {
            null
        } else {
            findActiveSectionTitle(root, exclude = finalTitle)
        }
        return RawItem(section = section, title = finalTitle, value = value, subtitle = subtitle)
    }

    private fun findActiveSectionTitle(root: AccessibilityNodeInfo, exclude: String): String? {
        // 1. Sub-page explicit header title (`tv_title` / `page_title`) if present
        for (headerId in listOf("tv_title", "page_title", "title_bar_title")) {
            val headerNodes = runCatching { root.findAccessibilityNodeInfosByViewId("$TARGET_PACKAGE:id/$headerId") }.getOrNull()
            val txt = headerNodes?.firstOrNull()?.text?.toString()?.trim()
            if (!txt.isNullOrEmpty() && txt != exclude && JmgoSettingsTranslator.containsCjk(txt)) {
                return txt
            }
        }
        // 2. Selected category in JMGO's left `list_module` (visible when left rail is expanded)
        val listNodes = runCatching { root.findAccessibilityNodeInfosByViewId("$TARGET_PACKAGE:id/list_module") }.getOrNull()
        val listMod = listNodes?.firstOrNull()
        if (listMod != null) {
            val selectedRow = findDirectSelectedRow(listMod, depth = 0)
            if (selectedRow != null) {
                val ps = ArrayList<TextPiece>(3)
                collectTextPieces(selectedRow, ps, depth = 0, maxDepth = 3)
                ps.firstOrNull { it.text != exclude && JmgoSettingsTranslator.containsCjk(it.text) }?.text?.let {
                    lastSectionZh = it
                    return it
                }
            }
        }
        // 3. Remembered section title when the left rail collapses to icons
        return lastSectionZh?.takeIf { it != exclude }
    }

    private fun collectTextPieces(
        node: AccessibilityNodeInfo,
        out: MutableList<TextPiece>,
        depth: Int,
        maxDepth: Int,
    ) {
        if (depth > maxDepth || out.size >= 12) return
        val rawText = node.text?.toString()?.trim().orEmpty()
        val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()
        val chosen = rawText.ifEmpty { rawDesc }
        if (chosen.isNotEmpty() && out.none { it.text == chosen }) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val resId = node.viewIdResourceName?.substringAfterLast('/').orEmpty()
            out.add(TextPiece(text = chosen, resId = resId, bounds = rect))
        }
        val count = node.childCount
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            if (child.isVisibleToUser) {
                collectTextPieces(child, out, depth + 1, maxDepth)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun findCheckableState(node: AccessibilityNodeInfo, depth: Int): Boolean? {
        if (depth > 3) return null
        if (node.isCheckable) return node.isChecked
        val count = node.childCount
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            findCheckableState(child, depth + 1)?.let { return it }
        }
        return null
    }

    companion object {
        const val TARGET_PACKAGE = "com.jmgo.setting.x"
    }
}
