package dev.xdark.aethertv.voice

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Offline Russian speech recognizer powered by Vosk + Hisense [RemoteMic].
 *
 * Emits standard Android [RecognitionListener] callbacks on the main thread so
 * [VoiceOverlayActivity] can use identical UI & state handling for both online and offline engines.
 *
 * Memory safety: caches the loaded ~140 MB Vosk [Model] across back-to-back voice requests
 * and automatically unloads it after 3 minutes of inactivity so the 4 GB projector stays lean.
 */
class OfflineSpeechEngine(
    private val context: Context,
    private val listener: RecognitionListener,
) {
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    private val delivered = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    @Volatile
    private var workerThread: Thread? = null
    @Volatile
    private var currentMic: RemoteMic? = null

    fun startListening() {
        if (!running.compareAndSet(false, true)) return
        cancelled.set(false)
        delivered.set(false)
        stopRequested.set(false)

        val thread = Thread({ runSession() }, "AetherVoskWorker")
        workerThread = thread
        thread.start()
    }

    fun stopListening() {
        stopRequested.set(true)
    }

    fun cancel() {
        cancelled.set(true)
        stopRequested.set(true)
        // Non-blocking abort so Main thread never blocks on LocalSocket I/O or races AudioRecord.release()
        runCatching { currentMic?.abort() }
        workerThread?.interrupt()
    }

    private fun runSession() {
        val model = acquireModel(context.applicationContext)
        if (model == null) {
            postError(SpeechRecognizer.ERROR_CLIENT)
            running.set(false)
            return
        }
        if (cancelled.get()) {
            releaseModelRef()
            running.set(false)
            return
        }

        var mic: RemoteMic? = null
        var recognizer: Recognizer? = null
        try {
            mic = RemoteMic.open(context.applicationContext)
            currentMic = mic
            recognizer = Recognizer(model, RemoteMic.SAMPLE_RATE.toFloat()).apply {
                setMaxAlternatives(5)
            }

            main.post { if (!cancelled.get()) listener.onReadyForSpeech(Bundle.EMPTY) }

            val buf = ByteArray(RemoteMic.CHUNK_BYTES)
            val startAt = SystemClock.elapsedRealtime()
            var speechStarted = false
            var lastSpeechAt = startAt
            var lastPartial = ""
            var lastRmsAt = 0L

            while (!cancelled.get() && !stopRequested.get()) {
                val n = mic.read(buf)
                if (n < 0) break
                if (n == 0) {
                    val now = SystemClock.elapsedRealtime()
                    if (!speechStarted && now - startAt > NO_SPEECH_TIMEOUT_MS) {
                        postError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        return
                    }
                    if (speechStarted && now - lastSpeechAt > END_SILENCE_MS) break
                    continue
                }

                val now = SystemClock.elapsedRealtime()
                val rms = computeRmsDb(buf, n)
                if (now - lastRmsAt >= 60L) {
                    lastRmsAt = now
                    main.post { if (!cancelled.get()) listener.onRmsChanged(rms) }
                }

                val isFinalChunk = recognizer.acceptWaveForm(buf, n)
                val partialText = extractPartial(recognizer.partialResult)
                if (partialText.isNotEmpty() || rms > SPEECH_RMS_THRESHOLD) {
                    if (!speechStarted) {
                        speechStarted = true
                        main.post { if (!cancelled.get()) listener.onBeginningOfSpeech() }
                    }
                    lastSpeechAt = now
                }

                if (partialText.isNotEmpty() && partialText != lastPartial) {
                    lastPartial = partialText
                    val b = Bundle().apply {
                        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(partialText))
                    }
                    main.post { if (!cancelled.get()) listener.onPartialResults(b) }
                }

                if (isFinalChunk && speechStarted) {
                    // Phrase completed cleanly
                    val finalList = extractAlternatives(recognizer.result)
                    if (finalList.isNotEmpty()) {
                        deliverResults(finalList)
                        return
                    }
                }

                if (!speechStarted && now - startAt > NO_SPEECH_TIMEOUT_MS) {
                    postError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    return
                }
                if (speechStarted && now - lastSpeechAt > END_SILENCE_MS) {
                    break
                }
                if (now - startAt > MAX_UTTERANCE_MS) {
                    break
                }
            }

            if (cancelled.get()) return
            main.post { if (!cancelled.get() && !delivered.get()) listener.onEndOfSpeech() }

            val results = extractAlternatives(recognizer.finalResult)
            if (results.isEmpty() && lastPartial.isNotBlank()) {
                deliverResults(arrayListOf(lastPartial))
            } else if (results.isNotEmpty()) {
                deliverResults(results)
            } else {
                postError(SpeechRecognizer.ERROR_NO_MATCH)
            }
        } catch (_: Throwable) {
            if (!cancelled.get()) {
                postError(SpeechRecognizer.ERROR_AUDIO)
            }
        } finally {
            currentMic = null
            runCatching { mic?.close() }
            runCatching { recognizer?.close() }
            releaseModelRef()
            running.set(false)
            scheduleModelUnload()
        }
    }

    private fun deliverResults(list: ArrayList<String>) {
        val bundle = Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, list)
        }
        main.post {
            if (!cancelled.get() && delivered.compareAndSet(false, true)) {
                listener.onResults(bundle)
            }
        }
    }

    private fun postError(code: Int) {
        main.post {
            if (!cancelled.get() && delivered.compareAndSet(false, true)) {
                listener.onError(code)
            }
        }
    }

    private fun extractPartial(json: String?): String {
        if (json.isNullOrBlank()) return ""
        return runCatching { JSONObject(json).optString("partial", "").trim() }.getOrDefault("")
    }

    private fun extractAlternatives(json: String?): ArrayList<String> {
        val out = ArrayList<String>()
        if (json.isNullOrBlank()) return out
        runCatching {
            val obj = JSONObject(json)
            val alts = obj.optJSONArray("alternatives")
            if (alts != null) {
                for (i in 0 until alts.length()) {
                    val t = alts.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
                    if (t.isNotBlank() && t !in out) out.add(t)
                }
            }
            val plain = obj.optString("text", "").trim()
            if (plain.isNotBlank() && plain !in out) out.add(plain)
        }
        return out
    }

    private fun computeRmsDb(buf: ByteArray, len: Int): Float {
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < len) {
            val lo = buf[i].toInt() and 0xff
            val hi = buf[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toDouble()
            sumSq += sample * sample
            samples++
            i += 2
        }
        if (samples == 0) return -2f
        val rms = sqrt(sumSq / samples) / 32768.0
        val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat() else -60f
        // Map [-55..0] dB into Android SpeechRecognizer's [-2..10] scale
        return ((db + 50f) / 4.5f).coerceIn(-2f, 10f)
    }

    companion object {
        private const val NO_SPEECH_TIMEOUT_MS = 5_500L
        private const val END_SILENCE_MS = 1_350L
        private const val MAX_UTTERANCE_MS = 11_000L
        private const val SPEECH_RMS_THRESHOLD = 1.8f
        private const val MODEL_IDLE_UNLOAD_MS = 3L * 60L * 1000L

        private val modelLock = Any()
        private val unloadHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var cachedModel: Model? = null
        private var activeUsers: Int = 0
        private var pendingUnload: Boolean = false

        private val unloadRunnable = Runnable {
            Thread({ unloadCachedModel() }, "AetherVoskUnload").start()
        }

        private fun acquireModel(context: Context): Model? {
            unloadHandler.removeCallbacks(unloadRunnable)
            synchronized(modelLock) {
                pendingUnload = false
                cachedModel?.let {
                    activeUsers++
                    return it
                }
                if (!VoskModelStore.isInstalled(context)) return null
                return runCatching {
                    LibVosk.setLogLevel(LogLevel.WARNINGS)
                    Model(VoskModelStore.modelDir(context).absolutePath).also {
                        cachedModel = it
                        activeUsers++
                    }
                }.getOrNull()
            }
        }

        private fun releaseModelRef() {
            synchronized(modelLock) {
                if (activeUsers > 0) activeUsers--
                if (activeUsers == 0 && pendingUnload) {
                    pendingUnload = false
                    runCatching { cachedModel?.close() }
                    cachedModel = null
                }
            }
        }

        private fun scheduleModelUnload() {
            unloadHandler.removeCallbacks(unloadRunnable)
            unloadHandler.postDelayed(unloadRunnable, MODEL_IDLE_UNLOAD_MS)
        }

        fun unloadCachedModel() {
            unloadHandler.removeCallbacks(unloadRunnable)
            synchronized(modelLock) {
                if (activeUsers > 0) {
                    pendingUnload = true
                    return
                }
                pendingUnload = false
                runCatching { cachedModel?.close() }
                cachedModel = null
            }
        }
    }
}
