package dev.xdark.aethertv.vidda

import android.content.Context
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayInputStream
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface AdbShellResult {
    data class Ok(val output: String) : AdbShellResult
    data object Unauthorized : AdbShellResult
    data object Unavailable : AdbShellResult
}

/**
 * Pure-Kotlin local ADB TCP client (127.0.0.1:5555) for reading Android TV Provider channels
 * and running projector system utilities without requiring root.
 */
class LocalAdbClient(private val context: Context) {
    private val keyDir = File(context.filesDir, "adb")
    private val lock = Mutex()

    @Volatile
    private var cachedKey: LocalAdbKey? = null

    private fun key(): LocalAdbKey = cachedKey ?: LocalAdbKey.loadOrCreate(keyDir).also { loaded ->
        cachedKey = loaded
        // Export non-secret public key for optional one-time host ADB authorization
        runCatching {
            val ext = context.getExternalFilesDir(null)
            if (ext != null) {
                val pubStr = String(loaded.publicKeyLine(KEY_NAME), Charsets.US_ASCII).trimEnd('\u0000')
                File(ext, "aether_adbkey.pub").writeText(pubStr + "\n")
            }
        }
    }

    fun getPublicKeyString(): String = String(key().publicKeyLine(KEY_NAME), Charsets.US_ASCII).trimEnd('\u0000')

    fun getCachedPublicKeyString(): String? = cachedKey?.let {
        String(it.publicKeyLine(KEY_NAME), Charsets.US_ASCII).trimEnd('\u0000')
    }

    suspend fun shell(
        command: String,
        offerKey: Boolean = false,
        timeoutMillis: Int = 6_000,
    ): AdbShellResult = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val conn = LocalAdbConn.open(
                    host = "127.0.0.1",
                    port = 5555,
                    key = key(),
                    offerKey = offerKey,
                    promptMillis = if (offerKey) 25_000 else 3_000,
                ) ?: return@withLock AdbShellResult.Unauthorized

