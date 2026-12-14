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
 * Responsive layout buckets for [WorkToggleWidget].
 */
enum class WidgetSizeTier {
    COMPACT_1X1,
    STANDARD_2X1,
    WIDE_3X1,
    MEDIUM_2X2,
    LARGE_3X2
}

/**
 * Single day slot in the widget's 7-day (Mon..Sun) current-week strip.
 */
data class WidgetWeekDay(
    val date: LocalDate,
    val status: DayVisualStatus,
    val isToday: Boolean
)

/**
 * Pure-Kotlin snapshot of everything [WorkToggleWidget] needs to render any size tier.
 */
data class WidgetSnapshot(
    val isIn: Boolean,
    val today: LocalDate,
    val todaySummary: WorkDaySummary,
    val monthSummary: WorkMonthSummary,
    val todayScheduled: ScheduledDayType,
    val isTodayRemoteChecked: Boolean,
    val weekIndexInMonth: Int,
    val currentWeek: List<WidgetWeekDay>
) {
    val todayProgressPermille: Int
        get() = (todaySummary.progressFraction * 1000f).toInt().coerceIn(0, 1000)

    companion object {
        const val COMPACT_W_DP: Float = 40f
        const val COMPACT_H_DP: Float = 40f
        const val STANDARD_W_DP: Float = 110f
        const val STANDARD_H_DP: Float = 40f
        const val WIDE_W_DP: Float = 180f
        const val WIDE_H_DP: Float = 40f
        const val MEDIUM_W_DP: Float = 110f
        const val MEDIUM_H_DP: Float = 100f
        const val LARGE_W_DP: Float = 180f
        const val LARGE_H_DP: Float = 100f

        /**
         * Selects the appropriate [WidgetSizeTier] for legacy options-based sizing (API 30) and
         * unit testing.
         */
        fun selectTier(minWidthDp: Int, minHeightDp: Int): WidgetSizeTier {
            if (minWidthDp in 1 until STANDARD_W_DP.toInt()) {
                return WidgetSizeTier.COMPACT_1X1
            }
            val isTall = minHeightDp >= MEDIUM_H_DP.toInt()
            val isWide = minWidthDp >= WIDE_W_DP.toInt()
            return when {
                isTall && isWide -> WidgetSizeTier.LARGE_3X2
                isTall -> WidgetSizeTier.MEDIUM_2X2
                isWide -> WidgetSizeTier.WIDE_3X1
                else -> WidgetSizeTier.STANDARD_2X1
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
            val todaySummary = WorkTimeCalculator.summaryForDay(segments, today, zone, DAILY_GOAL_MILLIS)
            val monthSummary = WorkTimeCalculator.summaryForMonth(
                segments = segments,
                yearMonth = YearMonth.from(today),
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

            return WidgetSnapshot(
                isIn = isIn,
                today = today,
                todaySummary = todaySummary,
                monthSummary = monthSummary,
                todayScheduled = todayScheduled,
                isTodayRemoteChecked = isTodayRemote,
                weekIndexInMonth = WorkSchedule.weekIndexInMonth(today),
                currentWeek = weekDays
            )
        }
    }
}
