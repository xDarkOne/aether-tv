package dev.xdark.aethertv.vidda

import android.content.Context
import android.content.Intent
import android.view.inputmethod.InputMethodManager
import java.io.File
import org.json.JSONArray

/**
 * Tracks recently used apps across the system (via Accessibility window changes and launcher starts)
 * to power the tvOS App Switcher (double-press Home).
 */
class RecentAppsTracker(private val context: Context) {
    private val file = File(context.filesDir, "recent_apps.json")
    private val recents = ArrayDeque<String>()
    private val imePackages: Set<String> by lazy {
        runCatching {
            context.getSystemService(InputMethodManager::class.java)
                ?.inputMethodList
                ?.map { it.packageName }
                ?.toSet()
        }.getOrNull().orEmpty()
    }

    @Volatile
    var foregroundPackage: String? = null
        private set

    init {
        load()
    }

    @Synchronized
    fun onWindowChanged(packageName: String) {
        foregroundPackage = packageName
        if (!isTrackable(packageName)) return
        if (recents.firstOrNull() == packageName) return
        recents.remove(packageName)
        recents.addFirst(packageName)
        while (recents.size > MAX_RECENTS) recents.removeLast()
        save()
    }

    @Synchronized
    fun forget(packageName: String) {
        if (recents.remove(packageName)) save()
    }

    @Synchronized
    fun list(): List<String> = recents.toList()

    private fun isTrackable(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == context.packageName) return false
        if (pkg in IGNORED_PACKAGES || pkg in imePackages) return false
        val pm = context.packageManager
        val launchable = pm.getLeanbackLaunchIntentForPackage(pkg) != null ||
            pm.getLaunchIntentForPackage(pkg) != null
        return launchable
    }

    private fun load() {
        if (!file.isFile) return
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val pkg = arr.optString(i)
                if (pkg.isNotBlank() && pkg !in recents && recents.size < MAX_RECENTS) {
                    recents.addLast(pkg)
                }
            }
        }
    }

    private fun save() {
        runCatching {
            val arr = JSONArray()
            recents.forEach { arr.put(it) }
            file.writeText(arr.toString())
        }
    }

    companion object {
        private const val MAX_RECENTS = 10
        private val IGNORED_PACKAGES = setOf(
            "com.android.systemui",
            "com.jamdeo.tv.vod",
            "com.oversea.aslauncher",
            "com.keylab.speech.view.vidaa",
            "com.hisense.widget.pro",
            "com.android.tv.settings",
            "com.google.android.tvlauncher",
        )
    }
}
