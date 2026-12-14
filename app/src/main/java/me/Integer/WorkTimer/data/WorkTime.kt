package me.Integer.WorkTimer.data

import java.time.LocalDate
import java.time.YearMonth

/**
 * Daily in-building requirement, in hours.
 *
 * Single source of truth for the daily goal. Change this and every surface of the app follows.
 */
const val DAILY_GOAL_HOURS: Double = 7.5

/** [DAILY_GOAL_HOURS] expressed in milliseconds. Derivable at compile time, so a `const`. */
const val DAILY_GOAL_MILLIS: Long = (DAILY_GOAL_HOURS * 60.0 * 60.0 * 1000.0).toLong()

/**
 * Monthly in-building requirement, in hours.
 *
 * Single source of truth for the monthly target across longer and shorter days.
 */
const val MONTHLY_GOAL_HOURS: Double = 45.0

/** [MONTHLY_GOAL_HOURS] expressed in milliseconds. */
const val MONTHLY_GOAL_MILLIS: Long = (MONTHLY_GOAL_HOURS * 60.0 * 60.0 * 1000.0).toLong()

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

    /** Millis worked beyond [goalMillis]. Never negative. */
    val overtimeMillis: Long
        get() = (totalMillis - goalMillis).coerceAtLeast(0L)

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

    /**
     * Fraction of the goal still remaining in `[0f, 1f]`, for a countdown ring.
     *
     * Starts at `1f` with zero time worked and shrinks to `0f` once the goal is reached.
     */
    val remainingFraction: Float
        get() {
            if (goalMillis <= 0L) return 0f
            return (remainingMillis.toFloat() / goalMillis.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * Aggregated progress across one calendar month against its scheduled office-day goal.
 */
data class WorkMonthSummary(
    val yearMonth: YearMonth,
    val totalMillis: Long,
    val goalMillis: Long,
    val daysWorked: Int,
    val officeDaysCompleted: Int = daysWorked,
    val officeDaysGoal: Int = WorkSchedule.DEFAULT_MONTHLY_OFFICE_DAYS,
    val remoteDays: Int = 0
) {
    /** True once the month's clipped total reaches the monthly goal. */
    val isComplete: Boolean
        get() = goalMillis > 0L && totalMillis >= goalMillis

    /** Millis still needed to reach the monthly goal. Never negative. */
    val remainingMillis: Long
        get() = (goalMillis - totalMillis).coerceAtLeast(0L)

    /** Millis worked beyond the monthly goal. Never negative. */
    val overtimeMillis: Long
        get() = (totalMillis - goalMillis).coerceAtLeast(0L)

    /** Progress toward the monthly goal in `[0f, 1f]`. */
    val progressFraction: Float
        get() {
            if (goalMillis <= 0L) return 0f
            return (totalMillis.toFloat() / goalMillis.toFloat()).coerceIn(0f, 1f)
        }
}