                conn.use {
                    AdbShellResult.Ok(it.shell(command, timeoutMillis))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                AdbShellResult.Unavailable
            } catch (_: Throwable) {
                AdbShellResult.Unavailable
            }
        }
    }

    suspend fun requestAuthorization(): Boolean {
        return shell("echo ok", offerKey = true, timeoutMillis = 4_000) is AdbShellResult.Ok
    }

    suspend fun sleepProjector(): Boolean {
        return shell("input keyevent 223", offerKey = false, timeoutMillis = 3_000) is AdbShellResult.Ok
    }

    suspend fun rebootProjector(): Boolean {
        return shell("svc power reboot", offerKey = false, timeoutMillis = 3_000) is AdbShellResult.Ok
    }

    suspend fun enableNotificationListener(packageName: String, serviceClassName: String): Boolean {
        val component = "$packageName/$serviceClassName"
        if (!COMPONENT_REGEX.matches(component)) return false
        val res = shell(
            "cmd notification allow_listener '$component'",
            offerKey = false,
            timeoutMillis = 3_000,
        )
        return res is AdbShellResult.Ok
    }

    internal fun parseValidatedAccessibilityComponents(rawOutput: String): MutableList<String>? {
        val trimmed = rawOutput.trim()
        if (trimmed.isBlank() || trimmed == "null") return mutableListOf()
        val parts = trimmed.split(':').map { it.trim() }.filter { it.isNotBlank() }
        // If SettingsProvider returned an error string (e.g. "Can't find service"), abort rather than wiping ViddaCecFix!
        if (parts.any { !COMPONENT_REGEX.matches(it) }) return null
        return parts.toMutableList()
    }

    suspend fun enableAccessibilityService(packageName: String, serviceClassName: String): Boolean {
        val full = "$packageName/$serviceClassName"
        if (!COMPONENT_REGEX.matches(full)) return false
        val short = "$packageName/.${serviceClassName.removePrefix("$packageName.")}"
        val existing = when (val cur = shell("settings get secure enabled_accessibility_services", false, 3_000)) {
            is AdbShellResult.Ok -> cur.output
            else -> return false
        }
        val parts = parseValidatedAccessibilityComponents(existing) ?: return false
        val alreadyListed = parts.any { it == full || it == short }
        val withoutMe = parts.filterNot { it == full || it == short }

        // Never toggle global accessibility_enabled=0 (would disrupt ViddaCecFix).
        // If our component is already listed while unbound, toggle ONLY our own entry off->on
        // with a full 1.2s settle delay so Android 11 AccessibilityManagerService never leaks a
        // zombie AccessibilityServiceConnection in mBoundServices.
        if (alreadyListed) {
            shell("settings put secure enabled_accessibility_services '${withoutMe.joinToString(":")}'", false, 3_000)
            delay(1_200L)
            val fresh = when (val cur2 = shell("settings get secure enabled_accessibility_services", false, 3_000)) {
                is AdbShellResult.Ok -> parseValidatedAccessibilityComponents(cur2.output)
                else -> null
            }
            val base = (fresh ?: withoutMe).filterNot { it == full || it == short }.toMutableList()
            base.add(full)
            val r1 = shell("settings put secure enabled_accessibility_services '${base.joinToString(":")}'", false, 3_000)
            val r2 = shell("settings put secure accessibility_enabled 1", false, 3_000)
            return r1 is AdbShellResult.Ok && r2 is AdbShellResult.Ok
        }

        val withMe = withoutMe.toMutableList().apply { add(full) }
        val r1 = shell("settings put secure enabled_accessibility_services '${withMe.joinToString(":")}'", false, 3_000)
        val r2 = shell("settings put secure accessibility_enabled 1", false, 3_000)
        return r1 is AdbShellResult.Ok && r2 is AdbShellResult.Ok
    }

    /** Removes ONLY the specified component from enabled_accessibility_services (preserves ViddaCecFix). */
    suspend fun disableAccessibilityService(packageName: String, serviceClassName: String): Boolean {
        val full = "$packageName/$serviceClassName"
        if (!COMPONENT_REGEX.matches(full)) return false
        val short = "$packageName/.${serviceClassName.removePrefix("$packageName.")}"
        val existing = when (val cur = shell("settings get secure enabled_accessibility_services", false, 3_000)) {
            is AdbShellResult.Ok -> cur.output
            else -> return false
        }
        val parts = parseValidatedAccessibilityComponents(existing) ?: return false
        val remaining = parts.filterNot { it == full || it == short }
        val joined = remaining.joinToString(":")
        val r1 = shell("settings put secure enabled_accessibility_services '$joined'", false, 3_000)
        if (remaining.isEmpty()) {
            shell("settings put secure accessibility_enabled 0", false, 2_000)
        }
        return r1 is AdbShellResult.Ok
    }

    suspend fun forceStopPackage(packageName: String): Boolean {
        if (!packageName.matches(Regex("[a-zA-Z0-9_\\.]+"))) return false
        return shell("am force-stop $packageName", offerKey = false, timeoutMillis = 3_000) is AdbShellResult.Ok
    }

    suspend fun grantPermission(packageName: String, permission: String): Boolean {
        if (!packageName.matches(Regex("[a-zA-Z0-9_\\.]+"))) return false
        if (!permission.matches(Regex("[a-zA-Z0-9_\\.]+"))) return false
        return shell("pm grant $packageName $permission", offerKey = false, timeoutMillis = 3_000) is AdbShellResult.Ok
    }

    suspend fun installApk(apkPath: String): Boolean {
        if (!apkPath.matches(Regex("[a-zA-Z0-9_\\.\\-/]+"))) return false
        val res = shell("pm install -r -g '$apkPath'", offerKey = false, timeoutMillis = 45_000)
        return res is AdbShellResult.Ok && res.output.contains("Success", ignoreCase = true)
    }

    suspend fun getCurrentIme(): String? {
        val res = shell("settings get secure default_input_method", offerKey = false, timeoutMillis = 2_500)
        return (res as? AdbShellResult.Ok)?.output?.trim()?.takeIf { it.isNotBlank() && it != "null" }
    }

    suspend fun enableAndSetIme(imeId: String): Boolean {
        if (!imeId.matches(Regex("[a-zA-Z0-9_\\./$]+"))) return false
        val r1 = shell("ime enable '$imeId'", offerKey = false, timeoutMillis = 3_000)
        val r2 = shell("ime set '$imeId'", offerKey = false, timeoutMillis = 3_000)
        return r1 is AdbShellResult.Ok && r2 is AdbShellResult.Ok
    }

    suspend fun tizenTubePages(): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val conn = LocalAdbConn.open("127.0.0.1", 5555, key(), offerKey = false, promptMillis = 2_000)
                    ?: return@withLock null
                conn.use { it.tizenTubePages() }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Opens a dedicated non-locking ADB shell stream (e.g. filtered logcat) that delivers complete lines
     * until [isStillActive] returns false or the connection closes.
     */
    suspend fun streamShell(
        command: String,
        isStillActive: () -> Boolean,
        onConnected: () -> Unit = {},
        onLine: (String) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val conn = LocalAdbConn.open("127.0.0.1", 5555, key(), offerKey = false, promptMillis = 2_500)
                ?: return@withContext false
            conn.use {
                onConnected()
                it.streamShell(command, isStillActive, onLine)
            }
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }

    private companion object {
        const val KEY_NAME = "aether@dev.xdark.aethertv"
        val COMPONENT_REGEX = Regex("^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$")
    }
}

