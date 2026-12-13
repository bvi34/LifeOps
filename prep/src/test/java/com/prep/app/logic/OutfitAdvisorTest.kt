package com.prep.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OutfitAdvisorTest {

    private val day = LocalDate.of(2026, 12, 14)

    /** A day that feels [low] at 7 AM, climbs to [high] by 3 PM, with [pct]% of [forecast]. */
    private fun conditions(
        low: Int,
        high: Int = low,
        pct: Int = 0,
        forecast: String = "Partly Cloudy",
        wind: Int = 5
    ): DayConditions {
        val hours = (7 until 19).map { h ->
            val f = when {
                h <= 7 -> low
                h >= 15 -> high
                else -> low + (high - low) * (h - 7) / 8
            }
            HourReading(
                start = LocalDateTime.of(day, java.time.LocalTime.of(h, 0)),
                temperatureF = f,
                feelsLikeF = f,
                windMph = wind,
                precipPct = if (h >= 14) pct else 0,
                forecast = if (h >= 14) forecast else "Partly Cloudy"
            )
        }
        return DayConditions.from(hours, day)!!
    }

    private val adult = Wearer(months = 35 * 12)
    private val toddler = Wearer(months = 20)
    private val baby = Wearer(months = 4)
    private val grandparent = Wearer(months = 72 * 12)

    @Test
    fun `the coldest moment of the day picks the outer layer`() {
        assertEquals(Layer.T_SHIRT, OutfitAdvisor.dress(conditions(78), adult).top)
        assertEquals(Layer.LONG_SLEEVE, OutfitAdvisor.dress(conditions(65), adult).top)
        assertEquals(Layer.SWEATER, OutfitAdvisor.dress(conditions(56), adult).top)
        assertEquals(Layer.LIGHT_JACKET, OutfitAdvisor.dress(conditions(48), adult).top)
        assertEquals(Layer.JACKET, OutfitAdvisor.dress(conditions(38), adult).top)
        assertEquals(Layer.WINTER_COAT, OutfitAdvisor.dress(conditions(25), adult).top)
        assertEquals(Layer.HEAVY_COAT, OutfitAdvisor.dress(conditions(5), adult).top)
    }

    @Test
    fun `the same morning dresses a baby a layer warmer than a parent`() {
        val morning = conditions(50)
        assertEquals(Layer.LIGHT_JACKET, OutfitAdvisor.dress(morning, adult).top)
        assertEquals(Layer.JACKET, OutfitAdvisor.dress(morning, baby).top)
        assertTrue(Extra.BLANKET in OutfitAdvisor.dress(morning, baby).extras)
    }

    @Test
    fun `older adults and people who run cold are dressed warmer, people who run warm lighter`() {
        val morning = conditions(46)
        assertEquals(Layer.LIGHT_JACKET, OutfitAdvisor.dress(morning, adult).top)
        assertEquals(Layer.JACKET, OutfitAdvisor.dress(morning, grandparent).top)
        assertEquals(Layer.JACKET, OutfitAdvisor.dress(morning, adult.copy(tolerance = Tolerance.RUNS_COLD)).top)
        assertEquals(Layer.SWEATER, OutfitAdvisor.dress(conditions(52), adult.copy(tolerance = Tolerance.RUNS_WARM)).top)
    }

    @Test
    fun `cold brings hat, gloves, scarf and a base layer in that order of severity`() {
        assertFalse(Extra.HAT_GLOVES in OutfitAdvisor.dress(conditions(45), adult).extras)
        assertTrue(Extra.HAT_GLOVES in OutfitAdvisor.dress(conditions(38), adult).extras)
        assertFalse(Extra.SCARF in OutfitAdvisor.dress(conditions(30), adult).extras)
        assertTrue(Extra.SCARF in OutfitAdvisor.dress(conditions(20), adult).extras)
        assertTrue(Extra.THERMALS in OutfitAdvisor.dress(conditions(5), adult).extras)
    }

    @Test
    fun `a wet afternoon puts adults under an umbrella and children in rain boots`() {
        val wet = conditions(52, 58, pct = 70, forecast = "Rain Showers")
        val grown = OutfitAdvisor.dress(wet, adult)
        assertTrue(Extra.RAIN_JACKET in grown.extras)
        assertTrue(Extra.UMBRELLA in grown.extras)
        assertTrue(grown.reasons.any { "70% chance of rain from 2 PM" in it })

        val small = OutfitAdvisor.dress(wet, toddler)
        assertTrue(Extra.RAIN_BOOTS in small.extras)
        assertFalse(Extra.UMBRELLA in small.extras)

        assertTrue(Extra.RAIN_COVER in OutfitAdvisor.dress(wet, baby).extras)
    }

    @Test
    fun `a slight chance is an umbrella just in case, and no chance is nothing`() {
        val maybe = OutfitAdvisor.dress(conditions(60, pct = 30, forecast = "Chance Rain"), adult)
        assertEquals(listOf(Extra.UMBRELLA), maybe.extras)
        val dry = OutfitAdvisor.dress(conditions(60, pct = 10, forecast = "Slight Chance Rain"), adult)
        assertFalse(Extra.UMBRELLA in dry.extras)
    }

    @Test
    fun `snow puts small children in snow pants and everyone who walks in boots`() {
        val snow = conditions(24, 30, pct = 80, forecast = "Snow Showers")
        assertEquals(Precip.SNOW, snow.precip)
        val kid = OutfitAdvisor.dress(snow, Wearer(months = 6 * 12))
        assertEquals(Bottoms.SNOW_PANTS, kid.bottoms)
        assertTrue(Extra.SNOW_BOOTS in kid.extras)
        assertFalse(Extra.RAIN_BOOTS in kid.extras)
        assertEquals(Bottoms.PANTS, OutfitAdvisor.dress(snow, adult).bottoms)
        assertFalse(Extra.SNOW_BOOTS in OutfitAdvisor.dress(snow, baby).extras)
    }

    @Test
    fun `a wintry mix warns older adults about their footing`() {
        val ice = conditions(30, 34, pct = 60, forecast = "Rain And Snow")
        assertEquals(Precip.MIX, ice.precip)
        assertTrue(Extra.GRIPPY_SHOES in OutfitAdvisor.dress(ice, grandparent).extras)
        assertFalse(Extra.GRIPPY_SHOES in OutfitAdvisor.dress(ice, adult).extras)
    }

    @Test
    fun `babies and toddlers in winter coats get the car seat warning`() {
        val cold = conditions(28)
        assertTrue(Extra.CAR_SEAT in OutfitAdvisor.dress(cold, baby).extras)
        assertTrue(Extra.CAR_SEAT in OutfitAdvisor.dress(cold, toddler).extras)
        assertFalse(Extra.CAR_SEAT in OutfitAdvisor.dress(cold, adult).extras)
    }

    @Test
    fun `a big swing from morning to afternoon says layers`() {
        val swing = OutfitAdvisor.dress(conditions(40, 66), adult)
        assertEquals(Layer.JACKET, swing.top)
        assertTrue(Extra.LAYERS in swing.extras)
        assertTrue(swing.reasons.any { "Warms to 66° by 3 PM" in it })
        assertFalse(Extra.LAYERS in OutfitAdvisor.dress(conditions(40, 50), adult).extras)
    }

    @Test
    fun `hot sunny days are shorts and sunscreen, but never sunscreen on a young baby`() {
        val hot = conditions(74, 92, forecast = "Sunny")
        val grown = OutfitAdvisor.dress(hot, adult)
        assertEquals(Layer.T_SHIRT, grown.top)
        assertEquals(Bottoms.SHORTS, grown.bottoms)
        assertTrue(Extra.SUNSCREEN in grown.extras)
        assertTrue(Extra.WATER in grown.extras)

        val young = OutfitAdvisor.dress(hot, baby)
        assertFalse(Extra.SUNSCREEN in young.extras)
        assertTrue(Extra.SHADE in young.extras)
        assertTrue(Extra.SUN_HAT in young.extras)

        val older = OutfitAdvisor.dress(hot, Wearer(months = 9))
        assertTrue(Extra.SUNSCREEN in older.extras)
        assertTrue(Extra.SUN_HAT in older.extras)
        assertEquals(Bottoms.PANTS, older.bottoms)
    }

    @Test
    fun `no birth date dresses as an adult and says so`() {
        val unknown = OutfitAdvisor.dress(conditions(48), Wearer(months = null))
        assertEquals(Layer.LIGHT_JACKET, unknown.top)
        assertTrue(unknown.reasons.any { "No birth date" in it })
    }

    @Test
    fun `extras are listed in a stable order`() {
        val extras = OutfitAdvisor.dress(conditions(20, 40, pct = 70, forecast = "Rain"), toddler).extras
        assertEquals(extras.sortedBy { it.ordinal }, extras)
    }
}

