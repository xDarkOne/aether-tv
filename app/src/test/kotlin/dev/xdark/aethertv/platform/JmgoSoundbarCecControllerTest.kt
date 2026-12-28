package dev.xdark.aethertv.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JmgoSoundbarCecControllerTest {
    @Test
    fun parseReportAudioStatusByteDecodesVolumeAndMuteBit() {
        val normal = JmgoSoundbarCecController.parseReportAudioStatusByte("04")
        assertEquals(4, normal?.volume)
        assertFalse(normal?.muted ?: true)

        val muted = JmgoSoundbarCecController.parseReportAudioStatusByte("8A")
        assertEquals(10, muted?.volume)
        assertTrue(muted?.muted ?: false)

        val clamped = JmgoSoundbarCecController.parseReportAudioStatusByte("7F")
        assertEquals(100, clamped?.volume)
        assertFalse(clamped?.muted ?: true)

        assertNull(JmgoSoundbarCecController.parseReportAudioStatusByte("ZZ"))
    }

    @Test
    fun parseHdmiDumpSnapshotExtractsLatestVolumeArcAndPowerStatus() {
        val dump = """
            mArcEstablished: true
            mSystemAudioActivated: true
            [R] time=2026-12-27 02:48:04 message=<Report Audio Status> 50:7A:03
            [R] time=2026-12-27 02:48:05 message=<Report Audio Status> 50:7A:04
            [R] time=2026-12-27 02:48:37 message=<Report Power Status> 50:90:01
        """.trimIndent()

        val snap = JmgoSoundbarCecController.parseHdmiDumpSnapshot(dump)
        assertTrue(snap.arcActive)
        assertEquals(4, snap.audioStatus?.volume)
        assertFalse(snap.audioStatus?.muted ?: true)
        assertEquals(true, snap.soundbarInStandby)
    }

    @Test
    fun parseHdmiDumpSnapshotDetectsAwakePowerStatus() {
        val dump = "[R] time=2026-12-27 02:51:37 message=<Report Power Status> 50:90:00"
        val snap = JmgoSoundbarCecController.parseHdmiDumpSnapshot(dump)
        assertEquals(false, snap.soundbarInStandby)
    }

    @Test
    fun shellCommandsTargetAudioSystemLa5() {
        val standby = JmgoSoundbarCecController.buildStandbyShellCommand(32, 37)
        assertTrue(standby.contains("service call hdmi_control 32 i32 5 i32 0"))
        assertTrue(standby.contains("service call hdmi_control 37 i32 0 i32 5"))

        val wake = JmgoSoundbarCecController.buildWakeShellCommand(33)
        assertTrue(wake.contains("service call hdmi_control 33 i32 5 i32 1"))
        assertTrue(wake.contains("cmd hdmi_control setsam on"))
    }

    @Test
    fun parseHdmiLogEventDetectsAudioStatusAndVolumeKeys() {
        val status = JmgoSoundbarCecController.parseHdmiLogEvent("[R]:<Report Audio Status> 50:7A:04")
        assertEquals(JmgoSoundbarCecController.HdmiLogEvent.AudioStatus(4, false), status)

        val muted = JmgoSoundbarCecController.parseHdmiLogEvent("[R]:<Report Audio Status> 50:7A:84")
        assertEquals(JmgoSoundbarCecController.HdmiLogEvent.AudioStatus(4, true), muted)

        val up = JmgoSoundbarCecController.parseHdmiLogEvent("[S]:<User Control Pressed> 05:44 <Keycode type = Volume up>")
        assertEquals(JmgoSoundbarCecController.HdmiLogEvent.VolumeKeySent(+1, false), up)

        val down = JmgoSoundbarCecController.parseHdmiLogEvent("[S]:<User Control Pressed> 05:44 <Keycode type = Volume down>")
        assertEquals(JmgoSoundbarCecController.HdmiLogEvent.VolumeKeySent(-1, false), down)

        val mute = JmgoSoundbarCecController.parseHdmiLogEvent("[S]:<User Control Pressed> 05:44 <Keycode type = Mute>")
        assertEquals(JmgoSoundbarCecController.HdmiLogEvent.VolumeKeySent(0, true), mute)

        assertNull(JmgoSoundbarCecController.parseHdmiLogEvent("[S]:<Give Device Power Status> 05:8F"))
    }

    @Test
    fun voiceAssistantGuardBuildsReversibleAppOpsCommands() {
        val suppressCmd = JmgoVoiceAssistantGuard.buildAppOpsCommand(suppress = true)
        assertTrue(suppressCmd.contains("pm suspend --user 0 com.jmgo.ai.voice"))
        assertTrue(suppressCmd.contains("cmd appops set com.jmgo.ai.voice SYSTEM_ALERT_WINDOW ignore"))
        assertTrue(suppressCmd.contains("cmd appops set com.jmgo.ai.voice RECORD_AUDIO ignore"))
        assertTrue(suppressCmd.contains("cmd appops set com.jmgo.ai.voice TAKE_AUDIO_FOCUS ignore"))

        val restoreCmd = JmgoVoiceAssistantGuard.buildAppOpsCommand(suppress = false)
        assertTrue(restoreCmd.contains("pm unsuspend --user 0 com.jmgo.ai.voice"))
        assertTrue(restoreCmd.contains("cmd appops set com.jmgo.ai.voice SYSTEM_ALERT_WINDOW default"))
        assertTrue(restoreCmd.contains("cmd appops set com.jmgo.ai.voice RECORD_AUDIO default"))
        assertTrue(restoreCmd.contains("cmd appops set com.jmgo.ai.voice TAKE_AUDIO_FOCUS default"))
    }
}
