package dev.xdark.aethertv.vidda

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import dalvik.system.PathClassLoader
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.model.InputStatus
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoHdmiController
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Reads and switches HDMI/video inputs on Hisense / Vidda projectors (MT9653/MT9679)
 * using the firmware's ISourceRemoteService and ISystemRemoteService.
 */
class HisenseInputController(private val context: Context) {
    private val mutex = Mutex()
    private val txCodes: TransactionCodes by lazy(::resolveFirmwareCodes)

    suspend fun listInputs(): List<InputSource> {
        if (DevicePlatform.isJmgo(context)) return JmgoHdmiController.listInputs()
        if (!DevicePlatform.isVidda(context)) return emptyList()
        val snapshot = withService(SOURCE_SERVICE) { service ->
            val currentId = runCatching { service.callInt(txCodes.getCurrent) }.getOrNull()
            val ids = service.callIntArray(txCodes.getInputs).filter { it / TYPE_DIVISOR != OWN_TYPE }
            val connected = runCatching { service.callIntArray(txCodes.getConnected).toSet() }.getOrNull()
            val names = ids.associateWith { id ->
                formatInputName(service.callString(txCodes.getName, id).orEmpty().ifBlank { "HDMI" })
            }
            Triple(ids, connected, currentId to names)
        } ?: return emptyList()

        val (ids, connected, meta) = snapshot
        val (currentId, names) = meta

        val deviceInfo = withService(SYSTEM_SERVICE) { system ->
            ids.associateWith { id -> querySpdDevice(system, id) }
        }.orEmpty()

        return ids.map { id ->
            val spd = deviceInfo[id]
            val name = spd?.first?.takeIf { it.isNotBlank() }
            val kind = spd?.second
            val isCabled = connected?.let { id in it }
            val status = when {
                name != null -> InputStatus.Working(name.trim())
                kind != null && kind != 0 -> InputStatus.Working(null)
                isCabled == true -> InputStatus.Connected
                isCabled == false -> InputStatus.Empty
                else -> InputStatus.Unknown
            }
            InputSource(
                id = id.toString(),
                name = names[id] ?: id.toString(),
                status = status,
                isActive = currentId == id,
            )
        }
    }

    suspend fun openInput(id: String): Boolean {
        if (DevicePlatform.isJmgo(context)) return JmgoHdmiController.openInput(context, id)
        if (!DevicePlatform.isVidda(context)) return false
        val numericId = id.toIntOrNull() ?: return false
        val tvIntent = Intent(Intent.ACTION_MAIN)
            .setComponent(LIVE_TV)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.packageManager.resolveActivity(tvIntent, 0) == null) return false

        val switched = withService(SOURCE_SERVICE) { service ->
            service.callInt(txCodes.setCurrent, numericId) != 0
        } == true
        if (!switched) return false

