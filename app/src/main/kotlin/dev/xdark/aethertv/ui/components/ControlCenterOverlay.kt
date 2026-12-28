package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import dev.xdark.aethertv.data.AppUpdateState
import dev.xdark.aethertv.model.AdbStatus
import dev.xdark.aethertv.model.GlassStyle
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.model.InputStatus
import dev.xdark.aethertv.model.NowPlayingInfo
import dev.xdark.aethertv.model.PosterStyle
import dev.xdark.aethertv.model.ThermalHudPosition
import dev.xdark.aethertv.model.WallpaperPreset
import dev.xdark.aethertv.model.WeatherInfo
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens
import dev.xdark.aethertv.ui.theme.TvOsTypography
import kotlinx.coroutines.delay

private enum class CcPage { MAIN, HDMI, SETTINGS }

private val CcDrawerBgColor = Color(0xE6141D2B)
private val CcDrawerRimColor = Color(0x55FFFFFF)
private val CcBentoRestingColor = Color(0xCC212B3B)
private val CcBentoActiveColor = Color(0xD8245084)
private val CcBentoFocusedColor = Color(0xFFF2F5FA)
private val CcBentoRimColor = Color(0x45FFFFFF)
private val CcSettingsRowShape = RoundedCornerShape(18.dp)
private val CcHdmiRowShape = RoundedCornerShape(20.dp)

