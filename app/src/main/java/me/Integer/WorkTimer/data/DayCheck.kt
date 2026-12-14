package me.Integer.WorkTimer.data

import java.time.LocalDate
import java.time.ZoneId

/**
 * Explicit user-recorded check for a calendar day.
 */
enum class DayCheckType {
    /** Manually marked as an in-office workday. */
    OFFICE,

    /** Marked as a remote workday. */
    REMOTE
}

/**
 * Resolved visual state of a single square in the GitHub-style daily activity grid.
 */
enum class DayVisualStatus {
    /** In-office day with >= 100% of daily goal, or explicit manual OFFICE check. */
    OFFICE_COMPLETE,

    /** In-office day with 50%..99% of daily goal logged. */
    OFFICE_HIGH,

    /** In-office day with > 0% and < 50% of daily goal logged. */
    OFFICE_LOW,

    /** Remote workday check. */
    REMOTE,

    /** Scheduled office day with no recorded check or timed session yet. */
    SCHEDULED_OFFICE,

    /** Unchecked weekend day. */
    WEEKEND,

    /** Unchecked weekday. */
    NONE
}

/**
 * Complete, precomputed representation of one calendar day for the grid, detail sheet, and history.
 */
data class DayRecord(
    val date: LocalDate,
    val scheduledType: ScheduledDayType,
    val manualCheck: DayCheckType?,
    val workSummary: WorkDaySummary,
    val visualStatus: DayVisualStatus
) {
    /** True when the day counts as an in-office workday (either timed or manually checked). */
    val countsAsOfficeDay: Boolean
        get() = workSummary.totalMillis > 0L || manualCheck == DayCheckType.OFFICE

    /** True when the day counts as a remote workday. */
    val countsAsRemoteDay: Boolean
        get() = !countsAsOfficeDay && manualCheck == DayCheckType.REMOTE

    /** True when the day has either timed sessions or a manual check to show in history. */
    val hasRecordedActivity: Boolean
        get() = workSummary.totalMillis > 0L || manualCheck != null
}

/**
 * Pure-Kotlin resolver combining timed punch segments, manual daily checks, and the monthly
 * hybrid schedule into [DayRecord] snapshots.
 */
object DayCheckResolver {

    private const val MAX_RANGE_DAYS = 160

    /**
     * Resolves a single calendar day.
     */
    fun resolveDay(
        date: LocalDate,
        segments: List<WorkSegment>,
        dayChecks: Map<LocalDate, DayCheckType>,
        scheduleOverrides: Map<LocalDate, ScheduleOverride>,
        zone: ZoneId,
        dailyGoalMillis: Long = DAILY_GOAL_MILLIS
    ): DayRecord {
        val summary = WorkTimeCalculator.summaryForDay(segments, date, zone, dailyGoalMillis)
        val scheduled = WorkSchedule.effectiveScheduleFor(date, scheduleOverrides)
        val manualCheck = dayChecks[date]
        val visual = computeVisualStatus(summary, manualCheck, scheduled)

        return DayRecord(
            date = date,
            scheduledType = scheduled,
            manualCheck = manualCheck,
            workSummary = summary,
            visualStatus = visual
        )
    }

    /**
     * Resolves an inclusive date window `[startDate, endDate]`, bounded to [MAX_RANGE_DAYS].
     */
    fun resolveRange(
        startDate: LocalDate,
        endDate: LocalDate,
        segments: List<WorkSegment>,
        dayChecks: Map<LocalDate, DayCheckType>,
        scheduleOverrides: Map<LocalDate, ScheduleOverride>,
        zone: ZoneId,
        dailyGoalMillis: Long = DAILY_GOAL_MILLIS
    ): Map<LocalDate, DayRecord> {
        if (endDate.isBefore(startDate)) return emptyMap()

        val result = LinkedHashMap<LocalDate, DayRecord>()
        var current = startDate
        var count = 0
        while (!current.isAfter(endDate) && count < MAX_RANGE_DAYS) {
            result[current] = resolveDay(
                date = current,
                segments = segments,
                dayChecks = dayChecks,
                scheduleOverrides = scheduleOverrides,
                zone = zone,
                dailyGoalMillis = dailyGoalMillis
            )
            current = current.plusDays(1)
            count++
        }
        return result
    }

    /**
     * Returns recent days (newest first) that contain either timed work sessions or a manual
     * Office/Remote check.
     */
    fun recentActivityDays(
        segments: List<WorkSegment>,
        dayChecks: Map<LocalDate, DayCheckType>,
        scheduleOverrides: Map<LocalDate, ScheduleOverride>,
        today: LocalDate,
        zone: ZoneId,
        days: Int = WorkTimeCalculator.MAX_HISTORY_DAYS,
        dailyGoalMillis: Long = DAILY_GOAL_MILLIS
    ): List<DayRecord> {
        val boundedDays = days.coerceIn(1, WorkTimeCalculator.MAX_HISTORY_DAYS)
        val records = ArrayList<DayRecord>(boundedDays)

        var offset = 0L
        while (offset < boundedDays) {
            val date = today.minusDays(offset)
            val record = resolveDay(
                date = date,
                segments = segments,
                dayChecks = dayChecks,
                scheduleOverrides = scheduleOverrides,
                zone = zone,
                dailyGoalMillis = dailyGoalMillis
            )
            if (record.hasRecordedActivity) {
                records.add(record)
            }
            offset++
        }
        return records
    }

    private fun computeVisualStatus(
        summary: WorkDaySummary,
        manualCheck: DayCheckType?,
        scheduled: ScheduledDayType
    ): DayVisualStatus {
        if (summary.totalMillis > 0L) {
            val fraction = summary.progressFraction
            return when {
                summary.isComplete -> DayVisualStatus.OFFICE_COMPLETE
                fraction >= 0.5f -> DayVisualStatus.OFFICE_HIGH
                else -> DayVisualStatus.OFFICE_LOW
            }
        }

        return when (manualCheck) {
            DayCheckType.OFFICE -> DayVisualStatus.OFFICE_COMPLETE
            DayCheckType.REMOTE -> DayVisualStatus.REMOTE
            null -> when (scheduled) {
                ScheduledDayType.OFFICE -> DayVisualStatus.SCHEDULED_OFFICE
                ScheduledDayType.WEEKEND -> DayVisualStatus.WEEKEND
                ScheduledDayType.REMOTE -> DayVisualStatus.NONE
            }
        }
    }
}
