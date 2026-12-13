package com.prep.app.data

import android.content.Context
import android.content.SharedPreferences
import com.prep.app.logic.Tolerance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Prep's settings: who runs cold or warm (keyed by People's person id), when the evening and
 * morning notifications go out, and last night's plan for the morning to compare against.
 *
 * Tolerance is not a field on the person because it is not a fact about who they are — Health and
 * LifeOps have no use for it — and a People migration to hold one app's dressing preference would
 * be the wrong trade.
 */
class PrepPrefs(context: Context) {

    data class Reminders(
        val eveningOn: Boolean = false,
        val eveningHour: Int = 20,
        val morningOn: Boolean = false,
        val morningHour: Int = 6
    )

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _tolerances = MutableStateFlow(readTolerances())
    val tolerances: StateFlow<Map<String, Tolerance>> = _tolerances.asStateFlow()

    private val _reminders = MutableStateFlow(readReminders())
    val reminders: StateFlow<Reminders> = _reminders.asStateFlow()

    fun setTolerance(personId: String, tolerance: Tolerance) {
        prefs.edit().apply {
            if (tolerance == Tolerance.NORMAL) remove(KEY_PREFIX + personId)
            else putString(KEY_PREFIX + personId, tolerance.key)
        }.apply()
        _tolerances.value = readTolerances()
    }

    fun setReminders(value: Reminders) {
        prefs.edit()
            .putBoolean(KEY_EVENING_ON, value.eveningOn)
            .putInt(KEY_EVENING_HOUR, value.eveningHour.coerceIn(0, 23))
            .putBoolean(KEY_MORNING_ON, value.morningOn)
            .putInt(KEY_MORNING_HOUR, value.morningHour.coerceIn(0, 23))
            .apply()
        _reminders.value = readReminders()
    }

    /** Store the plan the evening notification described, for the morning to compare against. */
    fun saveEveningPlan(date: String, signatures: Map<String, String>) {
        prefs.edit()
            .putString(KEY_EVENING_DATE, date)
            .putString(KEY_EVENING_PLAN, JSONObject(signatures).toString())
            .apply()
    }

    /** Last night's per-person signatures for [date], or null if the evening did not plan it. */
    fun eveningPlanFor(date: String): Map<String, String>? {
        if (prefs.getString(KEY_EVENING_DATE, null) != date) return null
        val json = prefs.getString(KEY_EVENING_PLAN, null) ?: return null
        return runCatching {
            val o = JSONObject(json)
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrNull()
    }

    private fun readTolerances(): Map<String, Tolerance> =
        prefs.all.entries
            .filter { it.key.startsWith(KEY_PREFIX) }
            .associate { it.key.removePrefix(KEY_PREFIX) to Tolerance.fromKey(it.value as? String) }

    private fun readReminders() = Reminders(
        eveningOn = prefs.getBoolean(KEY_EVENING_ON, false),
        eveningHour = prefs.getInt(KEY_EVENING_HOUR, 20),
        morningOn = prefs.getBoolean(KEY_MORNING_ON, false),
        morningHour = prefs.getInt(KEY_MORNING_HOUR, 6)
    )

    companion object {
        const val FILE_NAME = "prep_prefs"
        private const val KEY_PREFIX = "tolerance."
        private const val KEY_EVENING_ON = "reminder.evening.on"
        private const val KEY_EVENING_HOUR = "reminder.evening.hour"
        private const val KEY_MORNING_ON = "reminder.morning.on"
        private const val KEY_MORNING_HOUR = "reminder.morning.hour"
        private const val KEY_EVENING_DATE = "evening.date"
        private const val KEY_EVENING_PLAN = "evening.plan"
    }
}
