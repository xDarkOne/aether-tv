package dev.xdark.aethertv.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Shared LRU disk cache (260 MB) for Apple TV Aerial 4K streams using Media3 SimpleCache.
 * Cached streams start instantly with zero buffering on repeat loops or home returns.
 */
@OptIn(UnstableApi::class)
object AerialVideoCache {
    private const val CACHE_DIR_NAME = "aerial_video_cache"
    private const val MAX_CACHE_BYTES = 260L * 1024L * 1024L

    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        return cache ?: synchronized(this) {
            cache ?: run {
                val appCtx = context.applicationContext
                val dir = File(appCtx.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
                val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
                val db = StandaloneDatabaseProvider(appCtx)
                SimpleCache(dir, evictor, db).also { cache = it }
            }
        }
    }

    fun buildDataSourceFactory(context: Context): DataSource.Factory {
        val appCtx = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("AetherTV/1.0 (AppleTV Aerial)")
        val upstream = DefaultDataSource.Factory(appCtx, httpFactory)

        return runCatching {
            CacheDataSource.Factory()
                .setCache(get(appCtx))
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }.getOrElse { upstream }
    }

    fun isCached(context: Context, uri: String): Boolean {
        if (uri.isBlank()) return false
        if (!uri.startsWith("http")) {
            val path = uri.removePrefix("file://")
            return File(path).isFile
        }
        return runCatching {
            val c = get(context)
            c.getCachedSpans(uri).sumOf { it.length } >= 64 * 1024L
        }.getOrDefault(false)
    }

    fun cacheSizeBytes(context: Context): Long {
        val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
        return runCatching {
            cache?.cacheSpace ?: dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    fun clearCache(context: Context) {
        synchronized(this) {
            runCatching {
                val active = cache
                if (active != null) {
                    active.keys.toList().forEach { key ->
                        runCatching { active.removeResource(key) }
                    }
                } else {
                    // When SimpleCache hasn't been opened yet in this process, delete files directly on disk
                    val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
                    if (dir.exists()) dir.deleteRecursively()
                }
            }
        }
    }
}
