package dev.xdark.aethertv.vidda

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ViddaTelemetryState(
    val cpuTempC: Int? = null,
    val laserTempC: Int? = null,
    val fanLevel: Int? = null,
    val cecVolume: Int? = null,
    val cecMuted: Boolean = false,
    val cecUpdatedAtMs: Long = 0L,
    val streamConnected: Boolean = false,
)

/**
 * Shared live telemetry store for Hisense Vidda C2 Ultra:
 * - CPU temperature is always readable directly from /sys/class/thermal/thermal_zone0/temp (zero ADB / zero logd)
 * - CEC Audio Status (OP 0x7A) and Laser/Fan temperatures stream cleanly from C2 Ultra logcat tags
 *   (TVMW@HDMI_CEC + TVMW@laserctrl) ONLY while either OSD feature is enabled.
 */
object ViddaTelemetryHub {
    private val _state = MutableStateFlow(ViddaTelemetryState(cpuTempC = readCpuTempCelsius()))
    val state: StateFlow<ViddaTelemetryState> = _state.asStateFlow()

    fun readCpuTempCelsius(): Int? {
        val candidates = listOf(
            "/sys/class/thermal/thermal_zone0/temp",
            "/sys/class/thermal/thermal_zone1/temp",
        )
        for (path in candidates) {
            val raw = runCatching { File(path).readText().trim().toIntOrNull() }.getOrNull() ?: continue
            if (raw <= 0) continue
            val celsius = if (raw > 1000) raw / 1000 else raw
            if (celsius in 10..120) return celsius
        }
        return null
    }

    fun updateCpuTemp() {
        val cpu = readCpuTempCelsius() ?: return
        _state.update { if (it.cpuTempC == cpu) it else it.copy(cpuTempC = cpu) }
    }

    internal fun updateLaser(laserC: Int?, fanLevel: Int?) {
        _state.update { cur ->
            val nextLaser = laserC ?: cur.laserTempC
            val nextFan = fanLevel ?: cur.fanLevel
            if (nextLaser == cur.laserTempC && nextFan == cur.fanLevel) cur
            else cur.copy(laserTempC = nextLaser, fanLevel = nextFan)
        }
    }

    internal fun updateCecAudio(volume: Int, muted: Boolean) {
        val now = System.currentTimeMillis()
        _state.update {
            it.copy(
                cecVolume = volume.coerceIn(0, 100),
                cecMuted = muted,
                cecUpdatedAtMs = now,
            )
        }
    }

    internal fun clearCecVolume() {
        _state.update {
            if (it.cecVolume == null) it else it.copy(cecVolume = null, cecUpdatedAtMs = 0L)
        }
    }

    internal fun setStreamConnected(connected: Boolean) {
        _state.update { if (it.streamConnected == connected) it else it.copy(streamConnected = connected) }
    }

    /** Called in :ui process when :remote broadcasts a telemetry snapshot. */
    fun applyRemoteSnapshot(
        cpuTempC: Int?,
        laserTempC: Int?,
        fanLevel: Int?,
        cecVolume: Int?,
        cecMuted: Boolean,
        streamConnected: Boolean,
    ) {
        _state.update { cur ->
            cur.copy(
                cpuTempC = cpuTempC ?: cur.cpuTempC,
                laserTempC = laserTempC ?: cur.laserTempC,
                fanLevel = fanLevel ?: cur.fanLevel,
                cecVolume = cecVolume ?: cur.cecVolume,
                cecMuted = cecMuted,
                cecUpdatedAtMs = if (cecVolume != null) System.currentTimeMillis() else cur.cecUpdatedAtMs,
                streamConnected = streamConnected,
            )
        }
    }
}

/**
 * Lightweight Hisense Vidda C2 Ultra CEC Volume + Laser Thermal logcat monitor.
 *
 * Designed for 100% peaceful coexistence with ViddaCecFix (MI_CEC storm monitor):
 * - NEVER sends CEC frames during active volume button presses (avoids bus collisions & storm triggers).
 * - Sends at most ONE OP 0x71 <GiveAudioStatus> query on initial connect and ONE debounced
 *   verification query 1.6s AFTER the user finishes adjusting volume (when CEC bus is 0 IRQ/s).
 * - Only starts logd while actively enabled; stops logd cleanly when both OSD toggles are disabled.
 */
