package io.github.mchris99.posturenudge

import android.app.Application
import io.github.mchris99.posturenudge.alarm.NudgeScheduler
import io.github.mchris99.posturenudge.notify.Nudges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import io.github.mchris99.posturenudge.data.NudgeRepository
import java.time.Instant

class PostureNudgeApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Nudges.createChannels(this)
        // Self-healing: if the stored plan is missing or already past (a battery saver dropped the
        // alarm), re-arm it. A plan still in the future is left alone so this never races with an
        // alarm that is firing right now.
        appScope.launch {
            val planned = NudgeRepository.get(this@PostureNudgeApp).state.first().planned
            if (planned == null || planned.at.isBefore(Instant.now())) {
                NudgeScheduler.reschedule(this@PostureNudgeApp)
            }
        }
    }
}
