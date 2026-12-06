package dev.xdark.aethertv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterVersionTest {

    @Test
    fun comparesCoreSemanticVersions() {
        assertTrue(AppUpdater.isNewerVersion("1.2.0", "1.1.1"))
        assertTrue(AppUpdater.isNewerVersion("v1.10.0", "1.2.9"))
        assertFalse(AppUpdater.isNewerVersion("1.1.1", "1.1.1"))
        assertFalse(AppUpdater.isNewerVersion("1.1.0", "1.1.1"))
    }

    @Test
    fun stableReleaseIsNewerThanPreRelease() {
        assertTrue(AppUpdater.isNewerVersion("1.2.0", "1.2.0-rc.1"))
        assertTrue(AppUpdater.isNewerVersion("1.2.0", "1.2.0-beta.1"))
        assertFalse(AppUpdater.isNewerVersion("1.2.0-rc.1", "1.2.0"))
        assertFalse(AppUpdater.isNewerVersion("1.2.0-beta.1", "1.2.0"))
    }

    @Test
    fun comparesPreReleaseLexicographicallyWhenCoreEqual() {
        assertTrue(AppUpdater.isNewerVersion("1.2.0-rc.2", "1.2.0-rc.1"))
        assertFalse(AppUpdater.isNewerVersion("1.2.0-beta.1", "1.2.0-rc.1"))
    }
}
