package com.prep.app.logic

import java.time.LocalDate
import java.time.LocalTime

/**
 * Where somebody is on an ordinary day: "School, Mon–Fri, leave 7:30, back 3:15". The household
 * writes these in Prep; they are what turns the one-size 7 AM–7 PM window into *this* person's
 * hours outside, decides who is home for lunch and dinner, and says when a packed lunch is needed.
 */
data class ScheduleEntry(
    val id: String,
    val personId: String,
    val label: String,
    /** Weekdays, bit 0 = Monday … bit 6 = Sunday. */
    val daysMask: Int,
    val leaveMinutes: Int,
    val backMinutes: Int,
    /** School hot lunch, a work canteen: no packed lunch needed. */
    val lunchProvided: Boolean = false
) {
    val leave: LocalTime get() = minutesToTime(leaveMinutes)
    val back: LocalTime get() = minutesToTime(backMinutes)

    fun appliesOn(date: LocalDate): Boolean = daysMask and (1 shl (date.dayOfWeek.value - 1)) != 0

    /** Away over [minuteOfDay] — at school at noon, still at work at six. */
    fun covers(minuteOfDay: Int): Boolean = minuteOfDay in leaveMinutes until backMinutes

    fun describe(): String = "$label ${OutfitAdvisor.clock(leave)}–${OutfitAdvisor.clock(back)}"
}

/** A break from the schedule: winter break, a teacher workday. [personId] null = the whole household. */
data class DayOff(
    val id: String,
    val personId: String?,
    val from: LocalDate,
    val to: LocalDate,
    val label: String
) {
    fun covers(date: LocalDate): Boolean = !date.isBefore(from) && !date.isAfter(to)
}

object Schedules {

    /**
     * Calendar titles that mean "no school/work today". Whole words, like the gear table, so
     * "Breakfast" is not a break. "Holiday party" is not a day off either; "School holiday" is.
     */
    private val OFF_PHRASES = listOf(
        "no school", "school closed", "school's closed", "schools closed", "snow day", "teacher workday",
        "teacher work day", "teacher planning", "in-service", "inservice", "professional development",
        "school holiday", "bank holiday", "public holiday", "federal holiday", "winter break", "spring break", "fall break", "summer break",
        "thanksgiving break", "mid-winter break", "vacation", "day off", "pto", "office closed"
    )

    fun isOffTitle(title: String): Boolean {
        val t = title.lowercase()
        return OFF_PHRASES.any { p -> Regex("(?<![a-z])" + Regex.escape(p) + "(?![a-z])").containsMatchIn(t) }
    }

    fun entryFor(entries: List<ScheduleEntry>, personId: String, date: LocalDate): ScheduleEntry? =
        entries.firstOrNull { it.personId == personId && it.appliesOn(date) }

    /**
     * Why [personId] is off on [date], or null if it is an ordinary day: a day off the household
     * entered (theirs or everyone's), or a calendar entry on their day that says so.
     */
    fun offReason(dayOffs: List<DayOff>, personId: String, date: LocalDate, eventTitles: List<String>): String? =
        dayOffs.firstOrNull { (it.personId == null || it.personId == personId) && it.covers(date) }?.label
            ?: eventTitles.firstOrNull { isOffTitle(it) }

    /**
     * The hours somebody is out: their schedule's leave-to-back on a day it applies, else the
     * default 7–7; either way stretched by any timed event outside it.
     */
    fun window(entry: ScheduleEntry?, events: List<PlanEvent>): IntRange {
        val base = entry?.let { e ->
            val endHour = if (e.backMinutes % 60 > 0) e.backMinutes / 60 + 1 else e.backMinutes / 60
            (e.leaveMinutes / 60) until endHour.coerceIn(e.leaveMinutes / 60 + 1, 24)
        } ?: DayConditions.DEFAULT_WINDOW
        return EventGear.windowFor(events, base)
    }
}

internal fun minutesToTime(m: Int): LocalTime = LocalTime.of((m / 60).coerceIn(0, 23), (m % 60).coerceIn(0, 59))
