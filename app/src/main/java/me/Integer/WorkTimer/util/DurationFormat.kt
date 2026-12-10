package me.Integer.WorkTimer.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Formats millisecond deltas and timestamps for display.
 *
 * Pure Kotlin, no Android imports. Negative input is treated as zero for plain durations; use
 * [formatSignedDuration] when the sign carries meaning.
 */
object DurationFormat {

    private const val MILLIS_PER_SECOND = 1_000L
    private const val MILLIS_PER_MINUTE = 60_000L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val SECONDS_PER_MINUTE = 60L

    private val CLOCK_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

    /**
     * Renders a duration as `7h 30m`, or `45m` when under an hour.
     *
     * Minutes are truncated, so `7h 59m 59s` reads as `7h 59m`. That is intentional: a ticking
     * display that rounds up would claim the goal was met before it was.
     */
    fun formatDuration(millis: Long): String {
        val safeMillis = if (millis <= 0L) 0L else millis
        val totalMinutes = safeMillis / MILLIS_PER_MINUTE
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
    }

    /**
     * Renders a goal duration compactly, omitting `:0m` on whole hours (e.g. `45h`, `7h 30m`).
     */
    fun formatCompactGoal(millis: Long): String {
        val safeMillis = if (millis <= 0L) 0L else millis
        val totalMinutes = safeMillis / MILLIS_PER_MINUTE
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            hours > 0L && minutes == 0L -> "${hours}h"
            hours > 0L -> "${hours}h ${minutes}m"
            else -> "${minutes}m"
        }
    }

    /**
     * Renders elapsed time with second precision as `H:MM:SS` (e.g. `0:00:05`, `7:30:00`, `45:00:00`).
     *
     * Whole seconds are truncated so elapsed time never claims a goal was reached early.
     */
    fun formatTimer(millis: Long): String {
        val safeMillis = if (millis <= 0L) 0L else millis
        val totalSeconds = safeMillis / MILLIS_PER_SECOND
        return formatSeconds(totalSeconds)
    }

    /**
     * Renders remaining countdown time with second precision as `H:MM:SS`.
     *
     * Partial seconds round up so `0:00:00` only appears once [remainingMillis] is truly zero,
     * and `formatTimer(elapsed) + formatCountdown(goal - elapsed)` always sums to the exact goal.
     */
    fun formatCountdown(remainingMillis: Long): String {
        if (remainingMillis <= 0L) return "0:00:00"
        val totalSeconds = (remainingMillis + MILLIS_PER_SECOND - 1L) / MILLIS_PER_SECOND
        return formatSeconds(totalSeconds)
    }

    /**
     * Renders a duration with an explicit sign, for over/under the goal.
     */
    fun formatSignedDuration(millis: Long): String {
        val sign = if (millis < 0L) "-" else "+"
        return sign + formatDuration(abs(millis))
    }

    /**
     * Renders an epoch millis value as a 24-hour `HH:mm` clock time in [zone].
     */
    fun formatClock(epochMillis: Long, zone: ZoneId): String {
        return Instant.ofEpochMilli(epochMillis).atZone(zone).format(CLOCK_FORMATTER)
    }

    private fun formatSeconds(totalSeconds: Long): String {
        val hours = totalSeconds / SECONDS_PER_HOUR
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    }
}
