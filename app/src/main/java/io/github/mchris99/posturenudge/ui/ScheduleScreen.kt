package io.github.mchris99.posturenudge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mchris99.posturenudge.domain.Schedule
import io.github.mchris99.posturenudge.domain.TimeRange
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dayTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE h:mm a")

internal fun LocalTime.pretty(): String = format(timeFormat)

private fun Instant.prettyNext(): String {
    val zoned = atZone(ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    return if (zoned.toLocalDate() == today) zoned.toLocalTime().pretty() else zoned.format(dayTimeFormat)
}

private fun DayOfWeek.short() = getDisplayName(TextStyle.SHORT, Locale.getDefault())

@Composable
fun ScheduleScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val schedules by vm.schedules.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Schedule?>(null) }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editing = Schedule(
                        id = UUID.randomUUID().toString(), name = "New schedule", days = Schedule.WEEKDAYS,
                        start = LocalTime.of(9, 0), end = LocalTime.of(17, 0), intervalMinutes = 30,
                    )
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add schedule") },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Spacer(Modifier.padding(top = 8.dp))
                NextNudgeCard(state.planned?.at, state.pausedUntil, vm)
            }
            items(schedules, key = { it.id }) { s ->
                ScheduleCard(s, onToggle = { vm.setEnabled(s, it) }, onEdit = { editing = s })
            }
            item { Spacer(Modifier.padding(bottom = 80.dp)) }
        }
    }

    editing?.let { s ->
        ScheduleEditor(
            initial = s,
            isNew = schedules.none { it.id == s.id },
            onSave = { vm.saveSchedule(it); editing = null },
            onDelete = { vm.deleteSchedule(s.id); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NextNudgeCard(next: Instant?, pausedUntil: Instant?, vm: AppViewModel) {
    val paused = pausedUntil?.isAfter(Instant.now()) == true
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = when {
                    next != null -> "Next nudge at ${next.prettyNext()}"
                    else -> "No nudges scheduled"
                },
                style = MaterialTheme.typography.titleLarge,
            )
            if (paused) {
                Text("Paused until ${pausedUntil!!.prettyNext()}", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = vm::resume) { Text("Resume now") }
            } else {
                Text("Pause for a meeting:", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { vm.pauseFor(30) }, label = { Text("30 min") })
                    AssistChip(onClick = { vm.pauseFor(60) }, label = { Text("1 hour") })
                    AssistChip(onClick = vm::pauseRestOfDay, label = { Text("Rest of day") })
                }
            }
        }
    }
}

@Composable
private fun ScheduleCard(s: Schedule, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    Card(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${s.days.sorted().joinToString(" ") { it.short() }} · ${s.start.pretty()} to ${s.end.pretty()}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                val quiet = if (s.quietBlocks.isEmpty()) "" else
                    " · quiet ${s.quietBlocks.joinToString { "${it.start.pretty()}-${it.end.pretty()}" }}"
                val offset = if (s.jitterMinutes == 0) "" else " ±${s.jitterMinutes}"
                Text("Every ${s.intervalMinutes} min$offset$quiet", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = s.enabled, onCheckedChange = onToggle)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditor(
    initial: Schedule,
    isNew: Boolean,
    onSave: (Schedule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var days by remember { mutableStateOf(initial.days) }
    var start by remember { mutableStateOf(initial.start) }
    var end by remember { mutableStateOf(initial.end) }
    var interval by remember { mutableFloatStateOf(initial.intervalMinutes.toFloat()) }
    var jitter by remember { mutableFloatStateOf(initial.jitterMinutes.toFloat()) }
    val maxJitter = Schedule.maxJitter(interval.roundToInt())
    var quiet by remember { mutableStateOf(initial.quietBlocks.firstOrNull()) }
    var picking by remember { mutableStateOf<String?>(null) }

    val error = when {
        name.isBlank() -> "Give it a name"
        days.isEmpty() -> "Pick at least one day"
        !start.isBefore(end) -> "Start must be before end"
        quiet != null && !(quiet!!.start.isBefore(quiet!!.end)) -> "Quiet time must start before it ends"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New schedule" else "Edit schedule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Days", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        FilterChip(
                            selected = d in days,
                            onClick = { days = if (d in days) days - d else days + d },
                            label = { Text(d.short()) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = "start" }) { Text("From ${start.pretty()}") }
                    OutlinedButton(onClick = { picking = "end" }) { Text("To ${end.pretty()}") }
                }
                Text("Every ${interval.roundToInt()} minutes", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = interval,
                    onValueChange = {
                        interval = (it / 5f).roundToInt() * 5f
                        jitter = jitter.coerceAtMost(Schedule.maxJitter(interval.roundToInt()).toFloat())
                    },
                    valueRange = Schedule.MIN_INTERVAL.toFloat()..120f,
                    steps = (120 - Schedule.MIN_INTERVAL) / 5 - 1,
                )
                Text(
                    if (jitter.roundToInt() == 0) "Random offset: off"
                    else "Random offset: up to ${jitter.roundToInt()} min early or late",
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = jitter,
                    onValueChange = { jitter = it.roundToInt().toFloat() },
                    valueRange = 0f..maxJitter.toFloat(),
                    steps = (maxJitter - 1).coerceAtLeast(0),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quiet time (e.g. lunch)", Modifier.weight(1f))
                    Switch(
                        checked = quiet != null,
                        onCheckedChange = { on -> quiet = if (on) TimeRange(LocalTime.of(12, 0), LocalTime.of(12, 30)) else null },
                    )
                }
                quiet?.let { q ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { picking = "qstart" }) { Text("From ${q.start.pretty()}") }
                        OutlinedButton(onClick = { picking = "qend" }) { Text("To ${q.end.pretty()}") }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(), days = days, start = start, end = end,
                            intervalMinutes = interval.roundToInt(), quietBlocks = listOfNotNull(quiet),
                            jitterMinutes = jitter.roundToInt().coerceIn(0, maxJitter),
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )

    picking?.let { which ->
        val current = when (which) {
            "start" -> start
            "end" -> end
            "qstart" -> quiet?.start ?: LocalTime.NOON
            else -> quiet?.end ?: LocalTime.of(12, 30)
        }
        TimeDialog(current, onDismiss = { picking = null }) { t ->
            when (which) {
                "start" -> start = t
                "end" -> end = t
                // Quiet ranges are only stored once valid; keep the other edge and let validation speak.
                "qstart" -> quiet = quiet?.let { q -> if (t.isBefore(q.end)) TimeRange(t, q.end) else q }
                else -> quiet = quiet?.let { q -> if (q.start.isBefore(t)) TimeRange(q.start, t) else q }
            }
            picking = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute)
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
