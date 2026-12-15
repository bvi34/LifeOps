package com.lifeops.app.util

import com.lifeops.app.data.model.ForecastPeriod
import com.lifeops.app.data.model.Wind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OpenMeteoUvTest {

    private val json = """
        {"latitude":39.0,"longitude":-77.0,"timezone":"America/New_York",
         "hourly":{"time":["2026-06-14T12:00","2026-06-14T13:00","2026-06-14T14:00"],
                   "uv_index":[6.85,7.2,null]},
         "daily":{"time":["2026-06-14","2026-06-15"],"uv_index_max":[7.55,3.1]}}
    """.trimIndent()

    private fun period(start: String, daytime: Boolean = true) = ForecastPeriod(
        name = "",
        startTime = start,
        endTime = start,
        isDaytime = daytime,
        temperatureF = 80,
        wind = Wind(5),
        precipitationProbabilityPct = 0,
        shortForecast = "Sunny"
    )

    @Test
    fun `parses hourly and daily values, rounding and skipping nulls`() {
        val uv = OpenMeteoUv.parse(json)
        assertEquals(7, uv.hourly[LocalDateTime.of(2026, 6, 14, 12, 0)])
        assertEquals(7, uv.hourly[LocalDateTime.of(2026, 6, 14, 13, 0)])
        assertTrue(LocalDateTime.of(2026, 6, 14, 14, 0) !in uv.hourly)
        assertEquals(8, uv.dailyMax[LocalDate.of(2026, 6, 14)])
        assertEquals(3, uv.dailyMax[LocalDate.of(2026, 6, 15)])
    }

    @Test
    fun `garbage is no UV rather than an exception`() {
        val uv = OpenMeteoUv.parse("<html>rate limited</html>")
        assertTrue(uv.hourly.isEmpty() && uv.dailyMax.isEmpty())
    }

    @Test
    fun `hourly periods take the UV of the local hour they start in`() {
        val merged = OpenMeteoUv.mergeHourly(
            listOf(period("2026-06-14T12:00:00-04:00"), period("2026-06-14T14:00:00-04:00")),
            OpenMeteoUv.parse(json)
        )
        assertEquals(7, merged[0].uvIndex)
        assertNull(merged[1].uvIndex)
    }

    @Test
    fun `daytime day periods take the day's maximum and nights stay empty`() {
        val merged = OpenMeteoUv.mergeDaily(
            listOf(period("2026-06-14T06:00:00-04:00"), period("2026-06-14T18:00:00-04:00", daytime = false)),
            OpenMeteoUv.parse(json)
        )
        assertEquals(8, merged[0].uvIndex)
        assertNull(merged[1].uvIndex)
    }

    @Test
    fun `the url asks for local time so hours line up with NWS`() {
        val url = OpenMeteoUv.url(38.88951, -77.03536)
        assertTrue(url.contains("latitude=38.8895&longitude=-77.0354"))
        assertTrue(url.contains("timezone=auto"))
        assertTrue(url.contains("hourly=uv_index"))
    }
}
