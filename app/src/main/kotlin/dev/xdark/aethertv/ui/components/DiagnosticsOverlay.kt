package dev.xdark.aethertv.ui.components

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.xdark.aethertv.data.AerialVideoCache
import dev.xdark.aethertv.model.AdbStatus
import dev.xdark.aethertv.model.ThermalHudPosition
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTypography
import dev.xdark.aethertv.vidda.AetherNotificationListener
import dev.xdark.aethertv.vidda.ViddaTelemetryHub
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay

private data class DiagMetrics(
    val ramText: String,
    val storageText: String,
    val aerialCacheMb: String,
    val imageCacheMb: String,
    val notificationListenerActive: Boolean,
)

/**
 * Compact Vidda C2 Ultra System & Diagnostics dashboard:
 * RAM, storage, Aerial 4K cache size, ADB/Accessibility/Notification statuses,
 * cache cleanup, Screen Off (audio-only), Display/Sound shortcuts, Sleep & Reboot.
 */
@Composable
fun DiagnosticsOverlay(
    visible: Boolean,
    isViddaDevice: Boolean = true,
    platformName: String = "Vidda",
    adbStatus: AdbStatus,
    accessibilityActive: Boolean,
    mediaItemsCount: Int,
    hiddenInputsCount: Int,
    cecVolumeOsdEnabled: Boolean,
    thermalHudEnabled: Boolean,
    thermalHudPosition: ThermalHudPosition,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onToggleCecVolumeOsd: () -> Unit,
    onToggleThermalHud: () -> Unit,
    onCycleThermalHudPosition: () -> Unit,
    onClearCaches: () -> Unit,
    onRestoreHiddenInputs: () -> Unit,
    onTurnScreenOff: () -> Unit,
    onOpenDisplaySettings: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onOpenProjectorSettings: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
    onSleepProjector: () -> Unit,
    onRebootProjector: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val firstFocus = remember { FocusRequester() }
    var refreshTick by remember { mutableIntStateOf(0) }
    val telemetry by ViddaTelemetryHub.state.collectAsStateWithLifecycle()

    var metrics by remember {
        mutableStateOf(
            DiagMetrics(
                ramText = "—",
                storageText = "—",
                aerialCacheMb = "—",
                imageCacheMb = "—",
                notificationListenerActive = AetherNotificationListener.isConnected,
            ),
        )
    }

    LaunchedEffect(visible, refreshTick) {
        if (visible) {
            metrics = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                readDiagnostics(context)
            }
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            delay(40L)
            runCatching { firstFocus.requestFocus() }
            while (true) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ViddaTelemetryHub.updateCpuTemp()
                }
                delay(2_000L)
            }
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
                shape = RoundedCornerShape(30.dp),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.68f,
                frostAlpha = 0.16f,
                shadowElevation = 28.dp,
                modifier = Modifier.width(580.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = if (isViddaDevice) "Диагностика и система Vidda" else "Диагностика · $platformName",
                        color = TvOsColors.TextPrimary,
                        style = TvOsTypography.HeroTitle.copy(fontSize = 19.sp),
                    )

                    // Hardware & Cache metrics grid
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DiagMetricCard(
                            label = "ОЗУ (свободно)",
                            value = metrics.ramText,
                            modifier = Modifier.weight(1f),
                        )
                        DiagMetricCard(
                            label = "Память (свободно)",
                            value = metrics.storageText,
                            modifier = Modifier.weight(1f),
                        )
                        DiagMetricCard(
                            label = if (isViddaDevice) "CPU / Лазер" else "Температура CPU",
                            value = buildString {
                                append(telemetry.cpuTempC?.let { "${it}°" } ?: "—")
                                if (isViddaDevice) {
                                    telemetry.laserTempC?.let { append(" / ${it}°") }
                                    telemetry.fanLevel?.let { append(" · F$it") }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DiagMetricCard(
                            label = "Кэш Aerial 4K",
                            value = metrics.aerialCacheMb,
                            modifier = Modifier.weight(1f),
                        )
                        DiagMetricCard(
                            label = "Кэш обложек",
                            value = metrics.imageCacheMb,
                            modifier = Modifier.weight(1f),
                        )
                        if (isViddaDevice) {
                            DiagMetricCard(
                                label = "CEC громкость",
                                value = when {
                                    telemetry.cecMuted -> "MUTE"
                                    telemetry.cecVolume != null -> "${telemetry.cecVolume}%"
                                    telemetry.streamConnected -> "Слушает"
                                    else -> "Выкл"
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // Service statuses
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        if (isViddaDevice) {
                            DiagStatusLine("Локальный ADB (TV-каналы)", "${adbStatus.label} · $mediaItemsCount шт.", adbStatus == AdbStatus.CONNECTED)
                            DiagStatusLine("Пульт Vidda (Accessibility)", if (accessibilityActive) "Активно ✓" else "Выкл", accessibilityActive)
                        } else {
                            DiagStatusLine("Платформа", "$platformName (режим без модулей Vidda)", true)
                            if (platformName == "JMGO") {
                                DiagStatusLine(
                                    "Основной лаунчер JMGO",
                                    if (accessibilityActive) "Aether TV ✓" else "Штатный JMGO",
                                    accessibilityActive,
                                )
                            }
                        }
                        DiagStatusLine(
                            "Медиа-сессии (Now Playing / TizenTube)",
                            if (metrics.notificationListenerActive) "Активно ✓" else "Ожидание",
                            metrics.notificationListenerActive,
                        )
                        if (isViddaDevice) {
                            DiagStatusLine(
                                "Поток CEC / Лазер (logcat C2)",
                                if (telemetry.streamConnected) "Активно ✓" else "Остановлен (0% CPU)",
                                telemetry.streamConnected,
                            )
                        }
                    }

                    if (isViddaDevice) {
                        // Actions row 0: Vidda C2 Ultra OSD toggles
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            DiagActionButton(
                                label = "CEC OSD: ${if (cecVolumeOsdEnabled) "Вкл ✓" else "Выкл"}",
                                onClick = onToggleCecVolumeOsd,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(firstFocus),
                            )
                            DiagActionButton(
                                label = "Термо-HUD: ${if (thermalHudEnabled) "Вкл ✓" else "Выкл"}",
                                onClick = onToggleThermalHud,
                                modifier = Modifier.weight(1f),
                            )
                            DiagActionButton(
                                label = "Угол: ${thermalHudPosition.title.substringBefore(' ')}",
                                onClick = onCycleThermalHudPosition,
                                modifier = Modifier.weight(0.95f),
                            )
                        }

                        // Actions row 1: Screen off + Display + Sound
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            DiagActionButton(
                                label = "Экран выкл (звук)",
                                onClick = {
                                    onDismiss()
                                    onTurnScreenOff()
                                },
                                modifier = Modifier.weight(1.2f),
                            )
                            DiagActionButton(
                                label = "Изображение",
                                onClick = {
                                    onDismiss()
                                    onOpenDisplaySettings()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            DiagActionButton(
                                label = "Аудио Vidda",
                                onClick = {
                                    onDismiss()
                                    onOpenSoundSettings()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // Actions row 2: Clear Cache + Restore HDMI / Projector Settings
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DiagActionButton(
                            label = "Очистить кэш видео и фото",
                            onClick = {
                                onClearCaches()
                                refreshTick++
                            },
                            modifier = Modifier
                                .weight(1.3f)
                                .then(if (!isViddaDevice) Modifier.focusRequester(firstFocus) else Modifier),
                        )
                        if (isViddaDevice && hiddenInputsCount > 0) {
                            DiagActionButton(
                                label = "Вернуть HDMI ($hiddenInputsCount)",
                                onClick = {
                                    onRestoreHiddenInputs()
                                    refreshTick++
                                },
                                modifier = Modifier.weight(1f),
                            )
                        } else if (!isViddaDevice) {
                            DiagActionButton(
                                label = "Настройки $platformName",
                                onClick = {
                                    onDismiss()
                                    onOpenProjectorSettings()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (isViddaDevice) {
                        // Actions row 3: Sleep + Reboot (via local ADB)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            DiagActionButton(
                                label = "Усыпить проектор",
                                onClick = {
                                    onDismiss()
                                    onSleepProjector()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            DiagActionButton(
                                label = "Перезагрузить проектор",
                                danger = true,
                                onClick = {
                                    onDismiss()
                                    onRebootProjector()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else if (!metrics.notificationListenerActive) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            DiagActionButton(
                                label = "Доступ к медиа-сессиям (Now Playing)",
                                onClick = {
                                    onDismiss()
                                    onOpenNotificationSettings()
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

@Composable
private fun DiagMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            color = TvOsColors.TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DiagStatusLine(
    label: String,
    value: String,
    ok: Boolean,
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text = label, color = TvOsColors.TextSecondary, fontSize = 11.sp)
        Text(
            text = value,
            color = if (ok) TvOsColors.ActiveGreen else Color(0xFFFFD60A),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DiagActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color(0xF5F5F8FD)
            danger -> Color(0x38FF453A)
            else -> Color(0x22FFFFFF)
        },
        animationSpec = tween(140),
        label = "diagBtnBg",
    )
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = if (focused) 0.9f else 0.18f), RoundedCornerShape(14.dp))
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
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun readDiagnostics(context: Context): DiagMetrics {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    val ramText = if (am != null) {
        am.getMemoryInfo(memInfo)
        val availGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        String.format(Locale.US, "%.1f / %.1f ГБ", availGb, totalGb)
    } else {
        "—"
    }

    val storageText = runCatching {
        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)
        String.format(Locale.US, "%.1f / %.0f ГБ", freeGb, totalGb)
    }.getOrDefault("—")

    val aerialBytes = AerialVideoCache.cacheSizeBytes(context)
    val aerialMb = String.format(Locale.US, "%.1f МБ", aerialBytes / (1024.0 * 1024.0))

    val imageBytes = runCatching {
        val dirs = listOf(
            File(context.cacheDir, "coil_posters"),
            File(context.cacheDir, "image_cache"),
            File(context.filesDir, "wallpapers"),
            File(context.filesDir, "tt_thumbs"),
        )
        dirs.filter { it.exists() }.sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
    }.getOrDefault(0L)
    val imageMb = String.format(Locale.US, "%.1f МБ", imageBytes / (1024.0 * 1024.0))

    return DiagMetrics(
        ramText = ramText,
        storageText = storageText,
        aerialCacheMb = aerialMb,
        imageCacheMb = imageMb,
        notificationListenerActive = AetherNotificationListener.isConnected,
    )
}
