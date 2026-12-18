package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens
import dev.xdark.aethertv.ui.theme.TvOsTypography

@Composable
fun AppContextMenu(
    app: LauncherApp?,
    isInDock: Boolean,
    isInFolder: Boolean,
    canMove: Boolean,
    isHidden: Boolean,
    isTopShelfPriority: Boolean,
    hasMultipleChannels: Boolean,
    selectedChannelLabel: String?,
    isKeyInterceptionExcluded: Boolean,
    isViddaDevice: Boolean = true,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onToggleDock: (LauncherApp) -> Unit,
    onStartMoveMode: (LauncherApp) -> Unit,
    onToggleTopShelfPriority: (LauncherApp) -> Unit,
    onOpenFolderPicker: (LauncherApp) -> Unit,
    onRemoveFromFolder: (LauncherApp) -> Unit,
    onCyclePreferredChannel: (LauncherApp) -> Unit,
    onToggleKeyExclusion: (LauncherApp) -> Unit,
    onOpenRename: (LauncherApp) -> Unit,
    onToggleHidden: (LauncherApp) -> Unit,
    onOpenAppInfo: (LauncherApp) -> Unit,
    onUninstallApp: (LauncherApp) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(app) {
        if (app != null) {
            kotlinx.coroutines.delay(40L)
            runCatching { firstFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = app != null,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
    ) {
        val target = app ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.44f))
                .focusProperties {
                    onExit = { cancelFocusChange() }
                }
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_DOWN &&
                        native.keyCode == AndroidKeyEvent.KEYCODE_BACK
                    ) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = true,
                enter = scaleIn(initialScale = 0.92f, animationSpec = TvOsTokens.focusSpring()),
                exit = scaleOut(targetScale = 0.94f, animationSpec = tween(140)),
            ) {
                val shape = RoundedCornerShape(30.dp)
                LiquidGlassPanel(
                    shape = shape,
                    blurredBackdrop = blurredBackdrop,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    darkTintAlpha = 0.62f,
                    frostAlpha = 0.16f,
                    shadowElevation = 30.dp,
                    modifier = Modifier.width(356.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                    ) {
                        Text(
                            text = target.label,
                            color = TvOsColors.TextPrimary,
                            style = TvOsTypography.HeroTitle.copy(fontSize = 19.sp, lineHeight = 23.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = target.packageName,
                            color = TvOsColors.TextMuted,
                            style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ContextMenuButton(
                                symbol = TvOsSymbol.Pin,
                                text = if (isInDock) "Убрать из Dock" else "Закрепить в Dock",
                                onClick = {
                                    onToggleDock(target)
                                    onDismiss()
                                },
                                modifier = Modifier.focusRequester(firstFocus),
                            )

                            if (canMove) {
                                ContextMenuButton(
                                    symbol = TvOsSymbol.Move,
                                    text = "Переместить (свободно ◀ ▶ ▲ ▼)",
                                    onClick = {
                                        onStartMoveMode(target)
                                    },
                                )
                            }

                            ContextMenuButton(
                                symbol = TvOsSymbol.Star,
                                text = if (isTopShelfPriority) {
                                    "Top Shelf поверх обоев: Вкл ✓"
                                } else {
                                    "Top Shelf поверх обоев: Выкл"
                                },
                                onClick = { onToggleTopShelfPriority(target) },
                            )

                            if (!isInDock) {
                                if (isInFolder) {
                                    ContextMenuButton(
                                        symbol = TvOsSymbol.Folder,
                                        text = "Убрать из папки",
                                        onClick = {
                                            onRemoveFromFolder(target)
                                            onDismiss()
                                        },
                                    )
                                } else {
                                    ContextMenuButton(
                                        symbol = TvOsSymbol.Folder,
                                        text = "Добавить в папку…",
                                        onClick = {
                                            onDismiss()
                                            onOpenFolderPicker(target)
                                        },
                                    )
                                }
                            }

                            if (hasMultipleChannels) {
                                ContextMenuButton(
                                    symbol = TvOsSymbol.Sliders,
                                    text = "Top Shelf: ${selectedChannelLabel ?: "Авто"}",
                                    onClick = { onCyclePreferredChannel(target) },
                                )
                            }

                            ContextMenuButton(
                                symbol = TvOsSymbol.Edit,
                                text = "Переименовать",
                                onClick = {
                                    onDismiss()
                                    onOpenRename(target)
                                },
                            )

                            if (isViddaDevice) {
                                ContextMenuButton(
                                    symbol = TvOsSymbol.ControlCenter,
                                    text = if (isKeyInterceptionExcluded) {
                                        "Пульт: не перехватывать ✓"
                                    } else {
                                        "Пульт: перехват Home активен"
                                    },
                                    onClick = { onToggleKeyExclusion(target) },
                                )
                            }

                            ContextMenuButton(
                                symbol = TvOsSymbol.Eye,
                                text = if (isHidden) "Вернуть на экран" else "Скрыть с экрана",
                                onClick = {
                                    onToggleHidden(target)
                                    onDismiss()
                                },
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                ContextMenuButton(
                                    symbol = TvOsSymbol.Info,
                                    text = "Инфо",
                                    onClick = {
                                        onOpenAppInfo(target)
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                ContextMenuButton(
                                    symbol = TvOsSymbol.Trash,
                                    text = "Удалить",
                                    onClick = {
                                        onUninstallApp(target)
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextMenuButton(
    symbol: TvOsSymbol,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    // Fresh-press guard: ignores the orphaned ACTION_UP from the long-press that opened this menu!
    var sawDown by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.03f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "ctxScale",
    )
    val bg by animateColorAsState(
        targetValue = if (focused) Color(0xF5F5F8FD) else Color(0x18FFFFFF),
        animationSpec = tween(140),
        label = "ctxBg",
    )
    val fg by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0D14) else TvOsColors.TextPrimary,
        animationSpec = tween(140),
        label = "ctxFg",
    )
    val shape = RoundedCornerShape(14.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bg)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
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
            .padding(horizontal = 13.dp, vertical = 10.dp),
    ) {
        TvOsIcon(symbol = symbol, tint = fg, size = 16.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TvOsTypography.CardLabel.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}
