package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import dev.xdark.aethertv.model.VoiceDefaultTarget
import dev.xdark.aethertv.model.VoiceEngineMode
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.voice.VoiceApkInstallState
import dev.xdark.aethertv.voice.VoiceClientOption
import dev.xdark.aethertv.voice.VoiceServiceStatus
import dev.xdark.aethertv.voice.VoskModelState
import kotlinx.coroutines.delay

private enum class VoiceSettingsSection(
    val icon: String,
    val title: String,
    val hint: String,
) {
    ENGINE("🎙", "Движок распознавания", "Выберите онлайн Google Voice, офлайн Vosk или автоматический режим"),
    GOOGLE_SERVICE("☁", "Google Voice Service", "Онлайн-распознавание речи Google (Katniss / Vidda Voice Service)"),
    VOSK_OFFLINE("📦", "Офлайн-модель Vosk (RU)", "Локальное распознавание речи без интернета (~46 МБ)"),
    YOUTUBE_CLIENT("▶", "Клиент YouTube", "Какое приложение считать YouTube при команде «Найди на Ютубе…»"),
    RUTUBE_CLIENT("📺", "Клиент Rutube / Futuba", "Приоритет Futuba или Rutube при команде «Найди на Рутубе…»"),
    CINEMA_AND_DEFAULT("🎬", "Кинотеатр и поиск по умолч.", "Клиент кинотеатра (LAMPA / Кинопоиск) и цель для обычных фраз"),
}

/**
 * Modern Apple tvOS 27 two-pane Voice Search Settings overlay:
 * - Left pane: 6 clear categories with live status badges
 * - Right pane: direct controls, 1-click APK & Vosk model downloads, and preferred fork pickers
 */
