package com.prep.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.prep.app.data.PrepPrefs
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/**
 * Add a line to somebody's list: either for the day being looked at only ("bake sale money"), or
 * on chosen weekdays from now on ("gym bag" on Tuesdays and Thursdays).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddItemDialog(
    personName: String,
    title: String = "Add to $personName's list",
    onDismiss: () -> Unit,
    onAdd: (label: String, days: Set<DayOfWeek>, justThisDay: Boolean) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var once by remember { mutableStateOf(true) }
    var days by remember { mutableStateOf(emptySet<DayOfWeek>()) }
    val valid = label.isNotBlank() && (once || days.isNotEmpty())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("What") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = once, onClick = { once = true }, label = { Text("Just this day") })
                    FilterChip(selected = !once, onClick = { once = false }, label = { Text("Every…") })
                }
                if (!once) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DayOfWeek.entries.forEach { d ->
                            FilterChip(
                                selected = d in days,
                                onClick = { days = if (d in days) days - d else days + d },
                                label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onAdd(label, days, once) }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Prep's settings: the two notifications and the pollen key.
 *
 * [onNeedNotificationPermission] is called when a notification is switched on, so the activity can
 * ask for the permission at the moment the reason for it is on screen.
 */
@Composable
internal fun SettingsDialog(
    reminders: PrepPrefs.Reminders,
    hasPollenKey: Boolean,
    onReminders: (PrepPrefs.Reminders) -> Unit,
    onNeedNotificationPermission: () -> Unit,
    onSaveKey: (String) -> Unit,
    onClearKey: () -> Unit,
    onDismiss: () -> Unit
) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Prep settings") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ReminderRow(
                    title = "Night before",
                    body = "Tomorrow's clothes and list, one line each, so it can be laid out tonight.",
                    on = reminders.eveningOn,
                    hour = reminders.eveningHour,
                    onToggle = { on ->
                        if (on) onNeedNotificationPermission()
                        onReminders(reminders.copy(eveningOn = on))
                    },
                    onHour = { onReminders(reminders.copy(eveningHour = it)) }
                )
                ReminderRow(
                    title = "Forecast changed overnight",
                    body = "A fresh forecast in the morning, compared with last night's. Only speaks up " +
                        "if what somebody should wear or carry changed. Needs the night-before plan.",
                    on = reminders.morningOn,
                    hour = reminders.morningHour,
                    onToggle = { on ->
                        if (on) onNeedNotificationPermission()
                        onReminders(reminders.copy(morningOn = on))
                    },
                    onHour = { onReminders(reminders.copy(morningHour = it)) }
                )
                HorizontalDivider()
                Text("Pollen", style = MaterialTheme.typography.titleSmall)
                Muted(
                    "Pollen comes from Google's Pollen API, which needs a key from Google Cloud. It is kept " +
                        "on this phone and filed in Secrets, so a restore brings it back."
                )
                if (hasPollenKey) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("A key is saved.", modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearKey) { Text("Remove") }
                    }
                } else {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text("Google Pollen API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(enabled = key.isNotBlank(), onClick = { onSaveKey(key); key = "" }) { Text("Save key") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun ReminderRow(
    title: String,
    body: String,
    on: Boolean,
    hour: Int,
    onToggle: (Boolean) -> Unit,
    onHour: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = onToggle)
        }
        Muted(body)
        if (on) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onHour((hour + 23) % 24) }) { Text("−") }
                Text(hourLabel(hour), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = { onHour((hour + 1) % 24) }) { Text("+") }
                Spacer(Modifier.width(4.dp))
            }
        }
    }
}
