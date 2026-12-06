package dev.xdark.aethertv.voice

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import dev.xdark.aethertv.MainActivity
import dev.xdark.aethertv.model.VoiceDefaultTarget
import dev.xdark.aethertv.model.VoiceEngineMode
import dev.xdark.aethertv.vidda.AetherAccessibilityService
import dev.xdark.aethertv.vidda.RemoteBridge
import java.io.File
import java.util.Locale
import org.json.JSONObject

data class VoiceClientOption(
    val packageName: String,
    val label: String,
    val badge: String,
)

data class VoicePrefsSnapshot(
    val engineMode: VoiceEngineMode = VoiceEngineMode.AUTO,
    val defaultTarget: VoiceDefaultTarget = VoiceDefaultTarget.AUTO_CINEMA,
    val preferredYoutubePackage: String = "",
    val preferredRutubePackage: String = "",
    val preferredCinemaPackage: String = "",
)

data class KinopoiskMatch(
    val title: String,
    val details: String?,
    val intent: Intent,
    val matches: Boolean,
)

/**
 * Result of planning a voice search / command:
 * - [Immediate]: execute [run] right after the Siri card finishes (~750ms)
 * - [AsyncKinopoisk]: query Kinopoisk's ContentProvider off the main thread, then launch exact film page
 */
sealed interface VoiceDispatchPlan {
    data class Immediate(val statusLabel: String, val run: () -> Unit) : VoiceDispatchPlan
    data class AsyncKinopoisk(val query: String) : VoiceDispatchPlan
}

/**
 * Fork-aware voice search & app router for Aether TV, matching VoiceKey's exact
 * per-app TV protocols:
 * - TizenTube Cobalt / YouTube TV: `https://www.youtube.com/tv?launch=voice&vs=11&va=search&vaa=...` + `FLAG_ACTIVITY_SINGLE_TOP`
 * - VK Video: `vkvideo://video/search?query=...`
 * - LAMPA: explicit `top.rootu.lampa/.MainActivity` `ACTION_SEARCH` + `FLAG_ACTIVITY_SINGLE_TOP` + cold-start retries (+8s, +16s)
 * - Kinopoisk: `content://ru.kinopoisk.tv.search.kinopoisk.tv/search_suggest_query?limit=10` (off-main-thread, whole-word scoring)
 * - Futuba (priority for Rutube): explicit `ACTION_SEARCH` + Accessibility typer
 * - Rutube TV: Accessibility on-screen keyboard typer with top hint pill
 */
