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

class PlannerTest {

    private val day = LocalDate.of(2026, 12, 14)

    /** Hours 5 AM to 10 PM: [base]° through the day, [evening]° from 7 PM, with UV [uv] at 1 PM. */
    private fun hours(base: Int, evening: Int = base, uv: Int? = null, pct: Int = 0, text: String = "Cloudy") =
        (5 until 22).map { h ->
            val f = if (h >= 19) evening else base
            HourReading(
                LocalDateTime.of(day, LocalTime.of(h, 0)), f, f, 5, pct, text,
                uvIndex = uv?.let { if (h == 13) it else 1 }
            )
        }

    private fun person(id: String = "p", months: Int? = 30 * 12, events: List<PlanEvent> = emptyList(), health: HealthInfo = HealthInfo(), bag: List<BagEntry> = emptyList(), sunSensitive: Boolean = false) =
        PersonInput(id, id.replaceFirstChar { it.uppercase() }, months, events = events, health = health, bag = bag, sunSensitive = sunSensitive)

    private fun plan(hours: List<HourReading>, vararg people: PersonInput, alerts: List<AlertInfo> = emptyList(), pollen: PollenDay? = null, notBefore: LocalDateTime? = null) =
        PrepPlanner.plan(PlanInput(day, hours, notBefore, alerts, pollen, people.toList()))

    private fun PersonPlan.labels(kind: CheckKind) = checklist.filter { it.kind == kind }.map { it.label }

    @Test
    fun `an evening event stretches the window and the coat follows`() {
        val h = hours(base = 50, evening = 30)
        val homeByDinner = plan(h, person()).people.single()
        val eveningGame = plan(h, person(events = listOf(PlanEvent("Soccer game", LocalTime.of(19, 0), LocalTime.of(20, 30))))).people.single()
        assertEquals(Layer.LIGHT_JACKET, homeByDinner.outfit!!.top)
        assertEquals(Layer.WINTER_COAT, eveningGame.outfit!!.top)
        assertEquals(7 until 21, eveningGame.window)
    }

    @Test
    fun `event titles bring their gear, and a cold sideline brings a warm layer`() {
        val p = plan(hours(48), person(events = listOf(PlanEvent("Mia soccer practice", LocalTime.of(16, 0), LocalTime.of(17, 0)), PlanEvent("Library day")))).people.single()
        val gear = p.labels(CheckKind.GEAR)
        assertTrue(gear.containsAll(listOf("Cleats", "Shin guards", "Water bottle", "Warm layer", "Library books")))
        assertFalse("soccer practice is not gym class", "Gym clothes" in gear)
        assertEquals("Mia soccer practice · 4 PM–5 PM", p.checklist.first { it.label == "Cleats" }.note)
    }

    @Test
    fun `gear words match whole words only`() {
        assertEquals(listOf("Swimsuit", "Towel", "Goggles"), EventGear.gearFor("Swimming lessons"))
        assertTrue(EventGear.gearFor("Carpool to work").isEmpty())
        assertTrue(EventGear.gearFor("Dinner with husband").isEmpty())
        assertEquals(listOf("Gym clothes", "Sneakers"), EventGear.gearFor("PE"))
    }

    @Test
    fun `a cold-weather alert dresses everybody warmer and is shown worst first`() {
        val alerts = listOf(
            AlertInfo("Wind Advisory", 2, null, null, null),
            AlertInfo("Wind Chill Warning", 3, "Dangerous wind chills", day.atStartOfDay(), day.plusDays(1).atTime(12, 0)),
            AlertInfo("Flood Watch", 2, null, day.minusDays(3).atStartOfDay(), day.minusDays(2).atStartOfDay())
        )
        val p = plan(hours(36), person(), alerts = alerts)
        assertEquals(listOf("Wind Chill Warning", "Wind Advisory"), p.alerts.map { it.event })
        val outfit = p.people.single().outfit!!
        assertEquals(Layer.WINTER_COAT, outfit.top)
        assertTrue(outfit.reasons.any { "wind chill warning" in it })
    }

    @Test
    fun `UV drives sunscreen, a hat and sunglasses — earlier for people who burn`() {
        val low = plan(hours(70, uv = 2), person()).people.single()
        assertFalse("Sunscreen" in low.labels(CheckKind.BRING))
        val burns = plan(hours(70, uv = 2), person(sunSensitive = true)).people.single()
        assertTrue(burns.labels(CheckKind.BRING).containsAll(listOf("Sunscreen", "Sun hat")))
        val high = plan(hours(70, uv = 8), person()).people.single()
        assertTrue(high.labels(CheckKind.BRING).containsAll(listOf("Sunscreen", "Sun hat", "Sunglasses")))
        assertTrue(high.outfit!!.reasons.any { it == "UV 8 at 1 PM" })
        val baby = plan(hours(70, uv = 8), person(months = 3)).people.single()
        assertFalse("Sunscreen" in baby.labels(CheckKind.BRING))
        assertTrue(baby.advice.any { "shade" in it })
    }

    @Test
    fun `health puts medicine, inhalers and epinephrine on the list`() {
        val health = HealthInfo(
            meds = listOf(MedTime("Amoxicillin", LocalTime.of(12, 0)), MedTime("Melatonin", LocalTime.of(21, 0))),
            anaphylaxis = true,
            asthma = true,
            pollenAllergy = setOf(PollenType.GRASS)
        )
        val pollen = PollenDay(day, mapOf(PollenType.GRASS to 4, PollenType.TREE to 1))
        val p = plan(hours(60), person(health = health), pollen = pollen).people.single()
        val list = p.checklist.filter { it.kind == CheckKind.HEALTH }
        assertEquals(listOf("Epinephrine auto-injector", "Inhaler", "Allergy medicine", "Amoxicillin"), list.map { it.label })
        assertEquals("Pollen is up", list[1].note)
        assertEquals("Grass pollen high", list[2].note)
        assertEquals("12 PM dose", list[3].note)
    }

