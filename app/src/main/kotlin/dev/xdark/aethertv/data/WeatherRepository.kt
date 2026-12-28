package dev.xdark.aethertv.data

import dev.xdark.aethertv.model.WeatherCityCandidate
import dev.xdark.aethertv.model.WeatherInfo
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject

/**
 * Lightweight zero-API-key weather fetcher using manual city or IP geolocation + Open-Meteo.
 * Used exclusively inside Bento Control Center and Ambient Screensaver (keeping Home ultra-clean).
 */
class WeatherRepository {
    @Volatile
    private var cached: WeatherInfo? = null
    @Volatile
    private var fetchedAt: Long = 0L
    @Volatile
    private var cachedKey: String = ""

    suspend fun loadWeather(
        force: Boolean = false,
        manualCity: WeatherCityCandidate? = null,
    ): WeatherInfo? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val key = if (manualCity != null) {
            "manual:${manualCity.name}:${manualCity.latitude}:${manualCity.longitude}"
        } else {
            "auto"
        }
        val snap = cached
        if (!force && snap != null && cachedKey == key && now - fetchedAt < 30 * 60 * 1000L) {
            return@withContext snap
        }
        val location = if (manualCity != null) {
            Triple(manualCity.latitude, manualCity.longitude, manualCity.name)
        } else {
            detectLocation() ?: return@withContext if (cachedKey == key) cached else null
        }
        val weather = fetchOpenMeteo(location.first, location.second, location.third)
        if (weather != null) {
            cached = weather
            cachedKey = key
            fetchedAt = now
            return@withContext weather
        }
        if (cachedKey == key) cached else null
    }

    suspend fun searchCities(query: String): List<WeatherCityCandidate> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrNull() ?: return@withContext emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=8&language=ru&format=json"
        val text = httpGet(url) ?: return@withContext emptyList()
        parseGeocodingResponse(text)
    }

    private fun detectLocation(): Triple<Double, Double, String>? {
        val providers = listOf("https://ipwho.is/?lang=ru", "http://ip-api.com/json/?lang=ru")
        for (url in providers) {
            val text = httpGet(url) ?: continue
            val parsed = runCatching {
                val obj = JSONObject(text)
                if (obj.has("success") && !obj.optBoolean("success", true)) return@runCatching null
                val lat = obj.optDouble("latitude", obj.optDouble("lat", Double.NaN))
                val lon = obj.optDouble("longitude", obj.optDouble("lon", Double.NaN))
                val city = if (obj.isNull("city")) "Погода" else obj.optString("city").ifBlank { "Погода" }
                if (lat.isNaN() || lon.isNaN()) null else Triple(lat, lon, city)
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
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

    companion object {
        val popularCities: List<WeatherCityCandidate> = listOf(
            WeatherCityCandidate("Москва", "Россия", 55.7558, 37.6173),
            WeatherCityCandidate("Санкт-Петербург", "Россия", 59.9343, 30.3351),
            WeatherCityCandidate("Казань", "Татарстан · Россия", 55.7961, 49.1064),
            WeatherCityCandidate("Екатеринбург", "Свердловская обл. · Россия", 56.8389, 60.6057),
            WeatherCityCandidate("Новосибирск", "Россия", 55.0084, 82.9357),
            WeatherCityCandidate("Краснодар", "Россия", 45.0355, 38.9753),
            WeatherCityCandidate("Сочи", "Краснодарский край · Россия", 43.5855, 39.7231),
            WeatherCityCandidate("Нижний Новгород", "Россия", 56.2965, 43.9361),
            WeatherCityCandidate("Самара", "Россия", 53.1959, 50.1002),
            WeatherCityCandidate("Ростов-на-Дону", "Россия", 47.2357, 39.7015),
            WeatherCityCandidate("Уфа", "Башкортостан · Россия", 54.7388, 55.9721),
            WeatherCityCandidate("Красноярск", "Россия", 56.0153, 92.8932),
            WeatherCityCandidate("Воронеж", "Россия", 51.6720, 39.1843),
            WeatherCityCandidate("Пермь", "Россия", 58.0105, 56.2502),
            WeatherCityCandidate("Владивосток", "Приморский край · Россия", 43.1155, 131.8855),
            WeatherCityCandidate("Калининград", "Россия", 54.7104, 20.4522),
            WeatherCityCandidate("Минск", "Беларусь", 53.9006, 27.5590),
            WeatherCityCandidate("Алматы", "Казахстан", 43.2389, 76.8897),
            WeatherCityCandidate("Астана", "Казахстан", 51.1694, 71.4491),
            WeatherCityCandidate("Ташкент", "Узбекистан", 41.2995, 69.2401),
            WeatherCityCandidate("Тбилиси", "Грузия", 41.7151, 44.8271),
            WeatherCityCandidate("Ереван", "Армения", 40.1872, 44.5152),
            WeatherCityCandidate("Дубай", "ОАЭ", 25.2048, 55.2708),
        )

        internal fun parseGeocodingResponse(jsonText: String): List<WeatherCityCandidate> = runCatching {
            val root = Json.parseToJsonElement(jsonText).jsonObject
            val arr = root["results"]?.jsonArray ?: return@runCatching emptyList()
            buildList {
                for (el in arr) {
                    val item = runCatching { el.jsonObject }.getOrNull() ?: continue
                    val name = item["name"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val lat = item["latitude"]?.jsonPrimitive?.doubleOrNull
                    val lon = item["longitude"]?.jsonPrimitive?.doubleOrNull
                    if (name.isEmpty() || lat == null || lon == null) continue
                    val admin1 = item["admin1"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val country = item["country"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val parts = buildList {
                        if (admin1.isNotEmpty() && !admin1.equals(name, ignoreCase = true)) add(admin1)
                        if (country.isNotEmpty() && !country.equals(admin1, ignoreCase = true)) add(country)
                    }
                    add(
                        WeatherCityCandidate(
                            name = name,
                            subtitle = parts.joinToString(" · "),
                            latitude = lat,
                            longitude = lon,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
