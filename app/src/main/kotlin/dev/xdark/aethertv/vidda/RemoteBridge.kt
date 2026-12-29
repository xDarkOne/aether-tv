package dev.xdark.aethertv.vidda

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityManager

/**
 * Multi-process IPC contract between the default UI process (:ui) and the isolated
 * remote/overlay/OSD process (:remote) hosting AetherAccessibilityService.
 */
object RemoteBridge {
    // UI -> :remote
    const val ACTION_RELOAD_PREFS = "dev.xdark.aethertv.action.RELOAD_PREFS"
    const val ACTION_OPEN_APP_SWITCHER = "dev.xdark.aethertv.action.OPEN_APP_SWITCHER"
    const val ACTION_SET_SLEEP_TIMER = "dev.xdark.aethertv.action.SET_SLEEP_TIMER"
    const val ACTION_PING_REMOTE = "dev.xdark.aethertv.action.PING_REMOTE"
    const val ACTION_START_KEY_CAPTURE = "dev.xdark.aethertv.action.START_KEY_CAPTURE"
    const val ACTION_STOP_KEY_CAPTURE = "dev.xdark.aethertv.action.STOP_KEY_CAPTURE"
    const val ACTION_VOICE_RUN_TYPER = "dev.xdark.aethertv.action.VOICE_RUN_TYPER"
    const val ACTION_VOICE_SYSTEM_CMD = "dev.xdark.aethertv.action.VOICE_SYSTEM_CMD"
    const val ACTION_VOICE_LISTENING_STATE = "dev.xdark.aethertv.action.VOICE_LISTENING_STATE"
    const val ACTION_VOICE_STOP_LISTENING = "dev.xdark.aethertv.action.VOICE_STOP_LISTENING"
    const val ACTION_DEDUP_REMOTE = "dev.xdark.aethertv.action.DEDUP_REMOTE"
    const val ACTION_LAUNCH_NETFLIX_INTRO = "dev.xdark.aethertv.action.LAUNCH_NETFLIX_INTRO"

    // Voice -> Keyboard / UI
    const val ACTION_DICTATE_RESULT = "dev.xdark.aethertv.action.DICTATE_RESULT"

    // :remote -> UI
    const val ACTION_REMOTE_STATE = "dev.xdark.aethertv.action.REMOTE_STATE"
    const val ACTION_KEY_CAPTURED = "dev.xdark.aethertv.action.KEY_CAPTURED"
    const val ACTION_START_SCREENSAVER = "dev.xdark.aethertv.action.START_SCREENSAVER"

    const val EXTRA_SLEEP_ENDS_AT_MS = "sleep_ends_at_ms"
    const val EXTRA_CPU_TEMP = "cpu_temp"
    const val EXTRA_LASER_TEMP = "laser_temp"
    const val EXTRA_FAN_LEVEL = "fan_level"
    const val EXTRA_CEC_VOLUME = "cec_volume"
    const val EXTRA_CEC_MUTED = "cec_muted"
    const val EXTRA_STREAM_CONNECTED = "stream_connected"
    const val EXTRA_KEY_CODE = "key_code"
    const val EXTRA_SCAN_CODE = "scan_code"
    const val EXTRA_KEY_LABEL = "key_label"
    const val EXTRA_TYPER_KIND = "typer_kind"
    const val EXTRA_TYPER_QUERY = "typer_query"
    const val EXTRA_TYPER_SUBMIT = "typer_submit"
    const val EXTRA_VOICE_CMD = "voice_cmd"
    const val EXTRA_VOICE_ARG_INT = "voice_arg_int"
    const val EXTRA_DICTATE_TEXT = "dictate_text"
    const val EXTRA_DICTATE_SUBMIT = "dictate_submit"
    const val EXTRA_VOICE_LISTENING = "voice_listening"
    const val EXTRA_LAUNCH_ACTIVITY = "launch_activity"

    fun sendReloadPrefs(context: Context) {
        context.sendBroadcast(Intent(ACTION_RELOAD_PREFS).setPackage(context.packageName))
    }

    fun sendOpenAppSwitcher(context: Context) {
        context.sendBroadcast(Intent(ACTION_OPEN_APP_SWITCHER).setPackage(context.packageName))
    }

    fun sendSetSleepTimer(context: Context, endsAtMs: Long) {
        context.sendBroadcast(
            Intent(ACTION_SET_SLEEP_TIMER)
                .setPackage(context.packageName)
                .putExtra(EXTRA_SLEEP_ENDS_AT_MS, endsAtMs),
        )
    }

    fun sendPingRemote(context: Context) {
        context.sendBroadcast(Intent(ACTION_PING_REMOTE).setPackage(context.packageName))
    }

    fun sendStartKeyCapture(context: Context) {
        context.sendBroadcast(Intent(ACTION_START_KEY_CAPTURE).setPackage(context.packageName))
    }

