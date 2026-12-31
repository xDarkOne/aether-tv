package dev.xdark.aethertv.ui.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.xdark.aethertv.data.AppUpdateState
import dev.xdark.aethertv.model.GridEntry
import dev.xdark.aethertv.model.LauncherApp
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.model.PosterStyle
import dev.xdark.aethertv.model.WallpaperPreset
import dev.xdark.aethertv.ui.components.AerialPickerOverlay
import dev.xdark.aethertv.ui.components.AllAppsMode
import dev.xdark.aethertv.ui.components.AllAppsOverlay
import dev.xdark.aethertv.ui.components.AmbientScreensaver
import dev.xdark.aethertv.ui.components.AppContextMenu
import dev.xdark.aethertv.ui.components.BackdropLayer
import dev.xdark.aethertv.ui.components.resolveEffectiveBackdrop
import dev.xdark.aethertv.ui.components.ControlCenterOverlay
import dev.xdark.aethertv.ui.components.DiagnosticsOverlay
import dev.xdark.aethertv.ui.components.FolderContextMenuOverlay
import dev.xdark.aethertv.ui.components.FolderModalOverlay
import dev.xdark.aethertv.ui.components.FolderPickerOverlay
import dev.xdark.aethertv.ui.components.FullscreenTopShelfOverlay
import dev.xdark.aethertv.ui.components.HdmiEditOverlay
import dev.xdark.aethertv.ui.components.LiquidGlassPanel
import dev.xdark.aethertv.ui.components.LocalGlassStyle
import dev.xdark.aethertv.ui.components.PhotoGalleryOverlay
import dev.xdark.aethertv.ui.components.WeatherCityOverlay
import androidx.compose.runtime.mutableIntStateOf
import dev.xdark.aethertv.ui.components.QuickSearchOverlay
import dev.xdark.aethertv.ui.components.RemoteButtonsOverlay
import dev.xdark.aethertv.ui.components.RenameAppOverlay
import dev.xdark.aethertv.ui.components.RenameFolderOverlay
import dev.xdark.aethertv.ui.components.SetupWizardOverlay
import dev.xdark.aethertv.ui.components.TopShelfMediaBackdrop
import dev.xdark.aethertv.ui.components.TopShelfMediaDeck
import dev.xdark.aethertv.ui.components.TopShelfPriorityOverlay
import dev.xdark.aethertv.ui.components.TvOsAppCard
import dev.xdark.aethertv.ui.components.TvOsFolderCard
import dev.xdark.aethertv.ui.components.TvOsIcon
import dev.xdark.aethertv.ui.components.TvOsMediaRowSection
import dev.xdark.aethertv.ui.components.TvOsSymbol
import dev.xdark.aethertv.ui.components.VoiceSettingsOverlay
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens
import dev.xdark.aethertv.ui.theme.TvOsTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    viewModel: LauncherViewModel,
    onRequestMicPermission: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val firstDockFocus = remember { FocusRequester() }
    val dockAddFocus = remember { FocusRequester() }
    val dockFocusRequesters = remember(state.dockApps.size) {
        List(state.dockApps.size) { idx -> if (idx == 0) firstDockFocus else FocusRequester() }
    }
    var lastFocusedDockIndex by remember { mutableIntStateOf(0) }
    val activeDockFocus = if (state.dockApps.isEmpty()) {
        dockAddFocus
    } else {
        dockFocusRequesters.getOrElse(
            lastFocusedDockIndex.coerceIn(0, state.dockApps.lastIndex),
        ) { dockAddFocus }
    }
    var restoreFocusToTopShelf by remember { mutableStateOf(false) }
    var returnFocusToAllAppsTile by remember { mutableStateOf(false) }
    val movingAppFocus = remember { FocusRequester() }
    val allAppsTileFocus = remember { FocusRequester() }
    val topShelfFirstFocus = remember { FocusRequester() }
    val statusPillFocus = remember { FocusRequester() }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val gridRevealScrollPx = with(density) { 296.dp.roundToPx() }

    val blurredBackdrop: ImageBitmap? = remember(state.wallpaperPreset, state.bingWallpaper, state.activeCinemaScene) {
        when (state.wallpaperPreset) {
            WallpaperPreset.AERIAL_BING -> state.bingWallpaper?.blurredImage
            WallpaperPreset.CINEMA_SCENES -> state.activeCinemaScene?.wallpaper?.blurredImage ?: state.bingWallpaper?.blurredImage
            else -> null
        }
    }

    val isScrolledIntoGrid by remember {
        derivedStateOf {
            !state.focusedInDock || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 80
        }
    }

    val focusedInDockRef by rememberUpdatedState(state.focusedInDock)
    val tvOsBringIntoView = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (focusedInDockRef) return 0f
                val target = containerSize * 0.30f
                return offset - target
            }
        }
    }

    // Apple TV smooth scroll: immediately reveals App Grid on the VERY FIRST Down press from Dock,
    // and smoothly returns to Top Shelf + Dock on Up back into Dock.
    LaunchedEffect(state.focusedInDock) {
        if (state.focusedInDock) {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                listState.animateScrollToItem(0, 0)
            }
        } else {
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < gridRevealScrollPx / 2) {
                listState.animateScrollToItem(0, gridRevealScrollPx)
            }
        }
    }

    LaunchedEffect(state.isLoading, state.dockApps.isEmpty(), state.hasAnyModalOpen) {
        if (!state.isLoading && !hasRequestedInitialFocus && !state.hasAnyModalOpen) {
            hasRequestedInitialFocus = true
            runCatching { activeDockFocus.requestFocus() }
        }
    }

    // Keep focus locked onto the actively moving app or folder card across reorder steps
    LaunchedEffect(state.movingAppPackage, state.movingFolderId, state.dockApps, state.gridEntries) {
        if (state.isAnyMoving) {
            runCatching { movingAppFocus.requestFocus() }
        }
    }

    // Restore focus cleanly on the VERY FIRST Back press when any modal dismisses:
    // - If opened from the Grid "Все приложения" tile -> return directly to that tile!
    // - If returning to Dock while scrolled deep into the grid -> scroll back to item 0 first so Dock is attached!
    // - Re-verify after modal exit animation finishes (~170ms) so AnimatedVisibility disposal can never drop focus!
    LaunchedEffect(state.hasAnyModalOpen) {
        if (!state.hasAnyModalOpen && hasRequestedInitialFocus && !state.isAnyMoving) {
            delay(40L)
            val targetTile = returnFocusToAllAppsTile
            val targetTopShelf = restoreFocusToTopShelf && state.activeTopShelf != null
            returnFocusToAllAppsTile = false
            restoreFocusToTopShelf = false

            suspend fun focusTarget() {
                when {
                    targetTile -> {
                        val ok = runCatching { allAppsTileFocus.requestFocus(); true }.getOrDefault(false)
                        if (!ok) {
                            listState.scrollToItem(0, 0)
                            delay(35L)
                            runCatching { activeDockFocus.requestFocus() }
                        }
                    }
                    targetTopShelf -> {
                        runCatching { topShelfFirstFocus.requestFocus() }
                    }
                    else -> {
                        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 80) {
                            listState.scrollToItem(0, 0)
                            delay(35L)
                        }
                        runCatching { activeDockFocus.requestFocus() }
                    }
                }
            }

            focusTarget()
            delay(170L)
            if (!state.hasAnyModalOpen && !state.isAnyMoving) {
                focusTarget()
            }
        }
    }

    // Home button press while inside Aether TV -> always return cleanly to the Dock apps!
    LaunchedEffect(state.homeReturnToken) {
        if (state.homeReturnToken > 0) {
            restoreFocusToTopShelf = false
            returnFocusToAllAppsTile = false
            listState.animateScrollToItem(0, 0)
            delay(40L)
            runCatching { activeDockFocus.requestFocus() }
        }
    }

    val gridRows = remember(state.gridEntries) {
        state.gridEntries.chunked(LauncherViewModel.GRID_COLUMNS)
    }

    val activeTopShelf = state.activeTopShelf
    val featuredChannels = state.featuredChannelRows
    val rootW = rootSize.width.toFloat()
    val rootH = rootSize.height.toFloat()

    CompositionLocalProvider(LocalGlassStyle provides state.glassStyle) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { rootSize = it }
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                        viewModel.onUserActivity()
                    }

                    // Apple TV free Move Mode: D-pad moves the lifted app or folder directly, OK / Back finishes!
                    if (state.isAnyMoving && !state.hasAnyModalOpen) {
                        val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                            native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                            native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                        when (native.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                                    if (state.movingFolderId != null) viewModel.moveActiveFolder(-1)
                                    else viewModel.moveActiveApp(-1, 0)
                                }
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                                    if (state.movingFolderId != null) viewModel.moveActiveFolder(1)
                                    else viewModel.moveActiveApp(1, 0)
                                }
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN && state.movingAppPackage != null) {
                                    viewModel.moveActiveApp(0, -1)
                                }
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN && state.movingAppPackage != null) {
                                    viewModel.moveActiveApp(0, 1)
                                }
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_BACK -> {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN) viewModel.stopMoveMode()
                                return@onPreviewKeyEvent true
                            }
                            else -> if (isOk) {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                                    viewModel.stopMoveMode()
                                }
                                return@onPreviewKeyEvent true
                            }
                        }
                    }

                    if (native.action != AndroidKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false

                    when (native.keyCode) {
                        AndroidKeyEvent.KEYCODE_SEARCH -> {
                            if (!state.hasAnyModalOpen || state.isQuickSearchOpen) {
                                viewModel.openQuickSearch()
                                true
                            } else {
                                false
                            }
                        }
                        AndroidKeyEvent.KEYCODE_MENU -> {
                            if (!state.hasAnyModalOpen || state.isControlCenterOpen) {
                                viewModel.toggleControlCenter()
                                true
                            } else {
                                false
                            }
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                            // Pressing UP while already browsing Top Shelf opens Fullscreen Top Shelf Showcase!
                            if (state.focusedInTopShelf && !state.hasAnyModalOpen && activeTopShelf != null) {
                                viewModel.openFullscreenTopShelf()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                }
                // Bottom-up Back fallback AFTER active overlays get first crack at multi-level Back
                // (e.g. ControlCenter tabs, SetupWizard previous step, QuickSearch keyboard, RemoteButtons capture).
                .onKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action != AndroidKeyEvent.ACTION_DOWN || native.keyCode != AndroidKeyEvent.KEYCODE_BACK) {
                        return@onKeyEvent false
                    }
                    when {
                        state.isScreensaverOpen -> {
                            viewModel.closeScreensaver()
                            true
                        }
                        state.isFullscreenTopShelfOpen -> {
                            restoreFocusToTopShelf = true
                            viewModel.closeFullscreenTopShelf()
                            true
                        }
                        state.isDiagnosticsOpen -> {
                            viewModel.closeDiagnostics()
                            true
                        }
                        state.isSetupWizardOpen -> {
                            viewModel.finishSetupWizard()
                            true
                        }
                        state.isVoiceSettingsOpen -> {
                            viewModel.closeVoiceSettings()
                            true
                        }
                        state.isRemoteButtonsOpen -> {
                            if (state.isCapturingRemoteKey) {
                                viewModel.cancelCustomKeyCapture()
                            } else {
                                viewModel.closeRemoteButtons()
                            }
                            true
                        }
                        state.editingHdmiInput != null -> {
                            viewModel.closeHdmiEditor()
                            true
                        }
                        state.isAerialPickerOpen -> {
                            viewModel.closeAerialPicker()
                            true
                        }
                        state.isPhotoGalleryOpen -> {
                            viewModel.closePhotoGallery()
                            true
                        }
                        state.isWeatherCityPickerOpen -> {
                            viewModel.closeWeatherCityPicker()
                            true
                        }
                        state.renameFolderTarget != null -> {
                            viewModel.closeRenameFolder()
                            true
                        }
                        state.folderContextMenuTarget != null -> {
                            viewModel.closeFolderContextMenu()
                            true
                        }
                        state.renameAppTarget != null -> {
                            viewModel.closeRenameDialog()
                            true
                        }
                        state.folderPickerApp != null -> {
                            viewModel.closeFolderPicker()
                            true
                        }
                        state.contextMenuApp != null -> {
                            viewModel.closeContextMenu()
                            true
                        }
                        state.isTopShelfPriorityOpen -> {
                            viewModel.closeTopShelfPriority()
                            true
                        }
                        state.allAppsOverlayMode != null -> {
                            viewModel.closeAllApps()
                            true
                        }
                        state.isQuickSearchOpen -> {
                            viewModel.closeQuickSearch()
                            true
                        }
                        state.openFolderId != null -> {
                            viewModel.closeFolder()
                            true
                        }
                        state.isControlCenterOpen -> {
                            viewModel.closeControlCenter()
                            true
                        }
                        state.focusedInTopShelf -> {
                            runCatching { activeDockFocus.requestFocus() }
                            true
                        }
                        isScrolledIntoGrid -> {
                            scope.launch {
                                listState.animateScrollToItem(0)
                                runCatching { activeDockFocus.requestFocus() }
                            }
                            true
                        }
                        else -> true
                    }
                },
        ) {
            val hasNonScreensaverModal = state.hasAnyModalOpen && !state.isScreensaverOpen
            val effectiveBackdrop = resolveEffectiveBackdrop(
                wallpaperPreset = state.wallpaperPreset,
                activeAerialVideoUri = state.activeAerialVideo.uri,
                activeCinemaScene = state.activeCinemaScene,
                isScreensaverOpen = state.isScreensaverOpen,
                useAerialVideoScreensaver = state.useAerialVideoScreensaver,
                isScrolledIntoGrid = isScrolledIntoGrid,
                hasAnyModalOpen = state.hasAnyModalOpen,
                isControlCenterOpen = state.isControlCenterOpen,
                hasActiveTopShelf = activeTopShelf != null,
            )
            val homeContentAlphaState = animateFloatAsState(
                targetValue = if (state.isScreensaverOpen) 0f else 1f,
                animationSpec = tween(durationMillis = if (state.isScreensaverOpen) 380 else 240),
                label = "homeContentScreensaverAlpha",
            )

            // 1. Single shared atmospheric 4K / dynamic tvOS / Aerial 4K Video backdrop
            // Shared seamlessly with AmbientScreensaver so exiting screensaver never tears down
            // or recreates ExoPlayer / SurfaceView (zero black flash, zero playback reset).
            BackdropLayer(
                preset = effectiveBackdrop.preset,
                bingWallpaper = state.bingWallpaper,
                focusedApp = state.focusedApp,
                focusedAccentColor = state.focusedAccentColor,
                focusedInDock = state.focusedInDock,
                isScrolledIntoGrid = effectiveBackdrop.isScrolledIntoGrid,
                dimForOverlay = effectiveBackdrop.dimForOverlay,
                enableDrift = effectiveBackdrop.enableDrift,
                aerialVideoUri = effectiveBackdrop.aerialVideoUri,
                cinemaScene = effectiveBackdrop.cinemaScene,
                onAdvanceCinemaScene = {
                    viewModel.advanceCinemaScene(
                        preferTrailer = !state.isScreensaverOpen && state.focusedApp?.packageName == "top.rootu.lampa",
                    )
                },
                suppressBrandHero = effectiveBackdrop.suppressBrandHero,
                pauseVideo = effectiveBackdrop.pauseVideo,
            )

            // 1b. Full-bleed Movie/Show Hero Backdrop when live Top Shelf is active
            if (activeTopShelf != null) {
                TopShelfMediaBackdrop(
                    heroCard = activeTopShelf.heroCard,
                    dimmedForGrid = isScrolledIntoGrid || hasNonScreensaverModal,
                    modifier = Modifier.graphicsLayer { alpha = homeContentAlphaState.value },
                )
            }

            // 2. Authentic tvOS 27 Layout: 66% Top Shelf + Liquid Glass Dock + Continue Watching + Grid + Channels
            // CRITICAL: Completely block D-pad focus on the background Home content whenever ANY modal
            // (SetupWizard, ControlCenter, ContextMenu, etc.) is open so the cursor can NEVER escape behind it!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = homeContentAlphaState.value }
                    .focusProperties {
                        canFocus = !state.hasAnyModalOpen
                        onEnter = { if (state.hasAnyModalOpen) cancelFocusChange() }
                    },
            ) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides tvOsBringIntoView) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 56.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                    item(key = "hero_and_dock") {
                        var isDockAddFocused by remember { mutableStateOf(false) }
                        var isHeaderFocused by remember { mutableStateOf(false) }
                        val dockDimAlphaState = animateFloatAsState(
                            targetValue = if (isHeaderFocused) 0.80f else 1.0f,
                            animationSpec = tween(160),
                            label = "dockHeaderDimAlpha",
                        )
                        val showUnderDockCaption = activeTopShelf == null &&
                            !state.isControlCenterOpen &&
                            !isHeaderFocused &&
                            !isScrolledIntoGrid &&
                            (state.focusedInDock || isDockAddFocused)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            TopShelfZone(
                                focusedApp = state.focusedApp,
                                focusedInDock = state.focusedInDock,
                                isDockAddFocused = isDockAddFocused,
                                activeTopShelf = activeTopShelf,
                                posterStyle = state.posterStyle,
                                isTopShelfFocused = state.focusedInTopShelf,
                                showStatusPill = !state.isControlCenterOpen,
                                timeText = state.timeText,
                                headerDateText = state.shortDateText,
                                appUpdateState = state.appUpdateState,
                                blurredBackdrop = blurredBackdrop,
                                rootWidthPx = rootW,
                                rootHeightPx = rootH,
                                statusPillFocus = statusPillFocus,
                                topShelfFirstFocus = topShelfFirstFocus,
                                firstDockFocus = activeDockFocus,
                                onHeaderFocusChanged = { isHeaderFocused = it },
                                onTopShelfCardFocused = viewModel::onTopShelfCardFocused,
                                onTopShelfCardClick = viewModel::launchMediaCard,
                                onOpenControlCenter = viewModel::openControlCenter,
                                onTriggerAppUpdate = viewModel::checkOrInstallAppUpdate,
                            )

                            AppleTvLiquidGlassDock(
                                apps = state.dockApps,
                                dockFocusRequesters = dockFocusRequesters,
                                dockAddFocus = dockAddFocus,
                                movingAppPackage = state.movingAppPackage,
                                movingFocusRequester = movingAppFocus,
                                blurredBackdrop = blurredBackdrop,
                                rootWidthPx = rootW,
                                rootHeightPx = rootH,
                                upTargetFocusRequester = if (activeTopShelf != null) topShelfFirstFocus else statusPillFocus,
                                isAddFocused = isDockAddFocused,
                                dockAlphaState = dockDimAlphaState,
                                onAddFocusChanged = { focused ->
                                    isDockAddFocused = focused
                                    if (focused) viewModel.onDockUtilityFocused()
                                },
                                onAppClick = viewModel::launchApp,
                                onAppLongPress = viewModel::openContextMenu,
                                onAppFocused = { idx, app ->
                                    lastFocusedDockIndex = idx
                                    isDockAddFocused = false
                                    viewModel.onAppFocused(app, inDock = true)
                                },
                                onAddClick = { viewModel.openAllApps(AllAppsMode.DOCK_PICKER) },
                            )

                            DockTrackingCaption(
                                visible = showUnderDockCaption,
                                label = if (isDockAddFocused) "Добавить в Dock" else state.focusedApp?.label.orEmpty(),
                                appsCount = state.dockApps.size,
                                focusedSlotIndex = if (isDockAddFocused) state.dockApps.size else lastFocusedDockIndex,
                                isAddFocused = isDockAddFocused,
                                rootWidthPx = rootW,
                            )
                        }
                    }

                    // Peeking App Grid (right below Dock for classic tvOS geometry!)
                    if (gridRows.isNotEmpty()) {
                        item(key = "grid_spacer") {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    itemsIndexed(
                        items = gridRows,
                        key = { idx, row -> "row_${idx}_${row.firstOrNull()?.stableKey}" },
                    ) { rowIndex, rowEntries ->
                        AppGridRow(
                            entries = rowEntries,
                            movingAppPackage = state.movingAppPackage,
                            movingFolderId = state.movingFolderId,
                            movingFocusRequester = movingAppFocus,
                            allAppsTileFocusRequester = allAppsTileFocus,
                            blurredBackdrop = blurredBackdrop,
                            rootWidthPx = rootW,
                            rootHeightPx = rootH,
                            onAppClick = viewModel::launchApp,
                            onAppLongPress = viewModel::openContextMenu,
                            onAppFocused = { app -> viewModel.onAppFocused(app, inDock = false) },
                            onFolderClick = { folder -> viewModel.openFolder(folder.id) },
                            onFolderLongPress = viewModel::openFolderContextMenu,
                            onFolderFocused = viewModel::onFolderFocused,
                            onAllAppsClick = {
                                returnFocusToAllAppsTile = true
                                viewModel.openAllApps(AllAppsMode.BROWSE)
                            },
                        )
                        if (rowIndex < gridRows.lastIndex) {
                            Spacer(modifier = Modifier.height(22.dp))
                        }
                    }

                    // Balanced Continue Watching row (Monet Launcher best practice)
                    if (state.showContinueWatching && state.tvMedia.watchNext.isNotEmpty()) {
                        item(key = "continue_watching_row") {
                            Spacer(modifier = Modifier.height(34.dp))
                            TvOsMediaRowSection(
                                title = "Продолжить просмотр",
                                subtitle = "Сбалансировано по сервисам",
                                items = state.tvMedia.watchNext,
                                posterStyle = state.posterStyle,
                                onCardFocused = viewModel::onMediaRowCardFocused,
                                onCardClick = viewModel::launchMediaCard,
                            )
                        }
                    }

                    // Featured App Channel Rows (Кинопоиск Популярное, LAMPA Смотрю/История, VK, RUTUBE)
                    if (featuredChannels.isNotEmpty()) {
                        itemsIndexed(
                            items = featuredChannels,
                            key = { _, ch -> "channel_${ch.channelId}" },
                        ) { _, channel ->
                            Spacer(modifier = Modifier.height(28.dp))
                            TvOsMediaRowSection(
                                title = "${channel.appLabel} · ${channel.title}",
                                subtitle = null,
                                items = channel.items,
                                posterStyle = state.posterStyle,
                                onCardFocused = viewModel::onMediaRowCardFocused,
                                onCardClick = viewModel::launchMediaCard,
                            )
                        }
                    }
                }
                }
            }

            // 3. Night Dimmer Scrim for dark-room projector viewing (manual or auto 23:00–07:00 schedule)
            if (state.effectiveNightDimPercent > 0 && !state.isScreensaverOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = state.effectiveNightDimPercent / 100f)),
                )
            }

            // 4. Boxless Floating Bento Control Center + Settings + HDMI Switcher
            ControlCenterOverlay(
                visible = state.isControlCenterOpen,
                isViddaDevice = state.isViddaDevice,
                isJmgoDevice = state.platform == dev.xdark.aethertv.platform.ProjectorPlatform.JMGO,
                platformName = state.platform.displayName,
                timeText = state.timeText,
                weather = state.weather,
                weatherCityName = state.weatherCityName,
                nowPlaying = state.nowPlaying,
                networkConnected = state.networkConnected,
                networkName = state.networkName,
                inputs = state.inputs,
                wallpaperPreset = state.wallpaperPreset,
                glassStyle = state.glassStyle,
                posterStyle = state.posterStyle,
                showContinueWatching = state.showContinueWatching,
                showChannelRows = state.showChannelRows,
                idleScreensaverMinutes = state.idleScreensaverMinutes,
                nightDimPercent = state.nightDimPercent,
                autoNightSchedule = state.autoNightSchedule,
                cecVolumeOsdEnabled = state.cecVolumeOsdEnabled,
                thermalHudEnabled = state.thermalHudEnabled,
                thermalHudPosition = state.thermalHudPosition,
                jmgoSettingsTranslateEnabled = state.jmgoSettingsTranslateEnabled,
                isAetherSystemImeActive = state.isAetherSystemImeActive,
                useInlineKeyboard = state.useInlineKeyboard,
                autoSleepMinutes = state.autoSleepMinutes,
                appUpdateState = state.appUpdateState,
                appVersionName = state.appVersionName,
                adbStatus = state.adbStatus,
                accessibilityActive = state.accessibilityActive,
                useAerialVideoScreensaver = state.useAerialVideoScreensaver,
                aerialVideoTitle = state.activeAerialVideo.title,
                photoWallpaperCaption = state.bingWallpaper?.caption ?: "Bing 4K",
                openOnPowerOn = state.openOnPowerOn,
                focusSoundsEnabled = state.focusSoundsEnabled,
                hideEmptyInputs = state.hideEmptyInputs,
                mediaItemsCount = state.totalMediaCount,
                topShelfPrioritySummary = state.topShelfPrioritySummary,
                totalAppsCount = state.allApps.size,
                sleepTimerMinutes = state.sleepTimerMinutes,
                isMuted = state.isMuted,
                showHiddenAndSystem = state.showHiddenAndSystem,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSelectInput = viewModel::selectInput,
                onLongPressInput = viewModel::openHdmiEditor,
                onToggleHideEmptyInputs = viewModel::toggleHideEmptyInputs,
                onCycleWallpaper = viewModel::cycleWallpaper,
                onOpenTopShelfPriority = viewModel::openTopShelfPriority,
                onOpenAllApps = { viewModel.openAllApps(AllAppsMode.BROWSE) },
                onOpenPhotoGallery = viewModel::openPhotoGallery,
                onOpenAerialPicker = viewModel::openAerialPicker,
                onOpenWeatherCityPicker = viewModel::openWeatherCityPicker,
                onOpenDiagnostics = viewModel::openDiagnostics,
                onCycleGlassStyle = viewModel::cycleGlassStyle,
                onCyclePosterStyle = viewModel::cyclePosterStyle,
                onToggleContinueWatching = viewModel::toggleContinueWatching,
                onToggleChannelRows = viewModel::toggleChannelRows,
                onCycleIdleScreensaver = viewModel::cycleIdleScreensaver,
                onCycleNightDim = viewModel::cycleNightDim,
                onToggleAutoNightSchedule = viewModel::toggleAutoNightSchedule,
                onToggleCecVolumeOsd = viewModel::toggleCecVolumeOsd,
                onToggleThermalHud = viewModel::toggleThermalHud,
                onCycleThermalHudPosition = viewModel::cycleThermalHudPosition,
                onToggleJmgoSettingsTranslate = viewModel::toggleJmgoSettingsTranslate,
                onToggleSystemKeyboard = viewModel::toggleSystemKeyboard,
                onToggleInlineKeyboard = viewModel::toggleInlineKeyboard,
                onCycleAutoSleepMinutes = viewModel::cycleAutoSleepMinutes,
                onOpenRemoteButtons = viewModel::openRemoteButtons,
                onOpenVoiceSettings = viewModel::openVoiceSettings,
                onOpenSetupWizard = viewModel::openSetupWizard,
                onCheckOrInstallUpdate = viewModel::checkOrInstallAppUpdate,
                onToggleAerialVideoScreensaver = viewModel::toggleAerialVideoScreensaver,
                onEnableViddaRemote = viewModel::toggleViddaRemote,
                onToggleOpenOnPowerOn = viewModel::toggleOpenOnPowerOn,
                onToggleFocusSounds = viewModel::toggleFocusSounds,
                onConnectOrRefreshAdb = viewModel::connectOrRefreshAdb,
                onExportBackup = viewModel::exportBackup,
                onImportBackup = viewModel::importBackup,
                onSleepProjector = viewModel::sleepProjector,
                onOpenScreensaver = viewModel::openScreensaver,
                onOpenQuickSearch = viewModel::openQuickSearch,
                onOpenAppSwitcher = viewModel::openAppSwitcher,
                onStepVolume = viewModel::stepVolume,
                onToggleMute = viewModel::toggleMute,
                onCycleSleepTimer = viewModel::cycleSleepTimer,
                onPlayPauseMedia = viewModel::playPauseMedia,
                onSkipNextMedia = viewModel::skipNextMedia,
                onOpenWifiSettings = viewModel::openWifiSettings,
                onOpenProjectorSettings = viewModel::openProjectorSettings,
                onToggleShowHidden = viewModel::toggleShowHiddenAndSystem,
                onDismiss = viewModel::closeControlCenter,
            )

            // 4b. All Apps & Dock Picker Drawer (shows EVERY app including hidden & system!)
            val allAppsObscured = state.contextMenuApp != null ||
                state.folderPickerApp != null ||
                state.renameAppTarget != null
            AllAppsOverlay(
                mode = state.allAppsOverlayMode,
                allApps = state.allApps,
                dockPackages = remember(state.dockApps) { state.dockApps.map { it.packageName }.toSet() },
                hiddenPackages = state.hiddenPackages,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                isObscuredByModal = allAppsObscured,
                onLaunchApp = viewModel::launchApp,
                onToggleDockPin = viewModel::toggleDockPin,
                onLongPressApp = viewModel::openContextMenu,
                onDismiss = viewModel::closeAllApps,
            )

            // 4c. Per-App Top Shelf Priority Overlay (always show Top Shelf over Video/Photo wallpaper)
            TopShelfPriorityOverlay(
                visible = state.isTopShelfPriorityOpen,
                allApps = state.allApps,
                appsWithMedia = state.appsWithMediaPackages,
                priorityPackages = state.topShelfPriorityPackages,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onTogglePackage = viewModel::toggleTopShelfPriority,
                onDismiss = viewModel::closeTopShelfPriority,
            )

            // 4d. Visual Aerial 4K & Local Video Picker
            AerialPickerOverlay(
                visible = state.isAerialPickerOpen,
                videos = state.allAerialVideos,
                activeVideoId = state.activeAerialVideo.id,
                autoRotateLabel = state.aerialAutoRotateLabel,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSelectVideo = viewModel::selectAerialVideo,
                onCycleAutoRotate = viewModel::cycleAerialAutoRotate,
                onDismiss = viewModel::closeAerialPicker,
            )

            // 4e. 7-day Bing 4K Photo Gallery + Local Projector Photos
            PhotoGalleryOverlay(
                visible = state.isPhotoGalleryOpen,
                items = state.photoGallery,
                selectedBingIndex = state.selectedBingPhotoIndex,
                selectedCustomPath = state.selectedCustomPhotoPath,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSelectPhoto = viewModel::selectPhotoGalleryItem,
                onDismiss = viewModel::closePhotoGallery,
            )

            // 4e2. Manual Weather City Picker (Auto IP / Popular cities / Open-Meteo Geocoding search)
            WeatherCityOverlay(
                visible = state.isWeatherCityPickerOpen,
                selectedCityName = state.weatherCityName,
                currentWeather = state.weather,
                searchResults = state.weatherCitySearchResults,
                isSearching = state.isSearchingWeatherCities,
                onSearchQueryChanged = viewModel::searchWeatherCities,
                onSelectCity = viewModel::selectWeatherCity,
                onDismiss = viewModel::closeWeatherCityPicker,
            )

            // 4f. HDMI Long-Press Rename / Hide Editor
            HdmiEditOverlay(
                input = state.editingHdmiInput,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onRenameInput = viewModel::renameHdmiInput,
                onHideInput = viewModel::hideHdmiInput,
                onDismiss = viewModel::closeHdmiEditor,
            )

            // 4g. Vidda C2 Ultra System Diagnostics & Quick Hardware Controls
            DiagnosticsOverlay(
                visible = state.isDiagnosticsOpen,
                isViddaDevice = state.isViddaDevice,
                platformName = state.platform.displayName,
                adbStatus = state.adbStatus,
                accessibilityActive = state.accessibilityActive,
                mediaItemsCount = state.totalMediaCount,
                hiddenInputsCount = state.hiddenInputCount,
                cecVolumeOsdEnabled = state.cecVolumeOsdEnabled,
                thermalHudEnabled = state.thermalHudEnabled,
                thermalHudPosition = state.thermalHudPosition,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onToggleCecVolumeOsd = viewModel::toggleCecVolumeOsd,
                onToggleThermalHud = viewModel::toggleThermalHud,
                onCycleThermalHudPosition = viewModel::cycleThermalHudPosition,
                onClearCaches = viewModel::clearAllCaches,
                onRestoreHiddenInputs = viewModel::restoreHiddenInputs,
                onTurnScreenOff = viewModel::turnScreenOffAudioOnly,
                onOpenDisplaySettings = viewModel::openDisplaySettings,
                onOpenSoundSettings = viewModel::openSoundSettings,
                onOpenProjectorSettings = viewModel::openProjectorSettings,
                onOpenNotificationSettings = viewModel::openNotificationListenerSettings,
                onSleepProjector = viewModel::sleepProjector,
                onRebootProjector = viewModel::rebootProjector,
                onDismiss = viewModel::closeDiagnostics,
            )

            // 5. Folder Modal, Context Menu & Rename Overlays
            FolderModalOverlay(
                folder = state.openFolderEntry?.folder,
                apps = state.openFolderEntry?.apps.orEmpty(),
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onLaunchApp = viewModel::launchApp,
                onLongPressApp = viewModel::openContextMenu,
                onRenameFolder = viewModel::openRenameFolder,
                onDeleteFolder = viewModel::deleteFolder,
                onDismiss = viewModel::closeFolder,
            )

            FolderContextMenuOverlay(
                folder = state.folderContextMenuTarget,
                canMove = state.folders.size > 1,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onStartMoveFolder = viewModel::startMoveFolder,
                onOpenRenameFolder = viewModel::openRenameFolder,
                onDeleteFolder = viewModel::deleteFolder,
                onDismiss = viewModel::closeFolderContextMenu,
            )

            RenameFolderOverlay(
                folder = state.renameFolderTarget,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSaveName = viewModel::renameFolder,
                onDismiss = viewModel::closeRenameFolder,
            )

            // 6. Apple TV Context Menu (Dock + Grid reordering, Folders, Channels, Key-Exclusion, Rename, Hide, Uninstall)
            val menuApp = state.contextMenuApp
            val dockIdx = menuApp?.let { app -> state.dockApps.indexOfFirst { it.packageName == app.packageName } } ?: -1
            val looseApps = remember(state.gridEntries) {
                state.gridEntries.filterIsInstance<GridEntry.App>().map { it.app }
            }
            val gridIdx = menuApp?.let { app -> looseApps.indexOfFirst { it.packageName == app.packageName } } ?: -1
            val isInFolder = menuApp?.let { app -> state.folders.any { app.packageName in it.packages } } == true
            val appChannels = remember(menuApp?.packageName, state.tvMedia.channels) {
                menuApp?.let { app -> state.tvMedia.channels.filter { it.packageName == app.packageName } }.orEmpty()
            }
            val selectedChannelLabel = menuApp?.let { app ->
                val chId = state.preferredAppChannels[app.packageName]
                appChannels.firstOrNull { it.channelId == chId }?.title
            }

            val canMove = dockIdx >= 0 || gridIdx >= 0

            AppContextMenu(
                app = menuApp,
                isInDock = dockIdx >= 0,
                isInFolder = isInFolder,
                canMove = canMove,
                isHidden = menuApp?.let { it.packageName in state.hiddenPackages } == true,
                isTopShelfPriority = menuApp?.let { it.packageName in state.topShelfPriorityPackages } == true,
                hasMultipleChannels = appChannels.size >= 2,
                selectedChannelLabel = selectedChannelLabel,
                isKeyInterceptionExcluded = menuApp?.let { it.packageName in state.excludedKeyPackages } == true,
                isViddaDevice = state.isViddaDevice,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onToggleDock = viewModel::toggleDockPin,
                onStartMoveMode = viewModel::startMoveMode,
                onToggleTopShelfPriority = viewModel::toggleTopShelfPriority,
                onOpenFolderPicker = viewModel::openFolderPicker,
                onRemoveFromFolder = viewModel::removeAppFromFolder,
                onCyclePreferredChannel = viewModel::cyclePreferredChannel,
                onToggleKeyExclusion = viewModel::toggleKeyExclusion,
                onOpenRename = viewModel::openRenameDialog,
                onToggleHidden = viewModel::toggleHidden,
                onOpenAppInfo = viewModel::openAppInfo,
                onUninstallApp = viewModel::uninstallApp,
                onDismiss = viewModel::closeContextMenu,
            )

            // 7. Folder Picker & Rename Overlays
            FolderPickerOverlay(
                app = state.folderPickerApp,
                folders = state.folders,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onAssignToFolder = viewModel::assignAppToFolder,
                onCreateFolderWithApp = viewModel::createFolderWithApp,
                onDismiss = viewModel::closeFolderPicker,
            )

            RenameAppOverlay(
                app = state.renameAppTarget,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSaveName = viewModel::renameApp,
                onResetName = viewModel::resetAppName,
                onDismiss = viewModel::closeRenameDialog,
            )

            // 8. Quick Search Overlay (Apps + Movies/Channels — triggered by Vidda Mic or Bento CC)
            QuickSearchOverlay(
                visible = state.isQuickSearchOpen,
                initialQuery = state.quickSearchInitialQuery,
                useInlineKeyboard = state.useInlineKeyboard,
                allApps = state.allApps,
                allMedia = state.allSearchableMedia,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onLaunchApp = viewModel::launchApp,
                onLaunchMedia = viewModel::launchMediaCard,
                onDismiss = viewModel::closeQuickSearch,
            )

            // 8b. Modern Apple tvOS Two-Pane Remote Button Configurator
            RemoteButtonsOverlay(
                visible = state.isRemoteButtonsOpen,
                homeDoubleAction = state.homeDoubleAction,
                homeLongAction = state.homeLongAction,
                micShortAction = state.micShortAction,
                micLongAction = state.micLongAction,
                menuLongAction = state.menuLongAction,
                menuOnlyInLauncher = state.menuOnlyInLauncher,
                customButtons = state.customButtons,
                isCapturingRemoteKey = state.isCapturingRemoteKey,
                capturingReplaceIndex = state.capturingReplaceIndex,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSetHomeDoubleAction = viewModel::setHomeDoubleAction,
                onSetHomeLongAction = viewModel::setHomeLongAction,
                onSetMicShortAction = viewModel::setMicShortAction,
                onSetMicLongAction = viewModel::setMicLongAction,
                onSetMenuLongAction = viewModel::setMenuLongAction,
                onToggleMenuOnlyInLauncher = viewModel::toggleMenuOnlyInLauncher,
                onStartCustomKeyCapture = viewModel::startCustomKeyCapture,
                onCancelCustomKeyCapture = viewModel::cancelCustomKeyCapture,
                onSetCustomButtonAction = viewModel::setCustomButtonAction,
                onToggleCustomButtonLauncherOnly = viewModel::toggleCustomButtonLauncherOnly,
                onRemoveCustomButton = viewModel::removeCustomButton,
                onDismiss = viewModel::closeRemoteButtons,
            )

            // 8c. Modern Apple tvOS Two-Pane Voice Search & Fork Preferences Overlay
            VoiceSettingsOverlay(
                visible = state.isVoiceSettingsOpen,
                isViddaDevice = state.isViddaDevice,
                engineMode = state.voiceEngineMode,
                defaultTarget = state.voiceDefaultTarget,
                voiceServiceStatus = state.voiceServiceStatus,
                voiceApkInstallState = state.voiceApkInstallState,
                voskModelState = state.voskModelState,
                youtubeClients = state.youtubeClients,
                preferredYoutubePackage = state.preferredYoutubePackage,
                rutubeClients = state.rutubeClients,
                preferredRutubePackage = state.preferredRutubePackage,
                cinemaClients = state.cinemaClients,
                preferredCinemaPackage = state.preferredCinemaPackage,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onSetEngineMode = viewModel::setVoiceEngineMode,
                onTestVoiceSearch = viewModel::testVoiceSearch,
                onInstallVoiceServiceApk = viewModel::installVoiceServiceApk,
                onGrantVoiceServiceAudio = viewModel::grantVoiceServiceAudioPermission,
                onDownloadVoskModel = viewModel::downloadVoskModel,
                onDeleteVoskModel = viewModel::deleteVoskModel,
                onSetPreferredYoutube = viewModel::setPreferredYoutubePackage,
                onSetPreferredRutube = viewModel::setPreferredRutubePackage,
                onSetPreferredCinema = viewModel::setPreferredCinemaPackage,
                onSetDefaultTarget = viewModel::setVoiceDefaultTarget,
                onDismiss = viewModel::closeVoiceSettings,
            )

            // 8d. Best-Practice Apple tvOS First-Launch Setup Guide
            val detectedClientsSummary = remember(state.youtubeClients, state.rutubeClients, state.cinemaClients) {
                listOfNotNull(
                    state.youtubeClients.firstOrNull()?.label,
                    state.rutubeClients.firstOrNull()?.label,
                    state.cinemaClients.firstOrNull()?.label,
                ).joinToString(" · ").ifBlank { "автоопределение" }
            }
            SetupWizardOverlay(
                visible = state.isSetupWizardOpen,
                platform = state.platform,
                adbStatus = state.adbStatus,
                accessibilityActive = state.accessibilityActive,
                isAetherSystemImeActive = state.isAetherSystemImeActive,
                voiceServiceStatus = state.voiceServiceStatus,
                voiceApkInstallState = state.voiceApkInstallState,
                voskModelState = state.voskModelState,
                detectedClientsSummary = detectedClientsSummary,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootW,
                rootHeightPx = rootH,
                onConnectAdb = viewModel::connectOrRefreshAdb,
                onEnableViddaRemote = viewModel::enableViddaRemote,
                onEnableAetherKeyboard = viewModel::enableAetherKeyboardExplicit,
                onInstallVoiceServiceApk = viewModel::installVoiceServiceApk,
                onDownloadVoskModel = viewModel::downloadVoskModel,
                onRequestMicPermission = onRequestMicPermission,
                onFinishWizard = viewModel::finishSetupWizard,
            )

            // 9. Fullscreen tvOS Top Shelf Showcase (press UP from Top Shelf; press DOWN x2 -> returns to Dock app!)
            FullscreenTopShelfOverlay(
                visible = state.isFullscreenTopShelfOpen && activeTopShelf != null,
                sectionTitle = activeTopShelf?.sectionLabel.orEmpty(),
                initialHero = activeTopShelf?.heroCard,
                items = activeTopShelf?.items.orEmpty(),
                posterStyle = state.posterStyle,
                onPlayCard = viewModel::launchMediaCard,
                onDismiss = {
                    restoreFocusToTopShelf = true
                    viewModel.closeFullscreenTopShelf()
                },
                onDismissToDock = {
                    restoreFocusToTopShelf = false
                    viewModel.closeFullscreenTopShelf()
                },
            )

            // 10. Fullscreen Aerial 4K Video / Photo Ambient Screensaver (with Weather & Now Playing)
            AmbientScreensaver(
                visible = state.isScreensaverOpen,
                useAerialVideo = state.useAerialVideoScreensaver || state.wallpaperPreset == WallpaperPreset.AERIAL_VIDEO,
                aerialVideo = state.activeAerialVideo,
                aerialAutoRotateMinutes = state.aerialAutoRotateMinutes,
                timeText = state.timeText,
                dateText = state.fullDateText,
                caption = state.activeWallpaperCaption,
                weather = state.weather,
                nowPlaying = state.nowPlaying,
                onCycleAerialVideo = { viewModel.cycleAerialVideo() },
                onPlayPause = viewModel::playPauseMedia,
                onSkipNext = viewModel::skipNextMedia,
                onDismiss = viewModel::closeScreensaver,
            )

            // 11. Floating Move Mode Banner (Apple TV Jiggle / Free Reorder cue)
            AnimatedVisibility(
                visible = state.isAnyMoving && !state.hasAnyModalOpen,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(140)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp),
            ) {
                val targetName = state.movingItemLabel?.let { " «$it»" }.orEmpty()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xE80E1624))
                        .border(1.2.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    TvOsIcon(symbol = TvOsSymbol.Move, tint = TvOsColors.AccentBlue, size = 16.dp)
                    Text(
                        text = "Перемещение$targetName · ◀ ▶ ▲ ▼ — двигать · OK — сохранить",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // 12. Floating tvOS Liquid Glass Toast Pill
            AnimatedVisibility(
                visible = state.toastMessage != null && !state.isAnyMoving,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(240)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 22.dp),
            ) {
                state.toastMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xD8121722))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopShelfZone(
    focusedApp: LauncherApp?,
    focusedInDock: Boolean,
    isDockAddFocused: Boolean,
    activeTopShelf: TopShelfPresentation?,
    posterStyle: PosterStyle,
    isTopShelfFocused: Boolean,
    showStatusPill: Boolean,
    timeText: String,
    headerDateText: String,
    appUpdateState: AppUpdateState,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    statusPillFocus: FocusRequester,
    topShelfFirstFocus: FocusRequester,
    firstDockFocus: FocusRequester,
    onHeaderFocusChanged: (Boolean) -> Unit,
    onTopShelfCardFocused: (MediaCard) -> Unit,
    onTopShelfCardClick: (MediaCard) -> Unit,
    onOpenControlCenter: () -> Unit,
    onTriggerAppUpdate: () -> Unit,
) {
    val updatePillFocus = remember { FocusRequester() }
    var updatePillFocused by remember { mutableStateOf(false) }
    var controlBtnFocused by remember { mutableStateOf(false) }
    LaunchedEffect(updatePillFocused, controlBtnFocused) {
        onHeaderFocusChanged(updatePillFocused || controlBtnFocused)
    }
    val showUpdatePill = appUpdateState is AppUpdateState.Available ||
        appUpdateState is AppUpdateState.Downloading ||
        appUpdateState is AppUpdateState.Installing
    val pillAlphaState = animateFloatAsState(
        targetValue = if (showStatusPill) 1f else 0f,
        animationSpec = tween(160),
        label = "statusPillAlpha",
    )
    val density = LocalDensity.current
    val clockNudgePxState = animateFloatAsState(
        targetValue = if (controlBtnFocused) with(density) { (-7).dp.toPx() } else 0f,
        animationSpec = TvOsTokens.focusTween(controlBtnFocused),
        label = "headerClockNudge",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(344.dp),
    ) {
        // Live tvOS Interactive Top Shelf Deck (when media content is available)
        if (activeTopShelf != null) {
            TopShelfMediaDeck(
                sectionLabel = activeTopShelf.sectionLabel,
                heroCard = activeTopShelf.heroCard,
                items = activeTopShelf.items,
                posterStyle = posterStyle,
                topShelfFocusRequester = topShelfFirstFocus,
                dockFocusRequester = firstDockFocus,
                isTopShelfFocused = isTopShelfFocused,
                onCardFocused = onTopShelfCardFocused,
                onCardClick = onTopShelfCardClick,
            )
        }

        // SHIELD Cinema floating Header: shadowed Date + Clock + circular frosted Control Center button
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 20.dp, end = 28.dp)
                .graphicsLayer { alpha = pillAlphaState.value },
        ) {
            if (showUpdatePill) {
                CompactUpdateAvailablePill(
                    updateState = appUpdateState,
                    blurredBackdrop = blurredBackdrop,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    onFocusStateChanged = { updatePillFocused = it },
                    onClick = onTriggerAppUpdate,
                    modifier = Modifier
                        .focusRequester(updatePillFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = statusPillFocus
                            up = FocusRequester.Cancel
                            down = if (activeTopShelf != null) topShelfFirstFocus else firstDockFocus
                        },
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.graphicsLayer { translationX = clockNudgePxState.value },
            ) {
                if (headerDateText.isNotBlank()) {
                    Text(
                        text = headerDateText,
                        style = TvOsTypography.HeaderDate,
                        maxLines = 1,
                    )
                }
                Text(
                    text = timeText,
                    style = TvOsTypography.HeaderClock,
                    maxLines = 1,
                )
            }

            ShieldCircularControlButton(
                onFocusStateChanged = { controlBtnFocused = it },
                onClick = onOpenControlCenter,
                modifier = Modifier
                    .focusRequester(statusPillFocus)
                    .focusProperties {
                        left = if (showUpdatePill) updatePillFocus else FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        up = FocusRequester.Cancel
                        down = if (activeTopShelf != null) topShelfFirstFocus else firstDockFocus
                    },
            )
        }
    }
}

