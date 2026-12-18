package dev.xdark.aethertv.ui.components

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import dev.xdark.aethertv.model.AdbStatus
import dev.xdark.aethertv.platform.ProjectorPlatform
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.voice.VoiceApkInstallState
import dev.xdark.aethertv.voice.VoiceServiceStatus
import dev.xdark.aethertv.voice.VoskModelState
import kotlinx.coroutines.delay

private enum class SetupStep(
    val icon: ImageVector,
    val title: String,
    val headline: String,
    val description: String,
) {
    WELCOME(
        icon = Icons.Rounded.AutoAwesome,
        title = "Добро пожаловать",
        headline = "Быстрая настройка Aether TV",
        description = "За 4 шага мы подключим локальный ADB, перехват пульта Vidda (кнопки Home, микрофон и CEC громкость), системную клавиатуру и голосовой поиск Siri — чтобы всё работало надёжно и переживало любые перезагрузки.",
    ),
    ADB(
        icon = Icons.Rounded.Usb,
        title = "Локальный ADB",
        headline = "Подключение локального ADB",
        description = "Даёт доступ к лентам «Продолжить просмотр» (LAMPA, Кинопоиск, TizenTube), датчикам CPU/лазера и автоматически выдаёт разрешения для самолечения пульта без компьютера.",
    ),
    REMOTE(
        icon = Icons.Rounded.SettingsRemote,
        title = "Пульт Vidda",
        headline = "Перехват пульта и CEC OSD",
        description = "Включает изолированный сервис пульта (:remote): кнопка Home ведёт в Aether TV, двойное нажатие открывает недавние приложения, удержание — Пункт управления, а громкость саундбара показывается точно. ViddaCecFix сохраняется нетронутым.",
    ),
    KEYBOARD(
        icon = Icons.Rounded.Keyboard,
        title = "Клавиатура RU/EN",
        headline = "Системная клавиатура Aether",
        description = "Удобная клавиатура в стиле Apple tvOS с русской/английской раскладкой и встроенной кнопкой диктовки — работает во всех приложениях проектора.",
    ),
    VOICE(
        icon = Icons.Rounded.Mic,
        title = "Голосовой поиск",
        headline = "Голос Siri: онлайн и офлайн",
        description = "Для проекторов без Google-сервисов установите Vidda Voice Service в 1 клик. Также можно скачать офлайн-модель Vosk (~46 МБ) для распознавания без интернета. Приоритет для «Рутуб» автоматически отдан Futuba.",
    ),
}

