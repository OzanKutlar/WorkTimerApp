package me.Integer.WorkTimer.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Pure interval arithmetic over a chronological punch list.
 *
 * No Android imports, no clocks read internally: every "now" is passed in by the caller so the
 * whole object is deterministic and unit testable.
 *
 * ## The invariant
 *
 * The punch list alternates by construction: `[in, out, in, out, ...]`. It therefore always
 * begins with a punch-in, and an odd length means the final punch-in has no matching
 * punch-out yet. That single invariant is what makes [currentState] and undo trivially correct.
 *
 * ## Day attribution
 *
 * Duration is never computed by subtracting two raw timestamps. Each segment is instead clipped
 * against the `[00:00, 24:00)` bounds of the day being measured, which is what makes a 22:00 to
 * 01:00 shift contribute its correct halves to two different days.
 */
object WorkTimeCalculator {

    /**
     * Pairs the punch list into [WorkSegment]s.
     *
     * @param punches chronological punch timestamps; must be sorted ascending.
     * @param now current epoch millis; caps the trailing open segment.
     * @return segments in chronological order, each guaranteed `end > start`.
     */
    fun segmentsFrom(punches: List<Long>, now: Long): List<WorkSegment> {
        if (punches.isEmpty()) return emptyList()

        val completePairs = punches.size / 2
        val segments = ArrayList<WorkSegment>(completePairs + 1)

        var index = 0
        while (index + 1 < punches.size) {
            val start = punches[index]
            val end = punches[index + 1]
            if (end > start) {
                segments.add(WorkSegment(start, end))
            }
            index += 2
        }

        if (punches.size % 2 != 0) {
            val openStart = punches[punches.size - 1]
            val cappedEnd = if (now > openStart) now else openStart
            segments.add(WorkSegment(openStart, cappedEnd))
        }

        return segments
    }

    /**
     * Current state of the user, derived purely from the parity of the punch list.
     */
    fun currentState(punches: List<Long>): PunchState {
        return if (punches.isNotEmpty() && punches.size % 2 == 1) {
            PunchState.IN
        } else {
            PunchState.NOT_IN
        }
    }

    /** Epoch millis of `date` at 00:00 in [zone]. */
    fun startOfDay(date: LocalDate, zone: ZoneId): Long {
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Exclusive upper bound of [date], i.e. the next day's 00:00 in [zone] for `[00:00, 24:00)` clipping. */
    fun endOfDay(date: LocalDate, zone: ZoneId): Long {
        return startOfDay(date.plusDays(1), zone)
    }

    /** Epoch millis of the first day of [yearMonth] at 00:00 in [zone]. */
    fun startOfMonth(yearMonth: YearMonth, zone: ZoneId): Long {
        return yearMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Exclusive upper bound of [yearMonth], i.e. the next month's 1st at 00:00 in [zone]. */
    fun endOfMonth(yearMonth: YearMonth, zone: ZoneId): Long {
        return startOfMonth(yearMonth.plusMonths(1), zone)
    }

    /**
     * Millis of [segment] that fall inside `[dayStart, dayEnd]`.
     *
     * An open-ended segment is treated as extending to positive infinity, then clamped by
     * [dayEnd]. Returns `0L` for a segment entirely outside the window or with no length.
     */
    fun overlapMillis(segment: WorkSegment, dayStart: Long, dayEnd: Long): Long {
        val end = segment.end ?: Long.MAX_VALUE
        val clippedStart = maxOf(segment.start, dayStart)
        val clippedEnd = minOf(end, dayEnd)
        return if (clippedEnd > clippedStart) clippedEnd - clippedStart else 0L
    }

    /**
     * Sum of the per-segment overlaps with a single day.
     *
     * Bounded by the segment count, which [PunchCodec] already caps.
     */
    fun totalMillisForDay(segments: List<WorkSegment>, dayStart: Long, dayEnd: Long): Long {
        var total = 0L
        for (segment in segments) {
            total += overlapMillis(segment, dayStart, dayEnd)
        }
        return total
    }

    /**
     * Builds the [WorkDaySummary] for one calendar day.
     *
     * [sessions] contains only the segments that contribute time to that day, so the UI can list
     * them without re-filtering.
     */
    fun summaryForDay(
        segments: List<WorkSegment>,
        date: LocalDate,
        zone: ZoneId,
        goalMillis: Long = DAILY_GOAL_MILLIS
    ): WorkDaySummary {
        val dayStart = startOfDay(date, zone)
        val dayEnd = endOfDay(date, zone)

        val contributing = segments.filter { segment ->
            overlapMillis(segment, dayStart, dayEnd) > 0L
        }
        val total = totalMillisForDay(contributing, dayStart, dayEnd)

        return WorkDaySummary(
            date = date,
            totalMillis = total,
            goalMillis = goalMillis,
            sessions = contributing
        )
    }

    /**
     * Builds the [WorkMonthSummary] for [yearMonth], clipping every segment to the month's
     * half-open `[start, end)` bounds so overnight month-end shifts split cleanly.
     */
    fun summaryForMonth(
        segments: List<WorkSegment>,
        yearMonth: YearMonth,
        zone: ZoneId,
        goalMillis: Long = MONTHLY_GOAL_MILLIS
    ): WorkMonthSummary {
        val monthStart = startOfMonth(yearMonth, zone)
        val monthEnd = endOfMonth(yearMonth, zone)
        val total = totalMillisForDay(segments, monthStart, monthEnd)

        val daysInMonth = yearMonth.lengthOfMonth()
        var daysWorked = 0
        var day = 1
        while (day <= daysInMonth) {
            val date = yearMonth.atDay(day)
            if (totalMillisForDay(segments, startOfDay(date, zone), endOfDay(date, zone)) > 0L) {
                daysWorked++
            }
            day++
        }

        return WorkMonthSummary(
            yearMonth = yearMonth,
            totalMillis = total,
            goalMillis = goalMillis,
            daysWorked = daysWorked
        )
    }

    /**
     * Summaries for [days] consecutive days ending at [today], newest first.
     *
     * Only days that actually contain work are returned, so the history list stays meaningful on
     * a fresh install.
     *
     * The loop is strictly bounded by [days], clamped into `[1, MAX_HISTORY_DAYS]`.
     */
    fun summariesForRecentDays(
        segments: List<WorkSegment>,
        today: LocalDate,
        zone: ZoneId,
        days: Int,
        goalMillis: Long = DAILY_GOAL_MILLIS
    ): List<WorkDaySummary> {
        val boundedDays = days.coerceIn(1, MAX_HISTORY_DAYS)
        val summaries = ArrayList<WorkDaySummary>(boundedDays)

        var offset = 0L
        while (offset < boundedDays) {
            val date = today.minusDays(offset)
            val summary = summaryForDay(segments, date, zone, goalMillis)
            if (summary.totalMillis > 0L) {
                summaries.add(summary)
            }
            offset++
        }

        return summaries
    }

    /** Upper bound on how many days of history the app will render. */
    const val MAX_HISTORY_DAYS: Int = 30
}
