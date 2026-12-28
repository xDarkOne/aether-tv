package dev.xdark.aethertv.data

import dev.xdark.aethertv.model.WallpaperPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaSceneRepositoryTest {
    @Test
    fun letterboxDetectionReturnsFullHeightFor16x9AndTinyNoise() {
        assertEquals(1.0f, CinemaSceneRepository.computeLetterboxPictureHeight(intArrayOf(), 0), 0.0001f)
        assertEquals(1.0f, CinemaSceneRepository.computeLetterboxPictureHeight(intArrayOf(0, 4, 8, 5, 11), 5), 0.0001f)
    }

    @Test
    fun letterboxDetectionComputesMedianFractionForCinemascopeBars() {
        // 2.39:1 inside 16:9 has ~125 permille black bar top & bottom (~25% total)
        val samples = intArrayOf(0, 124, 126, 128, 125)
        val fraction = CinemaSceneRepository.computeLetterboxPictureHeight(samples, 5)
        assertTrue("Expected ~0.738f for 2.39:1 scope, got $fraction", fraction in 0.72f..0.76f)
    }

    @Test
    fun letterboxDetectionClampsExtremeValuesSafely() {
        val samples = intArrayOf(300, 310, 320)
        val fraction = CinemaSceneRepository.computeLetterboxPictureHeight(samples, 3)
        assertEquals(0.62f, fraction, 0.0001f)
    }

    @Test
    fun wallpaperPresetCyclesThroughCinemaScenes() {
        assertEquals(WallpaperPreset.CINEMA_SCENES, WallpaperPreset.byId("cinema_scenes"))
        assertEquals(WallpaperPreset.CINEMA_SCENES, WallpaperPreset.AERIAL_VIDEO.next())
        assertEquals(WallpaperPreset.AERIAL_BING, WallpaperPreset.CINEMA_SCENES.next())
        assertEquals(WallpaperPreset.DYNAMIC_TVOS, WallpaperPreset.AERIAL_BING.next())
        assertEquals(WallpaperPreset.AERIAL_VIDEO, WallpaperPreset.DYNAMIC_TVOS.next())
    }
}