class ViddaCecThermalMonitor(
    private val localAdb: LocalAdbClient,
    private val scope: CoroutineScope,
    private val onCecAudioStatus: (volume: Int, muted: Boolean, isPostSettleSync: Boolean) -> Unit,
    private val onArcVolumeStep: (isUp: Boolean) -> Unit = {},
) {
    private var monitorJob: Job? = null
    private var cpuPollJob: Job? = null
    private var audioPollJob: Job? = null
    @Volatile
    private var wantStream = false
    @Volatile
    private var wantCpuPoll = false
    @Volatile
    private var silentPollUntilMs = 0L
    @Volatile
    private var postSettlePollUntilMs = 0L
    @Volatile
    private var lastArcSeenAtMs = 0L
    @Volatile
    private var lastPollSentAtMs = 0L
    @Volatile
    private var lastRealCecSyncAtMs = 0L
    @Volatile
    private var cecPingInProgress = false
    @Volatile
    private var lastCecPingEndAtMs = 0L
    @Volatile
    private var arcKeyHeld = false
    @Volatile
    private var lastArcPressAtMs = 0L
    @Volatile
    private var lastArcActivityAtMs = 0L

    // Stateful C2 Ultra CEC RxCmd parser (Report Audio Status = 0x7A -> first payload byte at line 2005)
    private var expectingAudioStatusPayload = false

    /**
     * True once HDMI ARC audio system (LA 5) has been observed in the current awake session
     * (cleared on screen-off). Must NOT expire after 10 min of watching a movie without touching volume,
     * otherwise onRemoteVolumeKey falls back to Android STREAM_MUSIC (pinned at 15) and corrupts OSD!
     */
    val isArcActive: Boolean
        get() = lastArcSeenAtMs > 0L

    fun configure(cecVolumeEnabled: Boolean, thermalHudEnabled: Boolean) {
        val needStream = cecVolumeEnabled || thermalHudEnabled
        val needCpu = thermalHudEnabled

        if (needCpu != wantCpuPoll) {
            wantCpuPoll = needCpu
            if (needCpu) startCpuPolling() else {
                cpuPollJob?.cancel()
                cpuPollJob = null
            }
        }

        if (needStream != wantStream) {
            wantStream = needStream
            if (needStream) {
                startLogcatStream()
            } else {
                stopLogcatStream()
            }
        } else if (needStream && (monitorJob == null || monitorJob?.isActive != true)) {
            // Re-arm after user explicitly connects ADB or toggles settings
            startLogcatStream()
        }
    }

    /**
     * Schedule a single quiet, collision-free OP 0x71 <GiveAudioStatus> verification after volume
     * settles and strictly outside Hisense CECRunTimePing windows.
     */
    fun scheduleQuietPostSettleSync() {
        scheduleAudioStatusPoll(
            delayMs = QUIET_SYNC_DELAY_MS,
            silent = true,
            minCooldownMs = QUIET_SYNC_COOLDOWN_MS,
        )
    }

    fun onScreenOff() {
        audioPollJob?.cancel()
        audioPollJob = null
        cpuPollJob?.cancel()
        cpuPollJob = null
        monitorJob?.cancel()
        monitorJob = null
        lastArcSeenAtMs = 0L
        lastRealCecSyncAtMs = 0L
        cecPingInProgress = false
        lastCecPingEndAtMs = 0L
        arcKeyHeld = false
        lastArcPressAtMs = 0L
        lastArcActivityAtMs = 0L
        ViddaTelemetryHub.clearCecVolume()
        ViddaTelemetryHub.setStreamConnected(false)
    }

    fun onScreenOn() {
        if (wantCpuPoll && (cpuPollJob == null || cpuPollJob?.isActive != true)) {
            startCpuPolling()
        }
        if (wantStream && (monitorJob == null || monitorJob?.isActive != true)) {
            startLogcatStream()
        }
    }

    fun destroy() {
        wantStream = false
        wantCpuPoll = false
        audioPollJob?.cancel()
        cpuPollJob?.cancel()
        monitorJob?.cancel()
        ViddaTelemetryHub.setStreamConnected(false)
    }

    private fun scheduleAudioStatusPoll(
        delayMs: Long,
        silent: Boolean,
        minCooldownMs: Long = MIN_POLL_COOLDOWN_MS,
    ) {
        if (!wantStream) return
        audioPollJob?.cancel()
        audioPollJob = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            if (!isActive || !wantStream) return@launch
            val elapsedSinceLast = System.currentTimeMillis() - lastPollSentAtMs
            if (elapsedSinceLast < minCooldownMs) {
                delay(minCooldownMs - elapsedSinceLast)
            }
            if (!isActive || !wantStream) return@launch

            // Wait for a guaranteed quiet CEC window (no recent ARC key presses & outside CECRunTimePing)
            // so OP 0x71 never collides with Hisense TVMW on /dev/mik!cec.
            val waitDeadlineMs = System.currentTimeMillis() + MAX_SAFE_WINDOW_WAIT_MS
            while (isActive && wantStream) {
                val nowCheck = System.currentTimeMillis()
                val extraWait = computeSafeCecSendDelayMs(
                    nowMs = nowCheck,
                    pingInProgress = cecPingInProgress,
                    lastPingEndMs = lastCecPingEndAtMs,
                    lastArcActivityMs = lastArcActivityAtMs,
                )
                if (extraWait <= 0L || nowCheck >= waitDeadlineMs) break
                delay(extraWait.coerceAtMost(waitDeadlineMs - nowCheck))
            }
            if (!isActive || !wantStream) return@launch
            // Abort if user started pressing volume again while we waited for the quiet window
            if (System.currentTimeMillis() - lastArcActivityAtMs < ARC_QUIET_SETTLE_MS) return@launch

            val now = System.currentTimeMillis()
            lastPollSentAtMs = now
            if (silent) {
                silentPollUntilMs = now + 2_000L
                postSettlePollUntilMs = 0L
            } else {
                silentPollUntilMs = 0L
                postSettlePollUntilMs = now + 2_000L
            }
            MikCecBridge.requestAudioStatus()
        }
    }

    private fun startCpuPolling() {
        cpuPollJob?.cancel()
        cpuPollJob = scope.launch(Dispatchers.IO) {
            while (isActive && wantCpuPoll) {
                ViddaTelemetryHub.updateCpuTemp()
                delay(2_000L)
            }
        }
    }

    private fun startLogcatStream() {
        monitorJob?.cancel()
        monitorJob = scope.launch(Dispatchers.IO) {
            var consecutiveFailures = 0
            while (isActive && wantStream) {
                expectingAudioStatusPayload = false
                // Ensure logd is running on Vidda C2 Ultra (stopped by default in stock firmware).
                // If local ADB is unavailable/unauthorized, do NOT hammer 127.0.0.1:5555 in a tight loop!
                val logdRes = localAdb.shell("setprop ctl.start logd", offerKey = false, timeoutMillis = 2_000)
                if (logdRes !is AdbShellResult.Ok) {
                    ViddaTelemetryHub.setStreamConnected(false)
                    consecutiveFailures++
                    if (consecutiveFailures >= 3) {
                        // Stop polling until screen wakes, ADB is authorized, or settings are reloaded
                        break
                    }
                    delay(consecutiveFailures * 12_000L)
                    continue
                }
                delay(300L)

                val streamStartedAtMs = System.currentTimeMillis()
                var receivedAnyLine = false
                val ok = localAdb.streamShell(
                    command = "logcat -T 1 -v tag -s TVMW@HDMI_CEC:I TVMW@laserctrl:I TVMW@energy:I tilwrapper@hdmi:I",
                    isStillActive = { isActive && wantStream },
                    onConnected = {
                        ViddaTelemetryHub.setStreamConnected(true)
                        // One single silent sync on initial connect ONLY if soundbar volume isn't known yet.
                        // Never touch /dev/mik!cec during active playback or volume changes (prevents ARC audio blips).
                        if (ViddaTelemetryHub.state.value.cecVolume == null && consecutiveFailures == 0) {
                            scheduleAudioStatusPoll(delayMs = 2_500L, silent = true)
                        }
                    },
                    onLine = { line ->
                        receivedAnyLine = true
                        parseLine(line)
                    },
                )
                ViddaTelemetryHub.setStreamConnected(false)
                if (!isActive || !wantStream) break
                val durationMs = System.currentTimeMillis() - streamStartedAtMs
                // Treat fast-exiting streams (<10s with no lines) as failures so we never spin in a 2s loop!
                if (ok && (receivedAnyLine || durationMs >= 10_000L)) {
                    consecutiveFailures = 0
                    delay(2_000L)
                } else {
                    consecutiveFailures++
                    if (consecutiveFailures >= 3) break
                    delay(consecutiveFailures * 12_000L)
                }
            }
        }
    }

    private fun stopLogcatStream() {
        audioPollJob?.cancel()
        audioPollJob = null
        monitorJob?.cancel()
        monitorJob = null
        ViddaTelemetryHub.setStreamConnected(false)
        // Do NOT kill global `logd` daemon — other services (e.g. ViddaCecFix / ADB debugging) may rely on it.
    }

    private fun parseLine(line: String) {
        when {
            line.contains("HDMI_CEC") -> parseCecLine(line)
            line.contains("tilwrapper@hdmi") -> parseArcKeyLine(line)
            line.contains("laserctrl") || line.contains("energy") -> parseLaserLine(line)
        }
    }

    private fun parseArcKeyLine(line: String) {
        // Only react to successful ARC volume commands (result=: 0) to guarantee exact +/-1 sync
        val match = ARC_VOLUME_KEY_REGEX.find(line) ?: return
        val now = System.currentTimeMillis()
        lastArcSeenAtMs = now
        lastArcActivityAtMs = now
        val isUp = match.groupValues[1] == "1"
        val isPress = match.groupValues[2] == "1"
        val prevVol = ViddaTelemetryHub.state.value.cecVolume
        if (isPress) {
            val shouldVerify = shouldScheduleQuietArcVerify(
                wasKeyHeld = arcKeyHeld,
                msSinceLastPress = if (lastArcPressAtMs > 0L) now - lastArcPressAtMs else Long.MAX_VALUE,
                currentVolume = prevVol,
                msSinceLastRealSync = if (lastRealCecSyncAtMs > 0L) now - lastRealCecSyncAtMs else Long.MAX_VALUE,
            )
            arcKeyHeld = true
            lastArcPressAtMs = now
            onArcVolumeStep(isUp)
            if (prevVol == null) {
                scheduleAudioStatusPoll(delayMs = 3_500L, silent = false)
            } else if (shouldVerify) {
                // Re-sync silently AFTER volume bursts/overlaps (e.g. rapid presses where soundbar
                // debounces one CEC 0x44 frame) strictly inside a clean window outside CECRunTimePing.
                scheduleQuietPostSettleSync()
            }
        } else {
            arcKeyHeld = false
            // If a quiet verify was already scheduled during a burst, push its deadline forward
            // so it always fires after the final Release + quiet settle period.
            if (audioPollJob?.isActive == true) {
                scheduleQuietPostSettleSync()
            }
        }
    }

    private fun parseCecLine(line: String) {
        // Track Hisense CECRunTimePing (~2.4s burst every ~12.5s) so our rare OP 0x71 queries
        // always execute in the ~9.5s completely idle window after `runtime ping end`.
        if (line.contains("runtime ping start", ignoreCase = true)) {
            cecPingInProgress = true
            return
        }
        if (line.contains("runtime ping end", ignoreCase = true)) {
            cecPingInProgress = false
            lastCecPingEndAtMs = System.currentTimeMillis()
            return
        }
        // Passive detection of connected HDMI ARC Audio System (LA:5) from Hisense runtime ping
        if (line.contains("cec device LA:5 is alive", ignoreCase = true)) {
            lastArcSeenAtMs = System.currentTimeMillis()
            return
        }
        // C2 Ultra format:
        // [Cec_process_rxcmd 1979][R]Src : 0X5, Dst : 0, Opcode=:  7A, <ReportAudioSts>
        // [Cec_process_rxcmd 1999]Receive tmsg From[0x5], To[0], OP[0x7a]!!!
        // [Cec_process_rxcmd 2005]0x9
        if (line.contains("OP[0x7a]", ignoreCase = true) ||
            line.contains("ReportAudioStatus", ignoreCase = true) ||
            line.contains("ReportAudioSts", ignoreCase = true) ||
            CEC_OPCODE_7A_REGEX.containsMatchIn(line)
        ) {
            expectingAudioStatusPayload = true
            return
        }

        if (expectingAudioStatusPayload) {
            if (line.contains("=======") && line.contains("2007")) {
                expectingAudioStatusPayload = false
                return
            }
            val payloadMatch = CEC_PAYLOAD_REGEX.find(line)
            if (payloadMatch != null) {
                val rawToken = payloadMatch.groupValues[1].trim()
                val byteVal = parseHexOrDec(rawToken)
                expectingAudioStatusPayload = false
                if (byteVal != null && byteVal in 0..255) {
                    val muted = (byteVal and 0x80) != 0
                    val volume = byteVal and 0x7F
                    if (volume in 0..100) {
                        val now = System.currentTimeMillis()
                        lastArcSeenAtMs = now
                        lastRealCecSyncAtMs = now
                        ViddaTelemetryHub.updateCecAudio(volume, muted)
                        val isSilentSync = now < silentPollUntilMs || now < postSettlePollUntilMs
                        onCecAudioStatus(volume, muted, isSilentSync)
                    }
                }
            }
        }
    }

    private fun parseLaserLine(line: String) {
        var laserTemp: Int? = null
        var fanLevel: Int? = null

        val ntcMatch = LASER_NTC1_REGEX.find(line)
            ?: LASER_FAN_NTC_REGEX.find(line)
            ?: LASER_CUR_NTC_REGEX.find(line)
        if (ntcMatch != null) {
            val v = ntcMatch.groupValues[1].toIntOrNull()
            if (v != null && v in 5..120) laserTemp = v
        }

        val fanMatch = FAN_LEVEL_REGEX.find(line)
        if (fanMatch != null) {
            val f = fanMatch.groupValues[1].toIntOrNull()
            if (f != null && f in 0..20) fanLevel = f
        }

        if (laserTemp != null || fanLevel != null) {
            ViddaTelemetryHub.updateLaser(laserTemp, fanLevel)
        }
    }

    private fun parseHexOrDec(token: String): Int? = runCatching {
        if (token.startsWith("0x", ignoreCase = true)) {
            token.substring(2).toInt(16)
        } else {
            token.toInt(10)
        }
    }.getOrNull()

    internal companion object {
        const val MIN_POLL_COOLDOWN_MS = 2_500L
        const val QUIET_SYNC_DELAY_MS = 3_500L
        const val QUIET_SYNC_COOLDOWN_MS = 15_000L
        const val ARC_QUIET_SETTLE_MS = 3_000L
        const val RAPID_PRESS_THRESHOLD_MS = 320L
        const val PERIODIC_VERIFY_STALE_MS = 300_000L
        const val PING_END_GUARD_MS = 400L
        const val PING_IDLE_SAFE_WINDOW_MS = 8_500L
        const val PING_POLL_STEP_MS = 350L
        const val MAX_SAFE_WINDOW_WAIT_MS = 6_000L

        internal fun shouldScheduleQuietArcVerify(
            wasKeyHeld: Boolean,
            msSinceLastPress: Long,
            currentVolume: Int?,
            msSinceLastRealSync: Long,
        ): Boolean {
            if (currentVolume == null) return true
            if (wasKeyHeld) return true
            if (msSinceLastPress < RAPID_PRESS_THRESHOLD_MS) return true
            if (currentVolume <= 1 || currentVolume >= 99) return true
            if (msSinceLastRealSync >= PERIODIC_VERIFY_STALE_MS) return true
            return false
        }

        internal fun computeSafeCecSendDelayMs(
            nowMs: Long,
            pingInProgress: Boolean,
            lastPingEndMs: Long,
            lastArcActivityMs: Long,
        ): Long {
            if (lastArcActivityMs > 0L) {
                val sinceArc = nowMs - lastArcActivityMs
                if (sinceArc < ARC_QUIET_SETTLE_MS) {
                    return (ARC_QUIET_SETTLE_MS - sinceArc).coerceAtLeast(100L)
                }
            }
            if (pingInProgress) {
                return PING_POLL_STEP_MS
            }
            if (lastPingEndMs > 0L) {
                val sincePingEnd = nowMs - lastPingEndMs
                if (sincePingEnd in 0 until PING_END_GUARD_MS) {
                    return PING_END_GUARD_MS - sincePingEnd
                }
                // Next CECRunTimePing starts ~10s after the previous ping ended; if we are close
                // to the start of the next ping (>8.5s since ping end), wait for it to finish.
                if (sincePingEnd in PING_IDLE_SAFE_WINDOW_MS until 13_500L) {
                    return PING_POLL_STEP_MS
                }
            }
            return 0L
        }

        val CEC_OPCODE_7A_REGEX = Regex("""Opcode\s*=:\s*7A\b""", RegexOption.IGNORE_CASE)
        val CEC_PAYLOAD_REGEX = Regex("""Cec_process_rxcmd[\s:]+(?:2005|2576)\]\s*(0x[0-9a-fA-F]+|\d+)""")
        val ARC_VOLUME_KEY_REGEX = Regex("""hsTVsetArcVolumeControl\s+result=:\s*0,\s*sIsVolumeUp=:\s*([01])\s*,sIsPress=:\s*([01])""")
        val LASER_NTC1_REGEX = Regex("""\bNTC1\s*=\s*(\d+)""")
        val LASER_FAN_NTC_REGEX = Regex("""LaserFan\s+NTC\s*=\s*(\d+)""")
        val LASER_CUR_NTC_REGEX = Regex("""curNTC1\s*=\s*(\d+)""")
        val FAN_LEVEL_REGEX = Regex("""(?:FanCurrentLevel|level)\s*=\s*(\d+)""")
    }
}
