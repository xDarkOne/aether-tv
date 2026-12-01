package dev.xdark.aethertv.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.xdark.aethertv.vidda.LocalAdbClient
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class Available(
        val version: String,
        val notes: String,
        val downloadUrl: String,
        val sizeMb: Float,
    ) : AppUpdateState
    data class Downloading(val version: String, val percent: Int) : AppUpdateState
    data class Installing(val version: String) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

/**
 * Self-contained GitHub Releases auto-updater for Aether TV (`xDarkOne/aether-tv`).
 *
 * - Compares semantic versions (`v1.0.1` > `1.0.0`).
 * - Downloads the release APK with live progress.
 * - Installs hands-free in 1 click via local ADB (`pm install -r`) when authorized,
 *   or opens the standard Android TV PackageInstaller via [FileProvider] otherwise.
 */
object AppUpdater {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/xDarkOne/aether-tv/releases/latest"

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    @Volatile
    private var busy = false

    fun installedVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")

    suspend fun checkForUpdates(context: Context, silent: Boolean = false): AppUpdateState =
        withContext(Dispatchers.IO) {
            if (busy) return@withContext _state.value
            busy = true
            val current = installedVersionName(context)
            if (!silent) _state.value = AppUpdateState.Checking

            try {
                val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "AetherTV/$current")
                }
                val code = conn.responseCode
                if (code == 404) {
                    val res = AppUpdateState.UpToDate(current)
                    if (!silent) _state.value = res
                    return@withContext res
                }
                if (code !in 200..299) {
                    throw IllegalStateException("GitHub API HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
                val notes = json.optString("body", "").trim()
                val assets = json.optJSONArray("assets")

                var apkUrl: String? = null
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }

                val result = if (tag.isNotBlank() && apkUrl != null && isNewerVersion(tag, current)) {
                    AppUpdateState.Available(
                        version = tag,
                        notes = notes.lineSequence().take(4).joinToString("\n"),
                        downloadUrl = apkUrl,
                        sizeMb = apkSize / 1_048_576f,
                    )
                } else {
                    AppUpdateState.UpToDate(current)
                }
                _state.value = result
                result
            } catch (t: Throwable) {
                val err = AppUpdateState.Error(t.message ?: "Нет связи с GitHub")
                if (!silent) _state.value = err
                err
            } finally {
                busy = false
            }
        }

    suspend fun downloadAndInstall(context: Context, update: AppUpdateState.Available): Boolean =
        withContext(Dispatchers.IO) {
            if (busy) return@withContext false
            busy = true
            val appCtx = context.applicationContext
            val dir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(dir, "aether-tv-${update.version}.apk")

            try {
                _state.value = AppUpdateState.Downloading(update.version, 0)
                val conn = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AetherTV/${installedVersionName(appCtx)}")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code при скачивании APK")
                }
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                var downloaded = 0L
                var lastEmit = 0L

                conn.inputStream.use { inp ->
                    FileOutputStream(apkFile).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 160L || downloaded >= total) {
                                lastEmit = now
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                _state.value = AppUpdateState.Downloading(update.version, pct)
                            }
                        }
                    }
                }
                conn.disconnect()

                if (apkFile.length() < 1_000_000L) {
                    apkFile.delete()
                    throw IllegalStateException("Загруженный APK повреждён")
                }

                _state.value = AppUpdateState.Installing(update.version)

                // Path A: 1-click hands-free install via local ADB (copies to shell-readable external files dir)
                val extDir = appCtx.getExternalFilesDir(null)
                val adbApk = if (extDir != null) {
                    File(extDir, "aether_update.apk").also { dst ->
                        runCatching { apkFile.copyTo(dst, overwrite = true) }
                    }
                } else {
                    null
                }
                if (adbApk != null && adbApk.isFile) {
                    val adb = LocalAdbClient(appCtx)
                    // Installing ourselves restarts the app; schedule a quick relaunch right after pm install!
                    val cmd = "pm install -r '${adbApk.absolutePath}' && rm -f '${adbApk.absolutePath}' && am start -n ${appCtx.packageName}/.MainActivity"
                    val ok = adb.shell(cmd, offerKey = false, timeoutMillis = 60_000) is dev.xdark.aethertv.vidda.AdbShellResult.Ok
                    if (ok) {
                        apkFile.delete()
                        return@withContext true
                    }
                    runCatching { adbApk.delete() }
                }

                // Path B: Fallback to Android PackageInstaller UI via FileProvider
                val uri = FileProvider.getUriForFile(appCtx, "${appCtx.packageName}.fileprovider", apkFile)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                appCtx.startActivity(install)
                true
            } catch (t: Throwable) {
                _state.value = AppUpdateState.Error(t.message ?: "Ошибка обновления")
                false
            } finally {
                busy = false
            }
        }

    internal fun isNewerVersion(remote: String, local: String): Boolean {
        val r = remote.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val l = local.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val n = maxOf(r.size, l.size)
        for (i in 0 until n) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }
}
