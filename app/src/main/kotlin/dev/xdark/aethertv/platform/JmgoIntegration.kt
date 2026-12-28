package dev.xdark.aethertv.platform

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import dev.xdark.aethertv.MainActivity
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.model.InputStatus
import dev.xdark.aethertv.vidda.AetherAccessibilityService
import dev.xdark.aethertv.vidda.AdbShellResult
import dev.xdark.aethertv.vidda.LocalAdbClient
import dev.xdark.aethertv.vidda.RemoteBridge
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Native JMGO Bonfire OS Accessibility toggle via com.jmgo.hippo's system broadcast
 * (`action.jmgo.request.accessibility.service`). Works without ADB or root and strictly
 * toggles only Aether TV's service without touching JMGO Settings+ or system services.
 */
object JmgoAccessibilityController {
    private const val TAG = "AetherJmgo"
    private const val REQUEST_ACTION = "action.jmgo.request.accessibility.service"
    private const val EXTRA_COMPONENT = "compontentNameStr"
    private const val EXTRA_ENABLED = "enabled"
    private const val REBIND_COOLDOWN_MS = 12_000L
    private const val REBIND_TS_FILE = "aether_jmgo_rebind.ts"
    private const val REBIND_DISABLE_SETTLE_MS = 1_100L
    private const val REBIND_BIND_WAIT_MS = 4_000L
    private const val REBIND_POLL_STEP_MS = 250L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rebindMutex = Mutex()

    fun serviceComponent(context: Context): String =
        "${context.packageName}/${AetherAccessibilityService::class.java.name}"

    fun isEnabled(context: Context): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val full = serviceComponent(context)
        val short = "${context.packageName}/.vidda.AetherAccessibilityService"
        enabled.split(':').map { it.trim() }.any { it == full || it == short }
    }.getOrDefault(false)

    /** True only when AccessibilityManagerService actually has AetherAccessibilityService bound/enabled in RAM. */
    fun isActuallyBound(context: Context): Boolean =
        RemoteBridge.isAccessibilityEnabledInSystem(context.applicationContext)

    fun isLauncherOverrideEnabled(context: Context): Boolean =
        readPrefsJson(context)?.optBoolean("jmgoOverrideLauncher", false) ?: false

    fun isCecVolumeOsdEnabled(context: Context): Boolean =
        readPrefsJson(context)?.optBoolean("cecVolumeOsdEnabled", true) ?: true

    fun isOpenOnPowerOnEnabled(context: Context): Boolean =
        readPrefsJson(context)?.optBoolean("openOnPowerOn", true) ?: true

    private fun readPrefsJson(context: Context): JSONObject? = runCatching {
        val f = File(context.applicationContext.filesDir, "aether_prefs.json")
        if (f.isFile) JSONObject(f.readText()) else null
    }.getOrNull()

    fun setEnabled(context: Context, enabled: Boolean): Boolean = runCatching {
        val intent = Intent(REQUEST_ACTION).apply {
            putExtra(EXTRA_COMPONENT, serviceComponent(context))
            putExtra(EXTRA_ENABLED, enabled)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        context.sendBroadcast(intent)
        Log.i(TAG, "Requested JMGO accessibility service enabled=$enabled")
        true
    }.onFailure { err ->
        Log.w(TAG, "Failed to request JMGO accessibility service state=$enabled", err)
    }.getOrDefault(false)

    /**
     * Ensures AetherAccessibilityService is actually bound in AccessibilityManagerService on JMGO.
     * After STR sleep, `StrKillProcessUtils` can kill `:remote` while leaving its component string
     * inside `Settings.Secure.enabled_accessibility_services` (stale entry). Performing a clean
     * `false -> delay -> true` toggle through `com.jmgo.hippo` (UID 1000) rebinds the service
     * reliably without ADB or root and without hitting JMGO SettingsProvider restrictions.
     */
    suspend fun ensureBoundSuspend(context: Context, forceRebind: Boolean = false): Boolean {
        val appCtx = context.applicationContext
        return rebindMutex.withLock {
            if (!forceRebind && isActuallyBound(appCtx)) {
                return@withLock true
            }
            if (!forceRebind && isRebindInCooldown(appCtx)) {
                return@withLock isActuallyBound(appCtx)
            }
            markRebindAttempted(appCtx)

            val listedInSettings = isEnabled(appCtx)
            if (listedInSettings || forceRebind) {
                Log.i(TAG, "JMGO accessibility stale/unbound (listed=$listedInSettings, force=$forceRebind); toggling off->on via hippo")
                setEnabled(appCtx, false)
                delay(REBIND_DISABLE_SETTLE_MS)
            }
            setEnabled(appCtx, true)

            val deadline = SystemClock.elapsedRealtime() + REBIND_BIND_WAIT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                delay(REBIND_POLL_STEP_MS)
                if (isActuallyBound(appCtx)) {
                    Log.i(TAG, "JMGO accessibility service rebound and active")
                    return@withLock true
                }
            }
            val bound = isActuallyBound(appCtx)
            Log.w(TAG, "JMGO accessibility rebind finished; bound=$bound")
            bound
        }
    }

    fun ensureBoundAsync(context: Context, delayMs: Long = 0L, forceRebind: Boolean = false) {
        val appCtx = context.applicationContext
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!forceRebind && !isLauncherOverrideEnabled(appCtx)) return@launch
            ensureBoundSuspend(appCtx, forceRebind = forceRebind)
        }
    }

    fun syncState(context: Context, wantEnabled: Boolean) {
        val appCtx = context.applicationContext
        if (wantEnabled) {
            if (!isActuallyBound(appCtx)) {
                ensureBoundAsync(appCtx)
            }
        } else if (isEnabled(appCtx) || isActuallyBound(appCtx)) {
            setEnabled(appCtx, false)
        }
    }

    private fun isRebindInCooldown(context: Context): Boolean {
        val f = File(context.applicationContext.filesDir, REBIND_TS_FILE)
        val last = runCatching { if (f.isFile) f.readText().trim().toLongOrNull() else null }.getOrNull() ?: return false
        val elapsed = System.currentTimeMillis() - last
        return elapsed in 0L until REBIND_COOLDOWN_MS
    }

    private fun markRebindAttempted(context: Context) {
        val f = File(context.applicationContext.filesDir, REBIND_TS_FILE)
        runCatching { f.writeText(System.currentTimeMillis().toString()) }
    }
}

