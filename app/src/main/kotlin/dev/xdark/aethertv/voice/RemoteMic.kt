package dev.xdark.aethertv.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import dev.xdark.aethertv.platform.DevicePlatform
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 16 kHz / 16-bit mono PCM microphone reader for Hisense Vidda C2 Ultra Bluetooth remote.
 *
 * Primary path: reads raw PCM directly from Hisense's HsPcmShare abstract local socket
 * (`GETSYSTEMPCMDATALOCAL`) — the exact protocol used by Hisense VIDAA voice assistants,
 * which bypasses Android's muted AudioRecord on Vidda firmware.
 *
 * Fallback path: standard Android [AudioRecord] (for USB microphones or non-Hisense Android TV).
 */
class RemoteMic private constructor(
    private val localSocket: LocalSocket?,
    private val socketIn: InputStream?,
    private val socketOut: OutputStream?,
    private val clientId: String?,
    private val audioRecord: AudioRecord?,
) : Closeable {

    val isHisenseSocket: Boolean get() = localSocket != null
    private val aborted = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    /**
     * Reads up to [buf.size] bytes of 16 kHz mono 16-bit PCM.
     * Returns number of bytes read (>= 0), or -1 on EOF / closed.
     */
    fun read(buf: ByteArray): Int {
        if (aborted.get() || closed.get()) return -1
        return if (localSocket != null && socketIn != null && socketOut != null && clientId != null) {
            readFromHisenseSocket(buf)
        } else {
            readFromAudioRecord(buf)
        }
    }

    /**
     * Safe to call from Main thread: unblocks any in-progress [read] without blocking on socket write
     * or racing [AudioRecord.release] against concurrent reads.
     */
    fun abort() {
        if (!aborted.compareAndSet(false, true)) return
        localSocket?.let { sock -> runCatching { sock.shutdownInput() } }
        audioRecord?.let { rec -> runCatching { rec.stop() } }
    }

    private fun readFromHisenseSocket(buf: ByteArray): Int {
        val want = buf.size.coerceAtMost(CHUNK_BYTES)
        val req = "get_pcmdata_v_0#$want#$clientId".toByteArray(StandardCharsets.US_ASCII)
        try {
            socketOut!!.write(req)
            socketOut.flush()
            val n = socketIn!!.read(buf, 0, want)
            if (n <= 0) return -1
            // HsPcmShare replies with a single 0x00 byte when no new 40ms frame is buffered yet
            if (n == 1 && buf[0] == 0.toByte()) {
                SystemClock.sleep(25L)
                return 0
            }
            return n
        } catch (_: IOException) {
            return -1
        }
    }

    private fun readFromAudioRecord(buf: ByteArray): Int {
        val rec = audioRecord ?: return -1
        val n = rec.read(buf, 0, buf.size)
        return if (n < 0) -1 else n
    }

    override fun close() {
        aborted.set(true)
        if (!closed.compareAndSet(false, true)) return
        localSocket?.let { sock ->
            runCatching {
                if (socketOut != null && clientId != null) {
                    val stop = "stop_pcmrecorder_v_0#$clientId#4".toByteArray(StandardCharsets.US_ASCII)
                    socketOut.write(stop)
                    socketOut.flush()
                }
            }
            runCatching { sock.close() }
        }
        audioRecord?.let { rec ->
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK_BYTES = 1_280 // 40 ms @ 16 kHz 16-bit mono
        private const val SOCKET_NAME = "GETSYSTEMPCMDATALOCAL"

        fun open(context: Context): RemoteMic {
            if (DevicePlatform.isVidda(context)) {
                openHisenseSocket(context.packageName)?.let { return it }
            }
            openStandardAudioRecord(context)?.let { return it }
            throw IOException("Не удалось открыть микрофон (AudioRecord недоступен)")
        }

        private fun openHisenseSocket(who: String): RemoteMic? {
            var socket: LocalSocket? = null
            return try {
                socket = LocalSocket(LocalSocket.SOCKET_STREAM)
                socket.connect(LocalSocketAddress(SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT))
                socket.soTimeout = 2_000
                val out = socket.outputStream
                val inp = socket.inputStream
                val startCmd = "start_pcmrecorder_v_0#$who#0#4".toByteArray(StandardCharsets.US_ASCII)
                out.write(startCmd)
                out.flush()

                val replyBuf = ByteArray(128)
                val n = inp.read(replyBuf)
                if (n <= 0) {
                    runCatching { socket.close() }
                    return null
                }
                val reply = String(replyBuf, 0, n, StandardCharsets.US_ASCII).trim()
                // Expected format: OK#<clientId>#
                val parts = reply.split('#')
                if (parts.size < 2 || !parts[0].equals("OK", ignoreCase = true) || parts[1].isBlank()) {
                    runCatching { socket.close() }
                    return null
                }
                RemoteMic(
                    localSocket = socket,
                    socketIn = inp,
                    socketOut = out,
                    clientId = parts[1],
                    audioRecord = null,
                )
            } catch (_: Throwable) {
                runCatching { socket?.close() }
                null
            }
        }

        private fun openStandardAudioRecord(context: Context): RemoteMic? {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return null
            }
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) return null
            val bufSize = maxOf(minBuf * 2, CHUNK_BYTES * 4)
            val sources = intArrayOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
            )
            for (src in sources) {
                var rec: AudioRecord? = null
                try {
                    rec = AudioRecord(
                        src,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize,
                    )
                    if (rec.state == AudioRecord.STATE_INITIALIZED) {
                        rec.startRecording()
                        if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            return RemoteMic(
                                localSocket = null,
                                socketIn = null,
                                socketOut = null,
                                clientId = null,
                                audioRecord = rec,
                            )
                        }
                    }
                } catch (_: Throwable) {
                    // try next source
                }
                runCatching { rec?.release() }
            }
            return null
        }
    }
}
