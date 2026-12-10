package me.Integer.WorkTimer

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.PunchError
import me.Integer.WorkTimer.data.UndoResult
import me.Integer.WorkTimer.data.WorkDaySummary
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.databinding.ActivityMainBinding
import me.Integer.WorkTimer.util.DurationFormat
import java.time.LocalDate
import java.time.ZoneId

/**
 * Single screen of the Work Timer app.
 *
 * Responsibilities are split across small functions: [render] decides what to show, [renderHistory]
 * fills the list, and the `on*` handlers are the only mutators. The live clock is a self-rescheduling
 * [Runnable] that is strictly started in [onResume] and cancelled in [onPause], so nothing ticks in
 * the background.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: WorkPunchRepository

    private val zone: ZoneId
        get() = ZoneId.systemDefault()

    /** Day the current UI was rendered for; used to re-render on midnight rollover. */
    private var renderedDay: LocalDate? = null

    /**
     * Re-renders the summary every second while the screen is visible.
     *
     * Only meaningful while clocked in, so the reschedule is skipped once the user is out; the
     * next punch restarts it.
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
        binding.root.removeCallbacks(ticker)
    }

    // ---------------------------------------------------------------- rendering

    /**
     * Renders today's summary. Also re-renders if the device date has rolled over since the last
     * draw, so a left-open app never shows yesterday's numbers after midnight.
     */
    private fun render() {
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)

        if (renderedDay != null && renderedDay != today) {
            binding.historyContainer.removeAllViews()
        }
        renderedDay = today

        val summary = repository.summaryFor(today, zone, now)
        bindStatus(summary, now)
        bindTotals(summary)
        bindButtonState()
        renderHistory()
    }

    private fun bindStatus(summary: WorkDaySummary, now: Long) {
        val isIn = repository.state() == PunchState.IN
        val lastSegment = summary.sessions.lastOrNull()

        binding.statusText.text = when {
            isIn && lastSegment != null -> getString(
                R.string.status_in_since,
                DurationFormat.formatClock(lastSegment.start, zone)
            )

            !isIn && lastSegment != null -> getString(
                R.string.status_out_at,
                DurationFormat.formatClock(lastSegment.end ?: now, zone)
            )

            else -> getString(R.string.status_no_punches_today)
        }
    }

    private fun bindTotals(summary: WorkDaySummary) {
        binding.totalText.text = DurationFormat.formatDuration(summary.totalMillis)
        binding.goalText.text = getString(R.string.goal_target, DurationFormat.formatDuration(summary.goalMillis))

        val reached = summary.isComplete
        binding.goalStateText.text = if (reached) {
            getString(R.string.goal_reached)
        } else {
            getString(R.string.goal_remaining, DurationFormat.formatDuration(summary.remainingMillis))
        }
        binding.goalStateText.setTextColor(
            ContextCompat.getColor(
                this,
                if (reached) R.color.work_goal_met else R.color.work_remaining
            )
        )

        val progressPercent = (summary.progressFraction * 100f).toInt().coerceIn(0, 100)
        binding.progressIndicator.progress = progressPercent
        binding.progressIndicator.progressTintList = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.work_goal_met)
        )
    }

    private fun bindButtonState() {
        val isIn = repository.state() == PunchState.IN

        binding.punchButton.text =
            if (isIn) getString(R.string.button_leave) else getString(R.string.button_enter)
        binding.punchButton.setBackgroundColor(
            ContextCompat.getColor(this, if (isIn) R.color.work_out_indigo else R.color.work_in_green)
        )
    }

    /**
     * Fills the history list programmatically, one row per day with recorded work.
     *
     * A plain [LinearLayout] inside a [android.widget.ScrollView] is used rather than a
     * `RecyclerView` to avoid adding the recyclerview dependency for at most 30 rows.
     */
    private fun renderHistory() {
        val container = binding.historyContainer
        container.removeAllViews()

        val history = repository.history(LocalDate.now(zone), zone, System.currentTimeMillis())

        if (history.isEmpty()) {
            container.addView(makeHistoryRow(getString(R.string.history_empty), ""))
            return
        }

        for (summary in history) {
            val label = summary.date.format(HISTORY_DATE_FORMAT)
            val value = DurationFormat.formatDuration(summary.totalMillis) +
                if (summary.isComplete) " \u2713" else ""
            container.addView(makeHistoryRow(label, value))
        }
    }

    /**
     * Builds a single label/value history row.
     */
    private fun makeHistoryRow(label: String, value: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, HISTORY_ROW_PADDING, 0, HISTORY_ROW_PADDING)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val labelView = TextView(this).apply {
            text = label
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val valueView = TextView(this).apply {
            text = value
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        row.addView(labelView)
        row.addView(valueView)
        return row
    }

    // ---------------------------------------------------------------- mutators

    private fun onTogglePunch() {
        val now = System.currentTimeMillis()

        when (val result = repository.toggle(now)) {
            is PunchResult.Success -> {
                val message = if (result.state == PunchState.IN) {
                    getString(R.string.snack_entered, DurationFormat.formatClock(result.timestamp, zone))
                } else {
                    getString(R.string.snack_left, DurationFormat.formatClock(result.timestamp, zone))
                }
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
                startTickerIfActive()
            }

            is PunchResult.Failure -> showPunchError(result.error)
        }

        render()
    }

    private fun showPunchError(error: PunchError) {
        val message = when (error) {
            PunchError.LIST_FULL -> getString(R.string.error_list_full)
            PunchError.SAVE_FAILED -> getString(R.string.error_save_failed)
        }
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun onUndoPunch() {
        when (repository.undoLastPunch()) {
            UndoResult.Undone ->
                android.widget.Toast.makeText(this, R.string.snack_undone, android.widget.Toast.LENGTH_SHORT).show()

            UndoResult.NothingToUndo ->
                android.widget.Toast.makeText(this, R.string.error_nothing_to_undo, android.widget.Toast.LENGTH_SHORT).show()

            UndoResult.Failure ->
                android.widget.Toast.makeText(this, R.string.error_save_failed, android.widget.Toast.LENGTH_LONG).show()
        }

        startTickerIfActive()
        render()
    }

    private fun onClearHistory() {
        val cleared = repository.clearAll()

        val message = if (cleared) R.string.snack_cleared else R.string.error_save_failed
        android.widget.Toast.makeText(this, message, if (cleared) android.widget.Toast.LENGTH_SHORT else android.widget.Toast.LENGTH_LONG).show()

        startTickerIfActive()
        render()
    }

    // ---------------------------------------------------------------- ticking

    /**
     * Starts the per-second re-render, but only while clocked in.
     *
     * Removing the callback first guarantees at most one pending ticker at any time, so rapid taps
     * cannot stack duplicate loops.
     */
    private fun startTickerIfActive() {
        binding.root.removeCallbacks(ticker)
        if (repository.state() == PunchState.IN) {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(ticker, TICK_MILLIS)
        }
    }

    private companion object {
        const val TICK_MILLIS = 1_000L
        const val HISTORY_ROW_PADDING = 12

        val HISTORY_DATE_FORMAT = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")
    }
}