private class LocalAdbConn private constructor(
    private var socket: Socket,
    private var input: InputStream,
    private var output: OutputStream,
    private val host: String,
    private val port: Int,
) : Closeable {
    private var nextLocalId = 1
    private var maxData = AdbFrame.MAX_DATA

    fun shell(command: String, timeoutMillis: Int): String {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis.coerceAtLeast(500).toLong()
        socket.soTimeout = timeoutMillis.coerceAtLeast(500)
        val localId = nextLocalId++
        send(AdbFrame(AdbFrame.OPEN, localId, 0, "shell:$command\u0000".toByteArray()))
        val out = ByteArrayOutputStream()
        while (true) {
            val remaining = (deadline - SystemClock.elapsedRealtime()).toInt()
            if (remaining <= 0) throw SocketTimeoutException("ADB shell total timeout")
            socket.soTimeout = remaining
            val msg = AdbFrame.read(input)
            when (msg.command) {
                AdbFrame.WRTE -> {
                    if (out.size() < MAX_SHELL_OUTPUT_BYTES) {
                        val toWrite = (MAX_SHELL_OUTPUT_BYTES - out.size()).coerceAtMost(msg.data.size)
                        out.write(msg.data, 0, toWrite)
                    }
                    send(AdbFrame(AdbFrame.OKAY, localId, msg.arg0))
                }
                AdbFrame.CLSE -> {
                    send(AdbFrame(AdbFrame.CLSE, localId, msg.arg0))
                    return out.toString(Charsets.UTF_8.name())
                }
                AdbFrame.OKAY -> Unit
                else -> throw IOException("unexpected adb cmd ${msg.command}")
            }
        }
    }

    fun streamShell(
        command: String,
        isStillActive: () -> Boolean,
        onLine: (String) -> Unit,
    ) {
        socket.soTimeout = 1_500
        val localId = nextLocalId++
        var remoteId = 0
        send(AdbFrame(AdbFrame.OPEN, localId, 0, "shell:$command\u0000".toByteArray()))
        val lineBytes = ByteArrayOutputStream(256)

        while (isStillActive()) {
            // Only timeout at byte 0 is recoverable; mid-frame timeout throws IOException to avoid TCP framing desync.
            val msg = AdbFrame.readOrNullOnIdleTimeout(input) ?: continue
            when (msg.command) {
                AdbFrame.OKAY -> {
                    remoteId = msg.arg0
                }
                AdbFrame.WRTE -> {
                    remoteId = msg.arg0
                    send(AdbFrame(AdbFrame.OKAY, localId, remoteId))
                    for (b in msg.data) {
                        if (b == '\n'.code.toByte()) {
                            val line = lineBytes.toString(Charsets.UTF_8.name()).trimEnd('\r')
                            lineBytes.reset()
                            if (line.isNotEmpty()) onLine(line)
                        } else if (lineBytes.size() < 4096) {
                            lineBytes.write(b.toInt() and 0xff)
                        }
                    }
                }
                AdbFrame.CLSE -> {
                    send(AdbFrame(AdbFrame.CLSE, localId, msg.arg0))
                    return
                }
                else -> return
            }
        }
        if (remoteId != 0) {
            runCatching { send(AdbFrame(AdbFrame.CLSE, localId, remoteId)) }
        }
    }

    fun tizenTubePages(): String? {
        socket.soTimeout = 1_500
        val localId = nextLocalId++
        val request = "GET /json/list HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII)
        send(AdbFrame(AdbFrame.OPEN, localId, 0, "localabstract:content_shell_devtools_remote\u0000".toByteArray()))
        val out = ByteArrayOutputStream()
        var sentReq = false
        while (true) {
            val msg = AdbFrame.read(input)
            when (msg.command) {
                AdbFrame.OKAY -> {
                    if (!sentReq) {
                        sentReq = true
                        send(AdbFrame(AdbFrame.WRTE, localId, msg.arg0, request))
                    }
                }
                AdbFrame.WRTE -> {
                    out.write(msg.data)
                    send(AdbFrame(AdbFrame.OKAY, localId, msg.arg0))
                    val raw = out.toString(Charsets.ISO_8859_1.name())
                    val sep = raw.indexOf("\r\n\r\n")
                    if (sep >= 0) {
                        val cl = raw.substring(0, sep).lineSequence()
                            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                            ?.substringAfter(':')?.trim()?.toIntOrNull()
                        if (cl != null && out.size() - sep - 4 >= cl) {
                            send(AdbFrame(AdbFrame.CLSE, localId, msg.arg0))
                            if (!raw.startsWith("HTTP/1.0 200 ") && !raw.startsWith("HTTP/1.1 200 ")) return null
                            return out.toString(Charsets.UTF_8.name()).substringAfter("\r\n\r\n")
                        }
                    }
                }
                AdbFrame.CLSE -> {
                    send(AdbFrame(AdbFrame.CLSE, localId, msg.arg0))
                    val full = out.toString(Charsets.UTF_8.name())
                    return full.takeIf { it.startsWith("HTTP/1.0 200 ") || it.startsWith("HTTP/1.1 200 ") }
                        ?.substringAfter("\r\n\r\n")
                }
                else -> return null
            }
        }
    }

    private fun handshake(key: LocalAdbKey, offerKey: Boolean, promptMillis: Int): Boolean {
        send(
            AdbFrame(
                AdbFrame.CNXN,
                AdbFrame.VERSION,
                AdbFrame.MAX_DATA,
                "host::features=shell_v2,cmd\u0000".toByteArray(),
            ),
        )
        var signed = false
        var offered = false
        while (true) {
            val msg = try {
                AdbFrame.read(input)
            } catch (e: IOException) {
                if (offered) return false else throw e
            }
            when {
                msg.command == AdbFrame.CNXN -> {
                    if (msg.arg1 in 1 until AdbFrame.MAX_DATA) maxData = msg.arg1
                    return true
                }
                msg.command == AdbFrame.STLS -> {
                    send(AdbFrame(AdbFrame.STLS, AdbFrame.STLS_VERSION, 0))
                    upgradeToTls(key)
                }
                msg.command != AdbFrame.AUTH || msg.arg0 != AdbFrame.AUTH_TOKEN -> Unit
                !signed -> {
                    signed = true
                    send(AdbFrame(AdbFrame.AUTH, AdbFrame.AUTH_SIGNATURE, 0, key.sign(msg.data)))
                }
                !offerKey || offered -> return false
                else -> {
                    offered = true
                    socket.soTimeout = promptMillis
                    send(AdbFrame(AdbFrame.AUTH, AdbFrame.AUTH_RSA_PUBLIC_KEY, 0, key.publicKeyLine("aether@dev.xdark.aethertv")))
                }
            }
        }
    }

    private fun send(frame: AdbFrame) {
        output.write(frame.encode())
        output.flush()
    }

    private fun upgradeToTls(key: LocalAdbKey) {
        val sslCtx = key.sslContext()
        val tlsSocket = sslCtx.socketFactory.createSocket(socket, host, port, true) as SSLSocket
        tlsSocket.soTimeout = socket.soTimeout
        val supported = tlsSocket.supportedProtocols
        if ("TLSv1.3" in supported) {
            tlsSocket.enabledProtocols = arrayOf("TLSv1.3")
        }
        tlsSocket.startHandshake()
        socket = tlsSocket
        input = tlsSocket.inputStream
        output = tlsSocket.outputStream
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private const val MAX_SHELL_OUTPUT_BYTES = 4 * 1024 * 1024

        fun open(
            host: String,
            port: Int,
            key: LocalAdbKey,
            offerKey: Boolean,
            promptMillis: Int,
        ): LocalAdbConn? {
            val candidatePorts = buildList {
                add(port)
                val tlsPort = readAdbTlsPort()
                if (tlsPort != null && tlsPort > 0 && tlsPort != port) add(tlsPort)
            }
            var lastError: IOException? = null
            for (candidate in candidatePorts) {
                val socket = Socket()
                try {
                    socket.connect(InetSocketAddress(host, candidate), 300)
                    socket.soTimeout = if (offerKey) 4_000 else 2_500
                    val conn = LocalAdbConn(socket, socket.getInputStream(), socket.getOutputStream(), host, candidate)
                    if (conn.handshake(key, offerKey, promptMillis)) return conn
                    runCatching { conn.close() }
                } catch (e: IOException) {
                    runCatching { socket.close() }
                    lastError = e
                }
            }
            if (lastError != null) throw lastError
            return null
        }

        private fun readAdbTlsPort(): Int? = runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val get = cls.getMethod("get", String::class.java, String::class.java)
            val raw = (get.invoke(null, "service.adb.tls.port", "") as? String).orEmpty().trim()
            raw.toIntOrNull()?.takeIf { it in 1024..65535 }
        }.getOrNull()
    }
}

