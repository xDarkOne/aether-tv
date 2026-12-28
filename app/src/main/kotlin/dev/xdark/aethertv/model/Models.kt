package dev.xdark.aethertv.model

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.serialization.Serializable

@Immutable
data class LauncherApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isTvBanner: Boolean,
    val artwork: Bitmap?,
    val accentColor: Int,
    val secondaryColor: Int,
    val isSystemNoise: Boolean,
    val artworkImage: ImageBitmap? = artwork?.asImageBitmap(),
)

@Immutable
@Serializable
data class AppFolder(
    val id: String,
    val name: String,
    val packages: List<String> = emptyList(),
)

@Immutable
sealed interface GridEntry {
    val stableKey: String

    @Immutable
    data class App(val app: LauncherApp) : GridEntry {
        override val stableKey: String = "app:${app.packageName}"
    }

    @Immutable
    data class Folder(val folder: AppFolder, val apps: List<LauncherApp>) : GridEntry {
        override val stableKey: String = "folder:${folder.id}"
    }

    @Immutable
    data class AllAppsTile(val totalCount: Int) : GridEntry {
        override val stableKey: String = "system:all_apps"
    }
}

@Immutable
@Serializable
data class MediaCard(
    val id: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val subtitle: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val intentUri: String? = null,
    val progressFraction: Float? = null,
    val ratingText: String? = null,
    val yearText: String? = null,
    val lastEngagementMillis: Long = 0L,
    val isPortraitPoster: Boolean = false,
) {
    val bestBackdropUrl: String? get() = backdropUrl ?: posterUrl
    val bestCardUrl: String? get() = posterUrl ?: backdropUrl
}

@Serializable
data class MediaChannelRow(
    val channelId: Long,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val items: List<MediaCard>,
)

@Serializable
data class TvMediaSnapshot(
    val watchNext: List<MediaCard> = emptyList(),
    val channels: List<MediaChannelRow> = emptyList(),
    val updatedAtMillis: Long = 0L,
)

enum class AdbStatus(val label: String) {
    UNKNOWN("Проверка…"),
    CONNECTED("Подключено"),
    NEEDS_AUTH("Нужно разрешение"),
    UNAVAILABLE("ADB недоступен"),
}

data class WeatherInfo(
    val tempCelsius: Int,
    val conditionText: String,
    val weatherCode: Int,
    val isNight: Boolean,
    val city: String,
)

@Immutable
data class WeatherCityCandidate(
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
)

data class NowPlayingInfo(
    val title: String,
    val artist: String?,
    val packageName: String,
    val isPlaying: Boolean,
)

sealed interface InputStatus {
    data class Working(val deviceName: String?) : InputStatus
    data object Connected : InputStatus
    data object Empty : InputStatus
    data object Unknown : InputStatus
}

data class InputSource(
    val id: String,
    val name: String,
    val status: InputStatus,
    val isActive: Boolean = false,
)

enum class WallpaperPreset(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    DYNAMIC_TVOS("dynamic_tvos", "tvOS Top Shelf", "Динамический фон и постеры"),
    AERIAL_BING("aerial_bing", "Фото дня 4K", "4K-пейзаж дня"),
    AERIAL_VIDEO("aerial_video", "Aerial 4K Видео", "Плавный полёт Apple TV"),
    CINEMA_SCENES("cinema_scenes", "Кино и трейлеры", "Кадры фильмов и трейлеры"),
    TAHOE_TWILIGHT("tahoe_twilight", "Сумерки Тахо", "Глубокий индиго и золото"),
    DEEP_AURORA("deep_aurora", "Северное сияние", "Изумруд и полярная ночь"),
    MIDNIGHT_DUNE("midnight_dune", "Ночные дюны", "Тёплый янтарь и обсидиан"),
    OBSIDIAN_OCEAN("obsidian_ocean", "Глубокий океан", "Холодный сапфир и стекло");

    fun next(): WallpaperPreset = when (this) {
        AERIAL_VIDEO -> CINEMA_SCENES
        CINEMA_SCENES -> AERIAL_BING
        AERIAL_BING -> DYNAMIC_TVOS
        else -> AERIAL_VIDEO
    }

    companion object {
        fun byId(id: String): WallpaperPreset = entries.firstOrNull { it.id == id } ?: DYNAMIC_TVOS
    }
}

