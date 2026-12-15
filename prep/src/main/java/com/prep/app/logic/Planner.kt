package com.prep.app.logic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Somebody's open illness in Health — the "should they go in today?" question. */
data class Unwell(val title: String, val since: LocalDate)

/** A medicine with a set reminder time, from Health. */
data class MedTime(val name: String, val at: LocalTime)

/** What Health knows about a person that changes what they carry. */
data class HealthInfo(
    val unwell: Unwell? = null,
    val meds: List<MedTime> = emptyList(),
    /** Any allergy recorded as anaphylaxis — the auto-injector goes everywhere. */
    val anaphylaxis: Boolean = false,
    /** Plant groups a recorded allergy is to; empty when none is to pollen. */
    val pollenAllergy: Set<PollenType> = emptySet(),
    /** A current asthma condition. */
    val asthma: Boolean = false
)

/** One of the household's own checklist items, already filtered to the day it applies to. */
data class BagEntry(val id: String, val label: String, val recurring: Boolean)

data class PersonInput(
    val id: String,
    val name: String,
    val months: Int?,
    val tolerance: Tolerance = Tolerance.NORMAL,
    val sunSensitive: Boolean = false,
    /** Timed calendar blocks and untimed due tasks for the day. */
    val events: List<PlanEvent> = emptyList(),
    val health: HealthInfo = HealthInfo(),
    val bag: List<BagEntry> = emptyList(),
    /** People's colour for the person, for the card's avatar. */
    val colorArgb: Long = 0xFF7A7A7AL,
    /** Their schedule entry for the day ("School 7:30–3:15"), when one applies. */
    val schedule: ScheduleEntry? = null,
    /** Why the day is off ("Winter break", "Snow day"); the schedule is then set aside. */
    val offLabel: String? = null,
    /** The individual lunch planned for them that day, if any. */
    val packedLunch: String? = null
)

data class PlanInput(
    val date: LocalDate,
    val hours: List<HourReading>,
    /** Today: ignore hours before this, so nobody is dressed for a morning already gone. */
    val notBefore: LocalDateTime? = null,
    val alerts: List<AlertInfo> = emptyList(),
    val pollen: PollenDay? = null,
    val people: List<PersonInput>,
    /** Sunrise and sunset at home, for "dark when they leave". */
    val sun: SunTimes.Sun? = null
)

enum class CheckKind(val heading: String) {
    WEAR("Wear"),
    BRING("Bring"),
    GEAR("For today's plans"),
    HEALTH("Health"),
    FOOD("Food"),
    BAG("Bag")
}

/**
 * One line of a person's checklist. [key] is stable for the day — it is what a tick is stored
 * against — and [userItemId] is set for the household's own items so they can be removed.
 */
data class CheckItem(
    val key: String,
    val label: String,
    val kind: CheckKind,
    val note: String? = null,
    val userItemId: String? = null
)

data class PersonPlan(
    val input: PersonInput,
    val band: AgeBand,
    val window: IntRange,
    val conditions: DayConditions?,
    val outfit: Outfit?,
    val unwell: Unwell?,
    val checklist: List<CheckItem>,
    /** Advice that is not a thing to pack: car seats, shade, layering. */
    val advice: List<String>,
    /** The schedule that shaped the day, or null (none, or the day is off). */
    val schedule: ScheduleEntry? = null,
    /** "Winter break" — set when the person's day is off. */
    val offLabel: String? = null,
    /** Timing lines: when the rain starts, whether it is dark at either end. */
    val timing: List<String> = emptyList()
) {
    /**
     * What a morning change is measured against: the outer layer, the bottoms and the extras. Gear
     * and the bag are the household's own doing and do not move with the forecast.
     */
    fun signature(): String = outfit?.let { o ->
        listOf(o.top.name, o.bottoms.name, o.extras.map { it.name }.sorted().joinToString(",")).joinToString("|")
    } ?: ""
}

data class DayPlan(
    val date: LocalDate,
    /** The household's day, over the default window — the header line. */
    val conditions: DayConditions?,
    val alerts: List<AlertInfo>,
    val pollen: PollenDay?,
    val people: List<PersonPlan>
)

/**
 * Everything Prep knows, in; one plan per person, out. Pure — the screen and the evening and
 * morning notifications all call this, so they can never disagree about what somebody needs.
 */
object PrepPlanner {

    /** Extras that are advice rather than objects; they go to [PersonPlan.advice], not the bag. */
    private val ADVICE = mapOf(
        Extra.LAYERS to "Dress in layers",
        Extra.CAR_SEAT to "Coat off in the car seat — blanket over the buckled straps",
        Extra.SHADE to "Keep in the shade — no sunscreen under 6 months"
    )

