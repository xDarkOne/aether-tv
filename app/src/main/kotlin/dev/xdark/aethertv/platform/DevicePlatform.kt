package dev.xdark.aethertv.platform

import android.content.Context
import android.os.Build

enum class ProjectorPlatform(val displayName: String) {
    VIDDA("Vidda"),
    JMGO("JMGO"),
    GENERIC("Android TV"),
}

/**
 * Detects whether Aether TV is running on a Hisense/Vidda projector (full local-ADB,
 * Hisense Binder HDMI/Volume, CEC/Laser logcat, and :remote Accessibility stack) vs.
 * a JMGO / generic Android TV device where Vidda-only hooks must stay dormant.
 */
object DevicePlatform {
    @Volatile
    private var cached: ProjectorPlatform? = null

    fun current(context: Context): ProjectorPlatform {
        cached?.let { return it }
        val pm = context.packageManager
        val probePackages = buildSet {
            for (pkg in PROBE_PACKAGES) {
                val present = runCatching {
                    pm.getPackageInfo(pkg, 0)
                    true
                }.getOrDefault(false)
                if (present) add(pkg)
            }
        }
        val detected = detect(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            product = Build.PRODUCT.orEmpty(),
            installedPackages = probePackages,
        )
        cached = detected
        return detected
    }

    fun isVidda(context: Context): Boolean = current(context) == ProjectorPlatform.VIDDA

    fun isJmgo(context: Context): Boolean = current(context) == ProjectorPlatform.JMGO

    internal fun detect(
        manufacturer: String,
        brand: String,
        model: String,
        device: String,
        product: String,
        installedPackages: Set<String>,
    ): ProjectorPlatform {
        if (VIDDA_PACKAGES.any { it in installedPackages }) {
            return ProjectorPlatform.VIDDA
        }
        if (JMGO_PACKAGES.any { it in installedPackages }) {
            return ProjectorPlatform.JMGO
        }

        val combined = listOf(manufacturer, brand, model, device, product)
            .joinToString(" ")
            .lowercase()

        if (combined.contains("hisense") || combined.contains("vidaa") || combined.contains("vidda")) {
            return ProjectorPlatform.VIDDA
        }
        if (combined.contains("jmgo") || combined.contains("holatek") || combined.contains("kd11cn")) {
            return ProjectorPlatform.JMGO
        }
        return ProjectorPlatform.GENERIC
    }

    private val VIDDA_PACKAGES = setOf(
        "com.jamdeo.tv.service",
        "com.hisense.tv.baseservice",
        "com.jamdeo.tv.vod",
    )

    private val JMGO_PACKAGES = setOf(
        "com.jmgo.launcher",
        "com.jmgo.hippo",
        "com.jmgo.setting.x",
        "com.jmgo.mtc",
    )

    private val PROBE_PACKAGES = VIDDA_PACKAGES + JMGO_PACKAGES
}
