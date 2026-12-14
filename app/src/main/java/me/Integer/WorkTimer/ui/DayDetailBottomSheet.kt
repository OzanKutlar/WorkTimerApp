package me.Integer.WorkTimer.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.DayCheckResolver
import me.Integer.WorkTimer.data.DayCheckType
import me.Integer.WorkTimer.data.ManualSessionError
import me.Integer.WorkTimer.data.ManualSessionResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.ScheduledDayType
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.data.WorkSchedule
import me.Integer.WorkTimer.data.WorkSegment
import me.Integer.WorkTimer.data.WorkTimeCalculator
import me.Integer.WorkTimer.databinding.BottomSheetDayDetailBinding
import me.Integer.WorkTimer.databinding.ItemDetailSessionRowBinding
import me.Integer.WorkTimer.util.DurationFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bottom sheet opened when tapping any calendar square or history row.
 *
 * Allows adding/removing Office or Remote checks, toggling whether the day is scheduled as an
 * office day, adding manual past entry/exit sessions, and editing or deleting individual sessions.
 */
object DayDetailBottomSheet {

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())

    fun show(
        activity: AppCompatActivity,
        repository: WorkPunchRepository,
        date: LocalDate,
        zone: ZoneId,
        onChanged: (String?) -> Unit
    ) {
        val dialog = BottomSheetDialog(activity)
        val binding = BottomSheetDayDetailBinding.inflate(LayoutInflater.from(activity))
        dialog.setContentView(binding.root)
        MotionEffects.attachSpringPress(binding.sheetOfficeButton)
        MotionEffects.attachSpringPress(binding.sheetRemoteButton)
        MotionEffects.attachSpringPress(binding.sheetAddSessionButton)
        MotionEffects.attachSpringPress(binding.sheetQuickFullDayButton)
        MotionEffects.enableSmoothLayoutTransitions(binding.sheetSessionsContainer)

        fun bind() {
            val now = System.currentTimeMillis()
            val today = LocalDate.now(zone)
            val punches = repository.punches()
            val isIn = WorkTimeCalculator.currentState(punches) == PunchState.IN
            val openStart = if (isIn) punches.lastOrNull() else null
            val segments = WorkTimeCalculator.segmentsFrom(punches, now)
            val checks = repository.dayChecks()
            val overrides = repository.scheduleOverrides()
            val record = DayCheckResolver.resolveDay(date, segments, checks, overrides, zone)
            val weekNumber = WorkSchedule.weekIndexInMonth(date)

            binding.sheetDateText.text = date.format(DATE_FORMAT)
            binding.sheetScheduleBadge.text = when (record.scheduledType) {
                ScheduledDayType.OFFICE -> activity.getString(R.string.badge_week_office, weekNumber)
                ScheduledDayType.REMOTE -> activity.getString(R.string.badge_week_remote, weekNumber)
                ScheduledDayType.WEEKEND -> activity.getString(R.string.badge_weekend)
            }

            binding.sheetSummaryText.text = when {
                record.workSummary.totalMillis > 0L -> activity.getString(
                    R.string.sheet_summary_timed,
                    DurationFormat.formatDuration(record.workSummary.totalMillis)
                )
                record.manualCheck == DayCheckType.OFFICE -> activity.getString(R.string.sheet_summary_office_check)
                record.manualCheck == DayCheckType.REMOTE -> activity.getString(R.string.sheet_summary_remote_check)
                else -> activity.getString(R.string.sheet_summary_none)
            }

            // Check button highlight states
            styleCheckButtons(activity, binding, record.manualCheck)

            binding.sheetOfficeButton.setOnClickListener {
                val saved = repository.setDayCheck(date, DayCheckType.OFFICE)
                MotionEffects.popFeedback(binding.sheetOfficeButton)
                onChanged(if (saved) activity.getString(R.string.snack_marked_office) else activity.getString(R.string.error_save_failed))
                bind()
            }

            binding.sheetRemoteButton.setOnClickListener {
                val saved = repository.setDayCheck(date, DayCheckType.REMOTE)
                MotionEffects.popFeedback(binding.sheetRemoteButton)
                onChanged(if (saved) activity.getString(R.string.snack_marked_remote) else activity.getString(R.string.error_save_failed))
                bind()
            }

            binding.sheetRemoveCheckButton.visibility = if (record.manualCheck != null) View.VISIBLE else View.GONE
            binding.sheetRemoveCheckButton.setOnClickListener {
                val saved = repository.removeDayCheck(date)
                onChanged(if (saved) activity.getString(R.string.snack_check_removed) else activity.getString(R.string.error_save_failed))
                bind()
            }

            // Schedule override toggle
            val isScheduledOffice = record.scheduledType == ScheduledDayType.OFFICE
            binding.sheetScheduleStatusText.setText(
                if (isScheduledOffice) R.string.sheet_schedule_is_office else R.string.sheet_schedule_not_office
            )
            binding.sheetToggleScheduleButton.setText(
                if (isScheduledOffice) R.string.sheet_schedule_remove_btn else R.string.sheet_schedule_add_btn
            )
            binding.sheetToggleScheduleButton.setOnClickListener {
                val saved = repository.toggleScheduledOfficeDay(date)
                val msg = when {
                    !saved -> activity.getString(R.string.error_save_failed)
                    isScheduledOffice -> activity.getString(R.string.snack_removed_from_schedule)
                    else -> activity.getString(R.string.snack_added_to_schedule)
                }
                onChanged(msg)
                bind()
            }

            // Sessions list
            val sessions = record.workSummary.sessions
            binding.sheetSessionsContainer.removeAllViews()
            binding.sheetSessionsEmptyText.visibility = if (sessions.isEmpty()) View.VISIBLE else View.GONE
            val inflater = LayoutInflater.from(activity)
            for (segment in sessions) {
                val isOpen = openStart != null && segment.start == openStart
                binding.sheetSessionsContainer.addView(
                    makeDetailSessionRow(activity, inflater, binding, segment, isOpen, now, zone,
                        onEdit = {
                            ManualSessionDialog.showEdit(activity, repository, zone, segment) { msg ->
                                onChanged(msg)
                                bind()
                            }
                        },
                        onDelete = {
                            confirmDeleteSession(activity, segment, isOpen, zone) {
                                val removed = repository.removeSession(segment.start, if (isOpen) null else segment.end)
                                onChanged(if (removed) activity.getString(R.string.snack_session_removed) else activity.getString(R.string.error_save_failed))
                                bind()
                            }
                        }
                    )
                )
            }

            // Manual entry & exit actions (only for today or past dates)
            val canAddTimes = !date.isAfter(today)
            binding.sheetAddSessionButton.isEnabled = canAddTimes
            binding.sheetAddSessionButton.alpha = if (canAddTimes) 1f else 0.45f
            binding.sheetAddSessionButton.setOnClickListener {
                ManualSessionDialog.showAdd(activity, repository, zone, date) { msg ->
                    onChanged(msg)
                    bind()
                }
            }

            val standardStart = ZonedDateTime.of(date, LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
            val standardEnd = ZonedDateTime.of(date, LocalTime.of(16, 30), zone).toInstant().toEpochMilli()
            val canQuickFullDay = canAddTimes && standardEnd <= now
            binding.sheetQuickFullDayButton.visibility = if (canQuickFullDay) View.VISIBLE else View.GONE
            binding.sheetQuickFullDayButton.setOnClickListener {
                when (val result = repository.addManualSession(standardStart, standardEnd, System.currentTimeMillis(), zone)) {
                    ManualSessionResult.Success -> {
                        onChanged(activity.getString(R.string.snack_quick_day_added))
                        bind()
                    }

                    is ManualSessionResult.Failure -> {
                        val errRes = when (result.error) {
                            ManualSessionError.OVERLAPS_EXISTING -> R.string.manual_error_overlap
                            ManualSessionError.IN_FUTURE -> R.string.manual_error_future
                            ManualSessionError.LIST_FULL -> R.string.error_list_full
                            else -> R.string.error_save_failed
                        }
                        onChanged(activity.getString(errRes))
                    }
                }
            }
        }

        bind()
        dialog.show()
    }

    private fun styleCheckButtons(
        activity: AppCompatActivity,
        binding: BottomSheetDayDetailBinding,
        manualCheck: DayCheckType?
    ) {
        val officeActive = manualCheck == DayCheckType.OFFICE
        val remoteActive = manualCheck == DayCheckType.REMOTE

        val successColor = ContextCompat.getColor(activity, R.color.wt_success)
        val accentColor = ContextCompat.getColor(activity, R.color.wt_accent)
        val pillBg = ContextCompat.getColor(activity, R.color.wt_pill_bg)
        val textPrimary = ContextCompat.getColor(activity, R.color.wt_text_primary)
        val onSolid = ContextCompat.getColor(activity, R.color.wt_accent_on)

        binding.sheetOfficeButton.backgroundTintList = ColorStateList.valueOf(if (officeActive) successColor else pillBg)
        binding.sheetOfficeButton.setTextColor(if (officeActive) onSolid else textPrimary)

        binding.sheetRemoteButton.backgroundTintList = ColorStateList.valueOf(if (remoteActive) accentColor else pillBg)
        binding.sheetRemoteButton.setTextColor(if (remoteActive) onSolid else textPrimary)
    }

    private fun makeDetailSessionRow(
        activity: AppCompatActivity,
        inflater: LayoutInflater,
        parentBinding: BottomSheetDayDetailBinding,
        segment: WorkSegment,
        isOpen: Boolean,
        now: Long,
        zone: ZoneId,
        onEdit: () -> Unit,
        onDelete: () -> Unit
    ): View {
        val row = ItemDetailSessionRowBinding.inflate(inflater, parentBinding.sheetSessionsContainer, false)
        val startText = DurationFormat.formatClock(segment.start, zone)
        val endText = if (isOpen || segment.end == null) {
            activity.getString(R.string.session_open_end)
        } else {
            DurationFormat.formatClock(segment.end, zone)
        }
        val spanMillis = ((segment.end ?: now) - segment.start).coerceAtLeast(0L)

        row.detailSessionRangeText.text = activity.getString(R.string.session_range, startText, endText)
        row.detailSessionDurationText.text = DurationFormat.formatTimer(spanMillis)
        row.detailSessionDurationText.setTextColor(
            ContextCompat.getColor(activity, if (isOpen) R.color.wt_success else R.color.wt_text_primary)
        )
        row.detailSessionEditButton.visibility = if (isOpen) View.GONE else View.VISIBLE
        row.detailSessionEditButton.setOnClickListener { onEdit() }
        row.detailSessionDeleteButton.setOnClickListener { onDelete() }
        return row.root
    }

    private fun confirmDeleteSession(
        activity: AppCompatActivity,
        segment: WorkSegment,
        isOpen: Boolean,
        zone: ZoneId,
        onConfirm: () -> Unit
    ) {
        val startText = DurationFormat.formatClock(segment.start, zone)
        val endText = if (isOpen || segment.end == null) {
            activity.getString(R.string.session_open_end)
        } else {
            DurationFormat.formatClock(segment.end, zone)
        }
        val range = activity.getString(R.string.session_range, startText, endText)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.dialog_delete_session_title)
            .setMessage(activity.getString(R.string.dialog_delete_session_message, range))
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_delete_confirm) { _, _ -> onConfirm() }
            .show()
    }
}
