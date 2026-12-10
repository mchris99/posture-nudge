package io.github.mchris99.posturenudge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mchris99.posturenudge.alarm.NudgeScheduler
import io.github.mchris99.posturenudge.data.ExerciseCatalog
import io.github.mchris99.posturenudge.data.NudgeRepository
import io.github.mchris99.posturenudge.data.NudgeState
import io.github.mchris99.posturenudge.domain.Catalog
import io.github.mchris99.posturenudge.domain.NudgeChannel
import io.github.mchris99.posturenudge.domain.Schedule
import io.github.mchris99.posturenudge.domain.Settings
import io.github.mchris99.posturenudge.notify.Nudges
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = NudgeRepository.get(app)
    val catalog: Catalog = ExerciseCatalog.load(app)

    val schedules: StateFlow<List<Schedule>> =
        repo.schedules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val settings: StateFlow<Settings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())
    val state: StateFlow<NudgeState> =
        repo.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NudgeState(null, null, null))

    /** Runs a change, then re-plans the single alarm so the UI always shows the real next nudge. */
    private fun changeAndReschedule(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            NudgeScheduler.reschedule(getApplication())
        }
    }

    init {
        // Opening the app always re-arms the alarm. This covers cases Android doesn't announce,
        // such as a force stop or a revoked exact-alarm permission clearing the pending alarm.
        viewModelScope.launch { NudgeScheduler.reschedule(getApplication()) }
    }

    fun saveSchedule(s: Schedule) = changeAndReschedule { repo.upsertSchedule(s) }
    fun deleteSchedule(id: String) = changeAndReschedule { repo.deleteSchedule(id) }
    fun setEnabled(s: Schedule, enabled: Boolean) = changeAndReschedule { repo.upsertSchedule(s.copy(enabled = enabled)) }

    fun pauseFor(minutes: Long) = changeAndReschedule {
        repo.setPausedUntil(Instant.now().plusSeconds(minutes * 60))
        Nudges.cancel(getApplication())
    }

    fun pauseRestOfDay() = changeAndReschedule {
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
        repo.setPausedUntil(midnight)
        Nudges.cancel(getApplication())
    }

    fun resume() = changeAndReschedule { repo.setPausedUntil(null) }

    fun updateSettings(transform: (Settings) -> Settings) = changeAndReschedule { repo.updateSettings(transform) }

    /** "Test my Fitbit": posts one nudge right now on the chosen channel. */
    fun sendTest(channel: NudgeChannel, timeoutSeconds: Int): Boolean =
        Nudges.post(
            getApplication(),
            text = "Test nudge (${channel.name.lowercase()}, ${timeoutSeconds}s)",
            channel = channel,
            timeoutSeconds = timeoutSeconds,
            withActions = false,
        )
}
