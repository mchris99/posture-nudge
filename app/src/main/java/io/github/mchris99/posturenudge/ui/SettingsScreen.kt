package io.github.mchris99.posturenudge.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mchris99.posturenudge.BuildConfig
import io.github.mchris99.posturenudge.alarm.DebugLog
import io.github.mchris99.posturenudge.alarm.NudgeScheduler
import io.github.mchris99.posturenudge.domain.NudgeChannel
import io.github.mchris99.posturenudge.domain.Settings
import io.github.mchris99.posturenudge.notify.Nudges

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var testResult by remember { mutableStateOf<String?>(null) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section("Test my Fitbit") {
            Text(
                "Sends one nudge now. Watch your Charge 5: if it buzzes, that mode works with your band. " +
                    "Try each mode and timeout once, then pick the quietest one that still buzzes.",
                style = MaterialTheme.typography.bodyMedium,
            )
            var testTimeout by remember { mutableIntStateOf(60) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 60).forEach { t ->
                    FilterChip(selected = testTimeout == t, onClick = { testTimeout = t }, label = { Text("Clears after ${t}s") })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NudgeChannel.entries.forEach { ch ->
                    OutlinedButton(onClick = {
                        val ok = vm.sendTest(ch, testTimeout)
                        testResult = if (ok) "Sent on ${label(ch)}. Did the band buzz?" else
                            "Notifications are blocked for this app. Allow them in Android settings."
                    }) { Text(label(ch)) }
                }
            }
            testResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }

        Section("Nudge mode") {
            NudgeChannel.entries.forEach { ch ->
                Row(
                    Modifier.fillMaxWidth().selectable(
                        selected = settings.channel == ch,
                        onClick = { vm.updateSettings { it.copy(channel = ch) } },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = settings.channel == ch, onClick = null)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(label(ch))
                        Text(description(ch), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Section("Nudge clears after") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Settings.TIMEOUT_CHOICES.forEach { s ->
                    FilterChip(
                        selected = settings.timeoutSeconds == s,
                        onClick = { vm.updateSettings { it.copy(timeoutSeconds = s) } },
                        label = { Text(if (s < 60) "${s}s" else "${s / 60} min") },
                    )
                }
            }
        }

        Section("Exercise suggestions") {
            Text("Every Nth nudge suggests an exercise instead of a posture cue.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 3, 5, 8).forEach { n ->
                    FilterChip(
                        selected = settings.exerciseEveryN == n,
                        onClick = { vm.updateSettings { it.copy(exerciseEveryN = n) } },
                        label = { Text(if (n == 0) "Off" else "Every $n") },
                    )
                }
            }
        }

        Section("Exact timing (optional)") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Off: nudges may run a few minutes late while the phone sits idle. No special permission. " +
                        "On: uses Android's separate \"Alarms & reminders\" permission for on-the-minute nudges. " +
                        "Neither option changes battery settings.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.exactTiming,
                    onCheckedChange = { on ->
                        if (on && !NudgeScheduler.canUseExact(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.startActivity(
                                Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                            )
                        }
                        vm.updateSettings { it.copy(exactTiming = on) }
                    },
                )
            }
            if (settings.exactTiming && !NudgeScheduler.canUseExact(context)) {
                Text(
                    "Permission not granted yet, so nudges use normal timing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Section("Setup checklist") {
            val notificationsOk = Nudges.canPost(context)
            Text((if (notificationsOk) "✓ " else "✗ ") + "Notifications allowed for Posture Nudge")
            if (!notificationsOk) {
                TextButton(onClick = {
                    context.startActivity(
                        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }) { Text("Open notification settings") }
            }
            Text("• In the Fitbit app: profile > Charge 5 > Notifications > App notifications > turn on Posture Nudge")
            Text("• Phone not on Silent or Vibrate, or allow Fitbit alerts in silent mode (Fitbit app vibration settings)")
            Text("• Charge 5 Do Not Disturb and Sleep mode off")
            Text("• Phone within about 30 feet of the band")
            Text("• Tap Done on nudges now and then: it keeps Android from rationing this app's reminders")
        }

        if (BuildConfig.DEBUG) {
            Section("Debug log (debug builds only)") {
                var log by remember { mutableStateOf(DebugLog.read(context)) }
                Text(log.lines().takeLast(30).joinToString("\n").ifBlank { "Empty" }, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { log = DebugLog.read(context) }) { Text("Refresh") }
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, DebugLog.read(context)),
                                "Share log",
                            ),
                        )
                    }) { Text("Share") }
                    OutlinedButton(onClick = { DebugLog.clear(context); log = "" }) { Text("Clear") }
                }
            }
        }

        Section("About") {
            Text("Posture Nudge ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
            Text(
                "Everything stays on this phone. The app has no internet permission, no account, no analytics " +
                    "and keeps no history: only your schedules and settings.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Exercise content is general wellness information, not medical advice.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Open source under the MIT License.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            content()
        }
    }
}

private fun label(ch: NudgeChannel) = when (ch) {
    NudgeChannel.WRIST -> "Wrist"
    NudgeChannel.WRIST_LOW -> "Wrist (quieter)"
    NudgeChannel.SILENT -> "Silent"
}

private fun description(ch: NudgeChannel) = when (ch) {
    NudgeChannel.WRIST -> "Default importance, no sound. Most likely to reach the Charge 5."
    NudgeChannel.WRIST_LOW -> "Low importance. Use only if the test shows your band still buzzes."
    NudgeChannel.SILENT -> "Phone only, minimized. For use without a Fitbit."
}
