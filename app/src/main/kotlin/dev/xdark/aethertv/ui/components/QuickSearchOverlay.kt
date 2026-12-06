package dev.xdark.aethertv.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.xdark.aethertv.vidda.RemoteBridge
import dev.xdark.aethertv.voice.VoiceOverlayActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.ui.theme.TvOsColors
import kotlinx.coroutines.delay

/**
 * Apple tvOS 27 Liquid Glass Quick Search overlay tuned for Android TV D-pad + 60fps:
 * - Does NOT auto-launch Gboard TV on open (eliminates keyboard FPS drop and D-pad hijacking!)
 * - Focus starts on the Search Bar pill:
 *   - Press OK -> opens Gboard TV keyboard to type
 *   - Press DOWN -> jumps instantly to Apps and Movies/Channels below
 *   - Press IME Search / Done -> hides keyboard and jumps straight to filtered results
 */
@Composable
fun QuickSearchOverlay(
    visible: Boolean,
    initialQuery: String = "",
    useInlineKeyboard: Boolean,
    allApps: List<LauncherApp>,
    allMedia: List<MediaCard>,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onLaunchApp: (LauncherApp) -> Unit,
    onLaunchMedia: (MediaCard) -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(130)),
        exit = fadeOut(tween(100)),
    ) {
        QuickSearchOverlayContent(
            initialQuery = initialQuery,
            useInlineKeyboard = useInlineKeyboard,
            allApps = allApps,
            allMedia = allMedia,
            blurredBackdrop = blurredBackdrop,
            rootWidthPx = rootWidthPx,
            rootHeightPx = rootHeightPx,
            onLaunchApp = onLaunchApp,
            onLaunchMedia = onLaunchMedia,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun QuickSearchOverlayContent(
    initialQuery: String,
    useInlineKeyboard: Boolean,
    allApps: List<LauncherApp>,
    allMedia: List<MediaCard>,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onLaunchApp: (LauncherApp) -> Unit,
    onLaunchMedia: (MediaCard) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var isEditingQuery by remember { mutableStateOf(false) }
    var pillFocused by remember { mutableStateOf(false) }
    var sawOkDown by remember { mutableStateOf(false) }
    var waitingInlineDictate by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != RemoteBridge.ACTION_DICTATE_RESULT) return
                if (!waitingInlineDictate) return
                waitingInlineDictate = false
                val spoken = intent.getStringExtra(RemoteBridge.EXTRA_DICTATE_TEXT)?.trim().orEmpty()
                if (spoken.isNotEmpty()) {
                    query = spoken.take(48)
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(RemoteBridge.ACTION_DICTATE_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    val searchPillFocus = remember { FocusRequester() }
    val textFieldFocus = remember { FocusRequester() }
    val inlineFirstKeyFocus = remember { FocusRequester() }
    val firstAppFocus = remember { FocusRequester() }
    val firstMediaFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        runCatching { searchPillFocus.requestFocus() }
    }

    LaunchedEffect(isEditingQuery, useInlineKeyboard) {
        if (isEditingQuery) {
            delay(40L)
            if (useInlineKeyboard) {
                keyboardController?.hide()
                runCatching { inlineFirstKeyFocus.requestFocus() }
            } else {
                runCatching { textFieldFocus.requestFocus() }
                keyboardController?.show()
            }
        } else {
            keyboardController?.hide()
        }
    }

    val dedupMedia = remember(allMedia) {
        allMedia.distinctBy { it.title.lowercase() }
    }

    val matchedApps = remember(query, allApps) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            allApps.filterNot { it.isSystemNoise }.take(10)
        } else {
            allApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }.take(12)
        }
    }

    val matchedMedia = remember(query, dedupMedia) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            dedupMedia.take(10)
        } else {
            dedupMedia.filter {
                it.title.lowercase().contains(q) ||
                    it.appLabel.lowercase().contains(q) ||
                    (it.subtitle?.lowercase()?.contains(q) == true)
            }.take(12)
        }
    }

    var pendingFocusSearchPill by remember { mutableStateOf(false) }

    LaunchedEffect(isEditingQuery, pendingFocusSearchPill) {
        if (!isEditingQuery && pendingFocusSearchPill) {
            pendingFocusSearchPill = false
            kotlinx.coroutines.delay(35L)
            runCatching { searchPillFocus.requestFocus() }
        }
    }

    fun jumpToResults(): Boolean {
        isEditingQuery = false
        keyboardController?.hide()
        return when {
            matchedApps.isNotEmpty() -> runCatching { firstAppFocus.requestFocus() }.isSuccess
            matchedMedia.isNotEmpty() -> runCatching { firstMediaFocus.requestFocus() }.isSuccess
            else -> {
                pendingFocusSearchPill = true
                true
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.74f))
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_DOWN &&
                    (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                ) {
                    if (isEditingQuery) {
                        isEditingQuery = false
                        keyboardController?.hide()
                        pendingFocusSearchPill = true
                    } else {
                        keyboardController?.hide()
                        onDismiss()
                    }
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        LiquidGlassPanel(
            shape = RoundedCornerShape(30.dp),
            blurredBackdrop = blurredBackdrop,
            rootWidthPx = rootWidthPx,
            rootHeightPx = rootHeightPx,
            darkTintAlpha = 0.62f,
            frostAlpha = 0.16f,
            modifier = Modifier
                .padding(top = 30.dp, start = 44.dp, end = 44.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Search Bar Pill: press OK to open keyboard, press DOWN to browse Apps & Movies immediately!
                val barHighlighted = pillFocused || isEditingQuery
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(if (barHighlighted) Color(0xF5F5F8FD) else Color.White.copy(alpha = 0.14f))
                        .border(
                            width = if (barHighlighted) 1.5.dp else 1.dp,
                            color = if (barHighlighted) Color.White else Color.White.copy(alpha = 0.28f),
                            shape = CircleShape,
                        )
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .focusRequester(searchPillFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down = when {
                                matchedApps.isNotEmpty() -> firstAppFocus
                                matchedMedia.isNotEmpty() -> firstMediaFocus
                                else -> FocusRequester.Cancel
                            }
                        }
                        .onFocusChanged {
                            pillFocused = it.isFocused
                            if (!it.isFocused) sawOkDown = false
                        }
                        .onPreviewKeyEvent { ev ->
                            val native = ev.nativeKeyEvent
                            if (!isEditingQuery) {
                                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                                when {
                                    isOk && native.action == AndroidKeyEvent.ACTION_DOWN -> {
                                        if (native.repeatCount == 0) sawOkDown = true
                                        true
                                    }
                                    isOk && native.action == AndroidKeyEvent.ACTION_UP -> {
                                        val valid = sawOkDown
                                        sawOkDown = false
                                        if (valid) isEditingQuery = true
                                        true
                                    }
                                    native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN &&
                                        native.action == AndroidKeyEvent.ACTION_DOWN -> {
                                        jumpToResults()
                                        true
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                        .focusable(!isEditingQuery),
                ) {
                    val barTextColor = if (barHighlighted) Color(0xFF0A0D14) else Color.White
                    val barHintColor = if (barHighlighted) Color(0x990A0D14) else Color.White.copy(alpha = 0.56f)

                    TvOsIcon(symbol = TvOsSymbol.Search, tint = barTextColor, size = 18.dp)
                    Box(modifier = Modifier.weight(1f)) {
                        if (isEditingQuery && !useInlineKeyboard) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Введите название приложения или фильма…",
                                    color = barHintColor,
                                    fontSize = 15.sp,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it.take(48) },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = barTextColor,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                cursorBrush = SolidColor(barTextColor),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { jumpToResults() },
                                    onDone = { jumpToResults() },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(textFieldFocus)
                                    .onPreviewKeyEvent { ev ->
                                        val native = ev.nativeKeyEvent
                                        if (native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN &&
                                            native.action == AndroidKeyEvent.ACTION_DOWN
                                        ) {
                                            jumpToResults()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                            )
                        } else {
                            Text(
                                text = when {
                                    query.isNotEmpty() -> if (isEditingQuery) "$query|" else query
                                    isEditingQuery -> "Наберите текст на клавиатуре ниже…"
                                    else -> "OK — ввод текста · ▼ — к результатам"
                                },
                                color = if (query.isEmpty()) barHintColor else barTextColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = if (isEditingQuery) "Назад — скрыть клавиатуру" else "Назад — закрыть",
                        color = barHintColor,
                        fontSize = 11.sp,
                    )
                }

                // Option A: built-in 60fps Liquid Glass Compose keyboard (when enabled in Settings)
                if (isEditingQuery && useInlineKeyboard) {
                    AetherInlineKeyboard(
                        text = query,
                        onTextChange = { query = it.take(48) },
                        onDone = { jumpToResults() },
                        firstKeyFocus = inlineFirstKeyFocus,
                        onVoiceDictate = {
                            waitingInlineDictate = true
                            VoiceOverlayActivity.launch(context, VoiceOverlayActivity.MODE_DICTATE)
                        },
                    )
                }

                // Apps Row
                if (matchedApps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Приложения (${matchedApps.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TvOsColors.TextSecondary,
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            itemsIndexed(matchedApps, key = { _, app -> app.packageName }) { idx, app ->
                                TvOsAppCard(
                                    app = app,
                                    cardWidth = 122.dp,
                                    cardHeight = 74.dp,
                                    showLabel = true,
                                    showLabelOnlyWhenFocused = false,
                                    onFocused = {},
                                    onClick = {
                                        keyboardController?.hide()
                                        onDismiss()
                                        onLaunchApp(app)
                                    },
                                    onLongPress = {},
                                    modifier = Modifier
                                        .then(if (idx == 0) Modifier.focusRequester(firstAppFocus) else Modifier)
                                        .focusProperties {
                                            up = searchPillFocus
                                            if (matchedMedia.isNotEmpty()) down = firstMediaFocus
                                            if (idx == 0) left = FocusRequester.Cancel
                                            if (idx == matchedApps.lastIndex) right = FocusRequester.Cancel
                                        },
                                )
                            }
                        }
                    }
                }

                // Media Row
                if (matchedMedia.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Фильмы и каналы (${matchedMedia.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TvOsColors.TextSecondary,
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            itemsIndexed(matchedMedia, key = { _, card -> card.id }) { idx, card ->
                                TvOsPosterCard(
                                    card = card,
                                    width = 166.dp,
                                    height = 96.dp,
                                    showTitleBelow = true,
                                    onFocused = {},
                                    onClick = {
                                        keyboardController?.hide()
                                        onDismiss()
                                        onLaunchMedia(card)
                                    },
                                    modifier = Modifier
                                        .then(if (idx == 0) Modifier.focusRequester(firstMediaFocus) else Modifier)
                                        .focusProperties {
                                            up = if (matchedApps.isNotEmpty()) firstAppFocus else searchPillFocus
                                            down = FocusRequester.Cancel
                                            if (idx == 0) left = FocusRequester.Cancel
                                            if (idx == matchedMedia.lastIndex) right = FocusRequester.Cancel
                                        },
                                )
                            }
                        }
                    }
                }

                if (matchedApps.isEmpty() && matchedMedia.isEmpty()) {
                    Text(
                        text = "Ничего не найдено по запросу «$query»",
                        color = TvOsColors.TextSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                }
            }
        }
    }
}
