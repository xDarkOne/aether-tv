package dev.xdark.aethertv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Arrays
import java.util.LinkedHashMap
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class CinemaScene(
    val id: String,
    val title: String,
    val isVideo: Boolean,
    val localFilePath: String,
    val wallpaper: BingWallpaper? = null,
    val pictureHeightFraction: Float = 1.0f,
)

/**
 * SHIELD-inspired Cinema Scenes repository:
 * - Fetches curated now-playing film backdrops from CUB/TMDB (filtering adult/18+)
 * - Extracts lightweight 18-second HD trailer clips via HTTP Range MediaExtractor/MediaMuxer
 * - Automatically detects 2.39:1 cinemascope black bars so the video fills 16:9 cleanly
 * - Maintains bounded disk cache + LRU rotation history to avoid repeats
 */
class CinemaSceneRepository(private val context: Context) {
    private val rootDir = File(context.cacheDir, "cinema_scenes").apply { mkdirs() }
    private val stillsDir = File(rootDir, "stills").apply { mkdirs() }
    private val trailersDir = File(rootDir, "trailers").apply { mkdirs() }

    private val recentIds = ArrayDeque<String>()
    private val titlesByFile = LinkedHashMap<String, String>()
    private val letterboxCache = LinkedHashMap<String, Float>()
    private var photoPage = 1
    private var trailerPage = 1

    suspend fun loadInitialCachedScene(preferTrailer: Boolean = false): CinemaScene? = withContext(Dispatchers.IO) {
        pickNextCachedScene(preferTrailer = preferTrailer)
    }

    suspend fun nextScene(preferTrailer: Boolean = false): CinemaScene? = withContext(Dispatchers.IO) {
        pickNextCachedScene(preferTrailer = preferTrailer)
    }

    suspend fun prefetchPool(includeTrailers: Boolean = true): Int = withContext(Dispatchers.IO) {
        var added = 0
        runCatching { added += fillStills(maxNew = 4) }
        if (includeTrailers) {
            runCatching { added += fillTrailers(maxNew = 2) }
        }
        added
    }

    suspend fun prefetchTrailersOnly(): Int = withContext(Dispatchers.IO) {
        runCatching { fillTrailers(maxNew = 2) }.getOrDefault(0)
    }

    private fun pickNextCachedScene(preferTrailer: Boolean): CinemaScene? {
        val stills = listValidFiles(stillsDir, ".jpg")
        val trailers = listValidFiles(trailersDir, ".mp4")

        val candidates: List<File> = when {
            preferTrailer && trailers.isNotEmpty() -> trailers
            trailers.isNotEmpty() && stills.isNotEmpty() -> {
                // Alternate smoothly between video trailers and stills when both are cached
                val lastWasVideo = recentIds.firstOrNull()?.endsWith(".mp4") == true
                if (lastWasVideo) stills else trailers
            }
            stills.isNotEmpty() -> stills
            trailers.isNotEmpty() -> trailers
            else -> return null
        }

        val chosen = chooseLeastRecent(candidates) ?: return null
        markShown(chosen.name)
        val title = titlesByFile[chosen.name] ?: readSidecarTitle(chosen) ?: "Киносцена"

        return if (chosen.name.endsWith(".mp4")) {
            val fraction = letterboxCache[chosen.absolutePath]
                ?: detectVideoPictureHeightFraction(chosen.absolutePath).also {
                    letterboxCache[chosen.absolutePath] = it
                }
            CinemaScene(
                id = chosen.name,
                title = title,
                isVideo = true,
                localFilePath = chosen.absolutePath,
                wallpaper = null,
                pictureHeightFraction = fraction,
            )
        } else {
            val wp = decodeCinemaStill(chosen, title) ?: return null
            CinemaScene(
                id = chosen.name,
                title = title,
                isVideo = false,
                localFilePath = chosen.absolutePath,
                wallpaper = wp,
                pictureHeightFraction = 1.0f,
            )
        }
    }