class DayConditionsTest {

    private val day = LocalDate.of(2026, 12, 14)

    private fun hour(h: Int, f: Int, feels: Int = f, pct: Int? = 0, text: String = "Cloudy", on: LocalDate = day) =
        HourReading(LocalDateTime.of(on, java.time.LocalTime.of(h, 0)), f, feels, 10, pct, text)

    @Test
    fun `only hours in the window on that date count`() {
        val hours = listOf(
            hour(3, 10), // before the window — the overnight low nobody is out in
            hour(7, 30), hour(12, 40), hour(18, 35),
            hour(21, 20), // after it
            hour(8, 0, on = day.plusDays(1)) // tomorrow
        )
        val c = DayConditions.from(hours, day)!!
        assertEquals(30, c.lowFeelsF)
        assertEquals(40, c.highFeelsF)
        assertEquals(3, c.hoursCovered)
    }

    @Test
    fun `feels-like drives the low, air temperature is kept alongside`() {
        val c = DayConditions.from(listOf(hour(7, 34, feels = 26), hour(13, 45)), day)!!
        assertEquals(26, c.lowFeelsF)
        assertEquals(34, c.lowAirF)
    }

    @Test
    fun `a date the forecast does not reach is null rather than a guess`() {
        assertNull(DayConditions.from(listOf(hour(9, 50)), day.plusDays(3)))
    }

