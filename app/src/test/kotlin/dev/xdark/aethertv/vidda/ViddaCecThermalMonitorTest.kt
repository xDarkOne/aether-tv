package dev.xdark.aethertv.vidda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViddaCecThermalMonitorTest {
    @Test
    fun singleNormalVolumePressDoesNotTriggerQuietVerify() {
        assertFalse(
            ViddaCecThermalMonitor.shouldScheduleQuietArcVerify(
                wasKeyHeld = false,
                msSinceLastPress = 1_500L,
                currentVolume = 7,
                msSinceLastRealSync = 30_000L,
            ),
        )
    }

    @Test
    fun overlappingOrRapidPressesTriggerQuietVerify() {
        assertTrue(
            ViddaCecThermalMonitor.shouldScheduleQuietArcVerify(
                wasKeyHeld = true,
                msSinceLastPress = 400L,
                currentVolume = 7,
                msSinceLastRealSync = 5_000L,
            ),
        )
        assertTrue(
            ViddaCecThermalMonitor.shouldScheduleQuietArcVerify(
                wasKeyHeld = false,
                msSinceLastPress = 154L,
                currentVolume = 7,
                msSinceLastRealSync = 5_000L,
            ),
        )
    }

    @Test
    fun boundaryOrStaleSyncTriggersQuietVerify() {
        assertTrue(
            ViddaCecThermalMonitor.shouldScheduleQuietArcVerify(
                wasKeyHeld = false,
                msSinceLastPress = 2_000L,
                currentVolume = 1,
                msSinceLastRealSync = 5_000L,
            ),
        )
        assertTrue(
            ViddaCecThermalMonitor.shouldScheduleQuietArcVerify(
                wasKeyHeld = false,
                msSinceLastPress = 2_000L,
                currentVolume = 10,
                msSinceLastRealSync = ViddaCecThermalMonitor.PERIODIC_VERIFY_STALE_MS,
            ),
        )
    }

    @Test
    fun computeSafeCecSendDelayWaitsForActivePingAndGuardWindow() {
        val now = 100_000L
        assertTrue(
            ViddaCecThermalMonitor.computeSafeCecSendDelayMs(
                nowMs = now,
                pingInProgress = true,
                lastPingEndMs = now - 2_000L,
                lastArcActivityMs = now - 10_000L,
            ) > 0L,
        )
        assertEquals(
            250L,
            ViddaCecThermalMonitor.computeSafeCecSendDelayMs(
                nowMs = now,
                pingInProgress = false,
                lastPingEndMs = now - 150L,
                lastArcActivityMs = now - 10_000L,
            ),
        )
        assertEquals(
            0L,
            ViddaCecThermalMonitor.computeSafeCecSendDelayMs(
                nowMs = now,
                pingInProgress = false,
                lastPingEndMs = now - 2_000L,
                lastArcActivityMs = now - 10_000L,
            ),
        )
        assertTrue(
            ViddaCecThermalMonitor.computeSafeCecSendDelayMs(
                nowMs = now,
                pingInProgress = false,
                lastPingEndMs = now - 9_000L,
                lastArcActivityMs = now - 10_000L,
            ) > 0L,
        )
    }

    @Test
    fun computeSafeCecSendDelayRespectsRecentVolumeActivity() {
        val now = 50_000L
        assertEquals(
            1_800L,
            ViddaCecThermalMonitor.computeSafeCecSendDelayMs(
                nowMs = now,
                pingInProgress = false,
                lastPingEndMs = now - 2_000L,
                lastArcActivityMs = now - 1_200L,
            ),
        )
    }
}
