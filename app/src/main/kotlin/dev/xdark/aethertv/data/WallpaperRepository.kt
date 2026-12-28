package dev.xdark.aethertv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Environment
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Immutable
data class BingWallpaper(
    val bitmap: Bitmap,
    val blurredBitmap: Bitmap,
    val caption: String,
    val crispImage: ImageBitmap = bitmap.asImageBitmap(),
    val blurredImage: ImageBitmap = blurredBitmap.asImageBitmap(),
)

@Immutable
data class PhotoGalleryItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val bingIndex: Int? = null,
    val imageUrl: String? = null,
    val localPath: String? = null,
)

class WallpaperRepository(private val context: Context) {
    private val cacheDir = File(context.filesDir, "wallpapers").apply { mkdirs() }
    private val legacyImageFile = File(context.filesDir, "bing_aerial_wallpaper.jpg")
    private val legacyMetaFile = File(context.filesDir, "bing_aerial_meta.txt")

    @Volatile
    private var cachedBingItems: List<PhotoGalleryItem> = emptyList()

    suspend fun loadPhotoGallery(): List<PhotoGalleryItem> = withContext(Dispatchers.IO) {
        val bing = fetchBingMetadata().ifEmpty { cachedBingItems }
        val local = scanLocalPhotos()
        bing + local
    }

    suspend fun loadSelected(bingIndex: Int, customPhotoPath: String?): BingWallpaper? = withContext(Dispatchers.IO) {
        if (!customPhotoPath.isNullOrBlank()) {
            loadLocalPhoto(customPhotoPath)?.let { return@withContext it }
        }
        loadBingByIndex(bingIndex.coerceIn(0, 6)) ?: loadCached(0)
    }

    suspend fun loadCachedOrFetch(): BingWallpaper? = loadSelected(0, null)

    suspend fun fetchFresh(bingIndex: Int = 0): BingWallpaper? = withContext(Dispatchers.IO) {
        loadBingByIndex(bingIndex.coerceIn(0, 6), forceFresh = true)
    }

    private fun loadBingByIndex(index: Int, forceFresh: Boolean = false): BingWallpaper? {
        val file = File(cacheDir, "bing_$index.jpg")
        val meta = File(cacheDir, "bing_$index.txt")

        if (!forceFresh && file.isFile && (System.currentTimeMillis() - file.lastModified() < CACHE_TTL_MS)) {
            decodeFileWallpaper(file, meta.takeIf { it.isFile }?.readText()?.trim())?.let { return it }
        }
        if (!forceFresh && index == 0 && !file.isFile && legacyImageFile.isFile &&
            (System.currentTimeMillis() - legacyImageFile.lastModified() < CACHE_TTL_MS)
        ) {
            decodeFileWallpaper(legacyImageFile, legacyMetaFile.takeIf { it.isFile }?.readText()?.trim())?.let { return it }
        }

        val items = fetchBingMetadata()
        val chosen = items.getOrNull(index) ?: items.firstOrNull()
        val urlStr = chosen?.imageUrl
        if (urlStr != null) {
            val bytes = runCatching { httpGetBytes(URL(urlStr)) }.getOrNull()
            if (bytes != null) {
                val decoded = decodeBytesWallpaper(bytes, chosen.title)
                if (decoded != null) {
                    runCatching {
                        val tmp = File(cacheDir, "bing_$index.tmp")
                        tmp.writeBytes(bytes)
                        tmp.renameTo(file)
                        meta.writeText(chosen.title)
                    }
                    return decoded
                }
            }
        }
        return loadCached(index)
    }

    @Volatile
    private var cachedBingFetchedAt: Long = 0L

