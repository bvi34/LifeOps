package com.prep.app.data

import android.content.Context
import com.google.gson.Gson
import com.prep.app.logic.BagEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

/**
 * The household's own checklist items, and which lines of each day's list have been ticked.
 *
 * One small JSON file (`files/prep/bag.json`) rather than a database: a family has a handful of
 * recurring items per person — gym bag on Tuesdays, library book on Thursdays — and a few one-offs,
 * and the file is carried whole by Prep's backup slice. Ticks are kept for a week and then dropped;
 * one-off items a week after their day.
 */
class BagStore(context: Context) {

    data class Item(
        val id: String,
        val personId: String,
        val label: String,
        /** Weekdays it recurs on, bit 0 = Monday … bit 6 = Sunday; 0 for a one-off. */
        val daysMask: Int = 0,
        /** yyyy-MM-dd for a one-off, else null. */
        val date: String? = null
    ) {
        fun appliesOn(day: LocalDate): Boolean =
            if (date != null) date == day.toString() else daysMask and (1 shl (day.dayOfWeek.value - 1)) != 0
    }

    data class State(
        val items: List<Item> = emptyList(),
        /** yyyy-MM-dd → "personId/checkKey" ticked that day. */
        val ticks: Map<String, Set<String>> = emptyMap()
    ) {
        fun entriesFor(personId: String, day: LocalDate): List<BagEntry> =
            items.filter { it.personId == personId && it.appliesOn(day) }
                .map { BagEntry(it.id, it.label, recurring = it.date == null) }

        fun isTicked(day: LocalDate, personId: String, key: String): Boolean =
            ticks[day.toString()].orEmpty().contains("$personId/$key")
    }

    private val file = File(File(context.applicationContext.filesDir, DIR_NAME), FILE_NAME)
    private val gson = Gson()
    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    fun add(personId: String, label: String, days: Set<DayOfWeek>, onlyOn: LocalDate?) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        val mask = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }
        val item = Item(
            id = UUID.randomUUID().toString(),
            personId = personId,
            label = clean,
            daysMask = if (onlyOn != null) 0 else mask,
            date = onlyOn?.toString()
        )
        if (item.daysMask == 0 && item.date == null) return
        update { it.copy(items = it.items + item) }
    }

    fun remove(itemId: String) = update { s -> s.copy(items = s.items.filterNot { it.id == itemId }) }

    fun setTicked(day: LocalDate, personId: String, key: String, ticked: Boolean) = update { s ->
        val k = day.toString()
        val current = s.ticks[k].orEmpty()
        val next = if (ticked) current + "$personId/$key" else current - "$personId/$key"
        s.copy(ticks = s.ticks + (k to next))
    }

    @Synchronized
    private fun update(change: (State) -> State) {
        val next = prune(change(_state.value))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(gson.toJson(next))
        tmp.renameTo(file)
        _state.value = next
    }

    private fun prune(s: State): State {
        val cutoff = LocalDate.now().minusDays(KEEP_DAYS)
        fun old(date: String) = runCatching { LocalDate.parse(date).isBefore(cutoff) }.getOrDefault(true)
        return s.copy(
            items = s.items.filterNot { it.date != null && old(it.date) },
            ticks = s.ticks.filterKeys { !old(it) }.filterValues { it.isNotEmpty() }
        )
    }

    private fun read(): State = runCatching {
        if (!file.exists()) State() else gson.fromJson(file.readText(), State::class.java)
            // Gson leaves absent fields null whatever Kotlin says; rebuild with defaults.
            .let { State(it.items ?: emptyList(), it.ticks ?: emptyMap()) }
    }.getOrDefault(State())

    companion object {
        const val DIR_NAME = "prep"
        const val FILE_NAME = "bag.json"
        private const val KEEP_DAYS = 7L
    }
}
