package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.model.AppFolder
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens

/**
 * Authentic Apple tvOS 27 Folder Tile (matches Reference Screenshot 5):
 * Rounded Liquid Glass container holding a crisp 3x2 mini-preview of the apps inside.
 */
@Composable
fun TvOsFolderCard(
    folder: AppFolder,
    apps: List<LauncherApp>,
    width: Dp,
    height: Dp,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit = {},
    isMoving: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            longPressTriggered = false
            delay(460L)
            if (isPressed) {
                longPressTriggered = true
                isPressed = false
                onLongPress()
            }
        }
    }

    val jiggleAngleState = if (isMoving) {
        val inf = rememberInfiniteTransition(label = "folderJiggle")
        inf.animateFloat(
            initialValue = -1.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "folderJiggleRot",
        )
    } else {
        null
    }

    val scaleState = animateFloatAsState(
        targetValue = when {
            isMoving -> 1.15f
            isPressed -> 1.04f
            isFocused -> 1.12f
            else -> 1.0f
        },
        animationSpec = TvOsTokens.focusSpring(),
        label = "folderScale",
    )
    val labelAlphaState = animateFloatAsState(
        targetValue = if (isFocused || isMoving) 1f else 0f,
        animationSpec = tween(160),
        label = "folderLabelAlpha",
    )

    val shape = remember { RoundedCornerShape(TvOsTokens.DockCardCornerRadius) }
    val previewApps = remember(apps) { apps.take(6) }

    Column(
        modifier = modifier
            .width(width)
            .onFocusChanged {
                isFocused = it.isFocused
                if (!it.isFocused) isPressed = false
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) {
                            isPressed = true
                            longPressTriggered = false
                        } else if (native.isLongPress && isPressed && !longPressTriggered) {
                            longPressTriggered = true
                            isPressed = false
                            onLongPress()
                        }
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val wasPressed = isPressed
                        val wasLong = longPressTriggered
                        isPressed = false
                        longPressTriggered = false
                        if (wasPressed && !wasLong) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .width(width)
                .height(height)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                    rotationZ = jiggleAngleState?.value ?: 0f
                },
        ) {
            LiquidGlassPanel(
                shape = shape,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.30f,
                frostAlpha = if (isFocused || isMoving) 0.28f else 0.18f,
                shadowElevation = if (isFocused || isMoving) 24.dp else 10.dp,
                borderWidth = if (isMoving) 2.5.dp else if (isFocused) 2.dp else 1.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                ) {
                    val rows = previewApps.chunked(3)
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            row.forEach { app ->
                                val bmp = app.artworkImage
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(app.accentColor).copy(alpha = 0.85f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = app.label,
                                            contentScale = if (app.isTvBanner) ContentScale.Crop else ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(if (app.isTvBanner) 0.dp else 3.dp),
                                        )
                                    } else {
                                        Text(
                                            text = app.label.take(1).uppercase(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                            repeat((3 - row.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = folder.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = labelAlphaState.value },
        )
    }
}

/**
 * Centered tvOS Liquid Glass Folder Modal displaying the apps inside a folder.
 */
@Composable
fun FolderModalOverlay(
    folder: AppFolder?,
    apps: List<LauncherApp>,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onLaunchApp: (LauncherApp) -> Unit,
    onLongPressApp: (LauncherApp) -> Unit,
    onRenameFolder: (AppFolder) -> Unit,
    onDeleteFolder: (AppFolder) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(folder?.id) {
        if (folder != null) runCatching { firstFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = folder != null,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(200)),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.96f, animationSpec = tween(140)),
    ) {
        if (folder == null) return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_UP &&
                        (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                    ) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(32.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.44f,
                frostAlpha = 0.22f,
                shadowElevation = 32.dp,
                modifier = Modifier.width(660.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = folder.name,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            Text(
                                text = "Зажмите OK на иконке, чтобы убрать из папки",
                                fontSize = 12.sp,
                                color = TvOsColors.TextSecondary,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OverlayPillButton(
                                label = "Переименовать",
                                symbol = TvOsSymbol.Edit,
                                onClick = { onRenameFolder(folder) },
                            )
                            OverlayPillButton(
                                label = "Расформировать",
                                symbol = TvOsSymbol.Trash,
                                onClick = { onDeleteFolder(folder) },
                            )
                        }
                    }

                    val rows = apps.chunked(4)
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        rows.forEachIndexed { rIdx, rowApps ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                rowApps.forEachIndexed { cIdx, app ->
                                    TvOsAppCard(
                                        app = app,
                                        cardWidth = 136.dp,
                                        cardHeight = 84.dp,
                                        showLabel = true,
                                        showLabelOnlyWhenFocused = false,
                                        onFocused = {},
                                        onClick = { onLaunchApp(app) },
                                        onLongPress = { onLongPressApp(app) },
                                        modifier = if (rIdx == 0 && cIdx == 0) {
                                            Modifier.focusRequester(firstFocus)
                                        } else {
                                            Modifier
                                        },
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

/**
 * Liquid Glass picker to add an app to an existing folder or create a new curated folder.
 */
@Composable
fun FolderPickerOverlay(
    app: LauncherApp?,
    folders: List<AppFolder>,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onAssignToFolder: (LauncherApp, String) -> Unit,
    onCreateFolderWithApp: (LauncherApp, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(app?.packageName) {
        if (app != null) runCatching { firstFocus.requestFocus() }
    }

    val presetNames = listOf("Кино", "Медиа", "Игры", "Инструменты", "Система", "Музыка")

    AnimatedVisibility(
        visible = app != null,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)),
        exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.96f, animationSpec = tween(130)),
    ) {
        if (app == null) return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_UP &&
                        (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                    ) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(28.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.48f,
                frostAlpha = 0.22f,
                modifier = Modifier.width(380.dp),
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Папка для «${app.label}»",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    var assignedFirst = false
                    if (folders.isNotEmpty()) {
                        Text(
                            text = "СУЩЕСТВУЮЩИЕ ПАПКИ",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                            color = TvOsColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        folders.forEach { folder ->
                            val mod = if (!assignedFirst) {
                                assignedFirst = true
                                Modifier.focusRequester(firstFocus)
                            } else {
                                Modifier
                            }
                            OverlayListRow(
                                label = "${folder.name} (${folder.packages.size})",
                                symbol = TvOsSymbol.Folder,
                                modifier = mod,
                                onClick = { onAssignToFolder(app, folder.id) },
                            )
                        }
                    }

                    Text(
                        text = "СОЗДАТЬ НОВУЮ ПАПКУ",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        color = TvOsColors.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )

                    val existingNames = folders.map { it.name.lowercase() }.toSet()
                    val availablePresets = presetNames.filter { it.lowercase() !in existingNames }.ifEmpty {
                        listOf("Папка ${folders.size + 1}")
                    }
                    availablePresets.take(5).forEach { name ->
                        val mod = if (!assignedFirst) {
                            assignedFirst = true
                            Modifier.focusRequester(firstFocus)
                        } else {
                            Modifier
                        }
                        OverlayListRow(
                            label = "+ Создать «$name»",
                            symbol = TvOsSymbol.Folder,
                            modifier = mod,
                            onClick = { onCreateFolderWithApp(app, name) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Liquid Glass Rename App dialog (supports remote keyboard + instant reset to original name).
 */
@Composable
fun RenameAppOverlay(
    app: LauncherApp?,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSaveName: (LauncherApp, String) -> Unit,
    onResetName: (LauncherApp) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(app?.packageName) { mutableStateOf(app?.label.orEmpty()) }
    val saveFocus = remember { FocusRequester() }

    LaunchedEffect(app?.packageName) {
        if (app != null) runCatching { saveFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = app != null,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)),
        exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.96f, animationSpec = tween(130)),
    ) {
        if (app == null) return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_UP &&
                        (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                    ) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(28.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.50f,
                frostAlpha = 0.22f,
                modifier = Modifier.width(420.dp),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Переименовать приложение",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.take(32) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OverlayPillButton(
                            label = "Сохранить",
                            symbol = TvOsSymbol.Edit,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(saveFocus),
                            onClick = { onSaveName(app, draft.trim()) },
                        )
                        OverlayPillButton(
                            label = "Сбросить",
                            symbol = TvOsSymbol.Refresh,
                            modifier = Modifier.weight(1f),
                            onClick = { onResetName(app) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Context menu for a Folder tile (long-press OK on a folder): Move, Rename, or Dissolve.
 */
@Composable
fun FolderContextMenuOverlay(
    folder: AppFolder?,
    canMove: Boolean,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onStartMoveFolder: (AppFolder) -> Unit,
    onOpenRenameFolder: (AppFolder) -> Unit,
    onDeleteFolder: (AppFolder) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(folder?.id) {
        if (folder != null) runCatching { firstFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = folder != null,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)),
        exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.96f, animationSpec = tween(130)),
    ) {
        val target = folder ?: return@AnimatedVisibility
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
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
                shape = RoundedCornerShape(28.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.58f,
                frostAlpha = 0.18f,
                modifier = Modifier.width(340.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    Text(
                        text = "Папка «${target.name}»",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    if (canMove) {
                        OverlayListRow(
                            label = "Переместить папку (◀ ▶)",
                            symbol = TvOsSymbol.Move,
                            onClick = { onStartMoveFolder(target) },
                            modifier = Modifier.focusRequester(firstFocus),
                        )
                    }
                    OverlayListRow(
                        label = "Переименовать папку",
                        symbol = TvOsSymbol.Edit,
                        onClick = { onOpenRenameFolder(target) },
                        modifier = if (!canMove) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                    OverlayListRow(
                        label = "Расформировать папку",
                        symbol = TvOsSymbol.Trash,
                        onClick = {
                            onDeleteFolder(target)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

/**
 * Liquid Glass Rename Folder dialog.
 */
@Composable
fun RenameFolderOverlay(
    folder: AppFolder?,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSaveName: (AppFolder, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(folder?.id) { mutableStateOf(folder?.name.orEmpty()) }
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(folder?.id) {
        if (folder != null) runCatching { saveFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = folder != null,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)),
        exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.96f, animationSpec = tween(130)),
    ) {
        val target = folder ?: return@AnimatedVisibility
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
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
                shape = RoundedCornerShape(28.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.56f,
                frostAlpha = 0.20f,
                modifier = Modifier.width(420.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = "Переименовать папку",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.take(24) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OverlayPillButton(
                        label = "Сохранить",
                        symbol = TvOsSymbol.Edit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(saveFocus),
                        onClick = {
                            val cleaned = draft.trim()
                            if (cleaned.isNotEmpty()) onSaveName(target, cleaned)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayListRow(
    label: String,
    symbol: TvOsSymbol,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = if (focused) Color.White else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(140),
        label = "ovRowBg",
    )
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Row(
        modifier = modifier
            .fillMaxWidth()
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
                        val fire = sawDown
                        sawDown = false
                        if (fire) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TvOsIcon(symbol = symbol, tint = fg, size = 16.dp)
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OverlayPillButton(
    label: String,
    symbol: TvOsSymbol,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = if (focused) Color.White else Color.White.copy(alpha = 0.14f),
        animationSpec = tween(140),
        label = "ovPillBg",
    )
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = if (focused) 0.9f else 0.22f), CircleShape)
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
                        val fire = sawDown
                        sawDown = false
                        if (fire) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        TvOsIcon(symbol = symbol, tint = fg, size = 15.dp)
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}
