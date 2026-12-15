package com.prep.app.data

import com.health.app.HealthApp
import com.health.app.data.repository.HealthRepository
import com.health.app.logic.AllergyKind
import com.health.app.logic.AllergySeverity
import com.health.app.logic.ReminderMode
import com.lifeops.app.LifeOpsApp
import com.lifeops.app.data.model.ForecastPeriod
import com.lifeops.app.data.model.TaskStatus
import com.lifeops.app.data.model.WeatherReport
import com.lifeops.app.util.WeatherMath
import com.logistics.app.LogisticsApp
import com.people.app.PeopleApp
import com.prep.app.logic.Audience
import com.prep.app.logic.Eater
import com.prep.app.logic.FoodAllergy
import com.prep.app.logic.IngredientLine
import com.prep.app.logic.MealDay
import com.prep.app.logic.MealPlanner
import com.prep.app.logic.MealSlot
import com.prep.app.logic.NeededLine
import com.prep.app.logic.PlannedMeal
import com.prep.app.logic.Schedules
import com.prep.app.logic.SunTimes
import com.prep.app.logic.AlertInfo
import com.prep.app.logic.Ages
import com.prep.app.logic.DayConditions
import com.prep.app.logic.HealthInfo
import com.prep.app.logic.HourReading
import com.prep.app.logic.MedTime
import com.prep.app.logic.PersonInput
import com.prep.app.logic.PlanEvent
import com.prep.app.logic.PlanInput
import com.prep.app.logic.PollenType
import com.prep.app.logic.Tolerance
import com.prep.app.logic.Unwell
import android.app.Application
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Everything a plan is made from, gathered from the apps that own it.
 *
 * Each person is the People row; their *other* rows — LifeOps' (calendar, tasks, sun sensitivity)
 * and Health's (illness, medicines, allergies, conditions) — are found by the `personKey` the sync
 * seam stamps on all three, which is the same identity those apps use to agree with each other. A
 * person with no LifeOps or Health row simply contributes nothing from that app.
 *
 * Every source is read once per call and every one is optional: a Health that throws, or a
 * forecast that is missing, leaves that part of the plan empty rather than failing the screen.
 * Used by both the screen and the notification workers, so they can never disagree.
 */
