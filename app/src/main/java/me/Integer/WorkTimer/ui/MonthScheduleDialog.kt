package me.Integer.WorkTimer.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.DAILY_GOAL_MILLIS
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.data.WorkSchedule
import me.Integer.WorkTimer.databinding.DialogMonthScheduleBinding
import me.Integer.WorkTimer.util.DurationFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Interactive calendar dialog allowing the user to manually add or remove scheduled in-office
 * days for a specific month (e.g. when manager-side schedules shift).
 */
object MonthScheduleDialog {

    private val MONTH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    fun show(
        activity: AppCompatActivity,
        repository: WorkPunchRepository,
        yearMonth: YearMonth,
        onSaved: (String) -> Unit
    ) {
        val binding = DialogMonthScheduleBinding.inflate(LayoutInflater.from(activity))
        val selected = LinkedHashSet(
            WorkSchedule.effectiveOfficeDaysForMonth(yearMonth, repository.scheduleOverrides())
        )
        val density = activity.resources.displayMetrics.density
        val cellViews = LinkedHashMap<LocalDate, TextView>(31)

        binding.scheduleMonthHeaderText.text = yearMonth.format(MONTH_FORMAT)

        fun updateSummary() {
            val count = selected.size
            val goalMillis = count.toLong() * DAILY_GOAL_MILLIS
            binding.scheduleSummaryText.text = activity.getString(
                R.string.schedule_dialog_summary,
                count,
                DurationFormat.formatCompactGoal(goalMillis)
            )
        }

        fun styleCell(view: TextView, date: LocalDate) {
            val isSelected = date in selected
            val isWeekend = WorkSchedule.isWeekend(date)
            val bgColor = when {
                isSelected -> ContextCompat.getColor(activity, R.color.wt_success)
                isWeekend -> ContextCompat.getColor(activity, android.R.color.transparent)
                else -> ContextCompat.getColor(activity, R.color.wt_pill_bg)
            }
            val textColor = when {
                isSelected -> ContextCompat.getColor(activity, R.color.wt_accent_on)
                isWeekend -> ContextCompat.getColor(activity, R.color.wt_text_secondary)
                else -> ContextCompat.getColor(activity, R.color.wt_text_primary)
            }
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
                setColor(bgColor)
            }
            view.setTextColor(textColor)
            view.setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
        }

        fun buildCalendarRows() {
            val container = binding.scheduleCalendarGrid
            container.removeAllViews()
            cellViews.clear()

            // Weekday header row (Mon..Sun)
            val headerRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val headers = arrayOf("M", "T", "W", "T", "F", "S", "S")
            for (dayLabel in headers) {
                headerRow.addView(TextView(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, (28f * density).toInt(), 1f)
                    gravity = Gravity.CENTER
                    text = dayLabel
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(activity, R.color.wt_text_secondary))
                })
            }
            container.addView(headerRow)

            val firstDay = yearMonth.atDay(1)
            val leadingBlanks = firstDay.dayOfWeek.value - 1
            val daysInMonth = yearMonth.lengthOfMonth()
            val totalSlots = leadingBlanks + daysInMonth
            val weekCount = ((totalSlots + 6) / 7).coerceIn(1, 6)
            val marginPx = (3f * density).toInt()
            val cellHeightPx = (40f * density).toInt()

            var week = 0
            while (week < weekCount) {
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                var col = 0
                while (col < 7) {
                    val slotIndex = week * 7 + col
                    val dayOfMonth = slotIndex - leadingBlanks + 1
                    val cell = TextView(activity).apply {
                        layoutParams = LinearLayout.LayoutParams(0, cellHeightPx, 1f).apply {
                            setMargins(marginPx, marginPx, marginPx, marginPx)
                        }
                        gravity = Gravity.CENTER
                        textSize = 14f
                    }
                    if (dayOfMonth in 1..daysInMonth) {
                        val date = yearMonth.atDay(dayOfMonth)
                        cell.text = dayOfMonth.toString()
                        styleCell(cell, date)
                        cell.setOnClickListener {
                            if (!selected.remove(date)) {
                                selected.add(date)
                            }
                            styleCell(cell, date)
                            MotionEffects.popFeedback(cell, peakScale = 1.12f)
                            updateSummary()
                        }
                        cellViews[date] = cell
                    }
                    row.addView(cell)
                    col++
                }
                container.addView(row)
                week++
            }
        }

        buildCalendarRows()
        updateSummary()

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.schedule_dialog_title)
            .setView(binding.root)
            .setNeutralButton(R.string.schedule_dialog_reset, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save) { _, _ ->
                if (repository.setMonthOfficeDays(yearMonth, selected)) {
                    onSaved(activity.getString(R.string.snack_schedule_saved, selected.size))
                } else {
                    onSaved(activity.getString(R.string.error_save_failed))
                }
            }
            .create()

        dialog.setOnShowListener { _ ->
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                selected.clear()
                selected.addAll(WorkSchedule.defaultOfficeDaysForMonth(yearMonth))
                for ((date, view) in cellViews) {
                    styleCell(view, date)
                    if (date in selected) {
                        MotionEffects.popFeedback(view, peakScale = 1.10f)
                    }
                }
                updateSummary()
            }
        }

        dialog.show()
    }
}
