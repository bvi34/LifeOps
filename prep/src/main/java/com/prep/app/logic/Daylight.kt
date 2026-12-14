package com.prep.app.logic

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Sunrise and sunset, worked out on the phone with NOAA's solar equations — no network, no key,
 * accurate to a minute or two, which is far finer than "is it dark when they leave".
 */
object SunTimes {

    data class Sun(val sunrise: LocalTime, val sunset: LocalTime)

    /** Null in polar day or night, when the sun does not cross the horizon at all. */
    fun of(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId): Sun? {
        val gamma = 2 * PI / 365.0 * (date.dayOfYear - 1)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
            0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
        val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) - 0.006758 * cos(2 * gamma) +
            0.000907 * sin(2 * gamma) - 0.002697 * cos(3 * gamma) + 0.00148 * sin(3 * gamma)
        val lat = Math.toRadians(latitude)
        // 90.833°: the sun's centre below the horizon at visible sunrise (refraction + its radius).
        val cosHa = cos(Math.toRadians(90.833)) / (cos(lat) * cos(decl)) - tan(lat) * tan(decl)
        if (cosHa < -1.0 || cosHa > 1.0) return null
        val ha = Math.toDegrees(acos(cosHa))
        val riseUtc = 720 - 4 * (longitude + ha) - eqTime
        val setUtc = 720 - 4 * (longitude - ha) - eqTime
        fun local(minutesUtc: Double): LocalTime =
            date.atStartOfDay(ZoneOffset.UTC).plusSeconds((minutesUtc * 60).toLong())
                .withZoneSameInstant(zone).toLocalTime().withSecond(0).withNano(0)
        return Sun(local(riseUtc), local(setUtc))
    }
}

/**
 * Is somebody out in the dark? Before sunrise on the way out, or after sunset on the way back —
 * the walk to the bus in December, the drive home from practice. Gives the line the checklist
 * shows, or null when the whole trip is in daylight.
 */
object Daylight {

    fun darkNote(sun: SunTimes.Sun?, leave: LocalTime, back: LocalTime): String? {
        sun ?: return null
        val darkOut = leave.isBefore(sun.sunrise)
        val darkBack = back.isAfter(sun.sunset)
        return when {
            darkOut && darkBack -> "Dark at both ends — sunrise ${clock(sun.sunrise)}, sunset ${clock(sun.sunset)}"
            darkOut -> "Dark when they leave — sunrise ${clock(sun.sunrise)}"
            darkBack -> "Dark on the way back — sunset ${clock(sun.sunset)}"
            else -> null
        }
    }

    /** Minute precision: "7:24 AM", because "7 AM" is the wrong answer to "is it light yet". */
    fun clock(t: LocalTime): String = t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US))
}

/**
 * Whether it is raining at the two moments that matter — leaving and coming back — rather than
 * "60% today". The difference is whether the rain gear is worn out the door or packed for later.
 */
object RainTiming {

    fun describe(hours: List<HourReading>, date: LocalDate, leave: LocalTime, back: LocalTime): String? {
        fun pctAt(t: LocalTime): Int =
            hours.firstOrNull { it.start.toLocalDate() == date && it.start.hour == t.hour }?.precipPct ?: 0
        val between = hours.filter {
            it.start.toLocalDate() == date && it.start.hour > leave.hour && it.start.hour < back.hour
        }
        val wetOut = pctAt(leave) >= DayConditions.WET_PCT
        val wetBack = pctAt(back) >= DayConditions.WET_PCT
        val wetMiddle = between.firstOrNull { (it.precipPct ?: 0) >= DayConditions.WET_PCT }
        val out = Daylight.clock(leave)
        val home = Daylight.clock(back)
        return when {
            wetOut && wetBack -> "Rain likely at $out and at $home"
            wetOut -> "Rain likely at $out, drier by $home"
            wetBack -> "Dry at $out, rain likely by $home — pack the rain gear"
            wetMiddle != null -> "Rain midday (from ${OutfitAdvisor.clock(wetMiddle.start.toLocalTime())}) — dry at $out and $home"
            else -> null
        }
    }
}