/**
 * Prevents JMGO's stock Chinese voice assistant (`com.jmgo.ai.voice`) from popping over Aether's
 * VoiceOverlayActivity and stealing Bluetooth remote mic PCM when keyCode 609 is held.
 *
 * Reversible system-level suppression via LocalAdbClient when Aether launcher override is enabled:
 * - `pm suspend --user 0 com.jmgo.ai.voice`: blocks `AiUserManualActivity` (Chinese voice help/settings)
 *   from launching even on short (<500ms) key 609 clicks.
 * - `cmd appops set com.jmgo.ai.voice SYSTEM_ALERT_WINDOW/RECORD_AUDIO/TAKE_AUDIO_FOCUS ignore`:
 *   blocks the overlay dialog and prevents stealing Bluetooth mic PCM without crashing the system-UID process.
 * NOTE: Never send synthetic `NEAR_STOP` broadcasts — `VoiceActionHandler.handleNearStopAction` treats
 * any `<500ms` delta after `NEAR_START` as a short click and explicitly launches `AiUserManualActivity`.
 */
object JmgoVoiceAssistantGuard {
    private const val TAG = "AetherJmgoVoice"
    const val AI_VOICE_PACKAGE = "com.jmgo.ai.voice"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile
    private var lastAppliedSuppress: Boolean? = null
    @Volatile
    private var lastAppliedAtMs: Long = 0L

    internal fun buildAppOpsCommand(suppress: Boolean): String {
        val mode = if (suppress) "ignore" else "default"
        val suspendCmd = if (suppress) {
            "pm suspend --user 0 $AI_VOICE_PACKAGE"
        } else {
            "pm unsuspend --user 0 $AI_VOICE_PACKAGE"
        }
        return "$suspendCmd; " +
            "cmd appops set $AI_VOICE_PACKAGE SYSTEM_ALERT_WINDOW $mode; " +
            "cmd appops set $AI_VOICE_PACKAGE RECORD_AUDIO $mode; " +
            "cmd appops set $AI_VOICE_PACKAGE TAKE_AUDIO_FOCUS $mode"
    }

