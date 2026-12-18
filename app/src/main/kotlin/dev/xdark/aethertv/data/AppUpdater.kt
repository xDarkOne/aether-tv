package dev.xdark.aethertv.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.vidda.AdbShellResult
import dev.xdark.aethertv.vidda.LocalAdbClient
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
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
 * - Compares semantic versions (`v1.0.1` > `1.0.0`, stable > pre-release).
 * - Downloads the release APK atomically with integrity checks and live progress.
 * - Installs hands-free in 1 click via local ADB (`pm install -r`) when authorized,
 *   or opens the standard Android TV PackageInstaller via [FileProvider] otherwise.
 */
object AppUpdater {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/xDarkOne/aether-tv/releases/latest"

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val busy = AtomicBoolean(false)

    private fun JSONObject.optCleanString(key: String): String =
        if (isNull(key)) "" else optString(key, "").trim()

    fun installedVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")

    suspend fun checkForUpdates(context: Context, silent: Boolean = false): AppUpdateState =
        withContext(Dispatchers.IO) {
            if (!busy.compareAndSet(false, true)) return@withContext _state.value
            val current = installedVersionName(context)
            if (!silent) _state.value = AppUpdateState.Checking

            var conn: HttpURLConnection? = null
            try {
                conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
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

                val json = JSONObject(body)
                val tag = json.optCleanString("tag_name").removePrefix("v").removePrefix("V")
                val notes = json.optCleanString("body")
                val assets = json.optJSONArray("assets")

                var apkUrl: String? = null
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optCleanString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optCleanString("browser_download_url").takeIf { it.isNotBlank() }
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
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val err = AppUpdateState.Error(t.message ?: "Нет связи с GitHub")
                if (!silent) _state.value = err
                err
            } finally {
                runCatching { conn?.disconnect() }
                busy.set(false)
            }
        }

    suspend fun downloadAndInstall(context: Context, update: AppUpdateState.Available): Boolean =
        withContext(Dispatchers.IO) {
            if (!busy.compareAndSet(false, true)) return@withContext false
            val appCtx = context.applicationContext
            val dir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
            // Prune stale APKs & sanitize remote tag_name against path traversal
            dir.listFiles()?.forEach { runCatching { it.delete() } }
            val safeVersion = update.version.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
            val tmpFile = File(dir, "aether-tv-$safeVersion.apk.tmp")
            val apkFile = File(dir, "aether-tv-$safeVersion.apk")

            var conn: HttpURLConnection? = null
            try {
                _state.value = AppUpdateState.Downloading(update.version, 0)
                conn = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AetherTV/${installedVersionName(appCtx)}")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code при скачивании APK")
                }
                val contentLength = conn.contentLengthLong
                val expectedBytes = when {
                    contentLength > 0L -> contentLength
                    update.sizeMb > 0f -> (update.sizeMb * 1_048_576f).toLong()
                    else -> -1L
                }
                var downloaded = 0L
                var lastEmit = 0L

                conn.inputStream.use { inp ->
                    FileOutputStream(tmpFile).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 160L || (expectedBytes > 0L && downloaded >= expectedBytes)) {
                                lastEmit = now
                                val pct = if (expectedBytes > 0L) {
                                    ((downloaded * 100L) / expectedBytes).toInt().coerceIn(0, 100)
                                } else {
                                    ((downloaded / (150 * 1024L)).toInt()).coerceIn(1, 99)
                                }
                                _state.value = AppUpdateState.Downloading(update.version, pct)
                            }
                        }
                    }
                }

                if ((contentLength > 0L && downloaded != contentLength) || tmpFile.length() < 1_000_000L) {
                    tmpFile.delete()
                    throw IllegalStateException("Загруженный APK повреждён или неполный")
                }
                if (!tmpFile.renameTo(apkFile)) {
                    tmpFile.copyTo(apkFile, overwrite = true)
                    tmpFile.delete()
                }
                val parsedPkg = runCatching {
                    @Suppress("DEPRECATION")
                    appCtx.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
                }.getOrNull()
                if (parsedPkg == null) {
                    apkFile.delete()
                    throw IllegalStateException("Загруженный файл не является валидным APK")
                }

                _state.value = AppUpdateState.Installing(update.version)

                // Path A: 1-click hands-free install via local ADB (Vidda only; skip 127.0.0.1:5555 timeout on JMGO/Generic)
                if (DevicePlatform.isVidda(appCtx)) {
                    val extDir = appCtx.getExternalFilesDir(null)
                    val adbApk = if (extDir != null) {
                        val dst = File(extDir, "aether_update.apk")
                        val copiedOk = runCatching {
                            apkFile.copyTo(dst, overwrite = true)
                            dst.length() == apkFile.length()
                        }.getOrDefault(false)
                        if (copiedOk) dst else {
                            runCatching { dst.delete() }
                            null
                        }
                    } else {
                        null
                    }
                    if (adbApk != null && adbApk.isFile) {
                        val adb = LocalAdbClient(appCtx)
                        // Detach post-install relaunch so killing our process mid-install doesn't drop am start
                        val cmd = "pm install -r '${adbApk.absolutePath}' && rm -f '${adbApk.absolutePath}' && (nohup am start -n ${appCtx.packageName}/.MainActivity >/dev/null 2>&1 &)"
                        val res = adb.shell(cmd, offerKey = false, timeoutMillis = 60_000)
                        val ok = res is AdbShellResult.Ok && res.output.contains("Success", ignoreCase = true)
                        if (ok) {
                            apkFile.delete()
                            return@withContext true
                        }
                        runCatching { adbApk.delete() }
                    }
                }

                // Path B: Fallback to Android PackageInstaller UI via FileProvider
                val uri = FileProvider.getUriForFile(appCtx, "${appCtx.packageName}.fileprovider", apkFile)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                appCtx.startActivity(install)
                // Reset back to Available so cancelling PackageInstaller never leaves the button stuck in Installing
                _state.value = update
                true
            } catch (ce: CancellationException) {
                runCatching { tmpFile.delete() }
                throw ce
            } catch (t: Throwable) {
                runCatching { tmpFile.delete() }
                _state.value = AppUpdateState.Error(t.message ?: "Ошибка обновления")
                false
            } finally {
                runCatching { conn?.disconnect() }
                busy.set(false)
            }
        }

    internal fun isNewerVersion(remote: String, local: String): Boolean {
        val (rCore, rPre) = splitVersion(remote)
        val (lCore, lPre) = splitVersion(local)
        val n = maxOf(rCore.size, lCore.size)
        for (i in 0 until n) {
            val rv = rCore.getOrElse(i) { 0 }
            val lv = lCore.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        // Equal numeric core: stable (no prerelease) is newer than any prerelease
        if (rPre == null && lPre != null) return true
        if (rPre != null && lPre == null) return false
        if (rPre != null && lPre != null) return rPre > lPre
        return false
    }

    private fun splitVersion(raw: String): Pair<List<Int>, String?> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val dash = cleaned.indexOf('-')
        val coreStr = if (dash >= 0) cleaned.substring(0, dash) else cleaned
        val preStr = if (dash >= 0) cleaned.substring(dash + 1).takeIf { it.isNotBlank() } else null
        val core = coreStr.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        return core to preStr
    }
}