object VoiceAppRouter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingLampaRetries = ArrayList<Runnable>()
    @Volatile
    private var lampaSeenWarm = false

    // Cobalt / YouTube TV native voice search deep link (same URL used by tvOS Siri & VoiceKey)
    private const val YOUTUBE_TV_VOICE_URL =
        "https://www.youtube.com/tv?launch=voice&vs=11&va=search&vaa="
    // VK Video TV native search redirect scheme (TvOpenSearchLinkRedirectAction)
    private const val VK_VIDEO_SEARCH_URL = "vkvideo://video/search?query="
    // Kinopoisk TV global search suggestions ContentProvider (query goes in selectionArgs[0])
    private val KINOPOISK_SUGGEST_URI =
        Uri.parse("content://ru.kinopoisk.tv.search.kinopoisk.tv/search_suggest_query?limit=10")

    private val LAMPA_COLD_RETRY_MS = longArrayOf(8_000L, 16_000L)

    // Priority-ordered catalogs for automatic detection
    private val YOUTUBE_CATALOG = listOf(
        "io.gh.reisxd.tizentube.cobalt" to "TizenTube Cobalt",
        "com.liskovsoft.smarttubetv.beta" to "SmartTube Beta",
        "com.liskovsoft.smarttubetv" to "SmartTube",
        "com.teamsmart.videomanager.tv" to "SmartTube Next",
        "com.google.android.youtube.tv" to "YouTube TV",
        "com.google.android.youtube" to "YouTube",
        "com.google.android.youtube.tvkids" to "YouTube Kids",
    )

    // Futuba FIRST — preferred Rutube fork when installed!
    private val RUTUBE_CATALOG = listOf(
        "me.pnsrc.futuba" to "Futuba (форк Rutube)",
        "ru.rutube.app.tv" to "Rutube TV",
        "ru.rutube.app" to "Rutube",
    )

    private val CINEMA_CATALOG = listOf(
        "top.rootu.lampa" to "LAMPA",
        "com.lampa.app" to "LAMPA",
        "by.st.lampa" to "LAMPA ST",
        "ru.kinopoisk.tv" to "Кинопоиск",
        "com.vk.tv" to "VK Видео",
        "ru.ivi.client" to "Иви",
        "ru.okko.androidtv" to "Okko",
        "ru.more.play" to "Wink / More.tv",
    )

    const val PKG_FUTUBA = "me.pnsrc.futuba"
    const val PKG_RUTUBE_TV = "ru.rutube.app.tv"
    const val PKG_RUTUBE_OLD = "ru.rutube.app"
    const val PKG_TIZENTUBE = "io.gh.reisxd.tizentube.cobalt"
    const val PKG_LAMPA = "top.rootu.lampa"
    const val PKG_KINOPOISK = "ru.kinopoisk.tv"
    const val PKG_VK_VIDEO = "com.vk.tv"

    fun readVoicePrefs(context: Context): VoicePrefsSnapshot {
        val f = File(context.filesDir, "aether_prefs.json")
        val json = runCatching { if (f.isFile) JSONObject(f.readText()) else null }.getOrNull()
        if (json == null) return VoicePrefsSnapshot()
        return VoicePrefsSnapshot(
            engineMode = VoiceEngineMode.byId(json.optString("voiceEngineModeId", VoiceEngineMode.AUTO.id)),
            defaultTarget = VoiceDefaultTarget.byId(json.optString("voiceDefaultTargetId", VoiceDefaultTarget.AUTO_CINEMA.id)),
            preferredYoutubePackage = json.optString("preferredYoutubePackage", ""),
            preferredRutubePackage = json.optString("preferredRutubePackage", ""),
            preferredCinemaPackage = json.optString("preferredCinemaPackage", ""),
        )
    }

    fun listInstalledYoutubeClients(context: Context): List<VoiceClientOption> =
        listClientsForCatalog(
            context = context,
            catalog = YOUTUBE_CATALOG,
            extraMatcher = { pkg, label ->
                val p = pkg.lowercase()
                val l = label.lowercase()
                ("youtube" in p || "smarttube" in p || "tizentube" in p || "youtube" in l || "smarttube" in l || "tizentube" in l) &&
                    "rutube" !in p && "futuba" !in p
            },
        )

    fun listInstalledRutubeClients(context: Context): List<VoiceClientOption> =
        listClientsForCatalog(
            context = context,
            catalog = RUTUBE_CATALOG,
            extraMatcher = { pkg, label ->
                val p = pkg.lowercase()
                val l = label.lowercase()
                "rutube" in p || "futuba" in p || "rutube" in l || "futuba" in l || "рутуб" in l
            },
        )

    fun listInstalledCinemaClients(context: Context): List<VoiceClientOption> =
        listClientsForCatalog(
            context = context,
            catalog = CINEMA_CATALOG,
            extraMatcher = { pkg, label ->
                val p = pkg.lowercase()
                val l = label.lowercase()
                "lampa" in p || "lampa" in l || "kinopoisk" in p || "hdrezka" in p
            },
        )

    fun resolveYoutubePackage(context: Context, prefs: VoicePrefsSnapshot = readVoicePrefs(context)): String? {
        if (prefs.preferredYoutubePackage.isNotBlank() && isInstalled(context, prefs.preferredYoutubePackage)) {
            return prefs.preferredYoutubePackage
        }
        return listInstalledYoutubeClients(context).firstOrNull()?.packageName
    }

    fun resolveRutubePackage(context: Context, prefs: VoicePrefsSnapshot = readVoicePrefs(context)): String? {
        if (prefs.preferredRutubePackage.isNotBlank() && isInstalled(context, prefs.preferredRutubePackage)) {
            return prefs.preferredRutubePackage
        }
        return listInstalledRutubeClients(context).firstOrNull()?.packageName
    }

    fun resolveCinemaPackage(context: Context, prefs: VoicePrefsSnapshot = readVoicePrefs(context)): String? {
        if (prefs.preferredCinemaPackage.isNotBlank() && isInstalled(context, prefs.preferredCinemaPackage)) {
            return prefs.preferredCinemaPackage
        }
        return listInstalledCinemaClients(context).firstOrNull()?.packageName
    }

    fun resolveLampaPackage(context: Context, prefs: VoicePrefsSnapshot = readVoicePrefs(context)): String? {
        if (prefs.preferredCinemaPackage.contains("lampa", ignoreCase = true) &&
            isInstalled(context, prefs.preferredCinemaPackage)
        ) {
            return prefs.preferredCinemaPackage
        }
        return listInstalledCinemaClients(context)
            .firstOrNull { it.packageName.contains("lampa", ignoreCase = true) }
            ?.packageName
    }

    fun categoryForPackage(pkg: String?): VoiceAppCategory? {
        if (pkg.isNullOrBlank()) return null
        return when {
            pkg == PKG_FUTUBA || pkg == PKG_RUTUBE_TV || pkg == PKG_RUTUBE_OLD -> VoiceAppCategory.RUTUBE
            isYoutubePackage(pkg) -> VoiceAppCategory.YOUTUBE
            pkg.contains("lampa", ignoreCase = true) -> VoiceAppCategory.LAMPA
            pkg == PKG_KINOPOISK -> VoiceAppCategory.KINOPOISK
            pkg == PKG_VK_VIDEO -> VoiceAppCategory.VK_VIDEO
            else -> null
        }
    }

    /**
     * Plans execution of a parsed [VoiceIntent]. The returned [VoiceDispatchPlan.Immediate.run]
     * should be invoked AFTER [VoiceOverlayActivity.finish] so `FLAG_ACTIVITY_SINGLE_TOP`
     * delivers `onNewIntent` cleanly to the target app!
     */
    fun plan(
        context: Context,
        intent: VoiceIntent,
        foregroundPackage: String?,
    ): VoiceDispatchPlan {
        cancelPendingLampaRetries()
        val appCtx = context.applicationContext
        val prefs = readVoicePrefs(appCtx)
        return when (intent) {
            is VoiceIntent.SystemCommand -> VoiceDispatchPlan.Immediate(intent.feedback) {
                RemoteBridge.sendVoiceSystemCmd(appCtx, intent.cmd, intent.argInt)
            }
            is VoiceIntent.OpenPackage -> VoiceDispatchPlan.Immediate("Открываю ${intent.appLabel}") {
                launchPackage(appCtx, intent.packageName)
            }
            is VoiceIntent.OpenCategory -> planOpenCategory(appCtx, intent.category, prefs)
            is VoiceIntent.SearchCategory -> planSearchCategory(appCtx, intent.category, intent.query, prefs, foregroundPackage)
            is VoiceIntent.SearchDefault -> {
                // If the user is already inside a known searchable TV app (e.g. TizenTube, VK, LAMPA,
                // Kinopoisk, Futuba, Rutube) and speaks a plain phrase without naming another app,
                // search RIGHT INSIDE the app currently on screen!
                val fgCat = categoryForPackage(foregroundPackage)
                if (fgCat != null) {
                    planSearchCategory(appCtx, fgCat, intent.query, prefs, foregroundPackage)
                } else {
                    planSearchDefault(appCtx, intent.query, prefs, foregroundPackage)
                }
            }
        }
    }

    /**
     * Plans search inside the currently foregrounded app (used by long-press Mic / IN_APP mode).
     */
    fun planInForegroundApp(
        context: Context,
        foregroundPackage: String?,
        query: String,
        hasFocusedEditableField: Boolean,
    ): VoiceDispatchPlan {
        cancelPendingLampaRetries()
        val appCtx = context.applicationContext
        val fg = foregroundPackage.orEmpty()
        val prefs = readVoicePrefs(appCtx)

        // 1. Universal dictation: if ANY non-launcher app has a focused editable field, inject text!
        if (hasFocusedEditableField && fg != appCtx.packageName) {
            return VoiceDispatchPlan.Immediate("Ввод: $query") {
                RemoteBridge.sendVoiceRunTyper(appCtx, AppSearchTypers.KIND_FOCUSED_FIELD, query, submit = true)
            }
        }

        // 2. Known searchable foreground app -> exact native search protocol!
        val fgCat = categoryForPackage(fg)
        if (fgCat != null) {
            return planSearchCategory(appCtx, fgCat, query, prefs, fg, explicitPackage = fg)
        }

        if (fg == appCtx.packageName) {
            return VoiceDispatchPlan.Immediate("Поиск Aether: $query") {
                openAetherQuickSearch(appCtx, query)
            }
        }

        return if (RemoteBridge.isAccessibilityEnabledInSystem(appCtx)) {
            VoiceDispatchPlan.Immediate("Ввод: $query") {
                RemoteBridge.sendVoiceRunTyper(appCtx, AppSearchTypers.KIND_FOCUSED_FIELD, query, submit = true)
            }
        } else {
            VoiceDispatchPlan.Immediate("Поиск Aether: $query") {
                openAetherQuickSearch(appCtx, query)
            }
        }
    }

    private fun planOpenCategory(
        appCtx: Context,
        cat: VoiceAppCategory,
        prefs: VoicePrefsSnapshot,
    ): VoiceDispatchPlan {
        val pkg = when (cat) {
            VoiceAppCategory.YOUTUBE -> resolveYoutubePackage(appCtx, prefs)
            VoiceAppCategory.RUTUBE -> resolveRutubePackage(appCtx, prefs)
            VoiceAppCategory.LAMPA -> resolveLampaPackage(appCtx, prefs)
            VoiceAppCategory.KINOPOISK -> PKG_KINOPOISK.takeIf { isInstalled(appCtx, it) }
            VoiceAppCategory.VK_VIDEO -> PKG_VK_VIDEO.takeIf { isInstalled(appCtx, it) }
        } ?: return VoiceDispatchPlan.Immediate("Приложение не установлено") {}

        return VoiceDispatchPlan.Immediate("Открываю ${appLabel(appCtx, pkg)}") {
            launchPackage(appCtx, pkg)
        }
    }

    private fun planSearchCategory(
        appCtx: Context,
        cat: VoiceAppCategory,
        query: String,
        prefs: VoicePrefsSnapshot,
        foregroundPackage: String?,
        explicitPackage: String? = null,
    ): VoiceDispatchPlan {
        return when (cat) {
            VoiceAppCategory.YOUTUBE -> {
                val pkg = explicitPackage ?: resolveYoutubePackage(appCtx, prefs)
                    ?: return VoiceDispatchPlan.Immediate("YouTube не найден → Поиск Aether") {
                        openAetherQuickSearch(appCtx, query)
                    }
                VoiceDispatchPlan.Immediate("Ищу в ${appLabel(appCtx, pkg)}") {
                    searchInYoutube(appCtx, pkg, query)
                }
            }
            VoiceAppCategory.RUTUBE -> {
                val pkg = explicitPackage ?: resolveRutubePackage(appCtx, prefs)
                    ?: return VoiceDispatchPlan.Immediate("Rutube / Futuba не найден → Поиск Aether") {
                        openAetherQuickSearch(appCtx, query)
                    }
                val alreadyFg = pkg == foregroundPackage
                VoiceDispatchPlan.Immediate("Ищу в ${appLabel(appCtx, pkg)}") {
                    if (pkg == PKG_FUTUBA) {
                        searchInFutuba(appCtx, query, alreadyForeground = alreadyFg)
                    } else {
                        searchInRutube(appCtx, pkg, query, alreadyForeground = alreadyFg)
                    }
                }
            }
            VoiceAppCategory.LAMPA -> {
                val pkg = explicitPackage ?: resolveLampaPackage(appCtx, prefs)
                    ?: return VoiceDispatchPlan.Immediate("LAMPA не найдена → Поиск Aether") {
                        openAetherQuickSearch(appCtx, query)
                    }
                VoiceDispatchPlan.Immediate("Ищу в ${appLabel(appCtx, pkg)}") {
                    searchInLampa(appCtx, pkg, query, foregroundPackage)
                }
            }
            VoiceAppCategory.KINOPOISK -> {
                if (!isInstalled(appCtx, PKG_KINOPOISK)) {
                    VoiceDispatchPlan.Immediate("Кинопоиск не найден → Поиск Aether") {
                        openAetherQuickSearch(appCtx, query)
                    }
                } else {
                    VoiceDispatchPlan.AsyncKinopoisk(query)
                }
            }
            VoiceAppCategory.VK_VIDEO -> {
                if (!isInstalled(appCtx, PKG_VK_VIDEO)) {
                    VoiceDispatchPlan.Immediate("VK Видео не найдено → Поиск Aether") {
                        openAetherQuickSearch(appCtx, query)
                    }
                } else {
                    VoiceDispatchPlan.Immediate("Ищу в VK Видео") {
                        searchInVkVideo(appCtx, query)
                    }
                }
            }
        }
    }

    private fun planSearchDefault(
        appCtx: Context,
        query: String,
        prefs: VoicePrefsSnapshot,
        foregroundPackage: String?,
    ): VoiceDispatchPlan {
        return when (prefs.defaultTarget) {
            VoiceDefaultTarget.AUTO_CINEMA -> {
                val cinema = resolveCinemaPackage(appCtx, prefs)
                when {
                    cinema == null -> VoiceDispatchPlan.Immediate("Поиск Aether: $query") {
                        openAetherQuickSearch(appCtx, query)
                    }
                    cinema.contains("lampa", ignoreCase = true) ->
                        planSearchCategory(appCtx, VoiceAppCategory.LAMPA, query, prefs, foregroundPackage, cinema)
                    cinema == PKG_KINOPOISK -> VoiceDispatchPlan.AsyncKinopoisk(query)
                    cinema == PKG_VK_VIDEO ->
                        planSearchCategory(appCtx, VoiceAppCategory.VK_VIDEO, query, prefs, foregroundPackage, cinema)
                    else -> VoiceDispatchPlan.Immediate("Ищу в ${appLabel(appCtx, cinema)}") {
                        searchGenericPackage(appCtx, cinema, query)
                    }
                }
            }
            VoiceDefaultTarget.YOUTUBE -> planSearchCategory(appCtx, VoiceAppCategory.YOUTUBE, query, prefs, foregroundPackage)
            VoiceDefaultTarget.RUTUBE -> planSearchCategory(appCtx, VoiceAppCategory.RUTUBE, query, prefs, foregroundPackage)
            VoiceDefaultTarget.QUICK_SEARCH -> VoiceDispatchPlan.Immediate("Поиск Aether: $query") {
                openAetherQuickSearch(appCtx, query)
            }
            VoiceDefaultTarget.GOOGLE_PANEL -> VoiceDispatchPlan.Immediate("Google: $query") {
                if (!openGoogleVoicePanel(appCtx, query)) {
                    openAetherQuickSearch(appCtx, query)
                }
            }
        }
    }

    // --- Exact Proven Per-App TV Search Protocols ---

    private fun searchInYoutube(context: Context, pkg: String, query: String) {
        val encoded = Uri.encode(query)
        val cobaltTvUrl = Uri.parse(YOUTUBE_TV_VOICE_URL + encoded)

        // 1. TizenTube Cobalt & YouTube TV: Cobalt native voice search deep link + SINGLE_TOP
        if (pkg == PKG_TIZENTUBE || pkg == "com.google.android.youtube.tv") {
            val view = Intent(Intent.ACTION_VIEW, cobaltTvUrl).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (tryStart(context, view)) return
        }

        // 2. SmartTube / SmartTube Beta / YouTube forks: ACTION_SEARCH first, then Cobalt TV URL, then standard URL
        val search = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, query)
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (tryStart(context, search)) return

        val cobaltFallback = Intent(Intent.ACTION_VIEW, cobaltTvUrl).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (tryStart(context, cobaltFallback)) return

        val webFallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (tryStart(context, webFallback)) return

        launchPackage(context, pkg)
    }

    private fun searchInLampa(context: Context, pkg: String, query: String, foreground: String?) {
        cancelPendingLampaRetries()

        val search = Intent(Intent.ACTION_SEARCH).apply {
            if (pkg == PKG_LAMPA) {
                component = ComponentName(PKG_LAMPA, "$PKG_LAMPA.MainActivity")
            } else {
                setPackage(pkg)
            }
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val cold = pkg != foreground && !lampaSeenWarm
        if (tryStart(context, search)) {
            lampaSeenWarm = true
            // LAMPA started cold drops its initial search intent while bootstrapping JS plugins;
            // re-delivering the same SINGLE_TOP ACTION_SEARCH after 8s and 16s reliably triggers search!
            if (cold) {
                for (delayMs in LAMPA_COLD_RETRY_MS) {
                    val r = Runnable { tryStart(context, search) }
                    pendingLampaRetries.add(r)
                    mainHandler.postDelayed(r, delayMs)
                }
            }
            return
        }

        // Fallback for non-standard LAMPA forks
        val fallback = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (tryStart(context, fallback)) return
        launchPackage(context, pkg)
    }

    private fun cancelPendingLampaRetries() {
        for (r in pendingLampaRetries) {
            mainHandler.removeCallbacks(r)
        }
        pendingLampaRetries.clear()
    }

    /**
     * Blocking ContentProvider query to Kinopoisk TV's Android TV Global Search provider.
     * MUST be called off the main thread!
     */
    fun findInKinopoisk(context: Context, query: String): KinopoiskMatch? {
        val wanted = comparable(query)
        var best: KinopoiskMatch? = null
        var bestScore = -1
        runCatching {
            context.contentResolver.query(
                KINOPOISK_SUGGEST_URI,
                null,
                null,
                arrayOf(query),
                null,
            )?.use { c ->
                val dataIdx = c.getColumnIndex(SearchManager.SUGGEST_COLUMN_INTENT_DATA)
                val titleIdx = c.getColumnIndex(SearchManager.SUGGEST_COLUMN_TEXT_1)
                val detailsIdx = c.getColumnIndex(SearchManager.SUGGEST_COLUMN_TEXT_2)
                val actionIdx = c.getColumnIndex(SearchManager.SUGGEST_COLUMN_INTENT_ACTION)
                while (c.moveToNext()) {
                    val data = if (dataIdx >= 0) c.getString(dataIdx) else null
                    if (data.isNullOrBlank()) continue
                    val title = (if (titleIdx >= 0) c.getString(titleIdx) else null).orEmpty()
                    val details = if (detailsIdx >= 0) c.getString(detailsIdx) else null
                    val have = comparable(title)
                    val h = " $have "
                    val w = " $wanted "
                    val score = when {
                        have == wanted -> 3
                        h.startsWith(w) || (have.isNotEmpty() && w.startsWith(h)) -> 2
                        h.contains(w) -> 1
                        else -> 0
                    }
                    if (score > bestScore) {
                        val action = (if (actionIdx >= 0) c.getString(actionIdx) else null) ?: Intent.ACTION_VIEW
                        val openIntent = Intent(action, Uri.parse(data)).apply {
                            setPackage(PKG_KINOPOISK)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        best = KinopoiskMatch(
                            title = title,
                            details = details,
                            intent = openIntent,
                            matches = score >= 2,
                        )
                        bestScore = score
                    }
                }
            }
        }
        return best
    }

    fun openKinopoiskFallback(context: Context) {
        launchPackage(context, PKG_KINOPOISK)
    }

    private fun searchInVkVideo(context: Context, query: String) {
        // Exact VK Video TV deep link: vkvideo://video/search?query=<encoded>
        val vkUri = Uri.parse(VK_VIDEO_SEARCH_URL + Uri.encode(query))
        val deep = Intent(Intent.ACTION_VIEW, vkUri).apply {
            setPackage(PKG_VK_VIDEO)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, deep)) return

        val search = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(PKG_VK_VIDEO)
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, search)) return
        launchPackage(context, PKG_VK_VIDEO)
    }

    private fun searchInFutuba(context: Context, query: String, alreadyForeground: Boolean) {
        // Cold-started Futuba accepts ACTION_SEARCH directly; warm-running Futuba is typed into by AppSearchTypers!
        val search = Intent(Intent.ACTION_SEARCH).apply {
            component = ComponentName(PKG_FUTUBA, "$PKG_FUTUBA.MainActivity")
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!tryStart(context, search) && !alreadyForeground) {
            launchPackage(context, PKG_FUTUBA)
        }
        RemoteBridge.sendVoiceRunTyper(context, AppSearchTypers.KIND_FUTUBA, query, submit = true)
    }

    private fun searchInRutube(context: Context, pkg: String, query: String, alreadyForeground: Boolean) {
        if (!alreadyForeground) {
            launchPackage(context, pkg)
        }
        RemoteBridge.sendVoiceRunTyper(context, AppSearchTypers.KIND_RUTUBE, query, submit = true)
    }

    private fun searchGenericPackage(context: Context, pkg: String, query: String) {
        val search = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, search)) return
        launchPackage(context, pkg)
    }

    fun openAetherQuickSearch(context: Context, prefillQuery: String? = null) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            putExtra(AetherAccessibilityService.EXTRA_OPEN_SEARCH, true)
            if (!prefillQuery.isNullOrBlank()) {
                putExtra(AetherAccessibilityService.EXTRA_SEARCH_QUERY, prefillQuery)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    private fun openGoogleVoicePanel(context: Context, query: String): Boolean {
        val intent = Intent(Intent.ACTION_SEARCH).apply {
            component = ComponentName(
                VoiceServiceInstaller.VOICE_SERVICE_PKG,
                VoiceServiceInstaller.KATNISS_VOICE_ACTIVITY,
            )
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return tryStart(context, intent)
    }

    private fun isYoutubePackage(pkg: String): Boolean =
        YOUTUBE_CATALOG.any { it.first == pkg } ||
            pkg.contains("youtube", ignoreCase = true) ||
            pkg.contains("smarttube", ignoreCase = true) ||
            pkg.contains("tizentube", ignoreCase = true)

    private fun listClientsForCatalog(
        context: Context,
        catalog: List<Pair<String, String>>,
        extraMatcher: (String, String) -> Boolean,
    ): List<VoiceClientOption> {
        val pm = context.packageManager
        val result = ArrayList<VoiceClientOption>()
        val seen = HashSet<String>()

        for ((pkg, fallbackTitle) in catalog) {
            if (isInstalled(context, pkg)) {
                seen.add(pkg)
                result.add(
                    VoiceClientOption(
                        packageName = pkg,
                        label = appLabel(context, pkg).ifBlank { fallbackTitle },
                        badge = pkg,
                    ),
                )
            }
        }

        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        )
        for (intent in intents) {
            val list = runCatching { pm.queryIntentActivities(intent, 0) }.getOrNull().orEmpty()
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg in seen || pkg == context.packageName) continue
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                if (extraMatcher(pkg, label)) {
                    seen.add(pkg)
                    result.add(VoiceClientOption(pkg, label, pkg))
                }
            }
        }
        return result
    }

    fun isInstalled(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)

    fun appLabel(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(info).toString()
    }.getOrDefault(packageName)

    private fun comparable(s: String): String = s
        .lowercase(Locale.forLanguageTag("ru"))
        .replace('ё', 'е')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    private fun launchPackage(context: Context, packageName: String) {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
            ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun tryStart(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