    fun plan(input: PlanInput): DayPlan {
        val hours = input.notBefore?.let { cut -> input.hours.filter { !it.start.isBefore(cut.withMinute(0)) } } ?: input.hours
        val alerts = AlertImpact.forDay(input.alerts, input.date)
        val shift = AlertImpact.coldShift(alerts)
        val heatAlert = alerts.firstOrNull { AlertImpact.isHeat(it) }
        return DayPlan(
            date = input.date,
            conditions = DayConditions.from(hours, input.date),
            alerts = alerts,
            pollen = input.pollen,
            people = input.people
                .map { planPerson(it, hours, input.date, shift, heatAlert, input.pollen, input.sun) }
                // Youngest first: they are the ones somebody else is dressing.
                .sortedWith(compareBy<PersonPlan> { it.input.months == null }.thenBy { it.input.months ?: 0 })
        )
    }

    private fun planPerson(
        person: PersonInput,
        hours: List<HourReading>,
        date: LocalDate,
        shift: AlertShift?,
        heatAlert: AlertInfo?,
        pollen: PollenDay?,
        sun: SunTimes.Sun?
    ): PersonPlan {
        val wearer = Wearer(person.months, person.tolerance, person.sunSensitive)
        val off = person.offLabel
        val schedule = person.schedule?.takeIf { off == null }
        val window = Schedules.window(schedule, person.events)
        val conditions = DayConditions.from(hours, date, window)
        val outfit = conditions?.let { OutfitAdvisor.dress(it, wearer, shift) }
        val items = mutableListOf<CheckItem>()
        val advice = mutableListOf<String>()

        if (outfit != null) {
            items += CheckItem("wear:top", outfit.top.label, CheckKind.WEAR)
            items += CheckItem("wear:bottoms", outfit.bottoms.label, CheckKind.WEAR)
            outfit.extras.forEach { extra ->
                val a = ADVICE[extra]
                if (a != null) advice += a
                else items += CheckItem("extra:${extra.name}", extra.label, CheckKind.BRING)
            }
        }
        if (heatAlert != null && outfit != null && Extra.WATER !in outfit.extras) {
            items += CheckItem("extra:WATER", Extra.WATER.label, CheckKind.BRING, note = heatAlert.event)
        }

        // Plans: each event's gear, plus a warm layer for standing on a cold sideline.
        val gearSeen = items.map { it.label.lowercase() }.toMutableSet()
        person.events.forEach { event ->
            val note = listOfNotNull(event.title, event.timeLabel()).joinToString(" · ")
            EventGear.gearFor(event.title).forEach { gear ->
                if (gearSeen.add(gear.lowercase())) items += CheckItem("gear:${gear.lowercase()}", gear, CheckKind.GEAR, note)
            }
            val dressFor = outfit?.dressForF
            if (EventGear.isOutdoor(event.title) && dressFor != null && dressFor <= 55 && gearSeen.add("warm layer")) {
                items += CheckItem("gear:warm layer", "Warm layer", CheckKind.GEAR, "$note — outdoors")
            }
        }

        // Health.
        val h = person.health
        if (h.anaphylaxis) items += CheckItem("health:epi", "Epinephrine auto-injector", CheckKind.HEALTH, "Severe allergy")
        if (h.asthma) {
            val why = when {
                pollen != null && (pollen.worstOf(h.pollenAllergy)?.second ?: 0) >= PollenDay.ACT_LEVEL -> "Pollen is up"
                (outfit?.dressForF ?: 99) <= 32 -> "Cold air can set it off"
                else -> "Asthma"
            }
            items += CheckItem("health:inhaler", "Inhaler", CheckKind.HEALTH, why)
        }
        if (pollen != null && h.pollenAllergy.isNotEmpty()) {
            pollen.worstOf(h.pollenAllergy)?.let { (type, level) ->
                if (level >= PollenDay.ACT_LEVEL) {
                    items += CheckItem(
                        "health:antihistamine", "Allergy medicine", CheckKind.HEALTH,
                        "${type.label} pollen ${PollenDay.category(level).lowercase()}"
                    )
                    if (level >= 4 && person.months?.let { it >= 36 } != false) advice += "Sunglasses help keep pollen out of the eyes"
                }
            }
        }
        h.meds
            .filter { it.at.hour in window }
            .sortedBy { it.at }
            .forEach { med ->
                items += CheckItem(
                    "health:med:${med.name.lowercase()}:${med.at}", med.name, CheckKind.HEALTH,
                    "${OutfitAdvisor.clock(med.at)} dose"
                )
            }

        // Out and back: the schedule's times, else the day's timed plans.
        val timing = mutableListOf<String>()
        val trip: Pair<LocalTime, LocalTime>? = schedule?.let { it.leave to it.back } ?: run {
            val timed = person.events.filter { it.start != null }
            if (timed.isEmpty()) null
            else timed.minOf { it.start!! } to timed.maxOf { e -> e.end ?: e.start!!.plusHours(1) }
        }
        if (trip != null) {
            RainTiming.describe(hours, date, trip.first, trip.second)?.let { timing += it }
            Daylight.darkNote(sun, trip.first, trip.second)?.let { note ->
                timing += note
                val label = when {
                    (person.months ?: 999) < 36 -> "Light for the stroller"
                    (person.months ?: 999) < 13 * 12 -> "Bright or reflective jacket"
                    else -> "Reflective gear or a light"
                }
                if (gearSeen.add(label.lowercase())) items += CheckItem("extra:reflective", label, CheckKind.BRING, note)
            }
        }

        // Lunch: out over noon on a day nobody feeds them.
        if (schedule != null && !schedule.lunchProvided && schedule.covers(12 * 60 + 30)) {
            val lunch = person.packedLunch
            items += if (lunch != null) CheckItem("food:lunch", "Packed lunch: $lunch", CheckKind.FOOD)
            else CheckItem("food:lunch", "Packed lunch", CheckKind.FOOD, "Not planned yet")
        }
        if (off != null) advice.add(0, "Home day — $off")

        person.bag.filter { off == null || !it.recurring }.forEach { entry ->
            items += CheckItem("bag:${entry.id}", entry.label, CheckKind.BAG, if (entry.recurring) null else "Just today", entry.id)
        }

        return PersonPlan(
            input = person,
            band = wearer.band,
            window = window,
            conditions = conditions,
            outfit = outfit,
            unwell = h.unwell,
            checklist = items,
            advice = advice.distinct(),
            schedule = schedule,
            offLabel = off,
            timing = timing
        )
    }

