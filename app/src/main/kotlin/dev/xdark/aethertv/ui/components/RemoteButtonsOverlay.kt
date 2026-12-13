package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.model.CustomButtonBinding
import dev.xdark.aethertv.model.RemoteAction
import dev.xdark.aethertv.ui.theme.TvOsColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class RemoteTriggerSlot(
    val icon: String,
    val title: String,
    val gestureBadge: String,
    val hint: String,
) {
    HOME_DOUBLE("🏠", "Кнопка Home", "Двойное ×2", "Быстрое двойное нажатие кнопки «Домой» на пульте Vidda"),
    HOME_LONG("🏠", "Кнопка Home", "Удержание", "Удержание кнопки «Домой» (~0.5 с) поверх любого приложения"),
    MIC_SHORT("🎤", "Кнопка Микрофона", "Нажатие", "Короткое нажатие кнопки микрофона (код 166)"),
    MIC_LONG("🎤", "Кнопка Микрофона", "Удержание", "Удержание кнопки микрофона (~0.5 с)"),
    MENU_LONG("☰", "Кнопка Меню", "Удержание", "Удержание кнопки Меню; можно ограничить только экраном Aether"),
}

private sealed interface SelectedRemoteEntry {
    data class Builtin(val slot: RemoteTriggerSlot) : SelectedRemoteEntry
    data class Custom(val index: Int) : SelectedRemoteEntry
    data object AddCustom : SelectedRemoteEntry
}

private fun RemoteAction.iconGlyph(): String = when (this) {
    RemoteAction.NONE -> "⊘"
    RemoteAction.VOICE_COMMAND -> "🎤"
    RemoteAction.VOICE_IN_APP -> "🎙"
    RemoteAction.CONTROL_CENTER -> "🎛"
    RemoteAction.APP_SWITCHER -> "🗂"
    RemoteAction.QUICK_SEARCH -> "🔍"
    RemoteAction.SLEEP_TIMER -> "🌙"
    RemoteAction.SCREENSAVER -> "🌌"
    RemoteAction.SLEEP_PROJECTOR -> "⏻"
    RemoteAction.CLOSE_ALL_APPS -> "🧹"
    RemoteAction.PLAY_PAUSE -> "⏯"
    RemoteAction.MUTE -> "🔇"
    RemoteAction.STOCK_LAUNCHER -> "📺"
}

private fun RemoteAction.description(): String = when (this) {
    RemoteAction.NONE -> "Отключить перехват для этого жеста"
    RemoteAction.VOICE_COMMAND -> "Голосовые команды и поиск по YouTube, Futuba/Rutube, LAMPA, Кинопоиску"
    RemoteAction.VOICE_IN_APP -> "Диктовка в активное поле ввода или поиск внутри открытого приложения"
    RemoteAction.CONTROL_CENTER -> "Пункт управления, HDMI, звук и настройки поверх любого экрана"
    RemoteAction.APP_SWITCHER -> "Карусель недавних приложений с быстрым переключением и закрытием"
    RemoteAction.QUICK_SEARCH -> "Мгновенный поиск по приложениям, фильмам и каналам"
    RemoteAction.SLEEP_TIMER -> "Переключить таймер сна (30 → 60 → 90 → 120 мин → Выкл)"
    RemoteAction.SCREENSAVER -> "Запустить 4K-заставку Aerial / фото дня"
    RemoteAction.SLEEP_PROJECTOR -> "Сразу перевести проектор в спящий режим"
    RemoteAction.CLOSE_ALL_APPS -> "Принудительно закрыть все фоновые приложения"
    RemoteAction.PLAY_PAUSE -> "Поставить на паузу или продолжить воспроизведение в любом плеере"
    RemoteAction.MUTE -> "Включить или выключить беззвучный режим"
    RemoteAction.STOCK_LAUNCHER -> "Открыть штатный лаунчер Hisense VIDAA"
}

/**
 * Modern Apple tvOS 27 two-pane Remote Control Button Configurator:
 * - Left pane: visual list of remote buttons & gestures with live current-action pills
 * - Right pane: direct action picker with icons, descriptions, checkmark & scope/capture controls
 */
