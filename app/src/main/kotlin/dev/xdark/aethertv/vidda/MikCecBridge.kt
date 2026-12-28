package dev.xdark.aethertv.vidda

import androidx.annotation.Keep

/**
 * Direct Hisense/MediaTek /dev/mik!cec bridge (zero-dependency 2.6 KB arm64-v8a JNI library).
 * Allows polling ARC audio systems (LA 0x5, e.g. Samsung HW-T650) with OP 0x71 <GiveAudioStatus>
 * so the soundbar replies with OP 0x7A <ReportAudioStatus> containing its exact real volume & mute.
 */
@Keep
object MikCecBridge {
    private const val LA_AUDIO_SYSTEM = 0x05
    private const val OP_STANDBY = 0x36
    private const val OP_GIVE_AUDIO_STATUS = 0x71

    private val loaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("aethermikcec")
            true
        }.getOrDefault(false)
    }

    @JvmStatic
    private external fun nativeSendMsg(dst: Int, opcode: Int): Int

    /**
     * Sends CEC <GiveAudioStatus> (0x71) from TV (LA 0) to Audio System (LA 5).
     * Returns true if the ioctl succeeded (status >= 0).
     */
    fun requestAudioStatus(): Boolean {
        if (!loaded) return false
        return runCatching {
            nativeSendMsg(LA_AUDIO_SYSTEM, OP_GIVE_AUDIO_STATUS) >= 0
        }.getOrDefault(false)
    }

    /** Sends CEC <Standby> (0x36) from TV (LA 0) to Audio System (LA 5). */
    fun sendStandbyToAudioSystem(): Boolean {
        if (!loaded) return false
        return runCatching {
            nativeSendMsg(LA_AUDIO_SYSTEM, OP_STANDBY) >= 0
        }.getOrDefault(false)
    }
}
