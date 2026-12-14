package com.prep.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.operations.suite.ui.pickers.SuiteDateButton
import com.operations.suite.ui.pickers.SuiteTimeButton
import com.prep.app.data.ScheduleStore
import com.prep.app.logic.DayOff
import com.prep.app.logic.ScheduleEntry
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** What the schedule tab can ask for. */
class ScheduleActions(
    val save: (ScheduleEntry) -> Unit,
    val remove: (String) -> Unit,
    val addDayOff: (personId: String?, from: LocalDate, to: LocalDate, label: String) -> Unit,
    val removeDayOff: (String) -> Unit
)

/**
 * Each person's ordinary week — where they go, when they leave and get back, whether lunch is
 * provided — and the days that break it. The Day tab dresses people for these hours, and the
 * Meals tab works out who is home for lunch and dinner from them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    household: List<Pair<String, String>>,
    state: ScheduleStore.State,
    actions: ScheduleActions,
    bottomBar: @Composable () -> Unit
) {
    var editing by remember { mutableStateOf<ScheduleEntry?>(null) }
    var addingOff by remember { mutableStateOf(false) }
    val names = household.toMap()
    Scaffold(topBar = { TopAppBar(title = { Text("Schedules") }) }, bottomBar = bottomBar) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (household.isEmpty()) {
                item { Muted("Tick people as household members in People to give them a schedule.") }
            }
            items(household, key = { it.first }) { (id, name) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        val mine = state.entries.filter { it.personId == id }
                        if (mine.isEmpty()) Muted("No regular schedule — dressed for 7 AM–7 PM")
                        mine.forEach { e ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(e.describe(), style = MaterialTheme.typography.bodyLarge)
                                    Muted(daysText(e.daysMask) + if (e.lunchProvided) " · lunch provided" else " · packs a lunch")
                                }
                                TextButton(onClick = { editing = e }) { Text("Edit") }
                                IconButton(onClick = { actions.remove(e.id) }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Remove ${e.label}")
                                }
                            }
                        }
                        TextButton(onClick = {
                            editing = ScheduleEntry("", id, "", 0b0011111, 7 * 60 + 30, 15 * 60)
                        }, contentPadding = PaddingValues(0.dp)) { Text("+ Add a schedule") }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Days off", style = MaterialTheme.typography.titleMedium)
                        Muted(
                            "Breaks, teacher workdays, holidays. Calendar entries in LifeOps titled like " +
                                "\"No school\" or \"Snow day\" count too, without being added here."
                        )
                        state.daysOff.sortedBy { it.from }.forEach { off ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(off.label, style = MaterialTheme.typography.bodyLarge)
                                    Muted(rangeText(off) + " · " + (off.personId?.let { names[it] } ?: "Everyone"))
                                }
                                IconButton(onClick = { actions.removeDayOff(off.id) }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Remove ${off.label}")
                                }
                            }
                        }
                        TextButton(onClick = { addingOff = true }, contentPadding = PaddingValues(0.dp)) { Text("+ Add days off") }
                    }
                }
            }
        }
    }
    editing?.let { e ->
        ScheduleDialog(
            initial = e,
            personName = names[e.personId] ?: "",
            onDismiss = { editing = null },
            onSave = { actions.save(it); editing = null }
        )
    }
    if (addingOff) {
        DayOffDialog(household, onDismiss = { addingOff = false }, onAdd = { p, a, b, l -> actions.addDayOff(p, a, b, l); addingOff = false })
    }
}

private val SHORT = DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)

private fun rangeText(off: DayOff): String =
    if (off.from == off.to) off.from.format(SHORT) else "${off.from.format(SHORT)} – ${off.to.format(SHORT)}"

internal fun daysText(mask: Int): String {
    val days = DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }
    return when (mask) {
        0b0011111 -> "Weekdays"
        0b1111111 -> "Every day"
        0b1100000 -> "Weekends"
        else -> days.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.US) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleDialog(initial: ScheduleEntry, personName: String, onDismiss: () -> Unit, onSave: (ScheduleEntry) -> Unit) {
    var label by remember { mutableStateOf(initial.label) }
    var mask by remember { mutableStateOf(initial.daysMask) }
    var leave by remember { mutableStateOf(initial.leaveMinutes) }
    var back by remember { mutableStateOf(initial.backMinutes) }
    var lunch by remember { mutableStateOf(initial.lunchProvided) }
    val valid = label.isNotBlank() && mask != 0 && back > leave
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id.isEmpty()) "$personName's schedule" else "Edit ${initial.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text("Where (School, Work, Daycare)") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        val bit = 1 shl (d.value - 1)
                        FilterChip(
                            selected = mask and bit != 0,
                            onClick = { mask = mask xor bit },
                            label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.US)) }
                        )
                    }
                }
                SuiteTimeButton(label = "Leave", minutes = leave, onMinutesChange = { leave = it }, modifier = Modifier.fillMaxWidth())
                SuiteTimeButton(label = "Back", minutes = back, onMinutesChange = { back = it }, modifier = Modifier.fillMaxWidth(), isError = back <= leave)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = lunch, onCheckedChange = { lunch = it })
                    Text("Lunch is provided there")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(initial.copy(label = label.trim(), daysMask = mask, leaveMinutes = leave, backMinutes = back, lunchProvided = lunch))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayOffDialog(
    household: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onAdd: (personId: String?, from: LocalDate, to: LocalDate, label: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var from by remember { mutableStateOf<LocalDate?>(LocalDate.now().plusDays(1)) }
    var to by remember { mutableStateOf<LocalDate?>(null) }
    var who by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Days off") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text("What (Winter break)") }, singleLine = true)
                SuiteDateButton(label = "From", date = from, onDateChange = { from = it }, modifier = Modifier.fillMaxWidth(), clearable = false)
                SuiteDateButton(label = "Until (optional)", date = to, onDateChange = { to = it }, modifier = Modifier.fillMaxWidth())
                Text("For", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = who == null, onClick = { who = null }, label = { Text("Everyone") })
                    household.forEach { (id, name) ->
                        FilterChip(selected = who == id, onClick = { who = id }, label = { Text(name) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = from != null, onClick = {
                val a = from ?: return@TextButton
                onAdd(who, a, to ?: a, label)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