        return runCatching {
            context.startActivity(tvIntent)
            true
        }.getOrDefault(false)
    }

    /**
     * Releases Hisense/MStar hardware video plane (`MI_DISP win[0]`) from an external TV/HDMI input
     * back to the internal Android video source (`TIL_INPUT_SOURCE_TYPE_ANDROID = 2560`).
     *
     * Without this, waking from Hisense STR sleep or pressing Home from HDMI leaves `TVMW@videoctrl`
     * holding & muting `win[0]` (`MI setMute enWin=0 enable=1` / `Fail to win[0] MI_DISP_Flip ret: 3`),
     * causing black video with working audio in YouTube/TizenTube, LAMPA, and all Android players!
     */
    suspend fun releaseTvOutputForAndroid(force: Boolean = false): Boolean {
        if (!DevicePlatform.isVidda(context)) return false
        return withService(SOURCE_SERVICE) { service ->
            val currentId = runCatching { service.callInt(txCodes.getCurrent) }.getOrDefault(-1)
            val isExternalSource = currentId >= 0 && (currentId / TYPE_DIVISOR != OWN_TYPE)
            if (!force && !isExternalSource) {
                return@withService false
            }
            val stopped = runCatching { service.callInt(txCodes.stopOutput) != 0 }.getOrDefault(false)
            val allIds = runCatching { service.callIntArray(txCodes.getInputs) }.getOrDefault(emptyList())
            val androidSourceId = allIds.firstOrNull { it / TYPE_DIVISOR == OWN_TYPE } ?: ANDROID_SOURCE_FALLBACK
            val switched = runCatching { service.callInt(txCodes.setCurrent, androidSourceId) != 0 }.getOrDefault(false)
            android.util.Log.i(
                "AetherInput",
                "releaseTvOutputForAndroid(force=$force): prev=$currentId android=$androidSourceId stopped=$stopped switched=$switched",
            )
            stopped || switched
        } == true
    }

    private suspend fun <T> withService(component: ComponentName, block: (IBinder) -> T): T? =
        mutex.withLock {
            var connection: ServiceConnection? = null
            return try {
                val binder = withTimeoutOrNull(2_500L) {
                    suspendCancellableCoroutine<IBinder?> { cont ->
                        val conn = object : ServiceConnection {
                            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                                if (cont.isActive) cont.resume(service)
                            }

                            override fun onServiceDisconnected(name: ComponentName) = Unit
                        }
                        connection = conn
                        val ok = runCatching {
                            context.bindService(Intent().setComponent(component), conn, Context.BIND_AUTO_CREATE)
                        }.getOrDefault(false)
                        if (!ok && cont.isActive) cont.resume(null)
                    }
                } ?: return null

                withContext(Dispatchers.IO) { runCatching { block(binder) }.getOrNull() }
            } finally {
                connection?.let { runCatching { context.unbindService(it) } }
            }
        }

    private fun querySpdDevice(system: IBinder, inputId: Int): Pair<String?, Int?>? = runCatching {
        val name = invokeTvMethod(system, "hsTVgetSPDSourceName", inputId)?.optString("HdmiSourceName")
        val kind = invokeTvMethod(system, "hsTVgetSPDSourceType", inputId)?.optInt("HdmiSourceType")
        name to kind
    }.getOrNull()

    private fun invokeTvMethod(system: IBinder, method: String, inputId: Int): JSONObject? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(SYSTEM_DESCRIPTOR)
            data.writeString(method)
            data.writeString(JSONObject().put("SrcId", inputId).toString())
            system.transact(txCodes.invokeTvMethod, data, reply, 0)
            reply.readException()
            reply.readString()?.let(::JSONObject)?.takeIf { it.optInt("ret", -1) == 0 }
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun IBinder.callInt(code: Int, arg: Int? = null): Int =
        transactSource(code, arg) { readInt() }

    private fun IBinder.callIntArray(code: Int): List<Int> =
        transactSource(code, null) { createIntArray()?.toList().orEmpty() }

    private fun IBinder.callString(code: Int, arg: Int): String? =
        transactSource(code, arg) { readString() }

    private fun <T> IBinder.transactSource(code: Int, arg: Int?, read: Parcel.() -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(SOURCE_DESCRIPTOR)
            if (arg != null) data.writeInt(arg)
            transact(code, data, reply, 0)
            reply.readException()
            reply.read()
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun resolveFirmwareCodes(): TransactionCodes {
        val loader = runCatching {
            PathClassLoader("/system/framework/com.jamdeo.flow.jar", javaClass.classLoader)
        }.getOrNull()

        fun lookup(stub: String, method: String, fallback: Int): Int {
            return loader?.let {
                runCatching {
                    Class.forName("com.jamdeo.tv.service.$stub\$Stub", false, it)
                        .getDeclaredField("TRANSACTION_$method")
                        .apply { isAccessible = true }
                        .getInt(null)
                }.getOrNull()
            } ?: fallback
        }

        return TransactionCodes(
            setCurrent = lookup("ISourceRemoteService", "setCurrentInputSource", 1),
            getCurrent = lookup("ISourceRemoteService", "getCurrentInputSource", 4),
            getName = lookup("ISourceRemoteService", "getInputSourceName", 11),
            getInputs = lookup("ISourceRemoteService", "getInputSourceArray", 12),
            stopOutput = lookup("ISourceRemoteService", "stopOutput", 16),
            getConnected = lookup("ISourceRemoteService", "getConectedSourcesArray", 37),
            invokeTvMethod = lookup("ISystemRemoteService", "invokeTvMethod", 57),
        )
    }

    private fun formatInputName(raw: String): String =
        raw.replace(Regex("""(?<=[^\d\s])(\d+)$"""), " $1")

    private data class TransactionCodes(
        val setCurrent: Int,
        val getCurrent: Int,
        val getName: Int,
        val getInputs: Int,
        val stopOutput: Int,
        val getConnected: Int,
        val invokeTvMethod: Int,
    )

    private companion object {
        val SOURCE_SERVICE = ComponentName("com.jamdeo.tv.service", "com.jamdeo.tv.service.SourceService")
        val SYSTEM_SERVICE = ComponentName("com.jamdeo.tv.service", "com.jamdeo.tv.service.SystemService")
        val LIVE_TV = ComponentName("com.jamdeo.tv.livetv", "com.jamdeo.tv.livetv.LiveTvActivity")
        const val SOURCE_DESCRIPTOR = "com.jamdeo.tv.service.ISourceRemoteService"
        const val SYSTEM_DESCRIPTOR = "com.jamdeo.tv.service.ISystemRemoteService"
        const val TYPE_DIVISOR = 256
        const val OWN_TYPE = 10
        const val ANDROID_SOURCE_FALLBACK = 2560
    }
}