/**
 * Best-practice Apple tvOS 27 Liquid Glass First-Launch Setup Guide:
 * - Zero walls of text, 100% D-pad navigable, live-verified hardware & service checks
 * - Hands-free 1-click actions for ADB, Accessibility (+ WRITE_SECURE_SETTINGS self-heal),
 *   Aether Keyboard IME, Vidda Voice Service APK, and Vosk Offline Model
 * - Skippable at any time and re-openable from Settings → «Мастер настройки Vidda»
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SetupWizardOverlay(
    visible: Boolean,
    platform: ProjectorPlatform = ProjectorPlatform.VIDDA,
    adbStatus: AdbStatus,
    accessibilityActive: Boolean,
    isAetherSystemImeActive: Boolean,
    voiceServiceStatus: VoiceServiceStatus,
    voiceApkInstallState: VoiceApkInstallState,
    voskModelState: VoskModelState,
    detectedClientsSummary: String,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onConnectAdb: () -> Unit,
    onEnableViddaRemote: () -> Unit,
    onEnableAetherKeyboard: () -> Unit,
    onInstallVoiceServiceApk: () -> Unit,
    onDownloadVoskModel: () -> Unit,
    onRequestMicPermission: () -> Unit = {},
    onFinishWizard: () -> Unit,
) {
    val context = LocalContext.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(170)),
        exit = fadeOut(tween(120)),
    ) {
        val isVidda = platform == ProjectorPlatform.VIDDA
        val isJmgo = platform == ProjectorPlatform.JMGO
        val supportsGoogleVoice = isVidda || isJmgo
        val visibleSteps = remember(isVidda, isJmgo) {
            when {
                isVidda -> SetupStep.entries
                isJmgo -> listOf(SetupStep.WELCOME, SetupStep.REMOTE, SetupStep.KEYBOARD, SetupStep.VOICE)
                else -> listOf(SetupStep.WELCOME, SetupStep.KEYBOARD, SetupStep.VOICE)
            }
        }
        var stepIndex by remember(isVidda) { mutableIntStateOf(0) }
        val step = visibleSteps[stepIndex.coerceIn(0, visibleSteps.lastIndex)]
        val primaryBtnFocus = remember { FocusRequester() }
        val voiceApkBtnFocus = remember { FocusRequester() }
        val secondaryBtnFocus = remember { FocusRequester() }
        val nextBtnFocus = remember { FocusRequester() }
        val hasAppMicPerm = remember(visible, stepIndex, voiceServiceStatus) {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        }

        LaunchedEffect(visible, stepIndex) {
            if (visible) {
                delay(55L)
                runCatching { primaryBtnFocus.requestFocus() }
                delay(140L)
                runCatching { primaryBtnFocus.requestFocus() }
            }
        }

        fun isStepDone(s: SetupStep): Boolean = when (s) {
            SetupStep.WELCOME -> stepIndex > 0
            SetupStep.ADB -> adbStatus == AdbStatus.CONNECTED
            SetupStep.REMOTE -> accessibilityActive
            SetupStep.KEYBOARD -> isAetherSystemImeActive
            SetupStep.VOICE -> if (supportsGoogleVoice) {
                (voiceServiceStatus.installed && voiceServiceStatus.hasRecordAudio) ||
                    (hasAppMicPerm && voskModelState is VoskModelState.Ready)
            } else {
                hasAppMicPerm && voskModelState is VoskModelState.Ready
            }
        }

        fun stepTitle(s: SetupStep): String = when {
            isJmgo && s == SetupStep.REMOTE -> "Основной лаунчер"
            else -> s.title
        }

        fun stepHeadline(s: SetupStep): String = when {
            isJmgo && s == SetupStep.REMOTE -> "Aether TV по умолчанию на JMGO"
            else -> s.headline
        }

        fun stepDescription(s: SetupStep): String = when {
            isJmgo && s == SetupStep.WELCOME ->
                "Обнаружен проектор JMGO. Ненужные модули Vidda (локальный ADB 5555, пульт Hisense и CEC-монитор) отключены автоматически, а HDMI 1/2 и перехват кнопки Home работают нативно."
            isJmgo && s == SetupStep.REMOTE ->
                "Назначает Aether TV лаунчером по умолчанию через штатный механизм JMGO (без ADB и без удаления стоковой оболочки). Кнопки Home и Микрофон сразу заработают в Aether TV; отключить можно в 1 клик в настройках."
            isJmgo && s == SetupStep.VOICE ->
                "Онлайн-распознавание через Google Voice (Katniss) + опциональный офлайн Vosk (~46 МБ). Короткое нажатие микрофона — команды, удержание — поиск внутри текущего приложения."
            !isVidda && s == SetupStep.WELCOME ->
                "Обнаружен проектор ${platform.displayName}. Модули Vidda (локальный ADB 5555, пульт Hisense и CEC-монитор) отключены автоматически. Настроим клавиатуру и офлайн голосовой поиск за 2 шага."
            !isVidda && s == SetupStep.KEYBOARD ->
                "Удобная клавиатура в стиле Apple tvOS с русской и английской раскладкой. Выберите её в системном списке клавиатур или пользуйтесь LeanKey."
            !isVidda && s == SetupStep.VOICE ->
                "Выдайте доступ к микрофону и при желании скачайте офлайн-модель Vosk (~46 МБ) для распознавания речи без Google-сервисов. Приоритет для «Рутуб» автоматически отдан Futuba."
            else -> s.description
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.86f))
                .focusProperties {
                    onExit = {
                        if (visible) cancelFocusChange()
                    }
                }
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_DOWN &&
                        (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                    ) {
                        if (stepIndex > 0) {
                            stepIndex--
                        } else {
                            onFinishWizard()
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
                darkTintAlpha = 0.72f,
                frostAlpha = 0.16f,
                borderWidth = 1.2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(horizontal = 52.dp, vertical = 34.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 30.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // Top header + progress pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Мастер настройки Aether TV",
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Шаг ${stepIndex + 1} из ${visibleSteps.size} · ${platform.displayName}",
                                color = TvOsColors.TextSecondary,
                                fontSize = 12.5.sp,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            visibleSteps.forEachIndexed { i, _ ->
                                Box(
                                    modifier = Modifier
                                        .height(6.dp)
                                        .width(if (i == stepIndex) 26.dp else 8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                i == stepIndex -> TvOsColors.AccentBlue
                                                i < stepIndex -> TvOsColors.ActiveGreen
                                                else -> Color.White.copy(alpha = 0.22f)
                                            },
                                        ),
                                )
                            }
                        }
                    }

                    // Body: Left Checklist + Right Interactive Step Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        // Left live checklist
                        Column(
                            modifier = Modifier
                                .weight(0.38f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            visibleSteps.forEachIndexed { idx, s ->
                                val done = isStepDone(s)
                                val current = idx == stepIndex
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            when {
                                                current -> Color.White.copy(alpha = 0.17f)
                                                else -> Color.White.copy(alpha = 0.06f)
                                            },
                                        )
                                        .border(
                                            width = if (current) 1.2.dp else 0.8.dp,
                                            color = when {
                                                current -> TvOsColors.AccentBlue.copy(alpha = 0.85f)
                                                done -> TvOsColors.ActiveGreen.copy(alpha = 0.45f)
                                                else -> Color.White.copy(alpha = 0.10f)
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .padding(horizontal = 13.dp, vertical = 11.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (done) TvOsColors.ActiveGreen else Color.White.copy(alpha = 0.12f),
                                            ),
                                    ) {
                                        Icon(
                                            imageVector = if (done) Icons.Rounded.Check else s.icon,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stepTitle(s),
                                            color = if (current) Color.White else Color.White.copy(alpha = 0.86f),
                                            fontSize = 13.sp,
                                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = when {
                                                s == SetupStep.WELCOME -> "Обзор возможностей"
                                                done -> "Настроено ✓"
                                                current -> "Текущий шаг"
                                                else -> "Ожидает"
                                            },
                                            color = if (done) TvOsColors.ActiveGreen else TvOsColors.TextSecondary,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                        }

                        // Vertical divider
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(Color.White.copy(alpha = 0.14f)),
                        )

                        // Right interactive step pane
                        Column(
                            modifier = Modifier
                                .weight(0.62f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(TvOsColors.AccentBlue.copy(alpha = 0.24f))
                                            .border(1.dp, TvOsColors.AccentBlue.copy(alpha = 0.6f), CircleShape),
                                    ) {
                                        Icon(
                                            imageVector = step.icon,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                    Text(
                                        text = stepHeadline(step),
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }

                                Text(
                                    text = stepDescription(step),
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                )

                                // Live contextual status card
                                val (statusTitle, statusOk) = when (step) {
                                    SetupStep.WELCOME ->
                                        "Обнаружены клиенты: $detectedClientsSummary" to true
                                    SetupStep.ADB -> when (adbStatus) {
                                        AdbStatus.CONNECTED -> "Локальный ADB подключён и авторизован ✓" to true
                                        AdbStatus.NEEDS_AUTH -> "Подтвердите запрос «Разрешить отладку по USB» на экране" to false
                                        else -> "Включите «Отладку по USB / Сети» в Настройках проектора" to false
                                    }
                                    SetupStep.REMOTE -> if (isJmgo) {
                                        if (accessibilityActive) {
                                            "Aether TV назначен основным лаунчером JMGO ✓" to true
                                        } else {
                                            "Сейчас используется штатный лаунчер JMGO — можно переключить в 1 клик" to false
                                        }
                                    } else if (accessibilityActive) {
                                        "Сервис пульта Vidda активен и защищён автолечением ✓" to true
                                    } else {
                                        "Сервис пульта пока выключен — нажмите кнопку ниже" to false
                                    }
                                    SetupStep.KEYBOARD -> if (isAetherSystemImeActive) {
                                        "Aether Keyboard выбрана системной клавиатурой по умолчанию ✓" to true
                                    } else {
                                        "Сейчас активна другая клавиатура — можно переключить в 1 клик" to false
                                    }
                                    SetupStep.VOICE -> {
                                        val vosk = when (voskModelState) {
                                            is VoskModelState.Ready -> "Vosk Офлайн ✓"
                                            is VoskModelState.Downloading -> "Vosk ${voskModelState.percent}%"
                                            VoskModelState.Extracting -> "Распаковка Vosk…"
                                            else -> "Vosk не скачан"
                                        }
                                        if (supportsGoogleVoice) {
                                            val gvs = when (voiceApkInstallState) {
                                                is VoiceApkInstallState.Downloading -> "APK ${voiceApkInstallState.percent}%"
                                                VoiceApkInstallState.Verifying -> "Проверка SHA-256…"
                                                VoiceApkInstallState.Installing -> "Установка APK…"
                                                else -> if (voiceServiceStatus.installed && voiceServiceStatus.hasRecordAudio) {
                                                    "Google Voice ✓"
                                                } else {
                                                    "Google Voice нет"
                                                }
                                            }
                                            "$gvs  ·  $vosk  ·  $detectedClientsSummary" to isStepDone(SetupStep.VOICE)
                                        } else {
                                            val mic = if (hasAppMicPerm) "Микрофон ✓" else "Нет доступа к микрофону"
                                            "$mic  ·  $vosk  ·  $detectedClientsSummary" to isStepDone(SetupStep.VOICE)
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (statusOk) Color(0x2830D158) else Color(0x24FFD60A),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (statusOk) Color(0x6630D158) else Color(0x55FFD60A),
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = statusTitle,
                                        color = if (statusOk) Color(0xFF9DF8B6) else Color(0xFFFFE58F),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }

                            // Action buttons row
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                when (step) {
                                    SetupStep.WELCOME -> {
                                        WizardButton(
                                            label = "Начать настройку →",
                                            accent = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(primaryBtnFocus)
                                                .focusProperties { down = nextBtnFocus },
                                            onClick = { stepIndex = 1 },
                                        )
                                    }
                                    SetupStep.ADB -> {
                                        WizardButton(
                                            label = if (adbStatus == AdbStatus.CONNECTED) {
                                                "ADB уже подключён ✓ (переподключить)"
                                            } else {
                                                "Подключить локальный ADB"
                                            },
                                            accent = adbStatus != AdbStatus.CONNECTED,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(primaryBtnFocus)
                                                .focusProperties { down = nextBtnFocus },
                                            onClick = onConnectAdb,
                                        )
                                    }
                                    SetupStep.REMOTE -> {
                                        WizardButton(
                                            label = when {
                                                isJmgo && accessibilityActive -> "Aether TV уже основной лаунчер ✓"
                                                isJmgo -> "Сделать Aether TV основным лаунчером"
                                                accessibilityActive -> "Пульт Vidda уже активен ✓"
                                                else -> "Включить пульт Vidda и CEC OSD"
                                            },
                                            accent = !accessibilityActive,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(primaryBtnFocus)
                                                .focusProperties { down = nextBtnFocus },
                                            onClick = onEnableViddaRemote,
                                        )
                                    }
                                    SetupStep.KEYBOARD -> {
                                        WizardButton(
                                            label = when {
                                                isAetherSystemImeActive -> "Aether Keyboard уже активна ✓"
                                                isVidda -> "Включить клавиатуру Aether Keyboard"
                                                else -> "Выбрать системную клавиатуру…"
                                            },
                                            accent = !isAetherSystemImeActive,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(primaryBtnFocus)
                                                .focusProperties { down = nextBtnFocus },
                                            onClick = onEnableAetherKeyboard,
                                        )
                                    }
                                    SetupStep.VOICE -> {
                                        if (!hasAppMicPerm) {
                                            WizardButton(
                                                label = "Разрешить доступ к микрофону",
                                                accent = true,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .focusRequester(primaryBtnFocus)
                                                    .focusProperties { down = if (supportsGoogleVoice) voiceApkBtnFocus else secondaryBtnFocus },
                                                onClick = onRequestMicPermission,
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            if (supportsGoogleVoice) {
                                                val gvsReady = voiceServiceStatus.installed && voiceServiceStatus.hasRecordAudio
                                                WizardButton(
                                                    label = if (gvsReady) "Google Voice ✓" else "Установить Google Voice APK",
                                                    accent = hasAppMicPerm && !gvsReady,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .focusRequester(voiceApkBtnFocus)
                                                        .then(if (hasAppMicPerm) Modifier.focusRequester(primaryBtnFocus) else Modifier)
                                                        .focusProperties {
                                                            right = secondaryBtnFocus
                                                            down = nextBtnFocus
                                                        },
                                                    onClick = onInstallVoiceServiceApk,
                                                )
                                            }
                                            val voskReady = voskModelState is VoskModelState.Ready
                                            WizardButton(
                                                label = if (voskReady) "Vosk Офлайн ✓" else "Скачать Vosk (46 МБ)",
                                                accent = !supportsGoogleVoice && hasAppMicPerm && !voskReady,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .focusRequester(secondaryBtnFocus)
                                                    .then(if (!supportsGoogleVoice && hasAppMicPerm) Modifier.focusRequester(primaryBtnFocus) else Modifier)
                                                    .focusProperties {
                                                        if (supportsGoogleVoice) left = voiceApkBtnFocus
                                                        down = nextBtnFocus
                                                    },
                                                onClick = onDownloadVoskModel,
                                            )
                                        }
                                    }
                                }

                                // Footer navigation: Back / Skip + Next / Finish
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    WizardButton(
                                        label = if (stepIndex == 0) "Пропустить всё" else "← Назад",
                                        accent = false,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (stepIndex == 0) onFinishWizard() else stepIndex--
                                        },
                                    )
                                    val isLast = stepIndex == visibleSteps.lastIndex
                                    WizardButton(
                                        label = if (isLast) "Готово — открыть Aether TV ✓" else "Далее →",
                                        accent = isLast || isStepDone(step),
                                        modifier = Modifier
                                            .weight(1.4f)
                                            .focusRequester(nextBtnFocus),
                                        onClick = {
                                            if (isLast) onFinishWizard() else stepIndex++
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

@Composable
private fun WizardButton(
    label: String,
    accent: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        focused -> Color(0xF5F5F8FD)
        accent -> Color(0x4A30A0FF)
        else -> Color.White.copy(alpha = 0.11f)
    }
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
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
                    accent -> TvOsColors.AccentBlue.copy(alpha = 0.78f)
                    else -> Color.White.copy(alpha = 0.18f)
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
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
