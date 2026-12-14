package me.Integer.WorkTimer

import me.Integer.WorkTimer.data.DAILY_GOAL_MILLIS
import me.Integer.WorkTimer.data.DayCheckCodec
import me.Integer.WorkTimer.data.DayCheckResolver
import me.Integer.WorkTimer.data.DayCheckType
import me.Integer.WorkTimer.data.DayVisualStatus
import me.Integer.WorkTimer.data.ManualPunchEdit
import me.Integer.WorkTimer.data.ManualSessionError
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.ScheduleOverride
import me.Integer.WorkTimer.data.ScheduledDayType
import me.Integer.WorkTimer.data.WorkSchedule
import me.Integer.WorkTimer.data.WorkTimeCalculator
import me.Integer.WorkTimer.ui.ContributionGridView
import me.Integer.WorkTimer.ui.TimeFieldInput
import me.Integer.WorkTimer.widget.WidgetSizeTier
import me.Integer.WorkTimer.widget.WidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Pure-Kotlin unit tests for hybrid office schedule rules, monthly overrides, daily check codec
 * & resolution, and manual past session editing/removal.
 */
class WorkScheduleAndChecksTest {

    private val zone: ZoneId = ZoneOffset.UTC

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return LocalDate.of(year, month, day)
            .atStartOfDay(zone)
            .plusHours(hour.toLong())
            .plusMinutes(minute.toLong())
            .toInstant()
            .toEpochMilli()
    }

    // ------------------------------------------------------------- schedule

    @Test
    fun fourWeekMonthSchedulesWeeksOneTwoAndFourWedThuWithWeekThreeRemote() {
        // February 2026 starts Sunday Feb 1: pairs are (4,5), (11,12), (18,19), (25,26).
        val feb2026 = YearMonth.of(2026, 2)
        val officeDays = WorkSchedule.defaultOfficeDaysForMonth(feb2026)

        val expected = setOf(
            LocalDate.of(2026, 2, 4), LocalDate.of(2026, 2, 5),
            LocalDate.of(2026, 2, 11), LocalDate.of(2026, 2, 12),
            LocalDate.of(2026, 2, 25), LocalDate.of(2026, 2, 26)
        )
        assertEquals(expected, officeDays)
        assertEquals(ScheduledDayType.REMOTE, WorkSchedule.effectiveScheduleFor(LocalDate.of(2026, 2, 18)))
        assertEquals(ScheduledDayType.REMOTE, WorkSchedule.effectiveScheduleFor(LocalDate.of(2026, 2, 19)))
        assertEquals(ScheduledDayType.WEEKEND, WorkSchedule.effectiveScheduleFor(LocalDate.of(2026, 2, 7)))
    }

    @Test
    fun fiveWeekMonthKeepsSixDefaultOfficeDaysAndLeavesWeekThreeAndFiveRemote() {
        // April 2026 starts Wednesday Apr 1: 5 complete Wed+Thu pairs.
        val apr2026 = YearMonth.of(2026, 4)
        val officeDays = WorkSchedule.defaultOfficeDaysForMonth(apr2026)

        val expected = setOf(
            LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 2),
            LocalDate.of(2026, 4, 8), LocalDate.of(2026, 4, 9),
            LocalDate.of(2026, 4, 22), LocalDate.of(2026, 4, 23)
        )
        assertEquals(expected, officeDays)
        assertEquals(ScheduledDayType.REMOTE, WorkSchedule.effectiveScheduleFor(LocalDate.of(2026, 4, 15)))
        assertEquals(ScheduledDayType.REMOTE, WorkSchedule.effectiveScheduleFor(LocalDate.of(2026, 4, 29)))
    }

    @Test
    fun everyMonthInFullYearProducesSixDefaultOfficeDays() {
        for (month in 1..12) {
            val ym = YearMonth.of(2026, month)
            assertEquals("Expected 6 office days for $ym", 6, WorkSchedule.defaultOfficeDaysForMonth(ym).size)
        }
        // Also verify rare 28-day February starting on Thursday (3 complete pairs + 2 boundary days)
        assertEquals(6, WorkSchedule.defaultOfficeDaysForMonth(YearMonth.of(2029, 2)).size)
    }

    @Test
    fun scheduleOverridesCanSwapAddAndRemoveMonthlyOfficeDays() {
        val feb2026 = YearMonth.of(2026, 2)
        val desired = WorkSchedule.defaultOfficeDaysForMonth(feb2026).toMutableSet().apply {
            remove(LocalDate.of(2026, 2, 5))   // manager cancelled Thu
            add(LocalDate.of(2026, 2, 17))     // moved to Tue in week 3
            add(LocalDate.of(2026, 2, 20))     // added extra Fri
        }

        val overrides = WorkSchedule.applyMonthOfficeDays(emptyMap(), feb2026, desired)
        assertEquals(desired, WorkSchedule.effectiveOfficeDaysForMonth(feb2026, overrides))
        assertTrue(WorkSchedule.hasCustomScheduleForMonth(feb2026, overrides))
        assertEquals(ScheduleOverride.REMOVE_OFFICE, overrides[LocalDate.of(2026, 2, 5)])
        assertEquals(ScheduleOverride.ADD_OFFICE, overrides[LocalDate.of(2026, 2, 17)])

        // Dynamic monthly goal reflects 7 office days * 7.5h = 52.5h
        val monthSummary = WorkTimeCalculator.summaryForMonth(
            segments = emptyList(),
            yearMonth = feb2026,
            zone = zone,
            scheduleOverrides = overrides
        )
        assertEquals(7, monthSummary.officeDaysGoal)
        assertEquals(7L * DAILY_GOAL_MILLIS, monthSummary.goalMillis)
    }

    // --------------------------------------------------------------- codecs

    @Test
    fun dayCheckCodecRoundTripsAndSkipsCorruptTokens() {
        val original = mapOf(
            LocalDate.of(2026, 4, 1) to DayCheckType.OFFICE,
            LocalDate.of(2026, 4, 3) to DayCheckType.REMOTE
        )
        val encoded = DayCheckCodec.encodeChecks(original)
        assertEquals(original, DayCheckCodec.decodeChecks(encoded))
        assertEquals(original, DayCheckCodec.decodeChecks("bad,,2026-04-01:O,2026-99-99:R,2026-04-03:R,2026-04-04:Z"))
    }

    @Test
    fun scheduleOverrideCodecRoundTripsAndBoundsCapacity() {
        val original = mapOf(
            LocalDate.of(2026, 4, 2) to ScheduleOverride.REMOVE_OFFICE,
            LocalDate.of(2026, 4, 14) to ScheduleOverride.ADD_OFFICE
        )
        assertEquals(original, DayCheckCodec.decodeOverrides(DayCheckCodec.encodeOverrides(original)))
        assertTrue(DayCheckCodec.decodeOverrides(null).isEmpty())
    }

    // ------------------------------------------------------------- resolver

    @Test
    fun resolverMapsTimedManualAndScheduledStatesCorrectly() {
        val feb4 = LocalDate.of(2026, 2, 4)   // scheduled office
        val feb5 = LocalDate.of(2026, 2, 5)   // scheduled office
        val feb6 = LocalDate.of(2026, 2, 6)   // scheduled remote
        val feb11 = LocalDate.of(2026, 2, 11) // scheduled office

        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(millis(2026, 2, 4, 9, 0), millis(2026, 2, 4, 13, 0)), // 4h (> 50%, < 100%)
            millis(2026, 2, 12, 12, 0)
        )
        val checks = mapOf(
            feb6 to DayCheckType.REMOTE,
            feb11 to DayCheckType.OFFICE
        )

        val r4 = DayCheckResolver.resolveDay(feb4, segments, checks, emptyMap(), zone)
        val r5 = DayCheckResolver.resolveDay(feb5, segments, checks, emptyMap(), zone)
        val r6 = DayCheckResolver.resolveDay(feb6, segments, checks, emptyMap(), zone)
        val r11 = DayCheckResolver.resolveDay(feb11, segments, checks, emptyMap(), zone)

        assertEquals(DayVisualStatus.OFFICE_HIGH, r4.visualStatus)
        assertTrue(r4.countsAsOfficeDay)
        assertEquals(DayVisualStatus.SCHEDULED_OFFICE, r5.visualStatus)
        assertFalse(r5.countsAsOfficeDay)
        assertEquals(DayVisualStatus.REMOTE, r6.visualStatus)
        assertTrue(r6.countsAsRemoteDay)
        assertEquals(DayVisualStatus.OFFICE_COMPLETE, r11.visualStatus)
        assertTrue(r11.countsAsOfficeDay)
    }

    // ----------------------------------------------------- manual sessions

    @Test
    fun insertManualPastSessionPreservesOpenClockInState() {
        val now = millis(2026, 2, 10, 11, 0)
        val existingPunches = listOf(
            millis(2026, 2, 4, 9, 0), millis(2026, 2, 4, 17, 0),
            millis(2026, 2, 10, 9, 0) // currently clocked IN
        )
        val edit = WorkTimeCalculator.insertManualSession(
            punches = existingPunches,
            startMillis = millis(2026, 2, 5, 9, 30),
            endMillis = millis(2026, 2, 5, 17, 15),
            now = now
        )

        assertTrue(edit is ManualPunchEdit.Valid)
        val updated = (edit as ManualPunchEdit.Valid).punches
        assertEquals(5, updated.size)
        assertEquals(PunchState.IN, WorkTimeCalculator.currentState(updated))
        assertEquals(millis(2026, 2, 10, 9, 0), updated.last())
    }

    @Test
    fun insertManualSessionRejectsInvalidFutureAndOverlappingRanges() {
        val now = millis(2026, 2, 10, 12, 0)
        val existing = listOf(
            millis(2026, 2, 4, 9, 0), millis(2026, 2, 4, 17, 0),
            millis(2026, 2, 10, 10, 0)
        )

        val invalid = WorkTimeCalculator.insertManualSession(
            existing, millis(2026, 2, 5, 17, 0), millis(2026, 2, 5, 9, 0), now
        )
        assertEquals(ManualPunchEdit.Invalid(ManualSessionError.INVALID_RANGE), invalid)

        val future = WorkTimeCalculator.insertManualSession(
            existing, millis(2026, 2, 10, 8, 0), millis(2026, 2, 10, 14, 0), now
        )
        assertEquals(ManualPunchEdit.Invalid(ManualSessionError.IN_FUTURE), future)

        val overlapClosed = WorkTimeCalculator.insertManualSession(
            existing, millis(2026, 2, 4, 16, 0), millis(2026, 2, 4, 18, 0), now
        )
        assertEquals(ManualPunchEdit.Invalid(ManualSessionError.OVERLAPS_EXISTING), overlapClosed)

        val overlapOpen = WorkTimeCalculator.insertManualSession(
            existing, millis(2026, 2, 10, 9, 0), millis(2026, 2, 10, 11, 0), now
        )
        assertEquals(ManualPunchEdit.Invalid(ManualSessionError.OVERLAPS_EXISTING), overlapOpen)
    }

    @Test
    fun removeAndUpdateIndividualSessionsPreserveParity() {
        val s1Start = millis(2026, 2, 4, 9, 0)
        val s1End = millis(2026, 2, 4, 12, 0)
        val s2Start = millis(2026, 2, 4, 13, 0)
        val s2End = millis(2026, 2, 4, 17, 30)
        val openStart = millis(2026, 2, 5, 9, 0)
        val punches = listOf(s1Start, s1End, s2Start, s2End, openStart)

        // Remove middle closed session
        val afterMiddleRemoved = WorkTimeCalculator.removeSession(punches, s1Start, s1End)
        assertNotNull(afterMiddleRemoved)
        assertEquals(listOf(s2Start, s2End, openStart), afterMiddleRemoved)
        assertEquals(PunchState.IN, WorkTimeCalculator.currentState(afterMiddleRemoved!!))

        // Remove open session
        val afterOpenRemoved = WorkTimeCalculator.removeSession(afterMiddleRemoved, openStart, null)
        assertNotNull(afterOpenRemoved)
        assertEquals(listOf(s2Start, s2End), afterOpenRemoved)
        assertEquals(PunchState.NOT_IN, WorkTimeCalculator.currentState(afterOpenRemoved!!))

        // Update remaining session
        val updated = WorkTimeCalculator.updateSession(
            punches = afterOpenRemoved,
            oldStart = s2Start,
            oldEnd = s2End,
            newStart = millis(2026, 2, 4, 12, 30),
            newEnd = millis(2026, 2, 4, 18, 0),
            now = millis(2026, 2, 5, 12, 0)
        )
        assertTrue(updated is ManualPunchEdit.Valid)
        assertEquals(
            listOf(millis(2026, 2, 4, 12, 30), millis(2026, 2, 4, 18, 0)),
            (updated as ManualPunchEdit.Valid).punches
        )

        // Removing a non-existent session returns null
        assertNull(WorkTimeCalculator.removeSession(afterOpenRemoved, s1Start, s1End))
    }

    // --------------------------------------------------- time input & grid

    @Test
    fun timeFieldOverwritesZeroZeroOnFreshFocusAndAutoAdvancesAfterTwoDigits() {
        // Keyboard appends "1" after "00" while freshFocus is armed -> overwrites to "1"
        val first = TimeFieldInput.process(raw = "001", insertedStart = 2, insertedCount = 1, freshFocus = true, maxValue = 23)
        assertEquals("1", first.text)
        assertFalse(first.shouldAdvanceFocus)

        // Second digit "5" completes "15" -> advances to minute field
        val second = TimeFieldInput.process(raw = "15", insertedStart = 1, insertedCount = 1, freshFocus = false, maxValue = 23)
        assertEquals("15", second.text)
        assertTrue(second.shouldAdvanceFocus)

        // Out-of-range hour "29" clamps safely to "23" and advances
        val clamped = TimeFieldInput.process(raw = "29", insertedStart = 1, insertedCount = 1, freshFocus = false, maxValue = 23)
        assertEquals("23", clamped.text)
        assertTrue(clamped.shouldAdvanceFocus)

        // Backspace never auto-advances
        val deleted = TimeFieldInput.process(raw = "1", insertedStart = 1, insertedCount = 0, freshFocus = false, maxValue = 59)
        assertEquals("1", deleted.text)
        assertFalse(deleted.shouldAdvanceFocus)
    }

    @Test
    fun monthWeekRowCountCoversFourFiveAndSixWeekMonths() {
        assertEquals(4, ContributionGridView.computeMonthWeekRowCount(YearMonth.of(2021, 2))) // Mon Feb 1, 28 days
        assertEquals(5, ContributionGridView.computeMonthWeekRowCount(YearMonth.of(2026, 4))) // Wed Apr 1, 30 days
        assertEquals(6, ContributionGridView.computeMonthWeekRowCount(YearMonth.of(2026, 3))) // Sun Mar 1, 31 days
    }

    // --------------------------------------------------------- widget

    @Test
    fun widgetSizeTierSelectsAllNineWidthAndHeightBuckets() {
        assertEquals(WidgetSizeTier.COMPACT_1X1, WidgetSnapshot.selectTier(60, 110))
        assertEquals(WidgetSizeTier.TALL_NARROW_1X2, WidgetSnapshot.selectTier(60, 150))
        assertEquals(WidgetSizeTier.STANDARD_2X1, WidgetSnapshot.selectTier(130, 110))
        assertEquals(WidgetSizeTier.WIDE_3X1, WidgetSnapshot.selectTier(210, 110))
        assertEquals(WidgetSizeTier.MEDIUM_2X2, WidgetSnapshot.selectTier(140, 150))
        assertEquals(WidgetSizeTier.MEDIUM_TALL_2X3, WidgetSnapshot.selectTier(140, 240))
        assertEquals(WidgetSizeTier.LARGE_3X2, WidgetSnapshot.selectTier(220, 150))
        assertEquals(WidgetSizeTier.XLARGE_3X3, WidgetSnapshot.selectTier(220, 240))
        assertEquals(WidgetSizeTier.FULL_3X4, WidgetSnapshot.selectTier(220, 340))
    }

    @Test
    fun widgetSnapshotBuildsSevenDayStripAndFullMonthCalendarData() {
        // Wed 2026-02-04 is Week 1 scheduled office; Tue 2026-02-03 marked remote
        val today = LocalDate.of(2026, 2, 4)
        val now = millis(2026, 2, 4, 12, 45)
        val punches = listOf(millis(2026, 2, 4, 9, 0)) // clocked IN 3h 45m = 50%
        val checks = mapOf(LocalDate.of(2026, 2, 3) to DayCheckType.REMOTE)

        val snap = WidgetSnapshot.build(punches, checks, emptyMap(), today, now, zone)
        assertTrue(snap.isIn)
        assertEquals(500, snap.todayProgressPermille)
        assertEquals(1, snap.monthSummary.officeDaysCompleted)
        assertEquals(6, snap.monthSummary.officeDaysGoal)
        assertEquals(LocalDate.of(2026, 2, 5), snap.nextOfficeDay)
        assertEquals(7, snap.currentWeek.size)
        assertEquals(LocalDate.of(2026, 2, 2), snap.currentWeek[0].date)
        assertEquals(DayVisualStatus.REMOTE, snap.currentWeek[1].status)
        assertEquals(DayVisualStatus.OFFICE_HIGH, snap.currentWeek[2].status)
        assertTrue(snap.currentWeek[2].isToday)
        assertEquals(DayVisualStatus.SCHEDULED_OFFICE, snap.currentWeek[3].status)

        // Feb 2026 starts Sunday Feb 1 (6 leading Mon..Sat blanks, 28 days -> 5 rows)
        assertEquals(6, snap.monthLeadingBlanks)
        assertEquals(5, snap.monthWeekRows)
        assertEquals(28, snap.monthDays.size)
        assertEquals(LocalDate.of(2026, 2, 1), snap.monthDays[0].date)
        assertTrue(snap.monthDays[3].isToday)
    }
}
