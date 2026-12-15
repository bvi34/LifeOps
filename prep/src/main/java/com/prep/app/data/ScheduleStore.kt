package com.prep.app.data

import android.content.Context
import com.google.gson.Gson
import com.prep.app.logic.DayOff
import com.prep.app.logic.ScheduleEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * Each person's ordinary week ("School, Mon–Fri, 7:30–3:15") and the breaks from it ("Winter
 * break, Dec 21 – Jan 2"). One JSON file, `files/prep/schedule.json`, carried by Prep's backup
 * slice. Days off end up pruned a month after they end.
 */
class ScheduleStore(context: Context) {

    /** On disk: dates as text, so Gson never has to reflect into java.time. */
    private data class Off(val id: String, val personId: String?, val from: String, val to: String, val label: String)
    private data class Disk(val entries: List<ScheduleEntry>? = null, val daysOff: List<Off>? = null)

    data class State(val entries: List<ScheduleEntry> = emptyList(), val daysOff: List<DayOff> = emptyList())

    private val file = File(File(context.applicationContext.filesDir, BagStore.DIR_NAME), FILE_NAME)
    private val gson = Gson()
    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    fun saveEntry(entry: ScheduleEntry) = update { s ->
        val e = if (entry.id.isBlank()) entry.copy(id = UUID.randomUUID().toString()) else entry
        if (e.label.isBlank() || e.daysMask == 0 || e.backMinutes <= e.leaveMinutes) return@update s
        s.copy(entries = s.entries.filterNot { it.id == e.id } + e)
    }

    fun removeEntry(id: String) = update { s -> s.copy(entries = s.entries.filterNot { it.id == id }) }

    fun addDayOff(personId: String?, from: LocalDate, to: LocalDate, label: String) = update { s ->
        val clean = label.trim().ifEmpty { "Day off" }
        val (a, b) = if (to.isBefore(from)) to to from else from to to
        s.copy(daysOff = s.daysOff + DayOff(UUID.randomUUID().toString(), personId, a, b, clean))
    }

    fun removeDayOff(id: String) = update { s -> s.copy(daysOff = s.daysOff.filterNot { it.id == id }) }

    @Synchronized
    private fun update(change: (State) -> State) {
        val before = _state.value
        val next = change(before).let { s ->
            val cutoff = LocalDate.now().minusDays(KEEP_DAYS)
            s.copy(daysOff = s.daysOff.filterNot { it.to.isBefore(cutoff) })
        }
        if (next == before) return
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(gson.toJson(Disk(next.entries, next.daysOff.map { Off(it.id, it.personId, it.from.toString(), it.to.toString(), it.label) })))
        tmp.renameTo(file)
        _state.value = next
    }

    private fun read(): State = runCatching {
        if (!file.exists()) return@runCatching State()
        val d = gson.fromJson(file.readText(), Disk::class.java)
        State(
            entries = d.entries.orEmpty().filter { it.id != null && it.personId != null && it.label != null },
            daysOff = d.daysOff.orEmpty().mapNotNull { o ->
                runCatching { DayOff(o.id, o.personId, LocalDate.parse(o.from), LocalDate.parse(o.to), o.label ?: "Day off") }.getOrNull()
            }
        )
    }.getOrDefault(State())

    companion object {
        const val FILE_NAME = "schedule.json"
        private const val KEEP_DAYS = 31L
    }
}
