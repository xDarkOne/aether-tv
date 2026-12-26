package dev.xdark.aethertv.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.ContextCompat
import dev.xdark.aethertv.model.VoiceEngineMode
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.vidda.RemoteBridge

/**
 * Translucent Apple tvOS 27 Liquid Glass voice overlay with 1:1 animated [SiriOrbView].
 *
 * Executes target search intents AFTER [finish] so `FLAG_ACTIVITY_SINGLE_TOP` delivers
 * `onNewIntent` reliably to running apps (TizenTube Cobalt, LAMPA, VK Video, Kinopoisk, Futuba).
 */
class VoiceOverlayActivity : Activity(), RecognitionListener {

    private val handler = Handler(Looper.getMainLooper())
    private var mode: String = MODE_COMMAND
    private var foregroundPkg: String? = null
    private var hasFocusedEditable: Boolean = false

    private var onlineRecognizer: SpeechRecognizer? = null
    private var offlineEngine: OfflineSpeechEngine? = null
    private var currentEngineMode: VoiceEngineMode = VoiceEngineMode.AUTO
    private var usingOffline = false
    private var alreadyFellBackToOffline = false
    private var pttReleaseHandled = false
    private var awaitingPermission = false
    private var finished = false
    private var lastPartial = ""
    private var startedAtMs = 0L
    private var backInvokedCallback: OnBackInvokedCallback? = null

    private val postReleaseWatchdog = Runnable {
        if (finished || usingOffline) return@Runnable
        Log.w(TAG, "Online recognition timed out after PTT release (lastPartial='${lastPartial}')")
        if (lastPartial.isNotBlank()) {
            handleFinalRecognition(listOf(lastPartial))
        } else {
            showErrorAndClose("Речь не распознана — попробуйте ещё раз")
        }
    }

    private lateinit var siriOrb: SiriOrbView
    private lateinit var headerTitleText: TextView
    private lateinit var titleText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var engineBadge: TextView