    suspend fun syncSuppressionSuspend(context: Context, suppress: Boolean, force: Boolean = false): Boolean {
        val appCtx = context.applicationContext
        if (!DevicePlatform.isJmgo(appCtx)) return false
        return mutex.withLock {
            val now = SystemClock.elapsedRealtime()
            if (!force && lastAppliedSuppress == suppress && now - lastAppliedAtMs < 60_000L) {
                return@withLock true
            }
            val res = LocalAdbClient(appCtx).shell(
                command = buildAppOpsCommand(suppress),
                offerKey = false,
                timeoutMillis = 3_500,
            )
            val ok = res is AdbShellResult.Ok
            if (ok) {
                lastAppliedSuppress = suppress
                lastAppliedAtMs = now
                Log.i(TAG, "Synced JMGO stock voice assistant suppression=$suppress")
            } else {
                Log.w(TAG, "Failed to sync JMGO voice suppression=$suppress -> $res")
            }
            ok
        }
    }

    fun syncSuppressionAsync(context: Context, suppress: Boolean, force: Boolean = false) {
        val appCtx = context.applicationContext
        scope.launch { syncSuppressionSuspend(appCtx, suppress = suppress, force = force) }
    }
}

/**
 * Main-process STR sleep/wake watchdog for JMGO projectors.
 *
 * On JMGO Bonfire OS (Android 14), the main process hosting AetherNotificationListener and
 * AetherKeyboardService survives 12h+ STR sleep intact even when `StrKillProcessUtils` kills or
 * unbinds the `:remote` AccessibilityService process. Registering this guard in the main process
 * guarantees:
 * - Immediate CEC Standby to the ARC soundbar on sleep before HdmiControlService disables CEC.
 * - Automatic AccessibilityService rebind + CEC Wake + stock AI voice suppression right on wake,
 *   before the user presses Home, Volume, or Mic.
 */
object JmgoStrLifecycleGuard {
    private const val TAG = "AetherJmgoStr"
    private val installed = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var wakeJob: Job? = null
    @Volatile
    private var sawSleep = false
    @Volatile
    private var lastHomeLaunchAtMs = 0L

    fun install(context: Context) {
        val appCtx = context.applicationContext
        if (!DevicePlatform.isJmgo(appCtx)) return
        if (!installed.compareAndSet(false, true)) return

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF,
                    JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_OFF -> {
                        sawSleep = true
                        wakeJob?.cancel()
                        if (JmgoAccessibilityController.isCecVolumeOsdEnabled(appCtx)) {
                            scope.launch {
                                JmgoSoundbarCecController.sendStandbyOnce(appCtx)
                            }
                        }
                    }
                    Intent.ACTION_SCREEN_ON,
                    JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_ON -> {
                        val wasSleeping = sawSleep
                        sawSleep = false
                        scheduleWakeRecovery(appCtx, openHomeIfEnabled = wasSleeping)
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_OFF)
            addAction(JmgoSoundbarCecController.ACTION_JMGO_STR_SCREEN_ON)
        }
        runCatching {
            ContextCompat.registerReceiver(appCtx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            Log.i(TAG, "Installed JMGO main-process STR lifecycle guard")
        }.onFailure { err ->
            installed.set(false)
            Log.w(TAG, "Failed to register JMGO STR lifecycle guard", err)
        }
    }

    private fun scheduleWakeRecovery(appCtx: Context, openHomeIfEnabled: Boolean) {
        wakeJob?.cancel()
        wakeJob = scope.launch {
            val cecEnabled = JmgoAccessibilityController.isCecVolumeOsdEnabled(appCtx)
            val overrideEnabled = JmgoAccessibilityController.isLauncherOverrideEnabled(appCtx)
            if (cecEnabled) {
                launch { JmgoSoundbarCecController.sendWakeOnce(appCtx) }
            }
            if (overrideEnabled) {
                delay(1_200L)
                val bound = JmgoAccessibilityController.ensureBoundSuspend(appCtx)
                JmgoVoiceAssistantGuard.syncSuppressionSuspend(appCtx, suppress = true, force = true)
                if (openHomeIfEnabled && JmgoAccessibilityController.isOpenOnPowerOnEnabled(appCtx)) {
                    launchHomeDebounced(appCtx)
                }
                if (!bound) {
                    delay(3_500L)
                    JmgoAccessibilityController.ensureBoundSuspend(appCtx, forceRebind = true)
                }
            }
        }
    }

    private fun launchHomeDebounced(appCtx: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHomeLaunchAtMs < 6_000L) return
        lastHomeLaunchAtMs = now
        runCatching {
            val launch = Intent(appCtx, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                putExtra(AetherAccessibilityService.EXTRA_RETURN_HOME, true)
            }
            appCtx.startActivity(launch)
        }
    }
}

