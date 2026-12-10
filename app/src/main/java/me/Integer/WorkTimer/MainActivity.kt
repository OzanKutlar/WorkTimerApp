package me.Integer.WorkTimer

import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import me.Integer.WorkTimer.data.PunchError
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.UndoResult
import me.Integer.WorkTimer.data.WorkDaySummary
import me.Integer.WorkTimer.data.WorkMonthSummary
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.data.WorkSegment
import me.Integer.WorkTimer.data.WorkTimeCalculator
import me.Integer.WorkTimer.databinding.ActivityMainBinding
import me.Integer.WorkTimer.databinding.ItemHistoryDayBinding
import me.Integer.WorkTimer.databinding.ItemSessionRowBinding
import me.Integer.WorkTimer.util.DurationFormat
import me.Integer.WorkTimer.widget.WorkToggleWidget
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Single screen of the Work Timer app, styled after LocalWhisper's One UI Material 3 design system.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: WorkPunchRepository

    private val mainHandler = Handler(Looper.getMainLooper())

    private val zone: ZoneId
        get() = ZoneId.systemDefault()

    /** Tracks the last rendered history snapshot so 1-second ticks avoid redundant row inflation. */
    private var lastHistoryKey: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            render()
            mainHandler.postDelayed(this, TICK_MILLIS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = WorkPunchRepository(this)

        applyWindowInsets()
        setupActions()
    }

    override fun onResume() {
        super.onResume()
        lastHistoryKey = null
        render()
        startTickerIfActive()
    }

    override fun onPause() {
        super.onPause()
        stopTicker()
    }

    // ---------------------------------------------------------------- setup

    private fun applyWindowInsets() {
        val horizontal = resources.getDimensionPixelSize(R.dimen.page_margin_horizontal)
        val baseTop = resources.getDimensionPixelSize(R.dimen.page_margin_vertical)
        val baseBottom = resources.getDimensionPixelSize(R.dimen.page_margin_vertical)
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.contentContainer.setPadding(
                horizontal + bars.left,
                baseTop + bars.top,
                horizontal + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun setupActions() {
        binding.punchButton.setOnClickListener { onTogglePunch() }
        binding.undoRow.setOnClickListener { onUndoPunch() }
        binding.clearRow.setOnClickListener { confirmClearHistory() }
    }

    // ---------------------------------------------------------------- rendering

    private fun render() {
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        val currentMonth = YearMonth.from(today)
        val punches = repository.punches()
        val isIn = WorkTimeCalculator.currentState(punches) == PunchState.IN
        val openStart = if (isIn) punches.lastOrNull() else null
        val segments = WorkTimeCalculator.segmentsFrom(punches, now)
        val summary = WorkTimeCalculator.summaryForDay(segments, today, zone)
        val monthSummary = WorkTimeCalculator.summaryForMonth(segments, currentMonth, zone)

        bindHeaderAndStatus(today, isIn)
        bindCountdownRing(summary)
        bindPunchButton(isIn)
        bindSessions(summary, openStart, now)
        bindMonthlySummary(monthSummary)
        bindActionRows(punches, isIn)

        val historyKey = "$today|${punches.size}|${punches.lastOrNull() ?: 0L}|${summary.totalMillis / 60_000L}"
        if (historyKey != lastHistoryKey) {
            lastHistoryKey = historyKey
            renderHistory(segments, today, openStart)
        }
    }

    private fun bindHeaderAndStatus(today: LocalDate, isIn: Boolean) {
        val stateLabel = getString(if (isIn) R.string.widget_at_work else R.string.widget_out_of_work)
        val statusColor = ContextCompat.getColor(
            this,
            if (isIn) R.color.wt_success else R.color.wt_text_secondary
        )
        val pillBgColor = ContextCompat.getColor(
            this,
            if (isIn) R.color.wt_success_soft else R.color.wt_pill_bg
        )

        binding.statusSubtitle.text = getString(R.string.status_header_format, stateLabel, today.format(DATE_FORMAT))
        binding.statusSubtitle.setTextColor(statusColor)

        binding.statusPillText.text = stateLabel
        binding.statusPillText.setTextColor(statusColor)
        binding.statusDot.background = makeTintedDrawable(R.drawable.bg_status_dot, statusColor)
        binding.statusPill.background = makeTintedDrawable(R.drawable.bg_status_pill, pillBgColor)
    }

    private fun makeTintedDrawable(@DrawableRes resId: Int, color: Int): Drawable {
        val drawable = ContextCompat.getDrawable(this, resId)?.mutate()
        drawable?.setTint(color)
        return drawable ?: ColorDrawable(color)
    }

    private fun bindCountdownRing(summary: WorkDaySummary) {
        binding.heroGoalLabel.text =
            getString(R.string.today_goal_header, DurationFormat.formatCompactGoal(summary.goalMillis))
        binding.heroWorkedText.text =
            getString(R.string.countdown_worked_format, DurationFormat.formatTimer(summary.totalMillis))

        val reached = summary.isComplete
        if (reached) {
            val successColor = ContextCompat.getColor(this, R.color.wt_success)
            binding.goalMetIcon.visibility = View.VISIBLE
            binding.countdownCaptionText.setText(R.string.goal_reached)
            binding.countdownCaptionText.setTextColor(successColor)
            binding.heroCountdownText.text = if (summary.overtimeMillis >= 1_000L) {
                getString(R.string.countdown_overtime_format, DurationFormat.formatTimer(summary.overtimeMillis))
            } else {
                DurationFormat.formatTimer(0L)
            }
            binding.heroCountdownText.setTextColor(successColor)
            binding.countdownRing.setIndicatorColor(successColor)
            binding.countdownRing.setProgressCompat(RING_STEPS, false)
        } else {
            val primaryColor = ContextCompat.getColor(this, R.color.wt_text_primary)
            val secondaryColor = ContextCompat.getColor(this, R.color.wt_text_secondary)
            val accentColor = ContextCompat.getColor(this, R.color.wt_accent)
            binding.goalMetIcon.visibility = View.GONE
            binding.countdownCaptionText.setText(R.string.countdown_remaining_label)
            binding.countdownCaptionText.setTextColor(secondaryColor)
            binding.heroCountdownText.text = DurationFormat.formatCountdown(summary.remainingMillis)
            binding.heroCountdownText.setTextColor(primaryColor)
            binding.countdownRing.setIndicatorColor(accentColor)

            val remainingSteps = (summary.remainingFraction * RING_STEPS).toInt()
                .coerceIn(0, RING_STEPS)
            binding.countdownRing.setProgressCompat(remainingSteps, false)
        }
    }

    private fun bindMonthlySummary(monthSummary: WorkMonthSummary) {
        binding.monthNameText.text = monthSummary.yearMonth.format(MONTH_FORMAT)
        binding.monthDaysText.text = if (monthSummary.daysWorked == 1) {
            getString(R.string.month_days_one)
        } else {
            getString(R.string.month_days_many, monthSummary.daysWorked)
        }
        binding.monthTotalText.text = DurationFormat.formatTimer(monthSummary.totalMillis)
        binding.monthGoalText.text =
            getString(R.string.month_of_goal, DurationFormat.formatCompactGoal(monthSummary.goalMillis))

        val progress = (monthSummary.progressFraction * PROGRESS_STEPS).toInt()
            .coerceIn(0, PROGRESS_STEPS)
        val reached = monthSummary.isComplete
        val statusColor = ContextCompat.getColor(this, if (reached) R.color.wt_success else R.color.wt_accent)

        binding.monthProgressTrack.setProgressCompat(progress, false)
        binding.monthProgressTrack.setIndicatorColor(statusColor)

        val percent = if (monthSummary.goalMillis > 0L) {
            ((monthSummary.totalMillis * 100L) / monthSummary.goalMillis).toInt()
        } else {
            0
        }
        binding.monthPercentText.text = getString(R.string.month_percent, percent)
        binding.monthPercentText.setTextColor(statusColor)

        if (reached) {
            binding.monthRemainingText.visibility = View.GONE
            binding.monthGoalMetRow.visibility = View.VISIBLE
            binding.monthGoalMetText.text = if (monthSummary.overtimeMillis >= 1_000L) {
                getString(R.string.month_reached_overtime, DurationFormat.formatTimer(monthSummary.overtimeMillis))
            } else {
                getString(R.string.goal_reached)
            }
        } else {
            binding.monthGoalMetRow.visibility = View.GONE
            binding.monthRemainingText.visibility = View.VISIBLE
            binding.monthRemainingText.text =
                getString(R.string.month_remaining, DurationFormat.formatCountdown(monthSummary.remainingMillis))
        }
    }

    private fun bindPunchButton(isIn: Boolean) {
        val bgColorRes = if (isIn) R.color.wt_accent_container else R.color.wt_accent
        val fgColorRes = if (isIn) R.color.wt_accent_on_container else R.color.wt_accent_on
        val iconRes = if (isIn) R.drawable.ic_stop else R.drawable.ic_play
        val textRes = if (isIn) R.string.button_leave else R.string.button_enter

        val bgColor = ContextCompat.getColor(this, bgColorRes)
        val fgColor = ContextCompat.getColor(this, fgColorRes)

        binding.punchButton.setText(textRes)
        binding.punchButton.setIconResource(iconRes)
        binding.punchButton.backgroundTintList = ColorStateList.valueOf(bgColor)
        binding.punchButton.setTextColor(fgColor)
        binding.punchButton.iconTint = ColorStateList.valueOf(fgColor)
    }

    private fun bindSessions(summary: WorkDaySummary, openStart: Long?, now: Long) {
        val container = binding.sessionsContainer
        container.removeAllViews()

        val sessions = summary.sessions
        if (sessions.isEmpty()) {
            binding.sessionsDivider.visibility = View.GONE
            binding.sessionsPanel.visibility = View.GONE
            return
        }

        binding.sessionsDivider.visibility = View.VISIBLE
        binding.sessionsPanel.visibility = View.VISIBLE

        val inflater = LayoutInflater.from(this)
        val visibleCount = minOf(sessions.size, MAX_SESSION_ROWS)
        for (index in 0 until visibleCount) {
            val segment = sessions[index]
            val isOpen = openStart != null && segment.start == openStart
            container.addView(makeSessionRow(inflater, segment, isOpen, now))
        }

        val overflow = sessions.size - visibleCount
        if (overflow > 0) {
            container.addView(makeOverflowLabel(getString(R.string.sessions_overflow, overflow)))
        }
    }

    private fun makeSessionRow(
        inflater: LayoutInflater,
        segment: WorkSegment,
        isOpen: Boolean,
        now: Long
    ): View {
        val rowBinding = ItemSessionRowBinding.inflate(inflater, binding.sessionsContainer, false)
        val endMillis = segment.end ?: now
        val spanMillis = (endMillis - segment.start).coerceAtLeast(0L)

        rowBinding.sessionRangeText.text = formatSessionRange(segment, isOpen)
        rowBinding.sessionDurationText.text = DurationFormat.formatTimer(spanMillis)
        rowBinding.sessionDurationText.setTextColor(
            ContextCompat.getColor(this, if (isOpen) R.color.wt_success else R.color.wt_text_primary)
        )
        return rowBinding.root
    }

    private fun makeOverflowLabel(text: String): TextView {
        val topPad = dpToPx(4)
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.wt_text_secondary))
            setPadding(0, topPad, 0, 0)
        }
    }

    private fun bindActionRows(punches: List<Long>, isIn: Boolean) {
        val hasPunches = punches.isNotEmpty()
        val rowAlpha = if (hasPunches) 1f else DISABLED_ROW_ALPHA

        binding.undoRow.isEnabled = hasPunches
        binding.undoRow.alpha = rowAlpha
        binding.undoSubtitle.text = if (!hasPunches) {
            getString(R.string.action_undo_subtitle_empty)
        } else {
            val lastClock = DurationFormat.formatClock(punches.last(), zone)
            getString(
                if (isIn) R.string.action_undo_subtitle_in else R.string.action_undo_subtitle_out,
                lastClock
            )
        }

        binding.clearRow.isEnabled = hasPunches
        binding.clearRow.alpha = rowAlpha
        binding.clearSubtitle.text = getString(
            if (hasPunches) R.string.action_clear_subtitle else R.string.action_clear_subtitle_empty
        )
    }

    private fun renderHistory(segments: List<WorkSegment>, today: LocalDate, openStart: Long?) {
        val container = binding.historyContainer
        container.removeAllViews()

        val history = WorkTimeCalculator.summariesForRecentDays(
            segments = segments,
            today = today,
            zone = zone,
            days = WorkTimeCalculator.MAX_HISTORY_DAYS
        )

        binding.historyEmptyText.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE

        val inflater = LayoutInflater.from(this)
        history.forEachIndexed { index, summary ->
            if (index > 0) {
                container.addView(makeDivider())
            }
            container.addView(makeHistoryRow(inflater, summary, openStart))
        }
    }

    private fun makeHistoryRow(
        inflater: LayoutInflater,
        summary: WorkDaySummary,
        openStart: Long?
    ): View {
        val rowBinding = ItemHistoryDayBinding.inflate(inflater, binding.historyContainer, false)
        rowBinding.historyDateText.text = summary.date.format(DATE_FORMAT)
        rowBinding.historyDurationText.text = DurationFormat.formatDuration(summary.totalMillis)
        rowBinding.historyCheckIcon.visibility = if (summary.isComplete) View.VISIBLE else View.GONE
        rowBinding.historySessionsText.text = summary.sessions.joinToString(" · ") { segment ->
            val isOpen = openStart != null && segment.start == openStart
            formatSessionRange(segment, isOpen)
        }
        bindHistoryDelta(rowBinding.historyDeltaText, summary)
        return rowBinding.root
    }

    private fun bindHistoryDelta(view: TextView, summary: WorkDaySummary) {
        val deltaMillis = summary.totalMillis - summary.goalMillis
        val deltaMinutes = deltaMillis / 60_000L
        when {
            deltaMinutes > 0L -> {
                view.text = DurationFormat.formatSignedDuration(deltaMillis)
                view.setTextColor(ContextCompat.getColor(this, R.color.wt_success))
            }

            deltaMinutes < 0L -> {
                view.text = DurationFormat.formatSignedDuration(deltaMillis)
                view.setTextColor(ContextCompat.getColor(this, R.color.wt_text_secondary))
            }

            summary.isComplete -> {
                view.setText(R.string.history_on_target)
                view.setTextColor(ContextCompat.getColor(this, R.color.wt_success))
            }

            else -> {
                view.text = DurationFormat.formatSignedDuration(deltaMillis)
                view.setTextColor(ContextCompat.getColor(this, R.color.wt_text_secondary))
            }
        }
    }

    private fun formatSessionRange(segment: WorkSegment, isOpen: Boolean): String {
        val start = DurationFormat.formatClock(segment.start, zone)
        val end = if (isOpen || segment.end == null) {
            getString(R.string.session_open_end)
        } else {
            DurationFormat.formatClock(segment.end, zone)
        }
        return getString(R.string.session_range, start, end)
    }

    private fun makeDivider(): View {
        val inset = resources.getDimensionPixelSize(R.dimen.row_padding_horizontal)
        val height = resources.getDimensionPixelSize(R.dimen.divider_height)
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height).also {
                it.marginStart = inset
                it.marginEnd = inset
            }
            setBackgroundColor(ContextCompat.getColor(context, R.color.wt_divider))
        }
    }

    // ---------------------------------------------------------------- mutators

    private fun onTogglePunch() {
        val now = System.currentTimeMillis()

        when (val result = repository.toggle(now)) {
            is PunchResult.Success -> {
                clearError()
                val message = if (result.state == PunchState.IN) {
                    getString(R.string.snack_entered, DurationFormat.formatClock(result.timestamp, zone))
                } else {
                    getString(R.string.snack_left, DurationFormat.formatClock(result.timestamp, zone))
                }
                showSnackbar(message, offerUndo = true)
                WorkToggleWidget.refreshAll(this)
                startTickerIfActive()
            }

            is PunchResult.Failure -> showError(getString(messageFor(result.error)))
        }

        render()
    }

    private fun messageFor(error: PunchError): Int {
        return when (error) {
            PunchError.LIST_FULL -> R.string.error_list_full
            PunchError.SAVE_FAILED -> R.string.error_save_failed
        }
    }

    private fun onUndoPunch() {
        when (repository.undoLastPunch()) {
            UndoResult.Undone -> {
                clearError()
                showSnackbar(getString(R.string.snack_undone))
                WorkToggleWidget.refreshAll(this)
            }

            UndoResult.NothingToUndo -> showSnackbar(getString(R.string.error_nothing_to_undo))

            UndoResult.Failure -> showError(getString(R.string.error_save_failed))
        }

        startTickerIfActive()
        render()
    }

    private fun confirmClearHistory() {
        if (repository.punches().isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_clear_title)
            .setMessage(R.string.dialog_clear_message)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_clear_confirm) { _, _ ->
                performClearHistory()
            }
            .show()
    }

    private fun performClearHistory() {
        if (repository.clearAll()) {
            clearError()
            showSnackbar(getString(R.string.snack_cleared))
            WorkToggleWidget.refreshAll(this)
        } else {
            showError(getString(R.string.error_save_failed))
        }

        startTickerIfActive()
        render()
    }

    // ---------------------------------------------------------------- feedback

    private fun showError(message: String) {
        binding.errorBanner.text = message
        binding.errorBanner.visibility = View.VISIBLE
    }

    private fun clearError() {
        binding.errorBanner.visibility = View.GONE
    }

    private fun showSnackbar(message: String, offerUndo: Boolean = false) {
        val snackbar = Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT)
        if (offerUndo) {
            snackbar.setAction(R.string.snack_undo_action) { onUndoPunch() }
        }
        snackbar.show()
    }

    // ---------------------------------------------------------------- ticking

    private fun startTickerIfActive() {
        stopTicker()
        if (repository.state() == PunchState.IN) {
            mainHandler.postDelayed(ticker, TICK_MILLIS)
        }
    }

    private fun stopTicker() {
        mainHandler.removeCallbacks(ticker)
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private companion object {
        const val TICK_MILLIS = 1_000L
        const val RING_STEPS = 27_000
        const val PROGRESS_STEPS = 1000
        const val MAX_SESSION_ROWS = 8
        const val DISABLED_ROW_ALPHA = 0.5f

        val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
        val MONTH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
    }
}
