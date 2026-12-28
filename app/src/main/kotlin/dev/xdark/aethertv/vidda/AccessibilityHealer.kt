package dev.xdark.aethertv.vidda

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoAccessibilityController
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    private val processMutex = Mutex()

    private const val VOICE_SERVICE_PKG = "org.vidda.googlevoicesearch"
    private const val HEAL_LOCK_FILE = "aether_a11y_heal.lock"
    private const val TOGGLE_TS_FILE = "aether_a11y_last_toggle.ts"
    private const val TOGGLE_COOLDOWN_MS = 90_000L
    private const val BIND_GRACE_WAIT_MS = 9_000L
    private const val UNBIND_SETTLE_DELAY_MS = 2_500L

    data class DumpsysHealth(
        val boundAetherCount: Int,
        val inCrashedServices: Boolean,
    ) {
        val needsCleanRebind: Boolean
            get() = boundAetherCount > 1 || inCrashedServices
    }

    internal fun parseAccessibilityDumpsysHealth(
        output: String,
        packageName: String = "dev.xdark.aethertv",
    ): DumpsysHealth? {
        if (!output.contains("Bound services:")) return null
        val boundSection = output.substringAfter("Bound services:", "")
            .substringBefore("Enabled services:")
        val boundCount = Regex("""Service\[label=Aether TV\b""").findAll(boundSection).count()
        val crashedLine = output.lineSequence()
            .firstOrNull { it.trimStart().startsWith("Crashed services:") }
            .orEmpty()
        val inCrashed = crashedLine.contains(packageName)
        return DumpsysHealth(boundAetherCount = boundCount, inCrashedServices = inCrashed)
    }

    suspend fun checkDumpsysHealth(context: Context): DumpsysHealth? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val res = LocalAdbClient(appCtx).shell(
            command = "dumpsys accessibility | grep -A 12 \"Bound services:\"",
            offerKey = false,
            timeoutMillis = 3_000,
        )
        if (res is AdbShellResult.Ok) {
            parseAccessibilityDumpsysHealth(res.output, appCtx.packageName)
        } else {
            null
        }
    }

    /**
     * Cleanly clears Android 11 AccessibilityManagerService `Crashed services` entries and
     * duplicate `mBoundServices` bindings via a single guarded OFF -> 2.5s -> ON toggle
     * (never uses Process.killProcess, which itself puts the service into Crashed services!).
     */
    suspend fun rebindCleanly(context: Context, reason: String): Boolean = withCrossProcessLock(context) {
        val appCtx = context.applicationContext
        if (DevicePlatform.isJmgo(appCtx)) {
            if (!JmgoAccessibilityController.isLauncherOverrideEnabled(appCtx)) return@withCrossProcessLock false
            return@withCrossProcessLock JmgoAccessibilityController.ensureBoundSuspend(appCtx, forceRebind = true)
        }
        if (isDisabledByUser(appCtx)) return@withCrossProcessLock false
        if (isToggleInCooldown(appCtx)) return@withCrossProcessLock false
        markToggleAttempted(appCtx)
        android.util.Log.w("AetherHealer", "Clean AccessibilityService rebind triggered ($reason)")

        val myComponent = "${appCtx.packageName}/${AetherAccessibilityService::class.java.name}"
        val hasWriteSecure = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        if (hasWriteSecure && healDirectly(appCtx, myComponent)) {
            delay(2_500L)
            return@withCrossProcessLock RemoteBridge.isAccessibilityEnabledInSystem(appCtx)
        }
        val adb = LocalAdbClient(appCtx)
        adb.enableAccessibilityService(
            packageName = appCtx.packageName,
            serviceClassName = AetherAccessibilityService::class.java.name,
        )
    }

    private fun isToggleInCooldown(context: Context): Boolean {
        val f = File(context.applicationContext.filesDir, TOGGLE_TS_FILE)
        val last = runCatching { if (f.isFile) f.readText().trim().toLongOrNull() else null }.getOrNull() ?: return false
        val elapsed = System.currentTimeMillis() - last
        return elapsed in 0L until TOGGLE_COOLDOWN_MS
    }

    private fun markToggleAttempted(context: Context) {
        val f = File(context.applicationContext.filesDir, TOGGLE_TS_FILE)
        runCatching { f.writeText(System.currentTimeMillis().toString()) }
    }

    fun isDisabledByUser(context: Context): Boolean = runCatching {
        val f = File(context.applicationContext.filesDir, "aether_prefs.json")
        if (!f.isFile) false else JSONObject(f.readText()).optBoolean("remoteServiceDisabledByUser", false)
    }.getOrDefault(false)

    private suspend fun <T> withCrossProcessLock(context: Context, block: suspend () -> T): T =
        processMutex.withLock {
            withContext(Dispatchers.IO) {
                val lockFile = File(context.applicationContext.filesDir, HEAL_LOCK_FILE)
                lockFile.parentFile?.mkdirs()
                RandomAccessFile(lockFile, "rw").use { raf ->
                    val fileLock = runCatching { raf.channel.lock() }.getOrNull()
                    try {
                        block()
                    } finally {
                        runCatching { fileLock?.release() }
                    }
                }
            }
        }

    suspend fun disableOnlySelf(context: Context): Boolean = withCrossProcessLock(context) {
        val appCtx = context.applicationContext
        AetherHealJob.cancelAll(appCtx)
        if (DevicePlatform.isJmgo(appCtx)) {
            return@withCrossProcessLock JmgoAccessibilityController.setEnabled(appCtx, false)
        }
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
            if (ok) return@withCrossProcessLock true
        }
        LocalAdbClient(appCtx).disableAccessibilityService(
            packageName = appCtx.packageName,
            serviceClassName = AetherAccessibilityService::class.java.name,
        )
    }

    fun ensureRunningAsync(context: Context, delayMs: Long = 0L) {
        val appCtx = context.applicationContext
        if (!healing.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (isDisabledByUser(appCtx)) return@launch
                if (delayMs > 0L) delay(delayMs)
                ensureRunningSuspend(appCtx)
            } finally {
                healing.set(false)
            }
        }
    }

    suspend fun ensureRunningSuspend(context: Context, force: Boolean = false): Boolean = withCrossProcessLock(context) {
        val appCtx = context.applicationContext
        if (DevicePlatform.isJmgo(appCtx)) {
            if (!force && !JmgoAccessibilityController.isLauncherOverrideEnabled(appCtx)) {
                AetherHealJob.cancelAll(appCtx)
                return@withCrossProcessLock false
            }
            return@withCrossProcessLock JmgoAccessibilityController.ensureBoundSuspend(appCtx, forceRebind = force)
        }
        if (!force && isDisabledByUser(appCtx)) {
            AetherHealJob.cancelAll(appCtx)
            return@withCrossProcessLock false
        }
        val myComponent = "${appCtx.packageName}/${AetherAccessibilityService::class.java.name}"

        // Already bound & running in system -> nothing to toggle (but self-heal if duplicated!)
        val liveBindings = RemoteBridge.countAetherAccessibilityBindings(appCtx)
        if (liveBindings > 1) {
            if (!isToggleInCooldown(appCtx)) {
                markToggleAttempted(appCtx)
                val hasWriteSecure = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                    PackageManager.PERMISSION_GRANTED
                if (hasWriteSecure) {
                    healDirectly(appCtx, myComponent)
                }
            }
            return@withCrossProcessLock true
        }
        if (liveBindings == 1) {
            return@withCrossProcessLock true
        }

        // If our component is ALREADY listed in Secure settings (e.g. right after boot / STR wake / APK update),
        // Android may already be binding it right now! Wait for bind completion before ever toggling off->on,
        // because toggling mid-bind triggers an Android 11 AccessibilityManagerService bug that leaks a duplicate
        // zombie binding in mBoundServices (causing 500ms KeyEventDispatcher timeouts & runaway D-pad repeats).
        val myShort = "${appCtx.packageName}/.vidda.AetherAccessibilityService"
        val currentlyListed = runCatching {
            val s = Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            s.split(':').map { it.trim() }.any { it == myComponent || it == myShort }
        }.getOrDefault(false)

        if (currentlyListed) {
            if (!force && isToggleInCooldown(appCtx)) {
                return@withCrossProcessLock RemoteBridge.isAccessibilityEnabledInSystem(appCtx)
            }
            delay(BIND_GRACE_WAIT_MS)
            val afterWait = RemoteBridge.countAetherAccessibilityBindings(appCtx)
            if (afterWait > 1) {
                markToggleAttempted(appCtx)
                val hasWriteSecure = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                    PackageManager.PERMISSION_GRANTED
                if (hasWriteSecure) {
                    healDirectly(appCtx, myComponent)
                }
                return@withCrossProcessLock true
            }
            if (afterWait == 1) {
                return@withCrossProcessLock true
            }
            markToggleAttempted(appCtx)
        }

        // Tier 1: Zero-ADB direct Settings.Secure heal (works immediately on cold/hard boot & STR wake).
        // CRITICAL: Never fall through to Tier 2 ADB toggle right after Tier 1 succeeded in writing
        // Settings.Secure — two back-to-back toggles create a zombie duplicate binding in Android 11!
        val hasWriteSecure = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        if (hasWriteSecure && healDirectly(appCtx, myComponent)) {
            delay(2_500L)
            return@withCrossProcessLock RemoteBridge.isAccessibilityEnabledInSystem(appCtx)
        }

        // Tier 2: Local ADB fallback + bootstrap WRITE_SECURE_SETTINGS & RECORD_AUDIO for future boots
        markToggleAttempted(appCtx)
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
        enabled || RemoteBridge.isAccessibilityEnabledInSystem(appCtx)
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
            val myShort = "${context.packageName}/.vidda.AetherAccessibilityService"
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
            val parts = current.split(':')
                .map { it.trim() }
                .filter { it.isNotBlank() }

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
                delay(UNBIND_SETTLE_DELAY_MS)
            }

            // Re-read AFTER delay so any concurrent boot activation (e.g. ViddaCecFix) is NEVER overwritten!
            val fresh = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
            val finalList = fresh.split(':')
                .map { it.trim() }
                .filter { it.isNotBlank() && it != myComponent && it != myShort }
                .toMutableList()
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