enum class GlassStyle(
    val id: String,
    val title: String,
) {
    LIQUID("liquid", "Liquid Glass"),
    FROSTED("frosted", "Матовое"),
    TINTED("tinted", "Тёмное");

    fun next(): GlassStyle = entries[(ordinal + 1) % entries.size]

    companion object {
        fun byId(id: String): GlassStyle = entries.firstOrNull { it.id == id } ?: LIQUID
    }
}

enum class PosterStyle(
    val id: String,
    val title: String,
) {
    WIDE_16_9("wide", "16:9 Карточки"),
    PORTRAIT_2_3("portrait", "2:3 Постеры");

    fun next(): PosterStyle = entries[(ordinal + 1) % entries.size]

    companion object {
        fun byId(id: String): PosterStyle = entries.firstOrNull { it.id == id } ?: WIDE_16_9
    }
}

enum class ThermalHudPosition(
    val id: String,
    val title: String,
) {
    TOP_CENTER("top_center", "По центру сверху"),
    TOP_RIGHT("top_right", "Справа сверху"),
    TOP_LEFT("top_left", "Слева сверху");

    fun next(): ThermalHudPosition = entries[(ordinal + 1) % entries.size]

    companion object {
        fun byId(id: String): ThermalHudPosition = entries.firstOrNull { it.id == id } ?: TOP_CENTER
    }
}

