package dev.xdark.aethertv.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import dev.xdark.aethertv.model.LauncherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

class AppRepository(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    suspend fun loadApps(includeNoiseArtwork: Boolean = true): List<LauncherApp> = withContext(Dispatchers.IO) {
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val regularIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val leanbackResolved = pm.queryIntentActivities(leanbackIntent, 0)
        val regularResolved = pm.queryIntentActivities(regularIntent, 0)

        val byPackage = LinkedHashMap<String, ResolveInfo>()
        for (info in leanbackResolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName) continue
            byPackage.putIfAbsent(pkg, info)
        }
        for (info in regularResolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName) continue
            byPackage.putIfAbsent(pkg, info)
        }

        coroutineScope {
            byPackage.values
                .map { info -> async { toLauncherApp(info, includeNoiseArtwork) } }
                .awaitAll()
                .filterNotNull()
                .sortedWith(compareBy<LauncherApp> { it.isSystemNoise }.thenBy { it.label.lowercase() })
        }
    }

    fun pickDefaultDock(apps: List<LauncherApp>, maxCount: Int = 6): List<String> {
        val available = apps.filterNot { it.isSystemNoise }.associateBy { it.packageName }
        val chosen = mutableListOf<String>()
        for (pkg in PREFERRED_DOCK_PACKAGES) {
            if (pkg in available && chosen.size < maxCount) {
                chosen.add(pkg)
            }
        }
        if (chosen.size < maxCount) {
            for (app in apps) {
                if (!app.isSystemNoise && app.packageName !in chosen && chosen.size < maxCount) {
                    chosen.add(app.packageName)
                }
            }
        }
        return chosen
    }

    private fun toLauncherApp(info: ResolveInfo, includeNoiseArtwork: Boolean): LauncherApp? {
        val activityInfo = info.activityInfo ?: return null
        val pkg = activityInfo.packageName ?: return null
        val isNoise = isNoisePackage(pkg)
        val label = runCatching { info.loadLabel(pm).toString().trim() }
            .getOrDefault(pkg)
            .ifBlank { pkg }

        if (isNoise && !includeNoiseArtwork) {
            val (accent, secondary) = fallbackPalette(pkg)
            return LauncherApp(
                packageName = pkg,
                activityName = activityInfo.name,
                label = cleanLabel(pkg, label),
                isTvBanner = false,
                artwork = null,
                accentColor = accent,
                secondaryColor = secondary,
                isSystemNoise = true,
            )
        }

        val displayLabel = cleanLabel(pkg, label)
        val brandTile = CuratedArtwork.createCuratedBrandTile(context, pkg)
        if (brandTile != null) {
            val (accent, secondary) = extractColors(brandTile, pkg)
            return LauncherApp(
                packageName = pkg,
                activityName = activityInfo.name,
                label = displayLabel,
                isTvBanner = true,
                artwork = brandTile,
                accentColor = accent,
                secondaryColor = secondary,
                isSystemNoise = isNoise,
            )
        }

        val bannerDrawable = runCatching {
            activityInfo.loadBanner(pm) ?: activityInfo.applicationInfo.loadBanner(pm)
        }.getOrNull()

        val iconDrawable = if (bannerDrawable == null) {
            runCatching { info.loadIcon(pm) }.getOrNull()
        } else {
            null
        }

        val isBanner = bannerDrawable != null
        val rawBitmap = when {
            bannerDrawable != null -> drawableToBitmap(bannerDrawable, 320, 180)
            iconDrawable != null -> drawableToBitmap(iconDrawable, 144, 144)
            else -> null
        }

        val (accent, secondary) = extractColors(rawBitmap, pkg)
        // Generate studio tvOS banner for apps that lack a widescreen TV banner
        val finalBitmap = if (isBanner) {
            rawBitmap
        } else {
            CuratedArtwork.createSideloadBanner(
                packageName = pkg,
                label = displayLabel,
                iconBitmap = rawBitmap,
                accentColor = accent,
                secondaryColor = secondary,
            )
        }

        return LauncherApp(
            packageName = pkg,
            activityName = activityInfo.name,
            label = displayLabel,
            isTvBanner = true,
            artwork = finalBitmap,
            accentColor = accent,
            secondaryColor = secondary,
            isSystemNoise = isNoise,
        )
    }

    private fun cleanLabel(pkg: String, raw: String): String = when (pkg) {
        "io.gh.reisxd.tizentube.cobalt" -> "TizenTube"
        "org.smarttube.stable" -> "SmartTube"
        "ru.kinopoisk.tv" -> "Кинопоиск"
        "top.rootu.lampa" -> "Netflix"
        "atv.pingvi.lampishe" -> "Лампище"
        "net.gtvbox.vimuhd" -> "Vimu"
        "ru.rutube.app.tv" -> "RUTUBE"
        "com.vk.tv" -> "VK Видео"
        "com.fengmisettings" -> "Настройки"
        "com.jmgo.setting.clone" -> "Настройки JMGO"
        "com.jmgo.jmgotemp" -> "JMGO Temp"
        "com.jmgo.lensshift" -> "Сдвиг объектива"
        "com.jmgo.os.palette.ru" -> "JMGO Profiles"
        else -> raw
    }

    private fun isNoisePackage(pkg: String): Boolean {
        if (pkg in EXPLICIT_NOISE_PACKAGES) return true
        return NOISE_PREFIXES.any { pkg.startsWith(it) }
    }

    private fun drawableToBitmap(drawable: Drawable, targetW: Int, targetH: Int): Bitmap? = runCatching {
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, targetW, targetH)
        drawable.draw(canvas)
        bitmap
    }.getOrNull()

    private fun extractColors(bitmap: Bitmap?, fallbackKey: String): Pair<Int, Int> {
        if (bitmap == null) return fallbackPalette(fallbackKey)
        val hsv = FloatArray(3)
        var bestAccent = 0
        var bestScore = -1f
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0

        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 12).coerceAtLeast(1)
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                if (alpha > 180) {
                    val r = Color.red(pixel)
                    val g = Color.green(pixel)
                    val b = Color.blue(pixel)
                    rSum += r
                    gSum += g
                    bSum += b
                    count++

                    Color.RGBToHSV(r, g, b, hsv)
                    val sat = hsv[1]
                    val value = hsv[2]
                    val score = sat * 1.4f + (1f - kotlin.math.abs(value - 0.62f)) * 0.6f
                    if (sat > 0.22f && value > 0.18f && score > bestScore) {
                        bestScore = score
                        bestAccent = pixel
                    }
                }
                x += stepX
            }
            y += stepY
        }

        if (count == 0) return fallbackPalette(fallbackKey)
        val avgColor = Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        val primary = if (bestScore > 0f) bestAccent else avgColor

        Color.colorToHSV(primary, hsv)
        val darkCardBg = Color.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * 0.72f).coerceIn(0.25f, 0.75f), 0.26f))
        val brightGlow = Color.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * 0.9f).coerceIn(0.35f, 0.95f), 0.78f))
        return brightGlow to darkCardBg
    }

    private fun fallbackPalette(key: String): Pair<Int, Int> {
        val hue = ((key.hashCode() and 0x7FFFFFFF) % 360).toFloat()
        val accent = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.75f))
        val secondary = Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.22f))
        return accent to secondary
    }

    private companion object {
        val PREFERRED_DOCK_PACKAGES = listOf(
            "ru.kinopoisk.tv",
            "top.rootu.lampa",
            "io.gh.reisxd.tizentube.cobalt",
            "org.smarttube.stable",
            "ru.rutube.app.tv",
            "com.vk.tv",
            "atv.pingvi.lampishe",
            "net.gtvbox.vimuhd",
            "com.google.android.youtube.tv",
            "com.podsas.sasflix.tv",
        )

        val NOISE_PREFIXES = listOf(
            "com.hisense.",
            "com.jamdeo.",
            "com.oversea.",
            "com.overseas.",
            "com.ju.",
            "com.keylab.",
            "com.vt.",
            "com.mediatek.",
            "com.android.providers.",
            "com.android.tv.settings",
            "android.",
        )

        val EXPLICIT_NOISE_PACKAGES = setOf(
            "com.google.android.katniss",
            "dev.lumbina.tv.tvprovider",
            "dev.xdark.lumbinaplus",
            "com.wolf.lm",
            "org.liskovsoft.androidtv.rukeyboard",
            "com.slavazz.voicesearch",
            "org.vidda.googlevoicesearch",
            "dev.vidda.cecfix",
            "com.cybercat.acbridge",
            "com.fengmisettings",
            // JMGO Bonfire OS Chinese stock bloat (keep setting.clone, jmgotemp, lensshift, os.palette.ru visible)
            "com.jmgo.launcher",
            "com.jmgo.mtc",
            "com.jmgo.hippo",
            "com.jmgo.ptz",
            "com.jmgo.os.dream",
            "com.jmgo.appstore",
            "com.jmgo.update",
            "com.jmgo.remotecontrolota",
            "com.jmgo.inputmethod.pinyin",
            "com.jmgo.setting.x",
            "com.jmgo.ai",
            "com.jmgo.arwen",
            "com.jmgo.filemanager",
            "com.jmgo.media",
            "com.jmgo.help",
            "com.softwinner.tvremoteserver",
        )
    }
}
