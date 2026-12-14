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
     *
     * When [scheduleOverrides] adjust the month's scheduled office days and [goalMillis] is omitted,
     * the monthly hour target scales as `scheduledOfficeDays * DAILY_GOAL_MILLIS` (45h by default).
     */
    fun summaryForMonth(
        segments: List<WorkSegment>,
        yearMonth: YearMonth,
        zone: ZoneId,
        goalMillis: Long? = null,
        dayChecks: Map<LocalDate, DayCheckType> = emptyMap(),
        scheduleOverrides: Map<LocalDate, ScheduleOverride> = emptyMap()
    ): WorkMonthSummary {
        val monthStart = startOfMonth(yearMonth, zone)
        val monthEnd = endOfMonth(yearMonth, zone)
        val total = totalMillisForDay(segments, monthStart, monthEnd)

        val scheduledOfficeDays = WorkSchedule.effectiveOfficeDaysForMonth(yearMonth, scheduleOverrides)
        val effectiveGoalMillis = goalMillis ?: (scheduledOfficeDays.size.toLong() * DAILY_GOAL_MILLIS)

        val daysInMonth = yearMonth.lengthOfMonth()
        var timedDaysWorked = 0
        var officeDaysCompleted = 0
        var remoteDays = 0
        var day = 1
        while (day <= daysInMonth) {
            val date = yearMonth.atDay(day)
            val hasTimedWork = totalMillisForDay(segments, startOfDay(date, zone), endOfDay(date, zone)) > 0L
            val manualCheck = dayChecks[date]
            if (hasTimedWork) {
                timedDaysWorked++
                officeDaysCompleted++
            } else if (manualCheck == DayCheckType.OFFICE) {
                officeDaysCompleted++
            } else if (manualCheck == DayCheckType.REMOTE) {
                remoteDays++
            }
            day++
        }

        return WorkMonthSummary(
            yearMonth = yearMonth,
            totalMillis = total,
            goalMillis = effectiveGoalMillis,
            daysWorked = timedDaysWorked,
            officeDaysCompleted = officeDaysCompleted,
            officeDaysGoal = scheduledOfficeDays.size,
            remoteDays = remoteDays
        )
    }

    /**
     * Validates and inserts a closed manual session `[startMillis, endMillis]` into [punches]
     * without disturbing the alternating `[in, out, in, out, ...]` invariant.
     */
    fun insertManualSession(
        punches: List<Long>,
        startMillis: Long,
        endMillis: Long,
        now: Long,
        maxPunches: Int = PunchCodec.MAX_PUNCHES
    ): ManualPunchEdit {
        if (startMillis <= 0L || endMillis <= startMillis) {
            return ManualPunchEdit.Invalid(ManualSessionError.INVALID_RANGE)
        }
        if (endMillis > now) {
            return ManualPunchEdit.Invalid(ManualSessionError.IN_FUTURE)
        }
        if (punches.size + 2 > maxPunches) {
            return ManualPunchEdit.Invalid(ManualSessionError.LIST_FULL)
        }
        if (overlapsExisting(punches, startMillis, endMillis)) {
            return ManualPunchEdit.Invalid(ManualSessionError.OVERLAPS_EXISTING)
        }

        val insertAt = findPairInsertionIndex(punches, endMillis)
        val updated = ArrayList<Long>(punches.size + 2)
        updated.addAll(punches.subList(0, insertAt))
        updated.add(startMillis)
        updated.add(endMillis)
        updated.addAll(punches.subList(insertAt, punches.size))
        return ManualPunchEdit.Valid(updated)
    }

    /**
     * Removes a single closed session `(startMillis, endMillis)` or, when [endMillis] is `null`,
     * removes the trailing open punch-in matching [startMillis].
     *
     * Returns `null` when no matching session exists so callers never silently no-op.
     */
    fun removeSession(
        punches: List<Long>,
        startMillis: Long,
        endMillis: Long?
    ): List<Long>? {
        if (punches.isEmpty()) return null

        if (endMillis == null) {
            return if (punches.size % 2 == 1 && punches.last() == startMillis) {
                punches.dropLast(1)
            } else {
                null
            }
        }

        var index = 0
        while (index + 1 < punches.size) {
            if (punches[index] == startMillis && punches[index + 1] == endMillis) {
                val updated = ArrayList<Long>(punches.size - 2)
                updated.addAll(punches.subList(0, index))
                updated.addAll(punches.subList(index + 2, punches.size))
                return updated
            }
            index += 2
        }
        return null
    }

    /**
     * Atomically replaces an existing closed session `(oldStart, oldEnd)` with `(newStart, newEnd)`.
     */
    fun updateSession(
        punches: List<Long>,
        oldStart: Long,
        oldEnd: Long,
        newStart: Long,
        newEnd: Long,
        now: Long,
        maxPunches: Int = PunchCodec.MAX_PUNCHES
    ): ManualPunchEdit {
        val withoutOld = removeSession(punches, oldStart, oldEnd)
            ?: return ManualPunchEdit.Invalid(ManualSessionError.NOT_FOUND)
        return insertManualSession(withoutOld, newStart, newEnd, now, maxPunches)
    }

    private fun overlapsExisting(punches: List<Long>, startMillis: Long, endMillis: Long): Boolean {
        var index = 0
        while (index + 1 < punches.size) {
            val existingStart = punches[index]
            val existingEnd = punches[index + 1]
            if (startMillis < existingEnd && endMillis > existingStart) {
                return true
            }
            index += 2
        }
        if (punches.size % 2 == 1) {
            val openStart = punches[punches.size - 1]
            if (endMillis > openStart) {
                return true
            }
        }
        return false
    }

    private fun findPairInsertionIndex(punches: List<Long>, endMillis: Long): Int {
        var index = 0
        while (index + 1 < punches.size) {
            if (punches[index] >= endMillis) {
                return index
            }
            index += 2
        }
        return if (punches.size % 2 == 1) punches.size - 1 else punches.size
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

/**
 * Pure validation result for manual session edits over a punch list.
 */
sealed interface ManualPunchEdit {
    data class Valid(val punches: List<Long>) : ManualPunchEdit
    data class Invalid(val error: ManualSessionError) : ManualPunchEdit
}

