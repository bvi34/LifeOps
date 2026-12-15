package com.prep.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class NightBeforeTest {

    private val day = LocalDate.of(2026, 12, 15)
    private val school = ScheduleEntry("s", "mia", "School", 0b0011111, 7 * 60 + 30, 15 * 60 + 15)

    private fun hours(f: Int, wetFrom: Int? = null) = (0..23).map { h ->
        val wet = wetFrom != null && h >= wetFrom
        HourReading(LocalDateTime.of(day, LocalTime.of(h, 0)), f, f, 5, if (wet) 70 else 0, if (wet) "Rain" else "Cloudy")
    }

    private fun mia(lunch: String? = null, events: List<PlanEvent> = emptyList(), health: HealthInfo = HealthInfo()) =
        PersonInput("mia", "Mia", 8 * 12, schedule = school, packedLunch = lunch, events = events, health = health,
            bag = listOf(BagEntry("b1", "Library book", recurring = true)))

    @Test fun everyPersonGetsClothesBagAndLunch() {
        val plan = PrepPlanner.plan(PlanInput(day, hours(40), people = listOf(mia(lunch = "Turkey wrap", events = listOf(PlanEvent("Soccer practice", LocalTime.of(16, 0), LocalTime.of(17, 0)))))))
        val items = NightBefore.build(plan, thaw = listOf("Ground beef"), own = listOf(BagEntry("n1", "Sign reading log", recurring = true)))
        val byKey = items.associateBy { it.key }
        assertEquals("Lay out Mia's clothes", byKey.getValue("clothes:mia").label)
        assertTrue(byKey.getValue("clothes:mia").note!!.startsWith(plan.people.single().outfit!!.top.label))
        val bag = byKey.getValue("bag:mia").note!!
        assertTrue(bag, "Library book" in bag && "Cleats" in bag)
        assertEquals("Turkey wrap", byKey.getValue("lunch:mia").note)
        assertEquals("Move Ground beef to the fridge to thaw", byKey.getValue("thaw:ground beef").label)
        assertEquals("n1", byKey.getValue("own:n1").userItemId)
        assertNull(byKey["rain"])
    }

    @Test fun unplannedLunchAndMedicineAndRain() {
        val meds = HealthInfo(meds = listOf(MedTime("Amoxicillin", LocalTime.of(12, 0))))
        val plan = PrepPlanner.plan(PlanInput(day, hours(50, wetFrom = 6), people = listOf(mia(health = meds))))
        val byKey = NightBefore.build(plan).associateBy { it.key }
        assertEquals("Nothing planned yet", byKey.getValue("lunch:mia").note)
        assertEquals("Amoxicillin 12 PM dose", byKey.getValue("meds:mia").note)
        assertEquals("Wet when Mia leaves", byKey.getValue("rain").note)
        // Medicine is set out, not packed twice.
        assertTrue(byKey.getValue("bag:mia").note!!.contains("Amoxicillin").not())
    }
}