/**
 * Native JMGO HDMI input controller using the firmware's `jmgomiddle-01` OEM Binder
 * (`IJmGOSystemService` -> `IJmGOTvSettingService`), with fallback to `com.jmgo.tv/.TvActivity`.
 * Zero root and zero ADB required.
 */
object JmgoHdmiController {
    private const val TAG = "AetherJmgoHdmi"
    private const val SERVICE_NAME = "jmgomiddle-01"
    private const val SYS_DESCRIPTOR = "com.jmgo.middleware.service.IJmGOSystemService"
    private const val TV_DESCRIPTOR = "com.jmgo.middleware.tv.IJmGOTvSettingService"

    const val ID_HDMI1 = "jmgo_hdmi_1"
    const val ID_HDMI2 = "jmgo_hdmi_2"
    const val ID_AV = "jmgo_av"
    const val ID_VGA = "jmgo_vga"

    @Volatile
    private var cachedTvSettingBinder: IBinder? = null

    fun listInputs(): List<InputSource> {
        val hdmiCount = readSysPropInt("jmgo.srcCount.hdmi", 2).coerceIn(0, 2)
        val avCount = readSysPropInt("jmgo.srcCount.av", 0).coerceIn(0, 1)
        val vgaCount = readSysPropInt("jmgo.srcCount.vga", 0).coerceIn(0, 1)

        return buildList {
            if (hdmiCount >= 1) {
                add(InputSource(id = ID_HDMI1, name = "HDMI 1", status = InputStatus.Unknown, isActive = false))
            }
            if (hdmiCount >= 2) {
                add(InputSource(id = ID_HDMI2, name = "HDMI 2", status = InputStatus.Unknown, isActive = false))
            }
            if (avCount >= 1) {
                add(InputSource(id = ID_AV, name = "AV", status = InputStatus.Unknown, isActive = false))
            }
            if (vgaCount >= 1) {
                add(InputSource(id = ID_VGA, name = "VGA", status = InputStatus.Unknown, isActive = false))
            }
        }
    }

    fun openInput(context: Context, id: String): Boolean {
        val (binderCode, extraName) = when (id) {
            ID_HDMI1 -> 1 to "HDMI1"
            ID_HDMI2 -> 4 to "HDMI2"
            ID_AV -> 2 to "AV"
            ID_VGA -> 3 to "VGA"
            else -> return false
        }

        if (setInputSourceViaBinder(binderCode)) {
            Log.i(TAG, "Switched JMGO input via OEM Binder: $extraName")
            return true
        }

        return runCatching {
            val intent = Intent().apply {
                component = ComponentName("com.jmgo.tv", "com.jmgo.tv.TvActivity")
                putExtra("inputSrc", extraName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Log.i(TAG, "Switched JMGO input via TvActivity fallback: $extraName")
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed to switch JMGO input $extraName", err)
        }.getOrDefault(false)
    }

    private fun getTvSettingService(): IBinder? {
        cachedTvSettingBinder?.takeIf { it.isBinderAlive }?.let { return it }
        return runCatching {
            val sm = Class.forName("android.os.ServiceManager")
            val getService = sm.getDeclaredMethod("getService", String::class.java).apply { isAccessible = true }
            val middle = getService.invoke(null, SERVICE_NAME) as? IBinder ?: return null
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(SYS_DESCRIPTOR)
                if (!middle.transact(1, data, reply, 0)) return null
                reply.readException()
                val tvBinder = reply.readStrongBinder()
                cachedTvSettingBinder = tvBinder
                tvBinder
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.onFailure { err ->
            Log.w(TAG, "JMGO OEM TV-setting service unavailable", err)
        }.getOrNull()
    }

    private fun setInputSourceViaBinder(sourceCode: Int): Boolean {
        val tvBinder = getTvSettingService() ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(TV_DESCRIPTOR)
            data.writeInt(2)
            data.writeInt(sourceCode)
            data.writeInt(-1)
            if (!tvBinder.transact(1, data, reply, 0)) return false
            reply.readException()
            reply.readInt() != 0
        } catch (t: Throwable) {
            cachedTvSettingBinder = null
            Log.w(TAG, "JMGO OEM Binder input switch failed", t)
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun readSysPropInt(key: String, defaultValue: Int): Int = runCatching {
        val sp = Class.forName("android.os.SystemProperties")
        val getInt = sp.getDeclaredMethod("getInt", String::class.java, Int::class.javaPrimitiveType)
        getInt.invoke(null, key, defaultValue) as Int
    }.getOrDefault(defaultValue)
}
