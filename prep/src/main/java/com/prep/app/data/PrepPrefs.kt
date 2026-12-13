package com.prep.app.data

import android.content.Context
import android.content.SharedPreferences
import com.prep.app.logic.Tolerance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The only thing Prep keeps: whether each person runs cold or warm, keyed by People's person id.
 *
 * It is not a field on the person because it is not a fact about who they are — Health and LifeOps
 * have no use for it — and a People migration to hold one app's dressing preference would be the
 * wrong trade. A person removed from People leaves an orphaned key here, which costs a few bytes
 * and is never read.
 */
class PrepPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _tolerances = MutableStateFlow(read())
    val tolerances: StateFlow<Map<String, Tolerance>> = _tolerances.asStateFlow()

    fun setTolerance(personId: String, tolerance: Tolerance) {
        prefs.edit().apply {
            if (tolerance == Tolerance.NORMAL) remove(KEY_PREFIX + personId)
            else putString(KEY_PREFIX + personId, tolerance.key)
        }.apply()
        _tolerances.value = read()
    }

    private fun read(): Map<String, Tolerance> =
        prefs.all.entries
            .filter { it.key.startsWith(KEY_PREFIX) }
            .associate { it.key.removePrefix(KEY_PREFIX) to Tolerance.fromKey(it.value as? String) }

    companion object {
        const val FILE_NAME = "prep_prefs"
        private const val KEY_PREFIX = "tolerance."
    }
}