@Composable
private fun CompactUpdateAvailablePill(
    updateState: AppUpdateState,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onFocusStateChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = TvOsTokens.focusTween(focused),
        label = "updatePillScale",
    )
    val textColor by animateColorAsState(
        targetValue = if (focused) TvOsColors.FocusedInk else Color(0xF0FFFFFF),
        animationSpec = tween(140),
        label = "updatePillText",
    )
    val dotColor = when (updateState) {
        is AppUpdateState.Available -> if (focused) Color(0xFF0A84FF) else TvOsColors.ActiveGreen
        is AppUpdateState.Downloading, is AppUpdateState.Installing -> TvOsColors.AccentBlue
        else -> TvOsColors.ActiveGreen
    }
    val label = when (updateState) {
        is AppUpdateState.Available -> if (focused) "Обновить до v${updateState.version}" else "Обновление v${updateState.version}"
        is AppUpdateState.Downloading -> "Загрузка ${updateState.percent}%"
        is AppUpdateState.Installing -> "Установка…"
        else -> ""
    }
    val pillShape = remember { RoundedCornerShape(50) }

    Box(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged {
                focused = it.isFocused
                onFocusStateChanged(it.isFocused)
                if (!it.isFocused) sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false

                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        if (focused) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(pillShape)
                    .background(TvOsTokens.FocusedPorcelainBrush)
                    .border(1.2.dp, Color.White, pillShape),
            )
        } else {
            LiquidGlassPanel(
                shape = pillShape,
                blurredBackdrop = blurredBackdrop,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                darkTintAlpha = 0.28f,
                frostAlpha = 0.16f,
                shadowElevation = 12.dp,
                borderWidth = 1.dp,
                modifier = Modifier.matchParentSize(),
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                color = textColor,
                style = TvOsTypography.CardLabel.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ShieldCircularControlButton(
    onFocusStateChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.155f else 1.0f,
        animationSpec = TvOsTokens.focusTween(focused),
        label = "shieldHeaderBtnScale",
    )
    val restingBg = remember {
        Brush.verticalGradient(
            0.0f to Color(0x79616E78),
            1.0f to Color(0x68111823),
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(40.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(1.0f, 0.5f)
            }
            .onFocusChanged {
                focused = it.isFocused
                onFocusStateChanged(it.isFocused)
                if (!it.isFocused) sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false

                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(if (focused) TvOsTokens.FocusedPorcelainBrush else restingBg)
                .then(
                    if (focused) Modifier
                    else Modifier.border(1.dp, Color(0x70FFFFFF), CircleShape),
                ),
        ) {
            TvOsIcon(
                symbol = TvOsSymbol.ControlCenter,
                tint = if (focused) TvOsColors.FocusedInk else Color.White,
                size = 18.dp,
            )
        }
    }
}

@Composable
private fun DockTrackingCaption(
    visible: Boolean,
    label: String,
    appsCount: Int,
    focusedSlotIndex: Int,
    isAddFocused: Boolean,
    rootWidthPx: Float,
) {
    val density = LocalDensity.current
    val fullSixDock = appsCount >= LauncherViewModel.MAX_DOCK_SIZE
    val stepPx = with(density) { (TvOsTokens.DockCardWidth + TvOsTokens.CardGap).toPx() }
    val rawOffsetPx = if (fullSixDock) {
        val visualSlot = if (isAddFocused) 5 else focusedSlotIndex.coerceIn(0, 5)
        (visualSlot - 2.5f) * stepPx
    } else {
        val totalSlots = (appsCount + 1).coerceAtLeast(1)
        val visualSlot = focusedSlotIndex.coerceIn(0, totalSlots - 1)
        (visualSlot - (totalSlots - 1) / 2f) * stepPx
    }
    val maxOffset = if (rootWidthPx > 0f) rootWidthPx * 0.40f else Float.MAX_VALUE
    val clampedOffsetPx = rawOffsetPx.coerceIn(-maxOffset, maxOffset)

    val animatedOffsetPxState = animateFloatAsState(
        targetValue = clampedOffsetPx,
        animationSpec = TvOsTokens.focusTween(true),
        label = "dockCaptionTrackX",
    )
    val captionAlphaState = animateFloatAsState(
        targetValue = if (visible && label.isNotBlank()) 1f else 0f,
        animationSpec = tween(150),
        label = "dockCaptionAlpha",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .padding(top = 6.dp)
            .graphicsLayer {
                alpha = captionAlphaState.value
                translationX = animatedOffsetPxState.value
            },
    ) {
        Text(
            text = label,
            style = TvOsTypography.DockCaption,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AppleTvLiquidGlassDock(
    apps: List<LauncherApp>,
    dockFocusRequesters: List<FocusRequester>,
    dockAddFocus: FocusRequester,
    movingAppPackage: String?,
    movingFocusRequester: FocusRequester,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    upTargetFocusRequester: FocusRequester,
    isAddFocused: Boolean,
    dockAlphaState: State<Float>,
    onAddFocusChanged: (Boolean) -> Unit,
    onAppClick: (LauncherApp) -> Unit,
    onAppLongPress: (LauncherApp) -> Unit,
    onAppFocused: (Int, LauncherApp) -> Unit,
    onAddClick: () -> Unit,
) {
    val dockShape = RoundedCornerShape(TvOsTokens.DockCornerRadius)
    val lastAppFocus = remember { FocusRequester() }

    val fullSixDock = apps.size >= LauncherViewModel.MAX_DOCK_SIZE
    val cardWidth = TvOsTokens.DockCardWidth
    val cardGap = TvOsTokens.CardGap
    val density = LocalDensity.current
    val shiftPxTarget = with(density) { if (fullSixDock && isAddFocused) -(cardWidth + cardGap).toPx() else 0f }

    val shiftPxState = animateFloatAsState(
        targetValue = shiftPxTarget,
        animationSpec = TvOsTokens.focusSpring(),
        label = "dockRevealAddShift",
    )
    val addAlphaState = animateFloatAsState(
        targetValue = if (!fullSixDock || isAddFocused) 1f else 0f,
        animationSpec = tween(180),
        label = "dockAddAlpha",
    )
    val firstCardAlphaState = animateFloatAsState(
        targetValue = if (fullSixDock && isAddFocused) 0f else 1f,
        animationSpec = tween(140),
        label = "dockFirstCardAlpha",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .graphicsLayer { alpha = dockAlphaState.value },
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassPanel(
            shape = dockShape,
            blurredBackdrop = blurredBackdrop,
            rootWidthPx = rootWidthPx,
            rootHeightPx = rootHeightPx,
            darkTintAlpha = 0.20f,
            frostAlpha = 0.22f,
            shadowElevation = 28.dp,
            borderWidth = 1.15.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 15.dp),
            ) {
                Row(
                    horizontalArrangement = if (fullSixDock) {
                        Arrangement.spacedBy(cardGap)
                    } else {
                        Arrangement.spacedBy(cardGap, Alignment.CenterHorizontally)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = (if (fullSixDock) {
                        Modifier
                            .wrapContentWidth(unbounded = true, align = Alignment.Start)
                            .padding(horizontal = 25.dp)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                    }).graphicsLayer { translationX = shiftPxState.value },
                ) {
                    apps.forEachIndexed { index, app ->
                        key(app.packageName) {
                            val isMoving = movingAppPackage == app.packageName
                            val isFirst = index == 0
                            val isLast = index == apps.lastIndex
                            val itemRequester = dockFocusRequesters.getOrNull(index)
                            val onCardFocused = remember(index, app, onAppFocused) { { onAppFocused(index, app) } }
                            val onCardClick = remember(app, onAppClick) { { onAppClick(app) } }
                            val onCardLongPress = remember(app, onAppLongPress) { { onAppLongPress(app) } }
                            val cardModifier = Modifier
                                .then(if (isFirst) Modifier.graphicsLayer { alpha = firstCardAlphaState.value } else Modifier)
                                .then(if (itemRequester != null) Modifier.focusRequester(itemRequester) else Modifier)
                                .then(if (isLast) Modifier.focusRequester(lastAppFocus) else Modifier)
                                .then(if (isMoving) Modifier.focusRequester(movingFocusRequester) else Modifier)
                                .focusProperties {
                                    up = upTargetFocusRequester
                                    if (isFirst) left = FocusRequester.Cancel
                                    if (isLast) right = dockAddFocus
                                }

                            TvOsAppCard(
                                app = app,
                                cardWidth = cardWidth,
                                cardHeight = TvOsTokens.DockCardHeight,
                                showLabel = false,
                                isMoving = isMoving,
                                onFocused = onCardFocused,
                                onClick = onCardClick,
                                onLongPress = onCardLongPress,
                                modifier = cardModifier,
                            )
                        }
                    }

                    // Full-size Apple TV "+" slot: visible in row when <6 apps, hidden off-edge & revealed on Right when 6 apps!
                    DockAddButton(
                        width = cardWidth,
                        height = TvOsTokens.DockCardHeight,
                        upTargetFocusRequester = upTargetFocusRequester,
                        leftTargetFocusRequester = if (apps.isNotEmpty()) lastAppFocus else FocusRequester.Cancel,
                        onFocusStateChanged = onAddFocusChanged,
                        onClick = onAddClick,
                        modifier = Modifier
                            .focusRequester(dockAddFocus)
                            .graphicsLayer { alpha = addAlphaState.value },
                    )
                }
            }
        }
    }
}

@Composable
private fun DockAddButton(
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    upTargetFocusRequester: FocusRequester,
    leftTargetFocusRequester: FocusRequester,
    onFocusStateChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.10f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "dockAddScale",
    )
    val bg by animateColorAsState(
        targetValue = if (focused) Color(0xF5F5F8FD) else Color(0x28FFFFFF),
        animationSpec = tween(140),
        label = "dockAddBg",
    )
    val fg by animateColorAsState(
        targetValue = if (focused) Color(0xFF0A0D14) else Color.White.copy(alpha = 0.90f),
        animationSpec = tween(140),
        label = "dockAddFg",
    )
    val shape = RoundedCornerShape(TvOsTokens.DockCardCornerRadius)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = width, height = height)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.24f),
                shape = shape,
            )
            .focusProperties {
                up = upTargetFocusRequester
                left = leftTargetFocusRequester
                right = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) sawDown = false
                onFocusStateChanged(it.isFocused)
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TvOsIcon(symbol = TvOsSymbol.Plus, tint = fg, size = 24.dp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Добавить",
                color = fg,
                style = TvOsTypography.CardLabel.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}

@Composable
private fun AppGridRow(
    entries: List<GridEntry>,
    movingAppPackage: String?,
    movingFolderId: String?,
    movingFocusRequester: FocusRequester,
    allAppsTileFocusRequester: FocusRequester,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onAppClick: (LauncherApp) -> Unit,
    onAppLongPress: (LauncherApp) -> Unit,
    onAppFocused: (LauncherApp) -> Unit,
    onFolderClick: (dev.xdark.aethertv.model.AppFolder) -> Unit,
    onFolderLongPress: (dev.xdark.aethertv.model.AppFolder) -> Unit,
    onFolderFocused: () -> Unit,
    onAllAppsClick: () -> Unit,
) {
    val rowRequesters = remember(entries.size) { List(entries.size) { FocusRequester() } }
    Row(
        horizontalArrangement = Arrangement.spacedBy(TvOsTokens.CardGap),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TvOsTokens.ScreenHorizontalPadding),
    ) {
        entries.forEachIndexed { index, entry ->
            key(entry.stableKey) {
                val edgeModifier = Modifier
                    .focusRequester(rowRequesters[index])
                    .focusProperties {
                        left = if (index == 0) FocusRequester.Cancel else rowRequesters[index - 1]
                        right = if (index == entries.lastIndex) FocusRequester.Cancel else rowRequesters[index + 1]
                    }

                when (entry) {
                    is GridEntry.App -> {
                        val isMoving = movingAppPackage == entry.app.packageName
                        val onGridFocused = remember(entry.app, onAppFocused) { { onAppFocused(entry.app) } }
                        val onGridClick = remember(entry.app, onAppClick) { { onAppClick(entry.app) } }
                        val onGridLongPress = remember(entry.app, onAppLongPress) { { onAppLongPress(entry.app) } }
                        TvOsAppCard(
                            app = entry.app,
                            cardWidth = TvOsTokens.DockCardWidth,
                            cardHeight = TvOsTokens.DockCardHeight,
                            showLabel = true,
                            showLabelOnlyWhenFocused = !isMoving,
                            isMoving = isMoving,
                            onFocused = onGridFocused,
                            onClick = onGridClick,
                            onLongPress = onGridLongPress,
                            modifier = edgeModifier.then(
                                if (isMoving) Modifier.focusRequester(movingFocusRequester) else Modifier
                            ),
                        )
                    }
                    is GridEntry.Folder -> {
                        val isMoving = movingFolderId == entry.folder.id
                        TvOsFolderCard(
                            folder = entry.folder,
                            apps = entry.apps,
                            width = TvOsTokens.DockCardWidth,
                            height = TvOsTokens.DockCardHeight,
                            blurredBackdrop = blurredBackdrop,
                            rootWidthPx = rootWidthPx,
                            rootHeightPx = rootHeightPx,
                            isMoving = isMoving,
                            onFocused = onFolderFocused,
                            onClick = { onFolderClick(entry.folder) },
                            onLongPress = { onFolderLongPress(entry.folder) },
                            modifier = edgeModifier.then(
                                if (isMoving) Modifier.focusRequester(movingFocusRequester) else Modifier
                            ),
                        )
                    }
                    is GridEntry.AllAppsTile -> {
                        AllAppsGridCard(
                            totalCount = entry.totalCount,
                            width = TvOsTokens.DockCardWidth,
                            height = TvOsTokens.DockCardHeight,
                            blurredBackdrop = blurredBackdrop,
                            rootWidthPx = rootWidthPx,
                            rootHeightPx = rootHeightPx,
                            onFocused = onFolderFocused,
                            onClick = onAllAppsClick,
                            modifier = edgeModifier.focusRequester(allAppsTileFocusRequester),
                        )
                    }
                }
            }
        }
        val missing = LauncherViewModel.GRID_COLUMNS - entries.size
        repeat(missing.coerceAtLeast(0)) {
            Spacer(modifier = Modifier.width(TvOsTokens.DockCardWidth))
        }
    }
}

@Composable
private fun AllAppsGridCard(
    totalCount: Int,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    blurredBackdrop: ImageBitmap?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.10f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "allAppsCardScale",
    )
    val shape = RoundedCornerShape(TvOsTokens.DockCardCornerRadius)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(width)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused() else sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = width, height = height)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                },
        ) {
            if (focused) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(shape)
                        .background(Color(0xF5F5F8FD)),
                )
            } else {
                LiquidGlassPanel(
                    shape = shape,
                    blurredBackdrop = blurredBackdrop,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    darkTintAlpha = 0.34f,
                    frostAlpha = 0.20f,
                    borderWidth = 1.dp,
                    modifier = Modifier.matchParentSize(),
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                TvOsIcon(
                    symbol = TvOsSymbol.AppsGrid,
                    tint = if (focused) Color(0xFF0A0D14) else Color.White,
                    size = 24.dp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Все ($totalCount)",
                    color = if (focused) Color(0xFF0A0D14) else TvOsColors.TextPrimary,
                    style = TvOsTypography.CardLabel.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = "Все приложения",
            color = if (focused) TvOsColors.TextPrimary else TvOsColors.TextSecondary.copy(alpha = 0.72f),
            style = TvOsTypography.CardLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
