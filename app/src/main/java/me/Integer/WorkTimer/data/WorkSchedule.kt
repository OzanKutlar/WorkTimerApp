package me.Integer.WorkTimer.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * Planned attendance category for a calendar day.
 */
enum class ScheduledDayType {
    OFFICE,
    REMOTE,
    WEEKEND
}

/**
 * Manual per-day override on top of the default monthly office schedule.
 */
enum class ScheduleOverride {
    /** Explicitly scheduled as an in-office day (even if normally remote or weekend). */
    ADD_OFFICE,

    /** Explicitly removed from the default in-office schedule. */
    REMOVE_OFFICE
}

/**
 * Pure-Kotlin hybrid schedule rules.
 *
 * By default, each calendar month schedules **6 in-office days**: Wednesday + Thursday of
 * Weeks 1, 2, and 4, with Week 3 fully remote (and Week 5 remote by default in 5-week months).
 * Individual dates can be added or removed via [ScheduleOverride] when manager-side schedules shift.
 */
object WorkSchedule {

    const val DEFAULT_MONTHLY_OFFICE_DAYS: Int = 6

    /**
     * Computes the default scheduled in-office dates for [yearMonth].
     *
     * Finds all complete `(Wednesday, Thursday)` pairs inside the month:
     * - Months with 4 or 5 complete pairs: pairs #1, #2, and #4 (Weeks 1, 2, 4 -> 6 days; Week 3
     *   and any Week 5 are remote).
     * - Rare 28-day February starting on Thursday (3 complete pairs plus Thu 1st and Wed 28th):
     *   pairs #1 and #2 plus the two boundary weekdays (still 6 days, Week 3 remote).
     */
    fun defaultOfficeDaysForMonth(yearMonth: YearMonth): Set<LocalDate> {
        val daysInMonth = yearMonth.lengthOfMonth()
        val pairs = ArrayList<Pair<LocalDate, LocalDate>>(5)

        var day = 1
        while (day < daysInMonth) {
            val date = yearMonth.atDay(day)
            if (date.dayOfWeek == DayOfWeek.WEDNESDAY) {
                pairs.add(date to date.plusDays(1))
            }
            day++
        }

        val officeDays = LinkedHashSet<LocalDate>(DEFAULT_MONTHLY_OFFICE_DAYS)
        if (pairs.size >= 4) {
            addPair(officeDays, pairs[0])
            addPair(officeDays, pairs[1])
            addPair(officeDays, pairs[3])
        } else {
            if (pairs.isNotEmpty()) addPair(officeDays, pairs[0])
            if (pairs.size >= 2) addPair(officeDays, pairs[1])
            val first = yearMonth.atDay(1)
            val last = yearMonth.atDay(daysInMonth)
            if (first.dayOfWeek == DayOfWeek.THURSDAY) officeDays.add(first)
            if (last.dayOfWeek == DayOfWeek.WEDNESDAY) officeDays.add(last)
        }

        return officeDays
    }

    /**
     * Returns the effective set of scheduled office dates for [yearMonth] after applying
     * user-defined [overrides].
     */
    fun effectiveOfficeDaysForMonth(
        yearMonth: YearMonth,
        overrides: Map<LocalDate, ScheduleOverride> = emptyMap()
    ): Set<LocalDate> {
        val effective = LinkedHashSet(defaultOfficeDaysForMonth(yearMonth))
        for ((date, override) in overrides) {
            if (YearMonth.from(date) != yearMonth) continue
            when (override) {
                ScheduleOverride.ADD_OFFICE -> effective.add(date)
                ScheduleOverride.REMOVE_OFFICE -> effective.remove(date)
            }
        }
        return effective
    }

    /**
     * Returns the effective [ScheduledDayType] for [date].
     */
    fun effectiveScheduleFor(
        date: LocalDate,
        overrides: Map<LocalDate, ScheduleOverride> = emptyMap()
    ): ScheduledDayType {
        val officeDays = effectiveOfficeDaysForMonth(YearMonth.from(date), overrides)
        if (date in officeDays) return ScheduledDayType.OFFICE
        return if (isWeekend(date)) ScheduledDayType.WEEKEND else ScheduledDayType.REMOTE
    }

    /**
     * True if [yearMonth] has any manual schedule overrides differing from the default.
     */
    fun hasCustomScheduleForMonth(
        yearMonth: YearMonth,
        overrides: Map<LocalDate, ScheduleOverride>
    ): Boolean {
        for (date in overrides.keys) {
            if (YearMonth.from(date) == yearMonth) return true
        }
        return false
    }

    /**
     * Computes the overrides map entries required so [yearMonth] has exactly [desiredOfficeDays].
     *
     * Existing overrides for other months are preserved untouched.
     */
    fun applyMonthOfficeDays(
        existingOverrides: Map<LocalDate, ScheduleOverride>,
        yearMonth: YearMonth,
        desiredOfficeDays: Set<LocalDate>
    ): Map<LocalDate, ScheduleOverride> {
        val updated = LinkedHashMap<LocalDate, ScheduleOverride>(existingOverrides.size + 8)
        for ((date, override) in existingOverrides) {
            if (YearMonth.from(date) != yearMonth) {
                updated[date] = override
            }
        }

        val defaults = defaultOfficeDaysForMonth(yearMonth)
        for (date in desiredOfficeDays) {
            if (YearMonth.from(date) == yearMonth && date !in defaults) {
                updated[date] = ScheduleOverride.ADD_OFFICE
            }
        }
        for (date in defaults) {
            if (date !in desiredOfficeDays) {
                updated[date] = ScheduleOverride.REMOVE_OFFICE
            }
        }
        return updated
    }

    /**
     * Returns the earliest scheduled office day in [yearMonth] on or after [fromDate] that has
     * not already been completed, or `null` if none remain.
     */
    fun nextScheduledOfficeDay(
        fromDate: LocalDate,
        yearMonth: YearMonth,
        overrides: Map<LocalDate, ScheduleOverride>,
        completedOfficeDays: Set<LocalDate>
    ): LocalDate? {
        val effective = effectiveOfficeDaysForMonth(yearMonth, overrides).sorted()
        for (date in effective) {
            if (!date.isBefore(fromDate) && date !in completedOfficeDays) {
                return date
            }
        }
        return null
    }

    /**
     * 1-based Monday-starting week index of [date] inside its calendar month (1..6).
     */
    fun weekIndexInMonth(date: LocalDate): Int {
        val firstDayOffset = date.withDayOfMonth(1).dayOfWeek.value - 1
        return ((date.dayOfMonth - 1 + firstDayOffset) / 7) + 1
    }

    fun isWeekend(date: LocalDate): Boolean {
        return date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    }

    private fun addPair(target: MutableSet<LocalDate>, pair: Pair<LocalDate, LocalDate>) {
        target.add(pair.first)
        target.add(pair.second)
    }
}
