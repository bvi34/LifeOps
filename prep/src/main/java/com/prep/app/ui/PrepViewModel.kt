package com.prep.app.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lifeops.app.LifeOpsApp
import com.lifeops.app.util.DateUtil
import com.prep.app.data.ScheduleStore
import com.prep.app.logic.ScheduleEntry
import com.people.app.PeopleApp
import com.prep.app.PrepApp
import com.prep.app.data.PollenRepository
import com.prep.app.data.PrepPrefs
import com.prep.app.logic.DayPlan
import com.prep.app.logic.NightBefore
import com.prep.app.logic.NightItem
import com.prep.app.logic.PrepPlanner
import com.prep.app.logic.Tolerance
import com.prep.app.notify.PrepReminders
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

enum class PrepDay(val label: String) { TODAY("Today"), TOMORROW("Tomorrow") }

/** What the screen draws. [plan] is null only until the first load lands. */
data class PrepUiState(
    val loading: Boolean = true,
    val day: PrepDay = PrepDay.TODAY,
    val date: LocalDate = LocalDate.now(),
    val plan: DayPlan? = null,
    val placeName: String? = null,
    val hasForecast: Boolean = false,
    val pollenStatus: PollenRepository.Status = PollenRepository.Status.NO_KEY,
    val pollenMessage: String? = null,
    val householdSize: Int = 0,
    val missingBirthDates: Boolean = false,
    val refreshing: Boolean = false,
    val note: String? = null,
    /** Tomorrow only: tonight's checklist. */
    val night: List<NightItem> = emptyList()
) {
    /** After 7 PM, tomorrow's list is "lay it out tonight" rather than "get dressed". */
    val nightBefore: Boolean get() = day == PrepDay.TOMORROW
}

