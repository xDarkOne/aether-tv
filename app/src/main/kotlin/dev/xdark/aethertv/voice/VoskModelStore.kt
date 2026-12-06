package dev.xdark.aethertv.voice

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed interface VoskModelState {
    data object NotInstalled : VoskModelState
    data class Downloading(val percent: Int, val mbDone: Float, val mbTotal: Float) : VoskModelState
    data object Extracting : VoskModelState
    data class Ready(val sizeMb: Int) : VoskModelState
    data class Error(val message: String) : VoskModelState
}

/**
 * Manages the on-demand offline Russian Vosk speech recognition model (`vosk-model-small-ru-0.22`, ~46 MB).
 * Stored safely inside `filesDir/vosk-ru` with an atomic `.ready` marker file.
 */
object VoskModelStore {
    const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"
    private const val EXPECTED_BYTES = 46_236_750L
    private const val DIR_NAME = "vosk-ru"
    private const val READY_MARKER = ".ready"

    private val _state = MutableStateFlow<VoskModelState>(VoskModelState.NotInstalled)
    val state: StateFlow<VoskModelState> = _state.asStateFlow()

    private val downloading = AtomicBoolean(false)

    fun modelDir(context: Context): File = File(context.filesDir, DIR_NAME)

    fun isInstalled(context: Context): Boolean {
        val dir = modelDir(context)
        return dir.isDirectory &&
            File(dir, READY_MARKER).isFile &&
            File(dir, "am").isDirectory &&
            File(dir, "conf").isDirectory
    }

    fun refreshState(context: Context): VoskModelState {
        if (downloading.get()) return _state.value
        val next = if (isInstalled(context)) {
            VoskModelState.Ready(sizeMb = (dirSizeBytes(modelDir(context)) / (1024 * 1024)).toInt().coerceAtLeast(1))
        } else {
            VoskModelState.NotInstalled
        }
        _state.value = next
        return next
    }

    suspend fun downloadAndInstall(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!downloading.compareAndSet(false, true)) return@withContext false
        val appCtx = context.applicationContext
        val zipFile = File(appCtx.cacheDir, "vosk-ru-download.zip")
        val tmpDir = File(appCtx.filesDir, "${DIR_NAME}_tmp")
        val finalDir = modelDir(appCtx)

        var conn: HttpURLConnection? = null
        var touchingFinalDir = false
        try {
            _state.value = VoskModelState.Downloading(0, 0f, EXPECTED_BYTES / 1_048_576f)
            conn = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AetherTV/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code при загрузке модели")
            }
            val contentLength = conn.contentLengthLong
            val total = contentLength.takeIf { it > 0L } ?: EXPECTED_BYTES
            var downloaded = 0L
            var lastEmit = 0L

            conn.inputStream.use { inp ->
                FileOutputStream(zipFile).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 180L || downloaded >= total) {
                            lastEmit = now
                            val pct = ((downloaded * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                            _state.value = VoskModelState.Downloading(
                                percent = pct,
                                mbDone = downloaded / 1_048_576f,
                                mbTotal = total / 1_048_576f,
                            )
                        }
                    }
                }
            }
            if (contentLength > 0L && downloaded != contentLength) {
                throw IllegalStateException("Загрузка модели прервана ($downloaded/$contentLength байт)")
            }

            _state.value = VoskModelState.Extracting
            if (tmpDir.exists()) tmpDir.deleteRecursively()
            tmpDir.mkdirs()

            val canonicalRoot = tmpDir.canonicalPath + File.separator
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    // Strip top-level folder (vosk-model-small-ru-0.22/)
                    val rawName = entry.name
                    val slash = rawName.indexOf('/')
                    val relName = if (slash >= 0) rawName.substring(slash + 1) else rawName
                    if (relName.isBlank()) {
                        zis.closeEntry()
                        continue
                    }
                    val dest = File(tmpDir, relName)
                    if (!dest.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("Zip slip detected: $rawName")
                    }
                    if (entry.isDirectory) {
                        dest.mkdirs()
                    } else {
                        dest.parentFile?.mkdirs()
                        FileOutputStream(dest).use { out ->
                            while (true) {
                                val r = zis.read(buf)
                                if (r < 0) break
                                out.write(buf, 0, r)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            if (!File(tmpDir, "am").isDirectory || !File(tmpDir, "conf").isDirectory || !File(tmpDir, "graph").isDirectory) {
                throw IllegalStateException("Архив модели повреждён")
            }

            // Replace finalDir first, then write .ready marker LAST so partial copies are never marked ready
            OfflineSpeechEngine.unloadCachedModel()
            touchingFinalDir = true
            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!tmpDir.renameTo(finalDir)) {
                tmpDir.copyRecursively(finalDir, overwrite = true)
                tmpDir.deleteRecursively()
            }
            File(finalDir, READY_MARKER).writeText("ok\n")

            val sizeMb = (dirSizeBytes(finalDir) / (1024 * 1024)).toInt().coerceAtLeast(1)
            _state.value = VoskModelState.Ready(sizeMb)
            true
        } catch (ce: CancellationException) {
            runCatching { tmpDir.deleteRecursively() }
            if (touchingFinalDir) runCatching { finalDir.deleteRecursively() }
            throw ce
        } catch (t: Throwable) {
            runCatching { tmpDir.deleteRecursively() }
            if (touchingFinalDir) runCatching { finalDir.deleteRecursively() }
            _state.value = VoskModelState.Error(t.message ?: "Ошибка загрузки модели")
            false
        } finally {
            runCatching { conn?.disconnect() }
            runCatching { zipFile.delete() }
            downloading.set(false)
        }
    }

    suspend fun deleteModel(context: Context) = withContext(Dispatchers.IO) {
        if (downloading.get()) return@withContext
        OfflineSpeechEngine.unloadCachedModel()
        runCatching { modelDir(context.applicationContext).deleteRecursively() }
        _state.value = VoskModelState.NotInstalled
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { dirSizeBytes(it) } ?: 0L
    }
}
