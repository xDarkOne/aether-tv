package dev.xdark.aethertv.vidda

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Multi-tier self-healer for AetherAccessibilityService across normal reboots,
 * hard power-cuts, and Hisense STR sleep/wake cycles.
 *
 * Tier 1 (instant, zero-ADB): writes Settings.Secure directly when WRITE_SECURE_SETTINGS
 * is granted. Survives boots where adbd isn't ready yet.
 * Tier 2 (ADB fallback + bootstrap): uses local ADB (127.0.0.1:5555) to re-enable the
 * service AND grants WRITE_SECURE_SETTINGS + RECORD_AUDIO so all future reboots use Tier 1.
 *
 * CRITICAL: ALWAYS preserves every other enabled AccessibilityService (e.g. ViddaCecFix).
 */
object AccessibilityHealer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val healing = AtomicBoolean(false)

    private const val VOICE_SERVICE_PKG = "org.vidda.googlevoicesearch"

    fun isDisabledByUser(context: Context): Boolean = runCatching {
        val f = File(context.applicationContext.filesDir, "aether_prefs.json")
        if (!f.isFile) false else JSONObject(f.readText()).optBoolean("remoteServiceDisabledByUser", false)
    }.getOrDefault(false)

    suspend fun disableOnlySelf(context: Context): Boolean {
        val appCtx = context.applicationContext
        AetherHealJob.cancelAll(appCtx)
        val myComponent = "${appCtx.packageName}/${AetherAccessibilityService::class.java.name}"
        val myShort = "${appCtx.packageName}/.vidda.AetherAccessibilityService"
        val hasWriteSecure = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        if (hasWriteSecure) {
            val ok = runCatching {
                val cr = appCtx.contentResolver
                val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                val remaining = current.split(':')
                    .map { it.trim() }
                    .filter { it.isNotBlank() && it != myComponent && it != myShort }
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, remaining.joinToString(":"))
                if (remaining.isEmpty()) {
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
                }
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return LocalAdbClient(appCtx).disableAccessibilityService(
            packageName = appCtx.packageName,
            serviceClassName = AetherAccessibilityService::class.java.name,
        )
    }

    fun ensureRunningAsync(context: Context, delayMs: Long = 0L) {
        val appCtx = context.applicationContext
        if (isDisabledByUser(appCtx)) return
        if (!healing.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (delayMs > 0L) delay(delayMs)
                ensureRunningSuspend(appCtx)
            } finally {
                healing.set(false)
            }
        }
    }

    suspend fun ensureRunningSuspend(context: Context, force: Boolean = false): Boolean {
        val appCtx = context.applicationContext
        if (!force && isDisabledByUser(appCtx)) {
            AetherHealJob.cancelAll(appCtx)
            return false
        }
        val myComponent = "${appCtx.packageName}/${AetherAccessibilityService::class.java.name}"

        // Already bound & running in system -> just make sure permissions are bootstrapped
        if (RemoteBridge.isAccessibilityEnabledInSystem(appCtx)) {
            return true
        }

        // Tier 1: Zero-ADB direct Settings.Secure heal (works immediately on cold/hard boot & STR wake)
        val hasWriteSecure = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        if (hasWriteSecure && healDirectly(appCtx, myComponent)) {
            delay(500L)
            if (RemoteBridge.isAccessibilityEnabledInSystem(appCtx)) {
                return true
            }
        }

        // Tier 2: Local ADB fallback + bootstrap WRITE_SECURE_SETTINGS & RECORD_AUDIO for future boots
        val adb = LocalAdbClient(appCtx)
        val enabled = adb.enableAccessibilityService(
            packageName = appCtx.packageName,
            serviceClassName = AetherAccessibilityService::class.java.name,
        )
        if (enabled) {
            adb.grantPermission(appCtx.packageName, Manifest.permission.WRITE_SECURE_SETTINGS)
            adb.grantPermission(appCtx.packageName, Manifest.permission.RECORD_AUDIO)
            adb.enableNotificationListener(appCtx.packageName, AetherNotificationListener::class.java.name)
            grantVoiceServiceAudioIfInstalled(appCtx, adb)
        }
        return enabled || RemoteBridge.isAccessibilityEnabledInSystem(appCtx)
    }

    fun bootstrapPermissionsViaAdbAsync(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            runCatching {
                val adb = LocalAdbClient(appCtx)
                adb.grantPermission(appCtx.packageName, Manifest.permission.WRITE_SECURE_SETTINGS)
                adb.grantPermission(appCtx.packageName, Manifest.permission.RECORD_AUDIO)
                adb.enableNotificationListener(appCtx.packageName, AetherNotificationListener::class.java.name)
                grantVoiceServiceAudioIfInstalled(appCtx, adb)
            }
        }
    }

    private suspend fun grantVoiceServiceAudioIfInstalled(context: Context, adb: LocalAdbClient) {
        val installed = runCatching {
            context.packageManager.getPackageInfo(VOICE_SERVICE_PKG, 0)
            true
        }.getOrDefault(false)
        if (installed) {
            adb.grantPermission(VOICE_SERVICE_PKG, Manifest.permission.RECORD_AUDIO)
        }
    }

    private suspend fun healDirectly(context: Context, myComponent: String): Boolean {
        val cr = context.contentResolver
        return runCatching {
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
            val parts = current.split(':')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .toMutableList()

            val myShort = "${context.packageName}/.vidda.AetherAccessibilityService"
            val alreadyListed = parts.any { it == myComponent || it == myShort }

            // If Hisense killed our :remote process during STR sleep while the Secure string still
            // contains our component, toggle ONLY our entry off->on so AccessibilityManager rebinds us
            // WITHOUT EVER touching ViddaCecFix or any other service!
            if (alreadyListed) {
                val withoutMe = parts.filterNot { it == myComponent || it == myShort }
                Settings.Secure.putString(
                    cr,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    withoutMe.joinToString(":"),
                )
                delay(180L)
            }

            val finalList = parts.filterNot { it == myComponent || it == myShort }.toMutableList()
            finalList.add(myComponent)
            Settings.Secure.putString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                finalList.joinToString(":"),
            )
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }.getOrDefault(false)
    }
}
