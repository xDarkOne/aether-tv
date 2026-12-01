package dev.xdark.aethertv.data

import android.os.Environment
import androidx.compose.runtime.Immutable
import java.io.File

@Immutable
data class AerialVideo(
    val id: String,
    val title: String,
    val location: String,
    val collection: String,
    val uri: String,
    val isLocal: Boolean = false,
)

/**
 * Curated live-verified Apple TV Aerial slow-motion streams (official Apple CDN a1.phobos.apple.com)
 * + local projector media scanner (supports user's own MP4/MKV/WEBM videos from Movies/Download/DCIM).
 */
object AerialVideoCatalog {

    val appleAerials: List<AerialVideo> = listOf(
        AerialVideo(
            id = "aerial_greenland_day",
            title = "Ледники Гренландии",
            location = "Гренландия · Полярный день",
            collection = "Природа",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_GL_G004_C010_v03_6Mbps.mov",
        ),
        AerialVideo(
            id = "aerial_dubai_night",
            title = "Огни Дубая",
            location = "Дубай · Ночной полёт",
            collection = "Города",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_DB_D011_D009_SIGNCMP_v15_6Mbps.mov",
        ),
        AerialVideo(
            id = "aerial_hk_night",
            title = "Ночной Гонконг",
            location = "Гонконг · Гавань Виктория",
            collection = "Города",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_HK_B005_C011_t9_6M_tag0.mov",
        ),
        AerialVideo(
            id = "aerial_liwa_desert",
            title = "Пустыня Лива",
            location = "ОАЭ · Золотые дюны",
            collection = "Природа",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_LW_L001_C006_t9_6M_tag0.mov",
        ),
        AerialVideo(
            id = "aerial_china_mountains",
            title = "Горы Китая",
            location = "Китай · Туманные вершины",
            collection = "Природа",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_C002_C005_0818SC_001_v01_6M_HB_tag0.mov",
        ),
        AerialVideo(
            id = "aerial_la_night",
            title = "Лос-Анджелес ночью",
            location = "Калифорния · Огни мегаполиса",
            collection = "Города",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_LA_A009_C009_t9_6M_tag0.mov",
        ),
        AerialVideo(
            id = "aerial_greenland_night",
            title = "Полярная ночь",
            location = "Гренландия · Лёд и звёзды",
            collection = "Природа",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_GL_G010_C006_v08_6Mbps.mov",
        ),
        AerialVideo(
            id = "aerial_dubai_day",
            title = "Дубай на рассвете",
            location = "ОАЭ · Небоскрёбы и облака",
            collection = "Города",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/comp_DB_D001_C001_v03_6Mbps.mov",
        ),
        AerialVideo(
            id = "aerial_sf_bridge",
            title = "Сан-Франциско",
            location = "Калифорния · Залив и туман",
            collection = "Города",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/b1-1.mov",
        ),
        AerialVideo(
            id = "aerial_hawaii_coast",
            title = "Берег Гавайев",
            location = "Гавайи · Океан с высоты",
            collection = "Природа",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/b2-1.mov",
        ),
        AerialVideo(
            id = "aerial_ny_skyline",
            title = "Манхэттен",
            location = "Нью-Йорк · Панорама города",
            collection = "Города",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/b5-1.mov",
        ),
        AerialVideo(
            id = "aerial_china_wall",
            title = "Великая стена",
            location = "Китай · Горный хребет",
            collection = "Природа",
            uri = "http://a1.phobos.apple.com/us/r1000/000/Features/atv/AutumnResources/videos/b8-2.mov",
        ),
    )

    fun byId(id: String?, all: List<AerialVideo> = appleAerials): AerialVideo {
        return all.firstOrNull { it.id == id } ?: all.first()
    }

    fun scanLocalVideos(): List<AerialVideo> {
        val videoExts = setOf("mp4", "mkv", "mov", "webm")
        val dirs = listOfNotNull(
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES) }.getOrNull(),
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull(),
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM) }.getOrNull(),
        )
        val found = mutableListOf<AerialVideo>()
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            val files = dir.listFiles().orEmpty()
            for (f in files) {
                if (f.isFile && f.extension.lowercase() in videoExts && f.length() > 100_000L) {
                    found += AerialVideo(
                        id = "local:${f.absolutePath}",
                        title = f.nameWithoutExtension,
                        location = "Локальное видео · ${dir.name}",
                        collection = "Свои видео",
                        uri = f.toURI().toString(),
                        isLocal = true,
                    )
                    if (found.size >= 12) return found
                }
            }
        }
        return found
    }
}
