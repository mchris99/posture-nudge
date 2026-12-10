package io.github.mchris99.posturenudge.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.mchris99.posturenudge.domain.NudgeChannel
import io.github.mchris99.posturenudge.domain.PlannedNudge
import io.github.mchris99.posturenudge.domain.Schedule
import io.github.mchris99.posturenudge.domain.ScheduleCodec
import io.github.mchris99.posturenudge.domain.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "nudge")

/** Live state the UI shows: the next planned nudge and any pause. */
data class NudgeState(
    val planned: PlannedNudge?,
    val pausedUntil: Instant?,
    val snoozeAt: Instant?,
    val lastShownAt: Instant? = null,
)

/**
 * The app's entire storage: schedules, settings and the one planned alarm.
 * No history, no identifiers, nothing that leaves the phone.
 */
class NudgeRepository private constructor(private val store: DataStore<Preferences>) {

    private object Keys {
        val schedules = stringPreferencesKey("schedules")
        val channel = stringPreferencesKey("channel")
        val timeout = intPreferencesKey("timeout_seconds")
        val exact = booleanPreferencesKey("exact_timing")
        val exerciseEveryN = intPreferencesKey("exercise_every_n")
        val pausedUntil = longPreferencesKey("paused_until")
        val snoozeAt = longPreferencesKey("snooze_at")
        val lastShownAt = longPreferencesKey("last_shown_at")
        val plannedAt = longPreferencesKey("planned_at")
        val plannedSchedule = stringPreferencesKey("planned_schedule")
        val plannedInterval = intPreferencesKey("planned_interval")
        /** Only used to rotate the cue text. Not a history. */
        val cueCounter = longPreferencesKey("cue_counter")
    }

    val schedules: Flow<List<Schedule>> = store.data.map { prefs ->
        val raw = prefs[Keys.schedules]
        if (raw == null) listOf(Schedule.defaultWorkday()) else ScheduleCodec.decode(raw)
    }

    val settings: Flow<Settings> = store.data.map { prefs ->
        Settings(
            channel = prefs[Keys.channel]?.let { runCatching { NudgeChannel.valueOf(it) }.getOrNull() } ?: NudgeChannel.WRIST,
            timeoutSeconds = prefs[Keys.timeout] ?: 60,
            exactTiming = prefs[Keys.exact] ?: false,
            exerciseEveryN = prefs[Keys.exerciseEveryN] ?: 0,
        )
    }

    val state: Flow<NudgeState> = store.data.map { prefs ->
        val plannedAt = prefs[Keys.plannedAt]
        NudgeState(
            planned = plannedAt?.let {
                PlannedNudge(
                    at = Instant.ofEpochMilli(it),
                    scheduleId = prefs[Keys.plannedSchedule]?.takeIf { id -> id.isNotEmpty() },
                    intervalMinutes = prefs[Keys.plannedInterval] ?: 30,
                )
            },
            pausedUntil = prefs[Keys.pausedUntil]?.let(Instant::ofEpochMilli),
            snoozeAt = prefs[Keys.snoozeAt]?.let(Instant::ofEpochMilli),
            lastShownAt = prefs[Keys.lastShownAt]?.let(Instant::ofEpochMilli),
        )
    }

    suspend fun saveSchedules(list: List<Schedule>) = store.edit { it[Keys.schedules] = ScheduleCodec.encode(list) }

    suspend fun upsertSchedule(schedule: Schedule) {
        val current = schedules.first()
        val updated = if (current.any { it.id == schedule.id }) {
            current.map { if (it.id == schedule.id) schedule else it }
        } else current + schedule
        saveSchedules(updated)
    }

    suspend fun deleteSchedule(id: String) = saveSchedules(schedules.first().filterNot { it.id == id })

    suspend fun updateSettings(transform: (Settings) -> Settings) {
        val next = transform(settings.first())
        store.edit {
            it[Keys.channel] = next.channel.name
            it[Keys.timeout] = next.timeoutSeconds
            it[Keys.exact] = next.exactTiming
            it[Keys.exerciseEveryN] = next.exerciseEveryN
        }
    }

    suspend fun setPausedUntil(until: Instant?) = store.edit {
        if (until == null) it.remove(Keys.pausedUntil) else it[Keys.pausedUntil] = until.toEpochMilli()
    }

    suspend fun setSnoozeAt(at: Instant?) = store.edit {
        if (at == null) it.remove(Keys.snoozeAt) else it[Keys.snoozeAt] = at.toEpochMilli()
    }

    suspend fun setLastShownAt(at: Instant) = store.edit { it[Keys.lastShownAt] = at.toEpochMilli() }

    suspend fun setPlanned(planned: PlannedNudge?) = store.edit {
        if (planned == null) {
            it.remove(Keys.plannedAt); it.remove(Keys.plannedSchedule); it.remove(Keys.plannedInterval)
        } else {
            it[Keys.plannedAt] = planned.at.toEpochMilli()
            it[Keys.plannedSchedule] = planned.scheduleId ?: ""
            it[Keys.plannedInterval] = planned.intervalMinutes
        }
    }

    /** Returns the counter value before incrementing. */
    suspend fun nextCueIndex(): Long {
        var value = 0L
        store.edit {
            value = it[Keys.cueCounter] ?: 0L
            it[Keys.cueCounter] = value + 1
        }
        return value
    }

    companion object {
        @Volatile private var instance: NudgeRepository? = null

        fun get(context: Context): NudgeRepository =
            instance ?: synchronized(this) {
                instance ?: NudgeRepository(context.applicationContext.dataStore).also { instance = it }
            }
    }
}