    private fun fetchBingMetadata(forceFresh: Boolean = false): List<PhotoGalleryItem> {
        val now = System.currentTimeMillis()
        if (!forceFresh && cachedBingItems.size >= 7 && (now - cachedBingFetchedAt) < CACHE_TTL_MS) {
            return cachedBingItems
        }
        return runCatching {
            val apiUrl = URL("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=7&mkt=en-US")
            val jsonText = httpGetText(apiUrl) ?: return@runCatching emptyList()
            val arr = JSONObject(jsonText).getJSONArray("images")
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val urlBase = obj.optString("urlbase")
                    val relUrl = obj.optString("url")
                    val fullUrl = if (urlBase.isNotBlank()) {
                        "https://www.bing.com${urlBase}_1920x1080.jpg"
                    } else {
                        "https://www.bing.com$relUrl"
                    }
                    val rawCopyright = obj.optString("copyright").substringBefore(" (©").trim()
                        .ifBlank { "Фото дня #${i + 1}" }
                    val dayLabel = when (i) {
                        0 -> "Сегодня · Bing 4K"
                        1 -> "Вчера · Bing 4K"
                        else -> "$i дн. назад · Bing 4K"
                    }
                    add(
                        PhotoGalleryItem(
                            id = "bing_$i",
                            title = rawCopyright,
                            subtitle = dayLabel,
                            bingIndex = i,
                            imageUrl = fullUrl,
                        ),
                    )
                }
            }
            if (list.isNotEmpty()) {
                cachedBingItems = list
                cachedBingFetchedAt = now
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun scanLocalPhotos(): List<PhotoGalleryItem> {
        val exts = setOf("jpg", "jpeg", "png", "webp")
        val dirs = listOfNotNull(
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES) }.getOrNull(),
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull(),
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM) }.getOrNull(),
        )
        val out = mutableListOf<PhotoGalleryItem>()
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            for (f in dir.listFiles().orEmpty()) {
                if (f.isFile && f.extension.lowercase() in exts && f.length() in 20_000L..25_000_000L) {
                    out += PhotoGalleryItem(
                        id = "local:${f.absolutePath}",
                        title = f.nameWithoutExtension,
                        subtitle = "Локальное фото · ${dir.name}",
                        localPath = f.absolutePath,
                    )
                    if (out.size >= 16) return out
                }
            }
        }
        return out
    }

    private fun loadLocalPhoto(path: String): BingWallpaper? {
        val file = File(path)
        if (!file.isFile) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1920 * 2 || bounds.outHeight / sample > 1080 * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
                inMutable = true
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val scaled = if (raw.width > 1920 || raw.height > 1080) {
                val scale = minOf(1920f / raw.width, 1080f / raw.height)
                val targetW = (raw.width * scale).toInt().coerceAtLeast(1)
                val targetH = (raw.height * scale).toInt().coerceAtLeast(1)
                val resized = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (resized !== raw) raw.recycle()
                if (resized.config == Bitmap.Config.RGB_565 && resized.isMutable) {
                    resized
                } else {
                    val mutableCopy = resized.copy(Bitmap.Config.RGB_565, true)
                    resized.recycle()
                    mutableCopy ?: return null
                }
            } else {
                raw
            }
            val blurred = fastBlurDownscaled(scaled)
            bakeCinematicVignette(scaled)
            BingWallpaper(
                bitmap = scaled,
                blurredBitmap = blurred,
                caption = file.nameWithoutExtension,
            )
        }.getOrNull()
    }

    private fun loadCached(index: Int): BingWallpaper? {
        val file = File(cacheDir, "bing_$index.jpg")
        val meta = File(cacheDir, "bing_$index.txt")
        if (file.isFile) {
            return decodeFileWallpaper(file, meta.takeIf { it.isFile }?.readText()?.trim())
        }
        if (legacyImageFile.isFile) {
            return decodeFileWallpaper(legacyImageFile, legacyMetaFile.takeIf { it.isFile }?.readText()?.trim())
        }
        return null
    }

    private fun decodeFileWallpaper(file: File, caption: String?): BingWallpaper? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inMutable = true
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val blurred = fastBlurDownscaled(bitmap)
        bakeCinematicVignette(bitmap)
        BingWallpaper(
            bitmap = bitmap,
            blurredBitmap = blurred,
            caption = caption?.takeIf { it.isNotBlank() } ?: "Фото дня 4K",
        )
    }.getOrNull()

    private fun decodeBytesWallpaper(bytes: ByteArray, caption: String): BingWallpaper? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inMutable = true
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val blurred = fastBlurDownscaled(bitmap)
        bakeCinematicVignette(bitmap)
        BingWallpaper(
            bitmap = bitmap,
            blurredBitmap = blurred,
            caption = caption.ifBlank { "Фото дня 4K" },
        )
    }.getOrNull()

    /** Pre-bakes the subtle top/bottom cinematic vignette into the wallpaper once off the UI thread. */
    private fun bakeCinematicVignette(target: Bitmap) {
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        val canvas = AndroidCanvas(target)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                h,
                intArrayOf(0x2E05070D, 0x00000000, 0x00000000, 0x4805070C, 0x7805070C),
                floatArrayOf(0f, 0.20f, 0.62f, 0.86f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    private fun httpGetText(url: URL): String? = httpGetBytes(url)?.toString(Charsets.UTF_8)

    private fun httpGetBytes(url: URL): ByteArray? {
        val conn = (url.openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "AetherTV/1.0")
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Generates a silky frosted-glass backdrop bitmap on Android 11 (API 30) without RenderEffect.
     * Downscales to 160x90 and applies a fast 2-pass box blur, taking <4ms off the main thread.
     */
    companion object {
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L

        fun fastBlurDownscaled(source: Bitmap, radius: Int = 8): Bitmap {
            val w = 160
            val h = 90
            val scaled = Bitmap.createScaledBitmap(source, w, h, true)
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            val temp = IntArray(w * h)

            repeat(2) {
                for (y in 0 until h) {
                    val rowOffset = y * w
                    for (x in 0 until w) {
                        var r = 0
                        var g = 0
                        var b = 0
                        var count = 0
                        val start = (x - radius).coerceAtLeast(0)
                        val end = (x + radius).coerceAtMost(w - 1)
                        for (kx in start..end) {
                            val p = pixels[rowOffset + kx]
                            r += (p shr 16) and 0xFF
                            g += (p shr 8) and 0xFF
                            b += p and 0xFF
                            count++
                        }
                        temp[rowOffset + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                    }
                }
                for (x in 0 until w) {
                    for (y in 0 until h) {
                        var r = 0
                        var g = 0
                        var b = 0
                        var count = 0
                        val start = (y - radius).coerceAtLeast(0)
                        val end = (y + radius).coerceAtMost(h - 1)
                        for (ky in start..end) {
                            val p = temp[ky * w + x]
                            r += (p shr 16) and 0xFF
                            g += (p shr 8) and 0xFF
                            b += p and 0xFF
                            count++
                        }
                        pixels[y * w + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                    }
                }
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            if (scaled != source) scaled.recycle()
            return out
        }
    }
}
