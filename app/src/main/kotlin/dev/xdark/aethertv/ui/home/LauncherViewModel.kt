package dev.xdark.aethertv.ui.home

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.xdark.aethertv.data.AerialVideo
import dev.xdark.aethertv.data.AerialVideoCache
import dev.xdark.aethertv.data.AerialVideoCatalog
import dev.xdark.aethertv.data.AppRepository
import dev.xdark.aethertv.data.AppUpdateState
import dev.xdark.aethertv.data.AppUpdater
import dev.xdark.aethertv.data.BingWallpaper
import dev.xdark.aethertv.data.CinemaScene
import dev.xdark.aethertv.data.CinemaSceneRepository
import dev.xdark.aethertv.data.PhotoGalleryItem
import dev.xdark.aethertv.data.PrefsStore
import java.io.File
import java.util.Calendar
import dev.xdark.aethertv.data.TizenTubeWatcher
import dev.xdark.aethertv.data.TvMediaRepository
import dev.xdark.aethertv.data.WallpaperRepository
import dev.xdark.aethertv.data.WeatherRepository
import dev.xdark.aethertv.model.AdbStatus
import dev.xdark.aethertv.model.AppFolder
import dev.xdark.aethertv.model.GlassStyle
import dev.xdark.aethertv.model.GridEntry
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.model.InputStatus
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.model.LauncherPrefs
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.model.MediaChannelRow
import dev.xdark.aethertv.model.NowPlayingInfo
import dev.xdark.aethertv.model.PosterStyle
import dev.xdark.aethertv.model.TvMediaSnapshot
import dev.xdark.aethertv.model.WallpaperPreset
import dev.xdark.aethertv.model.WeatherCityCandidate
import dev.xdark.aethertv.model.WeatherInfo
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoAccessibilityController
import dev.xdark.aethertv.platform.JmgoVoiceAssistantGuard
import dev.xdark.aethertv.platform.ProjectorPlatform
import dev.xdark.aethertv.ui.components.AllAppsMode
import androidx.core.content.ContextCompat
import dev.xdark.aethertv.ime.AetherKeyboardService
import dev.xdark.aethertv.model.CustomButtonBinding
import dev.xdark.aethertv.model.RemoteAction
import dev.xdark.aethertv.model.ThermalHudPosition
import dev.xdark.aethertv.model.VoiceDefaultTarget
import dev.xdark.aethertv.model.VoiceEngineMode
import dev.xdark.aethertv.vidda.AccessibilityHealer
import dev.xdark.aethertv.vidda.AetherAccessibilityService
import dev.xdark.aethertv.vidda.AetherHealJob
import dev.xdark.aethertv.vidda.AetherNotificationListener
import dev.xdark.aethertv.vidda.HisenseInputController
import dev.xdark.aethertv.vidda.HisenseVolumeController
import dev.xdark.aethertv.vidda.LocalAdbClient
import dev.xdark.aethertv.vidda.NetworkStatusReader
import dev.xdark.aethertv.vidda.NowPlayingMonitor
import dev.xdark.aethertv.vidda.RemoteBridge
import dev.xdark.aethertv.vidda.TvOsSoundEngine
import dev.xdark.aethertv.vidda.ViddaShortcuts
import dev.xdark.aethertv.vidda.ViddaTelemetryHub
import dev.xdark.aethertv.voice.VoiceApkInstallState
import dev.xdark.aethertv.voice.VoiceAppRouter
import dev.xdark.aethertv.voice.VoiceClientOption
import dev.xdark.aethertv.voice.VoiceOverlayActivity
import dev.xdark.aethertv.voice.VoiceServiceInstaller
import dev.xdark.aethertv.voice.VoiceServiceStatus
import dev.xdark.aethertv.voice.VoskModelState
import dev.xdark.aethertv.voice.VoskModelStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class TopShelfPresentation(
    val sectionLabel: String,
    val heroCard: MediaCard,
    val items: List<MediaCard>,
)

