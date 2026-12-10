package io.github.mchris99.posturenudge.alarm

import android.content.Context
import io.github.mchris99.posturenudge.BuildConfig
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Debug builds only: a small on-phone log of planned vs. actual alarm times, for tuning the
 * scheduler during Phase 0 to 3. Release builds write nothing. Lines older than 7 days are dropped.
 */
object DebugLog {

    private const val FILE = "debug-log.txt"

    fun log(context: Context, message: String) {
        if (!BuildConfig.DEBUG) return
        runCatching {
            val file = File(context.filesDir, FILE)
            val cutoff = Instant.now().minus(7, ChronoUnit.DAYS)
            val kept = if (file.exists()) {
                file.readLines().filter { line ->
                    val stamp = line.substringBefore(' ')
                    runCatching { Instant.parse(stamp).isAfter(cutoff) }.getOrDefault(false)
                }
            } else emptyList()
            file.writeText((kept + "${Instant.now()} $message").joinToString("\n", postfix = "\n"))
        }
    }

    fun read(context: Context): String =
        if (!BuildConfig.DEBUG) "" else runCatching { File(context.filesDir, FILE).readText() }.getOrDefault("")

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
    }
}
