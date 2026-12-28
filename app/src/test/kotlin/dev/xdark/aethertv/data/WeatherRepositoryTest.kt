package dev.xdark.aethertv.data

import dev.xdark.aethertv.model.LauncherPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherRepositoryTest {

    @Test
    fun parseGeocodingResponse_extractsNameRegionCountryAndCoords() {
        val payload = """
            {
              "results": [
                {
                  "name": "Москва",
                  "admin1": "Москва",
                  "country": "Россия",
                  "latitude": 55.75222,
                  "longitude": 37.61556
                },
                {
                  "name": "Казань",
                  "admin1": "Татарстан",
                  "country": "Россия",
                  "latitude": 55.78874,
                  "longitude": 49.12214
                },
                {
                  "name": "BrokenEntry"
                }
              ]
            }
        """.trimIndent()

        val cities = WeatherRepository.parseGeocodingResponse(payload)
        assertEquals(2, cities.size)
        assertEquals("Москва", cities[0].name)
        assertEquals("Россия", cities[0].subtitle)
        assertEquals(55.75222, cities[0].latitude, 0.0001)
        assertEquals("Казань", cities[1].name)
        assertEquals("Татарстан · Россия", cities[1].subtitle)
    }

    @Test
    fun parseGeocodingResponse_handlesEmptyOrInvalidJson() {
        assertTrue(WeatherRepository.parseGeocodingResponse("{}").isEmpty())
        assertTrue(WeatherRepository.parseGeocodingResponse("not json").isEmpty())
    }

    @Test
    fun launcherPrefs_manualWeatherCityRequiresNameAndCoords() {
        assertNull(LauncherPrefs().manualWeatherCity())
        assertNull(LauncherPrefs(weatherCityName = "Москва").manualWeatherCity())
        val city = LauncherPrefs(
            weatherCityName = "Сочи",
            weatherLatitude = 43.5855,
            weatherLongitude = 39.7231,
        ).manualWeatherCity()
        assertEquals("Сочи", city?.name)
        assertEquals(43.5855, city?.latitude ?: 0.0, 0.0001)
    }
}