@Composable
fun RemoteButtonsOverlay(
    visible: Boolean,
    homeDoubleAction: RemoteAction,
    homeLongAction: RemoteAction,
    micShortAction: RemoteAction,
    micLongAction: RemoteAction,
    menuLongAction: RemoteAction,
    menuOnlyInLauncher: Boolean,
    customButtons: List<CustomButtonBinding>,
    isCapturingRemoteKey: Boolean,
    capturingReplaceIndex: Int?,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSetHomeDoubleAction: (RemoteAction) -> Unit,
    onSetHomeLongAction: (RemoteAction) -> Unit,
    onSetMicShortAction: (RemoteAction) -> Unit,
    onSetMicLongAction: (RemoteAction) -> Unit,
    onSetMenuLongAction: (RemoteAction) -> Unit,
    onToggleMenuOnlyInLauncher: () -> Unit,
    onStartCustomKeyCapture: (replaceIndex: Int?) -> Unit,
    onCancelCustomKeyCapture: () -> Unit,
    onSetCustomButtonAction: (index: Int, action: RemoteAction) -> Unit,
    onToggleCustomButtonLauncherOnly: (index: Int) -> Unit,
    onRemoveCustomButton: (index: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(110)),
    ) {
        var selectedEntry by remember { mutableStateOf<SelectedRemoteEntry>(SelectedRemoteEntry.Builtin(RemoteTriggerSlot.HOME_DOUBLE)) }
        var prevCustomCount by remember { mutableIntStateOf(customButtons.size) }

        val leftListState = rememberLazyListState()
        val rightListState = rememberLazyListState()
        val coroutineScope = rememberCoroutineScope()

        val builtinRequesters = remember { RemoteTriggerSlot.entries.associateWith { FocusRequester() } }
        val customRequesters = remember { mutableMapOf<Int, FocusRequester>() }
        val addCustomRequester = remember { FocusRequester() }
        val rightFirstFocus = remember { FocusRequester() }

        fun requesterForCustom(index: Int): FocusRequester =
            customRequesters.getOrPut(index) { FocusRequester() }

        fun leftListIndexFor(entry: SelectedRemoteEntry): Int = when (entry) {
            is SelectedRemoteEntry.Builtin -> entry.slot.ordinal
            is SelectedRemoteEntry.Custom -> RemoteTriggerSlot.entries.size + entry.index
            SelectedRemoteEntry.AddCustom -> RemoteTriggerSlot.entries.size + customButtons.size
        }

        fun focusLeftEntry(entry: SelectedRemoteEntry) {
            selectedEntry = entry
            coroutineScope.launch {
                leftListState.scrollToItem(leftListIndexFor(entry).coerceAtLeast(0))
                delay(24L)
                val req = when (entry) {
                    is SelectedRemoteEntry.Builtin -> builtinRequesters.getValue(entry.slot)
                    is SelectedRemoteEntry.Custom -> requesterForCustom(entry.index)
                    SelectedRemoteEntry.AddCustom -> addCustomRequester
                }
                runCatching { req.requestFocus() }
            }
        }

        fun focusRightPane() {
            coroutineScope.launch {
                rightListState.scrollToItem(0)
                delay(24L)
                runCatching { rightFirstFocus.requestFocus() }
            }
        }

        // Initial focus on overlay open
        LaunchedEffect(Unit) {
            delay(40L)
            runCatching { builtinRequesters[RemoteTriggerSlot.HOME_DOUBLE]?.requestFocus() }
        }

        // Always reset right pane scroll to item 0 when switching trigger slot so rightFirstFocus is mounted
        LaunchedEffect(selectedEntry) {
            rightListState.scrollToItem(0)
        }

        // When a brand-new custom button is captured, automatically select it & focus right pane to pick its action
        LaunchedEffect(customButtons.size) {
            if (customButtons.size > prevCustomCount) {
                val newIdx = customButtons.lastIndex
                selectedEntry = SelectedRemoteEntry.Custom(newIdx)
                leftListState.scrollToItem(RemoteTriggerSlot.entries.size + newIdx)
                rightListState.scrollToItem(0)
                delay(40L)
                runCatching { rightFirstFocus.requestFocus() }
            } else {
                val cur = selectedEntry
                if (cur is SelectedRemoteEntry.Custom && cur.index >= customButtons.size) {
                    val fallback = if (customButtons.isNotEmpty()) {
                        SelectedRemoteEntry.Custom(customButtons.lastIndex)
                    } else {
                        SelectedRemoteEntry.AddCustom
                    }
                    focusLeftEntry(fallback)
                }
            }
            prevCustomCount = customButtons.size
        }

        fun currentActionFor(entry: SelectedRemoteEntry): RemoteAction = when (entry) {
            is SelectedRemoteEntry.Builtin -> when (entry.slot) {
                RemoteTriggerSlot.HOME_DOUBLE -> homeDoubleAction
                RemoteTriggerSlot.HOME_LONG -> homeLongAction
                RemoteTriggerSlot.MIC_SHORT -> micShortAction
                RemoteTriggerSlot.MIC_LONG -> micLongAction
                RemoteTriggerSlot.MENU_LONG -> menuLongAction
            }
            is SelectedRemoteEntry.Custom -> customButtons.getOrNull(entry.index)
                ?.let { RemoteAction.byId(it.actionId) }
                ?: RemoteAction.NONE
            SelectedRemoteEntry.AddCustom -> RemoteAction.NONE
        }

        fun assignAction(entry: SelectedRemoteEntry, action: RemoteAction) {
            when (entry) {
                is SelectedRemoteEntry.Builtin -> when (entry.slot) {
                    RemoteTriggerSlot.HOME_DOUBLE -> onSetHomeDoubleAction(action)
                    RemoteTriggerSlot.HOME_LONG -> onSetHomeLongAction(action)
                    RemoteTriggerSlot.MIC_SHORT -> onSetMicShortAction(action)
                    RemoteTriggerSlot.MIC_LONG -> onSetMicLongAction(action)
                    RemoteTriggerSlot.MENU_LONG -> onSetMenuLongAction(action)
                }
                is SelectedRemoteEntry.Custom -> onSetCustomButtonAction(entry.index, action)
                SelectedRemoteEntry.AddCustom -> Unit
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .focusProperties {
                    onExit = { cancelFocusChange() }
                }
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_UP &&
                        (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                    ) {
                        if (isCapturingRemoteKey) {
                            onCancelCustomKeyCapture()
                        } else {
                            onDismiss()
                        }
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(30.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.68f,
                frostAlpha = 0.16f,
                borderWidth = 1.2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(horizontal = 46.dp, vertical = 32.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Кнопки пульта Vidda",
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Выберите кнопку слева и назначьте действие справа · ◀ ▶ переход между колонками",
                                color = TvOsColors.TextSecondary,
                                fontSize = 12.5.sp,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (isCapturingRemoteKey) "Назад — отмена захвата" else "Назад — готово",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    // Two-pane body
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        // LEFT PANE: Built-in gestures + all captured custom buttons + Add Custom button
                        LazyColumn(
                            state = leftListState,
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(
                                items = RemoteTriggerSlot.entries,
                                key = { _, s -> "builtin_${s.name}" },
                            ) { idx, slot ->
                                val entry = SelectedRemoteEntry.Builtin(slot)
                                val assigned = currentActionFor(entry)
                                val subText = if (slot == RemoteTriggerSlot.MENU_LONG) {
                                    val scopeStr = if (menuOnlyInLauncher) "в Aether" else "везде"
                                    "${assigned.title} ($scopeStr)"
                                } else {
                                    assigned.title
                                }

                                RemoteSlotCard(
                                    icon = slot.icon,
                                    title = slot.title,
                                    gestureBadge = slot.gestureBadge,
                                    summary = subText,
                                    isSelected = selectedEntry == entry,
                                    isActiveBinding = assigned != RemoteAction.NONE,
                                    modifier = Modifier
                                        .focusRequester(builtinRequesters.getValue(slot))
                                        .focusProperties {
                                            left = FocusRequester.Cancel
                                            if (idx == 0) up = FocusRequester.Cancel
                                            right = FocusRequester.Cancel
                                        },
                                    onFocused = { selectedEntry = entry },
                                    onMoveRight = {
                                        selectedEntry = entry
                                        focusRightPane()
                                    },
                                    onClick = {
                                        selectedEntry = entry
                                        focusRightPane()
                                    },
                                )
                            }

                            itemsIndexed(
                                items = customButtons,
                                key = { idx, b -> "custom_${idx}_${b.keyCode}_${b.scanCode}" },
                            ) { cIdx, binding ->
                                val entry = SelectedRemoteEntry.Custom(cIdx)
                                val assigned = RemoteAction.byId(binding.actionId)
                                val isRecapturingThis = isCapturingRemoteKey && capturingReplaceIndex == cIdx
                                val scopeStr = if (binding.launcherOnly) "в Aether" else "везде"
                                val subText = if (isRecapturingThis) {
                                    "Нажмите новую кнопку на пульте…"
                                } else {
                                    "${assigned.title} ($scopeStr)"
                                }

                                RemoteSlotCard(
                                    icon = "✦",
                                    title = "Кнопка «${binding.label}»",
                                    gestureBadge = "Своя #${cIdx + 1}",
                                    summary = subText,
                                    isSelected = selectedEntry == entry,
                                    isActiveBinding = assigned != RemoteAction.NONE || isRecapturingThis,
                                    modifier = Modifier
                                        .focusRequester(requesterForCustom(cIdx))
                                        .focusProperties {
                                            left = FocusRequester.Cancel
                                            right = FocusRequester.Cancel
                                        },
                                    onFocused = { selectedEntry = entry },
                                    onMoveRight = {
                                        selectedEntry = entry
                                        focusRightPane()
                                    },
                                    onClick = {
                                        selectedEntry = entry
                                        focusRightPane()
                                    },
                                )
                            }

                            item(key = "add_custom_button") {
                                val entry = SelectedRemoteEntry.AddCustom
                                val isCapturingNew = isCapturingRemoteKey && capturingReplaceIndex == null
                                RemoteSlotCard(
                                    icon = if (isCapturingNew) "⏳" else "＋",
                                    title = if (isCapturingNew) "Нажмите кнопку на пульте…" else "Добавить свою кнопку",
                                    gestureBadge = "Захват",
                                    summary = if (isCapturingNew) {
                                        "Ожидание нажатия на пульте Vidda (Назад — отмена)"
                                    } else {
                                        "Нажмите OK и выберите любую свободную кнопку пульта"
                                    },
                                    isSelected = selectedEntry == entry,
                                    isActiveBinding = isCapturingNew,
                                    modifier = Modifier
                                        .focusRequester(addCustomRequester)
                                        .focusProperties {
                                            left = FocusRequester.Cancel
                                            down = FocusRequester.Cancel
                                            right = FocusRequester.Cancel
                                        },
                                    onFocused = { selectedEntry = entry },
                                    onMoveRight = {
                                        selectedEntry = entry
                                        focusRightPane()
                                    },
                                    onClick = {
                                        selectedEntry = entry
                                        onStartCustomKeyCapture(null)
                                    },
                                )
                            }
                        }

                        // Subtle vertical glass divider
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(Color.White.copy(alpha = 0.14f)),
                        )

                        // RIGHT PANE: Contextual controls + direct action picker
                        val activeEntry = selectedEntry
                        val activeAction = currentActionFor(activeEntry)
                        val selectedCustomBinding = (activeEntry as? SelectedRemoteEntry.Custom)
                            ?.let { customButtons.getOrNull(it.index) }

                        val rightHeaderIcon = when (activeEntry) {
                            is SelectedRemoteEntry.Builtin -> activeEntry.slot.icon
                            is SelectedRemoteEntry.Custom -> "✦"
                            SelectedRemoteEntry.AddCustom -> "＋"
                        }
                        val rightHeaderTitle = when (activeEntry) {
                            is SelectedRemoteEntry.Builtin -> "${activeEntry.slot.title} · ${activeEntry.slot.gestureBadge}"
                            is SelectedRemoteEntry.Custom -> "Своя кнопка «${selectedCustomBinding?.label.orEmpty()}»"
                            SelectedRemoteEntry.AddCustom -> "Добавить свою кнопку пульта"
                        }
                        val rightHeaderHint = when (activeEntry) {
                            is SelectedRemoteEntry.Builtin -> activeEntry.slot.hint
                            is SelectedRemoteEntry.Custom -> "Настройте действие, область работы или переназначьте кнопку"
                            SelectedRemoteEntry.AddCustom -> "Можно добавить несколько разных кнопок пульта Vidda"
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Selected trigger header
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(text = rightHeaderIcon, fontSize = 18.sp)
                                Column {
                                    Text(
                                        text = rightHeaderTitle,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = rightHeaderHint,
                                        color = TvOsColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            val hasTopControls = (activeEntry is SelectedRemoteEntry.Builtin && activeEntry.slot == RemoteTriggerSlot.MENU_LONG) ||
                                activeEntry is SelectedRemoteEntry.Custom ||
                                activeEntry is SelectedRemoteEntry.AddCustom

                            LazyColumn(
                                state = rightListState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                if (activeEntry is SelectedRemoteEntry.Builtin && activeEntry.slot == RemoteTriggerSlot.MENU_LONG) {
                                    item(key = "menu_scope") {
                                        RemoteOptionRow(
                                            icon = if (menuOnlyInLauncher) "🏠" else "🌐",
                                            title = "Область действия: ${if (menuOnlyInLauncher) "Только в Aether TV" else "Во всех приложениях"}",
                                            subtitle = if (menuOnlyInLauncher) {
                                                "В LAMPA, YouTube и др. кнопка Меню остаётся родной"
                                            } else {
                                                "Срабатывает поверх любых приложений"
                                            },
                                            selected = menuOnlyInLauncher,
                                            isTogglePill = true,
                                            modifier = Modifier
                                                .focusRequester(rightFirstFocus)
                                                .focusProperties {
                                                    left = FocusRequester.Cancel
                                                    right = FocusRequester.Cancel
                                                    up = FocusRequester.Cancel
                                                },
                                            onMoveLeft = { focusLeftEntry(activeEntry) },
                                            onClick = onToggleMenuOnlyInLauncher,
                                        )
                                    }
                                }

                                if (activeEntry is SelectedRemoteEntry.AddCustom) {
                                    val capturingNew = isCapturingRemoteKey && capturingReplaceIndex == null
                                    item(key = "add_custom_capture") {
                                        RemoteOptionRow(
                                            icon = if (capturingNew) "⏳" else "🎯",
                                            title = if (capturingNew) {
                                                "Ожидание кнопки… нажмите на пульте"
                                            } else {
                                                "Захватить новую кнопку на пульте"
                                            },
                                            subtitle = if (capturingNew) {
                                                "Нажмите любую свободную кнопку пульта (Назад — отмена)"
                                            } else {
                                                "Нажмите OK, затем свободную кнопку на пульте Vidda"
                                            },
                                            selected = capturingNew,
                                            isTogglePill = true,
                                            modifier = Modifier
                                                .focusRequester(rightFirstFocus)
                                                .focusProperties {
                                                    left = FocusRequester.Cancel
                                                    right = FocusRequester.Cancel
                                                    up = FocusRequester.Cancel
                                                    down = FocusRequester.Cancel
                                                },
                                            onMoveLeft = { focusLeftEntry(activeEntry) },
                                            onClick = { onStartCustomKeyCapture(null) },
                                        )
                                    }
                                }

                                if (activeEntry is SelectedRemoteEntry.Custom && selectedCustomBinding != null) {
                                    val cIdx = activeEntry.index
                                    val recapturingThis = isCapturingRemoteKey && capturingReplaceIndex == cIdx
                                    item(key = "custom_capture_$cIdx") {
                                        RemoteOptionRow(
                                            icon = if (recapturingThis) "⏳" else "🎯",
                                            title = if (recapturingThis) {
                                                "Ожидание новой кнопки… нажмите на пульте"
                                            } else {
                                                "Переназначить кнопку (сейчас «${selectedCustomBinding.label}»)"
                                            },
                                            subtitle = if (recapturingThis) {
                                                "Нажмите другую кнопку на пульте (Назад — отмена)"
                                            } else {
                                                "Нажмите OK, затем другую кнопку на пульте Vidda"
                                            },
                                            selected = recapturingThis,
                                            isTogglePill = true,
                                            modifier = Modifier
                                                .focusRequester(rightFirstFocus)
                                                .focusProperties {
                                                    left = FocusRequester.Cancel
                                                    right = FocusRequester.Cancel
                                                    up = FocusRequester.Cancel
                                                },
                                            onMoveLeft = { focusLeftEntry(activeEntry) },
                                            onClick = { onStartCustomKeyCapture(cIdx) },
                                        )
                                    }
                                    item(key = "custom_scope_$cIdx") {
                                        RemoteOptionRow(
                                            icon = if (selectedCustomBinding.launcherOnly) "🏠" else "🌐",
                                            title = "Область: ${if (selectedCustomBinding.launcherOnly) "Только в Aether TV" else "Во всех приложениях"}",
                                            subtitle = "Переключить, работает ли кнопка внутри других приложений",
                                            selected = selectedCustomBinding.launcherOnly,
                                            isTogglePill = true,
                                            modifier = Modifier.focusProperties {
                                                left = FocusRequester.Cancel
                                                right = FocusRequester.Cancel
                                            },
                                            onMoveLeft = { focusLeftEntry(activeEntry) },
                                            onClick = { onToggleCustomButtonLauncherOnly(cIdx) },
                                        )
                                    }
                                    item(key = "custom_clear_$cIdx") {
                                        RemoteOptionRow(
                                            icon = "🗑",
                                            title = "Удалить кнопку «${selectedCustomBinding.label}»",
                                            subtitle = "Вернуть кнопке стандартное поведение системы",
                                            selected = false,
                                            isTogglePill = true,
                                            modifier = Modifier.focusProperties {
                                                left = FocusRequester.Cancel
                                                right = FocusRequester.Cancel
                                            },
                                            onMoveLeft = { focusLeftEntry(activeEntry) },
                                            onClick = {
                                                val fallback = when {
                                                    customButtons.size <= 1 -> SelectedRemoteEntry.AddCustom
                                                    cIdx > 0 -> SelectedRemoteEntry.Custom(cIdx - 1)
                                                    else -> SelectedRemoteEntry.Custom(0)
                                                }
                                                onRemoveCustomButton(cIdx)
                                                focusLeftEntry(fallback)
                                            },
                                        )
                                    }
                                }

                                // Direct action list (shown for built-in slots and captured custom buttons)
                                if (activeEntry is SelectedRemoteEntry.Builtin ||
                                    (activeEntry is SelectedRemoteEntry.Custom && selectedCustomBinding != null)
                                ) {
                                    itemsIndexed(RemoteAction.entries, key = { _, a -> a.id }) { aIdx, action ->
                                        val attachRightFirst = !hasTopControls && aIdx == 0
                                        RemoteOptionRow(
                                            icon = action.iconGlyph(),
                                            title = action.title,
                                            subtitle = action.description(),
                                            selected = activeAction == action,
                                            isTogglePill = false,
                                            modifier = Modifier
                                                .then(if (attachRightFirst) Modifier.focusRequester(rightFirstFocus) else Modifier)
                                                .focusProperties {
                                                    left = FocusRequester.Cancel
                                                    right = FocusRequester.Cancel
                                                    if (attachRightFirst) up = FocusRequester.Cancel
                                                    if (aIdx == RemoteAction.entries.lastIndex) down = FocusRequester.Cancel
                                                },
                                            onMoveLeft = { focusLeftEntry(activeEntry) },
                                            onClick = { assignAction(activeEntry, action) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteSlotCard(
    icon: String,
    title: String,
    gestureBadge: String,
    summary: String,
    isSelected: Boolean,
    isActiveBinding: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onMoveRight: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val bg = when {
        focused -> Color(0xF5F5F8FD)
        isSelected -> Color.White.copy(alpha = 0.16f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val fg = if (focused) Color(0xFF0A0D14) else Color.White
    val subFg = if (focused) Color(0xAA0A0D14) else TvOsColors.TextSecondary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = if (focused) 1.02f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    isSelected -> TvOsColors.AccentBlue.copy(alpha = 0.75f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
                shape = shape,
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused() else sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                if (native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                        onMoveRight()
                    }
                    return@onPreviewKeyEvent true
                }
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (focused) Color(0x180A0D14) else Color.White.copy(alpha = 0.12f)),
        ) {
            Text(text = icon, fontSize = 16.sp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    color = fg,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (focused) Color(0x220A0D14) else Color.White.copy(alpha = 0.14f),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = gestureBadge,
                        color = if (focused) Color(0xFF0A0D14) else Color.White.copy(alpha = 0.88f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Text(
                text = summary,
                color = if (isActiveBinding && !focused) Color(0xFF7CC8FF) else subFg,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "›",
            color = if (focused) Color(0xFF0A0D14) else Color.White.copy(alpha = 0.45f),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun RemoteOptionRow(
    icon: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    isTogglePill: Boolean,
    modifier: Modifier = Modifier,
    onMoveLeft: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        focused -> Color(0xF5F5F8FD)
        selected && !isTogglePill -> Color(0x3630A0FF)
        isTogglePill -> Color(0x28FFD60A)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val fg = if (focused) Color(0xFF0A0D14) else Color.White
    val subFg = if (focused) Color(0xAA0A0D14) else TvOsColors.TextSecondary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = if (focused) 1.015f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    selected && !isTogglePill -> TvOsColors.AccentBlue.copy(alpha = 0.7f)
                    isTogglePill -> Color(0x66FFD60A)
                    else -> Color.White.copy(alpha = 0.12f)
                },
                shape = shape,
            )
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                if (native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT) {
                    if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                        onMoveLeft()
                    }
                    return@onPreviewKeyEvent true
                }
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(text = icon, fontSize = 16.sp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                color = fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = subFg,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isTogglePill) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            selected && focused -> Color(0xFF0A84FF)
                            selected -> TvOsColors.ActiveGreen
                            else -> Color.White.copy(alpha = 0.10f)
                        },
                    ),
            ) {
                if (selected) {
                    Text(
                        text = "✓",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
