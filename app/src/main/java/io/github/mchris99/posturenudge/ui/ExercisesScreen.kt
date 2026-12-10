package io.github.mchris99.posturenudge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mchris99.posturenudge.domain.BodyTarget
import io.github.mchris99.posturenudge.domain.Catalog
import io.github.mchris99.posturenudge.domain.Exercise
import io.github.mchris99.posturenudge.domain.Routine
import kotlinx.coroutines.delay

/** Catalog list, exercise detail with timer, and a routine runner. No progress is recorded. */
@Composable
fun ExercisesScreen(catalog: Catalog, modifier: Modifier = Modifier) {
    var openExercise by rememberSaveable { mutableStateOf<String?>(null) }
    var openRoutine by rememberSaveable { mutableStateOf<String?>(null) }

    val exercise = openExercise?.let(catalog::byId)
    val routine = openRoutine?.let { id -> catalog.routines.firstOrNull { it.id == id } }

    when {
        routine != null -> {
            BackHandler { openRoutine = null }
            RoutineRunner(catalog, routine, modifier, onClose = { openRoutine = null })
        }
        exercise != null -> {
            BackHandler { openExercise = null }
            ExerciseDetail(exercise, modifier, onBack = { openExercise = null })
        }
        else -> CatalogList(catalog, modifier, onExercise = { openExercise = it }, onRoutine = { openRoutine = it })
    }
}

@Composable
private fun CatalogList(catalog: Catalog, modifier: Modifier, onExercise: (String) -> Unit, onRoutine: (String) -> Unit) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text("Routines", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
        }
        items(catalog.routines, key = { "r-" + it.id }) { r ->
            Card(onClick = { onRoutine(r.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium)
                    Text(catalog.routineExercises(r).joinToString { it.name }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        BodyTarget.entries.forEach { target ->
            val group = catalog.exercises.filter { it.target == target }
            if (group.isNotEmpty()) {
                item(key = "h-" + target.name) {
                    Text(target.label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
                }
                items(group, key = { "e-" + it.id }) { e ->
                    Card(onClick = { onExercise(e.id) }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.titleMedium)
                                Text(e.summary, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" ${e.seconds}s", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "General wellness information, not medical advice. Stop any exercise that causes pain, " +
                    "and check with a health professional if you have an injury or condition.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }
}

@Composable
private fun ExerciseDetail(e: Exercise, modifier: Modifier, onBack: () -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(e.name, style = MaterialTheme.typography.headlineSmall)
        }
        ExerciseAnimation(e.id, e.name, Modifier.align(Alignment.CenterHorizontally))
        ExerciseBody(e)
        CountdownTimer(seconds = e.seconds, key = e.id)
    }
}

@Composable
private fun ExerciseBody(e: Exercise) {
    Text(e.summary, style = MaterialTheme.typography.bodyLarge)
    e.steps.forEachIndexed { i, step -> Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
    Text(e.dose, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun CountdownTimer(seconds: Int, key: String, autoStart: Boolean = false, onFinished: () -> Unit = {}) {
    var remaining by remember(key) { mutableIntStateOf(seconds) }
    var running by remember(key) { mutableStateOf(autoStart) }

    LaunchedEffect(running, key) {
        while (running && remaining > 0) {
            delay(1_000)
            remaining -= 1
        }
        if (running && remaining == 0) {
            running = false
            onFinished()
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(progress = { remaining / seconds.toFloat() }, modifier = Modifier.size(56.dp))
        Text("${remaining}s", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.weight(1f))
        if (running) {
            OutlinedButton(onClick = { running = false }) { Text("Pause") }
        } else {
            Button(onClick = {
                if (remaining == 0) remaining = seconds
                running = true
            }) { Text(if (remaining == seconds || remaining == 0) "Start" else "Resume") }
        }
    }
}

@Composable
private fun RoutineRunner(catalog: Catalog, routine: Routine, modifier: Modifier, onClose: () -> Unit) {
    val steps = catalog.routineExercises(routine)
    var index by rememberSaveable(routine.id) { mutableIntStateOf(0) }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(routine.name, style = MaterialTheme.typography.headlineSmall)
        }
        if (index >= steps.size) {
            Text("Routine complete.", style = MaterialTheme.typography.titleLarge)
            Button(onClick = onClose) { Text("Close") }
            return@Column
        }
        val e = steps[index]
        Text("Step ${index + 1} of ${steps.size}: ${e.name}", style = MaterialTheme.typography.titleMedium)
        ExerciseBody(e)
        CountdownTimer(seconds = e.seconds, key = "${routine.id}-$index", autoStart = index > 0, onFinished = { index += 1 })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { index += 1 }) { Text("Skip") }
        }
    }
}