/**
 * Loads a plan whenever anything it is made from moves — the day picked, the household, the
 * forecast, a tolerance, the household's checklist items — and keeps the day's ticks beside it.
 * The plan itself is [PrepPlanner]'s, from [com.prep.app.data.PrepSources], exactly as the
 * notifications make it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PrepViewModel(private val app: Application) : ViewModel() {

    private val prep = PrepApp.get(app)

    private val day = MutableStateFlow(if (LocalTime.now().hour >= EVENING_HOUR) PrepDay.TOMORROW else PrepDay.TODAY)
    private val reload = MutableStateFlow(0)
    private val refreshing = MutableStateFlow(false)
    private val note = MutableStateFlow<String?>(null)
    private var refreshJob: Job? = null
    private var forcePollen = false

    private val roster = PeopleApp.get(app).repository.observePeople()

    private val forecast = LifeOpsApp.get(app).weatherRepository.let { weather ->
        weather.observeLocations().flatMapLatest { tracked ->
            tracked.firstOrNull()?.let { weather.observeReport(it.id).map { r -> r?.fetchedAt } } ?: flowOf(null)
        }
    }

    private val bagItems = prep.bag.state.map { it.items }.distinctUntilChanged()

    /** This week's and next week's menu rows: a packed lunch planned elsewhere shows up here. */
    private val menu = LifeOpsApp.get(app).weeklyMenuRepository.let { repo ->
        val monday = DateUtil.weekStartFor(LocalDate.now())
        combine(repo.observeWeek(monday.toString()), repo.observeWeek(monday.plusWeeks(1).toString())) { a, b -> a + b }
    }

    private val ownFiles = combine(bagItems, reload, prep.schedules.state, prep.meals.state, menu) { a, b, c, d, e -> listOf(a, b, c, d, e) }

    private val loaded = combine(day, roster, forecast, prep.prefs.tolerances, ownFiles) { d, _, _, _, _ -> d }
        .mapLatest { d ->
            val date = dateFor(d)
            val result = prep.sources.load(date, forcePollen = forcePollen.also { forcePollen = false })
            val plan = PrepPlanner.plan(result.input)
            val night = if (d == PrepDay.TOMORROW) {
                val thaw = runCatching { prep.sources.loadMeals(date, days = 1).thaw[date].orEmpty() }.getOrDefault(emptyList())
                NightBefore.build(plan, thaw, prep.bag.state.value.entriesFor(NightBefore.OWNER, date))
            } else emptyList()
            Loaded(d, date, result, plan, night)
        }

    private data class Loaded(
        val day: PrepDay,
        val date: LocalDate,
        val result: com.prep.app.data.PrepSources.Loaded,
        val plan: DayPlan,
        val night: List<NightItem>
    )

    val state: StateFlow<PrepUiState> =
        combine(loaded, refreshing, note) { l, busy, message ->
            val result = l.result
            PrepUiState(
                loading = false,
                day = l.day,
                date = l.date,
                plan = l.plan,
                night = l.night,
                placeName = result.placeName,
                hasForecast = result.hasForecast,
                pollenStatus = result.pollenStatus,
                pollenMessage = result.pollenMessage,
                householdSize = result.householdSize,
                missingBirthDates = result.missingBirthDates,
                refreshing = busy,
                note = message
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrepUiState())

    /** Ticks for whatever day is showing, kept apart so ticking never reloads the plan. */
    val ticks: StateFlow<Set<String>> = combine(day, prep.bag.state) { d, s -> s.ticks[dateFor(d).toString()].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val reminders: StateFlow<PrepPrefs.Reminders> = prep.prefs.reminders

    /** The household, for the schedule editor: (People id, name), in People's order. */
    val household: StateFlow<List<Pair<String, String>>> = roster
        .map { list -> list.filter { it.household && !it.archived }.map { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val schedules: StateFlow<ScheduleStore.State> = prep.schedules.state

    fun saveSchedule(entry: ScheduleEntry) = prep.schedules.saveEntry(entry)
    fun removeSchedule(id: String) = prep.schedules.removeEntry(id)
    fun addDayOff(personId: String?, from: LocalDate, to: LocalDate, label: String) = prep.schedules.addDayOff(personId, from, to, label)
    fun removeDayOff(id: String) = prep.schedules.removeDayOff(id)

    fun selectDay(value: PrepDay) {
        day.value = value
    }

    fun setTolerance(personId: String, tolerance: Tolerance) = prep.prefs.setTolerance(personId, tolerance)

    fun toggle(personId: String, key: String, ticked: Boolean) =
        prep.bag.setTicked(dateFor(day.value), personId, key, ticked)

    fun addItem(personId: String, label: String, days: Set<DayOfWeek>, justThisDay: Boolean) =
        prep.bag.add(personId, label, days, if (justThisDay) dateFor(day.value) else null)

    fun removeItem(itemId: String) = prep.bag.remove(itemId)

    fun setReminders(value: PrepPrefs.Reminders) {
        prep.prefs.setReminders(value)
        PrepReminders.sync(app, value)
    }

    fun hasPollenKey(): Boolean = prep.pollenKey.read() != null

    fun savePollenKey(value: String) {
        prep.pollenKey.save(value)
        forcePollen = true
        reload.value++
    }

    fun clearPollenKey() {
        prep.pollenKey.clear()
        reload.value++
    }

    /** Top the forecast up when it has aged out — or always, when [force] (the refresh button). */
    fun refresh(force: Boolean = false) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            refreshing.value = true
            try {
                val ok = prep.sources.refreshWeatherIfStale(force = force)
                note.value = if (ok) null else "Couldn't refresh — showing the last saved forecast."
                if (force) forcePollen = true
                // Calendar, Health and People are read on each load; pick up edits made elsewhere.
                reload.value++
            } finally {
                refreshing.value = false
            }
        }
    }

    private fun dateFor(d: PrepDay): LocalDate = LocalDate.now().let { if (d == PrepDay.TODAY) it else it.plusDays(1) }

    class Factory(private val app: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = PrepViewModel(app) as T
    }

    private companion object {
        const val EVENING_HOUR = 19
    }
}
