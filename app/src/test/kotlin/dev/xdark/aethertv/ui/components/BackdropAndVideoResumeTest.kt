package dev.xdark.aethertv.ui.components

import dev.xdark.aethertv.data.CinemaScene
import dev.xdark.aethertv.model.WallpaperPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropAndVideoResumeTest {

    private val sampleAerialUri = "https://example.com/aerial.mov"
    private val sampleCinemaVideo = CinemaScene(
        id = "scene-1",
        title = "Interstellar",
        isVideo = true,
        localFilePath = "/cache/scene.mp4",
    )

    @Test
    fun aerialHomeToScreensaverAndBack_keepsSamePresetUriAndActivePlayback() {
        val onHome = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.AERIAL_VIDEO,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = false,
            useAerialVideoScreensaver = true,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = false,
            isControlCenterOpen = false,
            hasActiveTopShelf = false,
        )
        val inScreensaver = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.AERIAL_VIDEO,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = true,
            useAerialVideoScreensaver = true,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = true,
            isControlCenterOpen = false,
            hasActiveTopShelf = false,
        )

        assertEquals(WallpaperPreset.AERIAL_VIDEO, onHome.preset)
        assertEquals(WallpaperPreset.AERIAL_VIDEO, inScreensaver.preset)
        assertEquals(sampleAerialUri, onHome.aerialVideoUri)
        assertEquals(sampleAerialUri, inScreensaver.aerialVideoUri)
        assertFalse(onHome.pauseVideo)
        assertFalse(inScreensaver.pauseVideo)
        assertFalse(inScreensaver.dimForOverlay)
        assertFalse(inScreensaver.isScrolledIntoGrid)
    }

    @Test
    fun cinemaScenesHome_withoutAerialScreensaver_preservesSameCinemaSceneAcrossScreensaver() {
        val onHome = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.CINEMA_SCENES,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = sampleCinemaVideo,
            isScreensaverOpen = false,
            useAerialVideoScreensaver = false,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = false,
            isControlCenterOpen = false,
            hasActiveTopShelf = false,
        )
        val inScreensaver = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.CINEMA_SCENES,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = sampleCinemaVideo,
            isScreensaverOpen = true,
            useAerialVideoScreensaver = false,
            isScrolledIntoGrid = true,
            hasAnyModalOpen = true,
            isControlCenterOpen = false,
            hasActiveTopShelf = false,
        )

        assertEquals(WallpaperPreset.CINEMA_SCENES, onHome.preset)
        assertEquals(WallpaperPreset.CINEMA_SCENES, inScreensaver.preset)
        assertEquals(sampleCinemaVideo, inScreensaver.cinemaScene)
        assertFalse(inScreensaver.pauseVideo)
        assertFalse(inScreensaver.isScrolledIntoGrid)
        assertTrue(inScreensaver.enableDrift)
    }

    @Test
    fun dynamicHome_switchesToAerialOrBingDuringScreensaver_andRestoresOnExit() {
        val withVideoScreensaver = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.DYNAMIC_TVOS,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = true,
            useAerialVideoScreensaver = true,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = true,
            isControlCenterOpen = false,
            hasActiveTopShelf = true,
        )
        val withPhotoScreensaver = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.DYNAMIC_TVOS,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = true,
            useAerialVideoScreensaver = false,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = true,
            isControlCenterOpen = false,
            hasActiveTopShelf = true,
        )

        assertEquals(WallpaperPreset.AERIAL_VIDEO, withVideoScreensaver.preset)
        assertFalse(withVideoScreensaver.pauseVideo)
        assertEquals(WallpaperPreset.AERIAL_BING, withPhotoScreensaver.preset)
        assertTrue(withPhotoScreensaver.enableDrift)
        assertTrue(withPhotoScreensaver.suppressBrandHero)
    }

    @Test
    fun nonScreensaverModalAndTopShelf_pauseHomeVideoAndApplyDimCorrectly() {
        val withTopShelf = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.AERIAL_VIDEO,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = false,
            useAerialVideoScreensaver = true,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = false,
            isControlCenterOpen = false,
            hasActiveTopShelf = true,
        )
        val withControlCenter = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.AERIAL_VIDEO,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = false,
            useAerialVideoScreensaver = true,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = true,
            isControlCenterOpen = true,
            hasActiveTopShelf = false,
        )
        val withSearchModal = resolveEffectiveBackdrop(
            wallpaperPreset = WallpaperPreset.AERIAL_VIDEO,
            activeAerialVideoUri = sampleAerialUri,
            activeCinemaScene = null,
            isScreensaverOpen = false,
            useAerialVideoScreensaver = true,
            isScrolledIntoGrid = false,
            hasAnyModalOpen = true,
            isControlCenterOpen = false,
            hasActiveTopShelf = false,
        )

        assertTrue(withTopShelf.pauseVideo)
        assertFalse(withTopShelf.dimForOverlay)
        assertTrue(withControlCenter.pauseVideo)
        assertFalse(withControlCenter.dimForOverlay)
        assertTrue(withSearchModal.pauseVideo)
        assertTrue(withSearchModal.dimForOverlay)
    }

    @Test
    fun hasVisibleVideoPixels_rejectsEmptyTransparentAndPitchBlackFrames() {
        assertFalse(hasVisibleVideoPixels(0, 540) { _, _ -> 0xFFFFFFFF.toInt() })
        assertFalse(hasVisibleVideoPixels(960, 0) { _, _ -> 0xFFFFFFFF.toInt() })
        assertFalse(hasVisibleVideoPixels(960, 540) { _, _ -> 0x00FFFFFF })
        assertFalse(hasVisibleVideoPixels(960, 540) { _, _ -> 0xFF000000.toInt() })
        assertFalse(hasVisibleVideoPixels(960, 540) { _, _ -> 0xFF0A0A0A.toInt() })
    }

    @Test
    fun hasVisibleVideoPixels_acceptsFrameWithVisiblePixels() {
        assertTrue(
            hasVisibleVideoPixels(960, 540) { x, y ->
                if (x == 480 && y == 270) 0xFF183A5C.toInt() else 0xFF000000.toInt()
            },
        )
    }
}
