package com.prep.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lifeops.app.data.model.ForecastPeriod
import com.lifeops.app.data.model.WeatherReport
import com.lifeops.app.data.repository.WeatherRepository
import com.lifeops.app.util.WeatherMath
import com.people.app.data.model.Person
import com.people.app.data.repository.PeopleRepository
import com.prep.app.data.PrepPrefs
import com.prep.app.logic.AgeBand
import com.prep.app.logic.Ages
import com.prep.app.logic.DayConditions
import com.prep.app.logic.HourReading
import com.prep.app.logic.Outfit
import com.prep.app.logic.OutfitAdvisor
import com.prep.app.logic.Tolerance
import com.prep.app.logic.Wearer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime

enum class PrepDay(val label: String) { TODAY("Today"), TOMORROW("Tomorrow") }

data class PersonPrep(
    val person: Person,
    val months: Int?,
    val band: AgeBand,
    val tolerance: Tolerance,
    val outfit: Outfit?
) {
    val ageLine: String
        get() = listOfNotNull(Ages.describe(months), band.label).joinToString(" · ")
}

data class PrepUiState(
    val loading: Boolean = true,
    val day: PrepDay = PrepDay.TODAY,
    val date: LocalDate = LocalDate.now(),
    val placeName: String? = null,
    val conditions: DayConditions? = null,
    /** A forecast exists, but does not reach the chosen day. */
    val forecastShort: Boolean = false,
    val people: List<PersonPrep> = emptyList(),
    val refreshing: Boolean = false,
    val note: String? = null
)

/**
 * Joins the household (People), the forecast (LifeOps' cache) and each person's "runs cold / warm"
 * into one card per person.
 *
 * It follows the same place the home screen's weather tile does — the first tracked location, which
 * is the phone's own whenever the tile has located it — so the tile and Prep never disagree about
 * where "today" is.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PrepViewModel(
    private val people: PeopleRepository,
    private val weather: WeatherRepository,
    private val prefs: PrepPrefs
) : ViewModel() {

    /** After 7 PM the useful question is tomorrow's — prep the night before. */
    private val day = MutableStateFlow(if (LocalTime.now().hour >= EVENING_HOUR) PrepDay.TOMORROW else PrepDay.TODAY)
    private val refreshing = MutableStateFlow(false)
    private val note = MutableStateFlow<String?>(null)
    private var refreshJob: Job? = null

    private val report = weather.observeLocations().flatMapLatest { tracked ->
        val target = tracked.firstOrNull()
        if (target == null) flowOf(null) else weather.observeReport(target.id)
    }

    private val household = people.observePeople()

    val state: StateFlow<PrepUiState> =
        combine(household, report, day, prefs.tolerances, combine(refreshing, note, ::Pair)) {
                roster, report, day, tolerances, (busy, note) ->
            build(roster, report, day, tolerances, busy, note)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrepUiState())

    fun selectDay(value: PrepDay) {
        day.value = value
    }

    fun setTolerance(personId: String, tolerance: Tolerance) = prefs.setTolerance(personId, tolerance)

    /** Top the forecast up when it has aged out — or always, when [force] (the refresh button). */
    fun refresh(force: Boolean = false) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val target = weather.observeLocations().first().firstOrNull() ?: return@launch
            val age = weather.cachedSnapshotAgeMinutes(target.id)
            if (!force && age != null && age < STALE_AFTER_MINUTES) return@launch
            refreshing.value = true
            try {
                note.value = if (weather.refresh(target.id).isSuccess) null
                else "Couldn't refresh — showing the last saved forecast."
            } finally {
                refreshing.value = false
            }
        }
    }

    private fun build(
        roster: List<Person>,
        report: WeatherReport?,
        day: PrepDay,
        tolerances: Map<String, Tolerance>,
        busy: Boolean,
        note: String?
    ): PrepUiState {
        val today = LocalDate.now()
        val date = if (day == PrepDay.TODAY) today else today.plusDays(1)
        val conditions = report?.let { conditionsFor(it, date, today) }
        val members = roster.filter { it.household && !it.archived }
        val cards = members.map { person ->
            val months = Ages.monthsOn(person.birthDate, date)
            val tolerance = tolerances[person.id] ?: Tolerance.NORMAL
            val wearer = Wearer(months, tolerance)
            PersonPrep(
                person = person,
                months = months,
                band = wearer.band,
                tolerance = tolerance,
                outfit = conditions?.let { OutfitAdvisor.dress(it, wearer) }
            )
        }
            // Youngest first: they are the ones somebody else is dressing.
            .sortedWith(compareBy<PersonPrep> { it.months == null }.thenBy { it.months ?: 0 })
        return PrepUiState(
            loading = false,
            day = day,
            date = date,
            placeName = report?.location?.name,
            conditions = conditions,
            forecastShort = report != null && conditions == null,
            people = cards,
            refreshing = busy,
            note = note
        )
    }

    /**
     * The hourly forecast for [date], or — when the hourly product does not reach it — the daily
     * one stood in for it: the night before as the morning's low, the daytime period as the
     * afternoon's high. For today, hours already past are dropped: dressing for a 7 AM that has
     * gone by would put a coat on somebody heading out into a warm noon.
     */
    private fun conditionsFor(report: WeatherReport, date: LocalDate, today: LocalDate): DayConditions? {
        val now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        val hours = report.hourly.mapNotNull { it.toHour() }
        val ahead = hours.filter { date != today || !it.start.isBefore(now) }
        DayConditions.from(ahead, date)?.let { return it }
        // Past 7 PM there is nothing ahead in today's window; null says so rather than
        // re-dressing everybody for a morning that has already happened.
        if (date == today && hours.any { it.start.toLocalDate() == today }) return null
        return DayConditions.from(dailyStandIn(report.daily, date), date)
    }

    private fun dailyStandIn(daily: List<ForecastPeriod>, date: LocalDate): List<HourReading> {
        val dayIndex = daily.indexOfFirst { it.isDaytime && it.localStart()?.toLocalDate() == date }
        if (dayIndex < 0) return emptyList()
        val daytime = daily[dayIndex]
        val night = daily.getOrNull(dayIndex - 1)?.takeIf { !it.isDaytime }
        val morning = (night ?: daytime)
        return listOf(
            morning.toHourAt(date.atTime(DayConditions.DEFAULT_WINDOW.first, 0), overrideForecast = daytime.shortForecast, pct = daytime.precipitationProbabilityPct),
            daytime.toHourAt(date.atTime(15, 0))
        )
    }

    private fun ForecastPeriod.localStart(): LocalDateTime? =
        runCatching { OffsetDateTime.parse(startTime).toLocalDateTime() }.getOrNull()

    private fun ForecastPeriod.toHour(): HourReading? = localStart()?.let { toHourAt(it) }

    private fun ForecastPeriod.toHourAt(
        at: LocalDateTime,
        overrideForecast: String = shortForecast,
        pct: Int? = precipitationProbabilityPct
    ) = HourReading(
        start = at,
        temperatureF = temperatureF,
        feelsLikeF = WeatherMath.feelsLikeRounded(temperatureF, humidityPct, wind.speedMph),
        windMph = wind.speedMph,
        precipPct = pct,
        forecast = overrideForecast
    )

    class Factory(
        private val people: PeopleRepository,
        private val weather: WeatherRepository,
        private val prefs: PrepPrefs
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PrepViewModel(people, weather, prefs) as T
    }

    private companion object {
        const val EVENING_HOUR = 19

        /** The home tile's own threshold, so opening Prep never fetches more eagerly than it does. */
        const val STALE_AFTER_MINUTES = 45L
    }
}