    /**
     * What changed between last night's plan and this morning's, in words a notification can
     * carry: "Mia: winter coat (was jacket), + rain boots". Only people whose signature moved.
     */
    fun changes(lastNight: Map<String, String>, now: DayPlan): List<String> =
        now.people.mapNotNull { plan ->
            val before = lastNight[plan.input.id] ?: return@mapNotNull null
            val after = plan.signature()
            if (before == after || after.isEmpty()) return@mapNotNull null
            describeChange(plan.input.name, before, after)
        }

    internal fun describeChange(name: String, before: String, after: String): String? {
        fun parts(sig: String): Triple<String, String, Set<String>> {
            val p = sig.split("|")
            return Triple(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, p.getOrElse(2) { "" }.split(",").filter { it.isNotEmpty() }.toSet())
        }
        val (t0, b0, e0) = parts(before)
        val (t1, b1, e1) = parts(after)
        val bits = mutableListOf<String>()
        val top0 = Layer.entries.firstOrNull { it.name == t0 }
        val top1 = Layer.entries.firstOrNull { it.name == t1 }
        if (top1 != null && top0 != top1) bits += top1.label.lowercase() + (top0?.let { " (was ${it.label.lowercase()})" } ?: "")
        val bot1 = Bottoms.entries.firstOrNull { it.name == b1 }
        if (bot1 != null && b0 != b1) bits += bot1.label.lowercase()
        (e1 - e0).mapNotNull { n -> Extra.entries.firstOrNull { it.name == n } }.forEach { bits += "+ ${it.label.lowercase()}" }
        (e0 - e1).mapNotNull { n -> Extra.entries.firstOrNull { it.name == n } }.forEach { bits += "no ${it.label.lowercase()}" }
        return if (bits.isEmpty()) null else "$name: " + bits.joinToString(", ")
    }

    /** "Mia: winter coat, pants · hat & gloves, snow boots" — one line per person for a notification. */
    fun oneLine(plan: PersonPlan): String {
        val o = plan.outfit ?: return "${plan.input.name}: no forecast yet"
        val bring = plan.checklist.filter { it.kind == CheckKind.BRING || it.kind == CheckKind.GEAR || it.kind == CheckKind.HEALTH }
            .map { it.label.lowercase() }
        return "${plan.input.name}: ${o.top.label.lowercase()}, ${o.bottoms.label.lowercase()}" +
            if (bring.isEmpty()) "" else " · " + bring.joinToString(", ")
    }
}
