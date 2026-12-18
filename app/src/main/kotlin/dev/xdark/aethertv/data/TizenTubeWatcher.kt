package dev.xdark.aethertv.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.vidda.AetherNotificationListener
import dev.xdark.aethertv.vidda.LocalAdbClient
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray

/**
 * Tracks recently watched YouTube videos in TizenTube Cobalt via live MediaSession callbacks +
 * local ADB DevTools socket (localabstract:content_shell_devtools_remote).
 * Saves artwork bitmaps locally from MediaMetadata so thumbnails ALWAYS render even if YouTube
 * image CDNs are blocked/throttled!
 */
class TizenTubeWatcher(
    private val context: Context,
    private val adb: LocalAdbClient,
) {
    private val historyFile = File(context.filesDir, "tizentube_history.json")
    private val thumbsDir = File(context.filesDir, "tt_thumbs")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val handler = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var attachedController: MediaController? = null
    private var attachedCallback: MediaController.Callback? = null

    fun startLiveObserver(scope: CoroutineScope, onHistoryUpdated: (List<MediaCard>) -> Unit) {
        runCatching {
            val mgr = context.getSystemService(MediaSessionManager::class.java) ?: return
            val listenerComponent = ComponentName(context, AetherNotificationListener::class.java)
            manager = mgr

            fun attach(controllers: List<MediaController>) {
                val tt = controllers.firstOrNull { it.packageName == TIZENTUBE_PACKAGE }
                if (tt?.sessionToken == attachedController?.sessionToken) return
                attachedCallback?.let { cb -> attachedController?.unregisterCallback(cb) }
                attachedController = tt
                if (tt == null) return

                val cb = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        scope.launch {
                            val list = captureLatestIfAvailable()
                            onHistoryUpdated(list)
                        }
                    }

                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        if (state?.state == PlaybackState.STATE_PAUSED || state?.state == PlaybackState.STATE_PLAYING) {
                            scope.launch {
                                val list = captureLatestIfAvailable()
                                onHistoryUpdated(list)
                            }
                        }
                    }
                }
                attachedCallback = cb
                tt.registerCallback(cb, handler)
                scope.launch {
                    val list = captureLatestIfAvailable()
                    onHistoryUpdated(list)
                }
            }

            val l = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }
            sessionsListener = l
            mgr.addOnActiveSessionsChangedListener(l, listenerComponent, handler)
            attach(mgr.getActiveSessions(listenerComponent))
        }
    }

    fun stopLiveObserver() {
        runCatching {
            attachedCallback?.let { cb -> attachedController?.unregisterCallback(cb) }
            sessionsListener?.let { l -> manager?.removeOnActiveSessionsChangedListener(l) }
        }
        attachedController = null
        attachedCallback = null
        sessionsListener = null
    }

    private val ioMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun loadHistory(): List<MediaCard> = withContext(Dispatchers.IO) {
        ioMutex.lock()
        try {
            if (!historyFile.isFile) return@withContext emptyList()
            runCatching { json.decodeFromString<List<MediaCard>>(historyFile.readText()) }
                .getOrDefault(emptyList())
        } finally {
            ioMutex.unlock()
        }
    }

    suspend fun captureLatestIfAvailable(): List<MediaCard> = withContext(Dispatchers.IO) {
        ioMutex.lock()
        try {
            val current = if (historyFile.isFile) {
                runCatching { json.decodeFromString<List<MediaCard>>(historyFile.readText()) }
                    .getOrDefault(emptyList())
                    .toMutableList()
            } else {
                mutableListOf()
            }
            val liveCard = probeLiveTizenTubeCard()
            if (liveCard != null) {
                val prev = current.firstOrNull { it.id == liveCard.id || it.title.equals(liveCard.title, ignoreCase = true) }
                // Preserve previously captured local thumbnail if the latest metadata temporarily lacked artwork
                val enriched = if (liveCard.posterUrl == null && prev?.posterUrl != null) {
                    liveCard.copy(posterUrl = prev.posterUrl, backdropUrl = prev.backdropUrl ?: prev.posterUrl)
                } else {
                    liveCard
                }
                current.removeAll { it.id == enriched.id || it.title.equals(enriched.title, ignoreCase = true) }
                current.add(0, enriched)
                val trimmed = current.take(MAX_HISTORY)
                runCatching {
                    val encoded = json.encodeToString(trimmed)
                    val tmp = File(historyFile.parentFile, "${historyFile.name}.tmp")
                    tmp.writeText(encoded)
                    if (!tmp.renameTo(historyFile)) {
                        historyFile.writeText(encoded)
                        tmp.delete()
                    }
                    // Prune evicted thumbnails so files/tt_thumbs/ never grows unbounded
                    val keepPaths = trimmed.mapNotNull { it.posterUrl?.removePrefix("file://") }.toSet()
                    thumbsDir.listFiles()?.forEach { f ->
                        if (f.isFile && f.absolutePath !in keepPaths) runCatching { f.delete() }
                    }
                }
                return@withContext trimmed
            }
            current
        } finally {
            ioMutex.unlock()
        }
    }

    private suspend fun probeLiveTizenTubeCard(): MediaCard? {
        // 1. Query DevTools socket via local ADB for exact YouTube videoId + title (Vidda only)
        val devToolsJson = if (DevicePlatform.isVidda(context)) adb.tizenTubePages() else null
        var videoId: String? = null
        var pageTitle: String? = null
        if (!devToolsJson.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(devToolsJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.optString("type") != "page") continue
                    val url = obj.optString("url")
                    val vid = extractVideoId(url)
                    if (vid != null) {
                        videoId = vid
                        pageTitle = obj.optString("title")
                            .removeSuffix(" - YouTube")
                            .trim()
                            .takeIf { it.isNotBlank() }
                        break
                    }
                }
            }
        }

        // 2. Inspect MediaSessionManager for TizenTube title, channel, progress, AND artwork bitmap!
        var sessionTitle: String? = null
        var channelName: String? = null
        var progress: Float? = null
        var metaArtUri: String? = null
        var metaBitmap: Bitmap? = null

        runCatching {
            val mgr = context.getSystemService(MediaSessionManager::class.java)
            val listener = ComponentName(context, AetherNotificationListener::class.java)
            val ctrl: MediaController? = mgr.getActiveSessions(listener)
                .firstOrNull { it.packageName == TIZENTUBE_PACKAGE }
            val meta = ctrl?.metadata
            if (meta != null) {
                sessionTitle = meta.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                    ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }
                channelName = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                    ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf { it.isNotBlank() }
                metaArtUri = meta.getString(MediaMetadata.METADATA_KEY_ART_URI)?.takeIf { it.startsWith("http") }
                    ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)?.takeIf { it.startsWith("http") }
                    ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)?.takeIf { it.startsWith("http") }
                metaBitmap = meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                val dur = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
                val pos = ctrl.playbackState?.position ?: 0L
                if (dur > 10_000L && pos > 1_000L && ctrl.playbackState?.state != PlaybackState.STATE_STOPPED) {
                    progress = (pos.toFloat() / dur.toFloat()).coerceIn(0.03f, 0.99f)
                }
            }
        }

        val finalTitle = sessionTitle ?: pageTitle ?: return null
        val vid = videoId
        val key = vid ?: finalTitle.hashCode().toUInt().toString(16)

        // Persist embedded MediaMetadata bitmap locally (works 100% offline, immune to CDN blocks!)
        val localThumbUri = metaBitmap?.let { bmp -> saveLocalThumb(key, bmp) }
        val remoteThumb = vid?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" } ?: metaArtUri
        val bestThumb = localThumbUri ?: remoteThumb
        val bestBackdrop = localThumbUri ?: vid?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" } ?: metaArtUri
        val intentUri = vid?.let { "https://www.youtube.com/watch?v=$it" }

        return MediaCard(
            id = "tt:$key",
            packageName = TIZENTUBE_PACKAGE,
            appLabel = "TizenTube",
            title = finalTitle,
            subtitle = channelName,
            posterUrl = bestThumb,
            backdropUrl = bestBackdrop,
            intentUri = intentUri,
            progressFraction = progress,
            lastEngagementMillis = System.currentTimeMillis(),
            isPortraitPoster = false,
        )
    }

    private fun saveLocalThumb(key: String, bitmap: Bitmap): String? = runCatching {
        thumbsDir.mkdirs()
        val file = File(thumbsDir, "$key.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        Uri.fromFile(file).toString()
    }.getOrNull()

    private fun extractVideoId(rawUrl: String): String? {
        if (!rawUrl.contains("youtube.com")) return null
        return runCatching {
            val uri = Uri.parse(rawUrl)
            val fromQuery = uri.getQueryParameter("v")
            if (fromQuery != null && VIDEO_ID_REGEX.matches(fromQuery)) return@runCatching fromQuery
            val frag = uri.fragment.orEmpty()
            val route = Uri.parse("https://yt.local/$frag")
            route.getQueryParameter("v")?.takeIf { VIDEO_ID_REGEX.matches(it) }
                ?: Regex("(?:^|[&?/])v=([A-Za-z0-9_-]{11})").find(rawUrl)?.groupValues?.get(1)
        }.getOrNull()
    }

    companion object {
        const val TIZENTUBE_PACKAGE = "io.gh.reisxd.tizentube.cobalt"
        private const val MAX_HISTORY = 6
        private val VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")
    }
}
