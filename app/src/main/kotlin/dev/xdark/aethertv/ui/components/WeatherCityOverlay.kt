package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.data.WeatherRepository
import dev.xdark.aethertv.model.WeatherCityCandidate
import dev.xdark.aethertv.model.WeatherInfo
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTypography
import kotlinx.coroutines.delay

private val WeatherModalBgColor = Color(0xF0111926)
private val WeatherModalRimColor = Color(0x4DFFFFFF)
private val WeatherSearchBoxBgColor = Color(0xCC1B2433)
private val WeatherRowBgColor = Color(0xCC1D2636)
private val WeatherRowActiveColor = Color(0xD8245084)
private val WeatherRowFocusedColor = Color(0xFFF2F5FA)
private val WeatherRowRimColor = Color(0x40FFFFFF)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WeatherCityOverlay(
    visible: Boolean,
    selectedCityName: String,
    currentWeather: WeatherInfo?,
    searchResults: List<WeatherCityCandidate>,
    isSearching: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onSelectCity: (WeatherCityCandidate?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    var query by remember(visible) { mutableStateOf("") }
    val firstListFocus = remember { FocusRequester() }
    val keyboardFirstFocus = remember { FocusRequester() }

    LaunchedEffect(visible) {
        onSearchQueryChanged("")
        withFrameNanos { }
        withFrameNanos { }
        runCatching { firstListFocus.requestFocus() }
    }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            onSearchQueryChanged("")
        } else {
            delay(320L)
            onSearchQueryChanged(trimmed)
        }
    }

    val trimmedQuery = query.trim()
    val showingSearch = trimmedQuery.length >= 2
    val displayedCities = if (showingSearch) searchResults else WeatherRepository.popularCities
    val isAutoSelected = selectedCityName.isBlank()

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC205070D))
            .focusProperties {
                onExit = { cancelFocusChange() }
            }
            .focusGroup()
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_DOWN && native.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    if (query.isNotEmpty()) {
                        query = ""
                    } else {
                        onDismiss()
                    }
                    true
                } else {
                    false
                }
            },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier
                .width(860.dp)
                .height(452.dp)
                .drawBehind {
                    val r = 26.dp.toPx()
                    drawRoundRect(color = WeatherModalBgColor, cornerRadius = CornerRadius(r, r))
                    val sw = 1.dp.toPx()
                    drawRoundRect(
                        color = WeatherModalRimColor,
                        topLeft = Offset(sw / 2f, sw / 2f),
                        size = Size(size.width - sw, size.height - sw),
                        cornerRadius = CornerRadius((r - sw / 2f).coerceAtLeast(0f)),
                        style = Stroke(width = sw),
                    )
                }
                .padding(22.dp),
        ) {
            // Left pane: header, search input display & fast inline TV keyboard
            Column(
                modifier = Modifier
                    .weight(1.12f)
                    .fillMaxHeight(),
            ) {
                Text(
                    text = "Город для погоды",
                    color = TvOsColors.TextPrimary,
                    style = TvOsTypography.HeroTitle.copy(fontSize = 22.sp, lineHeight = 26.sp),
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val statusText = buildString {
                    append(if (isAutoSelected) "Сейчас: Авто (по IP)" else "Сейчас: $selectedCityName")
                    if (currentWeather != null) {
                        append("  ·  ${currentWeather.tempCelsius}° ${currentWeather.conditionText}")
                    }
                }
                Text(
                    text = statusText,
                    color = TvOsColors.TextSecondary,
                    style = TvOsTypography.CardLabel.copy(fontSize = 12.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Search query bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .drawBehind {
                            val r = 14.dp.toPx()
                            drawRoundRect(color = WeatherSearchBoxBgColor, cornerRadius = CornerRadius(r, r))
                            val sw = 1.dp.toPx()
                            drawRoundRect(
                                color = WeatherRowRimColor,
                                topLeft = Offset(sw / 2f, sw / 2f),
                                size = Size(size.width - sw, size.height - sw),
                                cornerRadius = CornerRadius((r - sw / 2f).coerceAtLeast(0f)),
                                style = Stroke(width = sw),
                            )
                        }
                        .padding(horizontal = 14.dp),
                ) {
                    TvOsIcon(symbol = TvOsSymbol.Search, tint = TvOsColors.TextSecondary, size = 16.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (query.isEmpty()) "Введите город для поиска…" else query,
                        color = if (query.isEmpty()) TvOsColors.TextMuted else TvOsColors.TextPrimary,
                        style = TvOsTypography.CardLabel.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSearching) {
                        Text(
                            text = "Поиск…",
                            color = TvOsColors.AccentBlue,
                            style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                AetherInlineKeyboard(
                    text = query,
                    onTextChange = { query = it.take(40) },
                    onDone = { runCatching { firstListFocus.requestFocus() } },
                    firstKeyFocus = keyboardFirstFocus,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "◀ Клавиатура  ·  Список городов ▶  ·  Назад — закрыть",
                    color = TvOsColors.TextMuted,
                    style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                    maxLines = 1,
                )
            }

            // Right pane: Auto (by IP) + Popular or Live Geocoding Search results
            Column(
                modifier = Modifier
                    .weight(0.88f)
                    .fillMaxHeight(),
            ) {
                Text(
                    text = when {
                        showingSearch && isSearching -> "Поиск «$trimmedQuery»…"
                        showingSearch -> "Результаты поиска (${displayedCities.size})"
                        else -> "Быстрый выбор"
                    },
                    color = TvOsColors.TextSecondary,
                    style = TvOsTypography.SectionHeader.copy(fontSize = 13.sp),
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                )

                LazyColumn(
                    contentPadding = PaddingValues(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    if (!showingSearch) {
                        item(key = "auto_ip") {
                            WeatherCityRow(
                                title = "Авто (по IP)",
                                subtitle = "Определять город автоматически",
                                selected = isAutoSelected,
                                onClick = { onSelectCity(null) },
                                modifier = Modifier
                                    .focusRequester(firstListFocus)
                                    .focusProperties { left = keyboardFirstFocus },
                            )
                        }
                    }

                    if (showingSearch && !isSearching && displayedCities.isEmpty()) {
                        item(key = "no_results") {
                            Text(
                                text = "Ничего не найдено по запросу «$trimmedQuery»",
                                color = TvOsColors.TextMuted,
                                style = TvOsTypography.CardLabel.copy(fontSize = 13.sp),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = displayedCities,
                            key = { idx, c -> "${c.name}_${c.latitude}_${c.longitude}_$idx" },
                        ) { idx, city ->
                            val isCurrent = !isAutoSelected && selectedCityName.equals(city.name, ignoreCase = true)
                            val rowMod = if (showingSearch && idx == 0) {
                                Modifier
                                    .focusRequester(firstListFocus)
                                    .focusProperties { left = keyboardFirstFocus }
                            } else {
                                Modifier.focusProperties { left = keyboardFirstFocus }
                            }
                            WeatherCityRow(
                                title = city.name,
                                subtitle = city.subtitle,
                                selected = isCurrent,
                                onClick = { onSelectCity(city) },
                                modifier = rowMod,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherCityRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val fg = if (focused) TvOsColors.FocusedInk else TvOsColors.TextPrimary
    val subFg = if (focused) TvOsColors.FocusedSubInk else TvOsColors.TextSecondary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .drawBehind {
                val r = 14.dp.toPx()
                val fill = when {
                    focused -> WeatherRowFocusedColor
                    selected -> WeatherRowActiveColor
                    else -> WeatherRowBgColor
                }
                drawRoundRect(color = fill, cornerRadius = CornerRadius(r, r))
                val sw = (if (focused) 1.2.dp else 1.dp).toPx()
                drawRoundRect(
                    color = if (focused) Color.White else WeatherRowRimColor,
                    topLeft = Offset(sw / 2f, sw / 2f),
                    size = Size(size.width - sw, size.height - sw),
                    cornerRadius = CornerRadius((r - sw / 2f).coerceAtLeast(0f)),
                    style = Stroke(width = sw),
                )
            }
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
            .padding(horizontal = 14.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = fg,
                style = TvOsTypography.CardLabel.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = subFg,
                    style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Text(
                text = "✓",
                color = if (focused) TvOsColors.AccentBlue else Color.White,
                style = TvOsTypography.CardLabel.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            )
        }
    }
}
