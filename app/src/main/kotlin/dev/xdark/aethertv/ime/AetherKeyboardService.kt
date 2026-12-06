package dev.xdark.aethertv.ime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import dev.xdark.aethertv.vidda.RemoteBridge
import dev.xdark.aethertv.voice.AppSearchTypers
import dev.xdark.aethertv.voice.VoiceOverlayActivity
import java.util.Locale

/**
 * System-wide Apple tvOS Liquid Glass Android TV keyboard (Option B).
 * Works across ALL apps on Vidda C2 Ultra (LAMPA, TizenTube, Browser, Aether TV, Settings)
 * with ultra-fast zero-lag D-pad navigation, RU / EN / 123 layouts, Shift, Space, Backspace
 * (hold to clear word/field), and IME Search/Done action.
 */
class AetherKeyboardService : InputMethodService() {

    private enum class LayoutMode { RU, EN, SYMBOLS }

    private data class KeySpec(
        val label: String,
        val code: KeyAction,
        val weight: Float = 1f,
        val accent: Boolean = false,
    )

    private sealed interface KeyAction {
        data class CharKey(val ch: Char) : KeyAction
        data object Shift : KeyAction
        data object ToggleLang : KeyAction
        data object ToggleSymbols : KeyAction
        data object Space : KeyAction
        data object VoiceDictate : KeyAction
        data object Backspace : KeyAction
        data object Done : KeyAction
        data object Hide : KeyAction
    }

    private var waitingForDictation = false
    private var waitingDictationSinceMs = 0L
    private var pendingDictatedText: String? = null
    private var pendingDictatedAtMs = 0L
    private var swallowNextKeyUpCode: Int? = null

    private fun commitDictatedText(text: String): Boolean {
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val prefix = if (before.isNotEmpty() && !before.endsWith(' ')) " " else ""
        ic.commitText(prefix + text, 1)
        if (shiftOn && mode != LayoutMode.SYMBOLS) {
            shiftOn = false
            refreshLetterCase()
        }
        return true
    }

