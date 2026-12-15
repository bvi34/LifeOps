package com.lifeops.app.util

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.lifeops.app.data.model.ForecastPeriod
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * The UV index, which the NWS forecast product does not carry.
 *
 * `CurrentConditions.uvIndex` and the snapshot column behind it were added with a note that "a
 * later phase can layer a UV source in" — and until now nothing ever did, so every reading had a
 * null in it and every UV rule downstream (the outdoor score, people's UV ceilings, Prep's
 * sunscreen) quietly skipped. Open-Meteo is that source: free, keyless, hourly, global, and
 * answering in the location's own local time when asked for `timezone=auto`, which is the same
 * clock NWS writes its period starts in.
 *
 * Pure: parse and merge only. The HTTP lives in `NwsClient`, which treats a UV failure as "no UV
 * this time" and never as a failed refresh.
 */
object OpenMeteoUv {

    data class Uv(
        /** Local hour → UV index (Open-Meteo reports a decimal; the models carry whole numbers). */
        val hourly: Map<LocalDateTime, Int>,
        /** Local date → that day's maximum UV index. */
        val dailyMax: Map<LocalDate, Int>
    )

    private data class Response(
        val hourly: Hourly? = null,
        val daily: Daily? = null
    )

    private data class Hourly(
        val time: List<String>? = null,
        @SerializedName("uv_index") val uvIndex: List<Double?>? = null
    )

    private data class Daily(
        val time: List<String>? = null,
        @SerializedName("uv_index_max") val uvIndexMax: List<Double?>? = null
    )

    private val gson = Gson()

    fun url(latitude: Double, longitude: Double, baseUrl: String = "https://api.open-meteo.com"): String =
        String.format(
            java.util.Locale.US,
            "%s/v1/forecast?latitude=%.4f&longitude=%.4f&hourly=uv_index&daily=uv_index_max&timezone=auto&forecast_days=7",
            baseUrl, latitude, longitude
        )

    /** Parse a forecast response; anything malformed is skipped rather than thrown. */
    fun parse(json: String): Uv {
        val response = runCatching { gson.fromJson(json, Response::class.java) }.getOrNull() ?: return Uv(emptyMap(), emptyMap())
        val hourly = buildMap {
            val times = response.hourly?.time.orEmpty()
            val values = response.hourly?.uvIndex.orEmpty()
            times.zip(values).forEach { (t, v) ->
                val at = runCatching { LocalDateTime.parse(t) }.getOrNull() ?: return@forEach
                if (v != null) put(at.truncatedTo(ChronoUnit.HOURS), v.roundToInt().coerceAtLeast(0))
            }
        }
        val daily = buildMap {
            val times = response.daily?.time.orEmpty()
            val values = response.daily?.uvIndexMax.orEmpty()
            times.zip(values).forEach { (t, v) ->
                val on = runCatching { LocalDate.parse(t) }.getOrNull() ?: return@forEach
                if (v != null) put(on, v.roundToInt().coerceAtLeast(0))
            }
        }
        return Uv(hourly, daily)
    }

    /** Stamp each hourly period with the UV for the local hour it starts in. */
    fun mergeHourly(periods: List<ForecastPeriod>, uv: Uv): List<ForecastPeriod> =
        periods.map { p ->
            val at = localStart(p) ?: return@map p
            uv.hourly[at.truncatedTo(ChronoUnit.HOURS)]?.let { p.copy(uvIndex = it) } ?: p
        }

    /** Stamp each *daytime* day/night period with its date's maximum; nights stay null. */
    fun mergeDaily(periods: List<ForecastPeriod>, uv: Uv): List<ForecastPeriod> =
        periods.map { p ->
            if (!p.isDaytime) return@map p
            val on = localStart(p)?.toLocalDate() ?: return@map p
            uv.dailyMax[on]?.let { p.copy(uvIndex = it) } ?: p
        }

    private fun localStart(p: ForecastPeriod): LocalDateTime? =
        runCatching { OffsetDateTime.parse(p.startTime).toLocalDateTime() }.getOrNull()
}