    private val stopListeningReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == RemoteBridge.ACTION_VOICE_STOP_LISTENING) {
                onPttReleased()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildGlassUi())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = OnBackInvokedCallback { finishCleanly() }
            backInvokedCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        }

        ContextCompat.registerReceiver(
            this,
            stopListeningReceiver,
            IntentFilter(RemoteBridge.ACTION_VOICE_STOP_LISTENING),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handler.removeCallbacksAndMessages(null)
        teardownRecognizers()
        finished = false
        usingOffline = false
        alreadyFellBackToOffline = false
        pttReleaseHandled = false
        awaitingPermission = false
        lastPartial = ""
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(inIntent: Intent) {
        mode = inIntent.getStringExtra(EXTRA_MODE) ?: MODE_COMMAND
        foregroundPkg = inIntent.getStringExtra(EXTRA_FOREGROUND_PKG)
        hasFocusedEditable = inIntent.getBooleanExtra(EXTRA_HAS_EDITABLE, false)
        startedAtMs = SystemClock.elapsedRealtime()
        headerTitleText.text = headerForMode()
        subtitleText.text = hintForMode()

        // Direct test / automation shortcut: `--es phrase "найди на ютубе трейлер дюны"`
        val testPhrase = inIntent.getStringExtra(EXTRA_PHRASE)?.trim()
        if (!testPhrase.isNullOrBlank()) {
            engineBadge.text = "Тест команды"
            titleText.text = "«$testPhrase»"
            handleFinalRecognition(listOf(testPhrase))
            return
        }

        RemoteBridge.sendVoiceListeningState(this, true)
        startRecognition()
    }

    override fun onStop() {
        super.onStop()
        // Replacement for android:noHistory="true" that does NOT destroy Activity during RECORD_AUDIO permission dialog
        if (!awaitingPermission && !isFinishing) {
            finishCleanly()
        }
    }

    @SuppressLint("GestureBackNavigation")
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE -> {
                finishCleanly()
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                stopEarly()
                true
            }
            KEYCODE_JMGO_VOICE -> {
                // If user presses Mic again while overlay is already processing/stuck, restart cleanly
                if (event.repeatCount == 0 && pttReleaseHandled) {
                    handler.removeCallbacksAndMessages(null)
                    teardownRecognizers()
                    finished = false
                    usingOffline = false
                    alreadyFellBackToOffline = false
                    pttReleaseHandled = false
                    lastPartial = ""
                    startedAtMs = SystemClock.elapsedRealtime()
                    RemoteBridge.sendVoiceListeningState(this, true)
                    startRecognition()
                }
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (DevicePlatform.isJmgo(this) && keyCode == KEYCODE_JMGO_VOICE) {
            val elapsed = SystemClock.elapsedRealtime() - startedAtMs
            if (elapsed >= 450L) {
                onPttReleased()
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO) {
            awaitingPermission = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                startRecognition()
            } else {
                showErrorAndClose("Нет разрешения на микрофон")
            }
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback?.let { runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) } }
            backInvokedCallback = null
        }
        RemoteBridge.sendVoiceListeningState(this, false)
        runCatching { unregisterReceiver(stopListeningReceiver) }
        handler.removeCallbacksAndMessages(null)
        teardownRecognizers()
        super.onDestroy()
    }

    private fun startRecognition() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            awaitingPermission = true
            siriOrb.setState(SiriOrbView.OrbState.CONNECTING)
            titleText.text = "Нужен доступ к микрофону"
            subtitleText.text = "Подтвердите системный запрос разрешения"
            runCatching { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO) }
                .onFailure { awaitingPermission = false }
            return
        }
        val prefs = VoiceAppRouter.readVoicePrefs(this)
        currentEngineMode = prefs.engineMode
        val onlineAvailable = VoiceServiceInstaller.isReadyForOnlineRecognition(this) && isNetworkOnline()
        val offlineAvailable = VoskModelStore.isInstalled(this)
        Log.i(TAG, "startRecognition mode=${prefs.engineMode} online=$onlineAvailable offline=$offlineAvailable")

        when (prefs.engineMode) {
            VoiceEngineMode.ONLINE -> {
                if (onlineAvailable) {
                    startOnline()
                } else {
                    showUnavailableError()
                }
            }
            VoiceEngineMode.OFFLINE -> {
                if (offlineAvailable) {
                    startOffline()
                } else if (onlineAvailable) {
                    showFallbackBanner("Модель Vosk не скачана → Google")
                    startOnline()
                } else {
                    showUnavailableError()
                }
            }
            VoiceEngineMode.AUTO -> {
                when {
                    onlineAvailable -> startOnline()
                    offlineAvailable -> startOffline()
                    else -> showUnavailableError()
                }
            }
        }
    }

    private fun startOnline() {
        teardownRecognizers()
        usingOffline = false
        siriOrb.setState(SiriOrbView.OrbState.CONNECTING)
        engineBadge.text = "☁ Google Онлайн"
        subtitleText.text = hintForMode()
        titleText.text = if (DevicePlatform.isJmgo(this)) "Удерживайте микрофон и говорите…" else "Слушаю…"

        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(this, VoiceServiceInstaller.recognitionComponent(this))
            sr.setRecognitionListener(this)
            onlineRecognizer = sr

            val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            sr.startListening(recIntent)
        } catch (_: Throwable) {
            if (!tryFallbackToOffline()) {
                showErrorAndClose("Не удалось запустить Google Voice")
            }
        }
    }

    private fun startOffline() {
        teardownRecognizers()
        usingOffline = true
        siriOrb.setState(SiriOrbView.OrbState.CONNECTING)
        engineBadge.text = "⚡ Vosk Офлайн"
        subtitleText.text = hintForMode()
        titleText.text = "Подготовка микрофона…"

        val eng = OfflineSpeechEngine(this, this)
        offlineEngine = eng
        eng.startListening()
    }

    private fun tryFallbackToOffline(): Boolean {
        if (currentEngineMode != VoiceEngineMode.AUTO) return false
        if (usingOffline || alreadyFellBackToOffline) return false
        if (!VoskModelStore.isInstalled(this)) return false
        alreadyFellBackToOffline = true
        showFallbackBanner("Переключение на Vosk Офлайн…")
        startOffline()
        return true
    }

    /**
     * Called when JMGO hardware Push-To-Talk Mic button is released.
     *
     * CRITICAL Katniss quirk (`com.google.android.katniss` 2.2.0.FTV.DK):
     * `KatnissRecognitionService.onStopListening()` immediately sets `this.callback = null`,
     * silently dropping Google's final result and never invoking `onResults`/`onError`!
     * Because the JMGO BT remote stops streaming PCM on release, Google's own endpointer
     * detects silence and delivers `onResults` cleanly — we only arm a safety watchdog here.
     */
    private fun onPttReleased() {
        if (finished || pttReleaseHandled) return
        pttReleaseHandled = true
        if (usingOffline) {
            handler.postDelayed({ offlineEngine?.stopListening() }, 250L)
            return
        }
        siriOrb.setState(SiriOrbView.OrbState.WORKING)
        if (lastPartial.isBlank()) {
            titleText.text = "Обработка…"
        }
        handler.removeCallbacks(postReleaseWatchdog)
        handler.postDelayed(postReleaseWatchdog, POST_RELEASE_WATCHDOG_MS)
    }

    private fun stopEarly() {
        if (finished) return
        if (usingOffline) {
            offlineEngine?.stopListening()
            return
        }
        if (lastPartial.isNotBlank()) {
            handleFinalRecognition(listOf(lastPartial))
            return
        }
        // On non-Vidda (Katniss), never call stopListening() which nulls Katniss's callback.
        if (DevicePlatform.isVidda(this)) {
            runCatching { onlineRecognizer?.stopListening() }
        } else {
            onPttReleased()
        }
    }

    private fun teardownRecognizers() {
        handler.removeCallbacks(postReleaseWatchdog)
        val sr = onlineRecognizer
        onlineRecognizer = null
        if (sr != null) {
            runCatching { sr.cancel() }
            // Give IPC onCancel time to reach KatnissRecognitionService (sets callback=null and
            // stops its 100ms rmsChanged loop) before unbinding via destroy().
            // Use a dedicated Looper handler so onDestroy()'s handler.removeCallbacksAndMessages(null)
            // cannot cancel the deferred destroy().
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { sr.destroy() }
            }, 250L)
        }
        runCatching { offlineEngine?.cancel() }
        offlineEngine = null
    }

    // --- RecognitionListener ---

    override fun onReadyForSpeech(params: Bundle?) {
        if (finished) return
        titleText.text = if (DevicePlatform.isJmgo(this)) "Удерживайте микрофон и говорите…" else "Говорите…"
        siriOrb.setState(SiriOrbView.OrbState.LISTENING)
    }

    override fun onBeginningOfSpeech() {
        if (finished) return
        siriOrb.setState(SiriOrbView.OrbState.LISTENING)
    }

    override fun onRmsChanged(rmsdB: Float) {
        if (finished) return
        siriOrb.setRmsDb(rmsdB)
    }

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() {
        if (finished) return
        siriOrb.setState(SiriOrbView.OrbState.WORKING)
        if (lastPartial.isBlank()) {
            titleText.text = "Обработка…"
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        if (finished) return
        val parts = partialResults
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            .orEmpty()
            .map { it.trim() }
            .filter { it.isNotBlank() }
        // Katniss emits [stableText, unstableTail]; join them so live speech appears immediately
        val combined = when {
            parts.isEmpty() -> ""
            !usingOffline && parts.size == 2 && !parts[0].equals(parts[1], ignoreCase = true) ->
                "${parts[0]} ${parts[1]}".trim()
            else -> parts[0]
        }
        if (combined.isNotBlank()) {
            lastPartial = combined
            titleText.text = "«$combined»"
        }
    }

    override fun onResults(results: Bundle?) {
        if (finished) return
        handler.removeCallbacks(postReleaseWatchdog)
        val list = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            .orEmpty()
            .map { it.trim() }
            .filter { it.isNotBlank() }
        Log.i(TAG, "onResults(offline=$usingOffline) -> $list")

        if (list.isEmpty()) {
            if (lastPartial.isNotBlank()) {
                handleFinalRecognition(listOf(lastPartial))
            } else {
                showErrorAndClose("Не расслышал — попробуйте ещё раз")
            }
            return
        }
        handleFinalRecognition(list)
    }

    override fun onError(error: Int) {
        if (finished) return
        handler.removeCallbacks(postReleaseWatchdog)
        Log.w(TAG, "onError(offline=$usingOffline, mode=$currentEngineMode) code=$error lastPartial='$lastPartial'")
        if (lastPartial.isNotBlank() &&
            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        ) {
            handleFinalRecognition(listOf(lastPartial))
            return
        }

        // Only auto-fallback to offline Vosk on actual network/server outages in AUTO mode
        val isNetOutage = error == SpeechRecognizer.ERROR_NETWORK ||
            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
            error == SpeechRecognizer.ERROR_SERVER

        if (isNetOutage && tryFallbackToOffline()) {
            return
        }

        val msg = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Микрофон не услышал голос"
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет сети для Google Voice"
            SpeechRecognizer.ERROR_AUDIO -> "Микрофон занят или недоступен"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения микрофона"
            else -> "Ошибка распознавания ($error)"
        }
        showErrorAndClose(msg)
    }

    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    // --- Result Dispatch ---

    private fun handleFinalRecognition(alternatives: List<String>) {
        if (finished) return
        finished = true
        RemoteBridge.sendVoiceListeningState(this, false)
        teardownRecognizers()

        val primary = alternatives.first()
        titleText.text = "«$primary»"

        when (mode) {
            MODE_DICTATE -> {
                siriOrb.setState(SiriOrbView.OrbState.SUCCESS)
                subtitleText.text = "Вставлено в поле ввода"
                val appCtx = applicationContext
                executeAfterFinish(delayMs = 550L) {
                    RemoteBridge.sendDictateResult(appCtx, primary, submit = false)
                }
            }
            MODE_IN_APP -> {
                val fgCat = VoiceAppRouter.categoryForPackage(foregroundPkg)
                val cleanedQuery = VoiceCommandParser.cleanInAppQuery(primary, fgCat)
                val plan = VoiceAppRouter.planInForegroundApp(
                    context = this,
                    foregroundPackage = foregroundPkg,
                    query = cleanedQuery,
                    hasFocusedEditableField = hasFocusedEditable,
                )
                executePlan(plan)
            }
            else -> {
                val parsed = VoiceCommandParser.parse(this, alternatives)
                if (parsed == null) {
                    showErrorAndClose("Команда не распознана")
                    return
                }
                if (parsed is VoiceIntent.SearchDefault &&
                    hasFocusedEditable &&
                    foregroundPkg != null &&
                    foregroundPkg != packageName
                ) {
                    val appCtx = applicationContext
                    siriOrb.setState(SiriOrbView.OrbState.SUCCESS)
                    subtitleText.text = "Ввод: $primary"
                    executeAfterFinish(delayMs = 600L) {
                        RemoteBridge.sendVoiceRunTyper(appCtx, AppSearchTypers.KIND_FOCUSED_FIELD, primary, submit = true)
                    }
                    return
                }
                val plan = VoiceAppRouter.plan(this, parsed, foregroundPkg)
                executePlan(plan)
            }
        }
    }

    private fun executePlan(plan: VoiceDispatchPlan) {
        when (plan) {
            is VoiceDispatchPlan.Immediate -> {
                siriOrb.setState(SiriOrbView.OrbState.SUCCESS)
                subtitleText.text = plan.statusLabel
                executeAfterFinish(delayMs = 700L, action = plan.run)
            }
            is VoiceDispatchPlan.AsyncKinopoisk -> {
                runKinopoiskLookup(plan.query)
            }
        }
    }

    private fun runKinopoiskLookup(query: String) {
        siriOrb.setState(SiriOrbView.OrbState.WORKING)
        subtitleText.text = "Ищу в Кинопоиске…"
        val appCtx = applicationContext
        Thread({
            val match = VoiceAppRouter.findInKinopoisk(appCtx, query)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    match == null -> {
                        siriOrb.setState(SiriOrbView.OrbState.ERROR)
                        titleText.text = "В Кинопоиске нет «$query»"
                        subtitleText.text = "Такого фильма не нашлось в каталоге"
                        handler.postDelayed({ finishCleanly() }, 1_800L)
                    }
                    !match.matches -> {
                        siriOrb.setState(SiriOrbView.OrbState.ERROR)
                        titleText.text = "В Кинопоиске нет «$query»"
                        subtitleText.text = "Найдено только: ${match.title}"
                        handler.postDelayed({ finishCleanly() }, 1_900L)
                    }
                    else -> {
                        siriOrb.setState(SiriOrbView.OrbState.SUCCESS)
                        titleText.text = if (match.details.isNullOrBlank()) {
                            match.title
                        } else {
                            "${match.title} · ${match.details}"
                        }
                        subtitleText.text = "Открываю в Кинопоиске"
                        executeAfterFinish(delayMs = 750L) {
                            VoiceAppRouter.tryStart(appCtx, match.intent)
                        }
                    }
                }
            }
        }, "AetherKinopoiskSearch").start()
    }

    private fun executeAfterFinish(delayMs: Long, action: () -> Unit) {
        val postFinishHandler = Handler(Looper.getMainLooper())
        handler.postDelayed({
            finishCleanly()
            // Allow ActivityTaskManager to finish detaching the translucent overlay and restore
            // the underlying app (e.g. TizenTube Cobalt) to resumed state before sending SINGLE_TOP.
            postFinishHandler.postDelayed({ action() }, 120L)
        }, delayMs)
    }

    private fun showUnavailableError() {
        val status = VoiceServiceInstaller.checkStatus(this)
        val msg = when {
            !status.installed -> if (DevicePlatform.isVidda(this)) {
                "Установите Vidda Voice Service или Vosk в Настройки → Голосовой поиск"
            } else {
                "Установите Google Voice (Katniss) или Vosk в Настройки → Голосовой поиск"
            }
            !status.hasRecordAudio -> "Выдайте разрешение микрофона в Настройки → Голосовой поиск"
            else -> "Нет сети. Скачайте офлайн-модель Vosk в Настройки → Голосовой поиск"
        }
        showErrorAndClose(msg, delayMs = 2_400L)
    }

    private fun showFallbackBanner(text: String) {
        subtitleText.text = text
    }

    private fun showErrorAndClose(message: String, delayMs: Long = 1_500L) {
        finished = true
        RemoteBridge.sendVoiceListeningState(this, false)
        teardownRecognizers()
        siriOrb.setState(SiriOrbView.OrbState.ERROR)
        titleText.text = message
        subtitleText.text = "Назад — закрыть"
        handler.postDelayed({ finishCleanly() }, delayMs)
    }

    private fun finishCleanly() {
        finished = true
        RemoteBridge.sendVoiceListeningState(this, false)
        teardownRecognizers()
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun headerForMode(): String = when (mode) {
        MODE_DICTATE -> "Aether Голосовой ввод"
        MODE_IN_APP -> "Aether Поиск в приложении"
        else -> "Aether Голосовой поиск"
    }

    private fun hintForMode(): String = when (mode) {
        MODE_DICTATE -> "Голосовой ввод текста · Назад — отмена"
        MODE_IN_APP -> "Поиск в текущем приложении · Назад — отмена"
        else -> "«Найди на ютубе…», «Рутуб…», «Кинопоиск…», «Лампа…», «VK…»"
    }

    private fun isNetworkOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // --- Apple tvOS 27 Liquid Glass Bottom Siri Pill ---

    private fun buildGlassUi(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(44), dp(24), dp(44), dp(36))
            clipChildren = false
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            setPadding(dp(18), dp(14), dp(26), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setColor(Color.parseColor("#EA0D121F"))
                setStroke(dp(1), Color.parseColor("#4CFFFFFF"))
            }
            elevation = dp(16).toFloat()
        }

        // 1:1 Apple Siri glowing fluid glass orb
        siriOrb = SiriOrbView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(74), dp(74)).apply {
                marginEnd = dp(16)
            }
        }

        // Text column
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        headerTitleText = TextView(this).apply {
            text = headerForMode()
            setTextColor(Color.parseColor("#B8FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        engineBadge = TextView(this).apply {
            text = "Подготовка…"
            setTextColor(Color.parseColor("#FF8FD4FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2A30A0FF"))
                setStroke(dp(1), Color.parseColor("#4430A0FF"))
            }
        }
        topRow.addView(headerTitleText)
        topRow.addView(engineBadge)

        titleText = TextView(this).apply {
            text = "Слушаю…"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            setPadding(0, dp(5), 0, dp(3))
        }

        subtitleText = TextView(this).apply {
            text = hintForMode()
            setTextColor(Color.parseColor("#99FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 2
        }

        textCol.addView(topRow)
        textCol.addView(titleText)
        textCol.addView(subtitleText)

        card.addView(siriOrb)
        card.addView(textCol)

        root.addView(
            card,
            FrameLayout.LayoutParams(
                dp(690),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ),
        )
        return root
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    companion object {
        private const val TAG = "AetherVoice"
        private const val REQ_RECORD_AUDIO = 4109
        private const val KEYCODE_JMGO_VOICE = 609
        private const val POST_RELEASE_WATCHDOG_MS = 4_500L
        const val MODE_COMMAND = "command"
        const val MODE_IN_APP = "in_app"
        const val MODE_DICTATE = "dictate"

        const val EXTRA_MODE = "voice_mode"
        const val EXTRA_FOREGROUND_PKG = "foreground_pkg"
        const val EXTRA_HAS_EDITABLE = "has_editable"
        const val EXTRA_PHRASE = "phrase"

        fun launch(
            context: Context,
            mode: String = MODE_COMMAND,
            foregroundPkg: String? = null,
            hasEditable: Boolean = false,
        ) {
            val intent = Intent(context, VoiceOverlayActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                putExtra(EXTRA_MODE, mode)
                if (!foregroundPkg.isNullOrBlank()) putExtra(EXTRA_FOREGROUND_PKG, foregroundPkg)
                putExtra(EXTRA_HAS_EDITABLE, hasEditable)
            }
            runCatching { context.startActivity(intent) }
        }
    }
}
