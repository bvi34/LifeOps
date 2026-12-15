package com.prep.app.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lifeops.app.LifeOpsApp
import com.lifeops.app.util.DateUtil
import com.logistics.app.LogisticsApp
import com.people.app.PeopleApp
import com.prep.app.PrepApp
import com.prep.app.data.PrepSources
import com.prep.app.logic.Audience
import com.prep.app.logic.MealSlot
import com.prep.app.logic.NightBefore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class MealsUiState(
    val loading: Boolean = true,
    val week: PrepSources.MealWeek? = null,
    val note: String? = null
) {
    val isThisWeek: Boolean get() = week?.from == LocalDate.now()
}

/**
 * The Meals tab: seven days of LifeOps' menu from [from], resolved against who is home. Reloads
 * whenever the menu, the household, the schedules, who-each-meal-is-for or the pantry moves.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MealsViewModel(private val app: Application) : ViewModel() {

    private val prep = PrepApp.get(app)
    private val from = MutableStateFlow(LocalDate.now())
    private val reload = MutableStateFlow(0)
    private val note = MutableStateFlow<String?>(null)

    private val menu = LifeOpsApp.get(app).weeklyMenuRepository.let { repo ->
        from.flatMapLatest { f ->
            val monday = DateUtil.weekStartFor(f)
            combine(repo.observeWeek(monday.toString()), repo.observeWeek(monday.plusWeeks(1).toString())) { a, b -> a.size + b.size to (a + b).hashCode() }
        }
    }

    private val pantry = runCatching { LogisticsApp.get(app).pantryRepository.observeItems().map { it.hashCode() } }
        .getOrElse { flowOf(0) }

    private val roster = PeopleApp.get(app).repository.observePeople()

    private val others = combine(roster, pantry, reload, LifeOpsApp.get(app).recipeRepository.observeAll()) { _, _, _, _ -> Unit }

    val state: StateFlow<MealsUiState> =
        combine(from, menu, prep.meals.state, prep.schedules.state, others) { f, _, _, _, _ -> f }
            .mapLatest { f -> prep.sources.loadMeals(f) }
            .let { weeks -> combine(weeks, note) { w, n -> MealsUiState(loading = false, week = w, note = n) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MealsUiState())

    /** Tonight's ticks (stored against tomorrow), shared with the Day tab's Tonight list. */
    val tonightTicks: StateFlow<Set<String>> = prep.bag.state
        .map { s -> s.ticks[LocalDate.now().plusDays(1).toString()].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun tickTonight(key: String, ticked: Boolean) =
        prep.bag.setTicked(LocalDate.now().plusDays(1), NightBefore.OWNER, key, ticked)

    fun shift(weeks: Int) {
        from.value = if (weeks == 0) LocalDate.now() else from.value.plusWeeks(weeks.toLong())
    }

    fun plan(date: LocalDate, slot: MealSlot, recipeId: String?, name: String?, servings: Double, audience: Audience) = launch("Couldn't plan that meal") {
        prep.sources.planMeal(date, slot, recipeId, name, servings, audience)
    }

    fun unplan(menuItemId: String) = launch("Couldn't take that meal off the menu") { prep.sources.unplanMeal(menuItemId) }

    fun setAudience(menuItemId: String, audience: Audience) = prep.meals.set(menuItemId, audience)

    fun addMissingToGrocery() = launch("Couldn't reach the grocery list") {
        val ids = state.value.week?.recipesMissing.orEmpty()
        val added = prep.sources.addMissingToGrocery(ids)
        note.value = if (added == 0) "Everything is already on the shelf or the list" else "Added $added to the grocery list"
    }

    fun dismissNote() {
        note.value = null
    }

    private fun launch(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { note.value = failure + (it.message?.let { m -> " — $m" } ?: "") }
            reload.value++
        }
    }

    class Factory(private val app: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MealsViewModel(app) as T
    }
}
