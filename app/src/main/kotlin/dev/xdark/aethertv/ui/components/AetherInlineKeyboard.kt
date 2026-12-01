package dev.xdark.aethertv.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private enum class InlineKbLang(val label: String, val lettersLabel: String, val rows: List<String>) {
    RU("RU", "АБВ", listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбюё")),
    EN("EN", "ABC", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"));

    fun next(): InlineKbLang = if (this == RU) EN else RU

    companion object {
        var last: InlineKbLang = if (Locale.getDefault().language == "ru") RU else EN
    }
}

private val InlineSymbolRows = listOf("1234567890", "-_.,!?:;'\"", "()&@#+=*/%")

/**
 * Compact Apple tvOS Liquid Glass inline Compose keyboard (Option A, inspired by LumbinaKeyboard).
 * Renders directly inside QuickSearchOverlay at 60 FPS with zero system IME overhead.
 */
@Composable
fun AetherInlineKeyboard(
    text: String,
    onTextChange: (String) -> Unit,
    onDone: () -> Unit,
    firstKeyFocus: FocusRequester,
    modifier: Modifier = Modifier,
    onVoiceDictate: (() -> Unit)? = null,
) {
    var lang by remember { mutableStateOf(InlineKbLang.last) }
    var symbols by remember { mutableStateOf(false) }
    var shift by remember { mutableStateOf(text.isEmpty()) }
    val rows = if (symbols) InlineSymbolRows else lang.rows

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xCC111623))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        rows.forEachIndexed { rIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                row.forEachIndexed { cIdx, ch ->
                    val label = if (shift && !symbols) ch.uppercase() else ch.toString()
                    InlineKeyButton(
                        label = label,
                        onClick = {
                            val out = if (shift && !symbols) ch.uppercaseChar() else ch
                            onTextChange(text + out)
                            if (shift && !symbols) shift = false
                        },
                        modifier = if (rIdx == 0 && cIdx == 0) {
                            Modifier.focusRequester(firstKeyFocus)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            InlineKeyButton(
                label = "⇧",
                highlighted = shift && !symbols,
                weight = 1.4f,
                onClick = { if (!symbols) shift = !shift },
            )
            InlineKeyButton(
                label = lang.next().label,
                weight = 1.4f,
                onClick = {
                    lang = lang.next().also { InlineKbLang.last = it }
                    symbols = false
                },
            )
            InlineKeyButton(
                label = if (symbols) lang.lettersLabel else "?123",
                highlighted = symbols,
                weight = 1.4f,
                onClick = { symbols = !symbols },
            )
            if (onVoiceDictate != null) {
                InlineKeyButton(
                    label = "🎤",
                    highlighted = true,
                    weight = 1.3f,
                    onClick = onVoiceDictate,
                )
            }
            InlineKeyButton(
                label = "Пробел",
                weight = if (onVoiceDictate != null) 3.1f else 3.8f,
                onClick = {
                    if (text.isNotEmpty() && !text.endsWith(' ')) onTextChange("$text ")
                },
            )
            InlineKeyButton(
                label = "⌫",
                weight = 1.6f,
                onClick = {
                    val next = text.dropLast(1)
                    onTextChange(next)
                    if (next.isEmpty()) shift = true
                },
                onLongClick = {
                    onTextChange("")
                    shift = true
                },
            )
            InlineKeyButton(
                label = "Готово",
                highlighted = true,
                weight = 1.9f,
                onClick = onDone,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.InlineKeyButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    weight: Float = 1f,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        focused -> Color(0xF5FFFFFF)
        highlighted -> Color(0x4430A0FF)
        else -> Color(0x22FFFFFF)
    }
    val fg = when {
        focused -> Color(0xFF0B0E17)
        highlighted -> Color(0xFF8FD4FF)
        else -> Color.White
    }
    Box(
        modifier = modifier
            .weight(weight)
            .height(34.dp)
            .graphicsLayer {
                val s = if (focused) 1.07f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(bg)
            .border(
                width = 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.12f),
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = if (label.length > 2) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