    @Test
    fun `low pollen or an unrelated allergy adds nothing`() {
        val pollen = PollenDay(day, mapOf(PollenType.TREE to 5))
        val p = plan(hours(60), person(health = HealthInfo(pollenAllergy = setOf(PollenType.GRASS))), pollen = pollen).people.single()
        assertTrue(p.labels(CheckKind.HEALTH).isEmpty())
    }

    @Test
    fun `an open illness is carried to the card`() {
        val p = plan(hours(60), person(health = HealthInfo(unwell = Unwell("Stomach bug", day.minusDays(1))))).people.single()
        assertEquals("Stomach bug", p.unwell?.title)
    }

    @Test
    fun `the household's bag items come last and keep their ids`() {
        val p = plan(hours(60), person(bag = listOf(BagEntry("b1", "Gym bag", true), BagEntry("b2", "Bake sale money", false)))).people.single()
        assertEquals(listOf("Gym bag", "Bake sale money"), p.labels(CheckKind.BAG))
        assertEquals("b2", p.checklist.last().userItemId)
        assertEquals("Just today", p.checklist.last().note)
    }

    @Test
    fun `advice is kept off the packing list`() {
        val p = plan(hours(28), person(months = 14)).people.single()
        assertFalse(p.checklist.any { it.label == Extra.CAR_SEAT.label })
        assertTrue(p.advice.any { "car seat" in it })
    }

    @Test
    fun `today ignores hours already gone`() {
        val h = (5 until 22).map { hr ->
            val f = if (hr < 10) 30 else 60
            HourReading(LocalDateTime.of(day, LocalTime.of(hr, 0)), f, f, 5, 0, "Sunny")
        }
        val morning = plan(h, person()).people.single()
        val late = plan(h, person(), notBefore = day.atTime(11, 20)).people.single()
        assertEquals(Layer.WINTER_COAT, morning.outfit!!.top)
        assertEquals(Layer.SWEATER, late.outfit!!.top)
    }

    @Test
    fun `a morning change is described in plain words, and no change is silence`() {
        val lastNight = plan(hours(48), person("mia", months = 72)).people.single().signature()
        val wet = plan(hours(48, pct = 80, text = "Rain"), person("mia", months = 72))
        val changes = PrepPlanner.changes(mapOf("mia" to lastNight), wet)
        assertEquals(1, changes.size)
        assertTrue(changes[0], changes[0].startsWith("Mia: "))
        assertTrue(changes[0], "+ rain boots" in changes[0])
        val same = plan(hours(48), person("mia", months = 72))
        assertTrue(PrepPlanner.changes(mapOf("mia" to lastNight), same).isEmpty())
        assertEquals(
            "Sam: winter coat (was jacket), no umbrella",
            PrepPlanner.describeChange("Sam", "JACKET|PANTS|UMBRELLA", "WINTER_COAT|PANTS|")
        )
    }

    @Test
    fun `the notification line names the outfit and what to bring`() {
        val p = plan(hours(28), person("sam")).people.single()
        assertEquals("Sam: winter coat, pants · hat & gloves", PrepPlanner.oneLine(p))
    }
}

class PollenTest {

    private val google = """
        {"regionCode":"US","dailyInfo":[
          {"date":{"year":2026,"month":4,"day":20},
           "pollenTypeInfo":[
             {"code":"GRASS","displayName":"Grass","indexInfo":{"code":"UPI","value":4,"category":"High"}},
             {"code":"TREE","displayName":"Tree","indexInfo":{"code":"UPI","value":2,"category":"Low"}},
             {"code":"WEED","displayName":"Weed","inSeason":false}]},
          {"date":{"year":2026,"month":4,"day":21},"pollenTypeInfo":[]}]}
    """.trimIndent()

    @Test
    fun `parses each day's index per plant group`() {
        val days = PollenParser.parse(google)
        assertEquals(2, days.size)
        assertEquals(LocalDate.of(2026, 4, 20), days[0].date)
        assertEquals(4, days[0].level(PollenType.GRASS))
        assertEquals(2, days[0].level(PollenType.TREE))
        assertEquals(0, days[0].level(PollenType.WEED))
        assertEquals("Pollen: grass high · tree low", days[0].summary())
        assertNull(days[1].summary())
    }

    @Test
    fun `garbage is no pollen`() {
        assertTrue(PollenParser.parse("{\"error\":{\"code\":403}}").isEmpty())
        assertTrue(PollenParser.parse("not json").isEmpty())
    }

    @Test
    fun `allergies written in Health map to plant groups`() {
        assertEquals(setOf(PollenType.GRASS), PollenType.forAllergy("Grass pollen"))
        assertEquals(setOf(PollenType.WEED), PollenType.forAllergy("Ragweed"))
        assertEquals(setOf(PollenType.TREE), PollenType.forAllergy("Birch"))
        assertEquals(PollenType.entries.toSet(), PollenType.forAllergy("Hay fever"))
        assertNull(PollenType.forAllergy("Peanuts"))
        assertNotNull(PollenType.forAllergy("seasonal allergies"))
    }
}
