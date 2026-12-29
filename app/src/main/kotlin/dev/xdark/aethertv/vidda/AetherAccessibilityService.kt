package dev.xdark.aethertv.vidda

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import dev.xdark.aethertv.MainActivity
import dev.xdark.aethertv.model.CustomButtonBinding
import dev.xdark.aethertv.model.RemoteAction
import dev.xdark.aethertv.model.ThermalHudPosition
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoVoiceAssistantGuard
import dev.xdark.aethertv.platform.JmgoSoundbarCecController
import dev.xdark.aethertv.voice.AppSearchTypers
import dev.xdark.aethertv.voice.VoiceOverlayActivity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Isolated (:remote process) Hisense Vidda C2 Ultra Remote, Sleep, Overlay & OSD Service:
 * - Runs in its own process (:remote) so UI crashes or heavy 4K rendering never drop the Home button.
 * - Self-healed by AetherHealJob (15 min persisted JobScheduler) while preserving ViddaCecFix.
 * - Configurable remote button remapping (Home x2/hold, Mic short/hold, Menu hold, Custom button).
 * - System-wide Sleep Timer & Idle Auto-Sleep with 60s Liquid Glass warning card (STR-safe).
 * - Conflict-free CEC Volume OSD (exact +/-1 step, gentle post-settle OP 0x71 verification).
 * - Optional CPU / Laser / Fan Thermal HUD over all apps.
 */
class AetherAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var recentTracker: RecentAppsTracker
    private lateinit var localAdb: LocalAdbClient
    private lateinit var inputController: HisenseInputController
    private lateinit var volumeController: HisenseVolumeController
    private lateinit var switcherOverlay: TvOsAppSwitcherOverlay
    private lateinit var controlCenterOverlay: GlobalControlCenterOverlay
    private lateinit var systemOsdOverlay: ViddaSystemOsdOverlay
    private lateinit var netflixIntroOverlay: NetflixIntroOverlay
    private lateinit var cecThermalMonitor: ViddaCecThermalMonitor
    private lateinit var sleepWatcher: ViddaSleepWatcher
    private lateinit var searchTypers: AppSearchTypers
    private lateinit var nowPlayingMonitor: NowPlayingMonitor
    private var jmgoSettingsTracker: JmgoSettingsAccessibilityTracker? = null
    private var jmgoSoundbarCec: JmgoSoundbarCecController? = null

    @Volatile
    private var keyFilterEnabled = true
    @Volatile
    private var inSystemSensitiveUi = false
    @Volatile
    private var openOnPowerOn = true
    @Volatile
    private var remoteServiceDisabledByUser = false
    @Volatile
    private var jmgoOverrideLauncher = false
    @Volatile
    private var jmgoSettingsTranslateEnabled = true
    @Volatile
    private var jmgoLastRedirectAtMs = 0L
    @Volatile
    private var excludedKeyPackages: Set<String> = emptySet()
    @Volatile
    private var cecVolumeOsdEnabled = true
    @Volatile
    private var thermalHudEnabled = false
    @Volatile
    private var thermalHudPositionId = ThermalHudPosition.TOP_CENTER.id
    @Volatile
    private var voiceListeningActive = false
    @Volatile
    private var voiceListeningUpdatedAt = 0L
    @Volatile
    private var homeDoubleAction = RemoteAction.APP_SWITCHER
    @Volatile
    private var homeLongAction = RemoteAction.CONTROL_CENTER
    @Volatile
    private var micShortAction = RemoteAction.VOICE_COMMAND
    @Volatile
    private var micLongAction = RemoteAction.VOICE_IN_APP
    @Volatile
    private var menuLongAction = RemoteAction.CONTROL_CENTER
    @Volatile
    private var menuOnlyInLauncher = true
    @Volatile
    private var customBindings: List<CustomButtonBinding> = emptyList()
    @Volatile
    private var capturingKey = false

    // Home gesture state machine
    private var homeDown = false
    private var homeLongFired = false
    private var ignoreNextHomeUp = false
    private var overlaySawHomeDown = false
    private var pendingSingleHome: Runnable? = null
    private var lastHomeUpAt = 0L

    // Mic & Menu long-press state machines
    private var micDown = false
    private var micLongFired = false
    private var jmgoMicDownAtMs = 0L
    private var menuDown = false
    private var menuLongFired = false
    private var swallowedUntilUpKeyCode: Int? = null

    // Tracked jobs & idempotency guards
    private var telemetryCollectJob: Job? = null
    private var controlCenterJob: Job? = null
    private var voiceLaunchJob: Job? = null
    private var receiversRegistered = false
    private var bridgeReceiverRegistered = false
    private var jmgoPowerReceiverRegistered = false
    private var lastWindowsCheckAtMs = 0L

    // Real-time zombie duplicate AccessibilityServiceConnection detector (Android 11 KeyEventDispatcher 500ms stall)
    private var lastKeyEventTime = -1L
    private var lastKeyDownTime = -1L
    private var lastKeyAction = -1
    private var lastKeyCode = -1
    private var lastKeyScanCode = -1
    private var lastKeyRepeatCount = -1
    private var consecutiveStalledKeys = 0

    // Power-on stock launcher suppression window
    private var screenWentOff = false
    private var suppressStockUntil = 0L

    private fun resetKeyGestureState() {
        handler.removeCallbacks(homeLongRunnable)
        handler.removeCallbacks(micLongRunnable)
        handler.removeCallbacks(jmgoMicStopRunnable)
        handler.removeCallbacks(menuLongRunnable)
        pendingSingleHome?.let { handler.removeCallbacks(it) }
        pendingSingleHome = null
        homeDown = false
        homeLongFired = false
        ignoreNextHomeUp = false
        overlaySawHomeDown = false
        micDown = false
        micLongFired = false
        jmgoMicDownAtMs = 0L
        menuDown = false
        menuLongFired = false
        swallowedUntilUpKeyCode = null
        capturingKey = false
    }

    private val homeLongRunnable = Runnable {
        if (homeDown) {
            homeLongFired = true
            ignoreNextHomeUp = true
            pendingSingleHome?.let { handler.removeCallbacks(it) }
            pendingSingleHome = null
            executeRemoteAction(homeLongAction)
        }
    }

    private val micLongRunnable = Runnable {
        if (micDown) {
            micLongFired = true
            executeRemoteAction(micLongAction)
        }
    }

    private val jmgoMicStopRunnable = Runnable {
        val stillListening = voiceListeningActive &&
            (SystemClock.elapsedRealtime() - voiceListeningUpdatedAt) < 20_000L
        if (stillListening) {
            RemoteBridge.sendVoiceStopListening(this)
        }
    }

    private val menuLongRunnable = Runnable {
        if (menuDown) {
            menuLongFired = true
            executeRemoteAction(menuLongAction)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenWentOff = true
                    resetKeyGestureState()
                    controlCenterJob?.cancel()
                    switcherOverlay.hide()
                    controlCenterOverlay.hide()
                    if (::systemOsdOverlay.isInitialized) systemOsdOverlay.hideAll()
                    jmgoSettingsTracker?.onScreenOff()
                    if (::cecThermalMonitor.isInitialized) cecThermalMonitor.onScreenOff()
                    if (DevicePlatform.isJmgo(this@AetherAccessibilityService)) {
                        jmgoSoundbarCec?.onProjectorSleep(enabled = cecVolumeOsdEnabled)
                    } else if (DevicePlatform.isVidda(this@AetherAccessibilityService) && cecVolumeOsdEnabled && ::cecThermalMonitor.isInitialized && cecThermalMonitor.isArcActive) {
                        scope.launch(Dispatchers.IO) { MikCecBridge.sendStandbyToAudioSystem() }
                    }
                    if (::sleepWatcher.isInitialized) sleepWatcher.onScreenOff()
                }
                Intent.ACTION_SCREEN_ON -> {
                    val wasOff = screenWentOff
                    screenWentOff = false
                    if (::cecThermalMonitor.isInitialized) cecThermalMonitor.onScreenOn()
                    if (DevicePlatform.isJmgo(this@AetherAccessibilityService)) {
                        jmgoSoundbarCec?.onProjectorWake(enabled = cecVolumeOsdEnabled)
                    }
                    if (::sleepWatcher.isInitialized) sleepWatcher.onScreenOn()
                    if (::systemOsdOverlay.isInitialized && !inSystemSensitiveUi && !remoteServiceDisabledByUser) {
                        systemOsdOverlay.updateThermalHud(thermalHudEnabled, ViddaTelemetryHub.state.value, thermalHudPositionId)
                    }
                    if (wasOff) {
                        val shouldOpenHome = if (DevicePlatform.isJmgo(this@AetherAccessibilityService)) {
                            jmgoOverrideLauncher && openOnPowerOn
                        } else {
                            !remoteServiceDisabledByUser && openOnPowerOn
                        }
                        if (shouldOpenHome) {
                            suppressStockUntil = SystemClock.elapsedRealtime() + 10_000L
                            openAetherHome(openSearch = false)
                            if (DevicePlatform.isVidda(this@AetherAccessibilityService)) {
                                scheduleStrVideoRelease()
                            }
                        }
                    }
                    scheduleDuplicateBindingGuard()
                }
            }
        }
    }

    private val jmgoPowerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_OFF -> {
                    screenWentOff = true
                    if (::systemOsdOverlay.isInitialized) systemOsdOverlay.hideAll()
                    jmgoSettingsTracker?.onScreenOff()
                    jmgoSoundbarCec?.onProjectorSleep(enabled = cecVolumeOsdEnabled)
                }
                JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_ON -> {
                    screenWentOff = false
                    jmgoSoundbarCec?.onProjectorWake(enabled = cecVolumeOsdEnabled)
                }
            }
        }
    }

    private val bridgeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                RemoteBridge.ACTION_RELOAD_PREFS -> reloadAllPreferences()
                RemoteBridge.ACTION_OPEN_APP_SWITCHER -> openAppSwitcher()
                RemoteBridge.ACTION_SET_SLEEP_TIMER -> {
                    val endsAt = intent.getLongExtra(RemoteBridge.EXTRA_SLEEP_ENDS_AT_MS, 0L)
                    if (::sleepWatcher.isInitialized) {
                        sleepWatcher.setSleepTimerEndsAt(endsAt)
                    }
                }
                RemoteBridge.ACTION_PING_REMOTE -> pushRemoteStateToUi()
                RemoteBridge.ACTION_START_KEY_CAPTURE -> capturingKey = true
                RemoteBridge.ACTION_STOP_KEY_CAPTURE -> capturingKey = false
                RemoteBridge.ACTION_VOICE_RUN_TYPER -> {
                    val kind = intent.getStringExtra(RemoteBridge.EXTRA_TYPER_KIND).orEmpty()
                    val query = intent.getStringExtra(RemoteBridge.EXTRA_TYPER_QUERY).orEmpty()
                    val submit = intent.getBooleanExtra(RemoteBridge.EXTRA_TYPER_SUBMIT, true)
                    if (::searchTypers.isInitialized && kind.isNotBlank() && query.isNotBlank()) {
                        searchTypers.run(kind, query, submit)
                    }
                }
                RemoteBridge.ACTION_VOICE_SYSTEM_CMD -> {
                    val cmd = intent.getStringExtra(RemoteBridge.EXTRA_VOICE_CMD).orEmpty()
                    val argInt = intent.getIntExtra(RemoteBridge.EXTRA_VOICE_ARG_INT, 0)
                    handleVoiceSystemCommand(cmd, argInt)
                }
                RemoteBridge.ACTION_VOICE_LISTENING_STATE -> {
                    voiceListeningActive = intent.getBooleanExtra(RemoteBridge.EXTRA_VOICE_LISTENING, false)
                    voiceListeningUpdatedAt = SystemClock.elapsedRealtime()
                }
                RemoteBridge.ACTION_DEDUP_REMOTE -> {
                    scheduleDuplicateBindingGuard(delaysMs = longArrayOf(0L))
                }
                RemoteBridge.ACTION_LAUNCH_NETFLIX_INTRO -> {
                    val activityName = intent.getStringExtra(RemoteBridge.EXTRA_LAUNCH_ACTIVITY).orEmpty()
                    launchNetflixWithIntro(activityName)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isRunning = true

        // On non-JMGO platforms (Hisense Vidda / generic Android TV), strip focus/selection events
        // so Android 11 AccessibilityManagerService never sends extra IPC traffic on D-pad navigation.
        if (!DevicePlatform.isJmgo(this)) {
            runCatching { serviceInfo }.getOrNull()?.let { info ->
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED
                runCatching { serviceInfo = info }
            }
        }

        recentTracker = RecentAppsTracker(this)
        localAdb = LocalAdbClient(this)
        inputController = HisenseInputController(this)
        volumeController = HisenseVolumeController(this)

        switcherOverlay = TvOsAppSwitcherOverlay(
            context = this,
            onSwitchTo = { pkg -> launchPackage(pkg) },
            onCloseApp = { pkg ->
                recentTracker.forget(pkg)
                if (DevicePlatform.isVidda(this)) {
                    scope.launch { localAdb.forceStopPackage(pkg) }
                }
            },
            onOpenHome = { openAetherHome(openSearch = false) },
        )

        controlCenterOverlay = GlobalControlCenterOverlay(
            context = this,
            onOpenHome = { openAetherHome(openSearch = false) },
            onOpenSwitcher = { openAppSwitcher() },
            onSelectInput = { input -> scope.launch { inputController.openInput(input.id) } },
            onVolumeDelta = { delta -> volumeController.stepVolume(delta) },
            onToggleMute = { volumeController.toggleMute() },
            onOpenProjectorSettings = { ViddaShortcuts.openProjectorSettings(this) },
            onSleepProjector = {
                if (DevicePlatform.isVidda(this)) {
                    scope.launch { localAdb.sleepProjector() }
                }
            },
        )

        systemOsdOverlay = ViddaSystemOsdOverlay(this)
        netflixIntroOverlay = NetflixIntroOverlay(this)
        if (DevicePlatform.isJmgo(this)) {
            jmgoSettingsTracker = JmgoSettingsAccessibilityTracker(this).also { it.warmUp() }
            jmgoSoundbarCec = JmgoSoundbarCecController(
                context = this,
                localAdb = localAdb,
                scope = scope,
                onCecAudioSynced = { volume, muted, silent ->
                    if (cecVolumeOsdEnabled) {
                        if (silent) {
                            systemOsdOverlay.syncCecVolumeSilently(volume = volume, muted = muted)
                        } else {
                            systemOsdOverlay.showCecVolume(volume = volume, muted = muted)
                        }
                    }
                },
            ).also { it.warmUp() }
        }
        searchTypers = AppSearchTypers(this)
        nowPlayingMonitor = NowPlayingMonitor(this)

        sleepWatcher = ViddaSleepWatcher(
            context = this,
            scope = scope,
            onStateChanged = { pushRemoteStateToUi() },
            onTriggerSleep = {
                if (DevicePlatform.isVidda(this)) {
                    scope.launch { localAdb.sleepProjector() }
                }
            },
        )

        cecThermalMonitor = ViddaCecThermalMonitor(
            localAdb = localAdb,
            scope = scope,
            onCecAudioStatus = { volume, muted, isSilentSync ->
                if (cecVolumeOsdEnabled) {
                    if (isSilentSync) {
                        systemOsdOverlay.syncCecVolumeSilently(volume = volume, muted = muted)
                    } else {
                        systemOsdOverlay.showCecVolume(
                            volume = volume,
                            muted = muted,
                            onlyIfVisibleOrDifferent = false,
                        )
                    }
                }
            },
            onArcVolumeStep = { isUp ->
                if (cecVolumeOsdEnabled) {
                    systemOsdOverlay.onArcVolumeStep(if (isUp) +1 else -1)
                }
            },
        )

        reloadAllPreferences()
        if (!bridgeReceiverRegistered) {
            val bridgeFilter = IntentFilter().apply {
                addAction(RemoteBridge.ACTION_RELOAD_PREFS)
                addAction(RemoteBridge.ACTION_OPEN_APP_SWITCHER)
                addAction(RemoteBridge.ACTION_SET_SLEEP_TIMER)
                addAction(RemoteBridge.ACTION_PING_REMOTE)
                addAction(RemoteBridge.ACTION_START_KEY_CAPTURE)
                addAction(RemoteBridge.ACTION_STOP_KEY_CAPTURE)
                addAction(RemoteBridge.ACTION_VOICE_RUN_TYPER)
                addAction(RemoteBridge.ACTION_VOICE_SYSTEM_CMD)
                addAction(RemoteBridge.ACTION_VOICE_LISTENING_STATE)
                addAction(RemoteBridge.ACTION_DEDUP_REMOTE)
                addAction(RemoteBridge.ACTION_LAUNCH_NETFLIX_INTRO)
            }
            ContextCompat.registerReceiver(this, bridgeReceiver, bridgeFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
            bridgeReceiverRegistered = true
        }
        if (DevicePlatform.isJmgo(this) && !jmgoOverrideLauncher) {
            return
        }
        if (remoteServiceDisabledByUser) {
            return
        }

        val isVidda = DevicePlatform.isVidda(this)
        if (isVidda) {
            telemetryCollectJob?.cancel()
            telemetryCollectJob = scope.launch {
                ViddaTelemetryHub.state.collect { telemetry ->
                    if (!screenWentOff && !inSystemSensitiveUi && !remoteServiceDisabledByUser) {
                        systemOsdOverlay.updateThermalHud(thermalHudEnabled, telemetry, thermalHudPositionId)
                    }
                    pushRemoteStateToUi()
                }
            }

            AetherHealJob.schedulePeriodic(this)
            scheduleDuplicateBindingGuard()
        } else if (DevicePlatform.isJmgo(this) && jmgoOverrideLauncher) {
            AetherHealJob.schedulePeriodic(this)
            JmgoVoiceAssistantGuard.syncSuppressionAsync(this, suppress = true)
        } else {
            AetherHealJob.cancelAll(this)
        }

        if (!receiversRegistered) {
            val screenFilter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            ContextCompat.registerReceiver(this, screenReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiversRegistered = true
        }
        if (DevicePlatform.isJmgo(this) && !jmgoPowerReceiverRegistered) {
            val jmgoPowerFilter = IntentFilter().apply {
                addAction(JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_OFF)
                addAction(JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_ON)
            }
            ContextCompat.registerReceiver(this, jmgoPowerReceiver, jmgoPowerFilter, ContextCompat.RECEIVER_EXPORTED)
            jmgoPowerReceiverRegistered = true
        }
        pushRemoteStateToUi()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        keyFilterEnabled = false
        resetKeyGestureState()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isRunning = false
        if (instance === this) instance = null
        resetKeyGestureState()
        handler.removeCallbacksAndMessages(null)
        if (receiversRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiversRegistered = false
        }
        if (bridgeReceiverRegistered) {
            runCatching { unregisterReceiver(bridgeReceiver) }
            bridgeReceiverRegistered = false
        }
        if (jmgoPowerReceiverRegistered) {
            runCatching { unregisterReceiver(jmgoPowerReceiver) }
            jmgoPowerReceiverRegistered = false
        }
        if (::switcherOverlay.isInitialized) switcherOverlay.hide()
        if (::controlCenterOverlay.isInitialized) controlCenterOverlay.hide()
        if (::systemOsdOverlay.isInitialized) systemOsdOverlay.destroy()
        if (::netflixIntroOverlay.isInitialized) netflixIntroOverlay.dismissImmediate()
        jmgoSettingsTracker?.destroy()
        jmgoSettingsTracker = null
        jmgoSoundbarCec?.destroy()
        jmgoSoundbarCec = null
        if (::cecThermalMonitor.isInitialized) cecThermalMonitor.destroy()
        if (::sleepWatcher.isInitialized) sleepWatcher.destroy()
        if (::searchTypers.isInitialized) searchTypers.cancelAll()
        scope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val evType = event.eventType
        if (evType == AccessibilityEvent.TYPE_VIEW_FOCUSED || evType == AccessibilityEvent.TYPE_VIEW_SELECTED) {
            if (DevicePlatform.isJmgo(this) && !remoteServiceDisabledByUser && !screenWentOff && !inSystemSensitiveUi) {
                jmgoSettingsTracker?.onAccessibilityEvent(event)
            }
            return
        }
        if (DevicePlatform.isJmgo(this) && !remoteServiceDisabledByUser && !screenWentOff && !inSystemSensitiveUi) {
            jmgoSettingsTracker?.onAccessibilityEvent(event)
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            // Recover from transient SystemUI / GMS / Permission dialogs that dismiss without TYPE_WINDOW_STATE_CHANGED
            if (inSystemSensitiveUi && !remoteServiceDisabledByUser) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastWindowsCheckAtMs >= 250L) {
                    lastWindowsCheckAtMs = now
                    val activePkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
                    if (!activePkg.isNullOrBlank() && !isSystemSensitivePackage(activePkg)) {
                        inSystemSensitiveUi = false
                        setKeyFilterEnabled(true)
                        if (!screenWentOff && DevicePlatform.isVidda(this) && ::systemOsdOverlay.isInitialized) {
                            systemOsdOverlay.updateThermalHud(thermalHudEnabled, ViddaTelemetryHub.state.value, thermalHudPositionId)
                        }
                    }
                }
            }
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString().orEmpty()
        if (pkg.isBlank()) return
        if (cls.startsWith("android.widget.") || cls.startsWith("android.view.")) return

        // Translucent VoiceOverlayActivity must NOT overwrite the underlying foreground app
        // so long-press Mic (MODE_IN_APP) still knows the real app on screen (e.g. TizenTube).
        if (!(pkg == packageName && cls.endsWith("VoiceOverlayActivity"))) {
            recentTracker.onWindowChanged(pkg)
        }

        if (remoteServiceDisabledByUser) {
            resetKeyGestureState()
            controlCenterJob?.cancel()
            voiceLaunchJob?.cancel()
            setKeyFilterEnabled(false)
            return
        }

        // CRITICAL Hisense Vidda watchdog & Android 11+ tapjacking protection:
        // Disabling FLAG_REQUEST_FILTER_KEY_EVENTS AND hiding ALL overlays whenever Android Settings,
        // PermissionController, PackageInstaller, or SystemUI dialogs are in foreground prevents
        // Hisense system_server deadlocks / 60s watchdog reboots AND unblocks permission grant clicks!
        val sensitive = isSystemSensitivePackage(pkg)
        if (sensitive != inSystemSensitiveUi) {
            inSystemSensitiveUi = sensitive
            if (sensitive) {
                resetKeyGestureState()
                controlCenterJob?.cancel()
                if (::switcherOverlay.isInitialized) switcherOverlay.hide()
                if (::controlCenterOverlay.isInitialized) controlCenterOverlay.hide()
                if (::systemOsdOverlay.isInitialized) systemOsdOverlay.hideAll()
                jmgoSettingsTracker?.onHideAll()
            } else if (!screenWentOff && DevicePlatform.isVidda(this) && ::systemOsdOverlay.isInitialized) {
                systemOsdOverlay.updateThermalHud(thermalHudEnabled, ViddaTelemetryHub.state.value, thermalHudPositionId)
            }
        }
        setKeyFilterEnabled(!sensitive)

        // Cover sneaky VIDAA stock launcher popups right after power-on (ONLY when auto-start is enabled on Vidda)
        if (DevicePlatform.isVidda(this) && openOnPowerOn && SystemClock.elapsedRealtime() < suppressStockUntil && isStockViddaLauncher(pkg, cls)) {
            openAetherHome(openSearch = false)
        }

        // JMGO Bonfire OS default launcher override: redirect stock HomeActivity -> Aether TV (250ms debounce)
        if (DevicePlatform.isJmgo(this) && jmgoOverrideLauncher &&
            pkg == "com.jmgo.launcher" && cls == "com.jmgo.os.home.HomeActivity"
        ) {
            val now = SystemClock.elapsedRealtime()
            if (now - jmgoLastRedirectAtMs > 250L) {
                jmgoLastRedirectAtMs = now
                openAetherHome(openSearch = false)
            }
        }
    }

    private fun isSystemSensitivePackage(pkg: String): Boolean {
        if (pkg == packageName) return false
        val low = pkg.lowercase()
        return low == "android" ||
            low == "com.android.systemui" ||
            low.contains("settings") ||
            low.contains("permission") ||
            low.contains("packageinstaller") ||
            low.contains("installer") ||
            low.contains("tvsettings") ||
            low.contains("google.android.gms")
    }

    private fun setKeyFilterEnabled(on: Boolean) {
        if (keyFilterEnabled == on) return
        val info = runCatching { serviceInfo }.getOrNull() ?: return
        info.flags = if (on) {
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        }
        if (runCatching { serviceInfo = info; true }.getOrDefault(false)) {
            keyFilterEnabled = on
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Real-time zombie duplicate-binding guard (Android 11 AccessibilityManagerService bug):
        // When mBoundServices leaks 2 connections pointing to this service, KeyEventDispatcher
        // delivers the exact same KeyEvent twice in a row AND stalls every key by 500ms (causing
        // InputDispatcher to fire 3-4 runaway synthetic D-pad repeats on every single short press).
        val eventTime = event.eventTime
        if (eventTime > 0L) {
            val isExactDuplicate = eventTime == lastKeyEventTime &&
                event.downTime == lastKeyDownTime &&
                event.action == lastKeyAction &&
                event.keyCode == lastKeyCode &&
                event.scanCode == lastKeyScanCode &&
                event.repeatCount == lastKeyRepeatCount
            val deliveryLagMs = SystemClock.uptimeMillis() - eventTime

            lastKeyEventTime = eventTime
            lastKeyDownTime = event.downTime
            lastKeyAction = event.action
            lastKeyCode = event.keyCode
            lastKeyScanCode = event.scanCode
            lastKeyRepeatCount = event.repeatCount

            if (isExactDuplicate) {
                triggerDuplicateBindingSelfHeal(reason = "exact_duplicate_key")
                return false
            }
            if (deliveryLagMs >= 420L) {
                if (++consecutiveStalledKeys >= 2) {
                    consecutiveStalledKeys = 0
                    scheduleDuplicateBindingGuard(delaysMs = longArrayOf(0L))
                }
            } else {
                consecutiveStalledKeys = 0
            }
        }

        if (remoteServiceDisabledByUser || inSystemSensitiveUi) return false

        if (DevicePlatform.isJmgo(this)) {
            jmgoSettingsTracker?.onKeyEvent(event)
        }

        // Consume the matching ACTION_UP for any ACTION_DOWN swallowed by sleep-warning cancel or key capture
        val swallowed = swallowedUntilUpKeyCode
        if (swallowed != null && event.keyCode == swallowed) {
            if (event.action == KeyEvent.ACTION_UP) {
                swallowedUntilUpKeyCode = null
            }
            return true
        }

        // 0. Interactive custom remote button capture mode (from Settings -> Кнопки пульта)
        if (capturingKey) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || isHomeKey(event)) {
                    capturingKey = false
                    RemoteBridge.broadcastKeyCaptured(this, 0, 0, "")
                    return false
                }
                val blocked = event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                    event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                if (!blocked) {
                    capturingKey = false
                    swallowedUntilUpKeyCode = event.keyCode
                    val label = KeyEvent.keyCodeToString(event.keyCode)
                        .removePrefix("KEYCODE_")
                        .ifBlank { "KEY ${event.keyCode}" }
                    RemoteBridge.broadcastKeyCaptured(this, event.keyCode, event.scanCode, label)
                    return true
                }
            }
            return false
        }

        // Notify SleepWatcher of every user remote press; consume BOTH DOWN and matching UP when cancelling 60s warning
        if (event.action == KeyEvent.ACTION_DOWN && ::sleepWatcher.isInitialized) {
            if (sleepWatcher.onRemoteActivity()) {
                swallowedUntilUpKeyCode = event.keyCode
                return true
            }
        }

        // Ignore the orphaned ACTION_UP from the long-press Home that just opened Global Control Center
        if (isHomeKey(event) && ignoreNextHomeUp) {
            if (event.action == KeyEvent.ACTION_UP) {
                ignoreNextHomeUp = false
                homeDown = false
                homeLongFired = false
            }
            return true
        }

        // 1. If our system overlays are open, route D-pad/OK/Back straight to them
        if (switcherOverlay.isShowing) {
            if (isHomeKey(event)) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) overlaySawHomeDown = true
                    KeyEvent.ACTION_UP -> if (overlaySawHomeDown) {
                        overlaySawHomeDown = false
                        switcherOverlay.hide()
                    }
                }
                return true
            }
            if (switcherOverlay.onKeyEvent(event)) return true
        }
        if (controlCenterOverlay.isShowing) {
            if (isHomeKey(event)) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) overlaySawHomeDown = true
                    KeyEvent.ACTION_UP -> if (overlaySawHomeDown) {
                        overlaySawHomeDown = false
                        controlCenterOverlay.hide()
                    }
                }
                return true
            }
            if (controlCenterOverlay.onKeyEvent(event)) return true
        }

        // 2. Respect per-app key-interception exclusion list (cached in RAM — zero disk I/O in onKeyEvent!)
        val fg = recentTracker.foregroundPackage
        if (fg != null && (fg in excludedKeyPackages || isSystemSensitivePackage(fg))) {
            return false
        }

        // 3. Home button interception (Vidda: scan 102/F12; JMGO: KEYCODE_HOME when override enabled)
        if (DevicePlatform.isVidda(this)) {
            if (isHomeKey(event)) {
                handleHomeKey(event)
                return true
            }

            // 4. Hisense Vidda Mic button (scan 166 / vendor keycode 4381) -> configurable short & long actions
            if (isMicKey(event)) {
                handleMicKey(event)
                return true
            }
        } else if (DevicePlatform.isJmgo(this) && jmgoOverrideLauncher) {
            if (event.keyCode == KeyEvent.KEYCODE_HOME) {
                handleHomeKey(event)
                return true
            }
            if (isMicKey(event)) {
                handleJmgoMicKey(event)
                return true
            }
        }

        // 5. Menu button long-press (optional launcher-only scope)
        if (event.keyCode == KeyEvent.KEYCODE_MENU && menuLongAction != RemoteAction.NONE) {
            val inLauncher = fg == null || fg == packageName
            if (!menuOnlyInLauncher || inLauncher) {
                if (handleMenuLongKey(event)) return true
            }
        }

        // 6. User-captured custom remote buttons (supports multiple custom bindings)
        val matchedCustom = customBindings.firstOrNull {
            it.actionId != RemoteAction.NONE.id && matchesCustomButton(event, it)
        }
        if (matchedCustom != null) {
            val inLauncher = fg == null || fg == packageName
            if (!matchedCustom.launcherOnly || inLauncher) {
                if (event.action == KeyEvent.ACTION_UP) {
                    executeRemoteAction(RemoteAction.byId(matchedCustom.actionId))
                }
                return true
            }
        }

        // 7. Passive Volume OSD trigger (NEVER consumes key):
        //    When HDMI ARC is active, hsTVsetArcVolumeControl (result=: 0) is the SINGLE source of truth
        //    for +/-1 volume steps so we NEVER double-step (+2)! Only handle internal speakers or Mute here.
        if (DevicePlatform.isVidda(this) && cecVolumeOsdEnabled && event.action == KeyEvent.ACTION_DOWN && ::systemOsdOverlay.isInitialized) {
            val arcActive = ::cecThermalMonitor.isInitialized && cecThermalMonitor.isArcActive
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> if (!arcActive) systemOsdOverlay.onRemoteVolumeKey(+1, false)
                KeyEvent.KEYCODE_VOLUME_DOWN -> if (!arcActive) systemOsdOverlay.onRemoteVolumeKey(-1, false)
                KeyEvent.KEYCODE_VOLUME_MUTE -> {
                    systemOsdOverlay.onRemoteVolumeKey(0, true)
                    if (arcActive) cecThermalMonitor.scheduleQuietPostSettleSync()
                }
            }
        } else if (DevicePlatform.isJmgo(this) && cecVolumeOsdEnabled && event.action == KeyEvent.ACTION_DOWN && ::systemOsdOverlay.isInitialized) {
            val cec = jmgoSoundbarCec
            if (cec != null && cec.isHdmiArcOutputConnected()) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_UP -> systemOsdOverlay.onRemoteVolumeKey(+1, false, preferArcFallback = true)
                    KeyEvent.KEYCODE_VOLUME_DOWN -> systemOsdOverlay.onRemoteVolumeKey(-1, false, preferArcFallback = true)
                    KeyEvent.KEYCODE_VOLUME_MUTE -> systemOsdOverlay.onRemoteVolumeKey(0, true, preferArcFallback = true)
                }
            }
        }

        return false
    }

    private fun handleHomeKey(event: KeyEvent) {
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    homeDown = true
                    homeLongFired = false
                    handler.removeCallbacks(homeLongRunnable)
                    if (homeLongAction != RemoteAction.NONE) {
                        handler.postDelayed(homeLongRunnable, LONG_PRESS_MS)
                    }
                }
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(homeLongRunnable)
                val wasLong = homeLongFired
                homeDown = false
                homeLongFired = false
                if (wasLong) return

                val now = SystemClock.uptimeMillis()
                if (homeDoubleAction != RemoteAction.NONE && now - lastHomeUpAt <= DOUBLE_PRESS_MS) {
                    pendingSingleHome?.let { handler.removeCallbacks(it) }
                    pendingSingleHome = null
                    lastHomeUpAt = 0L
                    executeRemoteAction(homeDoubleAction)
                } else {
                    lastHomeUpAt = now
                    val single = Runnable {
                        pendingSingleHome = null
                        openAetherHome(openSearch = false)
                    }
                    pendingSingleHome = single
                    handler.postDelayed(single, if (homeDoubleAction != RemoteAction.NONE) DOUBLE_PRESS_MS else 0L)
                }
            }
        }
    }

    private fun handleMicKey(event: KeyEvent) {
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    micDown = true
                    micLongFired = false
                    handler.removeCallbacks(micLongRunnable)
                    if (micLongAction != RemoteAction.NONE) {
                        handler.postDelayed(micLongRunnable, LONG_PRESS_MS)
                    }
                }
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(micLongRunnable)
                val wasLong = micLongFired
                micDown = false
                micLongFired = false
                if (!wasLong) {
                    val stillListening = voiceListeningActive &&
                        (SystemClock.elapsedRealtime() - voiceListeningUpdatedAt) < 20_000L
                    if (stillListening) {
                        // Second Mic press while Siri is listening -> "I'm done talking!"
                        RemoteBridge.sendVoiceStopListening(this)
                    } else if (micShortAction != RemoteAction.NONE) {
                        executeRemoteAction(micShortAction)
                    }
                }
            }
        }
    }

    /**
     * JMGO N5S Bluetooth remote uses hardware Push-To-Talk (PTT): the remote mic only streams PCM
     * while key 609 is physically held down. Always launch/restart recognition on ACTION_DOWN so
     * repeat presses never talk into a finished/stuck session, and notify release on ACTION_UP
     * (without calling Katniss's broken stopListening()).
     */
    private fun handleJmgoMicKey(event: KeyEvent) {
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    handler.removeCallbacks(jmgoMicStopRunnable)
                    jmgoMicDownAtMs = SystemClock.elapsedRealtime()
                    val action = if (micShortAction != RemoteAction.NONE) micShortAction else micLongAction
                    if (action != RemoteAction.NONE) {
                        executeRemoteAction(action)
                    }
                }
            }
            KeyEvent.ACTION_UP -> {
                val heldMs = if (jmgoMicDownAtMs > 0L) {
                    SystemClock.elapsedRealtime() - jmgoMicDownAtMs
                } else {
                    0L
                }
                jmgoMicDownAtMs = 0L
                if (heldMs >= JMGO_PTT_MIN_HOLD_MS) {
                    handler.removeCallbacks(jmgoMicStopRunnable)
                    handler.postDelayed(jmgoMicStopRunnable, JMGO_PTT_TAIL_MS)
                }
            }
        }
    }

    private fun handleMenuLongKey(event: KeyEvent): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    menuDown = true
                    menuLongFired = false
                    handler.removeCallbacks(menuLongRunnable)
                    handler.postDelayed(menuLongRunnable, LONG_PRESS_MS)
                }
                false
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(menuLongRunnable)
                val wasLong = menuLongFired
                menuDown = false
                menuLongFired = false
                wasLong
            }
            else -> false
        }
    }

    private fun matchesCustomButton(event: KeyEvent, binding: CustomButtonBinding): Boolean {
        if (binding.scanCode != 0 && event.scanCode == binding.scanCode) return true
        if (binding.keyCode != 0 && event.keyCode == binding.keyCode) return true
        return false
    }

    private fun resolveForegroundPackage(): String? {
        val activePkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!activePkg.isNullOrBlank() &&
            activePkg != packageName &&
            activePkg != "com.android.systemui" &&
            !activePkg.contains("inputmethod") &&
            !activePkg.contains("keyboard")
        ) {
            return activePkg
        }

        // Inspect live interactive application windows (ordered top-most first)
        val appWinPkg = runCatching {
            windows
                ?.asSequence()
                ?.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.sortedByDescending { it.layer }
                ?.mapNotNull { w ->
                    val root = w.root
                    val p = root?.packageName?.toString()
                    @Suppress("DEPRECATION")
                    runCatching { root?.recycle() }
                    p?.takeIf { it.isNotBlank() && it != "com.android.systemui" }
                }
                ?.firstOrNull { it != packageName }
        }.getOrNull()
        if (!appWinPkg.isNullOrBlank()) return appWinPkg

        if (activePkg == packageName) return packageName
        return recentTracker.foregroundPackage
    }

    private fun launchVoiceOverlayAsync(mode: String) {
        val fgPkg = resolveForegroundPackage()
        voiceLaunchJob?.cancel()
        voiceLaunchJob = scope.launch {
            val hasEditable = if (::searchTypers.isInitialized) {
                withTimeoutOrNull(250L) {
                    withContext(Dispatchers.Default) {
                        runCatching { searchTypers.hasFocusedEditableField() }.getOrDefault(false)
                    }
                } ?: false
            } else {
                false
            }
            if (screenWentOff || inSystemSensitiveUi || remoteServiceDisabledByUser) return@launch
            VoiceOverlayActivity.launch(
                context = this@AetherAccessibilityService,
                mode = mode,
                foregroundPkg = fgPkg,
                hasEditable = hasEditable,
            )
        }
    }

    private fun executeRemoteAction(action: RemoteAction) {
        when (action) {
            RemoteAction.NONE -> Unit
            RemoteAction.VOICE_COMMAND -> launchVoiceOverlayAsync(VoiceOverlayActivity.MODE_COMMAND)
            RemoteAction.VOICE_IN_APP -> launchVoiceOverlayAsync(VoiceOverlayActivity.MODE_IN_APP)
            RemoteAction.CONTROL_CENTER -> openGlobalControlCenter()
            RemoteAction.APP_SWITCHER -> openAppSwitcher()
            RemoteAction.QUICK_SEARCH -> openAetherHome(openSearch = true)
            RemoteAction.SLEEP_TIMER -> {
                if (::sleepWatcher.isInitialized) {
                    sleepWatcher.cycleSleepTimerQuick()
                }
            }
            RemoteAction.SCREENSAVER -> {
                openAetherHome(openSearch = false, startScreensaver = true)
            }
            RemoteAction.SLEEP_PROJECTOR -> {
                if (DevicePlatform.isVidda(this)) {
                    scope.launch { localAdb.sleepProjector() }
                }
            }
            RemoteAction.CLOSE_ALL_APPS -> {
                val recents = recentTracker.list()
                val isVidda = DevicePlatform.isVidda(this)
                scope.launch {
                    recents.forEach { pkg ->
                        if (pkg != packageName) {
                            recentTracker.forget(pkg)
                            if (isVidda) localAdb.forceStopPackage(pkg)
                        }
                    }
                }
            }
            RemoteAction.PLAY_PAUSE -> {
                if (::nowPlayingMonitor.isInitialized) nowPlayingMonitor.playPause()
            }
            RemoteAction.MUTE -> {
                volumeController.toggleMute()
            }
            RemoteAction.STOCK_LAUNCHER -> {
                launchPackage(if (DevicePlatform.isJmgo(this)) "com.jmgo.launcher" else "com.jamdeo.tv.vod")
            }
        }
    }

    private fun handleVoiceSystemCommand(cmd: String, argInt: Int) {
        when (cmd) {
            "home" -> openAetherHome(openSearch = false)
            "control_center" -> openGlobalControlCenter()
            "app_switcher" -> openAppSwitcher()
            "screensaver" -> openAetherHome(openSearch = false, startScreensaver = true)
            "sleep_projector" -> if (DevicePlatform.isVidda(this)) scope.launch { localAdb.sleepProjector() }
            "mute" -> {
                volumeController.toggleMute()
            }
            "volume_step" -> {
                val steps = argInt.coerceIn(-8, 8)
                val dir = if (steps >= 0) +1 else -1
                repeat(kotlin.math.abs(steps)) { volumeController.stepVolume(dir) }
            }
            "play_pause" -> {
                if (::nowPlayingMonitor.isInitialized) nowPlayingMonitor.playPause()
            }
            "skip_next" -> {
                if (::nowPlayingMonitor.isInitialized) nowPlayingMonitor.skipNext()
            }
            "sleep_timer" -> {
                if (::sleepWatcher.isInitialized) {
                    val endsAt = if (argInt <= 0) 0L else System.currentTimeMillis() + argInt * 60_000L
                    sleepWatcher.setSleepTimerEndsAt(endsAt)
                }
            }
        }
    }

    fun openAppSwitcher() {
        controlCenterOverlay.hide()
        val recents = recentTracker.list()
        val front = recentTracker.foregroundPackage
        val initialIdx = if (recents.size > 1 && recents.firstOrNull() == front) 1 else 0
        switcherOverlay.show(recents, initialIdx)
    }

    fun openGlobalControlCenter() {
        switcherOverlay.hide()
        controlCenterJob?.cancel()
        controlCenterJob = scope.launch {
            val inputs = withContext(Dispatchers.IO) {
                runCatching { inputController.listInputs() }.getOrDefault(emptyList())
            }
            if (screenWentOff || inSystemSensitiveUi || remoteServiceDisabledByUser || switcherOverlay.isShowing) {
                return@launch
            }
            controlCenterOverlay.show(inputs)
        }
    }

    private var strVideoReleaseJob: Job? = null

    /**
     * After Hisense STR wake, `BootTVService` / `LiveTvActivity` often initializes the last HDMI
     * source (`MI_DISP win[0]`) 0.5-2.5s after ACTION_SCREEN_ON. Release it cleanly back to the
     * Android source if the user is not intentionally inside LiveTvActivity.
     */
    private fun scheduleStrVideoRelease() {
        if (!::inputController.isInitialized) return
        strVideoReleaseJob?.cancel()
        strVideoReleaseJob = scope.launch {
            delay(600L)
            if (screenWentOff) return@launch
            if (resolveForegroundPackage() != "com.jamdeo.tv.livetv") {
                inputController.releaseTvOutputForAndroid(force = true)
            }
            delay(2_400L)
            if (screenWentOff) return@launch
            if (resolveForegroundPackage() != "com.jamdeo.tv.livetv") {
                inputController.releaseTvOutputForAndroid(force = false)
            }
        }
    }

    private fun openAetherHome(openSearch: Boolean, startScreensaver: Boolean = false) {
        if (::inputController.isInitialized) {
            scope.launch { inputController.releaseTvOutputForAndroid(force = false) }
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            if (openSearch) putExtra(EXTRA_OPEN_SEARCH, true)
            if (startScreensaver) putExtra(EXTRA_START_SCREENSAVER, true)
            if (!openSearch && !startScreensaver) putExtra(EXTRA_RETURN_HOME, true)
        }
        runCatching { startActivity(intent) }
    }

    private fun launchPackage(packageName: String) {
        val pm = packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
            ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
    }

    private fun launchNetflixWithIntro(activityName: String) {
        val pkg = "top.rootu.lampa"
        val doLaunch = {
            if (activityName.isNotBlank()) {
                ViddaShortcuts.launchApp(this, pkg, activityName)
            } else {
                launchPackage(pkg)
            }
            Unit
        }
        if (!::netflixIntroOverlay.isInitialized) {
            doLaunch()
            return
        }
        scope.launch {
            val isWarm = hasLiveActivity(pkg)
            if (isWarm) {
                doLaunch()
            } else {
                netflixIntroOverlay.playAndLaunch(onLaunchApp = doLaunch)
            }
        }
    }

    /**
     * Distinguishes a warm resume (user pressed HOME while Lampa stayed alive in a task)
     * from a cold launch (either process dead OR user exited Lampa via Back/Exit so
     * MainActivity finished while Android kept the empty Linux process cached in RAM).
     */
    private suspend fun hasLiveActivity(pkg: String): Boolean {
        if (::localAdb.isInitialized) {
            val res = withTimeoutOrNull(750L) {
                localAdb.shell(
                    "dumpsys activity activities | grep -F \"$pkg/\"; true",
                    offerKey = false,
                    timeoutMillis = 700,
                )
            }
            if (res is AdbShellResult.Ok) {
                val live = res.output.lineSequence().any { line ->
                    line.contains("Hist") &&
                        line.contains("ActivityRecord{") &&
                        line.contains("$pkg/") &&
                        !line.contains(" f}}")
                }
                android.util.Log.i("AetherNetflixIntro", "hasLiveActivity($pkg)=$live (via dumpsys)")
                return live
            }
            android.util.Log.w("AetherNetflixIntro", "hasLiveActivity($pkg) adb unavailable: $res")
        }
        return false
    }

    private fun isHomeKey(event: KeyEvent): Boolean =
        if (DevicePlatform.isJmgo(this)) {
            event.keyCode == KeyEvent.KEYCODE_HOME
        } else {
            event.scanCode == SCAN_HOME || event.keyCode == KeyEvent.KEYCODE_F12
        }

    private fun isMicKey(event: KeyEvent): Boolean =
        if (DevicePlatform.isJmgo(this)) {
            event.keyCode == KEYCODE_JMGO_VOICE
        } else {
            event.scanCode == SCAN_MIC || event.keyCode == KEYCODE_HISENSE_VOICE
        }

    private fun isStockViddaLauncher(pkg: String, cls: String): Boolean = when (pkg) {
        "com.jamdeo.tv.vod", "com.oversea.aslauncher" -> true
        "com.keylab.speech.view.vidaa", "com.hisense.widget.pro" ->
            cls == "com.ju.secondscreen.HomeActivity"
        else -> false
    }

    private fun pushRemoteStateToUi() {
        val endsAt = if (::sleepWatcher.isInitialized) sleepWatcher.sleepEndsAtMs else 0L
        RemoteBridge.broadcastRemoteState(this, ViddaTelemetryHub.state.value, endsAt)
    }

    fun reloadAllPreferences() {
        val json = readPrefsJson()
        openOnPowerOn = json?.optBoolean("openOnPowerOn", true) ?: true
        remoteServiceDisabledByUser = json?.optBoolean("remoteServiceDisabledByUser", false) ?: false
        jmgoOverrideLauncher = json?.optBoolean("jmgoOverrideLauncher", false) ?: false
        jmgoSettingsTranslateEnabled = json?.optBoolean("jmgoSettingsTranslateEnabled", true) ?: true
        excludedKeyPackages = buildSet {
            val arr = json?.optJSONArray("excludedKeyPackages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i)
                    if (s.isNotBlank()) add(s)
                }
            }
        }

        val disabledForPlatform = if (DevicePlatform.isJmgo(this)) {
            !jmgoOverrideLauncher
        } else {
            remoteServiceDisabledByUser
        }

        if (disabledForPlatform) {
            resetKeyGestureState()
            controlCenterJob?.cancel()
            voiceLaunchJob?.cancel()
            setKeyFilterEnabled(false)
            if (::switcherOverlay.isInitialized) switcherOverlay.hide()
            if (::controlCenterOverlay.isInitialized) controlCenterOverlay.hide()
            if (::systemOsdOverlay.isInitialized) systemOsdOverlay.hideAll()
            jmgoSettingsTracker?.setEnabled(false)
            jmgoSoundbarCec?.configure(false)
            if (DevicePlatform.isJmgo(this)) {
                JmgoVoiceAssistantGuard.syncSuppressionAsync(this, suppress = false)
            }
            if (::cecThermalMonitor.isInitialized) cecThermalMonitor.configure(false, false)
            if (::sleepWatcher.isInitialized) sleepWatcher.configureAutoSleep(0)
            AetherHealJob.cancelAll(this)
            runCatching { disableSelf() }
            return
        }

        cecVolumeOsdEnabled = json?.optBoolean("cecVolumeOsdEnabled", true) ?: true
        thermalHudEnabled = json?.optBoolean("thermalHudEnabled", false) ?: false
        thermalHudPositionId = json?.optString("thermalHudPositionId", ThermalHudPosition.TOP_CENTER.id)
            ?.takeIf { it.isNotBlank() }
            ?: ThermalHudPosition.TOP_CENTER.id
        val autoSleepMin = json?.optInt("autoSleepMinutes", 0) ?: 0

        homeDoubleAction = RemoteAction.byId(json?.optString("homeDoubleActionId", RemoteAction.APP_SWITCHER.id) ?: RemoteAction.APP_SWITCHER.id)
        homeLongAction = RemoteAction.byId(json?.optString("homeLongActionId", RemoteAction.CONTROL_CENTER.id) ?: RemoteAction.CONTROL_CENTER.id)
        micShortAction = RemoteAction.byId(json?.optString("micShortActionId", RemoteAction.VOICE_COMMAND.id) ?: RemoteAction.VOICE_COMMAND.id)
        micLongAction = RemoteAction.byId(json?.optString("micLongActionId", RemoteAction.VOICE_IN_APP.id) ?: RemoteAction.VOICE_IN_APP.id)
        menuLongAction = RemoteAction.byId(json?.optString("menuLongActionId", RemoteAction.CONTROL_CENTER.id) ?: RemoteAction.CONTROL_CENTER.id)
        menuOnlyInLauncher = json?.optBoolean("menuOnlyInLauncher", true) ?: true

        val parsedCustomList = buildList {
            val arr = json?.optJSONArray("customButtons")
            if (arr != null && arr.length() > 0) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val kc = obj.optInt("keyCode", 0)
                    val sc = obj.optInt("scanCode", 0)
                    if (kc == 0 && sc == 0) continue
                    add(
                        CustomButtonBinding(
                            keyCode = kc,
                            scanCode = sc,
                            label = obj.optString("label", ""),
                            actionId = obj.optString("actionId", RemoteAction.NONE.id),
                            launcherOnly = obj.optBoolean("launcherOnly", false),
                        ),
                    )
                }
            } else {
                json?.optJSONObject("customButton")?.let { obj ->
                    val kc = obj.optInt("keyCode", 0)
                    val sc = obj.optInt("scanCode", 0)
                    if (kc != 0 || sc != 0) {
                        add(
                            CustomButtonBinding(
                                keyCode = kc,
                                scanCode = sc,
                                label = obj.optString("label", ""),
                                actionId = obj.optString("actionId", RemoteAction.NONE.id),
                                launcherOnly = obj.optBoolean("launcherOnly", false),
                            ),
                        )
                    }
                }
            }
        }
        customBindings = parsedCustomList

        if (::cecThermalMonitor.isInitialized) {
            if (DevicePlatform.isVidda(this)) {
                cecThermalMonitor.configure(cecVolumeOsdEnabled, thermalHudEnabled)
            } else {
                cecThermalMonitor.configure(false, false)
            }
        }
        if (DevicePlatform.isJmgo(this)) {
            jmgoSoundbarCec?.configure(cecVolumeOsdEnabled)
            JmgoVoiceAssistantGuard.syncSuppressionAsync(this, suppress = jmgoOverrideLauncher)
        }
        if (::sleepWatcher.isInitialized) {
            sleepWatcher.configureAutoSleep(if (DevicePlatform.isVidda(this)) autoSleepMin else 0)
        }
        if (::systemOsdOverlay.isInitialized) {
            if (DevicePlatform.isVidda(this)) {
                systemOsdOverlay.updateThermalHud(thermalHudEnabled, ViddaTelemetryHub.state.value, thermalHudPositionId)
            } else {
                systemOsdOverlay.hideAll()
            }
        }
        jmgoSettingsTracker?.setEnabled(DevicePlatform.isJmgo(this) && jmgoSettingsTranslateEnabled)
        pushRemoteStateToUi()
    }

    private var duplicateGuardJob: Job? = null

    /**
     * Guards against two Android 11 AccessibilityManagerService bugs that stall KeyEventDispatcher
     * by 500ms per key event and cause runaway D-pad repeats:
     * 1. Duplicate connections in `Bound services` (count > 1).
     * 2. Zombie entry in `Crashed services` alongside a live `Bound services` entry (happens after
     *    Hisense STR sleep kills `:remote`, leaving KeyEventDispatcher broken even when bound count == 1).
     *
     * Fixes both cleanly via AccessibilityHealer.rebindCleanly() (OFF -> 2.5s -> ON), never calling
     * Process.killProcess() which itself puts the service into `Crashed services`.
     */
    private fun scheduleDuplicateBindingGuard(delaysMs: LongArray = longArrayOf(4_000L, 12_000L)) {
        if (!DevicePlatform.isVidda(this)) return
        duplicateGuardJob?.cancel()
        duplicateGuardJob = scope.launch {
            var elapsed = 0L
            for ((idx, targetMs) in delaysMs.withIndex()) {
                val wait = (targetMs - elapsed).coerceAtLeast(0L)
                if (wait > 0L) delay(wait)
                elapsed = targetMs
                if (remoteServiceDisabledByUser) return@launch
                val bindingCount = RemoteBridge.countAetherAccessibilityBindings(this@AetherAccessibilityService)
                if (bindingCount > 1) {
                    triggerDuplicateBindingSelfHeal(reason = "bound_count_$bindingCount")
                    return@launch
                }
                // On the final check (or immediate check), inspect dumpsys accessibility to also catch
                // the Android 11 `Crashed services` + `Bound services == 1` 500ms stall state.
                if (idx == delaysMs.lastIndex) {
                    val health = AccessibilityHealer.checkDumpsysHealth(this@AetherAccessibilityService)
                    if (health != null && health.needsCleanRebind) {
                        val reason = if (health.inCrashedServices) {
                            "crashed_services_present"
                        } else {
                            "dumpsys_bound_${health.boundAetherCount}"
                        }
                        triggerDuplicateBindingSelfHeal(reason = reason)
                        return@launch
                    }
                }
            }
        }
    }

    private fun triggerDuplicateBindingSelfHeal(reason: String) {
        if (!DevicePlatform.isVidda(this)) return
        if (remoteServiceDisabledByUser) return
        scope.launch {
            AccessibilityHealer.rebindCleanly(this@AetherAccessibilityService, reason)
        }
    }

    private fun readPrefsJson(): JSONObject? = runCatching {
        val f = File(filesDir, "aether_prefs.json")
        if (f.isFile) JSONObject(f.readText()) else null
    }.getOrNull()

    private fun isOpenOnPowerOnEnabled(): Boolean =
        readPrefsJson()?.optBoolean("openOnPowerOn", true) ?: true

    private fun readExcludedKeyPackages(): Set<String> {
        val arr = readPrefsJson()?.optJSONArray("excludedKeyPackages") ?: return emptySet()
        return buildSet {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank()) add(s)
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_SEARCH = "aether_open_search"
        const val EXTRA_SEARCH_QUERY = "aether_search_query"
        const val EXTRA_START_SCREENSAVER = "aether_start_screensaver"
        const val EXTRA_RETURN_HOME = "aether_return_home"
        private const val SCAN_HOME = 102
        private const val SCAN_MIC = 166
        private const val KEYCODE_HISENSE_VOICE = 4381
        private const val KEYCODE_JMGO_VOICE = 609
        private const val DOUBLE_PRESS_MS = 320L
        private const val LONG_PRESS_MS = 480L
        private const val JMGO_PTT_MIN_HOLD_MS = 450L
        private const val JMGO_PTT_TAIL_MS = 100L

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var instance: AetherAccessibilityService? = null
            private set
    }
}
