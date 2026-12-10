package me.Integer.WorkTimer

import me.Integer.WorkTimer.data.DAILY_GOAL_MILLIS
import me.Integer.WorkTimer.data.MONTHLY_GOAL_MILLIS
import me.Integer.WorkTimer.data.PunchCodec
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.WorkSegment
import me.Integer.WorkTimer.data.WorkTimeCalculator
import me.Integer.WorkTimer.util.DurationFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Unit tests for the two areas where correctness is not obvious: encoding the punch list, and
 * turning punch timestamps into per-day durations.
 *
 * A fixed [ZoneOffset.UTC] is used throughout so the expected values do not depend on the machine
 * the tests run on.
 */
class ExampleUnitTest {

    private val zone: ZoneId = ZoneOffset.UTC

    private fun millisAt(day: Int, hour: Int, minute: Int): Long {
        return LocalDate.of(2024, 1, day)
            .atStartOfDay(zone)
            .plusHours(hour.toLong())
            .plusMinutes(minute.toLong())
            .toInstant()
            .toEpochMilli()
    }

    private fun hours(millis: Long): Long {
        return millis / (60L * 60L * 1000L)
    }

    private fun minutes(millis: Long): Long {
        return (millis / (60L * 1000L)) % 60L
    }

    // ------------------------------------------------------------------ goal

    @Test
    fun dailyGoalIsSevenAndAHalfHours() {
        assertEquals(27_000_000L, DAILY_GOAL_MILLIS)
    }

    @Test
    fun monthlyGoalIsFortyFiveHours() {
        assertEquals(162_000_000L, MONTHLY_GOAL_MILLIS)
    }

    // ---------------------------------------------------------------- codec

    @Test
    fun codecRoundTripsAList() {
        val original = listOf(1_000L, 5_000L, 9_000L, 13_000L)
        assertEquals(original, PunchCodec.decode(PunchCodec.encode(original)))
    }

    @Test
    fun codecDecodesEmptyAndNullToEmptyList() {
        assertTrue(PunchCodec.decode(null).isEmpty())
        assertTrue(PunchCodec.decode("").isEmpty())
        assertTrue(PunchCodec.decode("   ").isEmpty())
    }

    @Test
    fun codecEncodesEmptyListAsEmptyString() {
        assertEquals("", PunchCodec.encode(emptyList()))
    }

    @Test
    fun codecSkipsMalformedTokensAndNonPositiveValues() {
        val decoded = PunchCodec.decode("abc,1000,,0,-500,2000")
        assertEquals(listOf(1_000L, 2_000L), decoded)
    }

    @Test
    fun codecSortsUnsortedInput() {
        assertEquals(listOf(1_000L, 2_000L, 3_000L), PunchCodec.decode("3000,1000,2000"))
    }

    @Test
    fun codecCapsStoredEntriesAtTheMaximum() {
        val oversized = (1L..(PunchCodec.MAX_PUNCHES + 50L)).toList()
        val encoded = PunchCodec.encode(oversized)

        assertEquals(PunchCodec.MAX_PUNCHES, PunchCodec.decode(encoded).size)
        assertEquals(oversized.last(), PunchCodec.decode(encoded).last())
    }

    // -------------------------------------------------------------- state

    @Test
    fun stateIsOutForAnEmptyList() {
        assertEquals(PunchState.NOT_IN, WorkTimeCalculator.currentState(emptyList()))
    }

    @Test
    fun stateIsInForAnOddLengthList() {
        assertEquals(PunchState.IN, WorkTimeCalculator.currentState(listOf(1_000L)))
        assertEquals(PunchState.IN, WorkTimeCalculator.currentState(listOf(1_000L, 2_000L, 3_000L)))
    }

    @Test
    fun stateIsOutForAnEvenLengthList() {
        assertEquals(PunchState.NOT_IN, WorkTimeCalculator.currentState(listOf(1_000L, 2_000L)))
    }

    // ----------------------------------------------------------- segments

    @Test
    fun segmentsFromEmptyListIsEmpty() {
        assertTrue(WorkTimeCalculator.segmentsFrom(emptyList(), millisAt(1, 12, 0)).isEmpty())
    }

    @Test
    fun segmentsFromPairsEvenList() {
        val punches = listOf(millisAt(1, 9, 0), millisAt(1, 17, 30))
        val segments = WorkTimeCalculator.segmentsFrom(punches, millisAt(1, 18, 0))

        assertEquals(1, segments.size)
        assertEquals(punches[0], segments[0].start)
        assertEquals(punches[1], segments[0].end)
    }

