package com.prep.app.data

import android.content.Context
import com.google.gson.Gson
import com.prep.app.logic.Audience
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Who each planned meal is for. The meal itself is a row in LifeOps' weekly menu; this file only
 * adds "for Mia" to the rows that are individual (`files/prep/meals.json`, menu item id → people).
 * A row with no entry here is a family meal — so a dinner planned in LifeOps or Logistics shows
 * up in Prep as a family dinner without anybody telling Prep about it.
 */
class MealStore(context: Context) {

    private data class Disk(val individual: Map<String, List<String>>? = null)

    private val file = File(File(context.applicationContext.filesDir, BagStore.DIR_NAME), FILE_NAME)
    private val gson = Gson()
    private val _state = MutableStateFlow(read())

    /** Menu item id → the people an individual meal is for. */
    val state: StateFlow<Map<String, Set<String>>> = _state.asStateFlow()

    fun audienceOf(menuItemId: String): Audience =
        _state.value[menuItemId]?.takeIf { it.isNotEmpty() }?.let { Audience.Individual(it) } ?: Audience.Family

    fun set(menuItemId: String, audience: Audience) = update { m ->
        when (audience) {
            is Audience.Family -> m - menuItemId
            is Audience.Individual -> if (audience.personIds.isEmpty()) m - menuItemId else m + (menuItemId to audience.personIds)
        }
    }

    fun forget(menuItemId: String) = update { it - menuItemId }

    @Synchronized
    private fun update(change: (Map<String, Set<String>>) -> Map<String, Set<String>>) {
        val before = _state.value
        val next = change(before)
        if (next == before) return
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(gson.toJson(Disk(next.mapValues { it.value.toList() })))
        tmp.renameTo(file)
        _state.value = next
    }

    private fun read(): Map<String, Set<String>> = runCatching {
        if (!file.exists()) emptyMap()
        else gson.fromJson(file.readText(), Disk::class.java).individual.orEmpty()
            .mapValues { it.value.orEmpty().filterNotNull().toSet() }.filterValues { it.isNotEmpty() }
    }.getOrDefault(emptyMap())

    companion object {
        const val FILE_NAME = "meals.json"
    }
}
