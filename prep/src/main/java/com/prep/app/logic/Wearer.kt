package com.prep.app.logic

import java.time.LocalDate
import java.time.Period
import java.time.format.DateTimeParseException

/**
 * Who is getting dressed, as far as clothing is concerned: an age band and how they run.
 *
 * Age is the reason Prep reads People at all. The same 40° morning is a light jacket for a teenager
 * and a coat, hat and blanket for a six-month-old, because small bodies lose heat faster and cannot
 * say they are cold — the paediatric rule of thumb is *one more layer than an adult would wear*. Older
 * adults run colder too. [AgeBand.offsetF] is how that rule is written down: the band dresses as if the
 * day were that many degrees colder than it feels.
 *
 * Framework-free and unit-tested; birth dates arrive as People stores them, ISO `yyyy-MM-dd`.
 */
enum class AgeBand(val label: String, val offsetF: Int) {
    INFANT("Baby", 8),
    TODDLER("Toddler", 5),
    CHILD("Child", 3),
    TEEN("Teen", 0),
    ADULT("Adult", 0),
    SENIOR("Older adult", 5),

    /** No birth date in People. Dressed as an adult, and the card says so. */
    UNKNOWN("Age not set", 0);

    val isYoungChild: Boolean get() = this == INFANT || this == TODDLER || this == CHILD

    companion object {
        fun forMonths(months: Int?): AgeBand = when {
            months == null -> UNKNOWN
            months < 12 -> INFANT
            months < 36 -> TODDLER
            months < 13 * 12 -> CHILD
            months < 18 * 12 -> TEEN
            months < 65 * 12 -> ADULT
            else -> SENIOR
        }
    }
}

/**
 * The one thing the household tells Prep that People does not know: whether somebody is always cold
 * or always peeling layers off. Applied on top of the age band, in the same currency — degrees.
 */
enum class Tolerance(val key: String, val label: String, val offsetF: Int) {
    RUNS_COLD("cold", "Runs cold", 5),
    NORMAL("normal", "Normal", 0),
    RUNS_WARM("warm", "Runs warm", -5);

    companion object {
        fun fromKey(key: String?): Tolerance = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

data class Wearer(
    val months: Int?,
    val tolerance: Tolerance = Tolerance.NORMAL,
    /** LifeOps' "sun sensitivity: high" — burns easily, so sunscreen starts at a lower UV. */
    val sunSensitive: Boolean = false
) {
    val band: AgeBand get() = AgeBand.forMonths(months)

    /** Degrees colder than the weather that this person should dress for. */
    val offsetF: Int get() = band.offsetF + tolerance.offsetF
}

object Ages {

    fun parse(birthDate: String?): LocalDate? {
        val text = birthDate?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /** Whole months lived on [on], or null when the birth date is unknown, malformed or in the future. */
    fun monthsOn(birthDate: String?, on: LocalDate): Int? {
        val born = parse(birthDate) ?: return null
        if (born.isAfter(on)) return null
        val p = Period.between(born, on)
        return p.years * 12 + p.months
    }

    /** "4 mo" under two years, "7 yr" after — the units people actually use for each. */
    fun describe(months: Int?): String? = when {
        months == null -> null
        months < 24 -> "$months mo"
        else -> "${months / 12} yr"
    }
}