    fun sendStopKeyCapture(context: Context) {
        context.sendBroadcast(Intent(ACTION_STOP_KEY_CAPTURE).setPackage(context.packageName))
    }

    fun sendVoiceRunTyper(context: Context, kind: String, query: String, submit: Boolean = true) {
        context.sendBroadcast(
            Intent(ACTION_VOICE_RUN_TYPER)
                .setPackage(context.packageName)
                .putExtra(EXTRA_TYPER_KIND, kind)
                .putExtra(EXTRA_TYPER_QUERY, query)
                .putExtra(EXTRA_TYPER_SUBMIT, submit),
        )
    }

    fun sendVoiceSystemCmd(context: Context, cmd: String, argInt: Int = 0) {
        context.sendBroadcast(
            Intent(ACTION_VOICE_SYSTEM_CMD)
                .setPackage(context.packageName)
                .putExtra(EXTRA_VOICE_CMD, cmd)
                .putExtra(EXTRA_VOICE_ARG_INT, argInt),
        )
    }

    fun sendDictateResult(context: Context, text: String, submit: Boolean = false) {
        context.sendBroadcast(
            Intent(ACTION_DICTATE_RESULT)
                .setPackage(context.packageName)
                .putExtra(EXTRA_DICTATE_TEXT, text)
                .putExtra(EXTRA_DICTATE_SUBMIT, submit),
        )
    }

    fun sendVoiceListeningState(context: Context, listening: Boolean) {
        context.sendBroadcast(
            Intent(ACTION_VOICE_LISTENING_STATE)
                .setPackage(context.packageName)
                .putExtra(EXTRA_VOICE_LISTENING, listening),
        )
    }

    fun sendVoiceStopListening(context: Context) {
        context.sendBroadcast(Intent(ACTION_VOICE_STOP_LISTENING).setPackage(context.packageName))
    }

    fun sendDedupRemote(context: Context) {
        context.sendBroadcast(Intent(ACTION_DEDUP_REMOTE).setPackage(context.packageName))
    }

    fun sendLaunchNetflixIntro(context: Context, activityName: String) {
        context.sendBroadcast(
            Intent(ACTION_LAUNCH_NETFLIX_INTRO)
                .setPackage(context.packageName)
                .putExtra(EXTRA_LAUNCH_ACTIVITY, activityName),
        )
    }

    fun broadcastRemoteState(
        context: Context,
        telemetry: ViddaTelemetryState,
        sleepEndsAtMs: Long,
    ) {
        val intent = Intent(ACTION_REMOTE_STATE)
            .setPackage(context.packageName)
            .putExtra(EXTRA_CPU_TEMP, telemetry.cpuTempC ?: -1)
            .putExtra(EXTRA_LASER_TEMP, telemetry.laserTempC ?: -1)
            .putExtra(EXTRA_FAN_LEVEL, telemetry.fanLevel ?: -1)
            .putExtra(EXTRA_CEC_VOLUME, telemetry.cecVolume ?: -1)
            .putExtra(EXTRA_CEC_MUTED, telemetry.cecMuted)
            .putExtra(EXTRA_STREAM_CONNECTED, telemetry.streamConnected)
            .putExtra(EXTRA_SLEEP_ENDS_AT_MS, sleepEndsAtMs)
        context.sendBroadcast(intent)
    }

    fun broadcastKeyCaptured(context: Context, keyCode: Int, scanCode: Int, label: String) {
        val intent = Intent(ACTION_KEY_CAPTURED)
            .setPackage(context.packageName)
            .putExtra(EXTRA_KEY_CODE, keyCode)
            .putExtra(EXTRA_SCAN_CODE, scanCode)
            .putExtra(EXTRA_KEY_LABEL, label)
        context.sendBroadcast(intent)
    }

    /**
     * Counts how many live bindings of AetherAccessibilityService exist in AccessibilityManagerService.
     * Normally 1 (or 0 when disabled). A value > 1 indicates a zombie duplicate binding in Android 11
     * AccessibilityManagerService.mBoundServices, which causes 500ms KeyEventDispatcher timeouts and
     * runaway D-pad key repeats!
     */
    fun countAetherAccessibilityBindings(context: Context): Int {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return 0
        val enabled = runCatching {
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrNull().orEmpty()
        val pkg = context.packageName
        return enabled.count { info ->
            val si = info.resolveInfo?.serviceInfo
            si?.packageName == pkg && si.name.endsWith("AetherAccessibilityService")
        }
    }

    /**
     * Cross-process safe check via AccessibilityManager (works from both :ui and :remote).
     */
    fun isAccessibilityEnabledInSystem(context: Context): Boolean =
        countAetherAccessibilityBindings(context) > 0
}