private class AdbFrame(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val data: ByteArray = ByteArray(0),
) {
    fun encode(): ByteArray = ByteBuffer.allocate(24 + data.size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(command)
        .putInt(arg0)
        .putInt(arg1)
        .putInt(data.size)
        .putInt(data.sumOf { it.toInt() and 0xff })
        .putInt(command.inv())
        .put(data)
        .array()

    companion object {
        const val CNXN = 0x4e584e43
        const val AUTH = 0x48545541
        const val STLS = 0x534c5453
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        const val VERSION = 0x01000001
        const val STLS_VERSION = 0x01000000
        const val MAX_DATA = 1024 * 1024
        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSA_PUBLIC_KEY = 3

        fun read(input: InputStream): AdbFrame {
            val stream = DataInputStream(input)
            val header = ByteArray(24).also(stream::readFully)
            return decodeAfterHeader(header, stream)
        }

        /**
         * Returns null ONLY if [SocketTimeoutException] occurs before the first byte of the frame.
         * Any timeout mid-header or mid-payload throws [IOException] so TCP framing never desyncs.
         */
        fun readOrNullOnIdleTimeout(input: InputStream): AdbFrame? {
            val first = try {
                input.read()
            } catch (_: SocketTimeoutException) {
                return null
            }
            if (first < 0) throw EOFException("ADB stream closed")
            val header = ByteArray(24)
            header[0] = first.toByte()
            val stream = DataInputStream(input)
            stream.readFully(header, 1, 23)
            return decodeAfterHeader(header, stream)
        }

        private fun decodeAfterHeader(header: ByteArray, stream: DataInputStream): AdbFrame {
            val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = buf.int
            val a0 = buf.int
            val a1 = buf.int
            val len = buf.int
            buf.int // checksum
            if (buf.int != cmd.inv() || len !in 0..(1024 * 1024)) throw IOException("Invalid ADB frame")
            val payload = ByteArray(len).also(stream::readFully)
            return AdbFrame(cmd, a0, a1, payload)
        }
    }
}

private class LocalAdbKey(private val pair: KeyPair) {
    @Volatile
    private var cachedSslContext: SSLContext? = null

    fun sign(token: ByteArray): ByteArray = Signature.getInstance("NONEwithRSA").run {
        initSign(pair.private)
        update(SHA1_DIGEST_INFO)
        update(token)
        sign()
    }

    fun publicKeyLine(name: String): ByteArray {
        val encoded = Base64.getEncoder().encodeToString(androidPublicKey(pair.public as RSAPublicKey))
        return "$encoded $name\u0000".toByteArray(Charsets.US_ASCII)
    }

    fun sslContext(): SSLContext = cachedSslContext ?: synchronized(this) {
        cachedSslContext ?: buildSslContext(pair).also { cachedSslContext = it }
    }

    companion object {
        private const val KEY_BITS = 2048
        private const val WORDS = KEY_BITS / Int.SIZE_BITS
        private val SHA1_DIGEST_INFO = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        fun loadOrCreate(dir: File): LocalAdbKey {
            dir.mkdirs()
            val lockFile = File(dir, "adbkey.lock")
            return RandomAccessFile(lockFile, "rw").use { raf ->
                val fileLock = runCatching { raf.channel.lock() }.getOrNull()
                try {
                    val privFile = File(dir, "adbkey")
                    val pubFile = File(dir, "adbkey.x509")
                    if (privFile.isFile && pubFile.isFile) {
                        val loaded = runCatching {
                            val factory = KeyFactory.getInstance("RSA")
                            KeyPair(
                                factory.generatePublic(X509EncodedKeySpec(pubFile.readBytes())),
                                factory.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes())),
                            )
                        }.getOrNull()
                        if (loaded != null) return@use LocalAdbKey(loaded)
                    }
                    val generated = KeyPairGenerator.getInstance("RSA").apply { initialize(KEY_BITS) }.generateKeyPair()
                    val tmpPub = File(dir, "adbkey.x509.tmp")
                    val tmpPriv = File(dir, "adbkey.tmp")
                    tmpPub.writeBytes(generated.public.encoded)
                    tmpPriv.writeBytes(generated.private.encoded)
                    if (!tmpPub.renameTo(pubFile)) pubFile.writeBytes(generated.public.encoded)
                    if (!tmpPriv.renameTo(privFile)) privFile.writeBytes(generated.private.encoded)
                    tmpPub.delete()
                    tmpPriv.delete()
                    LocalAdbKey(generated)
                } finally {
                    runCatching { fileLock?.release() }
                }
            }
        }

        private fun androidPublicKey(key: RSAPublicKey): ByteArray {
            val n = key.modulus
            val r32 = BigInteger.ONE.shiftLeft(Int.SIZE_BITS)
            val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toInt()
            val rr = BigInteger.ONE.shiftLeft(KEY_BITS * 2).mod(n)
            val buf = ByteBuffer.allocate((3 + WORDS * 2) * Int.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(WORDS).putInt(n0inv)
            repeat(WORDS) { i -> buf.putInt(n.shiftRight(i * Int.SIZE_BITS).toInt()) }
            repeat(WORDS) { i -> buf.putInt(rr.shiftRight(i * Int.SIZE_BITS).toInt()) }
            buf.putInt(key.publicExponent.toInt())
            return buf.array()
        }

        internal fun buildSelfSignedCertificate(pair: KeyPair): X509Certificate {
            val sha256RsaAlgId = derSeq(
                derOid(byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b)),
                byteArrayOf(0x05, 0x00),
            )
            val cnAttr = derSeq(
                derOid(byteArrayOf(0x55, 0x04, 0x03)),
                derTag(0x0c, "aether".toByteArray(Charsets.UTF_8)),
            )
            val name = derSeq(derTag(0x31, cnAttr))
            val validity = derSeq(
                derTag(0x17, "200101000000Z".toByteArray(Charsets.US_ASCII)),
                derTag(0x17, "491231235959Z".toByteArray(Charsets.US_ASCII)),
            )
            val tbsCert = derSeq(
                derTag(0xa0, derTag(0x02, byteArrayOf(0x02))), // v3
                derTag(0x02, byteArrayOf(0x01)), // serial = 1
                sha256RsaAlgId,
                name,
                validity,
                name,
                pair.public.encoded,
            )
            val sig = Signature.getInstance("SHA256withRSA").run {
                initSign(pair.private)
                update(tbsCert)
                sign()
            }
            val certDer = derSeq(
                tbsCert,
                sha256RsaAlgId,
                derBitString(sig),
            )
            return CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        }

        private fun buildSslContext(pair: KeyPair): SSLContext {
            val cert = buildSelfSignedCertificate(pair)
            val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setKeyEntry("adb", pair.private, CharArray(0), arrayOf(cert))
            }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(ks, CharArray(0))
            }
            val trustLocal = arrayOf<TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                    override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                },
            )
            val ctx = runCatching { SSLContext.getInstance("TLSv1.3") }.getOrElse { SSLContext.getInstance("TLS") }
            ctx.init(kmf.keyManagers, trustLocal, SecureRandom())
            return ctx
        }

        private fun derOid(bytes: ByteArray): ByteArray = derTag(0x06, bytes)
        private fun derBitString(bytes: ByteArray): ByteArray = derTag(0x03, byteArrayOf(0x00) + bytes)
        private fun derSeq(vararg parts: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            for (p in parts) out.write(p)
            return derTag(0x30, out.toByteArray())
        }

        private fun derTag(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val len = content.size
            when {
                len < 0x80 -> out.write(len)
                len <= 0xff -> {
                    out.write(0x81)
                    out.write(len)
                }
                else -> {
                    out.write(0x82)
                    out.write((len shr 8) and 0xff)
                    out.write(len and 0xff)
                }
            }
            out.write(content)
            return out.toByteArray()
        }
    }
}