data class LauncherUiState(
    val isLoading: Boolean = true,
    val allApps: List<LauncherApp> = emptyList(),
    val dockApps: List<LauncherApp> = emptyList(),
    val gridEntries: List<GridEntry> = emptyList(),
    val folders: List<AppFolder> = emptyList(),
    val hiddenPackages: Set<String> = emptySet(),
    val preferredAppChannels: Map<String, Long> = emptyMap(),
    val topShelfPriorityPackages: Set<String> = setOf("top.rootu.lampa"),
    val excludedKeyPackages: Set<String> = emptySet(),
    val showHiddenAndSystem: Boolean = false,
    val movingAppPackage: String? = null,
    val movingFolderId: String? = null,
    val focusedApp: LauncherApp? = null,
    val focusedInDock: Boolean = true,
    val focusedInTopShelf: Boolean = false,
    val focusedMediaCard: MediaCard? = null,
    val wallpaperPreset: WallpaperPreset = WallpaperPreset.DYNAMIC_TVOS,
    val useAerialVideoScreensaver: Boolean = true,
    val activeAerialVideo: AerialVideo = AerialVideoCatalog.appleAerials.first(),
    val allAerialVideos: List<AerialVideo> = AerialVideoCatalog.appleAerials,
    val activeCinemaScene: CinemaScene? = null,
    val aerialAutoRotateMinutes: Int = 0,
    val photoGallery: List<PhotoGalleryItem> = emptyList(),
    val selectedBingPhotoIndex: Int = 0,
    val selectedCustomPhotoPath: String? = null,
    val glassStyle: GlassStyle = GlassStyle.LIQUID,
    val posterStyle: PosterStyle = PosterStyle.WIDE_16_9,
    val showContinueWatching: Boolean = true,
    val showChannelRows: Boolean = true,
    val openOnPowerOn: Boolean = true,
    val focusSoundsEnabled: Boolean = false,
    val hideEmptyInputs: Boolean = false,
    val hiddenInputCount: Int = 0,
    val idleScreensaverMinutes: Int = 5,
    val nightDimPercent: Int = 0,
    val autoNightSchedule: Boolean = false,
    val isNightWindowActive: Boolean = false,
    val cecVolumeOsdEnabled: Boolean = true,
    val thermalHudEnabled: Boolean = false,
    val thermalHudPosition: ThermalHudPosition = ThermalHudPosition.TOP_CENTER,
    val jmgoSettingsTranslateEnabled: Boolean = true,
    val useInlineKeyboard: Boolean = false,
    val isAetherSystemImeActive: Boolean = false,
    val autoSleepMinutes: Int = 0,
    val homeDoubleAction: RemoteAction = RemoteAction.APP_SWITCHER,
    val homeLongAction: RemoteAction = RemoteAction.CONTROL_CENTER,
    val micShortAction: RemoteAction = RemoteAction.VOICE_COMMAND,
    val micLongAction: RemoteAction = RemoteAction.VOICE_IN_APP,
    val menuLongAction: RemoteAction = RemoteAction.CONTROL_CENTER,
    val menuOnlyInLauncher: Boolean = true,
    val customButton: CustomButtonBinding? = null,
    val customButtons: List<CustomButtonBinding> = emptyList(),
    val isCapturingRemoteKey: Boolean = false,
    val capturingReplaceIndex: Int? = null,
    val voiceEngineMode: VoiceEngineMode = VoiceEngineMode.AUTO,
    val voiceDefaultTarget: VoiceDefaultTarget = VoiceDefaultTarget.AUTO_CINEMA,
    val preferredYoutubePackage: String = "",
    val preferredRutubePackage: String = "",
    val preferredCinemaPackage: String = "",
    val voiceServiceStatus: VoiceServiceStatus = VoiceServiceStatus(false, false, null),
    val voiceApkInstallState: VoiceApkInstallState = VoiceApkInstallState.Idle,
    val voskModelState: VoskModelState = VoskModelState.NotInstalled,
    val youtubeClients: List<VoiceClientOption> = emptyList(),
    val rutubeClients: List<VoiceClientOption> = emptyList(),
    val cinemaClients: List<VoiceClientOption> = emptyList(),
    val quickSearchInitialQuery: String = "",
    val bingWallpaper: BingWallpaper? = null,
    val tvMedia: TvMediaSnapshot = TvMediaSnapshot(),
    val adbStatus: AdbStatus = AdbStatus.UNKNOWN,
    val accessibilityActive: Boolean = false,
    val weather: WeatherInfo? = null,
    val weatherCityName: String = "",
    val nowPlaying: NowPlayingInfo? = null,
    val inputs: List<InputSource> = emptyList(),
    val networkConnected: Boolean = true,
    val networkName: String = "Wi-Fi",
    val isMuted: Boolean = false,
    val sleepTimerMinutes: Int? = null,
    val timeText: String = "",
    val shortDateText: String = "",
    val fullDateText: String = "",
    val isControlCenterOpen: Boolean = false,
    val isQuickSearchOpen: Boolean = false,
    val isFullscreenTopShelfOpen: Boolean = false,
    val allAppsOverlayMode: AllAppsMode? = null,
    val isTopShelfPriorityOpen: Boolean = false,
    val isAerialPickerOpen: Boolean = false,
    val isPhotoGalleryOpen: Boolean = false,
    val isDiagnosticsOpen: Boolean = false,
    val isRemoteButtonsOpen: Boolean = false,
    val isVoiceSettingsOpen: Boolean = false,
    val isSetupWizardOpen: Boolean = false,
    val isWeatherCityPickerOpen: Boolean = false,
    val weatherCitySearchResults: List<WeatherCityCandidate> = emptyList(),
    val isSearchingWeatherCities: Boolean = false,
    val appUpdateState: AppUpdateState = AppUpdateState.Idle,
    val appVersionName: String = "1.0.0",
    val homeReturnToken: Int = 0,
    val editingHdmiInput: InputSource? = null,
    val folderContextMenuTarget: AppFolder? = null,
    val renameFolderTarget: AppFolder? = null,
    val contextMenuApp: LauncherApp? = null,
    val openFolderId: String? = null,
    val folderPickerApp: LauncherApp? = null,
    val renameAppTarget: LauncherApp? = null,
    val isScreensaverOpen: Boolean = false,
    val toastMessage: String? = null,
    val platform: ProjectorPlatform = ProjectorPlatform.VIDDA,
) {
    val isViddaDevice: Boolean
        get() = platform == ProjectorPlatform.VIDDA

    val focusedAccentColor: Color
        get() = focusedApp?.let { Color(it.accentColor) } ?: Color(0xFF3A6EA5)

    val activeWallpaperCaption: String
        get() = when {
            wallpaperPreset == WallpaperPreset.AERIAL_VIDEO -> "${activeAerialVideo.title} · ${activeAerialVideo.location}"
            wallpaperPreset == WallpaperPreset.CINEMA_SCENES && activeCinemaScene != null -> activeCinemaScene.title
            wallpaperPreset == WallpaperPreset.AERIAL_BING && bingWallpaper != null -> bingWallpaper.caption
            else -> wallpaperPreset.subtitle
        }

    val openFolderEntry: GridEntry.Folder?
        get() = openFolderId?.let { id ->
            gridEntries.filterIsInstance<GridEntry.Folder>().firstOrNull { it.folder.id == id }
        }

    val totalMediaCount: Int
        get() = tvMedia.watchNext.size + tvMedia.channels.sumOf { it.items.size }

    val allSearchableMedia: List<MediaCard>
        get() = tvMedia.watchNext + tvMedia.channels.flatMap { it.items }

    val appsWithMediaPackages: Set<String>
        get() = (tvMedia.watchNext.map { it.packageName } + tvMedia.channels.map { it.packageName }).toSet()

    val topShelfPrioritySummary: String
        get() {
            if (topShelfPriorityPackages.isEmpty()) return "Выкл"
            val names = topShelfPriorityPackages.mapNotNull { pkg ->
                allApps.firstOrNull { it.packageName == pkg }?.label
            }
            return when {
                names.isEmpty() -> "${topShelfPriorityPackages.size} прил."
                names.size == 1 -> names.first()
                else -> "${names.first()} +${names.size - 1}"
            }
        }

    val effectiveNightDimPercent: Int
        get() = maxOf(nightDimPercent, if (autoNightSchedule && isNightWindowActive) 25 else 0)

    val aerialAutoRotateLabel: String
        get() = when {
            aerialAutoRotateMinutes == -1 -> "При выходе домой"
            aerialAutoRotateMinutes > 0 -> "Каждые $aerialAutoRotateMinutes мин"
            else -> "Выкл"
        }

    val isAnyMoving: Boolean
        get() = movingAppPackage != null || movingFolderId != null

    val movingItemLabel: String?
        get() = when {
            movingAppPackage != null -> allApps.firstOrNull { it.packageName == movingAppPackage }?.label
            movingFolderId != null -> folders.firstOrNull { it.id == movingFolderId }?.name
            else -> null
        }

    val hasAnyModalOpen: Boolean
        get() = isControlCenterOpen || isQuickSearchOpen || isFullscreenTopShelfOpen ||
            allAppsOverlayMode != null || isTopShelfPriorityOpen ||
            isAerialPickerOpen || isPhotoGalleryOpen || isDiagnosticsOpen || isRemoteButtonsOpen ||
            isVoiceSettingsOpen || isSetupWizardOpen || isWeatherCityPickerOpen ||
            editingHdmiInput != null || folderContextMenuTarget != null || renameFolderTarget != null ||
            contextMenuApp != null || openFolderId != null ||
            folderPickerApp != null || renameAppTarget != null || isScreensaverOpen

    /**
     * Resolves the live tvOS Top Shelf content for the currently focused Dock app:
     * - In DYNAMIC_TVOS mode: active for all apps (with fallback to global Watch Next).
     * - In any other wallpaper mode (Aerial 4K Video, Photo of the Day, gradients): active whenever
     *   the focused app is in `topShelfPriorityPackages` and has media items!
     */
    val activeTopShelf: TopShelfPresentation?
        get() {
            val focusedPkg = focusedApp?.packageName
            val isDynamicMode = wallpaperPreset == WallpaperPreset.DYNAMIC_TVOS
            val isPriorityApp = focusedPkg != null && focusedPkg in topShelfPriorityPackages
            if (!isDynamicMode && !isPriorityApp) return null

            if (focusedPkg != null) {
                val appWatchNext = tvMedia.watchNext.filter { it.packageName == focusedPkg }
                val appChannels = tvMedia.channels.filter { it.packageName == focusedPkg }
                val preferredChId = preferredAppChannels[focusedPkg]
                val preferredCh = preferredChId?.let { id -> appChannels.firstOrNull { it.channelId == id } }

                val (label, combined) = if (preferredCh != null && preferredCh.items.isNotEmpty()) {
                    "${focusedApp.label} · ${preferredCh.title}" to preferredCh.items.take(12)
                } else {
                    val merged = (appWatchNext + appChannels.flatMap { it.items })
                        .distinctBy { it.title.lowercase() }
                        .take(12)
                    val title = if (appWatchNext.isNotEmpty()) {
                        "${focusedApp.label} · Продолжить"
                    } else {
                        "${focusedApp.label} · ${appChannels.firstOrNull()?.title ?: "Рекомендации"}"
                    }
                    title to merged
                }

                if (combined.isNotEmpty()) {
                    val hero = if (focusedInTopShelf && focusedMediaCard != null &&
                        combined.any { it.id == focusedMediaCard.id }
                    ) {
                        focusedMediaCard
                    } else {
                        combined.first()
                    }
                    return TopShelfPresentation(label, hero, combined)
                }
            }

            if (isDynamicMode && tvMedia.watchNext.isNotEmpty()) {
                val items = tvMedia.watchNext.take(12)
                val hero = if (focusedInTopShelf && focusedMediaCard != null &&
                    items.any { it.id == focusedMediaCard.id }
                ) {
                    focusedMediaCard
                } else {
                    items.first()
                }
                return TopShelfPresentation("Продолжить просмотр", hero, items)
            }
            return null
        }

    val featuredChannelRows: List<MediaChannelRow>
        get() {
            if (!showChannelRows) return emptyList()
            val seenPerPkg = mutableMapOf<String, Int>()
            return tvMedia.channels.filter { row ->
                val count = seenPerPkg[row.packageName] ?: 0
                val limit = if (row.packageName == "top.rootu.lampa") 2 else 1
                if (count < limit) {
                    seenPerPkg[row.packageName] = count + 1
                    true
                } else {
                    false
                }
            }.take(5)
        }
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val appRepo = AppRepository(application)
    private val prefsStore = PrefsStore(application)
    private val wallpaperRepo = WallpaperRepository(application)
    private val cinemaSceneRepo = CinemaSceneRepository(application)
    private val weatherRepo = WeatherRepository()
    private var weatherSearchJob: Job? = null
    private val localAdb = LocalAdbClient(application)
    private val tvMediaRepo = TvMediaRepository(application, localAdb)
    private val tizenTubeWatcher = TizenTubeWatcher(application, localAdb)
    private val inputController = HisenseInputController(application)
    private val volumeController = HisenseVolumeController(application)
    private val nowPlayingMonitor = NowPlayingMonitor(application)
    private val soundEngine = TvOsSoundEngine(application)

    private val detectedPlatform = DevicePlatform.current(application)
    private val _state = MutableStateFlow(LauncherUiState(platform = detectedPlatform))
    val state: StateFlow<LauncherUiState> = _state.asStateFlow()

    private var rawApps: List<LauncherApp> = emptyList()
    private var prefs: LauncherPrefs = LauncherPrefs()
    private var allAerialVideos: List<AerialVideo> = AerialVideoCatalog.appleAerials
    private var sleepTimerJob: Job? = null
    private var idleTimerJob: Job? = null
    private var toastJob: Job? = null
    private var cinemaRotationJob: Job? = null
    private var cinemaPrefetchJob: Job? = null
    private var lastUpdateCheckAtMs: Long = 0L

    private val ruLocale = Locale.Builder().setLanguage("ru").setRegion("RU").build()
    private val timeFormat = SimpleDateFormat("HH:mm", ruLocale)
    private val shortDateFormat = SimpleDateFormat("EE, d MMMM", ruLocale)
    private val fullDateFormat = SimpleDateFormat("EEEE, d MMMM", ruLocale)

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshApps()
        }
    }

    private var remoteSleepEndsAtMs: Long = 0L

    private val remoteStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                RemoteBridge.ACTION_REMOTE_STATE -> {
                    val cpu = intent.getIntExtra(RemoteBridge.EXTRA_CPU_TEMP, -1).takeIf { it > 0 }
                    val laser = intent.getIntExtra(RemoteBridge.EXTRA_LASER_TEMP, -1).takeIf { it > 0 }
                    val fan = intent.getIntExtra(RemoteBridge.EXTRA_FAN_LEVEL, -1).takeIf { it >= 0 }
                    val cecVol = intent.getIntExtra(RemoteBridge.EXTRA_CEC_VOLUME, -1).takeIf { it >= 0 }
                    val cecMuted = intent.getBooleanExtra(RemoteBridge.EXTRA_CEC_MUTED, false)
                    val streamConn = intent.getBooleanExtra(RemoteBridge.EXTRA_STREAM_CONNECTED, false)
                    remoteSleepEndsAtMs = intent.getLongExtra(RemoteBridge.EXTRA_SLEEP_ENDS_AT_MS, 0L)

                    ViddaTelemetryHub.applyRemoteSnapshot(
                        cpuTempC = cpu,
                        laserTempC = laser,
                        fanLevel = fan,
                        cecVolume = cecVol,
                        cecMuted = cecMuted,
                        streamConnected = streamConn,
                    )
                    val remMin = computeRemainingSleepMinutes()
                    _state.update {
                        it.copy(
                            accessibilityActive = true,
                            sleepTimerMinutes = remMin,
                        )
                    }
                }
                RemoteBridge.ACTION_KEY_CAPTURED -> {
                    val keyCode = intent.getIntExtra(RemoteBridge.EXTRA_KEY_CODE, 0)
                    val scanCode = intent.getIntExtra(RemoteBridge.EXTRA_SCAN_CODE, 0)
                    val label = intent.getStringExtra(RemoteBridge.EXTRA_KEY_LABEL).orEmpty()
                    onCustomRemoteKeyCaptured(keyCode, scanCode, label)
                }
            }
        }
    }

    private fun computeRemainingSleepMinutes(): Int? {
        val endsAt = remoteSleepEndsAtMs
        val now = System.currentTimeMillis()
        if (endsAt <= now) {
            remoteSleepEndsAtMs = 0L
            return null
        }
        return ((endsAt - now + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }

    init {
        registerPackageWatcher()
        registerRemoteBridgeReceiver()
        startClockTicker()
        observeNowPlaying()
        observeVoiceInstallers()
        tizenTubeWatcher.startLiveObserver(viewModelScope) { ttCards ->
            _state.update { cur -> cur.copy(tvMedia = mergeWithTizenTube(cur.tvMedia, ttCards)) }
        }
        loadInitialData()
    }

    private fun observeVoiceInstallers() {
        viewModelScope.launch {
            VoiceServiceInstaller.installState.collect { st ->
                val svcStatus = withContext(Dispatchers.IO) {
                    VoiceServiceInstaller.checkStatus(getApplication())
                }
                _state.update { it.copy(voiceApkInstallState = st, voiceServiceStatus = svcStatus) }
            }
        }
        viewModelScope.launch {
            VoskModelStore.state.collect { st ->
                _state.update { it.copy(voskModelState = st) }
            }
        }
        viewModelScope.launch {
            AppUpdater.state.collect { st ->
                _state.update { it.copy(appUpdateState = st) }
            }
        }
        viewModelScope.launch {
            val ver = AppUpdater.installedVersionName(getApplication())
            _state.update { it.copy(appVersionName = ver) }
            delay(8_000L)
            lastUpdateCheckAtMs = System.currentTimeMillis()
            AppUpdater.checkForUpdates(getApplication(), silent = true)
        }
    }

    private fun registerRemoteBridgeReceiver() {
        val filter = IntentFilter().apply {
            addAction(RemoteBridge.ACTION_REMOTE_STATE)
            addAction(RemoteBridge.ACTION_KEY_CAPTURED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                getApplication(),
                remoteStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    private fun registerPackageWatcher() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        runCatching {
            getApplication<Application>().registerReceiver(packageReceiver, filter)
        }
    }

    override fun onCleared() {
        super.onCleared()
        tizenTubeWatcher.stopLiveObserver()
        soundEngine.release()
        runCatching { getApplication<Application>().unregisterReceiver(packageReceiver) }
        runCatching { getApplication<Application>().unregisterReceiver(remoteStateReceiver) }
    }

    private fun startClockTicker() {
        viewModelScope.launch {
            while (isActive) {
                val now = Date()
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val nextTime = timeFormat.format(now)
                val rawShortDate = shortDateFormat.format(now).replace(".", "")
                val nextShortDate = rawShortDate.replaceFirstChar { it.titlecase(ruLocale) }
                val nextFullDate = fullDateFormat.format(now)
                val nextNight = hour >= 23 || hour < 7
                val a11y = RemoteBridge.isAccessibilityEnabledInSystem(getApplication())
                val remSleep = computeRemainingSleepMinutes()
                _state.update { cur ->
                    val nextSleep = remSleep ?: cur.sleepTimerMinutes?.takeIf { sleepTimerJob?.isActive == true }
                    if (cur.timeText == nextTime &&
                        cur.shortDateText == nextShortDate &&
                        cur.fullDateText == nextFullDate &&
                        cur.isNightWindowActive == nextNight &&
                        cur.accessibilityActive == a11y &&
                        cur.sleepTimerMinutes == nextSleep
                    ) {
                        cur
                    } else {
                        cur.copy(
                            timeText = nextTime,
                            shortDateText = nextShortDate,
                            fullDateText = nextFullDate,
                            isNightWindowActive = nextNight,
                            accessibilityActive = a11y,
                            sleepTimerMinutes = nextSleep,
                        )
                    }
                }
                delay(10_000L)
            }
        }
    }

    private fun observeNowPlaying() {
        viewModelScope.launch {
            nowPlayingMonitor.observe().collect { info ->
                _state.update { it.copy(nowPlaying = info) }
            }
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            prefs = prefsStore.load()
            if (!prefs.voiceDefaultsMigrated) {
                val upgradedShort = if (prefs.micShortActionId == RemoteAction.QUICK_SEARCH.id) {
                    RemoteAction.VOICE_COMMAND.id
                } else {
                    prefs.micShortActionId
                }
                val upgradedLong = if (prefs.micLongActionId == RemoteAction.SCREENSAVER.id) {
                    RemoteAction.VOICE_IN_APP.id
                } else {
                    prefs.micLongActionId
                }
                prefs = prefs.copy(
                    micShortActionId = upgradedShort,
                    micLongActionId = upgradedLong,
                    voiceDefaultsMigrated = true,
                )
                prefsStore.save(prefs)
                RemoteBridge.sendReloadPrefs(getApplication())
            }
            soundEngine.enabled = prefs.focusSoundsEnabled
            refreshVoiceEnvironment()
            rawApps = appRepo.loadApps(includeNoiseArtwork = true)

            val wasFreshInstall = prefs.dockPackages.isEmpty() && !prefs.onboardingCompleted
            if (prefs.dockPackages.isEmpty()) {
                val defaultDock = appRepo.pickDefaultDock(rawApps, MAX_DOCK_SIZE)
                prefs = prefs.copy(dockPackages = defaultDock)
                prefsStore.save(prefs)
            }
            if (wasFreshInstall) {
                _state.update { it.copy(isSetupWizardOpen = true) }
            }

            // Scan local videos in background for Aerial 4K + Local Media catalog
            val localVideos = withContext(Dispatchers.IO) { AerialVideoCatalog.scanLocalVideos() }
            allAerialVideos = AerialVideoCatalog.appleAerials + localVideos

            // Load cached TV media + TizenTube history immediately
            val cachedMedia = mergeWithTizenTube(tvMediaRepo.loadCached(), tizenTubeWatcher.loadHistory())
            _state.update { it.copy(tvMedia = cachedMedia, allAerialVideos = allAerialVideos) }

            rebuildAppLists()
            _state.update { it.copy(isLoading = false) }
            RemoteBridge.sendReloadPrefs(getApplication())
            RemoteBridge.sendPingRemote(getApplication())
            resetIdleTimer()
            launch { refreshSystemImeStatus() }

            refreshTvMedia(offerAuth = false)
            launch {
                wallpaperRepo.loadSelected(prefs.bingPhotoIndex, prefs.customPhotoPath)?.let { bing ->
                    _state.update { it.copy(bingWallpaper = bing) }
                }
                val gallery = wallpaperRepo.loadPhotoGallery()
                if (gallery.isNotEmpty()) {
                    _state.update { it.copy(photoGallery = gallery) }
                }
            }
            if (WallpaperPreset.byId(prefs.wallpaperId) == WallpaperPreset.CINEMA_SCENES) {
                activateCinemaScenes(preferTrailer = false)
            }
            refreshWeather(force = false)
        }

        refreshInputs()
    }

    private var lastHomeResumeMillis = 0L
    private var isHomeInForeground = true
    private var wasStoppedSinceLastResume = false

    fun onHomeResumed() {
        val firstResume = lastHomeResumeMillis == 0L
        isHomeInForeground = true
        val returningFromBackground = wasStoppedSinceLastResume
        wasStoppedSinceLastResume = false
        val now = System.currentTimeMillis()
        if (returningFromBackground && lastHomeResumeMillis > 0L && now - lastHomeResumeMillis > 8_000L &&
            prefs.aerialAutoRotateMinutes == -1 && allAerialVideos.size > 1
        ) {
            cycleAerialVideo(showToast = false)
        }
        lastHomeResumeMillis = now
        refreshWeather(force = false)
        resetIdleTimer()
        if (detectedPlatform == ProjectorPlatform.VIDDA) {
            viewModelScope.launch {
                inputController.releaseTvOutputForAndroid(force = firstResume)
            }
        }
        // Silently re-check GitHub Releases every 4 hours when returning to Home (projector rarely reboots)
        val curUpdate = _state.value.appUpdateState
        if (lastUpdateCheckAtMs > 0L &&
            now - lastUpdateCheckAtMs >= UPDATE_CHECK_INTERVAL_MS &&
            curUpdate !is AppUpdateState.Downloading &&
            curUpdate !is AppUpdateState.Installing &&
            curUpdate !is AppUpdateState.Checking
        ) {
            lastUpdateCheckAtMs = now
            viewModelScope.launch {
                AppUpdater.checkForUpdates(getApplication(), silent = true)
            }
        }
    }

    fun onHomePaused() {
        isHomeInForeground = false
        idleTimerJob?.cancel()
        idleTimerJob = null
    }

    fun onHomeStopped() {
        wasStoppedSinceLastResume = true
    }

    fun onUserActivity() {
        if (isHomeInForeground) resetIdleTimer()
    }

    private fun resetIdleTimer() {
        idleTimerJob?.cancel()
        if (!isHomeInForeground) return
        val minutes = prefs.idleScreensaverMinutes
        if (minutes <= 0) return
        idleTimerJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            if (isHomeInForeground && !_state.value.isScreensaverOpen && !_state.value.hasAnyModalOpen) {
                openScreensaver()
            }
        }
    }

    fun showToast(message: String) {
        toastJob?.cancel()
        _state.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(2_800L)
            _state.update { it.copy(toastMessage = null) }
        }
    }

    fun refreshApps() {
        viewModelScope.launch {
            rawApps = appRepo.loadApps(includeNoiseArtwork = true)
            rebuildAppLists()
        }
    }

    fun refreshInputs() {
        viewModelScope.launch {
            val (connected, netName) = NetworkStatusReader.readNetworkLabel(getApplication())
            val hideEmpty = HIDE_EMPTY_INPUTS_KEY in prefs.hiddenInputIds
            val rawInputs = if (detectedPlatform == ProjectorPlatform.VIDDA || detectedPlatform == ProjectorPlatform.JMGO) {
                runCatching { inputController.listInputs() }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val filtered = rawInputs
                .filter { it.id !in prefs.hiddenInputIds }
                .filter { !hideEmpty || it.status !is InputStatus.Empty }
                .map { src ->
                    val custom = prefs.renamedInputs[src.id]
                    if (!custom.isNullOrBlank()) src.copy(name = custom) else src
                }
                .ifEmpty { rawInputs }

            val customHiddenCount = prefs.hiddenInputIds.count { it != HIDE_EMPTY_INPUTS_KEY }
            _state.update {
                it.copy(
                    inputs = filtered,
                    hideEmptyInputs = hideEmpty,
                    hiddenInputCount = customHiddenCount,
                    networkConnected = connected,
                    networkName = netName,
                    accessibilityActive = RemoteBridge.isAccessibilityEnabledInSystem(getApplication()),
                )
            }
        }
    }

    fun toggleHideEmptyInputs() {
        val nextHidden = if (HIDE_EMPTY_INPUTS_KEY in prefs.hiddenInputIds) {
            prefs.hiddenInputIds - HIDE_EMPTY_INPUTS_KEY
        } else {
            prefs.hiddenInputIds + HIDE_EMPTY_INPUTS_KEY
        }
        prefs = prefs.copy(hiddenInputIds = nextHidden)
        viewModelScope.launch {
            prefsStore.save(prefs)
            refreshInputs()
        }
    }

    fun refreshTvMedia(offerAuth: Boolean = false) {
        viewModelScope.launch {
            val labels = rawApps.associate { it.packageName to (prefs.renamedApps[it.packageName] ?: it.label) }
            val result = tvMediaRepo.refresh(labels, offerAuthPrompt = offerAuth)
            val ttHistory = tizenTubeWatcher.captureLatestIfAvailable()
            val merged = mergeWithTizenTube(result.snapshot, ttHistory)
            val a11yRunning = RemoteBridge.isAccessibilityEnabledInSystem(getApplication())
            _state.update {
                it.copy(
                    tvMedia = merged,
                    adbStatus = result.adbStatus,
                    accessibilityActive = a11yRunning,
                )
            }
            if (detectedPlatform == ProjectorPlatform.VIDDA && result.adbStatus == AdbStatus.CONNECTED) {
                val pkg = getApplication<Application>().packageName
                localAdb.enableNotificationListener(pkg, AetherNotificationListener::class.java.name)
                if (!a11yRunning && !prefs.remoteServiceDisabledByUser) {
                    AccessibilityHealer.ensureRunningSuspend(getApplication())
                }
                refreshSystemImeStatus()
                RemoteBridge.sendPingRemote(getApplication())
                if (offerAuth) {
                    val count = merged.watchNext.size + merged.channels.sumOf { it.items.size }
                    showToast("TV-каналы и пульт Vidda активны ($count)")
                }
            } else if (offerAuth) {
                showToast(
                    if (detectedPlatform == ProjectorPlatform.VIDDA) {
                        "Подтвердите отладку ADB на экране проектора"
                    } else {
                        "Локальный ADB 5555 недоступен на ${detectedPlatform.displayName}"
                    },
                )
            }
        }
    }

    private fun mergeWithTizenTube(snapshot: TvMediaSnapshot, ttCards: List<MediaCard>): TvMediaSnapshot {
        if (ttCards.isEmpty()) return snapshot
        val mergedWatchNext = (ttCards.take(2) + snapshot.watchNext)
            .distinctBy { it.title.lowercase() }
            .take(16)
        val ttChannel = MediaChannelRow(
            channelId = -777L,
            packageName = TizenTubeWatcher.TIZENTUBE_PACKAGE,
            appLabel = "TizenTube",
            title = "Недавние видео",
            items = ttCards,
        )
        val channelsWithoutOld = snapshot.channels.filterNot { it.channelId == -777L }
        return snapshot.copy(
            watchNext = mergedWatchNext,
            channels = listOf(ttChannel) + channelsWithoutOld,
        )
    }

    fun getAdbPublicKey(): String = localAdb.getPublicKeyString()

    fun connectOrRefreshAdb() {
        refreshTvMedia(offerAuth = true)
    }

    fun enableViddaRemote() {
        if (detectedPlatform == ProjectorPlatform.JMGO) {
            setJmgoDefaultLauncher(enabled = true)
            return
        }
        viewModelScope.launch {
            prefs = prefs.copy(remoteServiceDisabledByUser = false)
            prefsStore.save(prefs)
            AetherHealJob.schedulePeriodic(getApplication())
            val ok = AccessibilityHealer.ensureRunningSuspend(getApplication(), force = true)
            delay(500L)
            val active = RemoteBridge.isAccessibilityEnabledInSystem(getApplication())
            _state.update { it.copy(accessibilityActive = active) }
            if (ok || active) {
                RemoteBridge.sendReloadPrefs(getApplication())
                RemoteBridge.sendPingRemote(getApplication())
                showToast("Пульт Vidda (:remote + самолечение) включён")
            } else {
                showToast("Сначала разрешите ADB в пункте «TV-каналы и Watch Next»")
            }
        }
    }

    /** Cleanly toggles AetherAccessibilityService ON or OFF without ever touching ViddaCecFix or JMGO Settings+. */
    fun toggleViddaRemote() {
        if (detectedPlatform == ProjectorPlatform.JMGO) {
            val appCtx = getApplication<Application>()
            val currentlyEnabled = prefs.jmgoOverrideLauncher && JmgoAccessibilityController.isActuallyBound(appCtx)
            setJmgoDefaultLauncher(enabled = !currentlyEnabled)
            return
        }
        if (_state.value.accessibilityActive) {
            viewModelScope.launch {
                prefs = prefs.copy(remoteServiceDisabledByUser = true, openOnPowerOn = false)
                prefsStore.save(prefs)
                _state.update { it.copy(openOnPowerOn = false) }
                RemoteBridge.sendReloadPrefs(getApplication())
                AccessibilityHealer.disableOnlySelf(getApplication())
                delay(400L)
                val active = RemoteBridge.isAccessibilityEnabledInSystem(getApplication())
                _state.update { it.copy(accessibilityActive = active) }
                showToast("Служба пульта и автозапуск отключены (ViddaCecFix сохранён)")
            }
        } else {
            enableViddaRemote()
        }
    }

    private fun setJmgoDefaultLauncher(enabled: Boolean) {
        viewModelScope.launch {
            val appCtx = getApplication<Application>()
            prefs = prefs.copy(jmgoOverrideLauncher = enabled)
            prefsStore.save(prefs)
            RemoteBridge.sendReloadPrefs(appCtx)
            val active = if (enabled) {
                AetherHealJob.schedulePeriodic(appCtx)
                val bound = JmgoAccessibilityController.ensureBoundSuspend(appCtx, forceRebind = !JmgoAccessibilityController.isActuallyBound(appCtx))
                JmgoVoiceAssistantGuard.syncSuppressionAsync(appCtx, suppress = true, force = true)
                bound
            } else {
                AetherHealJob.cancelAll(appCtx)
                JmgoAccessibilityController.setEnabled(appCtx, false)
                JmgoVoiceAssistantGuard.syncSuppressionAsync(appCtx, suppress = false, force = true)
                delay(500L)
                JmgoAccessibilityController.isActuallyBound(appCtx)
            }
            _state.update { it.copy(accessibilityActive = active) }
            if (enabled) {
                if (active) {
                    RemoteBridge.sendReloadPrefs(appCtx)
                    showToast("Aether TV назначен основным лаунчером JMGO ✓")
                } else {
                    showToast("Не удалось включить службу — попробуйте ещё раз")
                }
            } else {
                showToast("Возвращён штатный лаунчер JMGO ✓")
            }
        }
    }

    fun openAppSwitcher() {
        closeControlCenter()
        if (RemoteBridge.isAccessibilityEnabledInSystem(getApplication())) {
            RemoteBridge.sendOpenAppSwitcher(getApplication())
        } else {
            showToast("Включите «Пульт Vidda и App Switcher» в настройках")
        }
    }

    fun stepVolume(delta: Int) {
        volumeController.stepVolume(delta)
    }

    fun toggleMute() {
        volumeController.toggleMute()
        _state.update { it.copy(isMuted = !it.isMuted) }
    }

    fun playPauseMedia() = nowPlayingMonitor.playPause()
    fun skipNextMedia() = nowPlayingMonitor.skipNext()

    fun cycleSleepTimer() {
        val steps = listOf(null, 15, 30, 45, 60, 90, 120)
        val current = _state.value.sleepTimerMinutes
        val nextMinutes = when {
            current == null -> 15
            else -> steps.firstOrNull { it != null && it > current }
        }
        sleepTimerJob?.cancel()
        val endsAt = if (nextMinutes != null) System.currentTimeMillis() + nextMinutes * 60_000L else 0L
        remoteSleepEndsAtMs = endsAt
        _state.update { it.copy(sleepTimerMinutes = nextMinutes) }

        if (RemoteBridge.isAccessibilityEnabledInSystem(getApplication())) {
            RemoteBridge.sendSetSleepTimer(getApplication(), endsAt)
            showToast(
                if (nextMinutes != null) {
                    "Таймер сна: $nextMinutes мин (предупреждение за 60 с)"
                } else {
                    "Таймер сна выключен"
                },
            )
        } else if (nextMinutes != null) {
            sleepTimerJob = viewModelScope.launch {
                var remaining = nextMinutes
                while (remaining > 0) {
                    delay(60_000L)
                    remaining--
                    _state.update { it.copy(sleepTimerMinutes = remaining.takeIf { m -> m > 0 }) }
                }
                localAdb.sleepProjector()
            }
            showToast("Таймер сна: $nextMinutes мин")
        } else {
            showToast("Таймер сна выключен")
        }
    }

    private fun applyRenames(apps: List<LauncherApp>): List<LauncherApp> {
        if (prefs.renamedApps.isEmpty()) return apps
        return apps.map { app ->
            val custom = prefs.renamedApps[app.packageName]
            if (!custom.isNullOrBlank()) app.copy(label = custom) else app
        }
    }

    private fun rebuildAppLists() {
        val namedApps = applyRenames(rawApps)
        val byPkg = namedApps.associateBy { it.packageName }

        val dockApps = prefs.dockPackages
            .mapNotNull { byPkg[it] }
            .filter { it.packageName !in prefs.hiddenPackages || prefs.showSystemNoise }
            .take(MAX_DOCK_SIZE)

        val dockSet = dockApps.map { it.packageName }.toSet()

        val folderEntries = mutableListOf<GridEntry.Folder>()
        val folderPkgSet = mutableSetOf<String>()
        for (folder in prefs.folders) {
            val resolved = folder.packages
                .mapNotNull { byPkg[it] }
                .filter { app ->
                    app.packageName !in dockSet &&
                        (prefs.showSystemNoise || (!app.isSystemNoise && app.packageName !in prefs.hiddenPackages))
                }
            if (resolved.isNotEmpty()) {
                folderEntries += GridEntry.Folder(folder.copy(packages = resolved.map { it.packageName }), resolved)
                folderPkgSet += resolved.map { it.packageName }
            }
        }

        val looseGridApps = namedApps.filter { app ->
            if (app.packageName in dockSet) return@filter false
            if (app.packageName in folderPkgSet) return@filter false
            if (prefs.showSystemNoise) true else (!app.isSystemNoise && app.packageName !in prefs.hiddenPackages)
        }

        val orderIndex = prefs.gridOrder.withIndex().associate { it.value to it.index }
        val sortedLoose = looseGridApps.sortedWith(
            compareBy<LauncherApp> { orderIndex[it.packageName] ?: Int.MAX_VALUE }
                .thenBy { it.label.lowercase() },
        )

        val entries: List<GridEntry> = folderEntries +
            sortedLoose.map { GridEntry.App(it) } +
            GridEntry.AllAppsTile(totalCount = namedApps.size)

        _state.update { current ->
            val validFocused = current.focusedApp?.let { byPkg[it.packageName] } ?: dockApps.firstOrNull()
            val validOpenFolder = current.openFolderId?.takeIf { id -> folderEntries.any { it.folder.id == id } }
            current.copy(
                allApps = namedApps,
                dockApps = dockApps,
                gridEntries = entries,
                folders = prefs.folders,
                hiddenPackages = prefs.hiddenPackages,
                preferredAppChannels = prefs.preferredAppChannels,
                topShelfPriorityPackages = prefs.topShelfPriorityPackages,
                excludedKeyPackages = prefs.excludedKeyPackages,
                showHiddenAndSystem = prefs.showSystemNoise,
                wallpaperPreset = WallpaperPreset.byId(prefs.wallpaperId),
                useAerialVideoScreensaver = prefs.useAerialVideoScreensaver,
                activeAerialVideo = AerialVideoCatalog.byId(prefs.aerialVideoId, allAerialVideos),
                allAerialVideos = allAerialVideos,
                aerialAutoRotateMinutes = prefs.aerialAutoRotateMinutes,
                selectedBingPhotoIndex = prefs.bingPhotoIndex,
                selectedCustomPhotoPath = prefs.customPhotoPath,
                glassStyle = GlassStyle.byId(prefs.glassStyleId),
                posterStyle = PosterStyle.byId(prefs.posterStyleId),
                showContinueWatching = prefs.showContinueWatching,
                showChannelRows = prefs.showChannelRows,
                openOnPowerOn = prefs.openOnPowerOn,
                focusSoundsEnabled = prefs.focusSoundsEnabled,
                idleScreensaverMinutes = prefs.idleScreensaverMinutes,
                nightDimPercent = prefs.nightDimPercent,
                autoNightSchedule = prefs.autoNightSchedule,
                cecVolumeOsdEnabled = prefs.cecVolumeOsdEnabled,
                thermalHudEnabled = prefs.thermalHudEnabled,
                thermalHudPosition = ThermalHudPosition.byId(prefs.thermalHudPositionId),
                jmgoSettingsTranslateEnabled = prefs.jmgoSettingsTranslateEnabled,
                weatherCityName = prefs.weatherCityName,
                useInlineKeyboard = prefs.useInlineKeyboard,
                autoSleepMinutes = prefs.autoSleepMinutes,
                homeDoubleAction = RemoteAction.byId(prefs.homeDoubleActionId),
                homeLongAction = RemoteAction.byId(prefs.homeLongActionId),
                micShortAction = RemoteAction.byId(prefs.micShortActionId),
                micLongAction = RemoteAction.byId(prefs.micLongActionId),
                menuLongAction = RemoteAction.byId(prefs.menuLongActionId),
                menuOnlyInLauncher = prefs.menuOnlyInLauncher,
                customButton = prefs.effectiveCustomButtons().firstOrNull(),
                customButtons = prefs.effectiveCustomButtons(),
                voiceEngineMode = VoiceEngineMode.byId(prefs.voiceEngineModeId),
                voiceDefaultTarget = VoiceDefaultTarget.byId(prefs.voiceDefaultTargetId),
                preferredYoutubePackage = prefs.preferredYoutubePackage,
                preferredRutubePackage = prefs.preferredRutubePackage,
                preferredCinemaPackage = prefs.preferredCinemaPackage,
                focusedApp = validFocused,
                openFolderId = validOpenFolder,
            )
        }
    }

    fun onAppFocused(app: LauncherApp, inDock: Boolean) {
        val prevPkg = _state.value.focusedApp?.packageName
        if (prevPkg != app.packageName || _state.value.focusedInDock != inDock) {
            soundEngine.playFocusTick()
        }
        _state.update {
            it.copy(
                focusedApp = app,
                focusedInDock = inDock,
                focusedInTopShelf = false,
            )
        }
        // SHIELD behavior: when focusing Lampa in Cinema Scenes mode, switch to a cached trailer clip if available
        if (inDock && prevPkg != app.packageName &&
            _state.value.wallpaperPreset == WallpaperPreset.CINEMA_SCENES &&
            app.packageName == "top.rootu.lampa"
        ) {
            advanceCinemaScene(preferTrailer = true)
        }
    }

    fun onFolderFocused() {
        soundEngine.playFocusTick()
        _state.update { it.copy(focusedInDock = false, focusedInTopShelf = false) }
    }

    fun onDockUtilityFocused() {
        soundEngine.playFocusTick()
        _state.update { it.copy(focusedInDock = true, focusedInTopShelf = false) }
    }

    fun onTopShelfCardFocused(card: MediaCard) {
        soundEngine.playFocusTick()
        _state.update {
            it.copy(
                focusedInDock = true,
                focusedInTopShelf = true,
                focusedMediaCard = card,
            )
        }
    }

    fun onMediaRowCardFocused(card: MediaCard) {
        soundEngine.playFocusTick()
        _state.update {
            it.copy(
                focusedInDock = false,
                focusedInTopShelf = false,
                focusedMediaCard = card,
            )
        }
    }

    fun launchApp(app: LauncherApp) {
        soundEngine.playSelectTick()
        closeFolder()
        if (app.packageName == "top.rootu.lampa" && RemoteBridge.isAccessibilityEnabledInSystem(getApplication())) {
            RemoteBridge.sendLaunchNetflixIntro(getApplication(), app.activityName)
        } else {
            ViddaShortcuts.launchApp(getApplication(), app.packageName, app.activityName)
        }
    }

    fun launchMediaCard(card: MediaCard) {
        soundEngine.playSelectTick()
        tvMediaRepo.launchMediaCard(card)
    }

    fun openAppInfo(app: LauncherApp) = ViddaShortcuts.openAppInfo(getApplication(), app.packageName)
    fun uninstallApp(app: LauncherApp) = ViddaShortcuts.uninstallApp(getApplication(), app.packageName)

    fun openProjectorSettings() {
        closeControlCenter()
        ViddaShortcuts.openProjectorSettings(getApplication())
    }

    fun openWifiSettings() {
        closeControlCenter()
        ViddaShortcuts.openWifiSettings(getApplication())
    }

    fun openAllApps(mode: AllAppsMode = AllAppsMode.BROWSE) {
        _state.update {
            it.copy(
                allAppsOverlayMode = mode,
                isControlCenterOpen = false,
                contextMenuApp = null,
                isQuickSearchOpen = false,
                movingAppPackage = null,
            )
        }
    }

    fun closeAllApps() = _state.update { it.copy(allAppsOverlayMode = null) }

    fun openTopShelfPriority() {
        _state.update {
            it.copy(
                isTopShelfPriorityOpen = true,
                isControlCenterOpen = false,
                contextMenuApp = null,
            )
        }
    }

    fun closeTopShelfPriority() = _state.update { it.copy(isTopShelfPriorityOpen = false) }

    fun toggleTopShelfPriority(app: LauncherApp) {
        val enabled = app.packageName in prefs.topShelfPriorityPackages
        val nextSet = if (enabled) {
            prefs.topShelfPriorityPackages - app.packageName
        } else {
            prefs.topShelfPriorityPackages + app.packageName
        }
        prefs = prefs.copy(topShelfPriorityPackages = nextSet)
        _state.update { it.copy(topShelfPriorityPackages = nextSet) }
        showToast(
            if (!enabled) {
                "Top Shelf поверх обоев: ${app.label} ✓"
            } else {
                "Top Shelf приоритет снят: ${app.label}"
            },
        )
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun selectInput(input: InputSource) {
        closeControlCenter()
        viewModelScope.launch { inputController.openInput(input.id) }
    }

    fun openControlCenter() {
        refreshInputs()
        RemoteBridge.sendPingRemote(getApplication())
        viewModelScope.launch { refreshSystemImeStatus() }
        _state.update { it.copy(isControlCenterOpen = true, contextMenuApp = null, isQuickSearchOpen = false) }
    }

    fun closeControlCenter() {
        if (_state.value.isCapturingRemoteKey) {
            RemoteBridge.sendStopKeyCapture(getApplication())
        }
        _state.update { it.copy(isControlCenterOpen = false, isCapturingRemoteKey = false) }
    }

    fun toggleControlCenter() {
        if (_state.value.isControlCenterOpen) closeControlCenter() else openControlCenter()
    }

    fun openQuickSearch(initialQuery: String = "") {
        _state.update {
            it.copy(
                isQuickSearchOpen = true,
                quickSearchInitialQuery = initialQuery,
                isControlCenterOpen = false,
                isScreensaverOpen = false,
                contextMenuApp = null,
            )
        }
    }

    fun closeQuickSearch() = _state.update { it.copy(isQuickSearchOpen = false, quickSearchInitialQuery = "") }

    fun openFullscreenTopShelf() {
        if (_state.value.activeTopShelf != null) {
            _state.update { it.copy(isFullscreenTopShelfOpen = true) }
        }
    }

    fun closeFullscreenTopShelf() = _state.update { it.copy(isFullscreenTopShelfOpen = false) }

    fun openContextMenu(app: LauncherApp) = _state.update { it.copy(contextMenuApp = app, isControlCenterOpen = false) }
    fun closeContextMenu() = _state.update { it.copy(contextMenuApp = null) }
    fun openFolder(folderId: String) = _state.update { it.copy(openFolderId = folderId, contextMenuApp = null) }
    fun closeFolder() = _state.update { it.copy(openFolderId = null) }
    fun openFolderPicker(app: LauncherApp) = _state.update { it.copy(folderPickerApp = app, contextMenuApp = null) }
    fun closeFolderPicker() = _state.update { it.copy(folderPickerApp = null) }
    fun openRenameDialog(app: LauncherApp) = _state.update { it.copy(renameAppTarget = app, contextMenuApp = null) }
    fun closeRenameDialog() = _state.update { it.copy(renameAppTarget = null) }

    fun openScreensaver() {
        _state.update {
            it.copy(
                isScreensaverOpen = true,
                isControlCenterOpen = false,
                isQuickSearchOpen = false,
                isFullscreenTopShelfOpen = false,
                contextMenuApp = null,
                openFolderId = null,
            )
        }
    }

    fun closeScreensaver() {
        _state.update { it.copy(isScreensaverOpen = false) }
        resetIdleTimer()
    }

    // --- Settings & Customization ---

    fun cycleWallpaper() {
        val next = WallpaperPreset.byId(prefs.wallpaperId).next()
        prefs = prefs.copy(wallpaperId = next.id)
        _state.update { it.copy(wallpaperPreset = next) }
        showToast("Обои: ${next.title}")
        if (next == WallpaperPreset.CINEMA_SCENES) {
            activateCinemaScenes(preferTrailer = _state.value.focusedApp?.packageName == "top.rootu.lampa")
        } else {
            stopCinemaRotation()
        }
        viewModelScope.launch {
            prefsStore.save(prefs)
            if (next == WallpaperPreset.AERIAL_BING && _state.value.bingWallpaper == null) {
                wallpaperRepo.loadSelected(prefs.bingPhotoIndex, prefs.customPhotoPath)?.let { bing ->
                    _state.update { it.copy(bingWallpaper = bing) }
                }
            }
        }
    }

    fun advanceCinemaScene(preferTrailer: Boolean = false) {
        viewModelScope.launch {
            val next = cinemaSceneRepo.nextScene(preferTrailer = preferTrailer)
            if (next != null) {
                _state.update { it.copy(activeCinemaScene = next) }
                scheduleNextCinemaTick(next)
            }
            ensureCinemaPrefetch(includeTrailers = true)
        }
    }

    private fun activateCinemaScenes(preferTrailer: Boolean) {
        viewModelScope.launch {
            val initial = cinemaSceneRepo.loadInitialCachedScene(preferTrailer = preferTrailer)
            if (initial != null) {
                _state.update { it.copy(activeCinemaScene = initial) }
                scheduleNextCinemaTick(initial)
            }
            ensureCinemaPrefetch(includeTrailers = true)
        }
    }

    private fun ensureCinemaPrefetch(includeTrailers: Boolean) {
        if (cinemaPrefetchJob?.isActive == true) return
        cinemaPrefetchJob = viewModelScope.launch {
            val added = cinemaSceneRepo.prefetchPool(includeTrailers = includeTrailers)
            if (added > 0 && _state.value.wallpaperPreset == WallpaperPreset.CINEMA_SCENES && _state.value.activeCinemaScene == null) {
                val first = cinemaSceneRepo.loadInitialCachedScene(
                    preferTrailer = _state.value.focusedApp?.packageName == "top.rootu.lampa",
                )
                if (first != null) {
                    _state.update { it.copy(activeCinemaScene = first) }
                    scheduleNextCinemaTick(first)
                }
            }
        }
    }

    private fun scheduleNextCinemaTick(current: CinemaScene) {
        cinemaRotationJob?.cancel()
        // Videos advance on playback end (with a 24s safety fallback); stills rotate smoothly every 14s
        val delayMs = if (current.isVideo) 24_000L else 14_000L
        cinemaRotationJob = viewModelScope.launch {
            delay(delayMs)
            val cur = _state.value
            if (cur.wallpaperPreset == WallpaperPreset.CINEMA_SCENES && !cur.hasAnyModalOpen) {
                advanceCinemaScene(preferTrailer = cur.focusedApp?.packageName == "top.rootu.lampa")
            } else if (cur.wallpaperPreset == WallpaperPreset.CINEMA_SCENES) {
                scheduleNextCinemaTick(current)
            }
        }
    }

    private fun stopCinemaRotation() {
        cinemaRotationJob?.cancel()
        cinemaRotationJob = null
    }

    fun toggleAerialVideoScreensaver() {
        val next = !prefs.useAerialVideoScreensaver
        prefs = prefs.copy(useAerialVideoScreensaver = next)
        _state.update { it.copy(useAerialVideoScreensaver = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun cycleAerialVideo(showToast: Boolean = true) {
        val curIdx = allAerialVideos.indexOfFirst { it.id == prefs.aerialVideoId }.coerceAtLeast(0)
        val next = allAerialVideos[(curIdx + 1) % allAerialVideos.size]
        prefs = prefs.copy(aerialVideoId = next.id)
        _state.update { it.copy(activeAerialVideo = next) }
        if (showToast) showToast("Aerial: ${next.title}")
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun openAerialPicker() {
        viewModelScope.launch {
            val local = withContext(Dispatchers.IO) { AerialVideoCatalog.scanLocalVideos() }
            allAerialVideos = AerialVideoCatalog.appleAerials + local
            _state.update {
                it.copy(
                    allAerialVideos = allAerialVideos,
                    isAerialPickerOpen = true,
                    isControlCenterOpen = false,
                )
            }
        }
    }

    fun closeAerialPicker() = _state.update { it.copy(isAerialPickerOpen = false) }

    fun selectAerialVideo(video: AerialVideo) {
        prefs = prefs.copy(aerialVideoId = video.id, wallpaperId = WallpaperPreset.AERIAL_VIDEO.id)
        _state.update {
            it.copy(
                activeAerialVideo = video,
                wallpaperPreset = WallpaperPreset.AERIAL_VIDEO,
            )
        }
        showToast("Aerial 4K: ${video.title}")
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun cycleAerialAutoRotate() {
        val steps = listOf(0, -1, 5, 15, 30)
        val idx = steps.indexOf(prefs.aerialAutoRotateMinutes)
        val next = steps[(idx + 1) % steps.size]
        prefs = prefs.copy(aerialAutoRotateMinutes = next)
        _state.update { it.copy(aerialAutoRotateMinutes = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun openPhotoGallery() {
        _state.update { it.copy(isPhotoGalleryOpen = true, isControlCenterOpen = false) }
        viewModelScope.launch {
            val gallery = wallpaperRepo.loadPhotoGallery()
            _state.update { it.copy(photoGallery = gallery) }
        }
    }

    fun closePhotoGallery() = _state.update { it.copy(isPhotoGalleryOpen = false) }

    fun openWeatherCityPicker() {
        _state.update {
            it.copy(
                isWeatherCityPickerOpen = true,
                isControlCenterOpen = false,
                weatherCitySearchResults = emptyList(),
                isSearchingWeatherCities = false,
            )
        }
    }

    fun closeWeatherCityPicker() {
        weatherSearchJob?.cancel()
        _state.update {
            it.copy(
                isWeatherCityPickerOpen = false,
                isSearchingWeatherCities = false,
            )
        }
    }

    fun searchWeatherCities(query: String) {
        weatherSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _state.update { it.copy(weatherCitySearchResults = emptyList(), isSearchingWeatherCities = false) }
            return
        }
        _state.update { it.copy(isSearchingWeatherCities = true) }
        weatherSearchJob = viewModelScope.launch {
            val results = weatherRepo.searchCities(trimmed)
            _state.update {
                it.copy(
                    weatherCitySearchResults = results,
                    isSearchingWeatherCities = false,
                )
            }
        }
    }

    fun selectWeatherCity(city: WeatherCityCandidate?) {
        weatherSearchJob?.cancel()
        prefs = if (city != null) {
            prefs.copy(
                weatherCityName = city.name,
                weatherLatitude = city.latitude,
                weatherLongitude = city.longitude,
            )
        } else {
            prefs.copy(
                weatherCityName = "",
                weatherLatitude = null,
                weatherLongitude = null,
            )
        }
        _state.update {
            it.copy(
                weatherCityName = prefs.weatherCityName,
                isWeatherCityPickerOpen = false,
                isSearchingWeatherCities = false,
            )
        }
        showToast(if (city != null) "Город погоды: ${city.name}" else "Погода: авто по IP")
        viewModelScope.launch {
            prefsStore.save(prefs)
            val fresh = weatherRepo.loadWeather(force = true, manualCity = prefs.manualWeatherCity())
            _state.update { it.copy(weather = fresh) }
        }
    }

    private fun refreshWeather(force: Boolean) {
        val manual = prefs.manualWeatherCity()
        viewModelScope.launch {
            weatherRepo.loadWeather(force = force, manualCity = manual)?.let { w ->
                _state.update { it.copy(weather = w) }
            }
        }
    }

    fun selectPhotoGalleryItem(item: PhotoGalleryItem) {
        val nextBingIdx = item.bingIndex ?: prefs.bingPhotoIndex
        val nextCustom = item.localPath
        prefs = prefs.copy(
            bingPhotoIndex = nextBingIdx,
            customPhotoPath = nextCustom,
            wallpaperId = WallpaperPreset.AERIAL_BING.id,
        )
        _state.update {
            it.copy(
                selectedBingPhotoIndex = nextBingIdx,
                selectedCustomPhotoPath = nextCustom,
                wallpaperPreset = WallpaperPreset.AERIAL_BING,
            )
        }
        showToast("Загрузка: ${item.title}")
        viewModelScope.launch {
            prefsStore.save(prefs)
            wallpaperRepo.loadSelected(nextBingIdx, nextCustom)?.let { loaded ->
                _state.update { it.copy(bingWallpaper = loaded) }
            }
        }
    }

    fun openHdmiEditor(input: InputSource) {
        _state.update { it.copy(editingHdmiInput = input, isControlCenterOpen = false) }
    }

    fun closeHdmiEditor() = _state.update { it.copy(editingHdmiInput = null) }

    fun renameHdmiInput(inputId: String, newName: String) {
        val nextMap = prefs.renamedInputs.toMutableMap()
        if (newName.isBlank()) nextMap.remove(inputId) else nextMap[inputId] = newName
        prefs = prefs.copy(renamedInputs = nextMap)
        viewModelScope.launch {
            prefsStore.save(prefs)
            refreshInputs()
            showToast(if (newName.isBlank()) "Имя входа сброшено" else "Вход назван «$newName»")
        }
    }

    fun hideHdmiInput(inputId: String) {
        prefs = prefs.copy(hiddenInputIds = prefs.hiddenInputIds + inputId)
        viewModelScope.launch {
            prefsStore.save(prefs)
            refreshInputs()
            showToast("Вход скрыт (вернуть можно в Диагностике)")
        }
    }

    fun restoreHiddenInputs() {
        val keepEmptyFlag = if (HIDE_EMPTY_INPUTS_KEY in prefs.hiddenInputIds) setOf(HIDE_EMPTY_INPUTS_KEY) else emptySet()
        prefs = prefs.copy(hiddenInputIds = keepEmptyFlag)
        viewModelScope.launch {
            prefsStore.save(prefs)
            refreshInputs()
            showToast("Все скрытые HDMI возвращены")
        }
    }

    fun toggleAutoNightSchedule() {
        val next = !prefs.autoNightSchedule
        prefs = prefs.copy(autoNightSchedule = next)
        _state.update { it.copy(autoNightSchedule = next) }
        showToast(if (next) "Авто-ночной режим 23:00–07:00 включён" else "Авто-ночной режим выключен")
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun toggleCecVolumeOsd() {
        val next = !prefs.cecVolumeOsdEnabled
        prefs = prefs.copy(cecVolumeOsdEnabled = next)
        _state.update { it.copy(cecVolumeOsdEnabled = next) }
        showToast(if (next) "CEC-громкость OSD включена" else "CEC-громкость OSD выключена")
        savePrefsAndNotifyRemote()
    }

    fun toggleThermalHud() {
        val next = !prefs.thermalHudEnabled
        prefs = prefs.copy(thermalHudEnabled = next)
        _state.update { it.copy(thermalHudEnabled = next) }
        showToast(if (next) "Монитор CPU и лазера включён" else "Монитор CPU и лазера выключен")
        savePrefsAndNotifyRemote()
    }

    fun toggleJmgoSettingsTranslate() {
        val next = !prefs.jmgoSettingsTranslateEnabled
        prefs = prefs.copy(jmgoSettingsTranslateEnabled = next)
        _state.update { it.copy(jmgoSettingsTranslateEnabled = next) }
        showToast(if (next) "Перевод настроек JMGO включён" else "Перевод настроек JMGO выключен")
        savePrefsAndNotifyRemote()
    }

    private fun savePrefsAndNotifyRemote() {
        viewModelScope.launch {
            prefsStore.save(prefs)
            RemoteBridge.sendReloadPrefs(getApplication())
        }
    }

    private suspend fun refreshSystemImeStatus() {
        val cur = if (detectedPlatform == ProjectorPlatform.VIDDA) {
            localAdb.getCurrentIme()
        } else {
            runCatching {
                Settings.Secure.getString(
                    getApplication<Application>().contentResolver,
                    Settings.Secure.DEFAULT_INPUT_METHOD,
                )
            }.getOrNull()
        }
        val isAether = cur?.contains("AetherKeyboardService") == true
        _state.update { it.copy(isAetherSystemImeActive = isAether) }
    }

    fun toggleSystemKeyboard() {
        if (detectedPlatform != ProjectorPlatform.VIDDA) {
            val opened = ViddaShortcuts.openInputMethodSettings(getApplication())
            showToast(
                if (opened) {
                    "Выберите Aether Keyboard или LeanKey в системном меню"
                } else {
                    "Откройте «Настройки → Клавиатура» проектора"
                },
            )
            viewModelScope.launch {
                delay(1_500L)
                refreshSystemImeStatus()
            }
            return
        }
        viewModelScope.launch {
            val wantAether = !_state.value.isAetherSystemImeActive
            val targetId = if (wantAether) {
                AetherKeyboardService.COMPONENT_ID
            } else {
                AetherKeyboardService.RUKEYBOARD_ID
            }
            val ok = localAdb.enableAndSetIme(targetId)
            refreshSystemImeStatus()
            if (ok) {
                showToast(
                    if (wantAether) {
                        "Системная клавиатура: Aether Keyboard (Liquid Glass)"
                    } else {
                        "Системная клавиатура: LeanKeyboard (ruKeyboard)"
                    },
                )
            } else {
                showToast("Не удалось переключить клавиатуру (проверьте ADB)")
            }
        }
    }

    fun toggleInlineKeyboard() {
        val next = !prefs.useInlineKeyboard
        prefs = prefs.copy(useInlineKeyboard = next)
        _state.update { it.copy(useInlineKeyboard = next) }
        showToast(
            if (next) {
                "В поиске: встроенная клавиатура Aether (60 FPS)"
            } else {
                "В поиске: системная клавиатура Android TV"
            },
        )
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun cycleAutoSleepMinutes() {
        val steps = listOf(0, 30, 60, 90, 120, 180)
        val idx = steps.indexOf(prefs.autoSleepMinutes).coerceAtLeast(0)
        val next = steps[(idx + 1) % steps.size]
        prefs = prefs.copy(autoSleepMinutes = next)
        _state.update { it.copy(autoSleepMinutes = next) }
        showToast(if (next == 0) "Автосон при простое выключен" else "Автосон при простое: $next мин")
        savePrefsAndNotifyRemote()
    }

    fun openRemoteButtons() {
        _state.update { it.copy(isRemoteButtonsOpen = true, isControlCenterOpen = false) }
    }

    fun closeRemoteButtons() {
        if (_state.value.isCapturingRemoteKey) {
            RemoteBridge.sendStopKeyCapture(getApplication())
        }
        _state.update { it.copy(isRemoteButtonsOpen = false, isCapturingRemoteKey = false, capturingReplaceIndex = null) }
    }

    // --- Voice Search & Fork Routing Settings ---

    fun openVoiceSettings() {
        refreshVoiceEnvironment()
        _state.update { it.copy(isVoiceSettingsOpen = true, isControlCenterOpen = false) }
    }

    fun closeVoiceSettings() {
        VoiceServiceInstaller.resetState()
        _state.update { it.copy(isVoiceSettingsOpen = false) }
    }

    fun refreshVoiceEnvironment() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val (svc, vosk, yt, rt, cin) = withContext(Dispatchers.IO) {
                val s = VoiceServiceInstaller.checkStatus(ctx)
                val v = VoskModelStore.refreshState(ctx)
                val y = VoiceAppRouter.listInstalledYoutubeClients(ctx)
                val r = VoiceAppRouter.listInstalledRutubeClients(ctx)
                val c = VoiceAppRouter.listInstalledCinemaClients(ctx)
                VoiceEnvSnapshot(s, v, y, r, c)
            }
            _state.update {
                it.copy(
                    voiceServiceStatus = svc,
                    voskModelState = vosk,
                    youtubeClients = yt,
                    rutubeClients = rt,
                    cinemaClients = cin,
                )
            }
        }
    }

    fun setVoiceEngineMode(mode: VoiceEngineMode) {
        prefs = prefs.copy(voiceEngineModeId = mode.id)
        _state.update { it.copy(voiceEngineMode = mode) }
        showToast("Голосовой движок: ${mode.title}")
        savePrefsAndNotifyRemote()
    }

    fun setVoiceDefaultTarget(target: VoiceDefaultTarget) {
        prefs = prefs.copy(voiceDefaultTargetId = target.id)
        _state.update { it.copy(voiceDefaultTarget = target) }
        showToast("Поиск по умолч.: ${target.title}")
        savePrefsAndNotifyRemote()
    }

    fun setPreferredYoutubePackage(pkg: String) {
        prefs = prefs.copy(preferredYoutubePackage = pkg)
        _state.update { it.copy(preferredYoutubePackage = pkg) }
        val label = if (pkg.isBlank()) "Авто" else VoiceAppRouter.appLabel(getApplication(), pkg)
        showToast("YouTube клиент: $label")
        savePrefsAndNotifyRemote()
    }

    fun setPreferredRutubePackage(pkg: String) {
        prefs = prefs.copy(preferredRutubePackage = pkg)
        _state.update { it.copy(preferredRutubePackage = pkg) }
        val label = if (pkg.isBlank()) "Авто (Futuba)" else VoiceAppRouter.appLabel(getApplication(), pkg)
        showToast("Rutube клиент: $label")
        savePrefsAndNotifyRemote()
    }

    fun setPreferredCinemaPackage(pkg: String) {
        prefs = prefs.copy(preferredCinemaPackage = pkg)
        _state.update { it.copy(preferredCinemaPackage = pkg) }
        val label = if (pkg.isBlank()) "Авто" else VoiceAppRouter.appLabel(getApplication(), pkg)
        showToast("Кинотеатр: $label")
        savePrefsAndNotifyRemote()
    }

    fun testVoiceSearch() {
        closeVoiceSettings()
        VoiceOverlayActivity.launch(
            context = getApplication(),
            mode = VoiceOverlayActivity.MODE_COMMAND,
            foregroundPkg = getApplication<Application>().packageName,
            hasEditable = false,
        )
    }

    fun installVoiceServiceApk() {
        if (detectedPlatform != ProjectorPlatform.VIDDA) {
            refreshVoiceEnvironment()
            val st = VoiceServiceInstaller.checkStatus(getApplication())
            showToast(
                if (st.installed && st.hasRecordAudio) {
                    "Google Voice (Katniss) готов к работе ✓"
                } else if (st.installed) {
                    "Выдайте разрешение «Микрофон» для Google Voice"
                } else {
                    "Установите com.google.android.katniss (2.2.0.FTV.DK) для онлайн-поиска"
                },
            )
            return
        }
        viewModelScope.launch {
            showToast("Загрузка Vidda-Voice-Service.apk…")
            val ok = VoiceServiceInstaller.downloadAndInstall(getApplication())
            refreshVoiceEnvironment()
            if (ok) {
                showToast("Vidda Voice Service готов ✓")
            }
        }
    }

    fun grantVoiceServiceAudioPermission() {
        if (detectedPlatform != ProjectorPlatform.VIDDA) {
            val app = getApplication<Application>()
            val pkg = VoiceServiceInstaller.onlineServicePackage(app)
            val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { app.startActivity(intent); true }.getOrDefault(false)
            showToast(
                if (opened) {
                    "Разрешите доступ к «Микрофону» для Google Voice"
                } else {
                    "Выдайте разрешение «Микрофон» для $pkg в настройках"
                },
            )
            return
        }
        viewModelScope.launch {
            val ok = VoiceServiceInstaller.grantAudioPermissionViaAdb(getApplication())
            refreshVoiceEnvironment()
            showToast(
                if (ok) "Разрешение микрофона выдано ✓" else "Не удалось выдать разрешение (проверьте ADB)",
            )
        }
    }

    fun downloadVoskModel() {
        viewModelScope.launch {
            showToast("Скачивание офлайн-модели Vosk (~46 МБ)…")
            val ok = VoskModelStore.downloadAndInstall(getApplication())
            refreshVoiceEnvironment()
            if (ok) showToast("Офлайн-модель Vosk установлена ✓")
        }
    }

    fun deleteVoskModel() {
        viewModelScope.launch {
            VoskModelStore.deleteModel(getApplication())
            refreshVoiceEnvironment()
            showToast("Офлайн-модель Vosk удалена")
        }
    }

    // --- Thermal HUD Position, Setup Wizard & GitHub Auto-Updater ---

    fun cycleThermalHudPosition() {
        val next = ThermalHudPosition.byId(prefs.thermalHudPositionId).next()
        prefs = prefs.copy(thermalHudPositionId = next.id)
        _state.update { it.copy(thermalHudPosition = next) }
        showToast("Термо-HUD: ${next.title}")
        savePrefsAndNotifyRemote()
    }

    fun openSetupWizard() {
        refreshVoiceEnvironment()
        viewModelScope.launch { refreshSystemImeStatus() }
        _state.update { it.copy(isSetupWizardOpen = true, isControlCenterOpen = false) }
    }

    fun finishSetupWizard() {
        if (!prefs.onboardingCompleted) {
            prefs = prefs.copy(onboardingCompleted = true)
            viewModelScope.launch { prefsStore.save(prefs) }
        }
        _state.update { it.copy(isSetupWizardOpen = false) }
    }

    fun enableAetherKeyboardExplicit() {
        if (detectedPlatform != ProjectorPlatform.VIDDA) {
            val opened = ViddaShortcuts.openInputMethodSettings(getApplication())
            showToast(
                if (opened) {
                    "Выберите Aether Keyboard в открывшемся списке"
                } else {
                    "Переключите клавиатуру в настройках проектора"
                },
            )
            viewModelScope.launch {
                delay(1_500L)
                refreshSystemImeStatus()
            }
            return
        }
        viewModelScope.launch {
            val ok = localAdb.enableAndSetIme(AetherKeyboardService.COMPONENT_ID)
            refreshSystemImeStatus()
            showToast(if (ok) "Клавиатура Aether Keyboard включена ✓" else "Не удалось включить (проверьте ADB)")
        }
    }

    fun openNotificationListenerSettings() {
        if (!ViddaShortcuts.openNotificationListenerSettings(getApplication())) {
            ViddaShortcuts.openProjectorSettings(getApplication())
        }
    }

    fun checkOrInstallAppUpdate() {
        val current = _state.value.appUpdateState
        if (current is AppUpdateState.Available) {
            viewModelScope.launch {
                showToast("Скачивание Aether TV v${current.version}…")
                AppUpdater.downloadAndInstall(getApplication(), current)
            }
            return
        }
        if (current is AppUpdateState.Checking || current is AppUpdateState.Downloading || current is AppUpdateState.Installing) {
            return
        }
        viewModelScope.launch {
            showToast("Проверка обновлений на GitHub…")
            lastUpdateCheckAtMs = System.currentTimeMillis()
            when (val res = AppUpdater.checkForUpdates(getApplication(), silent = false)) {
                is AppUpdateState.Available -> showToast("Доступна версия v${res.version}! Нажмите ещё раз для установки")
                is AppUpdateState.UpToDate -> showToast("Установлена последняя версия (v${res.currentVersion}) ✓")
                is AppUpdateState.Error -> showToast("Ошибка проверки: ${res.message}")
                else -> Unit
            }
        }
    }

    private data class VoiceEnvSnapshot(
        val svc: VoiceServiceStatus,
        val vosk: VoskModelState,
        val yt: List<VoiceClientOption>,
        val rt: List<VoiceClientOption>,
        val cin: List<VoiceClientOption>,
    )

    fun returnToHomeDock() {
        if (_state.value.isCapturingRemoteKey) {
            RemoteBridge.sendStopKeyCapture(getApplication())
        }
        _state.update {
            it.copy(
                isControlCenterOpen = false,
                isQuickSearchOpen = false,
                isFullscreenTopShelfOpen = false,
                allAppsOverlayMode = null,
                isTopShelfPriorityOpen = false,
                isAerialPickerOpen = false,
                isPhotoGalleryOpen = false,
                isDiagnosticsOpen = false,
                isRemoteButtonsOpen = false,
                isVoiceSettingsOpen = false,
                isSetupWizardOpen = false,
                editingHdmiInput = null,
                folderContextMenuTarget = null,
                renameFolderTarget = null,
                contextMenuApp = null,
                openFolderId = null,
                folderPickerApp = null,
                renameAppTarget = null,
                isScreensaverOpen = false,
                isCapturingRemoteKey = false,
                movingAppPackage = null,
                movingFolderId = null,
                focusedInTopShelf = false,
                focusedInDock = true,
                homeReturnToken = it.homeReturnToken + 1,
            )
        }
    }

    fun setHomeDoubleAction(action: RemoteAction) {
        prefs = prefs.copy(homeDoubleActionId = action.id)
        _state.update { it.copy(homeDoubleAction = action) }
        showToast("Home ×2 → ${action.title}")
        savePrefsAndNotifyRemote()
    }

    fun setHomeLongAction(action: RemoteAction) {
        prefs = prefs.copy(homeLongActionId = action.id)
        _state.update { it.copy(homeLongAction = action) }
        showToast("Home (удерж.) → ${action.title}")
        savePrefsAndNotifyRemote()
    }

    fun setMicShortAction(action: RemoteAction) {
        prefs = prefs.copy(micShortActionId = action.id)
        _state.update { it.copy(micShortAction = action) }
        showToast("Микрофон → ${action.title}")
        savePrefsAndNotifyRemote()
    }

    fun setMicLongAction(action: RemoteAction) {
        prefs = prefs.copy(micLongActionId = action.id)
        _state.update { it.copy(micLongAction = action) }
        showToast("Микрофон (удерж.) → ${action.title}")
        savePrefsAndNotifyRemote()
    }

    fun setMenuLongAction(action: RemoteAction) {
        prefs = prefs.copy(menuLongActionId = action.id)
        _state.update { it.copy(menuLongAction = action) }
        showToast("Меню (удерж.) → ${action.title}")
        savePrefsAndNotifyRemote()
    }

    private fun updateCustomButtons(updated: List<CustomButtonBinding>) {
        prefs = prefs.copy(
            customButtons = updated,
            customButton = updated.firstOrNull(),
        )
        _state.update {
            it.copy(
                customButtons = updated,
                customButton = updated.firstOrNull(),
                isCapturingRemoteKey = false,
                capturingReplaceIndex = null,
            )
        }
        savePrefsAndNotifyRemote()
    }

    fun setCustomButtonAction(index: Int, action: RemoteAction) {
        val list = prefs.effectiveCustomButtons().toMutableList()
        val cur = list.getOrNull(index) ?: return
        list[index] = cur.copy(actionId = action.id)
        updateCustomButtons(list)
        showToast("«${cur.label}» → ${action.title}")
    }

    fun cycleHomeDoubleAction() {
        val next = RemoteAction.byId(prefs.homeDoubleActionId).next()
        prefs = prefs.copy(homeDoubleActionId = next.id)
        _state.update { it.copy(homeDoubleAction = next) }
        savePrefsAndNotifyRemote()
    }

    fun cycleHomeLongAction() {
        val next = RemoteAction.byId(prefs.homeLongActionId).next()
        prefs = prefs.copy(homeLongActionId = next.id)
        _state.update { it.copy(homeLongAction = next) }
        savePrefsAndNotifyRemote()
    }

    fun cycleMicShortAction() {
        val next = RemoteAction.byId(prefs.micShortActionId).next()
        prefs = prefs.copy(micShortActionId = next.id)
        _state.update { it.copy(micShortAction = next) }
        savePrefsAndNotifyRemote()
    }

    fun cycleMicLongAction() {
        val next = RemoteAction.byId(prefs.micLongActionId).next()
        prefs = prefs.copy(micLongActionId = next.id)
        _state.update { it.copy(micLongAction = next) }
        savePrefsAndNotifyRemote()
    }

    fun cycleMenuLongAction() {
        val next = RemoteAction.byId(prefs.menuLongActionId).next()
        prefs = prefs.copy(menuLongActionId = next.id)
        _state.update { it.copy(menuLongAction = next) }
        savePrefsAndNotifyRemote()
    }

    fun toggleMenuOnlyInLauncher() {
        val next = !prefs.menuOnlyInLauncher
        prefs = prefs.copy(menuOnlyInLauncher = next)
        _state.update { it.copy(menuOnlyInLauncher = next) }
        savePrefsAndNotifyRemote()
    }

    fun cancelCustomKeyCapture() {
        if (_state.value.isCapturingRemoteKey) {
            _state.update { it.copy(isCapturingRemoteKey = false, capturingReplaceIndex = null) }
            RemoteBridge.sendStopKeyCapture(getApplication())
        }
    }

    fun startCustomKeyCapture(replaceIndex: Int? = null) {
        if (!RemoteBridge.isAccessibilityEnabledInSystem(getApplication())) {
            showToast("Сначала включите «Пульт Vidda»")
            return
        }
        val alreadyCapturingSame = _state.value.isCapturingRemoteKey && _state.value.capturingReplaceIndex == replaceIndex
        if (alreadyCapturingSame) {
            _state.update { it.copy(isCapturingRemoteKey = false, capturingReplaceIndex = null) }
            RemoteBridge.sendStopKeyCapture(getApplication())
            return
        }
        _state.update { it.copy(isCapturingRemoteKey = true, capturingReplaceIndex = replaceIndex) }
        RemoteBridge.sendStartKeyCapture(getApplication())
        showToast("Нажмите нужную кнопку на пульте (Назад — отмена)")
    }

    private fun onCustomRemoteKeyCaptured(keyCode: Int, scanCode: Int, label: String) {
        if (keyCode == 0 && scanCode == 0) {
            _state.update { it.copy(isCapturingRemoteKey = false, capturingReplaceIndex = null) }
            return
        }
        val list = prefs.effectiveCustomButtons().toMutableList()
        val replaceIdx = _state.value.capturingReplaceIndex
        val cleanLabel = label.ifBlank { "KEY $keyCode" }

        val resultBinding: CustomButtonBinding
        if (replaceIdx != null && replaceIdx in list.indices) {
            val prev = list[replaceIdx]
            // Avoid duplicate physical key elsewhere in the list
            val dupIdx = list.indexOfFirst {
                it !== prev &&
                    ((scanCode != 0 && it.scanCode == scanCode) || (keyCode != 0 && it.keyCode == keyCode))
            }
            val updated = prev.copy(keyCode = keyCode, scanCode = scanCode, label = cleanLabel)
            list[replaceIdx] = updated
            if (dupIdx >= 0 && dupIdx != replaceIdx) {
                list.removeAt(dupIdx)
            }
            resultBinding = updated
        } else {
            val existingIdx = list.indexOfFirst {
                (scanCode != 0 && it.scanCode == scanCode) || (keyCode != 0 && it.keyCode == keyCode)
            }
            if (existingIdx >= 0) {
                val prev = list[existingIdx]
                val updated = prev.copy(keyCode = keyCode, scanCode = scanCode, label = cleanLabel)
                list[existingIdx] = updated
                resultBinding = updated
            } else {
                val created = CustomButtonBinding(
                    keyCode = keyCode,
                    scanCode = scanCode,
                    label = cleanLabel,
                    actionId = RemoteAction.CONTROL_CENTER.id,
                    launcherOnly = false,
                )
                list.add(created)
                resultBinding = created
            }
        }
        updateCustomButtons(list)
        showToast("Кнопка «${resultBinding.label}» → ${RemoteAction.byId(resultBinding.actionId).title}")
    }

    fun toggleCustomButtonLauncherOnly(index: Int) {
        val list = prefs.effectiveCustomButtons().toMutableList()
        val cur = list.getOrNull(index) ?: return
        list[index] = cur.copy(launcherOnly = !cur.launcherOnly)
        updateCustomButtons(list)
    }

    fun removeCustomButton(index: Int) {
        val list = prefs.effectiveCustomButtons().toMutableList()
        val removed = list.getOrNull(index) ?: return
        list.removeAt(index)
        RemoteBridge.sendStopKeyCapture(getApplication())
        updateCustomButtons(list)
        showToast("Кнопка «${removed.label}» удалена")
    }

    fun openDiagnostics() {
        _state.update { it.copy(isDiagnosticsOpen = true, isControlCenterOpen = false) }
    }

    fun closeDiagnostics() = _state.update { it.copy(isDiagnosticsOpen = false) }

    fun clearAllCaches() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            AerialVideoCache.clearCache(app)
            runCatching { coil3.SingletonImageLoader.get(app).diskCache?.clear() }
            runCatching { File(app.cacheDir, "coil_posters").deleteRecursively() }
            runCatching { File(app.cacheDir, "image_cache").deleteRecursively() }
            withContext(Dispatchers.Main) {
                showToast("Кэш Aerial 4K и обложек очищен")
            }
        }
    }

    fun turnScreenOffAudioOnly() {
        if (!ViddaShortcuts.turnScreenOffAudioOnly(getApplication())) {
            showToast("Функция «Экран выкл» недоступна на этой прошивке")
        }
    }

    fun openDisplaySettings() {
        if (!ViddaShortcuts.openDisplaySettings(getApplication())) {
            ViddaShortcuts.openProjectorSettings(getApplication())
        }
    }

    fun openSoundSettings() {
        if (!ViddaShortcuts.openSoundSettings(getApplication())) {
            ViddaShortcuts.openProjectorSettings(getApplication())
        }
    }

    fun rebootProjector() {
        viewModelScope.launch {
            val ok = localAdb.rebootProjector()
            if (!ok) showToast("Для перезагрузки требуется разрешение ADB")
        }
    }

    fun cycleGlassStyle() {
        val next = GlassStyle.byId(prefs.glassStyleId).next()
        prefs = prefs.copy(glassStyleId = next.id)
        _state.update { it.copy(glassStyle = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun cyclePosterStyle() {
        val next = PosterStyle.byId(prefs.posterStyleId).next()
        prefs = prefs.copy(posterStyleId = next.id)
        _state.update { it.copy(posterStyle = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun toggleContinueWatching() {
        val next = !prefs.showContinueWatching
        prefs = prefs.copy(showContinueWatching = next)
        _state.update { it.copy(showContinueWatching = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun toggleChannelRows() {
        val next = !prefs.showChannelRows
        prefs = prefs.copy(showChannelRows = next)
        _state.update { it.copy(showChannelRows = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun toggleOpenOnPowerOn() {
        val next = !prefs.openOnPowerOn
        prefs = prefs.copy(openOnPowerOn = next)
        _state.update { it.copy(openOnPowerOn = next) }
        viewModelScope.launch {
            prefsStore.save(prefs)
            RemoteBridge.sendReloadPrefs(getApplication())
        }
        showToast(if (next) "Автозапуск при включении включён" else "Автозапуск при включении отключён")
    }

    fun toggleFocusSounds() {
        val next = !prefs.focusSoundsEnabled
        soundEngine.enabled = next
        if (next) soundEngine.playFocusTick()
        prefs = prefs.copy(focusSoundsEnabled = next)
        _state.update { it.copy(focusSoundsEnabled = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun cycleIdleScreensaver() {
        val steps = listOf(0, 3, 5, 10)
        val idx = steps.indexOf(prefs.idleScreensaverMinutes)
        val next = steps[(idx + 1) % steps.size]
        prefs = prefs.copy(idleScreensaverMinutes = next)
        _state.update { it.copy(idleScreensaverMinutes = next) }
        resetIdleTimer()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun cycleNightDim() {
        val steps = listOf(0, 20, 40)
        val idx = steps.indexOf(prefs.nightDimPercent)
        val next = steps[(idx + 1) % steps.size]
        prefs = prefs.copy(nightDimPercent = next)
        _state.update { it.copy(nightDimPercent = next) }
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun toggleShowHiddenAndSystem() {
        val nextShow = !prefs.showSystemNoise
        prefs = prefs.copy(showSystemNoise = nextShow)
        viewModelScope.launch {
            prefsStore.save(prefs)
            rawApps = appRepo.loadApps(includeNoiseArtwork = true)
            rebuildAppLists()
        }
    }

    fun exportBackup() {
        viewModelScope.launch {
            prefsStore.exportBackup(prefs)
                .onSuccess { name -> showToast("Бэкап сохранён: $name") }
                .onFailure { showToast("Ошибка сохранения бэкапа") }
        }
    }

    fun importBackup() {
        viewModelScope.launch {
            prefsStore.importBackup()
                .onSuccess { restored ->
                    prefs = restored
                    soundEngine.enabled = prefs.focusSoundsEnabled
                    rawApps = appRepo.loadApps(includeNoiseArtwork = true)
                    rebuildAppLists()
                    refreshInputs()
                    refreshWeather(force = true)
                    RemoteBridge.sendReloadPrefs(getApplication())
                    resetIdleTimer()
                    showToast("Настройки восстановлены")
                }
                .onFailure { showToast("Файл бэкапа не найден") }
        }
    }

    fun sleepProjector() {
        closeControlCenter()
        viewModelScope.launch {
            val ok = localAdb.sleepProjector()
            if (!ok) showToast("Для сна проектора требуется разрешение ADB")
        }
    }

    // --- Per-App Channel Binding & Key-Exclusion (Monet Practices) ---

    fun cyclePreferredChannel(app: LauncherApp) {
        val appChannels = _state.value.tvMedia.channels.filter { it.packageName == app.packageName }
        if (appChannels.size < 2) return
        val currentId = prefs.preferredAppChannels[app.packageName]
        val options: List<Long?> = listOf(null) + appChannels.map { it.channelId }
        val nextIdx = (options.indexOf(currentId) + 1) % options.size
        val nextId = options[nextIdx]

        val nextMap = prefs.preferredAppChannels.toMutableMap()
        if (nextId == null) nextMap.remove(app.packageName) else nextMap[app.packageName] = nextId
        prefs = prefs.copy(preferredAppChannels = nextMap)
        _state.update { it.copy(preferredAppChannels = nextMap) }
        val name = appChannels.firstOrNull { it.channelId == nextId }?.title ?: "Авто"
        showToast("Top Shelf (${app.label}): $name")
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun toggleKeyExclusion(app: LauncherApp) {
        val nextSet = if (app.packageName in prefs.excludedKeyPackages) {
            prefs.excludedKeyPackages - app.packageName
        } else {
            prefs.excludedKeyPackages + app.packageName
        }
        prefs = prefs.copy(excludedKeyPackages = nextSet)
        _state.update { it.copy(excludedKeyPackages = nextSet) }
        savePrefsAndNotifyRemote()
    }

    // --- App Organization ---

    fun toggleDockPin(app: LauncherApp) {
        val current = prefs.dockPackages.toMutableList()
        if (app.packageName in current) {
            current.remove(app.packageName)
        } else {
            if (current.size >= MAX_DOCK_SIZE) current.removeAt(current.lastIndex)
            current.add(app.packageName)
        }
        val cleanedFolders = prefs.folders
            .map { f -> f.copy(packages = f.packages.filterNot { it == app.packageName }) }
            .filter { it.packages.isNotEmpty() }
        prefs = prefs.copy(
            dockPackages = current,
            folders = cleanedFolders,
            hiddenPackages = prefs.hiddenPackages - app.packageName,
        )
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun startMoveMode(app: LauncherApp) {
        _state.update {
            it.copy(
                contextMenuApp = null,
                allAppsOverlayMode = null,
                movingAppPackage = app.packageName,
                movingFolderId = null,
                focusedApp = app,
                focusedInDock = app.packageName in prefs.dockPackages,
            )
        }
        showToast("Перемещение: ◀ ▶ ▲ ▼ — двигать · OK — готово")
    }

    fun openFolderContextMenu(folder: AppFolder) {
        _state.update { it.copy(folderContextMenuTarget = folder, isControlCenterOpen = false) }
    }

    fun closeFolderContextMenu() = _state.update { it.copy(folderContextMenuTarget = null) }

    fun openRenameFolder(folder: AppFolder) {
        _state.update {
            it.copy(
                renameFolderTarget = folder,
                folderContextMenuTarget = null,
                openFolderId = null,
            )
        }
    }

    fun closeRenameFolder() = _state.update { it.copy(renameFolderTarget = null) }

    fun renameFolder(folder: AppFolder, newName: String) {
        val nextFolders = prefs.folders.map { f ->
            if (f.id == folder.id) f.copy(name = newName) else f
        }
        prefs = prefs.copy(folders = nextFolders)
        rebuildAppLists()
        showToast("Папка переименована в «$newName»")
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun startMoveFolder(folder: AppFolder) {
        _state.update {
            it.copy(
                folderContextMenuTarget = null,
                openFolderId = null,
                movingAppPackage = null,
                movingFolderId = folder.id,
                focusedInDock = false,
            )
        }
    }

    fun moveActiveFolder(dx: Int) {
        val folderId = _state.value.movingFolderId ?: return
        val current = prefs.folders.toMutableList()
        val idx = current.indexOfFirst { it.id == folderId }
        if (idx < 0) return
        val target = (idx + dx).coerceIn(0, current.lastIndex)
        if (target == idx) return
        val item = current.removeAt(idx)
        current.add(target, item)
        prefs = prefs.copy(folders = current)
        soundEngine.playFocusTick()
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun stopMoveMode(showSavedToast: Boolean = true) {
        if (!_state.value.isAnyMoving) return
        _state.update { it.copy(movingAppPackage = null, movingFolderId = null) }
        if (showSavedToast) showToast("Порядок сохранён")
    }

    fun moveActiveApp(dx: Int, dy: Int) {
        val pkg = _state.value.movingAppPackage ?: return
        val app = _state.value.allApps.firstOrNull { it.packageName == pkg } ?: return
        val dockIdx = prefs.dockPackages.indexOf(pkg)

        if (dockIdx >= 0) {
            if (dx != 0) {
                val current = prefs.dockPackages.toMutableList()
                val target = (dockIdx + dx).coerceIn(0, current.lastIndex)
                if (target != dockIdx) {
                    current.removeAt(dockIdx)
                    current.add(target, pkg)
                    prefs = prefs.copy(dockPackages = current)
                    soundEngine.playFocusTick()
                    rebuildAppLists()
                    viewModelScope.launch { prefsStore.save(prefs) }
                }
            } else if (dy > 0) {
                // Move down from Dock into top of App Grid
                val nextDock = prefs.dockPackages - pkg
                val currentGrid = _state.value.gridEntries
                    .filterIsInstance<GridEntry.App>()
                    .map { it.app.packageName }
                val nextGrid = listOf(pkg) + currentGrid.filterNot { it == pkg }
                prefs = prefs.copy(dockPackages = nextDock, gridOrder = nextGrid)
                soundEngine.playFocusTick()
                rebuildAppLists()
                _state.update { it.copy(focusedInDock = false, focusedApp = app) }
                viewModelScope.launch { prefsStore.save(prefs) }
            }
            return
        }

        val loosePackages = _state.value.gridEntries
            .filterIsInstance<GridEntry.App>()
            .map { it.app.packageName }
            .toMutableList()
        val idx = loosePackages.indexOf(pkg)
        if (idx < 0) return

        // Moving UP from the first grid row pins directly into Dock!
        if (dy < 0 && idx < GRID_COLUMNS) {
            val nextDock = prefs.dockPackages.toMutableList()
            if (pkg !in nextDock) {
                if (nextDock.size >= MAX_DOCK_SIZE) {
                    val bumped = nextDock.removeAt(nextDock.lastIndex)
                    loosePackages.removeAt(idx)
                    loosePackages.add(0, bumped)
                } else {
                    loosePackages.removeAt(idx)
                }
                nextDock.add(idx.coerceIn(0, nextDock.size), pkg)
                prefs = prefs.copy(dockPackages = nextDock, gridOrder = loosePackages)
                soundEngine.playFocusTick()
                rebuildAppLists()
                _state.update { it.copy(focusedInDock = true, focusedApp = app) }
                viewModelScope.launch { prefsStore.save(prefs) }
            }
            return
        }

        val delta = dx + dy * GRID_COLUMNS
        if (delta == 0) return
        val target = (idx + delta).coerceIn(0, loosePackages.lastIndex)
        if (target == idx) return
        loosePackages.removeAt(idx)
        loosePackages.add(target, pkg)
        prefs = prefs.copy(gridOrder = loosePackages)
        soundEngine.playFocusTick()
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun moveApp(app: LauncherApp, delta: Int) {
        val dockIdx = prefs.dockPackages.indexOf(app.packageName)
        if (dockIdx >= 0) {
            val current = prefs.dockPackages.toMutableList()
            val target = (dockIdx + delta).coerceIn(0, current.lastIndex)
            if (target == dockIdx) return
            current.removeAt(dockIdx)
            current.add(target, app.packageName)
            prefs = prefs.copy(dockPackages = current)
            rebuildAppLists()
            viewModelScope.launch { prefsStore.save(prefs) }
            return
        }

        val loosePackages = _state.value.gridEntries
            .filterIsInstance<GridEntry.App>()
            .map { it.app.packageName }
            .toMutableList()
        val idx = loosePackages.indexOf(app.packageName)
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, loosePackages.lastIndex)
        if (target == idx) return
        loosePackages.removeAt(idx)
        loosePackages.add(target, app.packageName)
        prefs = prefs.copy(gridOrder = loosePackages)
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun assignAppToFolder(app: LauncherApp, folderId: String) {
        val nextFolders = prefs.folders.map { f ->
            val without = f.packages.filterNot { it == app.packageName }
            if (f.id == folderId) f.copy(packages = without + app.packageName) else f.copy(packages = without)
        }.filter { it.packages.isNotEmpty() }

        prefs = prefs.copy(folders = nextFolders, dockPackages = prefs.dockPackages - app.packageName)
        closeFolderPicker()
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
        showToast("Добавлено в папку")
    }

    fun createFolderWithApp(app: LauncherApp, folderName: String) {
        val cleaned = prefs.folders.map { f ->
            f.copy(packages = f.packages.filterNot { it == app.packageName })
        }.filter { it.packages.isNotEmpty() }
        val newFolder = AppFolder(
            id = UUID.randomUUID().toString().take(8),
            name = folderName,
            packages = listOf(app.packageName),
        )
        prefs = prefs.copy(folders = cleaned + newFolder, dockPackages = prefs.dockPackages - app.packageName)
        closeFolderPicker()
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
        showToast("Папка «$folderName» создана")
    }

    fun removeAppFromFolder(app: LauncherApp) {
        val nextFolders = prefs.folders
            .map { f -> f.copy(packages = f.packages.filterNot { it == app.packageName }) }
            .filter { it.packages.isNotEmpty() }
        prefs = prefs.copy(folders = nextFolders)
        val openId = _state.value.openFolderId
        if (openId != null && nextFolders.none { it.id == openId }) {
            _state.update { it.copy(openFolderId = null) }
        }
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun deleteFolder(folder: AppFolder) {
        prefs = prefs.copy(folders = prefs.folders.filterNot { it.id == folder.id })
        closeFolder()
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
        showToast("Папка расформирована")
    }

    fun renameApp(app: LauncherApp, newName: String) {
        val nextMap = prefs.renamedApps.toMutableMap()
        if (newName.isBlank()) nextMap.remove(app.packageName) else nextMap[app.packageName] = newName
        prefs = prefs.copy(renamedApps = nextMap)
        closeRenameDialog()
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    fun resetAppName(app: LauncherApp) = renameApp(app, "")

    fun toggleHidden(app: LauncherApp) {
        val nextHidden = if (app.packageName in prefs.hiddenPackages) {
            prefs.hiddenPackages - app.packageName
        } else {
            prefs.hiddenPackages + app.packageName
        }
        val nextDock = if (app.packageName in nextHidden) {
            prefs.dockPackages - app.packageName
        } else {
            prefs.dockPackages
        }
        prefs = prefs.copy(dockPackages = nextDock, hiddenPackages = nextHidden)
        rebuildAppLists()
        viewModelScope.launch { prefsStore.save(prefs) }
    }

    companion object {
        const val MAX_DOCK_SIZE = 6
        const val GRID_COLUMNS = 6
        private const val HIDE_EMPTY_INPUTS_KEY = "__hide_empty_hdmi__"
        private const val UPDATE_CHECK_INTERVAL_MS = 4L * 60L * 60L * 1000L
    }
}