/**
 * Authentic boxless floating Bento Control Center matching tvOS 26/27 (reference screenshot 6),
 * enriched with Monet Launcher power features: Weather, Now Playing, Glass/Poster styles,
 * Night Dimmer, Idle Screensaver, live ADB TV-Provider sync, and Backup/Restore.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ControlCenterOverlay(
    visible: Boolean,
    isViddaDevice: Boolean = true,
    isJmgoDevice: Boolean = false,
    platformName: String = "Vidda",
    timeText: String,
    weather: WeatherInfo?,
    weatherCityName: String = "",
    nowPlaying: NowPlayingInfo?,
    networkConnected: Boolean,
    networkName: String,
    inputs: List<InputSource>,
    wallpaperPreset: WallpaperPreset,
    glassStyle: GlassStyle,
    posterStyle: PosterStyle,
    showContinueWatching: Boolean,
    showChannelRows: Boolean,
    idleScreensaverMinutes: Int,
    nightDimPercent: Int,
    autoNightSchedule: Boolean,
    cecVolumeOsdEnabled: Boolean,
    thermalHudEnabled: Boolean,
    thermalHudPosition: ThermalHudPosition,
    jmgoSettingsTranslateEnabled: Boolean = true,
    isAetherSystemImeActive: Boolean,
    useInlineKeyboard: Boolean,
    autoSleepMinutes: Int,
    appUpdateState: AppUpdateState,
    appVersionName: String,
    adbStatus: AdbStatus,
    accessibilityActive: Boolean,
    useAerialVideoScreensaver: Boolean,
    aerialVideoTitle: String,
    photoWallpaperCaption: String,
    openOnPowerOn: Boolean,
    focusSoundsEnabled: Boolean,
    hideEmptyInputs: Boolean,
    mediaItemsCount: Int,
    topShelfPrioritySummary: String,
    totalAppsCount: Int,
    sleepTimerMinutes: Int?,
    isMuted: Boolean,
    showHiddenAndSystem: Boolean,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSelectInput: (InputSource) -> Unit,
    onLongPressInput: (InputSource) -> Unit,
    onToggleHideEmptyInputs: () -> Unit,
    onCycleWallpaper: () -> Unit,
    onOpenTopShelfPriority: () -> Unit,
    onOpenAllApps: () -> Unit,
    onOpenPhotoGallery: () -> Unit,
    onOpenAerialPicker: () -> Unit,
    onOpenWeatherCityPicker: () -> Unit = {},
    onOpenDiagnostics: () -> Unit,
    onCycleGlassStyle: () -> Unit,
    onCyclePosterStyle: () -> Unit,
    onToggleContinueWatching: () -> Unit,
    onToggleChannelRows: () -> Unit,
    onCycleIdleScreensaver: () -> Unit,
    onCycleNightDim: () -> Unit,
    onToggleAutoNightSchedule: () -> Unit,
    onToggleCecVolumeOsd: () -> Unit,
    onToggleThermalHud: () -> Unit,
    onCycleThermalHudPosition: () -> Unit,
    onToggleJmgoSettingsTranslate: () -> Unit = {},
    onToggleSystemKeyboard: () -> Unit,
    onToggleInlineKeyboard: () -> Unit,
    onCycleAutoSleepMinutes: () -> Unit,
    onOpenRemoteButtons: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onOpenSetupWizard: () -> Unit,
    onCheckOrInstallUpdate: () -> Unit,
    onToggleAerialVideoScreensaver: () -> Unit,
    onEnableViddaRemote: () -> Unit,
    onToggleOpenOnPowerOn: () -> Unit,
    onToggleFocusSounds: () -> Unit,
    onConnectOrRefreshAdb: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onSleepProjector: () -> Unit,
    onOpenScreensaver: () -> Unit,
    onOpenQuickSearch: () -> Unit,
    onOpenAppSwitcher: () -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onCycleSleepTimer: () -> Unit,
    onPlayPauseMedia: () -> Unit,
    onSkipNextMedia: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenProjectorSettings: () -> Unit,
    onToggleShowHidden: () -> Unit,
    onDismiss: () -> Unit,
) {
    var page by remember(visible) { mutableStateOf(CcPage.MAIN) }
    var focusPageBodyToken by remember(visible) { mutableIntStateOf(0) }
    var pendingBodyFocusTarget by remember(visible) { mutableStateOf<CcPage?>(null) }
    val firstFocus = remember { FocusRequester() }
    val hdmiFirstFocus = remember { FocusRequester() }
    val settingsFirstFocus = remember { FocusRequester() }
    val mainTabFocus = remember { FocusRequester() }
    val hdmiTabFocus = remember { FocusRequester() }
    val settingsTabFocus = remember { FocusRequester() }

    LaunchedEffect(visible, focusPageBodyToken) {
        if (visible) {
            val target = pendingBodyFocusTarget ?: page
            // Wait for the new page composition & layout before requesting focus
            withFrameNanos { }
            withFrameNanos { }
            when (target) {
                CcPage.MAIN -> runCatching { firstFocus.requestFocus() }
                CcPage.HDMI -> runCatching { hdmiFirstFocus.requestFocus() }
                CcPage.SETTINGS -> runCatching { settingsFirstFocus.requestFocus() }
            }
            pendingBodyFocusTarget = null
        }
    }

    fun switchToPage(target: CcPage, focusBody: Boolean = true) {
        if (focusBody) {
            pendingBodyFocusTarget = target
        }
        if (page != target) {
            page = target
        }
        if (focusBody) focusPageBodyToken++
    }

    val showHdmiTab = isViddaDevice || inputs.isNotEmpty()
    val rightFromMain = if (showHdmiTab) CcPage.HDMI else CcPage.SETTINGS
    val leftFromSettings = if (showHdmiTab) CcPage.HDMI else CcPage.MAIN

    val activeHdmiSummary = remember(inputs) {
        val working = inputs.firstOrNull { it.status is InputStatus.Working }
        val connected = inputs.firstOrNull { it.status is InputStatus.Connected }
        when {
            working != null -> {
                val dev = (working.status as InputStatus.Working).deviceName
                if (!dev.isNullOrBlank()) dev else working.name
            }
            connected != null -> connected.name
            inputs.isNotEmpty() -> inputs.first().name
            else -> "Нет входов"
        }
    }

    if (visible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xB305070D))
                .focusProperties {
                    onExit = {
                        if (visible) cancelFocusChange()
                    }
                }
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                        when (native.keyCode) {
                            AndroidKeyEvent.KEYCODE_BACK -> {
                                if (page != CcPage.MAIN) {
                                    switchToPage(CcPage.MAIN, focusBody = true)
                                } else {
                                    onDismiss()
                                }
                                true
                            }
                            AndroidKeyEvent.KEYCODE_MENU -> {
                                onDismiss()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 18.dp, end = 22.dp, bottom = 18.dp)
                    .width(if (page == CcPage.SETTINGS) 372.dp else 310.dp)
                    .drawBehind {
                        val r = 28.dp.toPx()
                        val cr = CornerRadius(r, r)
                        drawRoundRect(color = CcDrawerBgColor, cornerRadius = cr)
                        val sw = 1.dp.toPx()
                        drawRoundRect(
                            color = CcDrawerRimColor,
                            topLeft = Offset(sw / 2f, sw / 2f),
                            size = Size(size.width - sw, size.height - sw),
                            cornerRadius = CornerRadius((r - sw / 2f).coerceAtLeast(0f)),
                            style = Stroke(width = sw),
                        )
                    },
            ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                    // Header bar: Clock + Weather on left, Apple tab icons on right
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = timeText,
                                color = TvOsColors.TextPrimary.copy(alpha = 0.92f),
                                style = TvOsTypography.StatusClock.copy(
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                            )
                            weather?.let { w ->
                                Text(
                                    text = "${w.tempCelsius}°",
                                    color = TvOsColors.TextSecondary.copy(alpha = 0.85f),
                                    style = TvOsTypography.CardLabel.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HeaderTabButton(
                                symbol = TvOsSymbol.ControlCenter,
                                highlighted = page == CcPage.MAIN,
                                onSelect = { if (pendingBodyFocusTarget == null) switchToPage(CcPage.MAIN, focusBody = false) },
                                onConfirm = { switchToPage(CcPage.MAIN, focusBody = true) },
                                modifier = Modifier
                                    .focusRequester(mainTabFocus)
                                    .focusProperties {
                                        left = FocusRequester.Cancel
                                        right = if (showHdmiTab) hdmiTabFocus else settingsTabFocus
                                        down = firstFocus
                                    },
                            )
                            if (showHdmiTab) {
                                HeaderTabButton(
                                    symbol = TvOsSymbol.Hdmi,
                                    highlighted = page == CcPage.HDMI,
                                    onSelect = { if (pendingBodyFocusTarget == null) switchToPage(CcPage.HDMI, focusBody = false) },
                                    onConfirm = { switchToPage(CcPage.HDMI, focusBody = true) },
                                    modifier = Modifier
                                        .focusRequester(hdmiTabFocus)
                                        .focusProperties {
                                            left = mainTabFocus
                                            right = settingsTabFocus
                                            down = hdmiFirstFocus
                                        },
                                )
                            }
                            HeaderTabButton(
                                symbol = TvOsSymbol.Sliders,
                                highlighted = page == CcPage.SETTINGS,
                                onSelect = { if (pendingBodyFocusTarget == null) switchToPage(CcPage.SETTINGS, focusBody = false) },
                                onConfirm = { switchToPage(CcPage.SETTINGS, focusBody = true) },
                                modifier = Modifier
                                    .focusRequester(settingsTabFocus)
                                    .focusProperties {
                                        left = if (showHdmiTab) hdmiTabFocus else mainTabFocus
                                        right = FocusRequester.Cancel
                                        down = settingsFirstFocus
                                    },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    when (page) {
                            CcPage.MAIN -> {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    // Bento Top Block: Tall Left Screensaver/Weather square + 2 Right Stacked Pills
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        BentoGlassButton(
                                            shape = RoundedCornerShape(26.dp),
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = onOpenScreensaver,
                                            modifier = Modifier
                                                .size(width = 124.dp, height = 122.dp)
                                                .focusRequester(firstFocus)
                                                .focusProperties { up = mainTabFocus },
                                        ) { fg, subFg ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier.fillMaxSize().padding(12.dp),
                                            ) {
                                                TvOsIcon(symbol = TvOsSymbol.Power, tint = fg, size = 36.dp)
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(
                                                    text = "Заставка",
                                                    color = fg,
                                                    style = TvOsTypography.CardLabel.copy(
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                )
                                                weather?.let { w ->
                                                    Text(
                                                        text = "${w.tempCelsius}° ${w.conditionText}",
                                                        color = subFg,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                    )
                                                }
                                            }
                                        }

                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            BentoGlassButton(
                                                shape = RoundedCornerShape(28.dp),
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenWifiSettings,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(56.dp)
                                                    .focusProperties { up = mainTabFocus }
                                                    .edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                            ) { fg, subFg ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(horizontal = 14.dp),
                                                ) {
                                                    TvOsIcon(
                                                        symbol = TvOsSymbol.Wifi,
                                                        tint = if (networkConnected) TvOsColors.AccentBlue else subFg,
                                                        size = 18.dp,
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = "Wi-Fi",
                                                            color = fg,
                                                            style = TvOsTypography.CardLabel.copy(
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            maxLines = 1,
                                                        )
                                                        Text(
                                                            text = networkName,
                                                            color = subFg,
                                                            style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }

                                            if (showHdmiTab) {
                                                BentoGlassButton(
                                                    shape = RoundedCornerShape(28.dp),
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = { switchToPage(CcPage.HDMI) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(56.dp)
                                                        .edgeTabSwipe(onRight = { switchToPage(CcPage.HDMI) }),
                                                ) { fg, subFg ->
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 14.dp),
                                                    ) {
                                                        TvOsIcon(
                                                            symbol = TvOsSymbol.Hdmi,
                                                            tint = if (inputs.any { it.status is InputStatus.Working }) {
                                                                TvOsColors.ActiveGreen
                                                            } else {
                                                                fg
                                                            },
                                                            size = 18.dp,
                                                        )
                                                        Spacer(modifier = Modifier.width(10.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = "HDMI",
                                                                color = fg,
                                                                style = TvOsTypography.CardLabel.copy(
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                ),
                                                                maxLines = 1,
                                                            )
                                                            Text(
                                                                text = activeHdmiSummary,
                                                                color = subFg,
                                                                style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                BentoGlassButton(
                                                    shape = RoundedCornerShape(28.dp),
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onOpenProjectorSettings,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(56.dp)
                                                        .edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                                ) { fg, subFg ->
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 14.dp),
                                                    ) {
                                                        TvOsIcon(symbol = TvOsSymbol.Settings, tint = fg, size = 18.dp)
                                                        Spacer(modifier = Modifier.width(10.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = "Проектор",
                                                                color = fg,
                                                                style = TvOsTypography.CardLabel.copy(
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                ),
                                                                maxLines = 1,
                                                            )
                                                            Text(
                                                                text = "Настройки $platformName",
                                                                color = subFg,
                                                                style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Middle Row: Audio/Mute Pill + Sleep Timer Pill
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        BentoGlassButton(
                                            shape = RoundedCornerShape(28.dp),
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            active = isMuted,
                                            onClick = onToggleMute,
                                            modifier = Modifier.weight(1f).height(54.dp),
                                        ) { fg, subFg ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                            ) {
                                                TvOsIcon(symbol = TvOsSymbol.Audio, tint = fg, size = 18.dp)
                                                Spacer(modifier = Modifier.width(9.dp))
                                                Column {
                                                    Text(
                                                        text = "Аудио",
                                                        color = fg,
                                                        style = TvOsTypography.CardLabel.copy(
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                    )
                                                    Text(
                                                        text = if (isMuted) "Без звука" else "Звук вкл",
                                                        color = subFg,
                                                        style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }

                                        if (isViddaDevice) {
                                            BentoGlassButton(
                                                shape = RoundedCornerShape(28.dp),
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                active = sleepTimerMinutes != null,
                                                onClick = onCycleSleepTimer,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(54.dp)
                                                    .edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                            ) { fg, subFg ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                                ) {
                                                    TvOsIcon(symbol = TvOsSymbol.SleepTimer, tint = fg, size = 18.dp)
                                                    Spacer(modifier = Modifier.width(9.dp))
                                                    Column {
                                                        Text(
                                                            text = "Таймер",
                                                            color = fg,
                                                            style = TvOsTypography.CardLabel.copy(
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                        )
                                                        Text(
                                                            text = sleepTimerMinutes?.let { "$it мин" } ?: "Выкл",
                                                            color = subFg,
                                                            style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            BentoGlassButton(
                                                shape = RoundedCornerShape(28.dp),
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenAllApps,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(54.dp)
                                                    .edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                            ) { fg, subFg ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                                ) {
                                                    TvOsIcon(symbol = TvOsSymbol.Sliders, tint = fg, size = 18.dp)
                                                    Spacer(modifier = Modifier.width(9.dp))
                                                    Column {
                                                        Text(
                                                            text = "Прилож.",
                                                            color = fg,
                                                            style = TvOsTypography.CardLabel.copy(
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                        )
                                                        Text(
                                                            text = "$totalAppsCount шт.",
                                                            color = subFg,
                                                            style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Optional Now Playing floating Liquid Glass capsule (appears when media active!)
                                    if (nowPlaying != null) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            BentoGlassButton(
                                                shape = RoundedCornerShape(24.dp),
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                active = nowPlaying.isPlaying,
                                                onClick = onPlayPauseMedia,
                                                modifier = Modifier.weight(1f).height(52.dp),
                                            ) { fg, subFg ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                                ) {
                                                    TvOsIcon(
                                                        symbol = if (nowPlaying.isPlaying) TvOsSymbol.Pause else TvOsSymbol.Play,
                                                        tint = fg,
                                                        size = 16.dp,
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = nowPlaying.title,
                                                            color = fg,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            style = TvOsTypography.CardLabel.copy(
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                        )
                                                        nowPlaying.artist?.let { art ->
                                                            Text(
                                                                text = art,
                                                                color = subFg,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            BentoGlassButton(
                                                shape = CircleShape,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onSkipNextMedia,
                                                modifier = Modifier
                                                    .size(52.dp)
                                                    .edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                            ) { fg, _ ->
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                    TvOsIcon(symbol = TvOsSymbol.SkipNext, tint = fg, size = 18.dp)
                                                }
                                            }
                                        }
                                    }

                                    // Volume stepper + App Switcher quick row
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        BentoGlassButton(
                                            shape = RoundedCornerShape(24.dp),
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = { onStepVolume(-1) },
                                            modifier = Modifier.weight(1f).height(44.dp),
                                        ) { fg, _ ->
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                Text(
                                                    text = "Звук −",
                                                    color = fg,
                                                    style = TvOsTypography.CardLabel.copy(
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                )
                                            }
                                        }
                                        BentoGlassButton(
                                            shape = RoundedCornerShape(24.dp),
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = { onStepVolume(+1) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .then(
                                                    if (!isViddaDevice && !accessibilityActive) {
                                                        Modifier.edgeTabSwipe(onRight = { switchToPage(rightFromMain) })
                                                    } else {
                                                        Modifier
                                                    },
                                                ),
                                        ) { fg, _ ->
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                Text(
                                                    text = "Звук +",
                                                    color = fg,
                                                    style = TvOsTypography.CardLabel.copy(
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                )
                                            }
                                        }
                                        if (isViddaDevice || accessibilityActive) {
                                            BentoGlassButton(
                                                shape = RoundedCornerShape(24.dp),
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenAppSwitcher,
                                                modifier = Modifier
                                                    .weight(1.1f)
                                                    .height(44.dp)
                                                    .edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                            ) { fg, _ ->
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                    Text(
                                                        text = "Недавние",
                                                        color = fg,
                                                        style = TvOsTypography.CardLabel.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Bottom Row: 4 Floating Circular Liquid Glass Buttons
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                    ) {
                                        BentoCircleButton(
                                            symbol = TvOsSymbol.Wallpaper,
                                            active = wallpaperPreset != WallpaperPreset.DYNAMIC_TVOS,
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = onCycleWallpaper,
                                            onLongPress = {
                                                if (wallpaperPreset == WallpaperPreset.AERIAL_VIDEO) {
                                                    onOpenAerialPicker()
                                                } else {
                                                    onOpenPhotoGallery()
                                                }
                                            },
                                        )
                                        BentoCircleButton(
                                            symbol = TvOsSymbol.Search,
                                            active = false,
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = onOpenQuickSearch,
                                        )
                                        BentoCircleButton(
                                            symbol = TvOsSymbol.Settings,
                                            active = false,
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = onOpenProjectorSettings,
                                        )
                                        BentoCircleButton(
                                            symbol = TvOsSymbol.Sliders,
                                            active = false,
                                            blurredBackdrop = blurredBackdrop,
                                            rootWidthPx = rootWidthPx,
                                            rootHeightPx = rootHeightPx,
                                            onClick = { switchToPage(CcPage.SETTINGS) },
                                            modifier = Modifier.edgeTabSwipe(onRight = { switchToPage(rightFromMain) }),
                                        )
                                    }

                                    Text(
                                        text = if (showHdmiTab) {
                                            "${wallpaperPreset.title} · ▶ HDMI / Параметры"
                                        } else {
                                            "${wallpaperPreset.title} · ▶ Параметры"
                                        },
                                        color = TvOsColors.TextSecondary.copy(alpha = 0.72f),
                                        style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                                        modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                                    )
                                }
                            }

                            CcPage.HDMI -> {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.edgeTabSwipe(
                                        onLeft = { switchToPage(CcPage.MAIN) },
                                        onRight = { switchToPage(CcPage.SETTINGS) },
                                    ),
                                ) {
                                    Text(
                                        text = "Входы HDMI",
                                        color = TvOsColors.TextSecondary,
                                        style = TvOsTypography.SectionHeader.copy(fontSize = 13.sp),
                                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                                    )
                                    LazyColumn(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 326.dp),
                                    ) {
                                        itemsIndexed(inputs, key = { _, input -> input.id }) { idx, input ->
                                            HdmiGlassRow(
                                                input = input,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = { onSelectInput(input) },
                                                onLongPress = { onLongPressInput(input) },
                                                modifier = if (idx == 0) {
                                                    Modifier
                                                        .focusRequester(hdmiFirstFocus)
                                                        .focusProperties { up = hdmiTabFocus }
                                                } else {
                                                    Modifier
                                                },
                                            )
                                        }
                                        item(key = "hide_empty_hdmi") {
                                            SettingsGlassRow(
                                                title = "Скрывать пустые HDMI",
                                                value = if (hideEmptyInputs) "Вкл" else "Выкл",
                                                active = hideEmptyInputs,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleHideEmptyInputs,
                                                modifier = if (inputs.isEmpty()) {
                                                    Modifier
                                                        .focusRequester(hdmiFirstFocus)
                                                        .focusProperties { up = hdmiTabFocus }
                                                } else {
                                                    Modifier
                                                },
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Долгое OK на входе — переименовать / скрыть",
                                        color = TvOsColors.TextSecondary.copy(alpha = 0.72f),
                                        style = TvOsTypography.CardLabel.copy(fontSize = 10.sp),
                                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                    )
                                    Text(
                                        text = "◀ Дашборд  ·  Параметры ▶",
                                        color = TvOsColors.TextMuted,
                                        style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                    )
                                }
                            }

                            CcPage.SETTINGS -> {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.edgeTabSwipe(
                                        onLeft = { switchToPage(leftFromSettings) },
                                    ),
                                ) {
                                    Text(
                                        text = "Настройки Aether TV",
                                        color = TvOsColors.TextSecondary,
                                        style = TvOsTypography.SectionHeader.copy(fontSize = 13.sp),
                                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                                    )

                                    LazyColumn(
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 356.dp),
                                    ) {
                                        item {
                                            SettingsGlassRow(
                                                title = "Обои главного экрана",
                                                value = wallpaperPreset.title,
                                                active = wallpaperPreset == WallpaperPreset.AERIAL_VIDEO || wallpaperPreset == WallpaperPreset.CINEMA_SCENES,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onCycleWallpaper,
                                                modifier = Modifier
                                                    .focusRequester(settingsFirstFocus)
                                                    .focusProperties { up = settingsTabFocus },
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Приоритет Top Shelf",
                                                value = topShelfPrioritySummary,
                                                active = topShelfPrioritySummary != "Выкл",
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenTopShelfPriority,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Все приложения",
                                                value = "$totalAppsCount шт.",
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenAllApps,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Город погоды",
                                                value = weatherCityName.ifBlank { "Авто (по IP)" },
                                                active = weatherCityName.isNotBlank(),
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenWeatherCityPicker,
                                            )
                                        }
                                        if (isViddaDevice) {
                                            item {
                                                SettingsGlassRow(
                                                    title = "Пульт Vidda и App Switcher",
                                                    value = if (accessibilityActive) "Вкл ✓ (выкл)" else "Выкл (включить)",
                                                    active = accessibilityActive,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onEnableViddaRemote,
                                                )
                                            }
                                            item {
                                                SettingsGlassRow(
                                                    title = "TV-каналы и Watch Next",
                                                    value = when (adbStatus) {
                                                        AdbStatus.CONNECTED -> "$mediaItemsCount шт. · Обновить"
                                                        AdbStatus.NEEDS_AUTH -> "Разрешить ADB"
                                                        else -> adbStatus.label
                                                    },
                                                    active = adbStatus == AdbStatus.CONNECTED,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onConnectOrRefreshAdb,
                                                )
                                            }
                                        } else if (platformName == "JMGO") {
                                            item {
                                                SettingsGlassRow(
                                                    title = "Основной лаунчер JMGO",
                                                    value = if (accessibilityActive) "Вкл ✓ (вернуть сток)" else "Выкл (включить)",
                                                    active = accessibilityActive,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onEnableViddaRemote,
                                                )
                                            }
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Видео-заставка Aerial 4K",
                                                value = if (useAerialVideoScreensaver) "Вкл" else "Выкл",
                                                active = useAerialVideoScreensaver,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleAerialVideoScreensaver,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Полёт Aerial / Видео",
                                                value = aerialVideoTitle,
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenAerialPicker,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Галерея 4K-фото / свои",
                                                value = photoWallpaperCaption.take(14),
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenPhotoGallery,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Продолжить просмотр",
                                                value = if (showContinueWatching) "Вкл" else "Выкл",
                                                active = showContinueWatching,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleContinueWatching,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Ленты каналов",
                                                value = if (showChannelRows) "Вкл" else "Выкл",
                                                active = showChannelRows,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleChannelRows,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Формат постеров",
                                                value = posterStyle.title,
                                                active = posterStyle == PosterStyle.PORTRAIT_2_3,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onCyclePosterStyle,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Стиль стекла",
                                                value = glassStyle.title,
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onCycleGlassStyle,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Ночной режим UI",
                                                value = if (nightDimPercent == 0) "Выкл" else "-$nightDimPercent%",
                                                active = nightDimPercent > 0,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onCycleNightDim,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Авто-ночь (23:00–07:00)",
                                                value = if (autoNightSchedule) "Вкл" else "Выкл",
                                                active = autoNightSchedule,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleAutoNightSchedule,
                                            )
                                        }
                                        if (isViddaDevice) {
                                            item {
                                                SettingsGlassRow(
                                                    title = "Громкость CEC (OSD)",
                                                    value = if (cecVolumeOsdEnabled) "Вкл" else "Выкл",
                                                    active = cecVolumeOsdEnabled,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onToggleCecVolumeOsd,
                                                )
                                            }
                                            item {
                                                SettingsGlassRow(
                                                    title = "Монитор CPU и лазера",
                                                    value = if (thermalHudEnabled) "Вкл" else "Выкл",
                                                    active = thermalHudEnabled,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onToggleThermalHud,
                                                )
                                            }
                                            item {
                                                SettingsGlassRow(
                                                    title = "Позиция термо-HUD",
                                                    value = thermalHudPosition.title,
                                                    active = thermalHudEnabled,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                onClick = onCycleThermalHudPosition,
                                            )
                                        }
                                    }
                                    if (isJmgoDevice) {
                                        item {
                                            SettingsGlassRow(
                                                title = "Саундбар CEC (OSD и сон)",
                                                value = if (cecVolumeOsdEnabled) "Вкл" else "Выкл",
                                                active = cecVolumeOsdEnabled,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleCecVolumeOsd,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Перевод настроек JMGO",
                                                value = if (jmgoSettingsTranslateEnabled) "Вкл" else "Выкл",
                                                active = jmgoSettingsTranslateEnabled,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleJmgoSettingsTranslate,
                                            )
                                        }
                                    }
                                    item {
                                        SettingsGlassRow(
                                            title = "Системная клавиатура",
                                                value = when {
                                                    isAetherSystemImeActive -> "Aether IME"
                                                    isViddaDevice -> "ruKeyboard"
                                                    else -> "Выбрать →"
                                                },
                                                active = isAetherSystemImeActive,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleSystemKeyboard,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Встроенная клав. в поиске",
                                                value = if (useInlineKeyboard) "Вкл" else "Выкл",
                                                active = useInlineKeyboard,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleInlineKeyboard,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Голосовой поиск",
                                                value = "Настроить →",
                                                active = true,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenVoiceSettings,
                                            )
                                        }
                                        if (isViddaDevice || (platformName == "JMGO" && accessibilityActive)) {
                                            item {
                                                SettingsGlassRow(
                                                    title = "Кнопки пульта",
                                                    value = "Настроить →",
                                                    active = false,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onOpenRemoteButtons,
                                                )
                                            }
                                        }
                                        if (isViddaDevice) {
                                            item {
                                                SettingsGlassRow(
                                                    title = "Автосон при простое",
                                                    value = if (autoSleepMinutes == 0) "Выкл" else "$autoSleepMinutes мин",
                                                    active = autoSleepMinutes > 0,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onCycleAutoSleepMinutes,
                                                )
                                            }
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Автозаставка",
                                                value = if (idleScreensaverMinutes == 0) "Выкл" else "$idleScreensaverMinutes мин",
                                                active = idleScreensaverMinutes > 0,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onCycleIdleScreensaver,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Автозапуск при включении",
                                                value = if (openOnPowerOn) "Вкл" else "Выкл",
                                                active = openOnPowerOn,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleOpenOnPowerOn,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Звуки навигации tvOS",
                                                value = if (focusSoundsEnabled) "Вкл" else "Выкл",
                                                active = focusSoundsEnabled,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleFocusSounds,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Скрытые и системные",
                                                value = if (showHiddenAndSystem) "Показаны" else "Скрыты",
                                                active = showHiddenAndSystem,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onToggleShowHidden,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Сохранить бэкап",
                                                value = "JSON",
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onExportBackup,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = "Восстановить бэкап",
                                                value = "JSON",
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onImportBackup,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = if (isViddaDevice) "Мастер настройки Vidda" else "Мастер настройки",
                                                value = "Запустить →",
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenSetupWizard,
                                            )
                                        }
                                        item {
                                            val (updValue, updActive) = when (appUpdateState) {
                                                AppUpdateState.Checking -> "Проверка…" to false
                                                is AppUpdateState.Available -> "v${appUpdateState.version} · Обновить!" to true
                                                is AppUpdateState.Downloading -> "Загрузка ${appUpdateState.percent}%…" to true
                                                is AppUpdateState.Installing -> "Установка…" to true
                                                is AppUpdateState.UpToDate -> "v${appUpdateState.currentVersion} ✓" to false
                                                is AppUpdateState.Error -> "Ошибка сети" to false
                                                AppUpdateState.Idle -> "v$appVersionName · Проверить" to false
                                            }
                                            SettingsGlassRow(
                                                title = "Обновление Aether TV",
                                                value = updValue,
                                                active = updActive,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onCheckOrInstallUpdate,
                                            )
                                        }
                                        item {
                                            SettingsGlassRow(
                                                title = if (isViddaDevice) "Диагностика и Vidda" else "Диагностика системы",
                                                value = if (isViddaDevice) "ОЗУ · Кэш · Экран" else "ОЗУ · CPU · Кэш",
                                                active = false,
                                                blurredBackdrop = blurredBackdrop,
                                                rootWidthPx = rootWidthPx,
                                                rootHeightPx = rootHeightPx,
                                                onClick = onOpenDiagnostics,
                                            )
                                        }
                                        if (isViddaDevice) {
                                            item {
                                                SettingsGlassRow(
                                                    title = "Усыпить проектор",
                                                    value = "ADB",
                                                    active = false,
                                                    blurredBackdrop = blurredBackdrop,
                                                    rootWidthPx = rootWidthPx,
                                                    rootHeightPx = rootHeightPx,
                                                    onClick = onSleepProjector,
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = if (showHdmiTab) "◀ HDMI  ·  Назад — вернуться" else "◀ Дашборд  ·  Назад — вернуться",
                                        color = TvOsColors.TextMuted,
                                        style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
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
private fun SettingsGlassRow(
    title: String,
    value: String,
    active: Boolean,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BentoGlassButton(
        shape = CcSettingsRowShape,
        cornerRadius = 18.dp,
        animateScale = false,
        blurredBackdrop = blurredBackdrop,
        rootWidthPx = rootWidthPx,
        rootHeightPx = rootHeightPx,
        active = active,
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(48.dp),
    ) { fg, subFg ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxSize().padding(horizontal = 15.dp),
        ) {
            Text(
                text = title,
                color = fg,
                style = TvOsTypography.CardLabel.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = value,
                color = subFg,
                style = TvOsTypography.CardLabel.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

private fun Modifier.edgeTabSwipe(
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
): Modifier = this.onPreviewKeyEvent { ev ->
    val native = ev.nativeKeyEvent
    if (native.action != AndroidKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
    when {
        native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT && onLeft != null -> {
            onLeft()
            true
        }
        native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT && onRight != null -> {
            onRight()
            true
        }
        else -> false
    }
}

@Composable
private fun HeaderTabButton(
    symbol: TvOsSymbol,
    highlighted: Boolean,
    onSelect: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.16f else 1.0f,
        animationSpec = TvOsTokens.focusTween(focused),
        label = "tabScale",
    )
    val active = focused || highlighted

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(30.dp)
            .graphicsLayer {
                val scale = scaleState.value
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (active) Modifier.background(TvOsTokens.FocusedPorcelainBrush, CircleShape)
                else Modifier.background(Color(0x2EFFFFFF), CircleShape),
            )
            .border(
                width = if (focused) 1.5.dp else 0.75.dp,
                color = if (focused) TvOsColors.AccentBlue else Color(0x40FFFFFF),
                shape = CircleShape,
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    onSelect()
                } else {
                    sawDown = false
                }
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
                        if (valid) onConfirm()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        TvOsIcon(
            symbol = symbol,
            tint = if (active) TvOsColors.FocusedInk else TvOsColors.TextPrimary.copy(alpha = 0.85f),
            size = 14.dp,
        )
    }
}

@Composable
private fun BentoCircleButton(
    symbol: TvOsSymbol,
    active: Boolean,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
) {
    BentoGlassButton(
        shape = CircleShape,
        cornerRadius = 28.dp,
        blurredBackdrop = blurredBackdrop,
        rootWidthPx = rootWidthPx,
        rootHeightPx = rootHeightPx,
        active = active,
        onClick = onClick,
        onLongPress = onLongPress,
        modifier = modifier.size(56.dp),
    ) { fg, _ ->
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            TvOsIcon(symbol = symbol, tint = fg, size = 22.dp)
        }
    }
}

@Composable
private fun BentoGlassButton(
    shape: Shape,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    cornerRadius: androidx.compose.ui.unit.Dp = 24.dp,
    animateScale: Boolean = true,
    onLongPress: (() -> Unit)? = null,
    content: @Composable (fg: Color, subFg: Color) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    var longPressFired by remember { mutableStateOf(false) }

    LaunchedEffect(sawDown, onLongPress) {
        if (sawDown && onLongPress != null) {
            longPressFired = false
            delay(480L)
            if (sawDown) {
                longPressFired = true
                sawDown = false
                onLongPress()
            }
        }
    }

    val scaleState = if (animateScale) {
        animateFloatAsState(
            targetValue = if (focused) 1.04f else 1.0f,
            animationSpec = TvOsTokens.focusTween(focused),
            label = "bentoScale",
        )
    } else {
        null
    }
    // Instant color switch eliminates 10x per-frame Compose recompositions on TV GPU
    val fg = if (focused) TvOsColors.FocusedInk else TvOsColors.TextPrimary
    val subFg = if (focused) TvOsColors.FocusedSubInk else TvOsColors.TextSecondary

    Box(
        modifier = modifier
            .then(
                if (scaleState != null) {
                    Modifier.graphicsLayer {
                        val s = scaleState.value
                        scaleX = s
                        scaleY = s
                    }
                } else {
                    Modifier
                },
            )
            .drawBehind {
                val r = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
                val cr = CornerRadius(r, r)
                val fill = when {
                    focused -> CcBentoFocusedColor
                    active -> CcBentoActiveColor
                    else -> CcBentoRestingColor
                }
                drawRoundRect(color = fill, cornerRadius = cr)
                val sw = (if (focused) 1.2.dp else 1.dp).toPx()
                drawRoundRect(
                    color = if (focused) Color.White else CcBentoRimColor,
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
                        if (native.repeatCount == 0) {
                            sawDown = true
                            longPressFired = false
                        } else if (native.isLongPress && sawDown && !longPressFired && onLongPress != null) {
                            longPressFired = true
                            sawDown = false
                            onLongPress()
                        }
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown && !longPressFired
                        sawDown = false
                        longPressFired = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        content(fg, subFg)
    }
}

@Composable
private fun HdmiGlassRow(
    input: InputSource,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusLabel = when (val st = input.status) {
        is InputStatus.Working -> st.deviceName ?: "Активно"
        InputStatus.Connected -> "Подключено"
        InputStatus.Empty -> "Не подключено"
        InputStatus.Unknown -> "Источник"
    }
    val dotColor = when (input.status) {
        is InputStatus.Working -> TvOsColors.ActiveGreen
        InputStatus.Connected -> Color(0xFFFFD60A)
        else -> Color(0x45FFFFFF)
    }

    BentoGlassButton(
        shape = CcHdmiRowShape,
        cornerRadius = 20.dp,
        animateScale = false,
        blurredBackdrop = blurredBackdrop,
        rootWidthPx = rootWidthPx,
        rootHeightPx = rootHeightPx,
        onClick = onClick,
        onLongPress = onLongPress,
        modifier = modifier.fillMaxWidth().height(58.dp),
    ) { fg, subFg ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        ) {
            TvOsIcon(symbol = TvOsSymbol.Hdmi, tint = fg, size = 18.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = input.name,
                    color = fg,
                    style = TvOsTypography.CardLabel.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = statusLabel,
                    color = subFg,
                    style = TvOsTypography.CardLabel.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape),
            )
        }
    }
}
