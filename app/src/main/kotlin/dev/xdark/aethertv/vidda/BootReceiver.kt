package dev.xdark.aethertv.vidda

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.xdark.aethertv.MainActivity
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoAccessibilityController
import dev.xdark.aethertv.platform.JmgoStrLifecycleGuard
import dev.xdark.aethertv.platform.JmgoVoiceAssistantGuard
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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

        val appCtx = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                val prefsFile = File(appCtx.filesDir, "aether_prefs.json")
                val json = runCatching { if (prefsFile.isFile) JSONObject(prefsFile.readText()) else null }.getOrNull()
                val disabledByUser = json?.optBoolean("remoteServiceDisabledByUser", false) ?: false
                val jmgoOverride = json?.optBoolean("jmgoOverrideLauncher", false) ?: false
                val autoStart = json?.optBoolean("openOnPowerOn", true) ?: true

                val isVidda = DevicePlatform.isVidda(appCtx)
                val isJmgo = DevicePlatform.isJmgo(appCtx)
                if ((isVidda && !disabledByUser) || (isJmgo && jmgoOverride)) {
                    AetherHealJob.schedulePeriodic(appCtx)
                    AetherHealJob.scheduleCheckSoon(appCtx, delayMs = 3_000L)
                } else {
                    AetherHealJob.cancelAll(appCtx)
                }

                if (isJmgo) {
                    JmgoStrLifecycleGuard.install(appCtx)
                    if (jmgoOverride) {
                        withTimeoutOrNull(7_000L) {
                            JmgoAccessibilityController.ensureBoundSuspend(appCtx)
                            JmgoVoiceAssistantGuard.syncSuppressionSuspend(appCtx, suppress = true)
                        }
                    } else {
                        JmgoAccessibilityController.syncState(appCtx, wantEnabled = false)
                    }
                }

                if (action != Intent.ACTION_MY_PACKAGE_REPLACED && (!isVidda || !disabledByUser) && autoStart) {
                    val launch = Intent(appCtx, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    }
                    runCatching { appCtx.startActivity(launch) }
                }

                if (isVidda && !disabledByUser) {
                    withTimeoutOrNull(7_000L) {
                        delay(1_200L)
                        AccessibilityHealer.ensureRunningSuspend(appCtx)
                    }
                }
            } finally {
                runCatching { pending.finish() }
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
