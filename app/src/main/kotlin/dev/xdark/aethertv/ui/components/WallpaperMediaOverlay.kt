package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.data.AerialVideo
import dev.xdark.aethertv.data.AerialVideoCache
import dev.xdark.aethertv.data.PhotoGalleryItem
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens
import dev.xdark.aethertv.ui.theme.TvOsTypography

/**
 * Visual Aerial 4K & Local Video picker with cache badges and auto-rotation setting.
 */
@Composable
fun AerialPickerOverlay(
    visible: Boolean,
    videos: List<AerialVideo>,
    activeVideoId: String,
    autoRotateLabel: String,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSelectVideo: (AerialVideo) -> Unit,
    onCycleAutoRotate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val firstFocus = remember { FocusRequester() }
    var cachedUris by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(visible, videos) {
        if (visible) {
            cachedUris = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                videos.asSequence()
                    .filter { AerialVideoCache.isCached(context, it.uri) }
                    .map { it.uri }
                    .toSet()
            }
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            kotlinx.coroutines.delay(40L)
            runCatching { firstFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
    ) {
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
                shape = RoundedCornerShape(30.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.66f,
                frostAlpha = 0.16f,
                shadowElevation = 28.dp,
                modifier = Modifier
                    .width(480.dp)
                    .heightIn(max = 476.dp),
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    Text(
                        text = "Полёт Aerial 4K / Видео",
                        color = TvOsColors.TextPrimary,
                        style = TvOsTypography.HeroTitle.copy(fontSize = 19.sp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Просмотренные ролики кэшируются локально (до 260 МБ) для мгновенного старта",
                        color = TvOsColors.TextSecondary,
                        style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    MediaPickerRow(
                        title = "Автосмена полёта",
                        subtitle = "Менять видео автоматически",
                        badge = autoRotateLabel,
                        selected = autoRotateLabel != "Выкл",
                        onClick = onCycleAutoRotate,
                        modifier = Modifier.focusRequester(firstFocus),
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        itemsIndexed(videos, key = { _, v -> v.id }) { _, video ->
                            val isSelected = video.id == activeVideoId
                            val cached = video.uri in cachedUris
                            val badge = when {
                                isSelected && cached -> "Активно · Кэш ✓"
                                isSelected -> "Активно ✓"
                                video.isLocal -> "Локальное"
                                cached -> "В кэше ✓"
                                else -> video.collection
                            }
                            MediaPickerRow(
                                title = video.title,
                                subtitle = video.location,
                                badge = badge,
                                selected = isSelected,
                                onClick = { onSelectVideo(video) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 7-day Bing 4K Photo of the Day gallery + local projector photos picker.
 */
@Composable
fun PhotoGalleryOverlay(
    visible: Boolean,
    items: List<PhotoGalleryItem>,
    selectedBingIndex: Int,
    selectedCustomPath: String?,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSelectPhoto: (PhotoGalleryItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(visible, items.size) {
        if (visible && items.isNotEmpty()) runCatching { firstFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
    ) {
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
                shape = RoundedCornerShape(30.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.66f,
                frostAlpha = 0.16f,
                shadowElevation = 28.dp,
                modifier = Modifier
                    .width(480.dp)
                    .heightIn(max = 468.dp),
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    Text(
                        text = "Галерея 4K-фото и свои обои",
                        color = TvOsColors.TextPrimary,
                        style = TvOsTypography.HeroTitle.copy(fontSize = 19.sp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "7 последних пейзажей дня Bing + фото из папок Pictures / Download / DCIM",
                        color = TvOsColors.TextSecondary,
                        style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (items.isEmpty()) {
                        Text(
                            text = "Загрузка галереи…",
                            color = TvOsColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            itemsIndexed(items, key = { _, it -> it.id }) { idx, item ->
                                val selected = if (item.localPath != null) {
                                    selectedCustomPath == item.localPath
                                } else {
                                    selectedCustomPath.isNullOrBlank() && item.bingIndex == selectedBingIndex
                                }
                                MediaPickerRow(
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    badge = if (selected) "Выбрано ✓" else if (item.localPath != null) "Файл" else "4K",
                                    selected = selected,
                                    onClick = { onSelectPhoto(item) },
                                    modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Long-press editor for Vidda HDMI inputs: quick device presets, custom keyboard rename, reset, hide.
 */
@Composable
fun HdmiEditOverlay(
    input: InputSource?,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onRenameInput: (String, String) -> Unit,
    onHideInput: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(input?.id) { mutableStateOf(input?.name.orEmpty()) }
    val firstFocus = remember { FocusRequester() }
    val presets = remember { listOf("Soundbar", "PS5", "Xbox", "ПК", "Apple TV", "Switch", "Приставка") }

    LaunchedEffect(input?.id) {
        if (input != null) runCatching { firstFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = input != null,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(130)),
    ) {
        val target = input ?: return@AnimatedVisibility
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
                shape = RoundedCornerShape(30.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.66f,
                frostAlpha = 0.16f,
                shadowElevation = 28.dp,
                modifier = Modifier.width(440.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(22.dp),
                ) {
                    Text(
                        text = "Вход «${target.name}»",
                        color = TvOsColors.TextPrimary,
                        style = TvOsTypography.HeroTitle.copy(fontSize = 19.sp),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.take(24) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Text(
                        text = "БЫСТРЫЕ НАЗВАНИЯ",
                        color = TvOsColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.9.sp,
                    )

                    val rows = presets.chunked(4)
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        rows.forEachIndexed { rIdx, row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                row.forEachIndexed { cIdx, preset ->
                                    SmallGlassChipButton(
                                        text = preset,
                                        onClick = {
                                            onRenameInput(target.id, preset)
                                            onDismiss()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(if (rIdx == 0 && cIdx == 0) Modifier.focusRequester(firstFocus) else Modifier),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SmallGlassChipButton(
                            text = "Сохранить",
                            highlighted = true,
                            onClick = {
                                onRenameInput(target.id, draft.trim())
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        SmallGlassChipButton(
                            text = "Сбросить имя",
                            onClick = {
                                onRenameInput(target.id, "")
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        SmallGlassChipButton(
                            text = "Скрыть вход",
                            onClick = {
                                onHideInput(target.id)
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

@Composable
private fun MediaPickerRow(
    title: String,
    subtitle: String,
    badge: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.02f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "mpScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color(0xF5F5F8FD)
            selected -> TvOsColors.AccentBlue.copy(alpha = 0.28f)
            else -> Color(0x18FFFFFF)
        },
        animationSpec = tween(140),
        label = "mpBg",
    )
    val fg by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0D14) else TvOsColors.TextPrimary,
        animationSpec = tween(140),
        label = "mpFg",
    )
    val subFg by animateColorAsState(
        targetValue = if (focused) Color(0xB30A0D14) else TvOsColors.TextSecondary,
        animationSpec = tween(140),
        label = "mpSubFg",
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
                        val fire = sawDown
                        sawDown = false
                        if (fire) onClick()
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
                text = title,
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
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = badge,
            color = if (selected && !focused) TvOsColors.ActiveGreen else fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SmallGlassChipButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color(0xF5F5F8FD)
            highlighted -> TvOsColors.AccentBlue.copy(alpha = 0.40f)
            else -> Color(0x22FFFFFF)
        },
        animationSpec = tween(140),
        label = "smChipBg",
    )
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = if (focused) 0.9f else 0.20f), CircleShape)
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
