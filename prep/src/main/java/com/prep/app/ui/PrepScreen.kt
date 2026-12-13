package com.prep.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.unit.dp
import com.prep.app.logic.Tolerance
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One screen: the day, then a card per household member saying what to put on them.
 *
 * Every card reads the same way top to bottom — who, the outer layer in large type (the decision the
 * morning turns on), the bottoms beside it, the extras as chips, and a last small line saying why —
 * so a parent glancing at it on the way to the door reads the second line and goes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrepScreen(
    state: PrepUiState,
    onSelectDay: (PrepDay) -> Unit,
    onRefresh: () -> Unit,
    onTolerance: (String, Tolerance) -> Unit,
    onOpenPeople: () -> Unit,
    onOpenWeather: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Prep") },
                actions = {
                    if (state.refreshing) {
                        CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    } else {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh forecast")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) {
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
                            onClick = { onSelectDay(day) },
                            shape = SegmentedButtonDefaults.itemShape(index, PrepDay.entries.size)
                        ) { Text(day.label) }
                    }
                }
            }
            item { DayCard(state, onOpenWeather) }

            if (state.people.isEmpty()) {
                item {
                    EmptyCard(
                        title = "Nobody to dress yet",
                        body = "Prep dresses the people ticked as household members in People, by the " +
                            "birth date you gave them there.",
                        action = "Open People",
                        onAction = onOpenPeople
                    )
                }
            } else {
                items(state.people, key = { it.person.id }) { prep ->
                    PersonCard(prep, onTolerance = { onTolerance(prep.person.id, it) })
                }
                if (state.people.any { it.months == null }) {
                    item {
                        TextButton(onClick = onOpenPeople) {
                            Text("Add birth dates in People to dress by age")
                        }
                    }
                }
            }
        }
    }
}

private val DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

@Composable
private fun DayCard(state: PrepUiState, onOpenWeather: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                state.date.format(DATE) + (state.placeName?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val conditions = state.conditions
            when {
                conditions != null -> {
                    Text(conditions.summary(), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "7 AM – 7 PM, the hours people are out",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.forecastShort && state.day == PrepDay.TODAY ->
                    Text("Today's outdoor hours are over — see Tomorrow.", style = MaterialTheme.typography.bodyLarge)
                state.forecastShort ->
                    Text("The saved forecast doesn't reach this day yet.", style = MaterialTheme.typography.bodyLarge)
                else -> {
                    Text("No forecast saved yet.", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Prep reads the forecast the home screen's weather tile keeps. Let the tile find " +
                            "your location, or add a place in LifeOps' weather.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onOpenWeather, contentPadding = PaddingValues(0.dp)) {
                        Text("Open weather")
                    }
                }
            }
            state.note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonCard(prep: PersonPrep, onTolerance: (Tolerance) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Color(prep.person.colorArgb)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(prep.person.initial, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(prep.person.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        prep.ageLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ToleranceMenu(prep.tolerance, onTolerance)
            }

            val outfit = prep.outfit
            if (outfit == null) {
                Text(
                    "Waiting on a forecast for this day.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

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

            if (outfit.extras.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    outfit.extras.forEach { extra ->
                        SuggestionChip(onClick = {}, label = { Text(extra.label) })
                    }
                }
            }

            Text(
                outfit.reasons.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        onPick(option)
                    }
                )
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
