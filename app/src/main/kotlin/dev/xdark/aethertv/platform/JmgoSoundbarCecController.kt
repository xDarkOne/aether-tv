package dev.xdark.aethertv.platform

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import dev.xdark.aethertv.vidda.AdbShellResult
import dev.xdark.aethertv.vidda.LocalAdbClient
import dev.xdark.aethertv.vidda.ViddaTelemetryHub
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android 14 / JMGO HDMI-CEC Soundbar Controller (LA 0x05):
 * 1. Streams `logcat -T 1 -s HDMI:D` over LocalAdbClient (supports both TCP 5555 and Android 14 STLS TLSv1.3)
 *    to react with <20ms latency to every `<Report Audio Status> 50:7A:<hex>` from the soundbar —
 *    even though PhoneWindowManager intercepts Volume keys before AccessibilityService.
 * 2. Sends CEC `<Standby> 05:36` (`powerOffRemoteDevice`) when the projector enters STR/screen sleep.
 * 3. Sends CEC `<Power On> 05:44:6D` (`powerOnRemoteDevice`) + `cmd hdmi_control setsam on`
 *    (`<System Audio Mode Request> 05:70:00:00`) when the projector wakes from sleep.
 */
class JmgoSoundbarCecController(
    private val context: Context,
    private val localAdb: LocalAdbClient,
    private val scope: CoroutineScope,
    private val onCecAudioSynced: (volume: Int, muted: Boolean, silent: Boolean) -> Unit,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val streamAlive = AtomicBoolean(false)
    private var streamJob: Job? = null
    private var wakeSyncJob: Job? = null
    private var sleepSyncJob: Job? = null

    @Volatile
    private var enabledFlag: Boolean = true

    @Volatile
    private var screenOff: Boolean = false

    @Volatile
    var isArcActive: Boolean = false
        private set

    @Volatile
    private var lastSleepCommandAtMs: Long = 0L

    @Volatile
    private var lastWakeCommandAtMs: Long = 0L

    private val txPowerOffRemoteDevice: Int by lazy {
        resolveHdmiStubTransaction("TRANSACTION_powerOffRemoteDevice", FALLBACK_TX_POWER_OFF_REMOTE)
    }
    private val txPowerOnRemoteDevice: Int by lazy {
        resolveHdmiStubTransaction("TRANSACTION_powerOnRemoteDevice", FALLBACK_TX_POWER_ON_REMOTE)
    }
    private val txSendStandby: Int by lazy {
        resolveHdmiStubTransaction("TRANSACTION_sendStandby", FALLBACK_TX_SEND_STANDBY)
    }

    /** Fast local check (0ms, no IPC) for whether HDMI ARC / eARC output is attached. */
    fun isHdmiArcOutputConnected(): Boolean {
        val streamMask = runCatching {
            val m = AudioManager::class.java.getMethod("getDevicesForStream", Int::class.javaPrimitiveType)
            (m.invoke(audioManager, AudioManager.STREAM_MUSIC) as? Int) ?: 0
        }.getOrDefault(0)
        if ((streamMask and DEVICE_OUT_HDMI_ARC_MASK) != 0) return true

        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        if (outputs != null) {
            val hasArc = outputs.any { dev ->
                dev.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                    (Build.VERSION.SDK_INT >= 31 && dev.type == AudioDeviceInfo.TYPE_HDMI_EARC)
            }
            if (hasArc) return true
        }
        return isArcActive
    }

    fun configure(enabled: Boolean) {
        enabledFlag = enabled
        if (enabled && !screenOff) {
            startStreamIfNeeded()
        } else {
            stopStream()
        }
    }

    /** Initial silent probe + starts the zero-CPU blocking HDMI:D logcat stream. */
    fun warmUp() {
        if (!enabledFlag || screenOff) return
        startStreamIfNeeded()
    }

    /** Turns off the ARC soundbar (LA 0x05) when the projector enters sleep / STR standby. */
    fun onProjectorSleep(enabled: Boolean) {
        screenOff = true
        stopStream()
        if (!enabled) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSleepCommandAtMs < SLEEP_WAKE_DEDUP_MS) return
        lastSleepCommandAtMs = now
        wakeSyncJob?.cancel()

        sleepSyncJob?.cancel()
        sleepSyncJob = scope.launch {
            sendStandbyOnce(context, localAdb, txPowerOffRemoteDevice, txSendStandby)
        }
    }

    /** Wakes the ARC soundbar (LA 0x05) and re-engages System Audio Mode when the projector wakes up. */
    fun onProjectorWake(enabled: Boolean) {
        screenOff = false
        val now = SystemClock.elapsedRealtime()
        if (now - lastWakeCommandAtMs < SLEEP_WAKE_DEDUP_MS) return
        lastWakeCommandAtMs = now
        sleepSyncJob?.cancel()

        wakeSyncJob?.cancel()
        wakeSyncJob = scope.launch {
            if (enabled) {
                sendWakeOnce(context, localAdb, txPowerOnRemoteDevice)
                syncFromHdmiDumpsys(silent = true)
                startStreamIfNeeded()
            }
        }
    }

    fun destroy() {
        stopStream()
        wakeSyncJob?.cancel()
        sleepSyncJob?.cancel()
    }

    private fun startStreamIfNeeded() {
        if (streamJob?.isActive == true) return
        streamAlive.set(true)
        streamJob = scope.launch(Dispatchers.IO) {
            var failures = 0
            // Initial silent baseline read so first keypress knows exact volume immediately
            runCatching { syncFromHdmiDumpsys(silent = true) }
            while (isActive && enabledFlag && !screenOff && streamAlive.get()) {
                val ok = try {
                    localAdb.streamShell(
                        command = "logcat -v raw -T 1 -s HDMI:D",
                        isStillActive = { isActive && enabledFlag && !screenOff && streamAlive.get() },
                        onLine = { line -> handleHdmiLogLine(line) },
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "HDMI logcat stream error: ${t.message}")
                    false
                }
                if (!isActive || !enabledFlag || screenOff || !streamAlive.get()) break
                failures = if (ok) 0 else (failures + 1).coerceAtMost(6)
                val backoffMs = if (ok) 1_000L else (1_500L shl failures.coerceAtMost(4)).coerceAtMost(20_000L)
                delay(backoffMs)
            }
        }
    }

    private fun stopStream() {
        streamAlive.set(false)
        streamJob?.cancel()
        streamJob = null
    }

    internal fun handleHdmiLogLine(line: String) {
        when (val ev = parseHdmiLogEvent(line)) {
            is HdmiLogEvent.AudioStatus -> {
                isArcActive = true
                ViddaTelemetryHub.updateCecAudio(ev.volume, ev.muted)
                onCecAudioSynced(ev.volume, ev.muted, false)
            }
            is HdmiLogEvent.VolumeKeySent -> {
                isArcActive = true
                // Optimistic instant feedback while waiting ~160ms for exact 50:7A reply from soundbar
                val cur = ViddaTelemetryHub.state.value
                val base = cur.cecVolume ?: return
                val nextVol = (base + ev.delta).coerceIn(0, 100)
                val nextMute = if (ev.isMute) !cur.cecMuted else false
                ViddaTelemetryHub.updateCecAudio(nextVol, nextMute)
                onCecAudioSynced(nextVol, nextMute, false)
            }
            null -> Unit
        }
    }

    private suspend fun syncFromHdmiDumpsys(silent: Boolean) {
        val snap = readHdmiDumpSnapshot() ?: return
        isArcActive = snap.arcActive
        val status = snap.audioStatus ?: return
        ViddaTelemetryHub.updateCecAudio(status.volume, status.muted)
        onCecAudioSynced(status.volume, status.muted, silent)
    }

    private suspend fun readHdmiDumpSnapshot(): HdmiDumpSnapshot? {
        val res = localAdb.shell(
            "dumpsys hdmi_control | grep -E 'mArcEstablished|mSystemAudioActivated|50:7A:|50:90:' | tail -n 16",
            offerKey = false,
            timeoutMillis = 3_000,
        )
        val output = (res as? AdbShellResult.Ok)?.output ?: return null
        return parseHdmiDumpSnapshot(output)
    }

    sealed interface HdmiLogEvent {
        data class AudioStatus(val volume: Int, val muted: Boolean) : HdmiLogEvent
        data class VolumeKeySent(val delta: Int, val isMute: Boolean) : HdmiLogEvent
    }

    data class CecAudioStatus(
        val volume: Int,
        val muted: Boolean,
    )

    data class HdmiDumpSnapshot(
        val arcActive: Boolean,
        val audioStatus: CecAudioStatus?,
        val soundbarInStandby: Boolean?,
    )

    companion object {
        private const val TAG = "JmgoSoundbarCec"
        private const val LA_AUDIO_SYSTEM = 5
        private const val DEVICE_OUT_HDMI_ARC_MASK = 0x40000
        private const val SLEEP_WAKE_DEDUP_MS = 8_000L
        private const val SLEEP_DEDUP_FILE = "aether_jmgo_cec_sleep.ts"
        private const val WAKE_DEDUP_FILE = "aether_jmgo_cec_wake.ts"

        // Verified on Android 14 (SDK 34) IHdmiControlService$Stub
        private const val FALLBACK_TX_POWER_OFF_REMOTE = 32
        private const val FALLBACK_TX_POWER_ON_REMOTE = 33
        private const val FALLBACK_TX_SEND_STANDBY = 37

        const val ACTION_JMGO_STR_SCREEN_OFF = "com.jmgo.action.STR_SCREEN_OFF"
        const val ACTION_JMGO_STR_SCREEN_ON = "com.jmgo.action.STR_SCREEN_ON"

        private fun tryClaimCrossProcessWindow(context: Context, fileName: String, windowMs: Long = SLEEP_WAKE_DEDUP_MS): Boolean {
            val f = File(context.applicationContext.filesDir, fileName)
            val now = System.currentTimeMillis()
            val prev = runCatching { if (f.isFile) f.readText().trim().toLongOrNull() else null }.getOrNull()
            if (prev != null && (now - prev) in 0L until windowMs) return false
            runCatching { f.writeText(now.toString()) }
            return true
        }

        /** Cross-process deduplicated CEC Standby for the ARC soundbar (usable from both main & :remote). */
        suspend fun sendStandbyOnce(
            context: Context,
            localAdb: LocalAdbClient = LocalAdbClient(context.applicationContext),
            txPowerOff: Int = resolveHdmiStubTransaction("TRANSACTION_powerOffRemoteDevice", FALLBACK_TX_POWER_OFF_REMOTE),
            txSendStandby: Int = resolveHdmiStubTransaction("TRANSACTION_sendStandby", FALLBACK_TX_SEND_STANDBY),
        ): Boolean = withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            if (!tryClaimCrossProcessWindow(appCtx, SLEEP_DEDUP_FILE)) return@withContext false
            val cmd = buildStandbyShellCommand(txPowerOff, txSendStandby)
            val res = localAdb.shell(cmd, offerKey = false, timeoutMillis = 2_200)
            Log.i(TAG, "Sent soundbar CEC Standby on projector sleep -> $res")
            res is AdbShellResult.Ok
        }

        /** Cross-process deduplicated CEC Wake + SystemAudioMode for the ARC soundbar (usable from both main & :remote). */
        suspend fun sendWakeOnce(
            context: Context,
            localAdb: LocalAdbClient = LocalAdbClient(context.applicationContext),
            txPowerOn: Int = resolveHdmiStubTransaction("TRANSACTION_powerOnRemoteDevice", FALLBACK_TX_POWER_ON_REMOTE),
        ): Boolean = withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            if (!tryClaimCrossProcessWindow(appCtx, WAKE_DEDUP_FILE)) return@withContext false
            delay(700L)
            val wakeCmd = buildWakeShellCommand(txPowerOn)
            val res = localAdb.shell(wakeCmd, offerKey = false, timeoutMillis = 4_000)
            Log.i(TAG, "Sent soundbar CEC Wake + SystemAudioMode on projector wake -> $res")

            delay(2_400L)
            val dump = localAdb.shell("dumpsys hdmi_control", offerKey = false, timeoutMillis = 3_500)
            val snap = if (dump is AdbShellResult.Ok) parseHdmiDumpSnapshot(dump.output) else null
            if (snap?.soundbarInStandby == true) {
                Log.i(TAG, "Soundbar still reported standby (50:90:01); retrying CEC Wake")
                localAdb.shell(wakeCmd, offerKey = false, timeoutMillis = 4_000)
                delay(1_200L)
            }
            res is AdbShellResult.Ok
        }

        private val REPORT_AUDIO_STATUS_REGEX = Regex("50:7A:([0-9A-Fa-f]{2})")
        private val REPORT_POWER_STATUS_REGEX = Regex("50:90:([0-9A-Fa-f]{2})")

        internal fun parseHdmiLogEvent(line: String): HdmiLogEvent? {
            REPORT_AUDIO_STATUS_REGEX.find(line)?.let { match ->
                val st = parseReportAudioStatusByte(match.groupValues[1]) ?: return null
                return HdmiLogEvent.AudioStatus(volume = st.volume, muted = st.muted)
            }
            if (line.contains("05:44")) {
                return when {
                    line.contains("Volume up", ignoreCase = true) -> HdmiLogEvent.VolumeKeySent(delta = +1, isMute = false)
                    line.contains("Volume down", ignoreCase = true) -> HdmiLogEvent.VolumeKeySent(delta = -1, isMute = false)
                    line.contains("Mute", ignoreCase = true) -> HdmiLogEvent.VolumeKeySent(delta = 0, isMute = true)
                    else -> null
                }
            }
            return null
        }

        internal fun buildStandbyShellCommand(txPowerOff: Int, txSendStandby: Int): String {
            return "service call hdmi_control $txPowerOff i32 $LA_AUDIO_SYSTEM i32 0; " +
                "service call hdmi_control $txSendStandby i32 0 i32 $LA_AUDIO_SYSTEM"
        }

        internal fun buildWakeShellCommand(txPowerOn: Int): String {
            return "service call hdmi_control $txPowerOn i32 $LA_AUDIO_SYSTEM i32 1; " +
                "cmd hdmi_control setsam on"
        }

        internal fun parseReportAudioStatusByte(hexByte: String): CecAudioStatus? {
            val raw = hexByte.trim().toIntOrNull(16) ?: return null
            val muted = (raw and 0x80) != 0
            val volume = (raw and 0x7F).coerceIn(0, 100)
            return CecAudioStatus(volume = volume, muted = muted)
        }

        internal fun parseHdmiDumpSnapshot(rawOutput: String): HdmiDumpSnapshot {
            var arcEstablished = false
            var systemAudioActivated = false
            var latestAudio: CecAudioStatus? = null
            var latestStandby: Boolean? = null

            for (line in rawOutput.lineSequence()) {
                if (line.contains("mArcEstablished: true")) arcEstablished = true
                if (line.contains("mSystemAudioActivated: true")) systemAudioActivated = true
                REPORT_AUDIO_STATUS_REGEX.find(line)?.let { match ->
                    parseReportAudioStatusByte(match.groupValues[1])?.let { latestAudio = it }
                }
                REPORT_POWER_STATUS_REGEX.find(line)?.let { match ->
                    val code = match.groupValues[1].toIntOrNull(16)
                    if (code != null) {
                        latestStandby = (code == 0x01 || code == 0x03)
                    }
                }
            }
            return HdmiDumpSnapshot(
                arcActive = arcEstablished || systemAudioActivated || latestAudio != null,
                audioStatus = latestAudio,
                soundbarInStandby = latestStandby,
            )
        }

        private fun resolveHdmiStubTransaction(fieldName: String, fallback: Int): Int = runCatching {
            val stubClass = Class.forName("android.hardware.hdmi.IHdmiControlService\$Stub")
            val field = stubClass.getDeclaredField(fieldName).apply { isAccessible = true }
            val value = field.getInt(null)
            if (value > 0) value else fallback
        }.getOrDefault(fallback)
    }
}
