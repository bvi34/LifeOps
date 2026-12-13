package com.prep.app.logic

import java.time.LocalTime

/**
 * Something on a person's day: a LifeOps calendar block they are on (with times) or a task due that
 * day that involves them (without).
 */
data class PlanEvent(val title: String, val start: LocalTime? = null, val end: LocalTime? = null) {
    fun timeLabel(): String? = start?.let { s ->
        OutfitAdvisor.clock(s) + (end?.let { "–" + OutfitAdvisor.clock(it) } ?: "")
    }
}

/**
 * What an event asks somebody to bring, read from its title.
 *
 * A keyword table and nothing cleverer, because the titles are the household's own ("Mia soccer",
 * "Swim lesson", "Library day") and a rule they can predict beats one that is occasionally clever.
 * Each match is one checklist line; a title can match several.
 */
object EventGear {

    data class Rule(val words: List<String>, val gear: List<String>, val outdoor: Boolean = false)

    val RULES: List<Rule> = listOf(
        Rule(listOf("soccer", "football"), listOf("Cleats", "Shin guards", "Water bottle"), outdoor = true),
        Rule(listOf("baseball", "softball", "t-ball", "tball"), listOf("Glove", "Cleats", "Water bottle"), outdoor = true),
        Rule(listOf("lacrosse", "rugby", "field hockey"), listOf("Cleats", "Mouthguard", "Water bottle"), outdoor = true),
        Rule(listOf("track", "cross country", "run club"), listOf("Running shoes", "Water bottle"), outdoor = true),
        Rule(listOf("swim", "pool"), listOf("Swimsuit", "Towel", "Goggles")),
        Rule(listOf("gym", "p.e.", "pe", "workout", "basketball", "volleyball"), listOf("Gym clothes", "Sneakers")),
        Rule(listOf("dance", "dancing", "ballet", "gymnastics"), listOf("Dance clothes", "Hair tie")),
        Rule(listOf("karate", "martial", "taekwondo", "judo", "jiu"), listOf("Uniform")),
        Rule(listOf("hockey", "skate", "skating"), listOf("Skates", "Warm layer")),
        Rule(listOf("tennis", "pickleball"), listOf("Racket", "Water bottle"), outdoor = true),
        Rule(listOf("golf"), listOf("Golf shoes"), outdoor = true),
        Rule(listOf("hike", "hiking", "trail"), listOf("Hiking shoes", "Water bottle", "Snack"), outdoor = true),
        Rule(listOf("beach", "lake", "splash"), listOf("Swimsuit", "Towel", "Sunscreen"), outdoor = true),
        Rule(listOf("piano", "violin", "guitar", "band", "orchestra", "music lesson", "recital"), listOf("Instrument & music")),
        Rule(listOf("library"), listOf("Library books")),
        Rule(listOf("field trip"), listOf("Permission slip", "Packed lunch")),
        Rule(listOf("show and tell", "show-and-tell"), listOf("Show-and-tell item")),
        Rule(listOf("doctor", "dentist", "pediatric", "appointment", "clinic"), listOf("Insurance card")),
        Rule(listOf("park", "playground", "picnic", "zoo", "farm"), emptyList(), outdoor = true),
        Rule(listOf("camp"), listOf("Water bottle", "Change of clothes"), outdoor = true)
    )

    /**
     * Whole words only, give or take a plural or an -ing: "Swimming" is a swim, but "carpool" is not
     * a pool and "husband" is not a band.
     */
    private fun matches(title: String, words: List<String>): Boolean {
        val t = title.lowercase()
        return words.any { w -> Regex("(?<![a-z])" + Regex.escape(w) + "(s|es|ing|ming)?(?![a-z])").containsMatchIn(t) }
    }

    fun gearFor(title: String): List<String> =
        RULES.filter { matches(title, it.words) }.flatMap { it.gear }.distinct()

    fun isOutdoor(title: String): Boolean = RULES.any { it.outdoor && matches(title, it.words) }

    /**
     * The hours a person is out: the default 7 AM–7 PM, stretched to cover any timed event that
     * starts earlier or ends later — the evening game is when the coat is needed most.
     */
    fun windowFor(events: List<PlanEvent>, default: IntRange = DayConditions.DEFAULT_WINDOW): IntRange {
        var first = default.first
        var lastExclusive = default.last + 1
        events.forEach { e ->
            e.start?.let { first = minOf(first, it.hour) }
            val endHour = e.end?.let { if (it.minute > 0) it.hour + 1 else it.hour } ?: e.start?.let { it.hour + 1 }
            endHour?.let { lastExclusive = maxOf(lastExclusive, it.coerceAtMost(24)) }
        }
        return first until lastExclusive
    }
}