    private fun chooseLeastRecent(files: List<File>): File? {
        if (files.isEmpty()) return null
        var best: File? = null
        var bestScore = -1
        for (f in files) {
            val idx = recentIds.indexOf(f.name)
            val score = if (idx < 0) Int.MAX_VALUE else idx
            if (score > bestScore) {
                bestScore = score
                best = f
            }
        }
        return best ?: files.first()
    }

    private fun markShown(name: String) {
        recentIds.remove(name)
        recentIds.addFirst(name)
        while (recentIds.size > 120) {
            recentIds.removeLast()
        }
    }

    private fun fillStills(maxNew: Int): Int {
        val existing = listValidFiles(stillsDir, ".jpg")
        if (existing.size >= TARGET_STILLS) return 0

        val movies = fetchMoviesFeed(forTrailers = false)
        var downloaded = 0
        for (i in 0 until movies.length()) {
            if (downloaded >= maxNew) break
            val item = movies.optJSONObject(i) ?: continue
            if (!isAllowedMovie(item)) continue
            val backdrop = item.optString("backdrop_path", "")
            if (!BACKDROP_PATH_REGEX.matches(backdrop)) continue
            val fileName = backdrop.substring(1)
            val target = File(stillsDir, fileName)
            if (target.isFile && target.length() > 16_000L) continue

            val title = item.optString("title", "").ifBlank { item.optString("name", "Киносцена") }.trim()
            val tmp = File(stillsDir, "$fileName.tmp")
            val ok = downloadStill(backdrop, tmp)
            if (ok && tmp.renameTo(target)) {
                titlesByFile[fileName] = title
                writeSidecarTitle(target, title)
                downloaded++
            } else {
                tmp.delete()
            }
        }
        trimDir(stillsDir, ".jpg", MAX_STILLS_BYTES)
        return downloaded
    }

    private fun fillTrailers(maxNew: Int): Int {
        val existing = listValidFiles(trailersDir, ".mp4")
        if (existing.size >= TARGET_TRAILERS) return 0

        val movies = fetchMoviesFeed(forTrailers = true)
        var extracted = 0
        var attempts = 0
        for (i in 0 until movies.length()) {
            if (extracted >= maxNew || attempts >= 8) break
            val item = movies.optJSONObject(i) ?: continue
            val id = item.optInt("id", 0)
            val title = item.optString("title", "").trim()
            val releaseDate = item.optString("release_date", "")
            if (id <= 0 || !isAllowedMovie(item) || title.isEmpty() || title.length > 140) continue
            if (!DATE_REGEX.matches(releaseDate)) continue

            val fileName = "hd-$id.mp4"
            val target = File(trailersDir, fileName)
            if (target.isFile && target.length() > 256_000L) continue

            attempts++
            val tmp = File(trailersDir, "$fileName.tmp")
            try {
                val moviePage = findFilmRuMoviePage(title, releaseDate.substring(0, 4)) ?: continue
                val html = httpGetText(moviePage) ?: continue
                val matcher = TRAILER_META_PATTERN.matcher(html)
                if (!matcher.find()) continue
                val trailerUrl = matcher.group(1) ?: continue
                extractShortHdClip(referer = moviePage, videoUrl = trailerUrl, outputFile = tmp)
                if (tmp.renameTo(target)) {
                    titlesByFile[fileName] = title
                    writeSidecarTitle(target, title)
                    extracted++
                } else {
                    tmp.delete()
                }
            } catch (e: Exception) {
                tmp.delete()
                Log.d(TAG, "Skip trailer $id ($title): ${e.message}")
            }
        }
        trimDir(trailersDir, ".mp4", MAX_TRAILERS_BYTES)
        return extracted
    }

    private fun fetchMoviesFeed(forTrailers: Boolean): JSONArray {
        val page = if (forTrailers) trailerPage else photoPage
        val text = httpGetText("$CUB_FEED_URL$page") ?: return JSONArray()
        val json = JSONObject(text)
        val results = json.optJSONArray("results") ?: JSONArray()
        val totalPages = json.optInt("total_pages", page)
        val nextPage = if (page >= totalPages || results.length() == 0) 1 else page + 1
        if (forTrailers) trailerPage = nextPage else photoPage = nextPage
        return results
    }