class PrepSources(
    private val app: Application,
    private val prefs: PrepPrefs,
    private val bag: BagStore,
    private val pollen: PollenRepository,
    private val schedules: ScheduleStore,
    private val mealStore: MealStore
) {

    data class Loaded(
        val input: PlanInput,
        val placeName: String?,
        val hasForecast: Boolean,
        val pollenStatus: PollenRepository.Status,
        val pollenMessage: String?,
        val householdSize: Int,
        val missingBirthDates: Boolean
    )

    private val people get() = PeopleApp.get(app).repository
    private val lifeOps get() = LifeOpsApp.get(app)

    /** The forecast the home tile follows: the first tracked place, the phone's own when known. */
    suspend fun report(): WeatherReport? {
        val weather = lifeOps.weatherRepository
        val target = weather.observeLocations().first().firstOrNull() ?: return null
        return weather.getCachedReport(target.id)
    }

    /** Top the forecast up when older than [maxAgeMinutes]; returns false only on a failed fetch. */
    suspend fun refreshWeatherIfStale(maxAgeMinutes: Long = STALE_AFTER_MINUTES, force: Boolean = false): Boolean {
        val weather = lifeOps.weatherRepository
        val target = weather.observeLocations().first().firstOrNull() ?: return true
        val age = weather.cachedSnapshotAgeMinutes(target.id)
        if (!force && age != null && age < maxAgeMinutes) return true
        return weather.refresh(target.id).isSuccess
    }

    suspend fun load(date: LocalDate, forcePollen: Boolean = false): Loaded {
        val now = LocalDateTime.now()
        val report = runCatching { report() }.getOrNull()
        val roster = people.observePeople().first().filter { it.household && !it.archived }
        val tolerances = prefs.tolerances.value
        val bagState = bag.state.value

        val lifeOpsIds = runCatching {
            lifeOps.personRepository.bindingCandidates().mapNotNull { c -> c.personKey?.let { it to c.localId } }.toMap()
        }.getOrDefault(emptyMap())
        val blocks = runCatching { lifeOps.busyBlockRepository.observeAll().first() }.getOrDefault(emptyList())

        val health = runCatching { HealthApp.get(app).repository }.getOrNull()
        val healthIds = runCatching {
            health?.profiles?.bindingCandidates()?.mapNotNull { c -> c.personKey?.let { it to c.localId } }?.toMap()
        }.getOrNull().orEmpty()

        val sched = schedules.state.value
        val menu = runCatching { menuFor(date) }.getOrDefault(emptyList())

        val pollenResult = report?.location?.let {
            pollen.load(it.latitude, it.longitude, force = forcePollen)
        } ?: PollenRepository.Result(emptyList(), PollenRepository.Status.FAILED)

        val inputs = roster.map { person ->
            val lifeOpsId = lifeOpsIds[person.personKey]
            val all = lifeOpsId?.let { eventsFor(it, date, blocks) }.orEmpty()
            val off = Schedules.offReason(sched.daysOff, person.id, date, all.map { it.title } + householdOffTitles(blocks, date))
            val entry = Schedules.entryFor(sched.entries, person.id, date)
            PersonInput(
                id = person.id,
                name = person.name,
                months = Ages.monthsOn(person.birthDate, date),
                tolerance = tolerances[person.id] ?: Tolerance.NORMAL,
                sunSensitive = lifeOpsId?.let { sunSensitive(it) } ?: false,
                events = all.filterNot { Schedules.isOffTitle(it.title) },
                health = healthIds[person.personKey]?.let { id -> health?.let { healthFor(it, id) } } ?: HealthInfo(),
                bag = bagState.entriesFor(person.id, date),
                colorArgb = person.colorArgb,
                schedule = entry.takeIf { off == null },
                offLabel = off,
                packedLunch = menu.firstOrNull { m ->
                    MealSlot.fromKey(m.mealType) == MealSlot.LUNCH && person.id in mealStore.state.value[m.id].orEmpty()
                }?.mealName
            )
        }

        return Loaded(
            input = PlanInput(
                date = date,
                hours = report?.let { hoursFor(it, date) }.orEmpty(),
                notBefore = if (date == now.toLocalDate()) now else null,
                alerts = report?.alerts.orEmpty().map { a ->
                    AlertInfo(a.event, a.severity.rank, a.headline, a.onset?.let { localTime(it) }, a.expires?.let { localTime(it) })
                },
                pollen = pollenResult.forDate(date),
                people = inputs,
                sun = report?.location?.let { SunTimes.of(date, it.latitude, it.longitude, ZoneId.systemDefault()) }
            ),
            placeName = report?.location?.name,
            hasForecast = report != null,
            pollenStatus = pollenResult.status,
            pollenMessage = pollenResult.message,
            householdSize = roster.size,
            missingBirthDates = roster.any { Ages.parse(it.birthDate) == null }
        )
    }

    // --- LifeOps ---------------------------------------------------------------------------

    private suspend fun sunSensitive(lifeOpsId: String): Boolean = runCatching {
        lifeOps.personRepository.entityById(lifeOpsId)?.sunSensitivity == "high"
    }.getOrDefault(false)

    private suspend fun eventsFor(
        lifeOpsId: String,
        date: LocalDate,
        blocks: List<com.lifeops.app.data.model.BusyBlock>
    ): List<PlanEvent> {
        val bit = 1 shl (date.dayOfWeek.value - 1)
        val timed = blocks
            .filter { it.personId == lifeOpsId || lifeOpsId in it.peopleIds }
            .filter { b -> if (b.specificDate != null) b.specificDate == date.toString() else b.daysMask and bit != 0 }
            .sortedBy { it.startMinutes }
            .map { b -> PlanEvent(b.title, minutes(b.startMinutes), minutes(b.endMinutes)) }
        val tasks = runCatching {
            lifeOps.personRepository.observeTasksForPerson(lifeOpsId).first()
                .filter { it.dueDate?.take(10) == date.toString() && it.status == TaskStatus.PENDING }
                .map { PlanEvent(it.title) }
        }.getOrDefault(emptyList())
        return timed + tasks
    }

    private fun minutes(m: Int): LocalTime = LocalTime.of((m / 60).coerceIn(0, 23), (m % 60).coerceIn(0, 59))

    /** Untagged one-off calendar entries that say the day is off ("No school", "Snow day"). */
    private fun householdOffTitles(blocks: List<com.lifeops.app.data.model.BusyBlock>, date: LocalDate): List<String> =
        blocks.filter { it.personId == null && it.peopleIds.isEmpty() && it.specificDate == date.toString() }
            .map { it.title }.filter { Schedules.isOffTitle(it) }

    // --- Meals -----------------------------------------------------------------------------

    private suspend fun menuFor(date: LocalDate) = lifeOps.weeklyMenuRepository.getForDate(date.toString())

    data class Person(val id: String, val name: String, val colorArgb: Long)
    data class RecipeChoice(val id: String, val name: String, val servings: Double)

    data class MealWeek(
        val from: LocalDate,
        val days: List<MealDay>,
        val shopping: List<NeededLine>,
        /** Date → what to take out of the freezer the night before it. */
        val thaw: Map<LocalDate, List<String>>,
        val people: List<Person>,
        val recipes: List<RecipeChoice>,
        /** Recipe ids on the menu whose ingredients are not all on the shelf. */
        val recipesMissing: Set<String>,
        val pantryAvailable: Boolean
    )

    /**
     * [days] days of the menu from [from], each resolved against who is home that day: their
     * schedule (unless the day is off), their calendar, their food allergies.
     */
    suspend fun loadMeals(from: LocalDate, days: Int = 7): MealWeek {
        val roster = people.observePeople().first().filter { it.household && !it.archived }
        val sched = schedules.state.value
        val overlay = mealStore.state.value
        val lifeOpsIds = runCatching {
            lifeOps.personRepository.bindingCandidates().mapNotNull { c -> c.personKey?.let { it to c.localId } }.toMap()
        }.getOrDefault(emptyMap())
        val blocks = runCatching { lifeOps.busyBlockRepository.observeAll().first() }.getOrDefault(emptyList())
        val health = runCatching { HealthApp.get(app).repository }.getOrNull()
        val healthIds = runCatching {
            health?.profiles?.bindingCandidates()?.mapNotNull { c -> c.personKey?.let { it to c.localId } }?.toMap()
        }.getOrNull().orEmpty()
        val allergies = roster.associate { p ->
            p.id to (healthIds[p.personKey]?.let { id -> health?.let { foodAllergies(it, id) } }.orEmpty())
        }

        val recipes = lifeOps.recipeRepository
        val foods = lifeOps.foodItemRepository
        val recipeCache = HashMap<String, Pair<Double, List<IngredientLine>>?>()
        suspend fun recipe(id: String) = recipeCache.getOrPut(id) {
            runCatching {
                val r = recipes.getById(id) ?: return@runCatching null
                val lines = recipes.observeIngredients(id).first().map { ing ->
                    val food = foods.getById(ing.foodItemId)
                    IngredientLine(
                        ing.foodItemId, food?.name ?: "Unknown food", ing.quantity,
                        if (ing.unit == com.lifeops.app.data.model.IngredientUnit.GRAM) "g" else (food?.servingUnit ?: "serving")
                    )
                }
                r.servings to lines
            }.getOrNull()
        }

        val dates = (0 until days).map { from.plusDays(it.toLong()) }
        val meals = mutableListOf<PlannedMeal>()
        dates.forEach { date ->
            runCatching { menuFor(date) }.getOrDefault(emptyList()).forEach { item ->
                val r = item.recipeId?.let { recipe(it) }
                meals += PlannedMeal(
                    menuItemId = item.id,
                    date = date,
                    slot = MealSlot.fromKey(item.mealType),
                    name = item.mealName,
                    recipeId = item.recipeId,
                    plannedServings = item.plannedServings,
                    recipeServings = r?.first,
                    ingredients = r?.second.orEmpty(),
                    audience = overlay[item.id]?.takeIf { it.isNotEmpty() }?.let { Audience.Individual(it) } ?: Audience.Family
                )
            }
        }

        val mealDays = dates.map { date ->
            val eaters = roster.map { p ->
                val events = lifeOpsIds[p.personKey]?.let { eventsFor(it, date, blocks) }.orEmpty()
                val off = Schedules.offReason(sched.daysOff, p.id, date, events.map { it.title } + householdOffTitles(blocks, date))
                Eater(
                    id = p.id,
                    name = p.name,
                    months = Ages.monthsOn(p.birthDate, date),
                    allergies = allergies[p.id].orEmpty(),
                    schedule = if (off == null) Schedules.entryFor(sched.entries, p.id, date) else null,
                    events = events.filter { it.start != null && !Schedules.isOffTitle(it.title) }
                )
            }
            MealPlanner.day(date, meals, eaters)
        }

        val pantry = runCatching { LogisticsApp.get(app).pantryRepository.observeItems().first() }.getOrNull()
        val stocked = pantry.orEmpty().filter { it.quantity > 0.0 }
        val frozen = stocked.filter { p ->
            listOfNotNull(p.category, p.name, p.note).any { "frozen" in it.lowercase() || "freezer" in it.lowercase() }
        }.map { it.foodItemId to it.name }
        val shopping = MealPlanner.shoppingList(meals, stocked.map { it.name }.toSet(), stocked.mapNotNull { it.foodItemId }.toSet())
        val missingNames = shopping.filter { it.missing }.map { it.name }.toSet()

        return MealWeek(
            from = from,
            days = mealDays,
            shopping = if (pantry == null) shopping.map { it.copy(missing = true) } else shopping,
            thaw = dates.associateWith { d -> MealPlanner.toThaw(meals.filter { it.date == d }, frozen) }.filterValues { it.isNotEmpty() },
            people = roster.map { Person(it.id, it.name, it.colorArgb) },
            recipes = runCatching { recipes.observeAll().first() }.getOrDefault(emptyList())
                .map { RecipeChoice(it.id, it.name, it.servings) }.sortedBy { it.name.lowercase() },
            recipesMissing = meals.filter { m -> m.recipeId != null && m.ingredients.any { it.name in missingNames } }
                .mapNotNull { it.recipeId }.toSet(),
            pantryAvailable = pantry != null
        )
    }

    /** Plans a meal into LifeOps' menu and records who it is for. */
    suspend fun planMeal(date: LocalDate, slot: MealSlot, recipeId: String?, name: String?, servings: Double, audience: Audience) {
        val item = lifeOps.mealPlanService.plan(date.toString(), recipeId, name, servings, slot.key)
        mealStore.set(item.id, audience)
    }

    suspend fun unplanMeal(menuItemId: String) {
        lifeOps.mealPlanService.unplan(menuItemId)
        mealStore.forget(menuItemId)
    }

    /** Puts each listed recipe's missing ingredients on Logistics' grocery list; returns lines added. */
    suspend fun addMissingToGrocery(recipeIds: Collection<String>): Int {
        val pantry = LogisticsApp.get(app).pantryRepository
        return recipeIds.distinct().sumOf { runCatching { pantry.addRecipeMissingToGrocery(it) }.getOrDefault(0) }
    }

    private suspend fun foodAllergies(repo: HealthRepository, profileId: String): List<FoodAllergy> = runCatching {
        repo.standingRecord.standingRecordOnce(profileId).allergies
            .filter { it.kind == AllergyKind.FOOD }
            .map { FoodAllergy(it.substance, it.severity.label, it.severity.isDangerous) }
    }.getOrDefault(emptyList())

    // --- Health ----------------------------------------------------------------------------

    private suspend fun healthFor(repo: HealthRepository, profileId: String): HealthInfo = runCatching {
        val zone = ZoneId.systemDefault()
        val open = repo.episodes.observeOpenEpisode(profileId).first()
        val meds = repo.medications.observeMedications(profileId).first()
            .filter { it.active && it.reminderMode == ReminderMode.FIXED_TIMES }
            .flatMap { m -> m.reminderTimes.map { MedTime(m.name, it) } }
        val record = repo.standingRecord.standingRecordOnce(profileId)
        HealthInfo(
            unwell = open?.let { Unwell(it.title, Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate()) },
            meds = meds,
            anaphylaxis = record.allergies.any { it.severity == AllergySeverity.ANAPHYLAXIS },
            pollenAllergy = record.allergies.mapNotNull { PollenType.forAllergy(it.substance) }.flatten().toSet(),
            asthma = record.currentConditions.any { "asthma" in it.name.lowercase() }
        )
    }.getOrDefault(HealthInfo())

    // --- Weather ---------------------------------------------------------------------------

    /**
     * The hourly forecast, or — for a day the hourly product does not reach — the daily periods
     * standing in: the night before as the morning's low, the daytime period as the afternoon's high.
     */
    private fun hoursFor(report: WeatherReport, date: LocalDate): List<HourReading> {
        val hourly = report.hourly.mapNotNull { it.toHour() }
        if (hourly.any { it.start.toLocalDate() == date }) return hourly
        val daily = report.daily
        val dayIndex = daily.indexOfFirst { it.isDaytime && it.localStart()?.toLocalDate() == date }
        if (dayIndex < 0) return hourly
        val daytime = daily[dayIndex]
        val morning = daily.getOrNull(dayIndex - 1)?.takeIf { !it.isDaytime } ?: daytime
        return listOf(
            morning.toHourAt(date.atTime(DayConditions.DEFAULT_WINDOW.first, 0), daytime.shortForecast, daytime.precipitationProbabilityPct, daytime.uvIndex),
            daytime.toHourAt(date.atTime(13, 0), uv = daytime.uvIndex),
            daytime.toHourAt(date.atTime(15, 0), uv = null)
        )
    }

    private fun ForecastPeriod.localStart(): LocalDateTime? =
        runCatching { OffsetDateTime.parse(startTime).toLocalDateTime() }.getOrNull()

    private fun ForecastPeriod.toHour(): HourReading? = localStart()?.let { toHourAt(it) }

    private fun ForecastPeriod.toHourAt(
        at: LocalDateTime,
        forecast: String = shortForecast,
        pct: Int? = precipitationProbabilityPct,
        uv: Int? = uvIndex
    ) = HourReading(
        start = at,
        temperatureF = temperatureF,
        feelsLikeF = WeatherMath.feelsLikeRounded(temperatureF, humidityPct, wind.speedMph),
        windMph = wind.speedMph,
        precipPct = pct,
        forecast = forecast,
        uvIndex = uv
    )

    private fun localTime(iso: String): LocalDateTime? =
        runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() }.getOrNull()

    companion object {
        /** The home tile's own threshold, so Prep never fetches more eagerly than it does. */
        const val STALE_AFTER_MINUTES = 45L
    }
}
