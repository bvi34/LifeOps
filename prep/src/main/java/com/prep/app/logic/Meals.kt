package com.prep.app.logic

import java.time.LocalDate
import kotlin.math.ceil

/**
 * Meal prep: who eats what, how much to make, what to pack, what to buy and what to thaw.
 *
 * The meals themselves live in LifeOps' weekly menu (and Logistics plans into the same menu) — a
 * planned meal is one row there whichever app made it. What the menu does not know is *who it is
 * for*, and that is the whole difference between a family dinner ("make enough for everyone who is
 * home") and an individual meal ("Mia's packed lunch"). Prep keeps that one fact beside each menu
 * row and works everything else out here.
 */
enum class MealSlot(val key: String, val label: String, val hour: Int) {
    BREAKFAST("breakfast", "Breakfast", 8),
    LUNCH("lunch", "Lunch", 12),
    SNACK("snack", "Snack", 15),
    DINNER("dinner", "Dinner", 18);

    companion object {
        /** LifeOps' `mealType` text. A menu row with none is treated as dinner, the meal most planned. */
        fun fromKey(key: String?): MealSlot = entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: DINNER
    }
}

/** Who a meal is for. Menu rows Prep has never been told about are [Family]. */
sealed interface Audience {
    data object Family : Audience
    data class Individual(val personIds: Set<String>) : Audience
}

/**
 * How much of an adult serving somebody eats, by age. Rough by design — the point is that a
 * family of two adults, a seven-year-old and a toddler is about 2¾ servings, not 4.
 */
object Portions {
    fun of(months: Int?): Double = when {
        months == null -> 1.0
        months < 12 -> 0.0 // babies eat their own food
        months < 36 -> 0.33
        months < 9 * 12 -> 0.5
        months < 13 * 12 -> 0.75
        months < 18 * 12 -> 1.25
        months < 65 * 12 -> 1.0
        else -> 0.85
    }

    /** Rounded up to the quarter, and never below one serving when anybody eats at all. */
    fun total(months: List<Int?>): Double {
        val sum = months.sumOf { of(it) }
        if (sum <= 0.0) return 0.0
        return maxOf(1.0, ceil(sum * 4) / 4)
    }
}

/** A food allergy recorded in Health — "peanut", anaphylaxis. */
data class FoodAllergy(val substance: String, val severityLabel: String, val dangerous: Boolean)

/** A household member, as meal planning sees them on one day. */
data class Eater(
    val id: String,
    val name: String,
    val months: Int?,
    val allergies: List<FoodAllergy> = emptyList(),
    /** Their schedule for the day, if it applies and the day is not off. */
    val schedule: ScheduleEntry? = null,
    /** Timed events that day, for "away at soccer over dinner". */
    val events: List<PlanEvent> = emptyList()
) {
    /** Where they are at [slot]'s hour instead of at the table, or null when home. */
    fun awayAt(slot: MealSlot): String? {
        if (slot == MealSlot.BREAKFAST) return null // eaten before anybody leaves
        val minute = slot.hour * 60 + 30
        schedule?.takeIf { it.covers(minute) }?.let { return it.label }
        return events.firstOrNull { e ->
            val s = e.start ?: return@firstOrNull false
            val end = e.end ?: s.plusHours(1)
            minute >= s.hour * 60 + s.minute && minute < end.hour * 60 + end.minute
        }?.title
    }

    /** Out over lunch on a day their schedule does not feed them. */
    val needsPackedLunch: Boolean
        get() = schedule != null && !schedule.lunchProvided && schedule.covers(12 * 60 + 30)
}

data class IngredientLine(val foodId: String?, val name: String, val quantity: Double, val unit: String)

/** One meal on the menu, with what Prep knows about it. */
data class PlannedMeal(
    val menuItemId: String,
    val date: LocalDate,
    val slot: MealSlot,
    val name: String,
    val recipeId: String?,
    val plannedServings: Double,
    /** The recipe's own yield, to scale its ingredients by; null for a freeform meal. */
    val recipeServings: Double?,
    val ingredients: List<IngredientLine>,
    val audience: Audience
)

/** A planned meal, resolved against who is actually around. */
data class MealView(
    val meal: PlannedMeal,
    val eaters: List<Eater>,
    /** Family meals only: who is away for it, and where. */
    val away: List<Pair<Eater, String>>,
    /** What the people eating it come to, in servings. */
    val suggestedServings: Double,
    /** "Mia — peanut (Anaphylaxis): Peanut butter". */
    val allergyWarnings: List<String>
) {
    val isFamily: Boolean get() = meal.audience is Audience.Family
    /** The plan's servings differ enough from the people eating it to be worth saying. */
    val servingsOff: Boolean get() = suggestedServings > 0 && kotlin.math.abs(meal.plannedServings - suggestedServings) >= 0.5
}

data class LunchNeed(val eater: Eater, val planned: PlannedMeal?)

data class MealDay(
    val date: LocalDate,
    val meals: Map<MealSlot, List<MealView>>,
    /** Everybody who needs a packed lunch, and the individual lunch planned for them if any. */
    val lunches: List<LunchNeed>,
    /** The household as it stands that day, for suggesting servings for a meal not yet planned. */
    val eaters: List<Eater> = emptyList()
) {
    /** What a new meal at [slot] for [audience] would come to. */
    fun suggest(slot: MealSlot, audience: Audience): MealView =
        MealPlanner.resolve(PlannedMeal("", date, slot, "", null, 0.0, null, emptyList(), audience), eaters)
}

