package dev.xdark.aethertv.voice

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import java.util.Locale

/**
 * Accessibility-based voice search & dictation typers running inside `:remote`
 * [dev.xdark.aethertv.vidda.AetherAccessibilityService].
 *
 * 1. [KIND_FOCUSED_FIELD]: Universal dictation into ANY focused/visible editable field across ANY Android TV app.
 * 2. [KIND_FUTUBA]: Opens Futuba search if needed, injects query via ACTION_SET_TEXT, and submits IME Enter.
 * 3. [KIND_RUTUBE]: Types query letter-by-letter into Rutube TV's custom on-screen keyboard,
 *    showing a subtle Liquid Glass top hint pill if the user hasn't opened Rutube's search panel yet.
 */
class AppSearchTypers(private val service: AccessibilityService) {

    private val handler = Handler(Looper.getMainLooper())
    private var activeTaskToken = 0
    private var hintView: TextView? = null

    fun cancelAll() {
        activeTaskToken++
        handler.removeCallbacksAndMessages(null)
        hideHint()
    }

    fun hasFocusedEditableField(): Boolean = findBestEditableNode() != null

    fun run(kind: String, query: String, submit: Boolean) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        cancelAll()
        val token = ++activeTaskToken

        when (kind) {
            KIND_FOCUSED_FIELD -> runFocusedFieldInjection(token, trimmed, submit, attempt = 0)
            KIND_FUTUBA -> runFutubaTyper(token, trimmed, startedAt = SystemClock.uptimeMillis(), clickedSearch = false)
            KIND_RUTUBE -> runRutubeTyper(token, trimmed, startedAt = SystemClock.uptimeMillis())
        }
    }

    // --- 1. Universal Editable Field Dictation (ANY App) ---

    private fun runFocusedFieldInjection(token: Int, query: String, submit: Boolean, attempt: Int) {
        if (token != activeTaskToken) return
        val node = findBestEditableNode()
        if (node != null) {
            runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            val setOk = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)
            if (setOk && submit) {
                handler.postDelayed({
                    if (token != activeTaskToken) return@postDelayed
                    submitImeAction(node)
                }, 220L)
            }
            return
        }
        if (attempt < 8) {
            handler.postDelayed({ runFocusedFieldInjection(token, query, submit, attempt + 1) }, 200L)
        }
    }

    // --- 2. Futuba Typer (me.pnsrc.futuba) ---

    private fun runFutubaTyper(
        token: Int,
        query: String,
        startedAt: Long,
        clickedSearch: Boolean,
    ) {
        if (token != activeTaskToken) return
        if (SystemClock.uptimeMillis() - startedAt > FUTUBA_TIMEOUT_MS) return

        val roots = allPackageRoots(VoiceAppRouter.PKG_FUTUBA)
        if (roots.isEmpty()) {
            handler.postDelayed({ runFutubaTyper(token, query, startedAt, clickedSearch) }, 250L)
            return
        }

        // First look for an EditText / editable field directly
        val editNode = roots.firstNotNullOfOrNull { findEditableRecursive(it) }
        if (editNode != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            runCatching { editNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            val ok = runCatching { editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)
            if (ok) {
                handler.postDelayed({
                    if (token != activeTaskToken) return@postDelayed
                    submitImeAction(editNode)
                }, 260L)
                return
            }
        }

        // If EditText isn't visible yet, click "Поиск" button inside Futuba
        var nextClicked = clickedSearch
        if (!clickedSearch) {
            val searchBtn = roots.firstNotNullOfOrNull { root ->
                findNodeMatching(root) { n ->
                    val txt = n.text?.toString().orEmpty()
                    val desc = n.contentDescription?.toString().orEmpty()
                    (txt.equals("Поиск", ignoreCase = true) ||
                        desc.equals("Поиск", ignoreCase = true) ||
                        txt.equals("Search", ignoreCase = true) ||
                        desc.equals("Search", ignoreCase = true)) &&
                        (n.isClickable || n.parent?.isClickable == true)
                }
            }
            if (searchBtn != null) {
                val clickTarget = if (searchBtn.isClickable) searchBtn else searchBtn.parent
                runCatching { clickTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                nextClicked = true
            }
        }

        handler.postDelayed({ runFutubaTyper(token, query, startedAt, nextClicked) }, 280L)
    }

    // --- 3. Rutube TV On-Screen Keyboard Typer ---

    private fun runRutubeTyper(token: Int, query: String, startedAt: Long) {
        if (token != activeTaskToken) return
        val elapsed = SystemClock.uptimeMillis() - startedAt
        if (elapsed > RUTUBE_TIMEOUT_MS) {
            hideHint()
            return
        }

        val roots = allPackageRoots(VoiceAppRouter.PKG_RUTUBE_TV) + allPackageRoots(VoiceAppRouter.PKG_RUTUBE_OLD)
        if (roots.isEmpty()) {
            handler.postDelayed({ runRutubeTyper(token, query, startedAt) }, 300L)
            return
        }

        // Check if Rutube has an editable field directly first
        val editNode = roots.firstNotNullOfOrNull { findEditableRecursive(it) }
        if (editNode != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            if (runCatching { editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)) {
                hideHint()
                handler.postDelayed({
                    if (token != activeTaskToken) return@postDelayed
                    submitImeAction(editNode)
                }, 260L)
                return
            }
        }

        // Otherwise check if Rutube's custom on-screen keyboard is open (look for single-letter keys like "а" or "a")
        val hasOsk = roots.any { root ->
            findKeyboardKey(root, "а") != null || findKeyboardKey(root, "a") != null
        }
        if (hasOsk) {
            hideHint()
            val normalized = query.lowercase(Locale.forLanguageTag("ru")).replace('ё', 'е')
            typeRutubeChar(token, normalized, index = 0, submit = true)
            return
        }

        // Show gentle top hint so user can open Rutube's sidebar Search -> we auto-type immediately!
        if (elapsed > 1_200L && hintView == null) {
            showHint("Откройте «Поиск» в Rutube — я сам введу «$query»")
        }
        handler.postDelayed({ runRutubeTyper(token, query, startedAt) }, 350L)
    }

    private fun findRutubeKeyNode(roots: List<AccessibilityNodeInfo>, ch: Char): AccessibilityNodeInfo? {
        val keyText = if (ch == ' ') "пробел" else ch.toString()
        return roots.firstNotNullOfOrNull { root ->
            findKeyboardKey(root, keyText)
                ?: if (ch == ' ') findKeyboardKey(root, " ") else null
        }
    }

    private fun typeRutubeChar(token: Int, text: String, index: Int, submit: Boolean) {
        if (token != activeTaskToken) return
        val roots = allPackageRoots(VoiceAppRouter.PKG_RUTUBE_TV) + allPackageRoots(VoiceAppRouter.PKG_RUTUBE_OLD)
        if (roots.isEmpty()) return

        if (index >= text.length) {
            if (submit) {
                val submitBtn = roots.firstNotNullOfOrNull { root ->
                    findKeyboardKey(root, "поиск")
                        ?: findKeyboardKey(root, "найти")
                        ?: findKeyboardKey(root, "search")
                        ?: findKeyboardKey(root, "готово")
                }
                if (submitBtn != null) {
                    val clickable = if (submitBtn.isClickable) submitBtn else submitBtn.parent
                    runCatching { clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                }
            }
            return
        }

        val ch = text[index]
        val keyNode = findRutubeKeyNode(roots, ch)

        if (keyNode != null) {
            val clickable = if (keyNode.isClickable) keyNode else keyNode.parent
            runCatching { clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            handler.postDelayed({ typeRutubeChar(token, text, index + 1, submit) }, 75L)
        } else {
            // Prioritize "123" for digits/punctuation, otherwise switch language (EN / RU / ABC / АБВ)
            val langBtn = roots.firstNotNullOfOrNull { root ->
                if (ch.isDigit()) {
                    findKeyboardKey(root, "123")
                        ?: findKeyboardKey(root, "123#")
                } else {
                    findKeyboardKey(root, "en")
                        ?: findKeyboardKey(root, "ru")
                        ?: findKeyboardKey(root, "abc")
                        ?: findKeyboardKey(root, "абв")
                        ?: findKeyboardKey(root, "123")
                }
            }
            if (langBtn != null) {
                val clickable = if (langBtn.isClickable) langBtn else langBtn.parent
                runCatching { clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                handler.postDelayed({ typeRutubeCharRetry(token, text, index, submit) }, 160L)
            } else {
                // Skip unsupported symbol and continue
                handler.postDelayed({ typeRutubeChar(token, text, index + 1, submit) }, 40L)
            }
        }
    }

    private fun typeRutubeCharRetry(token: Int, text: String, index: Int, submit: Boolean) {
        if (token != activeTaskToken || index >= text.length) return
        val roots = allPackageRoots(VoiceAppRouter.PKG_RUTUBE_TV) + allPackageRoots(VoiceAppRouter.PKG_RUTUBE_OLD)
        val ch = text[index]
        val keyNode = findRutubeKeyNode(roots, ch)
        if (keyNode != null) {
            val clickable = if (keyNode.isClickable) keyNode else keyNode.parent
            runCatching { clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        }
        handler.postDelayed({ typeRutubeChar(token, text, index + 1, submit) }, 75L)
    }

    // --- Accessibility Tree Helpers ---

    private fun findBestEditableNode(): AccessibilityNodeInfo? {
        val activeRoot = runCatching { service.rootInActiveWindow }.getOrNull()
        val focused = activeRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && (focused.isEditable || focused.className?.toString()?.contains("EditText") == true)) {
            return focused
        }
        val windows = runCatching { service.windows }.getOrNull().orEmpty()
        for (w in windows) {
            val root = runCatching { w.root }.getOrNull() ?: continue
            val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (f != null && (f.isEditable || f.className?.toString()?.contains("EditText") == true)) {
                return f
            }
        }
        if (activeRoot != null) {
            findEditableRecursive(activeRoot)?.let { return it }
        }
        return null
    }

    private fun allPackageRoots(pkg: String): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        runCatching { service.rootInActiveWindow }
            .getOrNull()
            ?.takeIf { it.packageName?.toString() == pkg }
            ?.let { out.add(it) }
        val windows = runCatching { service.windows }.getOrNull().orEmpty()
        for (w in windows) {
            val root = runCatching { w.root }.getOrNull() ?: continue
            if (root.packageName?.toString() == pkg && out.none { it == root }) {
                out.add(root)
            }
        }
        return out
    }

    private fun findEditableRecursive(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 18) return null
        if (node.isVisibleToUser &&
            (node.isEditable || node.className?.toString()?.contains("EditText") == true)
        ) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findEditableRecursive(child, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findKeyboardKey(node: AccessibilityNodeInfo, labelLower: String, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 18) return null
        if (node.isVisibleToUser) {
            val t = node.text?.toString()?.trim()?.lowercase(Locale("ru"))
            val d = node.contentDescription?.toString()?.trim()?.lowercase(Locale("ru"))
            if (t == labelLower || d == labelLower) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findKeyboardKey(child, labelLower, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findNodeMatching(
        node: AccessibilityNodeInfo,
        depth: Int = 0,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (depth > 18) return null
        if (node.isVisibleToUser && predicate(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNodeMatching(child, depth + 1, predicate)?.let { return it }
        }
        return null
    }

    private fun submitImeAction(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val ok = runCatching {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }.getOrDefault(false)
            if (ok) return
        }
        runCatching { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    }

    // --- Liquid Glass Top Hint Pill (for Rutube sidebar prompt) ---

    private fun showHint(text: String) {
        hideHint()
        val wm = service.getSystemService(WindowManager::class.java) ?: return
        val tv = TextView(service).apply {
            this.text = "🎤  $text"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(20), dp(11), dp(20), dp(11))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#E6101624"))
                setStroke(dp(1), Color.parseColor("#55FFFFFF"))
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(26)
        }
        runCatching {
            wm.addView(tv, lp)
            hintView = tv
        }
    }

    private fun hideHint() {
        val v = hintView ?: return
        hintView = null
        val wm = service.getSystemService(WindowManager::class.java) ?: return
        runCatching { wm.removeViewImmediate(v) }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        service.resources.displayMetrics,
    ).toInt()

    companion object {
        const val KIND_FOCUSED_FIELD = "focused_field"
        const val KIND_FUTUBA = "futuba"
        const val KIND_RUTUBE = "rutube"

        private const val FUTUBA_TIMEOUT_MS = 10_000L
        private const val RUTUBE_TIMEOUT_MS = 15_000L
    }
}
