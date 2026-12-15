package com.prep.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.prep.app.data.PollenRepository
import com.prep.app.logic.AlertInfo
import com.prep.app.logic.Ages
import com.prep.app.logic.CheckItem
import com.prep.app.logic.CheckKind
import com.prep.app.logic.OutfitAdvisor
import com.prep.app.logic.PersonPlan
import com.prep.app.logic.Tolerance
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Everything the screen can ask for, in one place so the signature stays readable. */
class PrepActions(
    val selectDay: (PrepDay) -> Unit,
    val refresh: () -> Unit,
    val tolerance: (String, Tolerance) -> Unit,
    val toggle: (personId: String, key: String, ticked: Boolean) -> Unit,
    val addItem: (personId: String, label: String, days: Set<java.time.DayOfWeek>, justThisDay: Boolean) -> Unit,
    val removeItem: (String) -> Unit,
    val openSettings: () -> Unit,
    val openPeople: () -> Unit,
    val openWeather: () -> Unit
)

/**
 * One screen: alerts, the day in a line, then a card per household member — the outfit in large
 * type, today's plans, anything Health says matters, and one checklist of everything to wear and
 * carry. On "Tomorrow" the same list is the night-before list: lay it out, tick it off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrepScreen(state: PrepUiState, ticks: Set<String>, actions: PrepActions, bottomBar: @Composable () -> Unit = {}) {
    Scaffold(
        bottomBar = bottomBar,
        topBar = {
            TopAppBar(
                title = { Text("Prep") },
                actions = {
                    if (state.refreshing) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    } else {
                        IconButton(onClick = actions.refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                        }
                    }
                    IconButton(onClick = actions.openSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Prep settings")
                    }
                }
            )
        }
    ) { padding ->
        val plan = state.plan
        if (state.loading || plan == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    PrepDay.entries.forEachIndexed { index, day ->
                        SegmentedButton(
                            selected = state.day == day,
                            onClick = { actions.selectDay(day) },
                            shape = SegmentedButtonDefaults.itemShape(index, PrepDay.entries.size)
                        ) { Text(day.label) }
                    }
                }
            }
            items(plan.alerts) { AlertCard(it) }
            item { DayCard(state, actions) }
            if (state.nightBefore && plan.people.isNotEmpty()) {
                item { TonightCard(state.night, ticks, actions) }
            }

            if (plan.people.isEmpty()) {
                item {
                    EmptyCard(
                        title = "Nobody to dress yet",
                        body = "Prep dresses the people ticked as household members in People, by the " +
                            "birth date you gave them there.",
                        action = "Open People",
                        onAction = actions.openPeople
                    )
                }
            } else {
                items(plan.people, key = { it.input.id }) { person ->
                    PersonCard(
                        plan = person,
                        ticked = { key -> "${person.input.id}/$key" in ticks },
                        actions = actions
                    )
                }
                if (state.missingBirthDates) {
                    item {
                        TextButton(onClick = actions.openPeople) { Text("Add birth dates in People to dress by age") }
                    }
                }
            }
        }
    }
}

private val DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

@Composable
private fun AlertCard(alert: AlertInfo) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Warning, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(alert.event, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                alert.headline?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/**
 * Tonight's checklist on the Tomorrow view: lay out clothes, pack bags and lunches, thaw, rain
 * gear by the door, and the household's own nightly jobs. Ticks are kept against tomorrow's date.
 */
@Composable
private fun TonightCard(items: List<com.prep.app.logic.NightItem>, ticks: Set<String>, actions: PrepActions) {
    var adding by remember { mutableStateOf(false) }
    val owner = com.prep.app.logic.NightBefore.OWNER
    val done = items.count { "$owner/${it.key}" in ticks }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tonight", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) Muted(if (done == items.size) "All done" else "$done of ${items.size} done")
            }
            Muted("Get tomorrow ready before bed — the morning is just getting dressed and out.")
            items.forEach { item ->
                CheckRow(
                    item = CheckItem(item.key, item.label, CheckKind.BAG, item.note, item.userItemId),
                    ticked = "$owner/${item.key}" in ticks,
                    onTick = { actions.toggle(owner, item.key, it) },
                    onRemove = item.userItemId?.let { id -> { actions.removeItem(id) } }
                )
            }
            TextButton(onClick = { adding = true }, contentPadding = PaddingValues(0.dp)) { Text("+ Add a nightly job") }
        }
    }
    if (adding) {
        AddItemDialog(
            personName = "Tonight",
            title = "Add to tonight's list",
            onDismiss = { adding = false },
            onAdd = { label, days, once -> actions.addItem(owner, label, days, once); adding = false }
        )
    }
}

