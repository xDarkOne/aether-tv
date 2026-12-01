package dev.xdark.aethertv.data

import dev.xdark.aethertv.model.WeatherInfo
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Lightweight zero-API-key weather fetcher using IP geolocation + Open-Meteo.
 * Used exclusively inside Bento Control Center and Ambient Screensaver (keeping Home ultra-clean).
 */
class WeatherRepository {
    private var cached: WeatherInfo? = null
    private var fetchedAt: Long = 0L

    suspend fun loadWeather(force: Boolean = false): WeatherInfo? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && cached != null && now - fetchedAt < 30 * 60 * 1000L) {
            return@withContext cached
        }
        val location = detectLocation() ?: return@withContext cached
        val weather = fetchOpenMeteo(location.first, location.second, location.third)
        if (weather != null) {
            cached = weather
            fetchedAt = now
        }
        cached
    }

    private fun detectLocation(): Triple<Double, Double, String>? {
        val text = httpGet("https://ipwho.is/?lang=ru") ?: httpGet("http://ip-api.com/json/?lang=ru") ?: return null
        return runCatching {
            val obj = JSONObject(text)
            val lat = obj.optDouble("latitude", obj.optDouble("lat", Double.NaN))
            val lon = obj.optDouble("longitude", obj.optDouble("lon", Double.NaN))
            val city = obj.optString("city").ifBlank { "Погода" }
            if (lat.isNaN() || lon.isNaN()) null else Triple(lat, lon, city)
        }.getOrNull()
    }

    private fun fetchOpenMeteo(lat: Double, lon: Double, city: String): WeatherInfo? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,is_day&timezone=auto"
        val text = httpGet(url) ?: return null
        return runCatching {
            val current = JSONObject(text).getJSONObject("current")
            val temp = Math.round(current.getDouble("temperature_2m")).toInt()
            val code = current.optInt("weather_code", 0)
            val isNight = current.optInt("is_day", 1) == 0
            WeatherInfo(
                tempCelsius = temp,
                conditionText = weatherDescriptionRu(code),
                weatherCode = code,
                isNight = isNight,
                city = city,
            )
        }.getOrNull()
    }

    private fun httpGet(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("User-Agent", "AetherTV/1.0")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun weatherDescriptionRu(code: Int): String = when (code) {
        0 -> "Ясно"
        1, 2 -> "Малооблачно"
        3 -> "Облачно"
        45, 48 -> "Туман"
        51, 53, 55, 56, 57 -> "Морось"
        61, 63, 65, 66, 67 -> "Дождь"
        71, 73, 75, 77 -> "Снег"
        80, 81, 82 -> "Ливень"
        85, 86 -> "Снегопад"
        95, 96, 99 -> "Гроза"
        else -> "Переменно"
    }
}
