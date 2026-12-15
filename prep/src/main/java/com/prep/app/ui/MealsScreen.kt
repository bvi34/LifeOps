package com.prep.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.prep.app.data.PrepSources
import com.prep.app.logic.Audience
import com.prep.app.logic.MealDay
import com.prep.app.logic.MealPlanner
import com.prep.app.logic.MealSlot
import com.prep.app.logic.MealView
import com.prep.app.logic.NightBefore
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class MealActions(
    val shift: (weeks: Int) -> Unit,
    val plan: (date: LocalDate, slot: MealSlot, recipeId: String?, name: String?, servings: Double, audience: Audience) -> Unit,
    val unplan: (menuItemId: String) -> Unit,
    val setAudience: (menuItemId: String, audience: Audience) -> Unit,
    val addMissing: () -> Unit,
    val dismissNote: () -> Unit,
    val tickTonight: (key: String, ticked: Boolean) -> Unit
)

/** A meal being added: the day, and what the dialog starts on. */
private data class Draft(val day: MealDay, val slot: MealSlot, val audience: Audience)

/**
 * The week's meals. Family meals are made for whoever is home — the servings follow the household's
 * ages and schedules — and individual meals for the people they are for: Mia's packed lunch, a
 * toddler's early dinner. Above the week: what to do tonight for tomorrow (lunches to pack, things
 * to thaw); below it: what the week needs from the shop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealsScreen(state: MealsUiState, tonightTicks: Set<String>, actions: MealActions, bottomBar: @Composable () -> Unit) {
    var draft by remember { mutableStateOf<Draft?>(null) }
    var editing by remember { mutableStateOf<MealView?>(null) }
    val week = state.week
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Meals") },
                actions = {
                    IconButton(onClick = { actions.shift(-1) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Previous week") }
                    if (!state.isThisWeek) TextButton(onClick = { actions.shift(0) }) { Text("Today") }
                    IconButton(onClick = { actions.shift(1) }) { Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Next week") }
                }
            )
        },
        bottomBar = bottomBar
    ) { padding ->
        if (week == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.note?.let { n ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = actions.dismissNote) { Text("OK") }
                    }
                }
            }
            if (state.isThisWeek) week.days.getOrNull(1)?.let { tomorrow ->
                item {
                    TonightCard(tomorrow, week.thaw[tomorrow.date].orEmpty(), tonightTicks, actions.tickTonight) {
                        draft = Draft(tomorrow, MealSlot.LUNCH, it)
                    }
                }
            }
            items(week.days, key = { it.date.toString() }) { day ->
                DayMealsCard(
                    day = day,
                    onAdd = { draft = Draft(day, MealSlot.DINNER, Audience.Family) },
                    onPlanLunch = { personId -> draft = Draft(day, MealSlot.LUNCH, Audience.Individual(setOf(personId))) },
                    onOpen = { editing = it }
                )
            }
            item { ShoppingCard(week, actions.addMissing) }
        }
    }
    draft?.let { d ->
        AddMealDialog(
            day = d.day,
            initialSlot = d.slot,
            initialAudience = d.audience,
            people = week?.people.orEmpty(),
            recipes = week?.recipes.orEmpty(),
            onDismiss = { draft = null },
            onAdd = { slot, recipeId, name, servings, audience ->
                actions.plan(d.day.date, slot, recipeId, name, servings, audience)
                draft = null
            }
        )
    }
    editing?.let { v ->
        EditMealDialog(
            view = v,
            people = week?.people.orEmpty(),
            onAudience = { actions.setAudience(v.meal.menuItemId, it) },
            onRemove = { actions.unplan(v.meal.menuItemId); editing = null },
            onDismiss = { editing = null }
        )
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)

@Composable
private fun TonightCard(
    tomorrow: MealDay,
    thaw: List<String>,
    ticks: Set<String>,
    onTick: (key: String, ticked: Boolean) -> Unit,
    onPlanLunch: (Audience) -> Unit
) {
    // The same keys as the Day tab's Tonight list (NightBefore), so a tick in either shows in both.
    fun done(key: String) = "${NightBefore.OWNER}/$key" in ticks
    if (tomorrow.lunches.isEmpty() && thaw.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Prep tonight", style = MaterialTheme.typography.titleMedium)
            Muted("For " + tomorrow.date.format(DAY))
            tomorrow.lunches.forEach { need ->
                val key = "lunch:${need.eater.id}"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = done(key), onCheckedChange = { onTick(key, it) })
                    Text(
                        "Pack ${need.eater.name}'s lunch" + (need.planned?.let { ": ${it.name}" } ?: ""),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (done(key)) TextDecoration.LineThrough else null
                    )
                    if (need.planned == null) TextButton(onClick = { onPlanLunch(Audience.Individual(setOf(need.eater.id))) }) { Text("Plan") }
                }
            }
            thaw.forEach { item ->
                val key = "thaw:${item.lowercase()}"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = done(key), onCheckedChange = { onTick(key, it) })
                    Text(
                        "Move $item to the fridge to thaw", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (done(key)) TextDecoration.LineThrough else null
                    )
                }
            }
        }
    }
}

@Composable
private fun DayMealsCard(day: MealDay, onAdd: () -> Unit, onPlanLunch: (String) -> Unit, onOpen: (MealView) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(day.date.format(DAY), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (day.meals.isEmpty()) Muted("Nothing planned")
            day.meals.forEach { (slot, views) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(slot.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    views.forEach { MealRow(it) { onOpen(it) } }
                }
            }
            day.lunches.filter { it.planned == null }.forEach { need ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted("${need.eater.name} needs a packed lunch")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onPlanLunch(need.eater.id) }) { Text("Plan") }
                }
            }
            TextButton(onClick = onAdd, contentPadding = PaddingValues(0.dp)) { Text("+ Add a meal") }
        }
    }
}

@Composable
private fun MealRow(view: MealView, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(view.meal.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            AssistChip(onClick = onClick, label = { Text(if (view.isFamily) "Family" else view.eaters.joinToString(", ") { it.name }.ifEmpty { "Nobody" }) })
        }
        val made = "Makes ${MealPlanner.servings(view.meal.plannedServings)}"
        Muted(
            if (view.servingsOff) "$made · about ${MealPlanner.servings(view.suggestedServings)} for who's eating"
            else made
        )
        view.away.forEach { (eater, where) -> Muted("${eater.name} away (${where}) — save a plate") }
        view.allergyWarnings.forEach { w ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Warning, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(6.dp))
                Text(w, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ShoppingCard(week: PrepSources.MealWeek, onAddMissing: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("This week needs", style = MaterialTheme.typography.titleMedium)
            if (week.shopping.isEmpty()) {
                Muted("Plan meals from recipes to see their ingredients here.")
                return@Column
            }
            if (!week.pantryAvailable) Muted("Couldn't read the pantry — everything is shown as needed.")
            week.shopping.forEach { line ->
                Row {
                    Text(
                        "${line.name} — ${MealPlanner.servings(line.quantity)} ${line.unit}",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (line.missing) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(if (line.missing) "Need" else "Have", style = MaterialTheme.typography.labelMedium,
                        color = if (line.missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (week.recipesMissing.isNotEmpty()) {
                Spacer(Modifier.size(4.dp))
                Button(onClick = onAddMissing) { Text("Add what's missing to the grocery list") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudienceChips(people: List<PrepSources.Person>, audience: Audience, onChange: (Audience) -> Unit) {
    val picked = (audience as? Audience.Individual)?.personIds.orEmpty()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = audience is Audience.Family, onClick = { onChange(Audience.Family) }, label = { Text("Family") })
        people.forEach { p ->
            FilterChip(
                selected = p.id in picked,
                onClick = {
                    val next = if (p.id in picked) picked - p.id else picked + p.id
                    onChange(if (next.isEmpty()) Audience.Family else Audience.Individual(next))
                },
                label = { Text(p.name) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddMealDialog(
    day: MealDay,
    initialSlot: MealSlot,
    initialAudience: Audience,
    people: List<PrepSources.Person>,
    recipes: List<PrepSources.RecipeChoice>,
    onDismiss: () -> Unit,
    onAdd: (MealSlot, String?, String?, Double, Audience) -> Unit
) {
    var slot by remember { mutableStateOf(initialSlot) }
    var audience by remember { mutableStateOf(initialAudience) }
    var recipe by remember { mutableStateOf<PrepSources.RecipeChoice?>(null) }
    var name by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val suggestion = day.suggest(slot, audience)
    var servings by remember(slot, audience) { mutableStateOf(suggestion.suggestedServings.coerceAtLeast(1.0)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a meal — " + day.date.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealSlot.entries.forEach { s -> FilterChip(selected = slot == s, onClick = { slot = s }, label = { Text(s.label) }) }
                }
                Box {
                    OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth()) {
                        Text(recipe?.name ?: if (recipes.isEmpty()) "No recipes yet — type a meal below" else "Pick a recipe")
                    }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        if (recipe != null) DropdownMenuItem(text = { Text("No recipe") }, onClick = { recipe = null; picking = false })
                        recipes.forEach { r -> DropdownMenuItem(text = { Text(r.name) }, onClick = { recipe = r; picking = false }) }
                    }
                }
                if (recipe == null) {
                    OutlinedTextField(name, { name = it }, label = { Text("Or a meal (Leftovers, Takeout)") }, singleLine = true)
                }
                Text("For", style = MaterialTheme.typography.labelMedium)
                AudienceChips(people, audience) { audience = it }
                if (audience is Audience.Family && suggestion.away.isNotEmpty()) {
                    Muted("Away: " + suggestion.away.joinToString(", ") { "${it.first.name} (${it.second})" })
                }
                suggestion.eaters.flatMap { it.allergies }.takeIf { it.isNotEmpty() }?.let { list ->
                    Muted("Food allergies: " + list.joinToString(", ") { it.substance.lowercase() })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Servings", Modifier.weight(1f))
                    TextButton(onClick = { servings = (servings - 0.5).coerceAtLeast(0.5) }) { Text("−") }
                    Text(MealPlanner.servings(servings))
                    TextButton(onClick = { servings += 0.5 }) { Text("+") }
                }
                Muted("About ${MealPlanner.servings(suggestion.suggestedServings)} for who's eating, by age")
            }
        },
        confirmButton = {
            TextButton(enabled = recipe != null || name.isNotBlank(), onClick = {
                onAdd(slot, recipe?.id, if (recipe == null) name.trim() else null, servings, audience)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EditMealDialog(
    view: MealView,
    people: List<PrepSources.Person>,
    onAudience: (Audience) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    var audience by remember { mutableStateOf(view.meal.audience) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(view.meal.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Muted("${view.meal.slot.label} · makes ${MealPlanner.servings(view.meal.plannedServings)}")
                Text("For", style = MaterialTheme.typography.labelMedium)
                AudienceChips(people, audience) { audience = it }
                if (view.meal.ingredients.isNotEmpty()) {
                    HorizontalDivider()
                    Muted(view.meal.ingredients.joinToString(", ") { it.name })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAudience(audience); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onRemove) { Text("Remove from menu", color = MaterialTheme.colorScheme.error) } }
    )
}
