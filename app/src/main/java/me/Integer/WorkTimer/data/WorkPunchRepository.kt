package me.Integer.WorkTimer.data

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Why a punch could not be recorded.
 *
 * Mapped to a user-facing string by the caller, so this class stays free of resource lookups.
 */
enum class PunchError {
    /** The write to `SharedPreferences` was rejected. */
    SAVE_FAILED,

    /** The bounded punch list is full; history must be cleared first. */
    LIST_FULL
}

/**
 * Outcome of a punch toggle.
 */
sealed interface PunchResult {
    data class Success(val state: PunchState, val timestamp: Long) : PunchResult
    data class Failure(val error: PunchError) : PunchResult
}

/**
 * Why a manual past entry/exit session could not be saved.
 */
enum class ManualSessionError {
    INVALID_RANGE,
    IN_FUTURE,
    OVERLAPS_EXISTING,
    NOT_FOUND,
    LIST_FULL,
    SAVE_FAILED
}

/**
 * Outcome of adding or updating a manual session.
 */
sealed interface ManualSessionResult {
    object Success : ManualSessionResult
    data class Failure(val error: ManualSessionError) : ManualSessionResult
}

/**
 * Outcome of an undo.
 */
sealed interface UndoResult {
    object Undone : UndoResult
    object NothingToUndo : UndoResult
    object Failure : UndoResult
}

/**
 * Owns all persistence for the punch list.
 *
 * ## Storage
 *
 * A single `SharedPreferences` string holding comma-separated epoch millis, encoded by
 * [PunchCodec]. No Room, no DataStore, no new dependencies: the entire dataset is a few hundred
 * integers.
 *
 * ## Why `commit()` rather than `apply()`
 *
 * [toggle] uses the synchronous [SharedPreferences.Editor.commit] on purpose. A punch is a
 * one-shot, user-initiated, low-frequency write of a handful of bytes, and the user needs to see
 * the result immediately. Deferring to `apply()` would risk a force-stop losing the punch, which
 * for this app means losing real money.
 *
 * ## Lifecycle
 *
 * Only `context.applicationContext` is retained, so the repository can never leak an Activity.
 */
class WorkPunchRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * All stored punches, sorted ascending.
     */
    fun punches(): List<Long> {
        return PunchCodec.decode(prefs.getString(KEY_PUNCHES, null))
    }

    /**
     * Whether the user is currently clocked in.
     */
    fun state(): PunchState {
        return WorkTimeCalculator.currentState(punches())
    }

    /**
     * Appends a punch, which flips the current state.
     *
     * Because the list alternates by construction, appending the opposite punch is always the
     * correct operation whether we are clocking in or out.
     *
     * @param now epoch millis to record. Passed in by the caller for testability.
     */
    fun toggle(now: Long): PunchResult {
        if (now <= 0L) {
            return PunchResult.Failure(PunchError.SAVE_FAILED)
        }

        val existing = punches()
        if (existing.size >= PunchCodec.MAX_PUNCHES) {
            return PunchResult.Failure(PunchError.LIST_FULL)
        }

        val updated = existing + now
        val encoded = PunchCodec.encode(updated)

        val saved = runCatching {
            prefs.edit().putString(KEY_PUNCHES, encoded).commit()
        }.getOrDefault(false)

        if (!saved) {
            return PunchResult.Failure(PunchError.SAVE_FAILED)
        }

        return PunchResult.Success(
            state = WorkTimeCalculator.currentState(updated),
            timestamp = now
        )
    }

    /**
     * Removes the most recent punch.
     *
     * Used to correct a mis-tap. Dropping the last element restores the correct parity
     * automatically, so no state repair is needed.
     */
    fun undoLastPunch(): UndoResult {
        val existing = punches()
        if (existing.isEmpty()) {
            return UndoResult.NothingToUndo
        }

        val updated = existing.dropLast(1)
        val encoded = PunchCodec.encode(updated)

        val saved = runCatching {
            prefs.edit().putString(KEY_PUNCHES, encoded).commit()
        }.getOrDefault(false)

        return if (saved) UndoResult.Undone else UndoResult.Failure
    }

    /**
     * Adds a validated closed session `[startMillis, endMillis]` for a past or earlier-today stay.
     *
     * Also clears any conflicting `REMOTE` check on the session's start date.
     */
    fun addManualSession(
        startMillis: Long,
        endMillis: Long,
        now: Long,
        zone: ZoneId
    ): ManualSessionResult {
        val existing = punches()
        val edit = WorkTimeCalculator.insertManualSession(existing, startMillis, endMillis, now)
        if (edit is ManualPunchEdit.Invalid) {
            return ManualSessionResult.Failure(edit.error)
        }

        val updatedPunches = (edit as ManualPunchEdit.Valid).punches
        val checks = dayChecks().toMutableMap()
        val startDate = Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate()
        if (checks[startDate] == DayCheckType.REMOTE) {
            checks.remove(startDate)
        }

        val saved = runCatching {
            prefs.edit()
                .putString(KEY_PUNCHES, PunchCodec.encode(updatedPunches))
                .putString(KEY_DAY_CHECKS, DayCheckCodec.encodeChecks(checks))
                .commit()
        }.getOrDefault(false)

        return if (saved) ManualSessionResult.Success else ManualSessionResult.Failure(ManualSessionError.SAVE_FAILED)
    }

    /**
     * Updates an existing closed session `(oldStart, oldEnd)` to `(newStart, newEnd)`.
     */
    fun updateManualSession(
        oldStart: Long,
        oldEnd: Long,
        newStart: Long,
        newEnd: Long,
        now: Long,
        zone: ZoneId
    ): ManualSessionResult {
        val existing = punches()
        val edit = WorkTimeCalculator.updateSession(existing, oldStart, oldEnd, newStart, newEnd, now)
        if (edit is ManualPunchEdit.Invalid) {
            return ManualSessionResult.Failure(edit.error)
        }

        val updatedPunches = (edit as ManualPunchEdit.Valid).punches
        val checks = dayChecks().toMutableMap()
        val newStartDate = Instant.ofEpochMilli(newStart).atZone(zone).toLocalDate()
        if (checks[newStartDate] == DayCheckType.REMOTE) {
            checks.remove(newStartDate)
        }

        val saved = runCatching {
            prefs.edit()
                .putString(KEY_PUNCHES, PunchCodec.encode(updatedPunches))
                .putString(KEY_DAY_CHECKS, DayCheckCodec.encodeChecks(checks))
                .commit()
        }.getOrDefault(false)

        return if (saved) ManualSessionResult.Success else ManualSessionResult.Failure(ManualSessionError.SAVE_FAILED)
    }

    /**
     * Removes a single closed session `(startMillis, endMillis)` or, when [endMillis] is `null`,
     * removes the trailing open punch-in matching [startMillis].
     */
    fun removeSession(startMillis: Long, endMillis: Long?): Boolean {
        val updated = WorkTimeCalculator.removeSession(punches(), startMillis, endMillis) ?: return false
        return runCatching {
            prefs.edit().putString(KEY_PUNCHES, PunchCodec.encode(updated)).commit()
        }.getOrDefault(false)
    }

    /**
     * All manually recorded Office/Remote day checks.
     */
    fun dayChecks(): Map<LocalDate, DayCheckType> {
        return DayCheckCodec.decodeChecks(prefs.getString(KEY_DAY_CHECKS, null))
    }

    /**
     * Sets a manual [DayCheckType] (`OFFICE` or `REMOTE`) for [date].
     */
    fun setDayCheck(date: LocalDate, type: DayCheckType): Boolean {
        val updated = dayChecks().toMutableMap()
        updated[date] = type
        return runCatching {
            prefs.edit().putString(KEY_DAY_CHECKS, DayCheckCodec.encodeChecks(updated)).commit()
        }.getOrDefault(false)
    }

    /**
     * Removes any manual check on [date].
     */
    fun removeDayCheck(date: LocalDate): Boolean {
        val updated = dayChecks().toMutableMap()
        if (updated.remove(date) == null) return true
        return runCatching {
            prefs.edit().putString(KEY_DAY_CHECKS, DayCheckCodec.encodeChecks(updated)).commit()
        }.getOrDefault(false)
    }

    /**
     * All user schedule overrides across months.
     */
    fun scheduleOverrides(): Map<LocalDate, ScheduleOverride> {
        return DayCheckCodec.decodeOverrides(prefs.getString(KEY_SCHEDULE_OVERRIDES, null))
    }

    /**
     * Toggles whether [date] is scheduled as an in-office day in its month.
     */
    fun toggleScheduledOfficeDay(date: LocalDate): Boolean {
        val yearMonth = YearMonth.from(date)
        val current = scheduleOverrides()
        val effective = WorkSchedule.effectiveOfficeDaysForMonth(yearMonth, current).toMutableSet()
        if (!effective.remove(date)) {
            effective.add(date)
        }
        return setMonthOfficeDays(yearMonth, effective)
    }

    /**
     * Replaces the scheduled office days for [yearMonth] with [desiredOfficeDays].
     */
    fun setMonthOfficeDays(yearMonth: YearMonth, desiredOfficeDays: Set<LocalDate>): Boolean {
        val updated = WorkSchedule.applyMonthOfficeDays(scheduleOverrides(), yearMonth, desiredOfficeDays)
        return runCatching {
            prefs.edit().putString(KEY_SCHEDULE_OVERRIDES, DayCheckCodec.encodeOverrides(updated)).commit()
        }.getOrDefault(false)
    }

    /**
     * Erases all recorded punches and daily checks.
     */
    fun clearAll(): Boolean {
        return runCatching {
            prefs.edit()
                .remove(KEY_PUNCHES)
                .remove(KEY_DAY_CHECKS)
                .commit()
        }.getOrDefault(false)
    }

    /**
     * Summary for a single day.
     */
    fun summaryFor(
        date: LocalDate,
        zone: ZoneId,
        now: Long,
        goalMillis: Long = DAILY_GOAL_MILLIS
    ): WorkDaySummary {
        val segments = WorkTimeCalculator.segmentsFrom(punches(), now)
        return WorkTimeCalculator.summaryForDay(segments, date, zone, goalMillis)
    }

    /**
     * Summary for a calendar month, incorporating manual checks and schedule overrides.
     */
    fun summaryForMonth(
        yearMonth: YearMonth,
        zone: ZoneId,
        now: Long,
        goalMillis: Long? = null
    ): WorkMonthSummary {
        val segments = WorkTimeCalculator.segmentsFrom(punches(), now)
        return WorkTimeCalculator.summaryForMonth(
            segments = segments,
            yearMonth = yearMonth,
            zone = zone,
            goalMillis = goalMillis,
            dayChecks = dayChecks(),
            scheduleOverrides = scheduleOverrides()
        )
    }

    /**
     * History for the last [days] days, newest first, excluding days with no work.
     */
    fun history(
        today: LocalDate,
        zone: ZoneId,
        now: Long,
        days: Int = WorkTimeCalculator.MAX_HISTORY_DAYS,
        goalMillis: Long = DAILY_GOAL_MILLIS
    ): List<WorkDaySummary> {
        val boundedDays = days.coerceIn(1, WorkTimeCalculator.MAX_HISTORY_DAYS)
        val segments = WorkTimeCalculator.segmentsFrom(punches(), now)
        return WorkTimeCalculator.summariesForRecentDays(segments, today, zone, boundedDays, goalMillis)
    }

    private companion object {
        const val PREFS_NAME = "work_timer_punches"
        const val KEY_PUNCHES = "punch_list"
        const val KEY_DAY_CHECKS = "day_checks"
        const val KEY_SCHEDULE_OVERRIDES = "schedule_overrides"
    }
}