    @Test
    fun segmentsFromOddListLeavesAnOpenTailCappedAtNow() {
        val start = millisAt(1, 9, 0)
        val now = millisAt(1, 12, 0)
        val segments = WorkTimeCalculator.segmentsFrom(listOf(start), now)

        assertEquals(1, segments.size)
        assertEquals(start, segments[0].start)
        assertEquals(now, segments[0].end)
    }

    @Test
    fun segmentsFromOpenTailNeverEndsBeforeNowGoesBackwards() {
        // A punch recorded after the supplied "now" (clock skew) must not yield a negative span.
        val futurePunch = millisAt(1, 23, 0)
        val segments = WorkTimeCalculator.segmentsFrom(listOf(futurePunch), millisAt(1, 9, 0))

        assertEquals(1, segments.size)
        assertTrue(segments[0].end!! >= segments[0].start)
    }

    @Test
    fun segmentsFromDiscardsZeroLengthPairs() {
        val same = millisAt(1, 9, 0)
        val segments = WorkTimeCalculator.segmentsFrom(listOf(same, same), millisAt(1, 10, 0))
        assertTrue(segments.isEmpty())
    }

    // ------------------------------------------------------------ day math

    @Test
    fun totalForASingleSessionWithinOneDay() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(millisAt(1, 9, 0), millisAt(1, 17, 30)),
            millisAt(1, 18, 0)
        )

        val summary = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 1, 1), zone)

        assertEquals(8L, hours(summary.totalMillis))
        assertEquals(30L, minutes(summary.totalMillis))
        assertEquals(1, summary.sessions.size)
        assertTrue(summary.isComplete)
    }

    @Test
    fun segmentsFromPairsThreeSessionsPlusOpenTail() {
        val punches = listOf(
            millisAt(1, 8, 0), millisAt(1, 10, 0),
            millisAt(1, 11, 0), millisAt(1, 13, 0),
            millisAt(1, 14, 0), millisAt(1, 16, 0),
            millisAt(1, 17, 0)
        )
        val now = millisAt(1, 18, 0)
        val segments = WorkTimeCalculator.segmentsFrom(punches, now)

        assertEquals(4, segments.size)
        assertEquals(millisAt(1, 14, 0), segments[2].start)
        assertEquals(millisAt(1, 16, 0), segments[2].end)
        assertEquals(millisAt(1, 17, 0), segments[3].start)
        assertEquals(now, segments[3].end)
    }

    @Test
    fun totalSumsMultipleSessionsInOneDay() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(
                millisAt(1, 9, 0), millisAt(1, 12, 0),
                millisAt(1, 13, 0), millisAt(1, 17, 30)
            ),
            millisAt(1, 18, 0)
        )

        val summary = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 1, 1), zone)

        assertEquals(7L, hours(summary.totalMillis))
        assertEquals(30L, minutes(summary.totalMillis))
        assertEquals(2, summary.sessions.size)
    }

    @Test
    fun sessionCrossingMidnightIsSplitAcrossTwoDays() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(millisAt(1, 22, 0), millisAt(2, 1, 0)),
            millisAt(2, 2, 0)
        )

        val firstDay = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 1, 1), zone)
        val secondDay = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 1, 2), zone)

        assertEquals(2L, hours(firstDay.totalMillis))
        assertEquals(0L, minutes(firstDay.totalMillis))

        assertEquals(1L, hours(secondDay.totalMillis))
        assertEquals(0L, minutes(secondDay.totalMillis))

        // The two halves must account for the whole session, with no loss or double counting.
        assertEquals(
            millisAt(2, 1, 0) - millisAt(1, 22, 0),
            firstDay.totalMillis + secondDay.totalMillis
        )
    }

    @Test
    fun dayWithNoPunchesHasZeroTotal() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(millisAt(1, 9, 0), millisAt(1, 17, 0)),
            millisAt(1, 18, 0)
        )

        val summary = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 3, 15), zone)

        assertEquals(0L, summary.totalMillis)
        assertTrue(summary.sessions.isEmpty())
        assertFalse(summary.isComplete)
    }

    @Test
    fun goalIsReportedAsReachedAtExactlySevenAndAHalfHours() {
        val segments = listOf(
            WorkSegment(millisAt(1, 0, 0), millisAt(1, 7, 30))
        )

        val summary = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 1, 1), zone)

        assertEquals(DAILY_GOAL_MILLIS, summary.totalMillis)
        assertTrue(summary.isComplete)
        assertEquals(0L, summary.remainingMillis)
        assertEquals(1f, summary.progressFraction)
    }

    @Test
    fun remainingMillisIsNeverNegative() {
        val segments = listOf(
            WorkSegment(millisAt(1, 0, 0), millisAt(1, 12, 0))
        )

        val summary = WorkTimeCalculator.summaryForDay(segments, LocalDate.of(2024, 1, 1), zone)

        assertEquals(0L, summary.remainingMillis)
        assertEquals(1f, summary.progressFraction)
    }

    @Test
    fun progressFractionIsClampedToZeroForAMisconfiguredGoal() {
        val summary = WorkTimeCalculator.summaryForDay(
            emptyList(),
            LocalDate.of(2024, 1, 1),
            zone,
            goalMillis = 0L
        )

        assertEquals(0f, summary.progressFraction)
        assertFalse(summary.isComplete)
    }

    @Test
    fun recentDaysExcludesDayWithoutWorkAndIsNewestFirst() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(millisAt(1, 9, 0), millisAt(1, 17, 0)),
            millisAt(1, 18, 0)
        )

        val summaries = WorkTimeCalculator.summariesForRecentDays(
            segments,
            today = LocalDate.of(2024, 1, 5),
            zone = zone,
            days = 10
        )

        assertEquals(1, summaries.size)
        assertEquals(LocalDate.of(2024, 1, 1), summaries[0].date)
    }

    @Test
    fun recentDaysLoopIsBoundedByTheRequestedWindow() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(millisAt(1, 9, 0), millisAt(1, 17, 0)),
            millisAt(1, 18, 0)
        )

        val summaries = WorkTimeCalculator.summariesForRecentDays(
            segments,
            today = LocalDate.of(2024, 12, 31),
            zone = zone,
            days = 2
        )

        assertTrue(summaries.isEmpty())
    }

    // ------------------------------------------------------------ month math

    @Test
    fun summaryForMonthSumsMultipleDaysAndCountsDaysWorked() {
        val segments = WorkTimeCalculator.segmentsFrom(
            listOf(
                millisAt(1, 9, 0), millisAt(1, 18, 0),   // 9h
                millisAt(2, 9, 0), millisAt(2, 15, 0)    // 6h
            ),
            millisAt(3, 12, 0)
        )

        val month = WorkTimeCalculator.summaryForMonth(segments, YearMonth.of(2024, 1), zone)

        assertEquals(15L, hours(month.totalMillis))
        assertEquals(30L, hours(month.remainingMillis))
        assertEquals(2, month.daysWorked)
        assertFalse(month.isComplete)
        assertEquals(0L, month.overtimeMillis)
    }

    @Test
    fun summaryForMonthSplitsShiftAcrossMonthBoundary() {
        val jan31Night = LocalDate.of(2024, 1, 31).atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
        val feb1Morning = LocalDate.of(2024, 2, 1).atTime(1, 0).atZone(zone).toInstant().toEpochMilli()
        val segments = listOf(WorkSegment(jan31Night, feb1Morning))

        val jan = WorkTimeCalculator.summaryForMonth(segments, YearMonth.of(2024, 1), zone)
        val feb = WorkTimeCalculator.summaryForMonth(segments, YearMonth.of(2024, 2), zone)

        assertEquals(2L, hours(jan.totalMillis))
        assertEquals(1, jan.daysWorked)
        assertEquals(1L, hours(feb.totalMillis))
        assertEquals(1, feb.daysWorked)
        assertEquals(feb1Morning - jan31Night, jan.totalMillis + feb.totalMillis)
    }

    @Test
    fun countdownAndTimerFormatSecondsWithoutOffByOneDrift() {
        assertEquals("7:30:00", DurationFormat.formatCountdown(DAILY_GOAL_MILLIS))
        assertEquals("7:29:59", DurationFormat.formatCountdown(DAILY_GOAL_MILLIS - 500L))
        assertEquals("0:00:01", DurationFormat.formatCountdown(1L))
        assertEquals("0:00:00", DurationFormat.formatCountdown(0L))
        assertEquals("0:00:00", DurationFormat.formatTimer(500L))
        assertEquals("0:00:01", DurationFormat.formatTimer(1_000L))
        assertEquals("45:00:00", DurationFormat.formatTimer(MONTHLY_GOAL_MILLIS))
        assertEquals("45h", DurationFormat.formatCompactGoal(MONTHLY_GOAL_MILLIS))
        assertEquals("7h 30m", DurationFormat.formatCompactGoal(DAILY_GOAL_MILLIS))
    }
}