    private val dictateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != RemoteBridge.ACTION_DICTATE_RESULT) return
            val now = System.currentTimeMillis()
            if (!waitingForDictation || now - waitingDictationSinceMs > 30_000L) {
                waitingForDictation = false
                return
            }
            waitingForDictation = false
            val text = intent.getStringExtra(RemoteBridge.EXTRA_DICTATE_TEXT)?.trim().orEmpty()
            if (text.isNotEmpty()) {
                if (!commitDictatedText(text)) {
                    // InputConnection is temporarily detached while VoiceOverlayActivity finishes;
                    // buffer text and commit as soon as onStartInputView() rebinds, with an
                    // Accessibility fallback if the host app closed its IME on focus loss.
                    pendingDictatedText = text
                    pendingDictatedAtMs = now
                    handler.postDelayed({
                        val stillPending = pendingDictatedText
                        if (stillPending == text) {
                            pendingDictatedText = null
                            RemoteBridge.sendVoiceRunTyper(
                                this@AetherKeyboardService,
                                AppSearchTypers.KIND_FOCUSED_FIELD,
                                stillPending,
                                submit = false,
                            )
                        }
                    }, 650L)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(
            this,
            dictateReceiver,
            IntentFilter(RemoteBridge.ACTION_DICTATE_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onDestroy() {
        okHeldOnBackspace = false
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(dictateReceiver) }
        super.onDestroy()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        okHeldOnBackspace = false
        handler.removeCallbacks(backspaceClearRunnable)
        super.onFinishInputView(finishingInput)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var rootContainer: FrameLayout? = null
    private var rowsHost: LinearLayout? = null
    private var headerBadge: TextView? = null

    private var lastAlphaMode = if (Locale.getDefault().language == "ru") LayoutMode.RU else LayoutMode.EN
    private var mode: LayoutMode = lastAlphaMode
    private var shiftOn = true
    private var imeActionId = EditorInfo.IME_ACTION_DONE

    private var gridSpecs: List<List<KeySpec>> = emptyList()
    private var gridViews: List<List<TextView>> = emptyList()
    private var focusedRow = 0
    private var focusedCol = 0

    // Long-press OK on Backspace clears entire field
    private var okHeldOnBackspace = false
    private val backspaceClearRunnable = Runnable {
        if (okHeldOnBackspace) {
            clearInputField()
        }
    }

    override fun onCreateInputView(): View {
        val outer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(48), dp(8), dp(48), dp(18))
            setBackgroundColor(Color.TRANSPARENT)
        }

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(22).toFloat()
            setColor(Color.parseColor("#EB0E121D"))
            setStroke(dp(1), Color.parseColor("#44FFFFFF"))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(dp(18), dp(12), dp(18), dp(14))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        val title = TextView(this).apply {
            text = "Aether Keyboard"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#B8FFFFFF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val badge = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#99FFFFFF"))
        }
        headerBadge = badge
        headerRow.addView(title)
        headerRow.addView(badge)

        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rowsHost = rows

        card.addView(headerRow)
        card.addView(rows)
        outer.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ),
        )
        rootContainer = outer
        rebuildKeys(resetFocus = true)
        return outer
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        imeActionId = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (imeActionId == EditorInfo.IME_ACTION_NONE || imeActionId == EditorInfo.IME_ACTION_UNSPECIFIED) {
            imeActionId = EditorInfo.IME_ACTION_DONE
        }
        val pending = pendingDictatedText
        if (pending != null) {
            pendingDictatedText = null
            if (System.currentTimeMillis() - pendingDictatedAtMs <= 12_000L) {
                commitDictatedText(pending)
            }
        }
        val existingBefore = currentInputConnection?.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        shiftOn = existingBefore.isEmpty()
        rebuildKeys(resetFocus = !restarting)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        super.onShowInputRequested(flags, configChange)
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isInputViewShown) return super.onKeyDown(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                moveFocus(0, -1)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                moveFocus(0, +1)
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                moveFocus(-1, 0)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                moveFocus(+1, 0)
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val spec = currentKeySpec() ?: return true
                if (spec.code == KeyAction.Backspace) {
                    if (event.repeatCount == 0) {
                        okHeldOnBackspace = true
                        handler.removeCallbacks(backspaceClearRunnable)
                        handler.postDelayed(backspaceClearRunnable, 550L)
                        activateKey(spec, keyCode)
                    } else if (event.repeatCount > 1) {
                        activateKey(spec, keyCode)
                    }
                } else if (event.repeatCount == 0) {
                    activateKey(spec, keyCode)
                }
                true
            }
            KeyEvent.KEYCODE_DEL -> {
                deleteOneChar()
                true
            }
            KeyEvent.KEYCODE_BACK -> {
                swallowNextKeyUpCode = keyCode
                requestHideSelf(0)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (swallowNextKeyUpCode == keyCode) {
            swallowNextKeyUpCode = null
            return true
        }
        if (!isInputViewShown) return super.onKeyUp(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN -> true
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                okHeldOnBackspace = false
                handler.removeCallbacks(backspaceClearRunnable)
                true
            }
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_BACK -> true
            else -> super.onKeyUp(keyCode, event)
        }
    }

    private fun currentKeySpec(): KeySpec? =
        gridSpecs.getOrNull(focusedRow)?.getOrNull(focusedCol)

    private fun moveFocus(dRow: Int, dCol: Int) {
        if (gridSpecs.isEmpty()) return
        okHeldOnBackspace = false
        handler.removeCallbacks(backspaceClearRunnable)
        val prevRow = focusedRow
        val prevCol = focusedCol
        val rowCount = gridSpecs.size

        if (dRow != 0) {
            val prevWidth = gridSpecs[prevRow].size.coerceAtLeast(1)
            val ratio = (prevCol + 0.5f) / prevWidth
            focusedRow = (prevRow + dRow + rowCount) % rowCount
            val newCols = gridSpecs[focusedRow].size.coerceAtLeast(1)
            focusedCol = (ratio * newCols).toInt().coerceIn(0, newCols - 1)
        } else if (dCol != 0) {
            val cols = gridSpecs[focusedRow].size.coerceAtLeast(1)
            focusedCol = (prevCol + dCol + cols) % cols
        }
        updateKeyVisuals(prevRow, prevCol)
        updateKeyVisuals(focusedRow, focusedCol)
    }

    private fun activateKey(spec: KeySpec, triggerKeyCode: Int = KeyEvent.KEYCODE_UNKNOWN) {
        when (val action = spec.code) {
            is KeyAction.CharKey -> {
                val out = if (shiftOn && mode != LayoutMode.SYMBOLS) {
                    action.ch.uppercaseChar().toString()
                } else {
                    action.ch.toString()
                }
                currentInputConnection?.commitText(out, 1)
                if (shiftOn && mode != LayoutMode.SYMBOLS) {
                    shiftOn = false
                    refreshLetterCase()
                }
            }
            KeyAction.Shift -> {
                if (mode != LayoutMode.SYMBOLS) {
                    shiftOn = !shiftOn
                    refreshLetterCase()
                }
            }
            KeyAction.ToggleLang -> {
                lastAlphaMode = if (lastAlphaMode == LayoutMode.RU) LayoutMode.EN else LayoutMode.RU
                mode = lastAlphaMode
                rebuildKeys(resetFocus = false)
            }
            KeyAction.ToggleSymbols -> {
                mode = if (mode == LayoutMode.SYMBOLS) lastAlphaMode else LayoutMode.SYMBOLS
                rebuildKeys(resetFocus = false)
            }
            KeyAction.Space -> {
                currentInputConnection?.commitText(" ", 1)
            }
            KeyAction.VoiceDictate -> {
                waitingForDictation = true
                waitingDictationSinceMs = System.currentTimeMillis()
                pendingDictatedText = null
                VoiceOverlayActivity.launch(
                    context = this,
                    mode = VoiceOverlayActivity.MODE_DICTATE,
                )
            }
            KeyAction.Backspace -> {
                deleteOneChar()
            }
            KeyAction.Done -> {
                val ic = currentInputConnection
                val handled = ic?.performEditorAction(imeActionId) == true
                if (!handled) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                if (imeActionId != EditorInfo.IME_ACTION_NEXT && imeActionId != EditorInfo.IME_ACTION_PREVIOUS) {
                    // Swallow the matching KEYCODE_DPAD_CENTER/ENTER ACTION_UP so it never leaks
                    // to the underlying app (which could click a Back/Home button and exit search!).
                    if (triggerKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
                        swallowNextKeyUpCode = triggerKeyCode
                    }
                    handler.postDelayed({ requestHideSelf(0) }, 60L)
                }
            }
            KeyAction.Hide -> {
                if (triggerKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
                    swallowNextKeyUpCode = triggerKeyCode
                }
                requestHideSelf(0)
            }
        }
    }

    private fun deleteOneChar() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        }
        val remaining = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (remaining.isEmpty() && !shiftOn && mode != LayoutMode.SYMBOLS) {
            shiftOn = true
            refreshLetterCase()
        }
    }

    private fun clearInputField() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(200, 0)?.length ?: 0
        val after = ic.getTextAfterCursor(200, 0)?.length ?: 0
        if (before > 0 || after > 0) {
            ic.deleteSurroundingText(before, after)
        }
        if (mode != LayoutMode.SYMBOLS) {
            shiftOn = true
            refreshLetterCase()
        }
    }

    private fun buildSpecs(): List<List<KeySpec>> {
        val charRows = when (mode) {
            LayoutMode.RU -> listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбюё")
            LayoutMode.EN -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            LayoutMode.SYMBOLS -> listOf("1234567890", "-_.,!?:;'\"", "()&@#+=*/%")
        }
        val rows = charRows.map { line ->
            line.map { ch ->
                val text = if (shiftOn && mode != LayoutMode.SYMBOLS) ch.uppercase() else ch.toString()
                KeySpec(text, KeyAction.CharKey(ch))
            }
        }.toMutableList()

        val doneLabel = when (imeActionId) {
            EditorInfo.IME_ACTION_SEARCH -> "Поиск"
            EditorInfo.IME_ACTION_GO -> "Перейти"
            EditorInfo.IME_ACTION_NEXT -> "Далее"
            EditorInfo.IME_ACTION_SEND -> "Отпр."
            else -> "Готово"
        }
        val nextLangLabel = if (lastAlphaMode == LayoutMode.RU) "EN" else "RU"
        val symLabel = if (mode == LayoutMode.SYMBOLS) {
            if (lastAlphaMode == LayoutMode.RU) "АБВ" else "ABC"
        } else {
            "?123"
        }

        rows += listOf(
            KeySpec("⇧", KeyAction.Shift, weight = 1.3f, accent = shiftOn && mode != LayoutMode.SYMBOLS),
            KeySpec(nextLangLabel, KeyAction.ToggleLang, weight = 1.3f),
            KeySpec(symLabel, KeyAction.ToggleSymbols, weight = 1.4f, accent = mode == LayoutMode.SYMBOLS),
            KeySpec("🎤", KeyAction.VoiceDictate, weight = 1.3f, accent = true),
            KeySpec("Пробел", KeyAction.Space, weight = 3.2f),
            KeySpec("⌫", KeyAction.Backspace, weight = 1.5f),
            KeySpec(doneLabel, KeyAction.Done, weight = 1.9f, accent = true),
            KeySpec("⌄", KeyAction.Hide, weight = 1.0f),
        )
        return rows
    }

    private fun rebuildKeys(resetFocus: Boolean) {
        val host = rowsHost ?: return
        host.removeAllViews()
        gridSpecs = buildSpecs()

        headerBadge?.text = when (mode) {
            LayoutMode.RU -> "RU · Удерж. ⌫ очистит · Назад скроет"
            LayoutMode.EN -> "EN · Hold ⌫ to clear · Back hides"
            LayoutMode.SYMBOLS -> "123 · Символы и цифры"
        }

        val builtRows = mutableListOf<List<TextView>>()
        gridSpecs.forEachIndexed { rIdx, rowSpecs ->
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (rIdx > 0) topMargin = dp(6)
                }
            }
            val rowViews = mutableListOf<TextView>()
            rowSpecs.forEachIndexed { cIdx, spec ->
                val tv = TextView(this).apply {
                    text = spec.label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (spec.label.length > 2) 13f else 16f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), spec.weight).apply {
                        if (cIdx > 0) marginStart = dp(6)
                    }
                    setOnClickListener {
                        val pr = focusedRow
                        val pc = focusedCol
                        focusedRow = rIdx
                        focusedCol = cIdx
                        updateKeyVisuals(pr, pc)
                        updateKeyVisuals(rIdx, cIdx)
                        activateKey(spec)
                    }
                }
                rowLayout.addView(tv)
                rowViews += tv
            }
            host.addView(rowLayout)
            builtRows += rowViews
        }
        gridViews = builtRows

        if (resetFocus) {
            focusedRow = 0
            focusedCol = 0
        } else {
            focusedRow = focusedRow.coerceIn(0, (gridSpecs.size - 1).coerceAtLeast(0))
            val cols = gridSpecs.getOrNull(focusedRow)?.size ?: 1
            focusedCol = focusedCol.coerceIn(0, (cols - 1).coerceAtLeast(0))
        }

        for (r in gridSpecs.indices) {
            for (c in gridSpecs[r].indices) {
                updateKeyVisuals(r, c)
            }
        }
    }

    private fun refreshLetterCase() {
        gridSpecs = buildSpecs()
        for (r in gridSpecs.indices) {
            for (c in gridSpecs[r].indices) {
                gridViews.getOrNull(r)?.getOrNull(c)?.text = gridSpecs[r][c].label
                updateKeyVisuals(r, c)
            }
        }
    }

    private fun updateKeyVisuals(row: Int, col: Int) {
        val spec = gridSpecs.getOrNull(row)?.getOrNull(col) ?: return
        val tv = gridViews.getOrNull(row)?.getOrNull(col) ?: return
        val isFocused = row == focusedRow && col == focusedCol

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            when {
                isFocused -> {
                    setColor(Color.parseColor("#F5FFFFFF"))
                    setStroke(dp(1), Color.WHITE)
                }
                spec.accent -> {
                    setColor(Color.parseColor("#4430A0FF"))
                    setStroke(dp(1), Color.parseColor("#6630A0FF"))
                }
                else -> {
                    setColor(Color.parseColor("#24FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#1FFFFFFF"))
                }
            }
        }
        tv.background = bg
        tv.setTextColor(
            when {
                isFocused -> Color.parseColor("#FF0B0E17")
                spec.accent -> Color.parseColor("#FF80D0FF")
                else -> Color.WHITE
            },
        )
        tv.scaleX = if (isFocused) 1.07f else 1f
        tv.scaleY = if (isFocused) 1.07f else 1f
        tv.elevation = if (isFocused) dp(4).toFloat() else 0f
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

    companion object {
        const val COMPONENT_ID = "dev.xdark.aethertv/.ime.AetherKeyboardService"
        const val RUKEYBOARD_ID = "org.liskovsoft.androidtv.rukeyboard/com.liskovsoft.leankeyboard.ime.LeanbackImeService"
    }
}
