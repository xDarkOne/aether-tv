package dev.xdark.aethertv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.xdark.aethertv.model.AdbStatus
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.model.MediaChannelRow
import dev.xdark.aethertv.model.TvMediaSnapshot
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.vidda.AdbShellResult
import dev.xdark.aethertv.vidda.LocalAdbClient
import dev.xdark.aethertv.vidda.TvProviderShell
import java.io.File
import java.net.URLDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

data class TvMediaLoadResult(
    val snapshot: TvMediaSnapshot,
    val adbStatus: AdbStatus,
)

class TvMediaRepository(
    private val context: Context,
    private val adb: LocalAdbClient,
) {
    private val cacheFile = File(context.filesDir, "tv_media_cache.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun loadCached(): TvMediaSnapshot = withContext(Dispatchers.IO) {
        if (!cacheFile.isFile) return@withContext TvMediaSnapshot()
        runCatching { json.decodeFromString<TvMediaSnapshot>(cacheFile.readText()) }
            .getOrDefault(TvMediaSnapshot())
    }

    suspend fun refresh(
        appLabels: Map<String, String>,
        offerAuthPrompt: Boolean = false,
    ): TvMediaLoadResult = withContext(Dispatchers.IO) {
        if (!DevicePlatform.isVidda(context)) {
            val direct = queryDirectTvProvider(appLabels)
            if (direct != null) {
                runCatching { cacheFile.writeText(json.encodeToString(direct)) }
                return@withContext TvMediaLoadResult(direct, AdbStatus.UNAVAILABLE)
            }
            if (!offerAuthPrompt) {
                return@withContext TvMediaLoadResult(loadCached(), AdbStatus.UNAVAILABLE)
            }
        }

        val apk = context.packageCodePath.replace("'", "'\\''")
        val cmd = buildString {
            append("CLASSPATH='").append(apk).append("' app_process /system/bin ")
            append(TvProviderShell::class.java.name)
            append(" channel ").append(CHANNEL_COLS)
            append(" preview_program ").append(PREVIEW_COLS)
            append(" watch_next_program ").append(WATCH_NEXT_COLS)
        }

        when (val res = adb.shell(cmd, offerKey = offerAuthPrompt, timeoutMillis = 9_000)) {
            is AdbShellResult.Unauthorized -> {
                TvMediaLoadResult(loadCached(), AdbStatus.NEEDS_AUTH)
            }
            is AdbShellResult.Unavailable -> {
                TvMediaLoadResult(loadCached(), AdbStatus.UNAVAILABLE)
            }
            is AdbShellResult.Ok -> {
                val parsed = parseShellOutput(res.output, appLabels)
                if (parsed != null) {
                    runCatching { cacheFile.writeText(json.encodeToString(parsed)) }
                    TvMediaLoadResult(parsed, AdbStatus.CONNECTED)
                } else {
                    TvMediaLoadResult(loadCached(), AdbStatus.CONNECTED)
                }
            }
        }
    }

    private fun queryDirectTvProvider(appLabels: Map<String, String>): TvMediaSnapshot? {
        val channelsJson = queryTableJson("channel", CHANNEL_COLS.split(',')) ?: return null
        val previewJson = queryTableJson("preview_program", PREVIEW_COLS.split(',')) ?: JSONArray()
        val watchNextJson = queryTableJson("watch_next_program", WATCH_NEXT_COLS.split(',')) ?: JSONArray()
        return buildSnapshotFromJson(channelsJson, previewJson, watchNextJson, appLabels)
    }

    private fun queryTableJson(table: String, cols: List<String>): JSONArray? = runCatching {
        val uri = Uri.parse("content://android.media.tv/$table")
        val arr = JSONArray()
        context.contentResolver.query(uri, cols.toTypedArray(), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val obj = JSONObject()
                for (i in 0 until c.columnCount) {
                    val name = c.getColumnName(i)
                    when (c.getType(i)) {
                        android.database.Cursor.FIELD_TYPE_INTEGER -> obj.put(name, c.getLong(i))
                        android.database.Cursor.FIELD_TYPE_FLOAT -> obj.put(name, c.getDouble(i))
                        android.database.Cursor.FIELD_TYPE_STRING -> obj.put(name, c.getString(i))
                        else -> obj.put(name, JSONObject.NULL)
                    }
                }
                arr.put(obj)
            }
        } ?: return null
        arr
    }.getOrNull()

    private fun parseShellOutput(output: String, appLabels: Map<String, String>): TvMediaSnapshot? {
        val channelsJson = extractArray(output, "channel") ?: return null
        val previewJson = extractArray(output, "preview_program") ?: JSONArray()
        val watchNextJson = extractArray(output, "watch_next_program") ?: JSONArray()
        return buildSnapshotFromJson(channelsJson, previewJson, watchNextJson, appLabels)
    }

    private fun buildSnapshotFromJson(
        channelsJson: JSONArray,
        previewJson: JSONArray,
        watchNextJson: JSONArray,
        appLabels: Map<String, String>,
    ): TvMediaSnapshot {
        val installedCache = HashMap<String, Boolean>()
        fun isInstalled(pkg: String): Boolean = installedCache.getOrPut(pkg) {
            runCatching { context.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
        }

        val rawWatchNext = buildList {
            for (i in 0 until watchNextJson.length()) {
                val row = watchNextJson.optJSONObject(i) ?: continue
                val pkg = row.optString("package_name")
                if (pkg.isBlank() || !isInstalled(pkg)) continue
                parseMediaRow(row, appLabels, prefix = "wn")?.let { add(it) }
            }
        }
        val balancedWatchNext = balanceWatchNext(rawWatchNext)

        val programsByChannel = mutableMapOf<Long, MutableList<MediaCard>>()
        for (i in 0 until previewJson.length()) {
            val row = previewJson.optJSONObject(i) ?: continue
            val chId = row.optLong("channel_id", -1L)
            if (chId < 0L) continue
            val pkg = row.optString("package_name")
            if (pkg.isBlank() || !isInstalled(pkg)) continue
            val card = parseMediaRow(row, appLabels, prefix = "ch$chId") ?: continue
            programsByChannel.getOrPut(chId) { mutableListOf() }.add(card)
        }

        val channels = buildList {
            for (i in 0 until channelsJson.length()) {
                val ch = channelsJson.optJSONObject(i) ?: continue
                val id = ch.optLong("_id", -1L)
                val pkg = ch.optString("package_name").takeIf { it.isNotBlank() } ?: continue
                if (!isInstalled(pkg)) continue
                val browsable = ch.optInt("browsable", 1)
                if (browsable == 0) continue
                val items = programsByChannel[id].orEmpty()
                if (items.isEmpty()) continue
                val rawName = ch.optString("display_name").takeIf { it.isNotBlank() } ?: "Рекомендации"
                val appLabel = friendlyAppName(pkg, appLabels)
                add(
                    MediaChannelRow(
                        channelId = id,
                        packageName = pkg,
                        appLabel = appLabel,
                        title = rawName,
                        items = items.take(18),
                    ),
                )
            }
        }.sortedByDescending { channelPriority(it.packageName, it.title) }

        return TvMediaSnapshot(
            watchNext = balancedWatchNext,
            channels = channels,
            updatedAtMillis = System.currentTimeMillis(),
        )
    }

    private fun parseMediaRow(
        row: JSONObject,
        appLabels: Map<String, String>,
        prefix: String,
    ): MediaCard? {
        val pkg = row.optString("package_name").takeIf { it.isNotBlank() } ?: return null
        val title = row.optString("title").trim().takeIf { it.isNotBlank() } ?: return null
        val id = "$prefix:${row.optLong("_id", title.hashCode().toLong())}"
        val rawDesc = row.optString("short_description").takeIf { it.isNotBlank() && it != "null" }
        val poster = row.optString("poster_art_uri").takeIf {
            it.startsWith("http://") || it.startsWith("https://")
        }
        val intentUri = row.optString("intent_uri").takeIf { it.isNotBlank() && it != "null" }
        val aspect = row.optInt("poster_art_aspect_ratio", -1)
        val duration = row.optLong("duration_millis", 0L)
        val position = row.optLong("last_playback_position_millis", 0L)
        val engaged = row.optLong("last_engagement_time_utc_millis", 0L)

        val progress = if (duration > 10_000L && position > 1_000L) {
            (position.toFloat() / duration.toFloat()).coerceIn(0.03f, 0.99f)
        } else {
            null
        }

        // Enrich LAMPA cards with high-res TMDB backdrop, rating & year embedded in lampaCardJSON
        val lampaMeta = if (pkg == "top.rootu.lampa" && intentUri != null) {
            extractLampaMeta(intentUri)
        } else {
            null
        }

        val isPortrait = aspect == 3 || aspect == 4 ||
            (poster != null && (poster.contains("/460x690") || poster.contains("imagetmdb.com/t/p/w300")))

        return MediaCard(
            id = id,
            packageName = pkg,
            appLabel = friendlyAppName(pkg, appLabels),
            title = title,
            subtitle = rawDesc ?: lampaMeta?.overview,
            posterUrl = poster ?: lampaMeta?.poster,
            backdropUrl = lampaMeta?.backdrop ?: poster,
            intentUri = intentUri,
            progressFraction = progress,
            ratingText = lampaMeta?.rating,
            yearText = lampaMeta?.year,
            lastEngagementMillis = engaged,
            isPortraitPoster = isPortrait,
        )
    }

    /**
     * Monet Launcher best practice: interleave Watch Next items round-robin across apps
     * so no single service dominates the Continue Watching strip.
     */
    private fun balanceWatchNext(items: List<MediaCard>): List<MediaCard> {
        if (items.size <= 1) return items
        val grouped = items
            .sortedByDescending { it.lastEngagementMillis }
            .groupBy { it.packageName }
            .values
            .sortedByDescending { list -> list.maxOfOrNull { it.lastEngagementMillis } ?: 0L }
            .map { it.take(3).toMutableList() }

        val result = mutableListOf<MediaCard>()
        var added = true
        while (added && result.size < 16) {
            added = false
            for (bucket in grouped) {
                if (bucket.isNotEmpty()) {
                    result += bucket.removeAt(0)
                    added = true
                }
            }
        }
        return result
    }

    private fun extractArray(output: String, table: String): JSONArray? {
        val prefix = "AETHER_TV_JSON=$table\t"
        val line = output.lineSequence().firstOrNull { it.startsWith(prefix) } ?: return null
        return runCatching { JSONArray(line.removePrefix(prefix)) }.getOrNull()
    }

    private data class LampaMeta(
        val backdrop: String?,
        val poster: String?,
        val rating: String?,
        val year: String?,
        val overview: String?,
    )

    private fun extractLampaMeta(intentUri: String): LampaMeta? {
        val marker = "S.lampaCardJSON="
        val start = intentUri.indexOf(marker)
        if (start < 0) return null
        val tail = intentUri.substring(start + marker.length)
        val end = tail.indexOf(';').takeIf { it >= 0 } ?: tail.length
        val encoded = tail.substring(0, end)
        return runCatching {
            val decoded = Uri.decode(encoded)
            val obj = JSONObject(decoded)
            val bg = obj.optString("background_image").takeIf { it.startsWith("http") }
            val img = obj.optString("img").takeIf { it.startsWith("http") }
            val kp = obj.optDouble("kp_rating", 0.0)
            val vote = obj.optDouble("vote_average", 0.0)
            val ratingNum = if (kp > 0.5) kp else vote
            val rating = if (ratingNum > 0.5) String.format(java.util.Locale.US, "%.1f", ratingNum) else null
            val date = obj.optString("release_date").ifBlank { obj.optString("first_air_date") }
            val year = date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }
            val overview = if (obj.isNull("overview")) null else obj.optString("overview").takeIf { it.isNotBlank() }
            LampaMeta(bg, img, rating, year, overview)
        }.getOrNull()
    }

    private fun friendlyAppName(pkg: String, labels: Map<String, String>): String {
        return labels[pkg] ?: when (pkg) {
            "ru.kinopoisk.tv" -> "Кинопоиск"
            "top.rootu.lampa" -> "Netflix"
            "com.vk.tv" -> "VK Видео"
            "ru.rutube.app.tv", "ru.rutube.app" -> "RUTUBE"
            "me.pnsrc.futuba" -> "Futuba"
            "ru.yourok.torrserve" -> "TorrServe"
            "dev.xdark.voicekey" -> "YouTube"
            else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private fun channelPriority(pkg: String, title: String): Int = when {
        pkg == "ru.kinopoisk.tv" -> 100
        pkg == "top.rootu.lampa" && title.contains("Смотрю", ignoreCase = true) -> 95
        pkg == "top.rootu.lampa" && title.contains("История", ignoreCase = true) -> 92
        pkg == "top.rootu.lampa" && title.contains("Рекомендации", ignoreCase = true) -> 88
        pkg == "com.vk.tv" -> 85
        pkg == "ru.rutube.app.tv" -> 80
        pkg == "top.rootu.lampa" -> 70
        else -> 50
    }

    fun launchMediaCard(card: MediaCard): Boolean {
        val uriStr = card.intentUri
        if (!uriStr.isNullOrBlank()) {
            val parsed = runCatching {
                if (uriStr.startsWith("intent:")) {
                    Intent.parseUri(uriStr, Intent.URI_INTENT_SCHEME)
                } else {
                    Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
                        if (card.packageName.isNotBlank()) `package` = card.packageName
                    }
                }
            }.getOrNull()

            if (parsed != null) {
                // Sanitize third-party TvProvider intent against internal component hijacking / URI grant escalation
                parsed.selector = null
                parsed.removeFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                )
                val targetPkg = parsed.component?.packageName ?: parsed.`package`
                val pointsToSelf = targetPkg == context.packageName
                if (!pointsToSelf) {
                    if (targetPkg.isNullOrBlank() && card.packageName.isNotBlank()) {
                        parsed.`package` = card.packageName
                    }
                    parsed.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val ok = runCatching { context.startActivity(parsed); true }.getOrDefault(false)
                    if (ok) return true
                }
            }
        }
        // Fallback: open owning app
        val fallback = context.packageManager.getLeanbackLaunchIntentForPackage(card.packageName)
            ?: context.packageManager.getLaunchIntentForPackage(card.packageName)
            ?: return false
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(fallback); true }.getOrDefault(false)
    }

    private companion object {
        const val CHANNEL_COLS = "_id,package_name,display_name,type,browsable"
        const val PREVIEW_COLS =
            "_id,channel_id,package_name,title,short_description,poster_art_uri,poster_art_aspect_ratio,intent_uri,duration_millis,last_playback_position_millis"
        const val WATCH_NEXT_COLS =
            "_id,package_name,title,short_description,poster_art_uri,poster_art_aspect_ratio,intent_uri,last_engagement_time_utc_millis,duration_millis,last_playback_position_millis"
    }
}
