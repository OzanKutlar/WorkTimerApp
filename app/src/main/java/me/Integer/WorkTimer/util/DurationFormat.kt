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

    private const val MILLIS_PER_MINUTE = 60_000L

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
}
