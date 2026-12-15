package com.prep.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MealsTest {

    private val monday = LocalDate.of(2026, 12, 14)
    private val school = ScheduleEntry("s", "kid", "School", 0b0011111, 7 * 60 + 30, 15 * 60 + 15)
    private val work = ScheduleEntry("w", "dad", "Work", 0b0011111, 8 * 60, 17 * 60 + 30, lunchProvided = true)

    private val mom = Eater("mom", "Sam", 38 * 12)
    private val dad = Eater("dad", "Alex", 40 * 12, schedule = work)
    private val kid = Eater("kid", "Mia", 8 * 12, allergies = listOf(FoodAllergy("Peanuts", "Anaphylaxis", true)), schedule = school)
    private val baby = Eater("baby", "Leo", 8)

    private fun meal(
        name: String, slot: MealSlot = MealSlot.DINNER, audience: Audience = Audience.Family, servings: Double = 4.0,
        recipeServings: Double? = 4.0, ingredients: List<IngredientLine> = emptyList(), date: LocalDate = monday
    ) = PlannedMeal("m-$name", date, slot, name, "r-$name", servings, recipeServings, ingredients, audience)

    @Test fun portionsByAge() {
        assertEquals(0.0, Portions.of(6), 0.0)
        assertEquals(0.5, Portions.of(8 * 12), 0.0)
        assertEquals(1.25, Portions.of(15 * 12), 0.0)
        // Two adults, an eight-year-old and a toddler: 2.83 → 3 when rounded up to the quarter.
        assertEquals(3.0, Portions.total(listOf(38 * 12, 40 * 12, 8 * 12, 24)), 0.0)
        assertEquals(1.0, Portions.total(listOf(8 * 12)), 0.0)
        assertEquals(0.0, Portions.total(listOf(6)), 0.0)
    }

    @Test fun slotFromLifeOpsMealType() {
        assertEquals(MealSlot.LUNCH, MealSlot.fromKey("Lunch"))
        assertEquals(MealSlot.DINNER, MealSlot.fromKey(null))
        assertEquals(MealSlot.DINNER, MealSlot.fromKey("supper"))
    }

    @Test fun familyDinnerCountsWhoIsHome() {
        val soccer = kid.copy(events = listOf(PlanEvent("Soccer", LocalTime.of(17, 45), LocalTime.of(19, 0))))
        val v = MealPlanner.resolve(meal("Chili"), listOf(mom, dad, soccer, baby))
        assertTrue(v.isFamily)
        assertEquals(listOf("kid" to "Soccer"), v.away.map { it.first.id to it.second })
        assertEquals(2.0, v.suggestedServings, 0.0)
        assertTrue(v.servingsOff)
    }

    @Test fun familyLunchOnASchoolDayIsJustWhoeverIsHome() {
        val v = MealPlanner.resolve(meal("Soup", MealSlot.LUNCH), listOf(mom, dad, kid, baby))
        assertEquals(setOf("dad", "kid"), v.away.map { it.first.id }.toSet())
        assertEquals(listOf("mom", "baby"), v.eaters.map { it.id })
        assertEquals(1.0, v.suggestedServings, 0.0)
    }

    @Test fun breakfastIsBeforeAnybodyLeaves() {
        val v = MealPlanner.resolve(meal("Oatmeal", MealSlot.BREAKFAST), listOf(mom, dad, kid))
        assertTrue(v.away.isEmpty())
    }

    @Test fun individualMealIsJustThem() {
        val v = MealPlanner.resolve(meal("PB&J", MealSlot.LUNCH, Audience.Individual(setOf("kid")), 1.0, ingredients = listOf(IngredientLine(null, "Peanut butter", 2.0, "tbsp"))), listOf(mom, dad, kid))
        assertFalse(v.isFamily)
        assertEquals(listOf("kid"), v.eaters.map { it.id })
        assertTrue(v.away.isEmpty())
        assertEquals(listOf("Mia — peanuts (Anaphylaxis): Peanut butter"), v.allergyWarnings)
    }

    @Test fun allergyWarningOnlyForThoseEating() {
        val v = MealPlanner.resolve(meal("Satay", ingredients = listOf(IngredientLine(null, "Peanuts", 1.0, "cup")), audience = Audience.Individual(setOf("mom"))), listOf(mom, kid))
        assertTrue(v.allergyWarnings.isEmpty())
    }

    @Test fun lunchesToPack() {
        val pbj = meal("Turkey wrap", MealSlot.LUNCH, Audience.Individual(setOf("kid")), 1.0)
        val d = MealPlanner.day(monday, listOf(pbj, meal("Chili")), listOf(mom, dad, kid))
        // Dad's lunch is provided at work; mom is home.
        assertEquals(listOf("kid"), d.lunches.map { it.eater.id })
        assertEquals("Turkey wrap", d.lunches.single().planned?.name)
        assertEquals(setOf(MealSlot.LUNCH, MealSlot.DINNER), d.meals.keys)
        val tomorrow = MealPlanner.day(monday.plusDays(1), listOf(pbj), listOf(kid))
        assertNull(tomorrow.lunches.single().planned)
    }

    @Test fun shoppingListScalesAddsAndChecksThePantry() {
        val chili = meal("Chili", servings = 8.0, recipeServings = 4.0, ingredients = listOf(
            IngredientLine("f-beef", "Ground beef", 1.0, "lb"), IngredientLine("f-beans", "Beans", 1.0, "can")
        ))
        val tacos = meal("Tacos", servings = 4.0, recipeServings = 4.0, ingredients = listOf(IngredientLine(null, "ground beef", 1.0, "lb")), date = monday.plusDays(1))
        val list = MealPlanner.shoppingList(listOf(chili, tacos), stockedNames = setOf("beans"), stockedFoodIds = emptySet())
        assertEquals(2, list.size)
        val beef = list.first()
        assertEquals("Ground beef", beef.name)
        assertEquals(3.0, beef.quantity, 0.0)
        assertTrue(beef.missing)
        assertEquals(listOf("Chili", "Tacos"), beef.forMeals)
        assertFalse(list[1].missing)
    }

    @Test fun thawWhatIsFrozen() {
        val chili = meal("Chili", ingredients = listOf(IngredientLine(null, "Ground beef", 1.0, "lb"), IngredientLine(null, "Beans", 1.0, "can")))
        assertEquals(listOf("Ground beef"), MealPlanner.toThaw(listOf(chili), listOf(null to "Frozen ground beef")))
    }

    @Test fun servingsText() {
        assertEquals("3", MealPlanner.servings(3.0))
        assertEquals("2.5", MealPlanner.servings(2.5))
        assertEquals("0.33", MealPlanner.servings(0.33))
    }
}
