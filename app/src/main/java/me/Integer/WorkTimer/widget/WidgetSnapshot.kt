package me.Integer.WorkTimer.widget

import me.Integer.WorkTimer.data.DAILY_GOAL_MILLIS
import me.Integer.WorkTimer.data.DayCheckResolver
import me.Integer.WorkTimer.data.DayCheckType
import me.Integer.WorkTimer.data.DayVisualStatus
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.ScheduleOverride
import me.Integer.WorkTimer.data.ScheduledDayType
import me.Integer.WorkTimer.data.WorkDaySummary
import me.Integer.WorkTimer.data.WorkMonthSummary
import me.Integer.WorkTimer.data.WorkSchedule
import me.Integer.WorkTimer.data.WorkTimeCalculator
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 9-tier width x height responsive layout matrix for [WorkToggleWidget].
 */
enum class WidgetSizeTier {
    COMPACT_1X1,
    TALL_NARROW_1X2,
    STANDARD_2X1,
    WIDE_3X1,
    MEDIUM_2X2,
    MEDIUM_TALL_2X3,
    LARGE_3X2,
    XLARGE_3X3,
    FULL_3X4
}

/**
 * Single day slot in the widget's 7-day week strip or full current-month orb calendar.
 */
data class WidgetWeekDay(
    val date: LocalDate,
    val status: DayVisualStatus,
    val isToday: Boolean
)

/**
 * Pure-Kotlin snapshot of everything [WorkToggleWidget] needs to render any of its 9 size tiers.
 */
data class WidgetSnapshot(
    val isIn: Boolean,
    val today: LocalDate,
    val todaySummary: WorkDaySummary,
    val monthSummary: WorkMonthSummary,
    val todayScheduled: ScheduledDayType,
    val isTodayRemoteChecked: Boolean,
    val weekIndexInMonth: Int,
    val nextOfficeDay: LocalDate?,
    val currentWeek: List<WidgetWeekDay>,
    val monthLeadingBlanks: Int,
    val monthWeekRows: Int,
    val monthDays: List<WidgetWeekDay>
) {
    val todayProgressPermille: Int
        get() = (todaySummary.progressFraction * 1000f).toInt().coerceIn(0, 1000)

    val monthProgressPermille: Int
        get() = (monthSummary.progressFraction * 1000f).toInt().coerceIn(0, 1000)

    companion object {
        const val COL1_W_DP: Float = 40f
        const val COL2_W_DP: Float = 110f
        const val COL3_W_DP: Float = 180f

        const val ROW1_H_DP: Float = 40f
        const val ROW2_H_DP: Float = 135f
        const val ROW3_H_DP: Float = 225f
        const val ROW4_H_DP: Float = 320f

        /**
         * Selects the appropriate [WidgetSizeTier] for legacy options-based sizing (API 30) and
         * unit testing.
         */
        fun selectTier(minWidthDp: Int, minHeightDp: Int): WidgetSizeTier {
            val colBucket = when {
                minWidthDp in 1 until COL2_W_DP.toInt() -> 1
                minWidthDp >= COL3_W_DP.toInt() -> 3
                else -> 2
            }
            val rowBucket = when {
                minHeightDp >= ROW4_H_DP.toInt() -> 4
                minHeightDp >= ROW3_H_DP.toInt() -> 3
                minHeightDp >= ROW2_H_DP.toInt() -> 2
                else -> 1
            }
            return when (colBucket) {
                1 -> if (rowBucket >= 2) WidgetSizeTier.TALL_NARROW_1X2 else WidgetSizeTier.COMPACT_1X1
                2 -> when {
                    rowBucket >= 3 -> WidgetSizeTier.MEDIUM_TALL_2X3
                    rowBucket == 2 -> WidgetSizeTier.MEDIUM_2X2
                    else -> WidgetSizeTier.STANDARD_2X1
                }
                else -> when {
                    rowBucket >= 4 -> WidgetSizeTier.FULL_3X4
                    rowBucket == 3 -> WidgetSizeTier.XLARGE_3X3
                    rowBucket == 2 -> WidgetSizeTier.LARGE_3X2
                    else -> WidgetSizeTier.WIDE_3X1
                }
            }
        }

        /**
         * Builds a complete [WidgetSnapshot] from pure persisted data.
         */
        fun build(
            punches: List<Long>,
            dayChecks: Map<LocalDate, DayCheckType>,
            scheduleOverrides: Map<LocalDate, ScheduleOverride>,
            today: LocalDate,
            nowMillis: Long,
            zone: ZoneId
        ): WidgetSnapshot {
            val isIn = WorkTimeCalculator.currentState(punches) == PunchState.IN
            val segments = WorkTimeCalculator.segmentsFrom(punches, nowMillis)
            val yearMonth = YearMonth.from(today)
            val todaySummary = WorkTimeCalculator.summaryForDay(segments, today, zone, DAILY_GOAL_MILLIS)
            val monthSummary = WorkTimeCalculator.summaryForMonth(
                segments = segments,
                yearMonth = yearMonth,
                zone = zone,
                dayChecks = dayChecks,
                scheduleOverrides = scheduleOverrides
            )
            val todayScheduled = WorkSchedule.effectiveScheduleFor(today, scheduleOverrides)
            val isTodayRemote = !isIn && todaySummary.totalMillis == 0L && dayChecks[today] == DayCheckType.REMOTE

            val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
            val weekDays = ArrayList<WidgetWeekDay>(7)
            var offset = 0L
            while (offset < 7L) {
                val date = monday.plusDays(offset)
                val record = DayCheckResolver.resolveDay(date, segments, dayChecks, scheduleOverrides, zone)
                weekDays.add(WidgetWeekDay(date = date, status = record.visualStatus, isToday = date == today))
                offset++
            }

            val daysInMonth = yearMonth.lengthOfMonth()
            val monthLeadingBlanks = yearMonth.atDay(1).dayOfWeek.value - 1
            val monthWeekRows = ((monthLeadingBlanks + daysInMonth + 6) / 7).coerceIn(4, 6)
            val monthDays = ArrayList<WidgetWeekDay>(daysInMonth)
            val completedOfficeDates = HashSet<LocalDate>()
            var day = 1
            while (day <= daysInMonth) {
                val date = yearMonth.atDay(day)
                val record = DayCheckResolver.resolveDay(date, segments, dayChecks, scheduleOverrides, zone)
                if (record.countsAsOfficeDay) {
                    completedOfficeDates.add(date)
                }
                monthDays.add(WidgetWeekDay(date = date, status = record.visualStatus, isToday = date == today))
                day++
            }

            val nextOffice = WorkSchedule.nextScheduledOfficeDay(
                fromDate = today,
                yearMonth = yearMonth,
                overrides = scheduleOverrides,
                completedOfficeDays = completedOfficeDates
            )

            return WidgetSnapshot(
                isIn = isIn,
                today = today,
                todaySummary = todaySummary,
                monthSummary = monthSummary,
                todayScheduled = todayScheduled,
                isTodayRemoteChecked = isTodayRemote,
                weekIndexInMonth = WorkSchedule.weekIndexInMonth(today),
                nextOfficeDay = nextOffice,
                currentWeek = weekDays,
                monthLeadingBlanks = monthLeadingBlanks,
                monthWeekRows = monthWeekRows,
                monthDays = monthDays
            )
        }
    }
}
