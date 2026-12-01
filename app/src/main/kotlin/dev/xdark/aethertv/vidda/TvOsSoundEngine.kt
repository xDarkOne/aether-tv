package dev.xdark.aethertv.vidda

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Low-latency Apple TV tactile navigation sound engine backed by SoundPool + synthesized WAVs.
 * Stays warm in Android's audio mixer so even HDMI ARC Soundbars play crisp, immediate subtle
 * tvOS focus pops without truncation.
 */
class TvOsSoundEngine(context: Context) {
    private val soundPool: SoundPool
    private var focusSoundId: Int = 0
    private var selectSoundId: Int = 0
    private var focusLoaded = false
    private var selectLoaded = false

    @Volatile
    var enabled: Boolean = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()

        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                if (sampleId == focusSoundId) focusLoaded = true
                if (sampleId == selectSoundId) selectLoaded = true
            }
        }

        runCatching {
            val focusFile = File(context.cacheDir, "tvos_focus_v2.wav")
            if (!focusFile.isFile) {
                focusFile.writeBytes(buildWav(synthesizeTvOsPop(bodyHz = 340.0, clickHz = 1380.0, gain = 0.62)))
            }
            val selectFile = File(context.cacheDir, "tvos_select_v2.wav")
            if (!selectFile.isFile) {
                selectFile.writeBytes(buildWav(synthesizeTvOsPop(bodyHz = 480.0, clickHz = 1760.0, gain = 0.72)))
            }
            focusSoundId = soundPool.load(focusFile.absolutePath, 1)
            selectSoundId = soundPool.load(selectFile.absolutePath, 1)
        }
    }

    fun playFocusTick() {
        if (!enabled || !focusLoaded || focusSoundId == 0) return
        soundPool.play(focusSoundId, 0.75f, 0.75f, 1, 0, 1.0f)
    }

    fun playSelectTick() {
        if (!enabled || !selectLoaded || selectSoundId == 0) return
        soundPool.play(selectSoundId, 0.85f, 0.85f, 1, 0, 1.0f)
    }

    fun release() {
        runCatching { soundPool.release() }
    }

    /**
     * Synthesizes a subtle Apple TV tactile glass/wood pop (~45ms active + 90ms silence tail
     * so HDMI Soundbars never chop off the tail).
     */
    private fun synthesizeTvOsPop(bodyHz: Double, clickHz: Double, gain: Double): ShortArray {
        val sampleRate = 24_000
        val activeSamples = (sampleRate * 48) / 1000
        val tailSamples = (sampleRate * 90) / 1000
        val total = activeSamples + tailSamples
        return ShortArray(total) { i ->
            if (i >= activeSamples) {
                0
            } else {
                val t = i.toDouble() / sampleRate
                // Quick 2ms attack to prevent harsh DC pop, smooth exponential decay
                val attack = (i.toDouble() / 48.0).coerceAtMost(1.0)
                val bodyFreq = bodyHz * (1.0 - 0.35 * (i.toDouble() / activeSamples))
                val body = sin(2.0 * PI * bodyFreq * t) * exp(-t * 95.0) * 0.75
                val glass = sin(2.0 * PI * clickHz * t) * exp(-t * 260.0) * 0.25
                val sample = (body + glass) * attack * gain
                (sample * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }

    private fun buildWav(pcm: ShortArray, sampleRate: Int = 24_000): ByteArray {
        val dataBytes = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()

        val out = ByteArrayOutputStream(44 + dataBytes)
        out.write(header)
        val body = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        pcm.forEach { body.putShort(it) }
        out.write(body.array())
        return out.toByteArray()
    }
}
