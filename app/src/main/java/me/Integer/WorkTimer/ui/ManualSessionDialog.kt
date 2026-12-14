package me.Integer.WorkTimer.ui

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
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
 * Pure-Kotlin helper for 2-digit hour/minute field input:
 * - On fresh focus (after tapping into e.g. `00` or `09`), typing replaces existing digits
 *   immediately without requiring backspace.
 * - Once 2 digits are entered, signals [shouldAdvanceFocus] to jump to the next field.
 */
object TimeFieldInput {

    data class Outcome(
        val text: String,
        val shouldAdvanceFocus: Boolean
    )

    fun process(
        raw: String,
        insertedStart: Int,
        insertedCount: Int,
        freshFocus: Boolean,
        maxValue: Int
    ): Outcome {
        if (freshFocus) {
            if (insertedCount <= 0) {
                return Outcome(text = raw.filter { it.isDigit() }.take(2), shouldAdvanceFocus = false)
            }
            val endIdx = (insertedStart + insertedCount).coerceAtMost(raw.length)
            val startIdx = insertedStart.coerceIn(0, endIdx)
            val typed = raw.substring(startIdx, endIdx).filter { it.isDigit() }.take(2)
            if (typed.isEmpty()) {
                return Outcome(text = "", shouldAdvanceFocus = false)
            }
            val clamped = clampTwoDigits(typed, maxValue)
            return Outcome(text = clamped, shouldAdvanceFocus = clamped.length == 2)
        }

        val digitsOnly = raw.filter { it.isDigit() }
        val trimmed = if (digitsOnly.length > 2) digitsOnly.takeLast(2) else digitsOnly
        val normalized = clampTwoDigits(trimmed, maxValue)
        return Outcome(
            text = normalized,
            shouldAdvanceFocus = insertedCount > 0 && normalized.length == 2
        )
    }

    fun formatTwoDigits(value: Int, maxValue: Int): String {
        return String.format(Locale.US, "%02d", value.coerceIn(0, maxValue))
    }

    private fun clampTwoDigits(digits: String, maxValue: Int): String {
        if (digits.length < 2) return digits
        val value = digits.toIntOrNull()?.coerceIn(0, maxValue) ?: 0
        return String.format(Locale.US, "%02d", value)
    }
}

/**
 * Modal dialog for manually adding a past/today entry & exit session or editing an existing
 * closed session with direct overwrite + auto-tabbing time fields.
 */