@Composable
private fun DayCard(state: PrepUiState, actions: PrepActions) {
    val plan = state.plan ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                state.date.format(DATE) + (state.placeName?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val conditions = plan.conditions
            when {
                conditions != null -> Text(conditions.summary(), style = MaterialTheme.typography.bodyLarge)
                state.hasForecast && state.day == PrepDay.TODAY ->
                    Text("Today's outdoor hours are over — see Tomorrow.", style = MaterialTheme.typography.bodyLarge)
                state.hasForecast ->
                    Text("The saved forecast doesn't reach this day yet.", style = MaterialTheme.typography.bodyLarge)
                else -> {
                    Text("No forecast saved yet.", style = MaterialTheme.typography.bodyLarge)
                    Muted(
                        "Prep reads the forecast the home screen's weather tile keeps. Let the tile find " +
                            "your location, or add a place in LifeOps' weather."
                    )
                    TextButton(onClick = actions.openWeather, contentPadding = PaddingValues(0.dp)) { Text("Open weather") }
                }
            }
            PollenLine(state, actions)
            state.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun PollenLine(state: PrepUiState, actions: PrepActions) {
    val pollen = state.plan?.pollen
    when {
        pollen != null -> Text(pollen.summary() ?: "Pollen: none to speak of", style = MaterialTheme.typography.bodyMedium)
        state.pollenStatus == PollenRepository.Status.NO_KEY ->
            Text(
                "Add a Google Pollen key to see pollen",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = actions.openSettings)
            )
        state.pollenStatus == PollenRepository.Status.FAILED && state.pollenMessage != null ->
            Muted("Pollen unavailable — ${state.pollenMessage}")
        else -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonCard(plan: PersonPlan, ticked: (String) -> Boolean, actions: PrepActions) {
    val person = plan.input
    var adding by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Color(person.colorArgb)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(person.name.trim().firstOrNull()?.uppercase() ?: "?", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(person.name, style = MaterialTheme.typography.titleMedium)
                    Muted(listOfNotNull(Ages.describe(person.months), plan.band.label).joinToString(" · "))
                    plan.schedule?.let { Muted(it.describe() + if (it.lunchProvided) " · lunch provided" else "") }
                }
                ToleranceMenu(person.tolerance) { actions.tolerance(person.id, it) }
            }

            plan.unwell?.let { u ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.tertiaryContainer).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Healing, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Unwell since ${u.since.format(DateTimeFormatter.ofPattern("EEE", Locale.US))}: ${u.title} — check before they head out",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }

            val outfit = plan.outfit
            if (outfit == null) {
                Muted("Waiting on a forecast for this day.")
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Checkroom, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(outfit.top.label, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "  ·  ${outfit.bottoms.label}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Muted(outfit.reasons.joinToString(" · "))
                if (plan.schedule != null) {
                    Muted("Dressed for ${hourLabel(plan.window.first)}–${hourLabel(plan.window.last + 1)}")
                } else if (plan.window != com.prep.app.logic.DayConditions.DEFAULT_WINDOW) {
                    Muted(
                        "Dressed for ${hourLabel(plan.window.first)}–${hourLabel(plan.window.last + 1)} — out longer than usual"
                    )
                }
            }
            plan.advice.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            plan.timing.forEach { line ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (line.startsWith("Dark")) Icons.Outlined.DarkMode else Icons.Outlined.Umbrella,
                        contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }

            val timed = person.events
            if (timed.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    timed.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Event, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                            Text(listOfNotNull(e.timeLabel(), e.title).joinToString("  "), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            CheckKind.entries.forEach { kind ->
                val lines = plan.checklist.filter { it.kind == kind }
                if (lines.isEmpty()) return@forEach
                Column {
                    Text(
                        kind.heading,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    lines.forEach { item ->
                        CheckRow(
                            item = item,
                            ticked = ticked(item.key),
                            onTick = { actions.toggle(person.id, item.key, it) },
                            onRemove = item.userItemId?.let { id -> { actions.removeItem(id) } }
                        )
                    }
                }
            }
            TextButton(onClick = { adding = true }, contentPadding = PaddingValues(0.dp)) { Text("+ Add to ${person.name}'s list") }
        }
    }
    if (adding) {
        AddItemDialog(personName = person.name, onDismiss = { adding = false }, onAdd = { label, days, once -> actions.addItem(person.id, label, days, once); adding = false })
    }
}

@Composable
private fun CheckRow(item: CheckItem, ticked: Boolean, onTick: (Boolean) -> Unit, onRemove: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable { onTick(!ticked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = ticked, onCheckedChange = onTick)
        Column(Modifier.weight(1f)) {
            Text(
                item.label,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (ticked) TextDecoration.LineThrough else null,
                color = if (ticked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            item.note?.let { Muted(it) }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Outlined.Close, contentDescription = "Remove ${item.label}", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ToleranceMenu(current: Tolerance, onPick: (Tolerance) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, label = { Text(current.label) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Tolerance.entries.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = { open = false; onPick(option) })
            }
        }
    }
}

@Composable
private fun EmptyCard(title: String, body: String, action: String, onAction: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
internal fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun hourLabel(hour: Int): String = OutfitAdvisor.clock(java.time.LocalTime.of(hour % 24, 0))