    @Test
    fun `what falls is read from the words`() {
        assertEquals(Precip.SNOW, DayConditions.kindOf(listOf("Snow Showers Likely")))
        assertEquals(Precip.RAIN, DayConditions.kindOf(listOf("Chance Showers And Thunderstorms")))
        assertEquals(Precip.MIX, DayConditions.kindOf(listOf("Freezing Rain")))
        assertEquals(Precip.MIX, DayConditions.kindOf(listOf("Rain", "Snow")))
        assertEquals(Precip.NONE, DayConditions.kindOf(listOf("Mostly Sunny")))
    }

    @Test
    fun `the first wet hour is when the rain starts`() {
        val c = DayConditions.from(
            listOf(hour(7, 50, pct = 10), hour(11, 52, pct = 45, text = "Rain"), hour(15, 55, pct = 80, text = "Rain")),
            day
        )!!
        assertEquals(java.time.LocalTime.of(11, 0), c.wetFrom)
        assertEquals(80, c.maxPrecipPct)
        assertEquals(Precip.RAIN, c.precip)
        assertEquals("Feels 50° at 7 AM → 55° by 3 PM · 80% rain from 11 AM", c.summary())
    }

    @Test
    fun `daily fallback rows with no percentage still count their words`() {
        val c = DayConditions.from(listOf(hour(7, 30, pct = null, text = "Snow Likely"), hour(15, 34, pct = null, text = "Snow Likely")), day)!!
        assertEquals(Precip.SNOW, c.precip)
    }
}

class AgesTest {

    @Test
    fun `bands follow the birth date`() {
        val today = LocalDate.of(2026, 12, 13)
        assertEquals(AgeBand.INFANT, AgeBand.forMonths(Ages.monthsOn("2026-08-01", today)))
        assertEquals(AgeBand.TODDLER, AgeBand.forMonths(Ages.monthsOn("2025-06-01", today)))
        assertEquals(AgeBand.CHILD, AgeBand.forMonths(Ages.monthsOn("2019-01-01", today)))
        assertEquals(AgeBand.TEEN, AgeBand.forMonths(Ages.monthsOn("2011-01-01", today)))
        assertEquals(AgeBand.ADULT, AgeBand.forMonths(Ages.monthsOn("1990-05-05", today)))
        assertEquals(AgeBand.SENIOR, AgeBand.forMonths(Ages.monthsOn("1950-05-05", today)))
        assertEquals(AgeBand.UNKNOWN, AgeBand.forMonths(Ages.monthsOn(null, today)))
        assertEquals(AgeBand.UNKNOWN, AgeBand.forMonths(Ages.monthsOn("not a date", today)))
        assertEquals(AgeBand.UNKNOWN, AgeBand.forMonths(Ages.monthsOn("2027-01-01", today)))
    }

    @Test
    fun `ages read in months for the very young and years after`() {
        assertEquals("4 mo", Ages.describe(4))
        assertEquals("7 yr", Ages.describe(7 * 12 + 3))
        assertNull(Ages.describe(null))
    }

    @Test
    fun `tolerance round-trips through its key and defaults to normal`() {
        Tolerance.entries.forEach { assertEquals(it, Tolerance.fromKey(it.key)) }
        assertEquals(Tolerance.NORMAL, Tolerance.fromKey(null))
    }
}