object ManualSessionDialog {

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())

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
        var programmaticUpdate = false

        fun withProgrammaticUpdate(block: () -> Unit) {
            programmaticUpdate = true
            try {
                block()
            } finally {
                programmaticUpdate = false
            }
        }

        fun readTime(hourField: EditText, minuteField: EditText): LocalTime {
            val hour = hourField.text?.toString()?.toIntOrNull()?.coerceIn(0, 23) ?: 0
            val minute = minuteField.text?.toString()?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            return LocalTime.of(hour, minute)
        }

        fun writeTime(hourField: EditText, minuteField: EditText, time: LocalTime) {
            withProgrammaticUpdate {
                hourField.setText(TimeFieldInput.formatTwoDigits(time.hour, 23))
                minuteField.setText(TimeFieldInput.formatTwoDigits(time.minute, 59))
            }
        }

        fun clearError() {
            binding.manualErrorText.visibility = View.GONE
        }

        fun renderPreview() {
            binding.manualDateValue.text = selectedDate.format(DATE_FORMAT)
            val startTime = readTime(binding.manualStartHourInput, binding.manualStartMinuteInput)
            val endTime = readTime(binding.manualEndHourInput, binding.manualEndMinuteInput)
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

        writeTime(binding.manualStartHourInput, binding.manualStartMinuteInput, initialStart)
        writeTime(binding.manualEndHourInput, binding.manualEndMinuteInput, initialEnd)

        val onFieldEdited = {
            clearError()
            renderPreview()
        }

        bindTimeField(
            field = binding.manualStartHourInput,
            maxValue = 23,
            nextField = binding.manualStartMinuteInput,
            isProgrammatic = { programmaticUpdate },
            withProgrammatic = ::withProgrammaticUpdate,
            onChanged = onFieldEdited
        )
        bindTimeField(
            field = binding.manualStartMinuteInput,
            maxValue = 59,
            nextField = binding.manualEndHourInput,
            isProgrammatic = { programmaticUpdate },
            withProgrammatic = ::withProgrammaticUpdate,
            onChanged = onFieldEdited
        )
        bindTimeField(
            field = binding.manualEndHourInput,
            maxValue = 23,
            nextField = binding.manualEndMinuteInput,
            isProgrammatic = { programmaticUpdate },
            withProgrammatic = ::withProgrammaticUpdate,
            onChanged = onFieldEdited
        )
        bindTimeField(
            field = binding.manualEndMinuteInput,
            maxValue = 59,
            nextField = null,
            isProgrammatic = { programmaticUpdate },
            withProgrammatic = ::withProgrammaticUpdate,
            onChanged = onFieldEdited
        )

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
                renderPreview()
            }
            picker.show(activity.supportFragmentManager, TAG_DATE_PICKER)
        }

        binding.manualStartClockButton.setOnClickListener {
            clearError()
            val current = readTime(binding.manualStartHourInput, binding.manualStartMinuteInput)
            pickTimeWithClock(activity, R.string.manual_pick_entry, current) { picked ->
                writeTime(binding.manualStartHourInput, binding.manualStartMinuteInput, picked)
                renderPreview()
            }
        }

        binding.manualEndClockButton.setOnClickListener {
            clearError()
            val current = readTime(binding.manualEndHourInput, binding.manualEndMinuteInput)
            pickTimeWithClock(activity, R.string.manual_pick_exit, current) { picked ->
                writeTime(binding.manualEndHourInput, binding.manualEndMinuteInput, picked)
                renderPreview()
            }
        }

        binding.manualPreset75Button.setOnClickListener {
            clearError()
            val start = readTime(binding.manualStartHourInput, binding.manualStartMinuteInput)
            writeTime(binding.manualEndHourInput, binding.manualEndMinuteInput, clampEndTime(start, 7, 30))
            renderPreview()
        }

        binding.manualPreset80Button.setOnClickListener {
            clearError()
            val start = readTime(binding.manualStartHourInput, binding.manualStartMinuteInput)
            writeTime(binding.manualEndHourInput, binding.manualEndMinuteInput, clampEndTime(start, 8, 0))
            renderPreview()
        }

        renderPreview()

        val titleRes = if (editingSegment == null) R.string.manual_dialog_title_add else R.string.manual_dialog_title_edit
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(binding.root)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save, null)
            .create()

        dialog.setOnShowListener { _ ->
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val startTime = readTime(binding.manualStartHourInput, binding.manualStartMinuteInput)
                val endTime = readTime(binding.manualEndHourInput, binding.manualEndMinuteInput)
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

    private fun bindTimeField(
        field: EditText,
        maxValue: Int,
        nextField: EditText?,
        isProgrammatic: () -> Boolean,
        withProgrammatic: (() -> Unit) -> Unit,
        onChanged: () -> Unit
    ) {
        var freshFocus = false
        var insertedStart = 0
        var insertedCount = 0

        fun armFreshFocus() {
            freshFocus = true
            field.post {
                if (field.hasFocus()) {
                    field.selectAll()
                }
            }
        }

        field.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                armFreshFocus()
            } else {
                freshFocus = false
                val parsed = field.text?.toString()?.toIntOrNull() ?: 0
                val formatted = TimeFieldInput.formatTwoDigits(parsed, maxValue)
                if (field.text?.toString() != formatted) {
                    withProgrammatic {
                        field.setText(formatted)
                    }
                }
                onChanged()
            }
        }

        field.setOnClickListener {
            armFreshFocus()
        }

        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                insertedStart = start
                insertedCount = count
            }

            override fun afterTextChanged(editable: Editable?) {
                if (isProgrammatic()) return
                val raw = editable?.toString().orEmpty()
                val outcome = TimeFieldInput.process(
                    raw = raw,
                    insertedStart = insertedStart,
                    insertedCount = insertedCount,
                    freshFocus = freshFocus,
                    maxValue = maxValue
                )
                freshFocus = false

                if (outcome.text != raw) {
                    withProgrammatic {
                        field.setText(outcome.text)
                        field.setSelection(outcome.text.length)
                    }
                }
                onChanged()

                if (outcome.shouldAdvanceFocus && nextField != null) {
                    nextField.requestFocus()
                }
            }
        })
    }

    private fun pickTimeWithClock(
        activity: AppCompatActivity,
        titleRes: Int,
        initial: LocalTime,
        onPicked: (LocalTime) -> Unit
    ) {
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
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
