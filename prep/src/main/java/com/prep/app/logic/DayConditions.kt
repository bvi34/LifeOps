package com.prep.app.logic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One hour of forecast, already reduced to what dressing cares about. [feelsLikeF] is computed by the
 * caller (LifeOps' WeatherMath — wind chill in the cold, heat index in the heat), so this file stays
 * free of anything that knows where the numbers came from.
 */
data class HourReading(
    val start: LocalDateTime,
    val temperatureF: Int,
    val feelsLikeF: Int,
    val windMph: Int,
    val precipPct: Int?,
    val forecast: String,
    /** UV index for the hour, when the forecast carried one (see LifeOps' `OpenMeteoUv`). */
    val uvIndex: Int? = null
)

enum class Precip { NONE, RAIN, SNOW, MIX }

/**
 * The part of a day somebody is actually outside in, summarised: the coldest it feels and when, the
 * warmest and when, whether anything falls out of the sky and what, and how windy it gets.
 *
 * The *coldest* moment drives the outer layer, because that is the moment the coat has to be on —
 * usually the walk to the car or the bus stop. The warmest drives shorts, sunscreen and the
 * "dress in layers" note.
 */
data class DayConditions(
    val date: LocalDate,
    val lowFeelsF: Int,
    val lowAt: LocalTime,
    val highFeelsF: Int,
    val highAt: LocalTime,
    val lowAirF: Int,
    val highAirF: Int,
    val maxPrecipPct: Int,
    /** First hour in the window that reaches [WET_PCT] — "rain from 2 PM". */
    val wetFrom: LocalTime?,
    val precip: Precip,
    val maxWindMph: Int,
    val sunny: Boolean,
    val hoursCovered: Int,
    /** The day's highest UV in the window, or null when no hour carried one. */
    val maxUv: Int? = null,
    val maxUvAt: LocalTime? = null,
    /** The hours this was summarised over — wider than 7–7 for somebody out early or late. */
    val window: IntRange = DEFAULT_WINDOW
) {
    val swingF: Int get() = highFeelsF - lowFeelsF

    /** The header line: "Feels 31° at 7 AM → 52° by 3 PM · 60% rain from 2 PM · wind to 22 mph". */
    fun summary(): String = buildList {
        add("Feels ${lowFeelsF}° at ${OutfitAdvisor.clock(lowAt)} → ${highFeelsF}° by ${OutfitAdvisor.clock(highAt)}")
        if (maxPrecipPct >= MAYBE_PCT && precip != Precip.NONE) {
            val what = when (precip) {
                Precip.SNOW -> "snow"
                Precip.MIX -> "wintry mix"
                else -> "rain"
            }
            add("$maxPrecipPct% $what" + (wetFrom?.let { " from ${OutfitAdvisor.clock(it)}" } ?: ""))
        }
        if (maxWindMph >= 20) add("wind to $maxWindMph mph")
        if (maxUv != null && maxUv >= 3) add("UV $maxUv" + (maxUvAt?.let { " at ${OutfitAdvisor.clock(it)}" } ?: ""))
    }.joinToString(" · ")

    companion object {
        /** A chance of rain worth planning around rather than merely mentioning. */
        const val WET_PCT = 40

        /** A chance worth tucking an umbrella in the bag for. */
        const val MAYBE_PCT = 25

        /** The default stretch of a day people are out: 7 AM until 7 PM. */
        val DEFAULT_WINDOW: IntRange = 7 until 19

        /**
         * Summarise [hours] for [date], looking only at hours whose start falls in [window]. Null
         * when the forecast does not reach that date — the caller says so rather than inventing a day.
         */
        fun from(
            hours: List<HourReading>,
            date: LocalDate,
            window: IntRange = DEFAULT_WINDOW
        ): DayConditions? {
            val inWindow = hours
                .filter { it.start.toLocalDate() == date && it.start.hour in window }
                .sortedBy { it.start }
            if (inWindow.isEmpty()) return null

            val low = inWindow.minBy { it.feelsLikeF }
            val high = inWindow.maxBy { it.feelsLikeF }
            val maxPct = inWindow.maxOf { it.precipPct ?: 0 }
            val wetFrom = inWindow.firstOrNull { (it.precipPct ?: 0) >= WET_PCT }?.start?.toLocalTime()

            // What falls is read from the hours where something plausibly does. Hours with no
            // percentage at all count if their words say so: the daily fallback has no hourly pct.
            val falling = inWindow.filter { (it.precipPct ?: if (mentionsPrecip(it.forecast)) 100 else 0) >= MAYBE_PCT }
            val precip = if (falling.isEmpty()) Precip.NONE else kindOf(falling.map { it.forecast })

            val sunny = maxPct < 30 && inWindow.any {
                val f = it.forecast.lowercase()
                "sunny" in f || "clear" in f
            }

            val uvPeak = inWindow.filter { it.uvIndex != null }.maxByOrNull { it.uvIndex!! }

            return DayConditions(
                date = date,
                lowFeelsF = low.feelsLikeF,
                lowAt = low.start.toLocalTime(),
                highFeelsF = high.feelsLikeF,
                highAt = high.start.toLocalTime(),
                lowAirF = inWindow.minOf { it.temperatureF },
                highAirF = inWindow.maxOf { it.temperatureF },
                maxPrecipPct = maxPct,
                wetFrom = wetFrom,
                precip = precip,
                maxWindMph = inWindow.maxOf { it.windMph },
                sunny = sunny,
                hoursCovered = inWindow.size,
                maxUv = uvPeak?.uvIndex,
                maxUvAt = uvPeak?.start?.toLocalTime(),
                window = window
            )
        }

        private val SNOW_WORDS = listOf("snow", "flurr", "blizzard")
        private val ICE_WORDS = listOf("sleet", "freezing", "ice", "wintry mix")
        private val RAIN_WORDS = listOf("rain", "shower", "drizzle", "thunder", "storm")

        private fun mentionsPrecip(text: String): Boolean {
            val t = text.lowercase()
            return (SNOW_WORDS + ICE_WORDS + RAIN_WORDS).any { it in t }
        }

        /** Snow and rain in the same day, or anything icy, is a mix — the case boots *and* care. */
        fun kindOf(forecasts: List<String>): Precip {
            // "Snow showers" is snow: the word shower alone must not turn it into a mix.
            val text = forecasts.joinToString(" ").lowercase().replace("snow shower", "snow")
            val snow = SNOW_WORDS.any { it in text }
            val ice = ICE_WORDS.any { it in text }
            val rain = RAIN_WORDS.any { it in text }
            return when {
                ice || (snow && rain) -> Precip.MIX
                snow -> Precip.SNOW
                rain -> Precip.RAIN
                else -> Precip.NONE
            }
        }
    }
}
