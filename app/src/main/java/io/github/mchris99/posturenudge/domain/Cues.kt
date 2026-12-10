package io.github.mchris99.posturenudge.domain

/** Short text for each nudge. Kept short so it fits a Charge 5 screen. */
object Cues {
    val POSTURE = listOf(
        "Shoulders down and back",
        "Chin tuck: ears over shoulders",
        "Feet flat on the floor",
        "Sit back in your chair",
        "Unclench your jaw",
        "Screen at eye level?",
        "Stand up and stretch",
        "Relax your shoulders",
        "Long spine, tall head",
        "Take 3 slow breaths",
    )

    /**
     * Text for the [count]th nudge (0-based). When [exerciseEveryN] > 0, every Nth nudge
     * suggests [exerciseName] instead of a posture cue.
     */
    fun forNudge(count: Long, exerciseEveryN: Int, exerciseName: String?): String {
        if (exerciseEveryN > 0 && exerciseName != null && (count + 1) % exerciseEveryN == 0L) {
            return "Try: $exerciseName"
        }
        return POSTURE[(count % POSTURE.size).toInt()]
    }
}
