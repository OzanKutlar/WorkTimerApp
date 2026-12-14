package me.Integer.WorkTimer.ui

import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.ManualSessionError
import me.Integer.WorkTimer.data.ManualSessionResult
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.data.WorkSegment
import me.Integer.WorkTimer.databinding.DialogManualSessionBinding
import me.Integer.WorkTimer.util.DurationFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Modal dialog for manually adding a past/today entry & exit session or editing an existing
 * closed session with exact clock times.
 */
object ManualSessionDialog {

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())
    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

    fun showAdd(
        activity: AppCompatActivity,
        repository: WorkPunchRepository,
        zone: ZoneId,
        initialDate: LocalDate,
        onSaved: (String) -> Unit
    ) {
        val today = LocalDate.now(zone)
        val safeDate = if (initialDate.isAfter(today)) today else initialDate
        val (defaultStart, defaultEnd) = defaultTimesFor(safeDate, today, zone)
        showInternal(
            activity = activity,
            repository = repository,
            zone = zone,
            initialDate = safeDate,
            initialStart = defaultStart,
            initialEnd = defaultEnd,
            editingSegment = null,
            onSaved = onSaved
        )
    }

    fun showEdit(
        activity: AppCompatActivity,
        repository: WorkPunchRepository,
        zone: ZoneId,
        segment: WorkSegment,
        onSaved: (String) -> Unit
    ) {
        val endMillis = segment.end ?: return
        val startZdt = Instant.ofEpochMilli(segment.start).atZone(zone)
        val endZdt = Instant.ofEpochMilli(endMillis).atZone(zone)
        showInternal(
            activity = activity,
            repository = repository,
            zone = zone,
            initialDate = startZdt.toLocalDate(),
            initialStart = startZdt.toLocalTime().withSecond(0).withNano(0),
            initialEnd = endZdt.toLocalTime().withSecond(0).withNano(0),
            editingSegment = segment,
            onSaved = onSaved
        )
    }

    private fun showInternal(
        activity: AppCompatActivity,
        repository: WorkPunchRepository,
        zone: ZoneId,
        initialDate: LocalDate,
        initialStart: LocalTime,
        initialEnd: LocalTime,
        editingSegment: WorkSegment?,
        onSaved: (String) -> Unit
    ) {
        val binding = DialogManualSessionBinding.inflate(LayoutInflater.from(activity))
        var selectedDate = initialDate
        var startTime = initialStart
        var endTime = initialEnd

        fun renderFields() {
            binding.manualDateValue.text = selectedDate.format(DATE_FORMAT)
            binding.manualStartValue.text = startTime.format(TIME_FORMAT)
            binding.manualEndValue.text = endTime.format(TIME_FORMAT)

            val startMillis = toEpochMillis(selectedDate, startTime, zone)
            val endMillis = toEpochMillis(selectedDate, endTime, zone)
            if (endMillis > startMillis) {
                binding.manualDurationPreview.text = activity.getString(
                    R.string.manual_duration_preview,
                    DurationFormat.formatDuration(endMillis - startMillis)
                )
            } else {
                binding.manualDurationPreview.setText(R.string.manual_error_invalid_range)
            }
        }

        fun clearError() {
            binding.manualErrorText.visibility = View.GONE
        }

        binding.manualDateRow.setOnClickListener {
            clearError()
            val constraints = CalendarConstraints.Builder()
                .setValidator(DateValidatorPointBackward.now())
                .build()
            val selectionUtc = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(R.string.manual_pick_date)
                .setSelection(selectionUtc)
                .setCalendarConstraints(constraints)
                .build()
            picker.addOnPositiveButtonClickListener { millis ->
                selectedDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                renderFields()
            }
            picker.show(activity.supportFragmentManager, TAG_DATE_PICKER)
        }

        binding.manualStartRow.setOnClickListener {
            clearError()
            pickTime(activity, R.string.manual_pick_entry, startTime) { picked ->
                startTime = picked
                renderFields()
            }
        }

        binding.manualEndRow.setOnClickListener {
            clearError()
            pickTime(activity, R.string.manual_pick_exit, endTime) { picked ->
                endTime = picked
                renderFields()
            }
        }

        binding.manualPreset75Button.setOnClickListener {
            clearError()
            endTime = clampEndTime(startTime, 7, 30)
            renderFields()
        }

        binding.manualPreset80Button.setOnClickListener {
            clearError()
            endTime = clampEndTime(startTime, 8, 0)
            renderFields()
        }

        renderFields()

        val titleRes = if (editingSegment == null) R.string.manual_dialog_title_add else R.string.manual_dialog_title_edit
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(binding.root)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save, null)
            .create()

        dialog.setOnShowListener { _ ->
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val startMillis = toEpochMillis(selectedDate, startTime, zone)
                val endMillis = toEpochMillis(selectedDate, endTime, zone)
                val now = System.currentTimeMillis()

                val result = if (editingSegment == null) {
                    repository.addManualSession(startMillis, endMillis, now, zone)
                } else {
                    repository.updateManualSession(
                        oldStart = editingSegment.start,
                        oldEnd = editingSegment.end ?: now,
                        newStart = startMillis,
                        newEnd = endMillis,
                        now = now,
                        zone = zone
                    )
                }

                when (result) {
                    ManualSessionResult.Success -> {
                        dialog.dismiss()
                        val feedback = activity.getString(
                            if (editingSegment == null) R.string.snack_session_added else R.string.snack_session_updated,
                            selectedDate.format(DATE_FORMAT)
                        )
                        onSaved(feedback)
                    }

                    is ManualSessionResult.Failure -> {
                        binding.manualErrorText.setText(errorStringRes(result.error))
                        binding.manualErrorText.visibility = View.VISIBLE
                    }
                }
            }
        }

        dialog.show()
    }

    private fun pickTime(
        activity: AppCompatActivity,
        titleRes: Int,
        initial: LocalTime,
        onPicked: (LocalTime) -> Unit
    ) {
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(initial.hour)
            .setMinute(initial.minute)
            .setTitleText(titleRes)
            .build()
        picker.addOnPositiveButtonClickListener {
            onPicked(LocalTime.of(picker.hour, picker.minute))
        }
        picker.show(activity.supportFragmentManager, TAG_TIME_PICKER)
    }

    private fun defaultTimesFor(
        date: LocalDate,
        today: LocalDate,
        zone: ZoneId
    ): Pair<LocalTime, LocalTime> {
        val standardStart = LocalTime.of(9, 0)
        val standardEnd = LocalTime.of(16, 30)
        if (date.isBefore(today)) return standardStart to standardEnd

        val nowTime = LocalTime.now(zone).withSecond(0).withNano(0)
        return when {
            !nowTime.isBefore(standardEnd) -> standardStart to standardEnd
            nowTime.isAfter(standardStart) -> standardStart to nowTime
            nowTime.isAfter(LocalTime.of(0, 15)) -> nowTime.minusMinutes(15) to nowTime
            else -> LocalTime.of(0, 0) to nowTime
        }
    }

    private fun clampEndTime(start: LocalTime, addHours: Long, addMinutes: Long): LocalTime {
        val maxEnd = LocalTime.of(23, 59)
        val totalMinutes = start.hour * 60L + start.minute + addHours * 60L + addMinutes
        return if (totalMinutes >= 23L * 60L + 59L) maxEnd else start.plusHours(addHours).plusMinutes(addMinutes)
    }

    private fun toEpochMillis(date: LocalDate, time: LocalTime, zone: ZoneId): Long {
        return ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli()
    }

    private fun errorStringRes(error: ManualSessionError): Int {
        return when (error) {
            ManualSessionError.INVALID_RANGE -> R.string.manual_error_invalid_range
            ManualSessionError.IN_FUTURE -> R.string.manual_error_future
            ManualSessionError.OVERLAPS_EXISTING -> R.string.manual_error_overlap
            ManualSessionError.NOT_FOUND -> R.string.error_save_failed
            ManualSessionError.LIST_FULL -> R.string.error_list_full
            ManualSessionError.SAVE_FAILED -> R.string.error_save_failed
        }
    }

    private const val TAG_DATE_PICKER = "wt_manual_date_picker"
    private const val TAG_TIME_PICKER = "wt_manual_time_picker"
}