/** A line of the shopping list for a stretch of days. */
data class NeededLine(val name: String, val quantity: Double, val unit: String, val missing: Boolean, val forMeals: List<String>)

object MealPlanner {

    fun day(date: LocalDate, meals: List<PlannedMeal>, household: List<Eater>): MealDay {
        val todays = meals.filter { it.date == date }
        val views = todays.map { resolve(it, household) }
        val lunches = household.filter { it.needsPackedLunch }.map { eater ->
            LunchNeed(
                eater,
                todays.firstOrNull { m ->
                    m.slot == MealSlot.LUNCH && (m.audience as? Audience.Individual)?.personIds?.contains(eater.id) == true
                }
            )
        }
        return MealDay(
            date = date,
            meals = MealSlot.entries.associateWith { slot -> views.filter { it.meal.slot == slot } }.filterValues { it.isNotEmpty() },
            lunches = lunches,
            eaters = household
        )
    }

    fun resolve(meal: PlannedMeal, household: List<Eater>): MealView {
        val (eaters, away) = when (val a = meal.audience) {
            is Audience.Family -> {
                val gone = household.mapNotNull { e -> e.awayAt(meal.slot)?.let { e to it } }
                household.filter { e -> gone.none { it.first.id == e.id } } to gone
            }
            is Audience.Individual -> household.filter { it.id in a.personIds } to emptyList()
        }
        return MealView(
            meal = meal,
            eaters = eaters,
            away = away,
            suggestedServings = Portions.total(eaters.map { it.months }),
            allergyWarnings = allergyWarnings(meal, eaters)
        )
    }

    /**
     * Every eater whose recorded food allergy appears in the meal's name or an ingredient's name.
     * Plain matching ("peanut" in "Peanut butter", "egg" in "Eggs"), so it errs towards warning —
     * an unnecessary "check the label" is cheap; a missed one is not.
     */
    fun allergyWarnings(meal: PlannedMeal, eaters: List<Eater>): List<String> =
        eaters.flatMap { eater ->
            eater.allergies.mapNotNull { allergy ->
                val needle = stem(allergy.substance)
                if (needle.length < 3) return@mapNotNull null
                val hits = (meal.ingredients.map { it.name } + meal.name).filter { stem(it).contains(needle) }.distinct()
                if (hits.isEmpty()) null
                else "${eater.name} — ${allergy.substance.lowercase()} (${allergy.severityLabel}): ${hits.joinToString(", ")}"
            }
        }

    private fun stem(s: String): String = s.lowercase().trim().removeSuffix("es").removeSuffix("s")

    /**
     * The shopping list for [meals]: every recipe's ingredients scaled to the servings planned,
     * added up across meals by name and unit, each marked missing when the pantry has none.
     */
    fun shoppingList(meals: List<PlannedMeal>, stockedNames: Set<String>, stockedFoodIds: Set<String>): List<NeededLine> {
        val stocked = stockedNames.map { it.lowercase() }.toSet()
        data class Acc(var qty: Double, val name: String, val unit: String, val foodId: String?, val meals: MutableSet<String>)
        val lines = LinkedHashMap<String, Acc>()
        meals.forEach { meal ->
            val scale = meal.recipeServings?.takeIf { it > 0 }?.let { meal.plannedServings / it } ?: 1.0
            meal.ingredients.forEach { ing ->
                val k = ing.name.lowercase() + "|" + ing.unit.lowercase()
                val acc = lines.getOrPut(k) { Acc(0.0, ing.name, ing.unit, ing.foodId, linkedSetOf()) }
                acc.qty += ing.quantity * scale
                acc.meals += meal.name
            }
        }
        return lines.values.map { a ->
            val have = (a.foodId != null && a.foodId in stockedFoodIds) || a.name.lowercase() in stocked
            NeededLine(a.name, Math.round(a.qty * 100) / 100.0, a.unit, missing = !have, forMeals = a.meals.toList())
        }.sortedWith(compareByDescending<NeededLine> { it.missing }.thenBy { it.name.lowercase() })
    }

    /**
     * Ingredients of [meals] that sit in the freezer: thaw them the night before. [frozen] is the
     * pantry's frozen rows as (food id, name); a row matches by food id, or by either name holding
     * the other ("Frozen ground beef" and "Ground beef").
     */
    fun toThaw(meals: List<PlannedMeal>, frozen: List<Pair<String?, String>>): List<String> {
        fun matches(ing: IngredientLine) = frozen.any { (id, name) ->
            (id != null && id == ing.foodId) || name.lowercase().let { n ->
                val i = ing.name.lowercase()
                i.length >= 3 && (n.contains(i) || i.contains(n))
            }
        }
        return meals.flatMap { m -> m.ingredients.filter(::matches).map { it.name } }.distinct()
    }

    /** "1.5", "2", "0.33" — servings as people read them. */
    fun servings(x: Double): String = if (x == Math.floor(x)) x.toInt().toString() else "%.2f".format(java.util.Locale.US, x).trimEnd('0').trimEnd('.')
}
