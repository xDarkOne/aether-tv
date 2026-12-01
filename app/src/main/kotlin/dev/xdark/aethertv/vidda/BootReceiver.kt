package dev.xdark.aethertv.vidda

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.xdark.aethertv.MainActivity
import java.io.File
import org.json.JSONObject

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        if (!AccessibilityHealer.isDisabledByUser(context)) {
            AetherHealJob.schedulePeriodic(context)
            AetherHealJob.scheduleCheckSoon(context, delayMs = 3_000L)
            AccessibilityHealer.ensureRunningAsync(context, delayMs = 1_200L)
        } else {
            AetherHealJob.cancelAll(context)
        }

        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) return

        val prefsFile = File(context.filesDir, "aether_prefs.json")
        val json = runCatching { if (prefsFile.isFile) JSONObject(prefsFile.readText()) else null }.getOrNull()
        val disabledByUser = json?.optBoolean("remoteServiceDisabledByUser", false) ?: false
        val autoStart = json?.optBoolean("openOnPowerOn", true) ?: true
        if (disabledByUser || !autoStart) return

        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        runCatching { context.startActivity(launch) }
    }
}