    private fun downloadStill(backdropPath: String, outFile: File): Boolean {
        val urls = listOf(
            "https://image.tmdb.org/t/p/original$backdropPath",
            "https://image.tmdb.org/t/p/w1280$backdropPath",
        )
        for (u in urls) {
            val ok = runCatching {
                val conn = openConnection(u)
                try {
                    if (conn.responseCode != 200) return@runCatching false
                    conn.inputStream.use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(32_768)
                            var total = 0
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_STILL_DOWNLOAD_BYTES) return@runCatching false
                                output.write(buf, 0, n)
                            }
                        }
                    }
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(outFile.absolutePath, opts)
                    opts.outWidth >= 1280 && opts.outHeight >= 700 && opts.outWidth.toFloat() / opts.outHeight.coerceAtLeast(1) >= 1.5f
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)
            if (ok) return true
            outFile.delete()
        }
        return false
    }

    private fun decodeCinemaStill(file: File, title: String): BingWallpaper? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1920 * 2 || bounds.outHeight / sample > 1080 * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val scaled = if (raw.width > 1920 || raw.height > 1080) {
            val s = minOf(1920f / raw.width, 1080f / raw.height)
            val out = Bitmap.createScaledBitmap(
                raw,
                (raw.width * s).toInt().coerceAtLeast(1),
                (raw.height * s).toInt().coerceAtLeast(1),
                true,
            )
            if (out !== raw) raw.recycle()
            out
        } else {
            raw
        }
        val blurred = WallpaperRepository.fastBlurDownscaled(scaled)
        BingWallpaper(
            bitmap = scaled,
            blurredBitmap = blurred,
            caption = title,
        )
    }.getOrNull()

    private fun findFilmRuMoviePage(title: String, year: String): String? {
        val searchHtml = httpGetText("$FILM_RU_SITE/search/result?type=movies&text=${Uri.encode(title)}") ?: return null
        val matcher = FILM_RU_CARD_PATTERN.matcher(searchHtml)
        while (matcher.find()) {
            val foundTitle = matcher.group(2)?.trim().orEmpty()
            val foundYear = matcher.group(3)?.trim().orEmpty()
            if (title.equals(foundTitle, ignoreCase = true) && year == foundYear) {
                return FILM_RU_SITE + matcher.group(1)
            }
        }
        return null
    }

    private fun extractShortHdClip(referer: String, videoUrl: String, outputFile: File) {
        val extractor = MediaExtractor()
        try {
            val source = HttpRangeDataSource(referer = referer, url = videoUrl)
            extractor.setDataSource(source)
            var selectedTrack = -1
            var format: MediaFormat? = null
            var durationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val tf = extractor.getTrackFormat(i)
                if ("video/avc" == tf.getString(MediaFormat.KEY_MIME)) {
                    val dur = if (tf.containsKey(MediaFormat.KEY_DURATION)) tf.getLong(MediaFormat.KEY_DURATION) else 0L
                    val w = tf.getInteger(MediaFormat.KEY_WIDTH)
                    val h = tf.getInteger(MediaFormat.KEY_HEIGHT)
                    if (dur >= 22_000_000L && w in 1280..1920 && h in 530..1080) {
                        selectedTrack = i
                        format = tf
                        durationUs = dur
                        break
                    }
                }
            }
            if (selectedTrack < 0 || format == null) throw IOException("No compatible HD video track")
            extractor.selectTrack(selectedTrack)
            extractor.seekTo(minOf(durationUs / 4L, durationUs - 20_000_000L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val startUs = extractor.sampleTime
            if (startUs < 0 || (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) == 0) {
                throw IOException("No sync keyframe")
            }
            val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val trackOut = muxer.addTrack(format)
                muxer.start()
                val buffer = ByteBuffer.allocateDirect(2 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                while (extractor.sampleTime >= 0) {
                    val relUs = extractor.sampleTime - startUs
                    if (relUs >= 18_000_000L) break
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    info.set(0, sampleSize, relUs, flags)
                    muxer.writeSampleData(trackOut, buffer, info)
                    if (!extractor.advance()) break
                }
                muxer.stop()
                if (info.presentationTimeUs < 14_000_000L) throw IOException("Clip too short")
                val bitrate = (outputFile.length() * 8_000_000L) / info.presentationTimeUs
                if (bitrate < MIN_VIDEO_BPS) throw IOException("Low clip bitrate: $bitrate")
            } finally {
                runCatching { muxer.release() }
            }
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun listValidFiles(dir: File, suffix: String): List<File> =
        dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(suffix) && it.length() > 16_000L }
            .sortedByDescending { it.lastModified() }

    private fun trimDir(dir: File, suffix: String, maxBytes: Long) {
        val files = listValidFiles(dir, suffix).sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
            File(f.parentFile, "${f.name}.title").delete()
        }
    }

    private fun writeSidecarTitle(file: File, title: String) {
        runCatching { File(file.parentFile, "${file.name}.title").writeText(title) }
    }

    private fun readSidecarTitle(file: File): String? =
        runCatching {
            File(file.parentFile, "${file.name}.title").takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun httpGetText(urlStr: String): String? = runCatching {
        val conn = openConnection(urlStr)
        try {
            if (conn.responseCode != 200) return@runCatching null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16_384)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_TEXT_BYTES) return@runCatching null
                    out.write(buf, 0, n)
                }
                out.toString("UTF-8")
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private class HttpRangeDataSource(
        private val referer: String,
        private val url: String,
    ) : MediaDataSource() {
        private val blocks = LinkedHashMap<Int, ByteArray>(8, 0.75f, true)
        private var totalLength = 0L
        private var requests = 0

        init {
            fetchBlock(0L)
        }

        override fun getSize(): Long = totalLength

        override fun close() {
            blocks.clear()
        }

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= totalLength) return -1
            val blockIndex = (position / RANGE_BLOCK_SIZE).toInt()
            val blockStart = blockIndex.toLong() * RANGE_BLOCK_SIZE
            val block = blocks[blockIndex] ?: fetchBlock(blockStart)
            val inBlock = (position - blockStart).toInt()
            val avail = minOf(size.toLong(), (RANGE_BLOCK_SIZE - inBlock).toLong(), totalLength - position).toInt()
            System.arraycopy(block, inBlock, buffer, offset, avail)
            return avail
        }

        private fun fetchBlock(start: Long): ByteArray {
            if (++requests > 20) throw IOException("HTTP range request limit reached")
            val buf = if (blocks.size < 6) {
                ByteArray(RANGE_BLOCK_SIZE)
            } else {
                blocks.remove(blocks.keys.first()) ?: ByteArray(RANGE_BLOCK_SIZE)
            }
            val conn = openConnection(url)
            try {
                conn.setRequestProperty("Referer", referer)
                conn.setRequestProperty("Accept-Encoding", "identity")
                conn.setRequestProperty("Range", "bytes=$start-${start + buf.size - 1}")
                val contentRange = conn.getHeaderField("Content-Range")
                if (conn.responseCode != 206 || contentRange == null || !contentRange.startsWith("bytes $start-")) {
                    throw IOException("Server did not honor byte range (${conn.responseCode})")
                }
                val slash = contentRange.indexOf('/')
                val len = contentRange.substring(slash + 1).toLong()
                if (totalLength != 0L && totalLength != len) throw IOException("Content length changed")
                totalLength = len
                if (totalLength <= start || totalLength > MAX_VIDEO_LENGTH) throw IOException("Invalid video length")
                val toRead = minOf(totalLength - start, RANGE_BLOCK_SIZE.toLong()).toInt()
                conn.inputStream.use { input ->
                    var read = 0
                    while (read < toRead) {
                        val n = input.read(buf, read, toRead - read)
                        if (n < 0) throw IOException("Unexpected EOF in range")
                        read += n
                    }
                }
                blocks[(start / RANGE_BLOCK_SIZE).toInt()] = buf
                return buf
            } finally {
                conn.disconnect()
            }
        }
    }

    companion object {
        private const val TAG = "CinemaScenes"
        private const val CUB_FEED_URL = "https://tmdb.cub.best/?sort=now_playing&page="
        private const val FILM_RU_SITE = "https://www.film.ru"
        private const val TARGET_STILLS = 12
        private const val TARGET_TRAILERS = 5
        private const val MAX_STILLS_BYTES = 48L * 1024L * 1024L
        private const val MAX_TRAILERS_BYTES = 96L * 1024L * 1024L
        private const val MAX_STILL_DOWNLOAD_BYTES = 10 * 1024 * 1024
        private const val MAX_TEXT_BYTES = 1024 * 1024
        private const val MIN_VIDEO_BPS = 900_000L
        private const val RANGE_BLOCK_SIZE = 1024 * 1024
        private const val MAX_VIDEO_LENGTH = 1024L * 1024L * 1024L

        private val BACKDROP_PATH_REGEX = Regex("^/[a-zA-Z0-9_-]{1,120}\\.jpg$")
        private val DATE_REGEX = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
        private val FILM_RU_CARD_PATTERN = Pattern.compile(
            "<a [^>]*href=\"(/movies/[a-zA-Z0-9_-]+)\"[^>]*>\\s*<img[^>]+>\\s*<strong>([^<]+)</strong>\\s*<span>[^<]*</span>\\s*<span>([0-9]{4})[ ,<]",
        )
        private val TRAILER_META_PATTERN = Pattern.compile(
            "<meta property=\"twitter:video\" content=\"(https://www\\.film\\.ru/sites/default/files/trailers/[0-9]+/[^\"/?#]+\\.mp4)\"",
        )

        internal fun isAllowedMovie(item: JSONObject): Boolean {
            return !item.optBoolean("adult", false) &&
                !item.optBoolean("softcore", false) &&
                item.optInt("PG", 0) < 18
        }

        internal fun computeLetterboxPictureHeight(barPermilleSamples: IntArray, count: Int): Float {
            if (count <= 0) return 1.0f
            val sorted = barPermilleSamples.copyOf(count)
            Arrays.sort(sorted)
            val medianBar = sorted[count / 2]
            if (medianBar < 12) return 1.0f
            return (1.0f - ((medianBar + 6) * 2.0f / 1000.0f)).coerceIn(0.62f, 1.0f)
        }

        /**
         * Samples up to 5 frames of a local video clip and detects symmetric top/bottom
         * black cinemascope bars (2.39:1 / 2.35:1), returning active picture height fraction (0.62..1.0).
         */
        fun detectVideoPictureHeightFraction(localPath: String): Float {
            val file = File(localPath)
            if (!file.isFile) return 1.0f
            val samples = IntArray(5)
            var count = 0
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                for (i in 0 until 5) {
                    val frame = runCatching {
                        val timeUs = ((i * 3L) + 2L) * 1_000_000L
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
                        } else {
                            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }
                    }.getOrNull() ?: continue
                    try {
                        val h = frame.height
                        if (h < 16) continue
                        if (isDarkRow(frame, h / 3) && isDarkRow(frame, h / 2) && isDarkRow(frame, (h * 2) / 3)) {
                            continue
                        }
                        var bar = 0
                        val maxBar = h / 4
                        while (bar < maxBar && isDarkRow(frame, bar) && isDarkRow(frame, (h - 1) - bar)) {
                            bar++
                        }
                        if (bar < maxBar) {
                            samples[count++] = Math.round((bar * 1000f) / h)
                        }
                    } finally {
                        frame.recycle()
                    }
                }
            } catch (_: Throwable) {
                return 1.0f
            } finally {
                runCatching { retriever.release() }
            }
            return computeLetterboxPictureHeight(samples, count)
        }

        private fun isDarkRow(bitmap: Bitmap, y: Int): Boolean {
            var bright = 0
            var x = 1
            val w = bitmap.width
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                if (Color.red(px) + Color.green(px) + Color.blue(px) > 66) {
                    bright++
                    if (bright > 2) return false
                }
                x += 3
            }
            return true
        }

        private fun openConnection(urlStr: String): HttpURLConnection {
            return (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AetherTV-Cinema/1.3 (Android TV)")
            }
        }
    }
}
