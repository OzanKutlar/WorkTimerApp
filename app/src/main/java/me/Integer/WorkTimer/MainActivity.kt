package me.Integer.WorkTimer

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import me.Integer.WorkTimer.data.PunchError
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.UndoResult
import me.Integer.WorkTimer.data.WorkDaySummary
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.data.WorkSegment
import me.Integer.WorkTimer.databinding.ActivityMainBinding
import me.Integer.WorkTimer.databinding.ItemHistoryDayBinding
import me.Integer.WorkTimer.util.DurationFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Single screen of the Work Timer app.
 *
 * This class holds logic only: render, toggle, undo, clear, and the bounded ticker. Every size,
 * colour and type ramp comes from resources, so the screen cannot drift from the shared styles.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: WorkPunchRepository

    private val zone: ZoneId
        get() = ZoneId.systemDefault()

    /** Day the current UI was rendered for; used to re-render on midnight rollover. */
    private var renderedDay: LocalDate? = null

    /**
     * Re-renders the summary every second while the screen is visible and clocked in.
     *
     * Self-rescheduling. [startTickerIfActive] always removes any pending callback before posting,
     * so rapid taps cannot stack duplicate loops, and [onPause] cancels it entirely.
     */
    private val ticker = object : Runnable {
        override fun run() {
            render()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this, TICK_MILLIS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = WorkPunchRepository(this)

        binding.punchButton.setOnClickListener { onTogglePunch() }
        binding.undoButton.setOnClickListener { onUndoPunch() }
        binding.clearButton.setOnClickListener { onClearHistory() }
    }

    override fun onResume() {
        super.onResume()
        render()
        startTickerIfActive()
    }

    override fun onPause() {
        super.onPause()
        stopTicker()
    }

    // ---------------------------------------------------------------- rendering

    /**
     * Renders today's summary. Re-renders the history list if the device date has rolled over.
     */
    private fun render() {
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)

        val dayChanged = renderedDay != null && renderedDay != today
        renderedDay = today

        val summary = repository.summaryFor(today, zone, now)

        binding.dateSubtitle.text = today.format(DATE_FORMAT)
        bindStatusPill()
        bindTotals(summary)
        bindSessions(summary, now)
        bindButtonState()

        if (dayChanged || binding.historyContainer.childCount == 0) {
            renderHistory()
        }
    }

    private fun bindStatusPill() {
        val isIn = repository.state() == PunchState.IN

        binding.statusPillText.text =
            getString(if (isIn) R.string.widget_at_work else R.string.widget_out_of_work)

        val dotColor = ContextCompat.getColor(
            this,
            if (isIn) R.color.wt_success else R.color.wt_accent
        )
        binding.statusDot.background = makeTintedDot(dotColor)
    }

    /**
     * Builds the state dot drawable tinted for [color], so the XML default is never mutated.
     */
    private fun makeTintedDot(color: Int): android.graphics.drawable.Drawable {
        val drawable = ContextCompat.getDrawable(this, R.drawable.bg_status_dot)?.mutate()
        drawable?.setTint(color)
        return drawable ?: android.graphics.drawable.ColorDrawable(color)
    }

    private fun bindTotals(summary: WorkDaySummary) {
        binding.heroTotalText.text = DurationFormat.formatDuration(summary.totalMillis)
        binding.goalText.text = getString(R.string.goal_target, DurationFormat.formatDuration(summary.goalMillis))

        val reached = summary.isComplete
        binding.goalRemainingText.text = if (reached) {
            ""
        } else {
            getString(R.string.goal_remaining, DurationFormat.formatDuration(summary.remainingMillis))
        }
        binding.goalMetRow.visibility = if (reached) View.VISIBLE else View.GONE

        // 1000 steps rather than 100: a 48sp ticking total with a coarse bar visibly stutters.
        binding.progressTrack.progress = (summary.progressFraction * PROGRESS_STEPS).toInt()
            .coerceIn(0, PROGRESS_STEPS)
    }

    /**
     * Fills the per-session breakdown.
     *
     * The segment count is bounded by the punch cap but can still be large, so display is capped at
     * [MAX_SESSION_ROWS] with an overflow line rather than building an unbounded view tree.
     */
    private fun bindSessions(summary: WorkDaySummary, now: Long) {
        val container = binding.sessionsContainer
        container.removeAllViews()

        val sessions = summary.sessions
        if (sessions.isEmpty()) {
            binding.sessionsPanel.visibility = View.GONE
            return
        }
        binding.sessionsPanel.visibility = View.VISIBLE

        val visibleCount = minOf(sessions.size, MAX_SESSION_ROWS)
        for (index in 0 until visibleCount) {
            container.addView(makeSessionLine(sessionLine(sessions[index], now)))
        }

        val overflow = sessions.size - visibleCount
        if (overflow > 0) {
            container.addView(makeSessionLine(getString(R.string.sessions_overflow, overflow)))
        }
    }

    private fun sessionLine(segment: WorkSegment, now: Long): String {
        val start = DurationFormat.formatClock(segment.start, zone)
        val end = segment.end?.let { DurationFormat.formatClock(it, zone) }
            ?: getString(R.string.session_open_end)
        val span = DurationFormat.formatDuration((segment.end ?: now) - segment.start)
        return getString(R.string.session_line, start, end, span)
    }

    private fun makeSessionLine(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.wt_text_secondary))
            setPadding(0, SESSION_LINE_PADDING, 0, SESSION_LINE_PADDING)
        }
    }

    private fun bindButtonState() {
        val isIn = repository.state() == PunchState.IN

        binding.punchButton.text =
            getString(if (isIn) R.string.button_leave else R.string.button_enter)
        binding.punchButton.setBackgroundResource(
            if (isIn) R.drawable.bg_punch_button_leave else R.drawable.bg_punch_button_enter
        )
    }

    /**
     * Fills the history card, one row per day with recorded work, separated by inset dividers.
     */
    private fun renderHistory() {
        val container = binding.historyContainer
        container.removeAllViews()

        val history = repository.history(LocalDate.now(zone), zone, System.currentTimeMillis())

        binding.historyEmptyText.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE

        history.forEachIndexed { index, summary ->
            if (index > 0) {
                container.addView(makeDivider())
            }
            container.addView(makeHistoryRow(summary))
        }
    }

    /**
     * Inflates one history row.
     */
    private fun makeHistoryRow(summary: WorkDaySummary): View {
        val rowBinding = ItemHistoryDayBinding.inflate(LayoutInflater.from(this), binding.historyContainer, false)

        rowBinding.historyDateText.text = summary.date.format(DATE_FORMAT)
        rowBinding.historyDurationText.text = DurationFormat.formatDuration(summary.totalMillis)
        rowBinding.historyCheckIcon.visibility =
            if (summary.isComplete) View.VISIBLE else View.INVISIBLE
        rowBinding.historySessionsText.text = sessionSummaryLine(summary)

        return rowBinding.root
    }

    /**
     * One-line summary of a day's sessions, e.g. `09:03 \u2013 12:00 \u00b7 2h 57m`.
     */
    private fun sessionSummaryLine(summary: WorkDaySummary): String {
        val now = System.currentTimeMillis()
        return summary.sessions.joinToString("   ") { sessionLine(it, now) }
    }

    private fun makeDivider(): View {
        return View(this).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                DIVIDER_HEIGHT_PX
            ).also { params ->
                val inset = resources.getDimensionPixelSize(R.dimen.row_padding_horizontal)
                params.marginStart = inset
                params.marginEnd = inset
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
                toast(message)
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
                toast(getString(R.string.snack_undone))
            }

            UndoResult.NothingToUndo -> toast(getString(R.string.error_nothing_to_undo))

            UndoResult.Failure -> showError(getString(R.string.error_save_failed))
        }

        startTickerIfActive()
        render()
    }

    private fun onClearHistory() {
        if (repository.clearAll()) {
            clearError()
            toast(getString(R.string.snack_cleared))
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

    private fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- ticking

    /**
     * Starts the per-second re-render, but only while clocked in.
     */
    private fun startTickerIfActive() {
        stopTicker()
        if (repository.state() == PunchState.IN) {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(ticker, TICK_MILLIS)
        }
    }

    private fun stopTicker() {
        android.os.Handler(android.os.Looper.getMainLooper()).removeCallbacks(ticker)
    }

    private companion object {
        const val TICK_MILLIS = 1_000L
        const val PROGRESS_STEPS = 1000

        /** Display cap for the per-session breakdown. */
        const val MAX_SESSION_ROWS = 8
        const val SESSION_LINE_PADDING = 2

        /** In pixels, so the divider is exactly 1 device pixel regardless of density. */
        const val DIVIDER_HEIGHT_PX = 1

        val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
    }
}
