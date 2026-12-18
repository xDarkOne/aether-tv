package dev.xdark.aethertv.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.vidda.LocalAdbClient
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class VoiceServiceStatus(
    val installed: Boolean,
    val hasRecordAudio: Boolean,
    val versionName: String?,
)

sealed interface VoiceApkInstallState {
    data object Idle : VoiceApkInstallState
    data class Downloading(val percent: Int) : VoiceApkInstallState
    data object Verifying : VoiceApkInstallState
    data object Installing : VoiceApkInstallState
    data class Done(val message: String) : VoiceApkInstallState
    data class Error(val message: String) : VoiceApkInstallState
}

/**
 * Checks, downloads, verifies (SHA-256) and installs `org.vidda.googlevoicesearch`
 * (`Vidda-Voice-Service.apk`) for projectors without Google Services.
 *
 * Uses silent 1-click local ADB install + auto `RECORD_AUDIO` grant when ADB is connected,
 * and falls back smoothly to the standard Android package installer via [FileProvider].
 */
object VoiceServiceInstaller {
    const val VOICE_SERVICE_PKG = "org.vidda.googlevoicesearch"
    const val KATNISS_PKG = "com.google.android.katniss"
    const val KATNISS_RECOGNITION_SERVICE =
        "com.google.android.katniss.search.serviceapi.KatnissRecognitionService"
    const val KATNISS_VOICE_ACTIVITY =
        "com.google.android.apps.gsa.tv.search.VoiceSearchActivity"

    const val APK_URL =
        "https://github.com/xDarkOne/voicekey/releases/download/voice-service/Vidda-Voice-Service.apk"
    const val EXPECTED_SHA256 =
        "8baddc4007bdd7b40a04a86fba7f51ec828c51a90255d4b57d19751fb49ee668"

    private val _installState = MutableStateFlow<VoiceApkInstallState>(VoiceApkInstallState.Idle)
    val installState: StateFlow<VoiceApkInstallState> = _installState.asStateFlow()

    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    fun onlineServicePackage(context: Context): String =
        if (DevicePlatform.isVidda(context)) VOICE_SERVICE_PKG else KATNISS_PKG

    fun recognitionComponent(context: Context? = null): ComponentName =
        ComponentName(
            if (context != null) onlineServicePackage(context) else VOICE_SERVICE_PKG,
            KATNISS_RECOGNITION_SERVICE,
        )

    fun checkStatus(context: Context): VoiceServiceStatus {
        val pkg = onlineServicePackage(context)
        val pm = context.packageManager
        val pkgInfo = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()
            ?: return VoiceServiceStatus(installed = false, hasRecordAudio = false, versionName = null)
        val granted = pm.checkPermission(Manifest.permission.RECORD_AUDIO, pkg) ==
            PackageManager.PERMISSION_GRANTED
        return VoiceServiceStatus(
            installed = true,
            hasRecordAudio = granted,
            versionName = pkgInfo.versionName,
        )
    }

    fun isReadyForOnlineRecognition(context: Context): Boolean {
        val st = checkStatus(context)
        if (!st.installed || !st.hasRecordAudio) return false
        val svcIntent = Intent("android.speech.RecognitionService").setComponent(recognitionComponent(context))
        return runCatching { context.packageManager.resolveService(svcIntent, 0) != null }.getOrDefault(false)
    }

    suspend fun grantAudioPermissionViaAdb(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!DevicePlatform.isVidda(context)) return@withContext false
        val adb = LocalAdbClient(context.applicationContext)
        adb.grantPermission(VOICE_SERVICE_PKG, Manifest.permission.RECORD_AUDIO)
    }

    suspend fun downloadAndInstall(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!busy.compareAndSet(false, true)) return@withContext false
        val appCtx = context.applicationContext
        val dir = File(appCtx.cacheDir, "voice_apk").apply { mkdirs() }
        val apkFile = File(dir, "Vidda-Voice-Service.apk")

        var conn: HttpURLConnection? = null
        try {
            _installState.value = VoiceApkInstallState.Downloading(0)
            conn = (URL(APK_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AetherTV/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code при загрузке APK")
            }
            val contentLength = conn.contentLengthLong
            var downloaded = 0L
            var lastEmit = 0L
            val digest = MessageDigest.getInstance("SHA-256")

            conn.inputStream.use { inp ->
                FileOutputStream(apkFile).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 150L || (contentLength > 0L && downloaded >= contentLength)) {
                            lastEmit = now
                            val pct = if (contentLength > 0L) {
                                ((downloaded * 100L) / contentLength).toInt().coerceIn(0, 100)
                            } else {
                                ((downloaded / (80 * 1024L)).toInt()).coerceIn(1, 99)
                            }
                            _installState.value = VoiceApkInstallState.Downloading(pct)
                        }
                    }
                }
            }

            _installState.value = VoiceApkInstallState.Verifying
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(EXPECTED_SHA256, ignoreCase = true)) {
                apkFile.delete()
                throw SecurityException("Контрольная сумма APK не совпала")
            }

            _installState.value = VoiceApkInstallState.Installing
            // Path A (Vidda only): 1-click hands-free install via local ADB (also auto-grants RECORD_AUDIO!)
            if (DevicePlatform.isVidda(appCtx)) {
                val adb = LocalAdbClient(appCtx)
                val extDir = appCtx.getExternalFilesDir(null)
                val adbReadableApk = if (extDir != null) {
                    val dst = File(extDir, "vidda_voice_service.apk")
                    val okCopy = runCatching {
                        apkFile.copyTo(dst, overwrite = true)
                        dst.length() == apkFile.length()
                    }.getOrDefault(false)
                    if (okCopy) dst else {
                        runCatching { dst.delete() }
                        null
                    }
                } else {
                    null
                }
                val adbInstalled = if (adbReadableApk != null && adbReadableApk.isFile) {
                    adb.installApk(adbReadableApk.absolutePath).also {
                        runCatching { adbReadableApk.delete() }
                    }
                } else {
                    false
                }
                if (adbInstalled) {
                    adb.grantPermission(VOICE_SERVICE_PKG, Manifest.permission.RECORD_AUDIO)
                    apkFile.delete()
                    _installState.value = VoiceApkInstallState.Done("Vidda Voice Service установлен ✓")
                    return@withContext true
                }
            }

            // Path B: Fallback to Android PackageInstaller UI via FileProvider
            val uri = FileProvider.getUriForFile(
                appCtx,
                "${appCtx.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appCtx.startActivity(installIntent)
            _installState.value = VoiceApkInstallState.Done("Открыт установщик APK — подтвердите установку")
            // Return false on manual fallback so ViewModel doesn't toast premature "готов ✓" before user confirms
            false
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { apkFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { apkFile.delete() }
            _installState.value = VoiceApkInstallState.Error(t.message ?: "Ошибка установки сервиса")
            false
        } finally {
            runCatching { conn?.disconnect() }
            busy.set(false)
        }
    }

    fun resetState() {
        if (!busy.get()) _installState.value = VoiceApkInstallState.Idle
    }
}
