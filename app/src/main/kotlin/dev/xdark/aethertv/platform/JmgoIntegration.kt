package dev.xdark.aethertv.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import android.util.Log
import dev.xdark.aethertv.model.InputSource
import dev.xdark.aethertv.model.InputStatus
import dev.xdark.aethertv.vidda.AetherAccessibilityService

/**
 * Native JMGO Bonfire OS Accessibility toggle via com.jmgo.hippo's system broadcast
 * (`action.jmgo.request.accessibility.service`). Works without ADB or root and strictly
 * toggles only Aether TV's service without touching JMGO Settings+ or system services.
 */
object JmgoAccessibilityController {
    private const val TAG = "AetherJmgo"
    private const val REQUEST_ACTION = "action.jmgo.request.accessibility.service"
    private const val EXTRA_COMPONENT = "compontentNameStr"
    private const val EXTRA_ENABLED = "enabled"

    fun serviceComponent(context: Context): String =
        "${context.packageName}/${AetherAccessibilityService::class.java.name}"

    fun isEnabled(context: Context): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val full = serviceComponent(context)
        val short = "${context.packageName}/.vidda.AetherAccessibilityService"
        enabled.split(':').map { it.trim() }.any { it == full || it == short }
    }.getOrDefault(false)

    fun setEnabled(context: Context, enabled: Boolean): Boolean = runCatching {
        val intent = Intent(REQUEST_ACTION).apply {
            putExtra(EXTRA_COMPONENT, serviceComponent(context))
            putExtra(EXTRA_ENABLED, enabled)
        }
        context.sendBroadcast(intent)
        Log.i(TAG, "Requested JMGO accessibility service enabled=$enabled")
        true
    }.onFailure { err ->
        Log.w(TAG, "Failed to request JMGO accessibility service state=$enabled", err)
    }.getOrDefault(false)

    fun syncState(context: Context, wantEnabled: Boolean) {
        if (isEnabled(context) != wantEnabled) {
            setEnabled(context, wantEnabled)
        }
    }
}

/**
 * Native JMGO HDMI input controller using the firmware's `jmgomiddle-01` OEM Binder
 * (`IJmGOSystemService` -> `IJmGOTvSettingService`), with fallback to `com.jmgo.tv/.TvActivity`.
 * Zero root and zero ADB required.
 */
object JmgoHdmiController {
    private const val TAG = "AetherJmgoHdmi"
    private const val SERVICE_NAME = "jmgomiddle-01"
    private const val SYS_DESCRIPTOR = "com.jmgo.middleware.service.IJmGOSystemService"
    private const val TV_DESCRIPTOR = "com.jmgo.middleware.tv.IJmGOTvSettingService"

    const val ID_HDMI1 = "jmgo_hdmi_1"
    const val ID_HDMI2 = "jmgo_hdmi_2"
    const val ID_AV = "jmgo_av"
    const val ID_VGA = "jmgo_vga"

    @Volatile
    private var cachedTvSettingBinder: IBinder? = null

    fun listInputs(): List<InputSource> {
        val hdmiCount = readSysPropInt("jmgo.srcCount.hdmi", 2).coerceIn(0, 2)
        val avCount = readSysPropInt("jmgo.srcCount.av", 0).coerceIn(0, 1)
        val vgaCount = readSysPropInt("jmgo.srcCount.vga", 0).coerceIn(0, 1)

        return buildList {
            if (hdmiCount >= 1) {
                add(InputSource(id = ID_HDMI1, name = "HDMI 1", status = InputStatus.Unknown, isActive = false))
            }
            if (hdmiCount >= 2) {
                add(InputSource(id = ID_HDMI2, name = "HDMI 2", status = InputStatus.Unknown, isActive = false))
            }
            if (avCount >= 1) {
                add(InputSource(id = ID_AV, name = "AV", status = InputStatus.Unknown, isActive = false))
            }
            if (vgaCount >= 1) {
                add(InputSource(id = ID_VGA, name = "VGA", status = InputStatus.Unknown, isActive = false))
            }
        }
    }

    fun openInput(context: Context, id: String): Boolean {
        val (binderCode, extraName) = when (id) {
            ID_HDMI1 -> 1 to "HDMI1"
            ID_HDMI2 -> 4 to "HDMI2"
            ID_AV -> 2 to "AV"
            ID_VGA -> 3 to "VGA"
            else -> return false
        }

        if (setInputSourceViaBinder(binderCode)) {
            Log.i(TAG, "Switched JMGO input via OEM Binder: $extraName")
            return true
        }

        return runCatching {
            val intent = Intent().apply {
                component = ComponentName("com.jmgo.tv", "com.jmgo.tv.TvActivity")
                putExtra("inputSrc", extraName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Log.i(TAG, "Switched JMGO input via TvActivity fallback: $extraName")
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed to switch JMGO input $extraName", err)
        }.getOrDefault(false)
    }

    private fun getTvSettingService(): IBinder? {
        cachedTvSettingBinder?.takeIf { it.isBinderAlive }?.let { return it }
        return runCatching {
            val sm = Class.forName("android.os.ServiceManager")
            val getService = sm.getDeclaredMethod("getService", String::class.java).apply { isAccessible = true }
            val middle = getService.invoke(null, SERVICE_NAME) as? IBinder ?: return null
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(SYS_DESCRIPTOR)
                if (!middle.transact(1, data, reply, 0)) return null
                reply.readException()
                val tvBinder = reply.readStrongBinder()
                cachedTvSettingBinder = tvBinder
                tvBinder
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.onFailure { err ->
            Log.w(TAG, "JMGO OEM TV-setting service unavailable", err)
        }.getOrNull()
    }

    private fun setInputSourceViaBinder(sourceCode: Int): Boolean {
        val tvBinder = getTvSettingService() ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(TV_DESCRIPTOR)
            data.writeInt(2)
            data.writeInt(sourceCode)
            data.writeInt(-1)
            if (!tvBinder.transact(1, data, reply, 0)) return false
            reply.readException()
            reply.readInt() != 0
        } catch (t: Throwable) {
            cachedTvSettingBinder = null
            Log.w(TAG, "JMGO OEM Binder input switch failed", t)
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun readSysPropInt(key: String, defaultValue: Int): Int = runCatching {
        val sp = Class.forName("android.os.SystemProperties")
        val getInt = sp.getDeclaredMethod("getInt", String::class.java, Int::class.javaPrimitiveType)
        getInt.invoke(null, key, defaultValue) as Int
    }.getOrDefault(defaultValue)
}
