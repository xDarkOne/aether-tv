package dev.xdark.aethertv

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.request.Options
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoStrLifecycleGuard
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.Path.Companion.toOkioPath

class AetherApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        if (isMainProcess() && DevicePlatform.isJmgo(this)) {
            JmgoStrLifecycleGuard.install(this)
        }
    }

    private fun isMainProcess(): Boolean {
        val procName = if (Build.VERSION.SDK_INT >= 28) getProcessName() else null
        return procName == null || procName == packageName
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .memoryCache { MemoryCache.Builder().maxSizeBytes(64L * 1024 * 1024).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("coil_posters").toOkioPath())
                .maxSizeBytes(96L * 1024 * 1024)
                .build()
        }
        .components {
            add(HttpUrlConnectionFetcher.Factory())
        }
        .build()
}

private class HttpUrlConnectionFetcher(
    private val url: String,
    private val options: Options,
    private val imageLoader: ImageLoader,
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val cache = imageLoader.diskCache
        val key = options.diskCacheKey ?: url
        if (cache != null && options.diskCachePolicy.readEnabled) {
            cache.openSnapshot(key)?.let { snapshot ->
                return@withContext SourceFetchResult(
                    source = ImageSource(snapshot.data, cache.fileSystem, diskCacheKey = key, closeable = snapshot),
                    mimeType = null,
                    dataSource = DataSource.DISK,
                )
            }
        }

        val body = download(url)
        if (cache != null && options.diskCachePolicy.writeEnabled) {
            cache.openEditor(key)?.let { editor ->
                var snapshot: DiskCache.Snapshot? = null
                try {
                    cache.fileSystem.write(editor.data) { writeAll(body.copy()) }
                    snapshot = editor.commitAndOpenSnapshot()
                } catch (_: IOException) {
                    // Fallback to serving straight from memory buffer.
                } finally {
                    if (snapshot == null) runCatching { editor.abort() }
                }
                if (snapshot != null) {
                    return@withContext SourceFetchResult(
                        source = ImageSource(snapshot.data, cache.fileSystem, diskCacheKey = key, closeable = snapshot),
                        mimeType = null,
                        dataSource = DataSource.DISK,
                    )
                }
            }
        }

        SourceFetchResult(
            source = ImageSource(body, options.fileSystem),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }

    private fun download(startUrl: String): Buffer {
        var target = URL(startUrl)
        repeat(5) {
            val scheme = target.protocol.lowercase()
            if (scheme != "http" && scheme != "https") {
                throw IOException("Unsupported URL scheme: $scheme")
            }
            val conn = (target.openConnection() as? HttpURLConnection)
                ?: throw IOException("Non-HTTP connection for $target")
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 7_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) AetherTV/1.0")
                val code = conn.responseCode
                val loc = conn.getHeaderField("Location")
                if (code in setOf(301, 302, 303, 307, 308) && loc != null) {
                    val next = URL(target, loc)
                    val nextScheme = next.protocol.lowercase()
                    if (nextScheme != "http" && nextScheme != "https") {
                        throw IOException("Blocked redirect to $nextScheme")
                    }
                    if (scheme == "https" && nextScheme == "http") {
                        throw IOException("Blocked HTTPS->HTTP downgrade for $startUrl")
                    }
                    target = next
                } else {
                    if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code for $startUrl")
                    val out = Buffer()
                    val chunk = ByteArray(16 * 1024)
                    var total = 0L
                    conn.inputStream.use { inp ->
                        while (true) {
                            val n = inp.read(chunk)
                            if (n < 0) break
                            total += n
                            if (total > MAX_IMAGE_BYTES) throw IOException("Image exceeds max size ($MAX_IMAGE_BYTES bytes)")
                            out.write(chunk, 0, n)
                        }
                    }
                    return out
                }
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        throw IOException("Too many redirects for $startUrl")
    }

    private companion object {
        const val MAX_IMAGE_BYTES = 16L * 1024L * 1024L
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            return if (data.scheme == "http" || data.scheme == "https") {
                HttpUrlConnectionFetcher(data.toString(), options, imageLoader)
            } else {
                null
            }
        }
    }
}