@Composable
fun VoiceSettingsOverlay(
    visible: Boolean,
    isViddaDevice: Boolean = true,
    engineMode: VoiceEngineMode,
    defaultTarget: VoiceDefaultTarget,
    voiceServiceStatus: VoiceServiceStatus,
    voiceApkInstallState: VoiceApkInstallState,
    voskModelState: VoskModelState,
    youtubeClients: List<VoiceClientOption>,
    preferredYoutubePackage: String,
    rutubeClients: List<VoiceClientOption>,
    preferredRutubePackage: String,
    cinemaClients: List<VoiceClientOption>,
    preferredCinemaPackage: String,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onSetEngineMode: (VoiceEngineMode) -> Unit,
    onTestVoiceSearch: () -> Unit,
    onInstallVoiceServiceApk: () -> Unit,
    onGrantVoiceServiceAudio: () -> Unit,
    onDownloadVoskModel: () -> Unit,
    onDeleteVoskModel: () -> Unit,
    onSetPreferredYoutube: (String) -> Unit,
    onSetPreferredRutube: (String) -> Unit,
    onSetPreferredCinema: (String) -> Unit,
    onSetDefaultTarget: (VoiceDefaultTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(110)),
    ) {
        val visibleSections = remember { VoiceSettingsSection.entries }
        var selectedSection by remember { mutableStateOf(VoiceSettingsSection.ENGINE) }
        val sectionRequesters = remember { VoiceSettingsSection.entries.associateWith { FocusRequester() } }
        val rightFirstFocus = remember { FocusRequester() }

        LaunchedEffect(Unit) {
            delay(40L)
            runCatching { sectionRequesters[VoiceSettingsSection.ENGINE]?.requestFocus() }
        }

        fun summaryFor(section: VoiceSettingsSection): Pair<String, Boolean> = when (section) {
            VoiceSettingsSection.ENGINE -> engineMode.title to true
            VoiceSettingsSection.GOOGLE_SERVICE -> when (voiceApkInstallState) {
                is VoiceApkInstallState.Downloading -> "Загрузка APK ${voiceApkInstallState.percent}%…" to true
                VoiceApkInstallState.Verifying -> "Проверка SHA-256…" to true
                VoiceApkInstallState.Installing -> "Установка APK…" to true
                else -> when {
                    voiceServiceStatus.installed && voiceServiceStatus.hasRecordAudio -> "Установлен ✓" to true
                    voiceServiceStatus.installed -> "Нужен доступ к микрофону" to false
                    else -> "Не установлен · Скачать APK" to false
                }
            }
            VoiceSettingsSection.VOSK_OFFLINE -> when (voskModelState) {
                is VoskModelState.Ready -> "Установлена (${voskModelState.sizeMb} МБ) ✓" to true
                is VoskModelState.Downloading -> "Загрузка ${voskModelState.percent}%…" to true
                VoskModelState.Extracting -> "Распаковка модели…" to true
                is VoskModelState.Error -> "Ошибка: ${voskModelState.message}" to false
                VoskModelState.NotInstalled -> "Не скачана · ~46 МБ" to false
            }
            VoiceSettingsSection.YOUTUBE_CLIENT -> {
                val chosen = youtubeClients.firstOrNull { it.packageName == preferredYoutubePackage }
                val auto = youtubeClients.firstOrNull()
                when {
                    chosen != null -> chosen.label to true
                    auto != null -> "Авто (${auto.label})" to true
                    else -> "Клиенты не найдены" to false
                }
            }
            VoiceSettingsSection.RUTUBE_CLIENT -> {
                val chosen = rutubeClients.firstOrNull { it.packageName == preferredRutubePackage }
                val auto = rutubeClients.firstOrNull()
                when {
                    chosen != null -> chosen.label to true
                    auto != null -> "Авто (${auto.label})" to true
                    else -> "Клиенты не найдены" to false
                }
            }
            VoiceSettingsSection.CINEMA_AND_DEFAULT -> defaultTarget.title to true
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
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
                                text = "Голосовой поиск Aether",
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Онлайн Google Voice + Офлайн Vosk · выбор клиентов YouTube, Futuba/Rutube и кинотеатра",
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
                                text = "Назад — готово",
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
                        // LEFT PANE: Sections
                        LazyColumn(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(visibleSections) { idx, section ->
                                val (summary, isGood) = summaryFor(section)
                                VoiceSectionCard(
                                    icon = section.icon,
                                    title = section.title,
                                    summary = summary,
                                    isSelected = selectedSection == section,
                                    isPositive = isGood,
                                    modifier = Modifier
                                        .focusRequester(sectionRequesters.getValue(section))
                                        .focusProperties {
                                            left = FocusRequester.Cancel
                                            if (idx == 0) up = FocusRequester.Cancel
                                            if (idx == visibleSections.lastIndex) down = FocusRequester.Cancel
                                            right = rightFirstFocus
                                        },
                                    onFocused = { selectedSection = section },
                                    onClick = {
                                        selectedSection = section
                                        runCatching { rightFirstFocus.requestFocus() }
                                    },
                                )
                            }
                        }

                        // Divider
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(Color.White.copy(alpha = 0.14f)),
                        )

                        // RIGHT PANE: Contextual controls
                        val returnLeft = sectionRequesters.getValue(selectedSection)
                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(text = selectedSection.icon, fontSize = 18.sp)
                                Column {
                                    Text(
                                        text = selectedSection.title,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = selectedSection.hint,
                                        color = TvOsColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when (selectedSection) {
                                    VoiceSettingsSection.ENGINE -> {
                                        itemsIndexed(VoiceEngineMode.entries) { i, mode ->
                                            VoiceOptionRow(
                                                icon = when (mode) {
                                                    VoiceEngineMode.AUTO -> "✨"
                                                    VoiceEngineMode.ONLINE -> "☁"
                                                    VoiceEngineMode.OFFLINE -> "⚡"
                                                },
                                                title = mode.title,
                                                subtitle = mode.subtitle,
                                                selected = engineMode == mode,
                                                isActionPill = false,
                                                modifier = Modifier
                                                    .then(if (i == 0) Modifier.focusRequester(rightFirstFocus) else Modifier)
                                                    .focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        if (i == 0) up = FocusRequester.Cancel
                                                    },
                                                onClick = { onSetEngineMode(mode) },
                                            )
                                        }
                                        item(key = "test_voice") {
                                            VoiceOptionRow(
                                                icon = "🎤",
                                                title = "Проверить голосовой поиск прямо сейчас",
                                                subtitle = "Скажите, например: «Найди на рутубе дрон» или «Открой лампу»",
                                                selected = false,
                                                isActionPill = true,
                                                modifier = Modifier.focusProperties {
                                                    left = returnLeft
                                                    right = FocusRequester.Cancel
                                                    down = FocusRequester.Cancel
                                                },
                                                onClick = onTestVoiceSearch,
                                            )
                                        }
                                    }

                                    VoiceSettingsSection.GOOGLE_SERVICE -> {
                                        item(key = "gvs_status") {
                                            val statusText = when {
                                                voiceServiceStatus.installed && voiceServiceStatus.hasRecordAudio ->
                                                    "Версия ${voiceServiceStatus.versionName ?: "установлена"} · доступ к микрофону выдан ✓"
                                                voiceServiceStatus.installed ->
                                                    "Пакет установлен, но нет разрешения RECORD_AUDIO"
                                                else ->
                                                    "Необходим для онлайн-распознавания на проекторах без Google Services"
                                            }
                                            VoiceOptionRow(
                                                icon = if (voiceServiceStatus.installed) "✅" else "⬇",
                                                title = when (voiceApkInstallState) {
                                                    is VoiceApkInstallState.Downloading ->
                                                        "Загрузка Google-Voice-Service.apk (${voiceApkInstallState.percent}%)…"
                                                    VoiceApkInstallState.Verifying -> "Проверка подписи SHA-256…"
                                                    VoiceApkInstallState.Installing -> if (isViddaDevice) {
                                                        "Установка сервиса через ADB…"
                                                    } else {
                                                        "Открытие установщика APK…"
                                                    }
                                                    is VoiceApkInstallState.Done -> voiceApkInstallState.message
                                                    is VoiceApkInstallState.Error -> "Ошибка: ${voiceApkInstallState.message}"
                                                    VoiceApkInstallState.Idle -> if (!isViddaDevice) {
                                                        if (voiceServiceStatus.installed) {
                                                            "Google Voice (Katniss) установлен ✓"
                                                        } else {
                                                            "Установите com.google.android.katniss (2.2.0.FTV.DK)"
                                                        }
                                                    } else if (voiceServiceStatus.installed) {
                                                        "Переустановить / обновить Google Voice Service"
                                                    } else {
                                                        "Скачать и установить Google Voice Service APK"
                                                    }
                                                },
                                                subtitle = statusText,
                                                selected = voiceServiceStatus.installed && voiceServiceStatus.hasRecordAudio,
                                                isActionPill = true,
                                                modifier = Modifier
                                                    .focusRequester(rightFirstFocus)
                                                    .focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        up = FocusRequester.Cancel
                                                    },
                                                onClick = onInstallVoiceServiceApk,
                                            )
                                        }
                                        if (voiceServiceStatus.installed && !voiceServiceStatus.hasRecordAudio) {
                                            item(key = "gvs_grant") {
                                                VoiceOptionRow(
                                                    icon = "🔓",
                                                    title = if (isViddaDevice) {
                                                        "Выдать разрешение микрофона (ADB)"
                                                    } else {
                                                        "Выдать разрешение микрофона в настройках"
                                                    },
                                                    subtitle = if (isViddaDevice) {
                                                        "Автоматически выполнит pm grant RECORD_AUDIO для org.vidda.googlevoicesearch"
                                                    } else {
                                                        "Откроет карточку Google Voice (Katniss) — разрешите доступ к микрофону"
                                                    },
                                                    selected = false,
                                                    isActionPill = true,
                                                    modifier = Modifier.focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        down = FocusRequester.Cancel
                                                    },
                                                    onClick = onGrantVoiceServiceAudio,
                                                )
                                            }
                                        }
                                    }

                                    VoiceSettingsSection.VOSK_OFFLINE -> {
                                        item(key = "vosk_download") {
                                            val isReady = voskModelState is VoskModelState.Ready
                                            val title = when (voskModelState) {
                                                is VoskModelState.Downloading ->
                                                    "Загрузка модели: ${voskModelState.percent}% (${"%.1f".format(voskModelState.mbDone)} / ${"%.1f".format(voskModelState.mbTotal)} МБ)"
                                                VoskModelState.Extracting -> "Распаковка модели Vosk…"
                                                is VoskModelState.Ready -> "Модель vosk-model-small-ru-0.22 готова (${voskModelState.sizeMb} МБ)"
                                                is VoskModelState.Error -> "Повторить загрузку (${voskModelState.message})"
                                                VoskModelState.NotInstalled -> "Скачать русскую офлайн-модель Vosk (~46 МБ)"
                                            }
                                            VoiceOptionRow(
                                                icon = if (isReady) "✅" else "⬇",
                                                title = title,
                                                subtitle = "Работает полностью без интернета с микрофона пульта (выгружается из ОЗУ через 3 мин)",
                                                selected = isReady,
                                                isActionPill = !isReady,
                                                modifier = Modifier
                                                    .focusRequester(rightFirstFocus)
                                                    .focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        up = FocusRequester.Cancel
                                                        if (!isReady) down = FocusRequester.Cancel
                                                    },
                                                onClick = { if (!isReady) onDownloadVoskModel() },
                                            )
                                        }
                                        if (voskModelState is VoskModelState.Ready) {
                                            item(key = "vosk_delete") {
                                                VoiceOptionRow(
                                                    icon = "🗑",
                                                    title = "Удалить офлайн-модель Vosk",
                                                    subtitle = "Освободит место во внутренней памяти проектора",
                                                    selected = false,
                                                    isActionPill = true,
                                                    modifier = Modifier.focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        down = FocusRequester.Cancel
                                                    },
                                                    onClick = onDeleteVoskModel,
                                                )
                                            }
                                        }
                                    }

                                    VoiceSettingsSection.YOUTUBE_CLIENT -> {
                                        item(key = "yt_auto") {
                                            val autoLabel = youtubeClients.firstOrNull()?.label ?: "не найден"
                                            VoiceOptionRow(
                                                icon = "✨",
                                                title = "Автовыбор ($autoLabel)",
                                                subtitle = "Приоритет: TizenTube → SmartTube → YouTube TV",
                                                selected = preferredYoutubePackage.isBlank(),
                                                isActionPill = false,
                                                modifier = Modifier
                                                    .focusRequester(rightFirstFocus)
                                                    .focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        up = FocusRequester.Cancel
                                                        if (youtubeClients.isEmpty()) down = FocusRequester.Cancel
                                                    },
                                                onClick = { onSetPreferredYoutube("") },
                                            )
                                        }
                                        itemsIndexed(youtubeClients, key = { _, c -> c.packageName }) { idx, client ->
                                            VoiceOptionRow(
                                                icon = "▶",
                                                title = client.label,
                                                subtitle = client.packageName,
                                                selected = preferredYoutubePackage == client.packageName,
                                                isActionPill = false,
                                                modifier = Modifier.focusProperties {
                                                    left = returnLeft
                                                    right = FocusRequester.Cancel
                                                    if (idx == youtubeClients.lastIndex) down = FocusRequester.Cancel
                                                },
                                                onClick = { onSetPreferredYoutube(client.packageName) },
                                            )
                                        }
                                    }

                                    VoiceSettingsSection.RUTUBE_CLIENT -> {
                                        item(key = "rt_auto") {
                                            val autoLabel = rutubeClients.firstOrNull()?.label ?: "не найден"
                                            VoiceOptionRow(
                                                icon = "✨",
                                                title = "Автовыбор ($autoLabel)",
                                                subtitle = "Приоритет: Futuba (если установлена) → Rutube TV",
                                                selected = preferredRutubePackage.isBlank(),
                                                isActionPill = false,
                                                modifier = Modifier
                                                    .focusRequester(rightFirstFocus)
                                                    .focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        up = FocusRequester.Cancel
                                                        if (rutubeClients.isEmpty()) down = FocusRequester.Cancel
                                                    },
                                                onClick = { onSetPreferredRutube("") },
                                            )
                                        }
                                        itemsIndexed(rutubeClients, key = { _, c -> c.packageName }) { idx, client ->
                                            VoiceOptionRow(
                                                icon = "📺",
                                                title = client.label,
                                                subtitle = client.packageName,
                                                selected = preferredRutubePackage == client.packageName,
                                                isActionPill = false,
                                                modifier = Modifier.focusProperties {
                                                    left = returnLeft
                                                    right = FocusRequester.Cancel
                                                    if (idx == rutubeClients.lastIndex) down = FocusRequester.Cancel
                                                },
                                                onClick = { onSetPreferredRutube(client.packageName) },
                                            )
                                        }
                                    }

                                    VoiceSettingsSection.CINEMA_AND_DEFAULT -> {
                                        item(key = "hdr_default") {
                                            Text(
                                                text = "Куда отправлять фразу, если приложение не названо (например «Интерстеллар»):",
                                                color = TvOsColors.TextSecondary,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                                            )
                                        }
                                        itemsIndexed(VoiceDefaultTarget.entries, key = { _, t -> t.id }) { idx, target ->
                                            VoiceOptionRow(
                                                icon = when (target) {
                                                    VoiceDefaultTarget.AUTO_CINEMA -> "🎬"
                                                    VoiceDefaultTarget.YOUTUBE -> "▶"
                                                    VoiceDefaultTarget.RUTUBE -> "📺"
                                                    VoiceDefaultTarget.QUICK_SEARCH -> "🔍"
                                                    VoiceDefaultTarget.GOOGLE_PANEL -> "🌐"
                                                },
                                                title = target.title,
                                                subtitle = target.subtitle,
                                                selected = defaultTarget == target,
                                                isActionPill = false,
                                                modifier = Modifier
                                                    .then(if (idx == 0) Modifier.focusRequester(rightFirstFocus) else Modifier)
                                                    .focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        if (idx == 0) up = FocusRequester.Cancel
                                                    },
                                                onClick = { onSetDefaultTarget(target) },
                                            )
                                        }
                                        if (cinemaClients.isNotEmpty()) {
                                            item(key = "hdr_cinema") {
                                                Text(
                                                    text = "Предпочитаемый кинотеатр (LAMPA / Кинопоиск и др.):",
                                                    color = TvOsColors.TextSecondary,
                                                    fontSize = 11.5.sp,
                                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                                )
                                            }
                                            item(key = "cinema_auto") {
                                                val autoLabel = cinemaClients.first().label
                                                VoiceOptionRow(
                                                    icon = "✨",
                                                    title = "Автовыбор ($autoLabel)",
                                                    subtitle = "Приоритет: LAMPA → Кинопоиск → VK Видео",
                                                    selected = preferredCinemaPackage.isBlank(),
                                                    isActionPill = false,
                                                    modifier = Modifier.focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                    },
                                                    onClick = { onSetPreferredCinema("") },
                                                )
                                            }
                                            itemsIndexed(cinemaClients, key = { _, c -> "cin_${c.packageName}" }) { idx, client ->
                                                VoiceOptionRow(
                                                    icon = "🎞",
                                                    title = client.label,
                                                    subtitle = client.packageName,
                                                    selected = preferredCinemaPackage == client.packageName,
                                                    isActionPill = false,
                                                    modifier = Modifier.focusProperties {
                                                        left = returnLeft
                                                        right = FocusRequester.Cancel
                                                        if (idx == cinemaClients.lastIndex) down = FocusRequester.Cancel
                                                    },
                                                    onClick = { onSetPreferredCinema(client.packageName) },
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
    }
}

@Composable
private fun VoiceSectionCard(
    icon: String,
    title: String,
    summary: String,
    isSelected: Boolean,
    isPositive: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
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
    val subFg = when {
        focused -> Color(0xAA0A0D14)
        isPositive -> Color(0xFF7CC8FF)
        else -> Color(0xFFFFB340)
    }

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
            Text(
                text = title,
                color = fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                color = subFg,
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
private fun VoiceOptionRow(
    icon: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    isActionPill: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        focused -> Color(0xF5F5F8FD)
        selected && !isActionPill -> Color(0x3630A0FF)
        isActionPill -> Color(0x28FFD60A)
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
                    selected && !isActionPill -> TvOsColors.AccentBlue.copy(alpha = 0.7f)
                    isActionPill -> Color(0x66FFD60A)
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isActionPill) {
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
