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
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.delay

enum class AllAppsMode {
    BROWSE,
    DOCK_PICKER,
}

private enum class AllAppsFilter {
    ALL,
    HIDDEN_AND_SYSTEM,
    IN_DOCK,
}

/**
 * Full-catalog tvOS 27 Liquid Glass drawer showing EVERY launchable app on the projector
 * (including user-hidden and system/Vidda apps) with filter chips, Launch / Pin-to-Dock modes,
 * and long-press access to the full AppContextMenu.
 */
@Composable
fun AllAppsOverlay(
    mode: AllAppsMode?,
    allApps: List<LauncherApp>,
    dockPackages: Set<String>,
    hiddenPackages: Set<String>,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    isObscuredByModal: Boolean = false,
    onLaunchApp: (LauncherApp) -> Unit,
    onToggleDockPin: (LauncherApp) -> Unit,
    onLongPressApp: (LauncherApp) -> Unit,
    onDismiss: () -> Unit,
) {
    val visible = mode != null
    var filter by remember(mode) { mutableStateOf(AllAppsFilter.ALL) }
    var currentMode by remember(mode) { mutableStateOf(mode ?: AllAppsMode.BROWSE) }
    val firstAppFocus = remember { FocusRequester() }

    val hiddenOrSystemCount = remember(allApps, hiddenPackages) {
        allApps.count { it.isSystemNoise || it.packageName in hiddenPackages }
    }

    val displayedApps = remember(allApps, filter, dockPackages, hiddenPackages) {
        val base = when (filter) {
            AllAppsFilter.ALL -> allApps
            AllAppsFilter.HIDDEN_AND_SYSTEM -> allApps.filter {
                it.isSystemNoise || it.packageName in hiddenPackages
            }
            AllAppsFilter.IN_DOCK -> allApps.filter { it.packageName in dockPackages }
        }
        base.sortedWith(
            compareByDescending<LauncherApp> { it.packageName in dockPackages }
                .thenBy { it.isSystemNoise }
                .thenBy { it.label.lowercase() },
        )
    }

    val rows = remember(displayedApps) { displayedApps.chunked(5) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val firstFilterFocus = remember { FocusRequester() }

    LaunchedEffect(visible, filter, rows.isEmpty()) {
        if (visible && !isObscuredByModal) {
            if (rows.isNotEmpty()) {
                listState.scrollToItem(0)
                delay(40L)
                runCatching { firstAppFocus.requestFocus() }
            } else {
                delay(40L)
                runCatching { firstFilterFocus.requestFocus() }
            }
        }
    }

    // Restore focus back into AllAppsOverlay when a modal (AppContextMenu / FolderPicker / Rename) closes
    var wasObscured by remember { mutableStateOf(false) }
    LaunchedEffect(visible, isObscuredByModal) {
        if (visible && wasObscured && !isObscuredByModal) {
            delay(50L)
            if (rows.isNotEmpty()) {
                runCatching { firstAppFocus.requestFocus() }
            } else {
                runCatching { firstFilterFocus.requestFocus() }
            }
        }
        wasObscured = isObscuredByModal
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(120)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.70f))
                .focusProperties {
                    onEnter = {
                        if (!visible || isObscuredByModal) cancelFocusChange()
                    }
                    onExit = {
                        if (visible && !isObscuredByModal) cancelFocusChange()
                    }
                }
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    if (isObscuredByModal) return@onPreviewKeyEvent false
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
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = scaleIn(initialScale = 0.94f, animationSpec = TvOsTokens.focusSpring()),
                exit = scaleOut(targetScale = 0.96f, animationSpec = tween(140)),
            ) {
                val shape = RoundedCornerShape(32.dp)
                LiquidGlassPanel(
                    shape = shape,
                    blurredBackdrop = blurredBackdrop,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    darkTintAlpha = 0.66f,
                    frostAlpha = 0.16f,
                    shadowElevation = 28.dp,
                    modifier = Modifier
                        .fillMaxWidth(0.90f)
                        .heightIn(min = 380.dp, max = 492.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                    ) {
                        // Header row: title + mode switcher + filter chips
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Text(
                                    text = if (currentMode == AllAppsMode.DOCK_PICKER) {
                                        "Добавить в Dock"
                                    } else {
                                        "Все приложения"
                                    },
                                    color = TvOsColors.TextPrimary,
                                    style = TvOsTypography.HeroTitle.copy(fontSize = 21.sp),
                                )
                                Text(
                                    text = if (currentMode == AllAppsMode.DOCK_PICKER) {
                                        "OK — закрепить/убрать в Dock · Долгое OK — меню · Назад — закрыть"
                                    } else {
                                        "OK — запустить · Долгое OK — меню (показать, скрыть, в Dock) · Назад — закрыть"
                                    },
                                    color = TvOsColors.TextMuted,
                                    style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterGlassChip(
                                    label = "Все (${allApps.size})",
                                    selected = filter == AllAppsFilter.ALL,
                                    onClick = { filter = AllAppsFilter.ALL },
                                    modifier = Modifier.focusRequester(firstFilterFocus),
                                )
                                FilterGlassChip(
                                    label = "Скрытые ($hiddenOrSystemCount)",
                                    selected = filter == AllAppsFilter.HIDDEN_AND_SYSTEM,
                                    onClick = { filter = AllAppsFilter.HIDDEN_AND_SYSTEM },
                                )
                                FilterGlassChip(
                                    label = "В Dock (${dockPackages.size})",
                                    selected = filter == AllAppsFilter.IN_DOCK,
                                    onClick = { filter = AllAppsFilter.IN_DOCK },
                                )
                                FilterGlassChip(
                                    label = if (currentMode == AllAppsMode.DOCK_PICKER) "Режим: Dock" else "Режим: Запуск",
                                    selected = currentMode == AllAppsMode.DOCK_PICKER,
                                    onClick = {
                                        currentMode = if (currentMode == AllAppsMode.DOCK_PICKER) {
                                            AllAppsMode.BROWSE
                                        } else {
                                            AllAppsMode.DOCK_PICKER
                                        }
                                    },
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        if (rows.isEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Text(
                                    text = "Нет приложений в этой категории",
                                    color = TvOsColors.TextSecondary,
                                    style = TvOsTypography.HeroSubtitle,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(
                                    items = rows,
                                    key = { idx, _ -> "all_${filter.name}_$idx" },
                                ) { rowIdx, rowApps ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        rowApps.forEachIndexed { colIdx, app ->
                                            val inDock = app.packageName in dockPackages
                                            val isHidden = app.packageName in hiddenPackages
                                            val badge = when {
                                                inDock -> "Dock ✓"
                                                isHidden -> "Скрыто"
                                                app.isSystemNoise -> "Система"
                                                else -> null
                                            }
                                            val badgeColor = when {
                                                inDock -> TvOsColors.AccentBlue
                                                isHidden -> Color(0xCCFF9F0A)
                                                else -> Color(0xB3222A3A)
                                            }

                                            Box(modifier = Modifier.width(140.dp)) {
                                                TvOsAppCard(
                                                    app = app,
                                                    cardWidth = 140.dp,
                                                    cardHeight = 79.dp,
                                                    cornerRadius = 18.dp,
                                                    showLabel = true,
                                                    showLabelOnlyWhenFocused = false,
                                                    onFocused = {},
                                                    onClick = {
                                                        if (currentMode == AllAppsMode.DOCK_PICKER) {
                                                            onToggleDockPin(app)
                                                        } else {
                                                            onDismiss()
                                                            onLaunchApp(app)
                                                        }
                                                    },
                                                    onLongPress = { onLongPressApp(app) },
                                                    modifier = if (rowIdx == 0 && colIdx == 0) {
                                                        Modifier.focusRequester(firstAppFocus)
                                                    } else {
                                                        Modifier
                                                    },
                                                )

                                                if (badge != null) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(top = 6.dp, end = 6.dp)
                                                            .clip(CircleShape)
                                                            .background(badgeColor)
                                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                                    ) {
                                                        Text(
                                                            text = badge,
                                                            color = Color.White,
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        repeat((5 - rowApps.size).coerceAtLeast(0)) {
                                            Spacer(modifier = Modifier.width(140.dp))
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
}

/**
 * Compact Liquid Glass checklist overlay allowing the user to pick apps that ALWAYS render
 * their live tvOS Top Shelf above any wallpaper (even Aerial 4K Video or Photo of the Day).
 */
@Composable
fun TopShelfPriorityOverlay(
    visible: Boolean,
    allApps: List<LauncherApp>,
    appsWithMedia: Set<String>,
    priorityPackages: Set<String>,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onTogglePackage: (LauncherApp) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val candidates = remember(allApps, appsWithMedia, priorityPackages) {
        allApps
            .filter { !it.isSystemNoise || it.packageName in priorityPackages || it.packageName in appsWithMedia }
            .sortedWith(
                compareByDescending<LauncherApp> { it.packageName in priorityPackages }
                    .thenByDescending { it.packageName in appsWithMedia }
                    .thenBy { it.label.lowercase() },
            )
    }

    LaunchedEffect(visible) {
        if (visible && candidates.isNotEmpty()) {
            runCatching { firstFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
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
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(30.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.66f,
                frostAlpha = 0.16f,
                shadowElevation = 28.dp,
                modifier = Modifier
                    .width(440.dp)
                    .heightIn(max = 460.dp),
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    Text(
                        text = "Приоритет Top Shelf",
                        color = TvOsColors.TextPrimary,
                        style = TvOsTypography.HeroTitle.copy(fontSize = 19.sp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Выбранные приложения показывают Top Shelf даже поверх видео-заставки Aerial 4K или фото дня.",
                        color = TvOsColors.TextSecondary,
                        style = TvOsTypography.CardLabel.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        itemsIndexed(
                            items = candidates,
                            key = { _, app -> "tsp_${app.packageName}" },
                        ) { idx, app ->
                            val enabled = app.packageName in priorityPackages
                            val hasMedia = app.packageName in appsWithMedia
                            PriorityCheckRow(
                                label = app.label,
                                subtitle = if (hasMedia) "Есть каналы / Watch Next" else app.packageName,
                                enabled = enabled,
                                onClick = { onTogglePackage(app) },
                                modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterGlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "chipScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color(0xF5F5F8FD)
            selected -> TvOsColors.AccentBlue.copy(alpha = 0.45f)
            else -> Color(0x22FFFFFF)
        },
        animationSpec = tween(140),
        label = "chipBg",
    )
    val fg by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0D14) else Color.White,
        animationSpec = tween(140),
        label = "chipFg",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .border(
                width = 1.dp,
                color = if (selected || focused) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.18f),
                shape = CircleShape,
            )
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
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PriorityCheckRow(
    label: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.02f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "prioScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color(0xF5F5F8FD)
            enabled -> TvOsColors.AccentBlue.copy(alpha = 0.28f)
            else -> Color(0x18FFFFFF)
        },
        animationSpec = tween(140),
        label = "prioBg",
    )
    val fg by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0D14) else TvOsColors.TextPrimary,
        animationSpec = tween(140),
        label = "prioFg",
    )
    val subFg by animateColorAsState(
        targetValue = if (focused) Color(0xB30A0D14) else TvOsColors.TextSecondary,
        animationSpec = tween(140),
        label = "prioSubFg",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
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
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = fg,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = subFg,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = if (enabled) "Вкл ✓" else "Выкл",
            color = if (enabled && !focused) TvOsColors.ActiveGreen else fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