enum class RemoteAction(
    val id: String,
    val title: String,
) {
    NONE("none", "Ничего"),
    VOICE_COMMAND("voice_command", "Голосовой поиск"),
    VOICE_IN_APP("voice_in_app", "Голос в приложении"),
    CONTROL_CENTER("control_center", "Пункт управления"),
    APP_SWITCHER("app_switcher", "Недавние приложения"),
    QUICK_SEARCH("quick_search", "Быстрый поиск"),
    SLEEP_TIMER("sleep_timer", "Таймер сна (+30 мин)"),
    SCREENSAVER("screensaver", "Заставка Aerial 4K"),
    SLEEP_PROJECTOR("sleep_projector", "Выключить проектор"),
    CLOSE_ALL_APPS("close_all_apps", "Закрыть все приложения"),
    PLAY_PAUSE("play_pause", "Плей / Пауза"),
    MUTE("mute", "Без звука (Mute)"),
    STOCK_LAUNCHER("stock_launcher", "Лаунчер VIDAA");

    fun next(): RemoteAction = entries[(ordinal + 1) % entries.size]

    companion object {
        fun byId(id: String): RemoteAction = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class VoiceEngineMode(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    AUTO("auto", "Авто (Онлайн + Офлайн)", "Google Voice при сети, авто-переход на Vosk офлайн"),
    ONLINE("online", "Google Онлайн", "Через org.vidda.googlevoicesearch (макс. точность)"),
    OFFLINE("offline", "Vosk Офлайн", "Локально без интернета с микрофона пульта Vidda");

    companion object {
        fun byId(id: String): VoiceEngineMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class VoiceDefaultTarget(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    AUTO_CINEMA("auto_cinema", "Кинотеатр (LAMPA / Кинопоиск)", "Поиск фильмов в выбранном кинотеатре"),
    YOUTUBE("youtube", "YouTube (выбранный клиент)", "Сразу искать ролики в вашем клиенте YouTube"),
    RUTUBE("rutube", "Rutube / Futuba", "Сразу искать видео в Futuba или Rutube"),
    QUICK_SEARCH("quick_search", "Поиск Aether TV", "Открыть быстрый поиск лаунчера по приложениям и каналам"),
    GOOGLE_PANEL("google_panel", "Системная панель Google", "Передать фразу системному голосовому поиску");

    companion object {
        fun byId(id: String): VoiceDefaultTarget = entries.firstOrNull { it.id == id } ?: AUTO_CINEMA
    }
}

@Serializable
data class CustomButtonBinding(
    val keyCode: Int = 0,
    val scanCode: Int = 0,
    val label: String = "",
    val actionId: String = RemoteAction.NONE.id,
    val launcherOnly: Boolean = false,
)

@Serializable
data class LauncherPrefs(
    val dockPackages: List<String> = emptyList(),
    val gridOrder: List<String> = emptyList(),
    val hiddenPackages: Set<String> = emptySet(),
    val renamedApps: Map<String, String> = emptyMap(),
    val folders: List<AppFolder> = emptyList(),
    val hiddenInputIds: Set<String> = emptySet(),
    val renamedInputs: Map<String, String> = emptyMap(),
    val preferredAppChannels: Map<String, Long> = emptyMap(),
    val topShelfPriorityPackages: Set<String> = setOf("top.rootu.lampa"),
    val excludedKeyPackages: Set<String> = emptySet(),
    val wallpaperId: String = WallpaperPreset.DYNAMIC_TVOS.id,
    val aerialVideoId: String = "aerial_greenland_day",
    val aerialAutoRotateMinutes: Int = 0,
    val bingPhotoIndex: Int = 0,
    val customPhotoPath: String? = null,
    val useAerialVideoScreensaver: Boolean = true,
    val glassStyleId: String = GlassStyle.LIQUID.id,
    val posterStyleId: String = PosterStyle.WIDE_16_9.id,
    val showContinueWatching: Boolean = true,
    val showChannelRows: Boolean = true,
    val openOnPowerOn: Boolean = true,
    val focusSoundsEnabled: Boolean = false,
    val idleScreensaverMinutes: Int = 5,
    val nightDimPercent: Int = 0,
    val autoNightSchedule: Boolean = false,
    val cecVolumeOsdEnabled: Boolean = true,
    val thermalHudEnabled: Boolean = false,
    val thermalHudPositionId: String = ThermalHudPosition.TOP_CENTER.id,
    val useInlineKeyboard: Boolean = false,
    val autoSleepMinutes: Int = 0,
    val homeDoubleActionId: String = RemoteAction.APP_SWITCHER.id,
    val homeLongActionId: String = RemoteAction.CONTROL_CENTER.id,
    val micShortActionId: String = RemoteAction.VOICE_COMMAND.id,
    val micLongActionId: String = RemoteAction.VOICE_IN_APP.id,
    val menuLongActionId: String = RemoteAction.CONTROL_CENTER.id,
    val menuOnlyInLauncher: Boolean = true,
    val customButton: CustomButtonBinding? = null,
    val customButtons: List<CustomButtonBinding> = emptyList(),
    val voiceEngineModeId: String = VoiceEngineMode.AUTO.id,
    val voiceDefaultTargetId: String = VoiceDefaultTarget.AUTO_CINEMA.id,
    val preferredYoutubePackage: String = "",
    val preferredRutubePackage: String = "",
    val preferredCinemaPackage: String = "",
    val voiceDefaultsMigrated: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val remoteServiceDisabledByUser: Boolean = false,
    val jmgoOverrideLauncher: Boolean = false,
    val jmgoSettingsTranslateEnabled: Boolean = true,
    val showSystemNoise: Boolean = false,
    val weatherCityName: String = "",
    val weatherLatitude: Double? = null,
    val weatherLongitude: Double? = null,
) {
    fun effectiveCustomButtons(): List<CustomButtonBinding> =
        customButtons.ifEmpty { listOfNotNull(customButton) }

    fun manualWeatherCity(): WeatherCityCandidate? {
        val name = weatherCityName.trim()
        val lat = weatherLatitude
        val lon = weatherLongitude
        if (name.isEmpty() || lat == null || lon == null) return null
        return WeatherCityCandidate(name = name, subtitle = "", latitude = lat, longitude = lon)
    }
}
