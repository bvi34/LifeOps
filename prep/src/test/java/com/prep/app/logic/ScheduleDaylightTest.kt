package com.prep.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

class ScheduleDaylightTest {

    private val monday = LocalDate.of(2026, 12, 14)
    private val weekdays = 0b0011111

    private fun school(personId: String = "kid", lunch: Boolean = false) =
        ScheduleEntry("s1", personId, "School", weekdays, 7 * 60 + 30, 15 * 60 + 15, lunch)

    private fun hours(date: LocalDate, wetFrom: Int? = null, wetUntil: Int = 24, f: Int = 45) = (0..23).map { h ->
        val wet = wetFrom != null && h in wetFrom until wetUntil
        HourReading(LocalDateTime.of(date, LocalTime.of(h, 0)), f, f, 5, if (wet) 70 else 5, if (wet) "Rain" else "Cloudy")
    }

    private fun near(expected: LocalTime, actual: LocalTime) =
        assertTrue("expected ~$expected, got $actual", abs(expected.toSecondOfDay() - actual.toSecondOfDay()) <= 3 * 60)

    @Test fun sunTimesMatchNoaaForWashington() {
        val zone = ZoneId.of("America/New_York")
        val june = SunTimes.of(LocalDate.of(2026, 6, 21), 38.8951, -77.0364, zone)!!
        near(LocalTime.of(5, 43), june.sunrise)
        near(LocalTime.of(20, 37), june.sunset)
        val dec = SunTimes.of(LocalDate.of(2026, 12, 21), 38.8951, -77.0364, zone)!!
        near(LocalTime.of(7, 23), dec.sunrise)
        near(LocalTime.of(16, 49), dec.sunset)
    }

    @Test fun polarNightHasNoSun() {
        assertNull(SunTimes.of(LocalDate.of(2026, 12, 21), 78.2, 15.6, ZoneId.of("Arctic/Longyearbyen")))
    }

    @Test fun darkNoteAtEitherEnd() {
        val sun = SunTimes.Sun(LocalTime.of(7, 20), LocalTime.of(16, 50))
        assertTrue(Daylight.darkNote(sun, LocalTime.of(7, 0), LocalTime.of(15, 0))!!.startsWith("Dark when they leave"))
        assertTrue(Daylight.darkNote(sun, LocalTime.of(8, 0), LocalTime.of(18, 0))!!.startsWith("Dark on the way back"))
        assertTrue(Daylight.darkNote(sun, LocalTime.of(6, 30), LocalTime.of(18, 0))!!.startsWith("Dark at both ends"))
        assertNull(Daylight.darkNote(sun, LocalTime.of(8, 0), LocalTime.of(15, 0)))
    }

    @Test fun rainTimingSaysWhichEnd() {
        val out = LocalTime.of(7, 30); val back = LocalTime.of(15, 15)
        assertEquals("Dry at 7:30 AM, rain likely by 3:15 PM — pack the rain gear", RainTiming.describe(hours(monday, wetFrom = 13), monday, out, back))
        assertTrue(RainTiming.describe(hours(monday, wetFrom = 6, wetUntil = 9), monday, out, back)!!.startsWith("Rain likely at 7:30 AM, drier"))
        assertTrue(RainTiming.describe(hours(monday, wetFrom = 11, wetUntil = 13), monday, out, back)!!.startsWith("Rain midday (from 11 AM)"))
        assertNull(RainTiming.describe(hours(monday), monday, out, back))
    }

    @Test fun offTitlesMatchWholeWords() {
        assertTrue(Schedules.isOffTitle("No School - Teacher Workday"))
        assertTrue(Schedules.isOffTitle("Snow day!"))
        assertTrue(Schedules.isOffTitle("Winter Break"))
        assertFalse(Schedules.isOffTitle("Breakfast with grandma"))
        assertFalse(Schedules.isOffTitle("School concert"))
        assertFalse(Schedules.isOffTitle("Holiday party"))
        assertTrue(Schedules.isOffTitle("Federal holiday"))
    }

    @Test fun offReasonPrefersHouseholdDaysOff() {
        val breakAll = DayOff("d", null, monday.minusDays(1), monday.plusDays(5), "Winter break")
        assertEquals("Winter break", Schedules.offReason(listOf(breakAll), "kid", monday, emptyList()))
        val someoneElse = DayOff("d2", "other", monday, monday, "Sick day")
        assertNull(Schedules.offReason(listOf(someoneElse), "kid", monday, listOf("Soccer")))
        assertEquals("Snow day", Schedules.offReason(emptyList(), "kid", monday, listOf("Snow day")))
    }

    @Test fun scheduleAppliesOnItsDaysAndShapesTheWindow() {
        val s = school()
        assertTrue(s.appliesOn(monday))
        assertFalse(s.appliesOn(monday.plusDays(5))) // Saturday
        assertEquals(7 until 16, Schedules.window(s, emptyList()))
        assertEquals(7 until 18, Schedules.window(s, listOf(PlanEvent("Soccer practice", LocalTime.of(16, 0), LocalTime.of(17, 30)))))
        assertEquals(DayConditions.DEFAULT_WINDOW, Schedules.window(null, emptyList()))
    }

    private fun kid(schedule: ScheduleEntry? = school(), off: String? = null, lunch: String? = null, bag: List<BagEntry> = emptyList()) =
        PersonInput("kid", "Mia", 8 * 12, schedule = schedule, offLabel = off, packedLunch = lunch, bag = bag)

    @Test fun plannerAddsLunchDarkAndRain() {
        val sun = SunTimes.Sun(LocalTime.of(7, 40), LocalTime.of(16, 50))
        val p = PrepPlanner.plan(PlanInput(monday, hours(monday, wetFrom = 13), people = listOf(kid()), sun = sun)).people.single()
        assertEquals("School", p.schedule?.label)
        assertEquals(listOf("Packed lunch"), p.checklist.filter { it.kind == CheckKind.FOOD }.map { it.label })
        assertTrue(p.checklist.any { it.label == "Bright or reflective jacket" })
        assertTrue(p.timing.any { it.contains("pack the rain gear") })
        assertTrue(p.timing.any { it.startsWith("Dark when they leave") })
    }

    @Test fun plannedLunchIsNamedAndProvidedLunchIsSkipped() {
        val named = PrepPlanner.plan(PlanInput(monday, hours(monday), people = listOf(kid(lunch = "Turkey wrap")))).people.single()
        assertEquals("Packed lunch: Turkey wrap", named.checklist.single { it.kind == CheckKind.FOOD }.label)
        val hot = PrepPlanner.plan(PlanInput(monday, hours(monday), people = listOf(kid(schedule = school(lunch = true))))).people.single()
        assertTrue(hot.checklist.none { it.kind == CheckKind.FOOD })
    }

    @Test fun offDaySetsTheScheduleAside() {
        val bag = listOf(BagEntry("b1", "Library book", recurring = true), BagEntry("b2", "Cookies", recurring = false))
        val p = PrepPlanner.plan(PlanInput(monday, hours(monday), people = listOf(kid(off = "Snow day", bag = bag)))).people.single()
        assertNull(p.schedule)
        assertEquals("Snow day", p.offLabel)
        assertEquals("Home day — Snow day", p.advice.first())
        assertTrue(p.checklist.none { it.kind == CheckKind.FOOD })
        assertEquals(listOf("Cookies"), p.checklist.filter { it.kind == CheckKind.BAG }.map { it.label })
        assertEquals(DayConditions.DEFAULT_WINDOW, p.window)
    }
}
