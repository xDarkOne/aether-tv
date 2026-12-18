package dev.xdark.aethertv.vidda

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import dev.xdark.aethertv.platform.DevicePlatform

class HisenseVolumeController(private val context: Context) {
    fun toggleMute(): Boolean {
        if (DevicePlatform.isVidda(context)) {
            val intent = Intent(SYSTEM_KEY).putExtra(Intent.EXTRA_KEY_EVENT, KEYCODE_MUTE)
            if (context.packageManager.queryBroadcastReceivers(intent, 0).isNotEmpty()) {
                context.sendOrderedBroadcast(intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND), null)
                return true
            }
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching {
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_TOGGLE_MUTE,
                AudioManager.FLAG_SHOW_UI,
            )
            true
        }.getOrDefault(false)
    }

    fun stepVolume(deltaPercent: Int): Boolean {
        if (DevicePlatform.isVidda(context)) {
            val receiver = ComponentName(BASE_PACKAGE, "$BASE_PACKAGE.MainReceiver")
            val check = Intent(VOLUME_ACTION).setComponent(receiver)
            if (context.packageManager.queryBroadcastReceivers(check, 0).isNotEmpty()) {
                val intent = Intent(VOLUME_ACTION)
                    .setComponent(receiver)
                    .putExtra("packageName", context.packageName)
                    .putExtra("keyCode", if (deltaPercent >= 0) KEY_RAISE else KEY_LOWER)
                    .putExtra("keyValue", kotlin.math.abs(deltaPercent))
                context.sendBroadcast(intent)
                return true
            }
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val direction = if (deltaPercent >= 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        return runCatching {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            true
        }.getOrDefault(false)
    }

    private companion object {
        const val BASE_PACKAGE = "com.hisense.tv.baseservice"
        const val VOLUME_ACTION = "com.hisense.tv.aiot.VOLUME"
        const val KEY_RAISE = 5012
        const val KEY_LOWER = 5013
        const val SYSTEM_KEY = "tv.policy.SYSTEM_KEY"
        const val KEYCODE_MUTE = 164
    }
}

object NetworkStatusReader {
    @Suppress("DEPRECATION")
    fun readNetworkLabel(context: Context): Pair<Boolean, String> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false to "Нет сети"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false to "Нет сети"
        val isEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        if (isEth) return true to "Ethernet"
        if (!isWifi) return false to "Отключено"

        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val rawSsid = runCatching { wm?.connectionInfo?.ssid }.getOrNull()
            ?.trim('"')
            ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        return true to (rawSsid ?: "Подключено")
    }
}