object ViddaShortcuts {
    fun launchApp(context: Context, packageName: String, activityName: String): Boolean {
        val explicit = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(packageName, activityName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        if (runCatching { context.startActivity(explicit) }.isSuccess) return true

        val fallback = context.packageManager.getLeanbackLaunchIntentForPackage(packageName)
            ?: context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return false
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(fallback) }.isSuccess
    }

    fun openProjectorSettings(context: Context) {
        val candidates = if (DevicePlatform.isJmgo(context)) {
            buildList {
                context.packageManager.getLaunchIntentForPackage("com.jmgo.setting.clone")?.let { add(it) }
                context.packageManager.getLeanbackLaunchIntentForPackage("com.jmgo.setting.clone")?.let { add(it) }
                context.packageManager.getLaunchIntentForPackage("com.jmgo.setting.x")?.let { add(it) }
                add(Intent(Settings.ACTION_SETTINGS))
            }
        } else if (DevicePlatform.isVidda(context)) {
            listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.android.tv.settings",
                        "com.hisense.systemsettings.MainActivity",
                    ),
                ),
                Intent(Settings.ACTION_SETTINGS),
            )
        } else {
            listOf(Intent(Settings.ACTION_SETTINGS))
        }
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }

    fun openWifiSettings(context: Context) {
        val candidates = if (DevicePlatform.isVidda(context)) {
            listOf(
                Intent().setComponent(
                    ComponentName(
                        "com.android.tv.settings",
                        "com.android.tv.settings.connectivity.NetworkActivity",
                    ),
                ),
                Intent(Settings.ACTION_WIFI_SETTINGS),
            )
        } else {
            listOf(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        openProjectorSettings(context)
    }

    fun openInputMethodSettings(context: Context): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (imm != null && runCatching { imm.showInputMethodPicker(); true }.getOrDefault(false)) {
            return true
        }
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun openNotificationListenerSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun openDisplaySettings(context: Context): Boolean {
        val intent = Intent().setComponent(
            ComponentName(
                "com.android.tv.settings",
                "com.android.tv.settings.device.display.DisplayActivity",
            ),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun openSoundSettings(context: Context): Boolean {
        val intent = Intent().setComponent(
            ComponentName(
                "com.android.tv.settings",
                "com.android.tv.settings.device.sound.SoundActivity",
            ),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun turnScreenOffAudioOnly(context: Context): Boolean {
        val intent = Intent().setComponent(
            ComponentName(
                "com.android.tv.settings",
                "com.hisense.systemsettings.ScreenOffActivity",
            ),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun openAppInfo(context: Context, packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun uninstallApp(context: Context, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
