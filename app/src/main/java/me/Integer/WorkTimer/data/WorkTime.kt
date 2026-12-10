package me.Integer.WorkTimer.data

import java.time.LocalDate

/**
 * Daily in-building requirement, in hours.
 *
 * Single source of truth for the goal. Change this and every surface of the app follows.
 */
const val DAILY_GOAL_HOURS: Double = 7.5

/** [DAILY_GOAL_HOURS] expressed in milliseconds. Derivable at compile time, so a `const`. */
const val DAILY_GOAL_MILLIS: Long = (DAILY_GOAL_HOURS * 60.0 * 60.0 * 1000.0).toLong()

/**
 * Whether the user is currently inside the building.
 *
 * Derived from the parity of the punch list, never stored separately, so the two can never
 * disagree.
 */
enum class PunchState {
    /** No unmatched punch-out pending. The user is outside. */
    NOT_IN,

    /** A punch-in is pending its punch-out. The user is inside. */
    IN
}

/**
 * A single continuous stay in the building.
 *
 * @param start epoch millis of the punch-in.
 * @param end epoch millis of the punch-out, or `null` when the stay is still open. Callers are
 *   expected to cap open stays at "now" before doing arithmetic; see
 *   [me.Integer.WorkTimer.data.WorkTimeCalculator.segmentsFrom].
 */
data class WorkSegment(
    val start: Long,
    val end: Long?
)

/**
 * Everything the UI needs to render one calendar day.
 *
 * All values are precomputed so views stay dumb and the arithmetic stays testable.
 */
data class WorkDaySummary(
    val date: LocalDate,
    val totalMillis: Long,
    val goalMillis: Long,
    val sessions: List<WorkSegment>
) {
    /** True once the day's clipped total reaches the goal. */
    val isComplete: Boolean
        get() = goalMillis > 0L && totalMillis >= goalMillis

    /** Millis still required to reach the goal. Never negative. */
    val remainingMillis: Long
        get() = (goalMillis - totalMillis).coerceAtLeast(0L)

    /**
     * Progress toward the goal in `[0f, 1f]`, for drawing a progress bar.
     *
     * Returns `0f` when the goal is misconfigured to zero so we never divide by zero.
     */
    val progressFraction: Float
        get() {
            if (goalMillis <= 0L) return 0f
            return (totalMillis.toFloat() / goalMillis.toFloat()).coerceIn(0f, 1f)
        }
}
