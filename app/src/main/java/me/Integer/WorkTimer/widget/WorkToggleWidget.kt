package me.Integer.WorkTimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import me.Integer.WorkTimer.MainActivity
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.DayCheckType
import me.Integer.WorkTimer.data.DayVisualStatus
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.ScheduledDayType
import me.Integer.WorkTimer.data.WorkPunchRepository
import me.Integer.WorkTimer.util.DurationFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Adaptive 9-tier home screen widget modular across both width (1-4 cols) and height (1-4+ rows):
 * - 1x1 Compact, 1x2 Tall Narrow
 * - 2x1 Standard, 2x2 Medium, 2x3 Medium Tall
 * - 3x1 Wide, 3x2 Large, 3x3 X-Large Dashboard, 3x4+ Full Monthly Orb Calendar
 */
class WorkToggleWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)

        when (intent.action) {
            ACTION_TOGGLE -> {
                val appWidgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
                handleTogglePunch(context)
            }

            ACTION_TOGGLE_REMOTE -> {
                val appWidgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
                handleToggleRemote(context)
            }
        }
    }

    private fun handleTogglePunch(context: Context) {
        val repository = WorkPunchRepository(context)
        val updated = repository.toggle(System.currentTimeMillis())
        if (updated is PunchResult.Success) {
            refreshAll(context)
        }
    }

    private fun handleToggleRemote(context: Context) {
        val repository = WorkPunchRepository(context)
        val today = LocalDate.now(ZoneId.systemDefault())
        val existing = repository.dayChecks()[today]
        val saved = if (existing == DayCheckType.REMOTE) {
            repository.removeDayCheck(today)
        } else {
            repository.setDayCheck(today, DayCheckType.REMOTE)
        }
        if (saved) {
            refreshAll(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE = "me.Integer.WorkTimer.action.TOGGLE"
        const val ACTION_TOGGLE_REMOTE = "me.Integer.WorkTimer.action.TOGGLE_REMOTE"
        private const val EXTRA_WIDGET_ID = "appWidgetId"

        private val SHORT_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
        private val MONTH_HEADER_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

        private val DAY_ORB_IDS = intArrayOf(
            R.id.widgetDayOrb0, R.id.widgetDayOrb1, R.id.widgetDayOrb2, R.id.widgetDayOrb3,
            R.id.widgetDayOrb4, R.id.widgetDayOrb5, R.id.widgetDayOrb6
        )

        private val CAL_ROW_IDS = intArrayOf(
            R.id.widgetCalRow0, R.id.widgetCalRow1, R.id.widgetCalRow2,
            R.id.widgetCalRow3, R.id.widgetCalRow4, R.id.widgetCalRow5
        )

        private val CAL_CELL_IDS = intArrayOf(
            R.id.widgetCalCell0, R.id.widgetCalCell1, R.id.widgetCalCell2, R.id.widgetCalCell3, R.id.widgetCalCell4, R.id.widgetCalCell5, R.id.widgetCalCell6,
            R.id.widgetCalCell7, R.id.widgetCalCell8, R.id.widgetCalCell9, R.id.widgetCalCell10, R.id.widgetCalCell11, R.id.widgetCalCell12, R.id.widgetCalCell13,
            R.id.widgetCalCell14, R.id.widgetCalCell15, R.id.widgetCalCell16, R.id.widgetCalCell17, R.id.widgetCalCell18, R.id.widgetCalCell19, R.id.widgetCalCell20,
            R.id.widgetCalCell21, R.id.widgetCalCell22, R.id.widgetCalCell23, R.id.widgetCalCell24, R.id.widgetCalCell25, R.id.widgetCalCell26, R.id.widgetCalCell27,
            R.id.widgetCalCell28, R.id.widgetCalCell29, R.id.widgetCalCell30, R.id.widgetCalCell31, R.id.widgetCalCell32, R.id.widgetCalCell33, R.id.widgetCalCell34,
            R.id.widgetCalCell35, R.id.widgetCalCell36, R.id.widgetCalCell37, R.id.widgetCalCell38, R.id.widgetCalCell39, R.id.widgetCalCell40, R.id.widgetCalCell41
        )

        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, WorkToggleWidget::class.java)
            )
            if (ids.isEmpty()) return

            for (appWidgetId in ids) {
                updateWidget(appContext, manager, appWidgetId)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val snapshot = runCatching { buildSnapshot(context) }.getOrNull() ?: return
            val views = buildResponsiveViews(context, appWidgetManager, appWidgetId, snapshot)

            runCatching {
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildSnapshot(context: Context): WidgetSnapshot {
            val repo = WorkPunchRepository(context)
            val zone = ZoneId.systemDefault()
            return WidgetSnapshot.build(
                punches = repo.punches(),
                dayChecks = repo.dayChecks(),
                scheduleOverrides = repo.scheduleOverrides(),
                today = LocalDate.now(zone),
                nowMillis = System.currentTimeMillis(),
                zone = zone
            )
        }

        private fun buildResponsiveViews(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snapshot: WidgetSnapshot
        ): RemoteViews {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mapping = mapOf(
                    SizeF(WidgetSnapshot.COL1_W_DP, WidgetSnapshot.ROW1_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.COMPACT_1X1),
                    SizeF(WidgetSnapshot.COL1_W_DP, WidgetSnapshot.ROW2_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.TALL_NARROW_1X2),
                    SizeF(WidgetSnapshot.COL2_W_DP, WidgetSnapshot.ROW1_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.STANDARD_2X1),
                    SizeF(WidgetSnapshot.COL3_W_DP, WidgetSnapshot.ROW1_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.WIDE_3X1),
                    SizeF(WidgetSnapshot.COL2_W_DP, WidgetSnapshot.ROW2_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.MEDIUM_2X2),
                    SizeF(WidgetSnapshot.COL2_W_DP, WidgetSnapshot.ROW3_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.MEDIUM_TALL_2X3),
                    SizeF(WidgetSnapshot.COL3_W_DP, WidgetSnapshot.ROW2_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.LARGE_3X2),
                    SizeF(WidgetSnapshot.COL3_W_DP, WidgetSnapshot.ROW3_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.XLARGE_3X3),
                    SizeF(WidgetSnapshot.COL3_W_DP, WidgetSnapshot.ROW4_H_DP) to
                        buildTierViews(context, appWidgetId, snapshot, WidgetSizeTier.FULL_3X4)
                )
                return RemoteViews(mapping)
            }

            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val tier = WidgetSnapshot.selectTier(minW, minH)
            return buildTierViews(context, appWidgetId, snapshot, tier)
        }

        private fun buildTierViews(
            context: Context,
            appWidgetId: Int,
            snapshot: WidgetSnapshot,
            tier: WidgetSizeTier
        ): RemoteViews {
            return when (tier) {
                WidgetSizeTier.COMPACT_1X1 -> bindCompact(context, appWidgetId, snapshot)
                WidgetSizeTier.TALL_NARROW_1X2 -> bindNarrowTall(context, appWidgetId, snapshot)
                WidgetSizeTier.STANDARD_2X1 -> bindStandard(context, appWidgetId, snapshot)
                WidgetSizeTier.WIDE_3X1 -> bindWide(context, appWidgetId, snapshot)
                WidgetSizeTier.MEDIUM_2X2 -> bindMedium(context, appWidgetId, snapshot)
                WidgetSizeTier.MEDIUM_TALL_2X3 -> bindMediumTall(context, appWidgetId, snapshot)
                WidgetSizeTier.LARGE_3X2 -> bindLarge(context, appWidgetId, snapshot)
                WidgetSizeTier.XLARGE_3X3 -> bindXLarge(context, appWidgetId, snapshot)
                WidgetSizeTier.FULL_3X4 -> bindFull(context, appWidgetId, snapshot)
            }
        }

        private fun bindCompact(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_compact).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusShortText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work_short else R.string.widget_out_of_work_short)
                )
                val sub = when {
                    snapshot.todaySummary.totalMillis > 0L -> DurationFormat.formatDuration(snapshot.todaySummary.totalMillis)
                    snapshot.isTodayRemoteChecked -> context.getString(R.string.check_remote)
                    else -> context.getString(
                        R.string.widget_office_ratio_short,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal
                    )
                }
                setTextViewText(R.id.widgetCompactSubText, sub)
                setOnClickPendingIntent(R.id.widgetRoot, togglePunchIntent(context, appWidgetId))
            }
        }

        private fun bindNarrowTall(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_narrow_tall).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusShortText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work_short else R.string.widget_out_of_work_short)
                )
                val fallback = if (snapshot.todaySummary.totalMillis > 0L) {
                    DurationFormat.formatDuration(snapshot.todaySummary.totalMillis)
                } else if (snapshot.isTodayRemoteChecked) {
                    context.getString(R.string.check_remote)
                } else {
                    "0m"
                }
                bindTimerPair(this, snapshot, fallback)
                setTextViewText(
                    R.id.widgetOfficeRatioText,
                    context.getString(
                        R.string.widget_office_ratio_short,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal
                    )
                )
                bindPunchButton(context, this, snapshot.isIn, compactLabel = true)
                bindRemoteButton(context, this, snapshot.isTodayRemoteChecked)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetRemoteBtn, toggleRemoteIntent(context, appWidgetId))
            }
        }

        private fun bindStandard(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work else R.string.widget_out_of_work)
                )
                setTextViewText(
                    R.id.widgetOfficeRatioText,
                    context.getString(
                        R.string.widget_office_ratio_short,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal
                    )
                )
                val fallback = when {
                    snapshot.todaySummary.totalMillis > 0L -> context.getString(
                        R.string.widget_today_worked_tap,
                        DurationFormat.formatDuration(snapshot.todaySummary.totalMillis)
                    )
                    snapshot.isTodayRemoteChecked -> context.getString(R.string.widget_remote_logged)
                    else -> context.getString(R.string.widget_tap_to_arrive)
                }
                bindTimerPair(this, snapshot, fallback)
                setOnClickPendingIntent(R.id.widgetRoot, togglePunchIntent(context, appWidgetId))
            }
        }

        private fun bindWide(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_wide).apply {
                bindCardChrome(this, snapshot.isIn)
                val fallback = when {
                    snapshot.todaySummary.totalMillis > 0L -> DurationFormat.formatDuration(snapshot.todaySummary.totalMillis)
                    snapshot.isTodayRemoteChecked -> context.getString(R.string.check_remote)
                    else -> context.getString(R.string.widget_out_of_work)
                }
                bindTimerPair(this, snapshot, fallback)
                setTextViewText(
                    R.id.widgetSubtitleText,
                    context.getString(
                        R.string.widget_wide_subtitle,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal,
                        scheduleShortLabel(context, snapshot.todayScheduled)
                    )
                )
                bindPunchButton(context, this, snapshot.isIn)
                bindRemoteButton(context, this, snapshot.isTodayRemoteChecked)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetRemoteBtn, toggleRemoteIntent(context, appWidgetId))
            }
        }

        private fun bindMedium(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_medium).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work else R.string.widget_out_of_work)
                )
                bindTimerPair(this, snapshot, primaryFallbackTimer(context, snapshot))
                setProgressBar(R.id.widgetProgressBar, 1000, snapshot.todayProgressPermille, false)
                setTextViewText(
                    R.id.widgetSubtitleText,
                    context.getString(
                        R.string.widget_month_compact_summary,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal,
                        DurationFormat.formatCompactGoal(snapshot.monthSummary.goalMillis)
                    )
                )
                bindPunchButton(context, this, snapshot.isIn)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
            }
        }

        private fun bindMediumTall(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_medium_tall).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work else R.string.widget_out_of_work)
                )
                setTextViewText(R.id.widgetScheduleText, scheduleShortLabel(context, snapshot.todayScheduled))
                bindTimerPair(this, snapshot, primaryFallbackTimer(context, snapshot))
                setTextViewText(
                    R.id.widgetTodayLabelText,
                    context.getString(
                        R.string.widget_today_of_goal,
                        DurationFormat.formatCompactGoal(snapshot.todaySummary.goalMillis)
                    )
                )
                setProgressBar(R.id.widgetProgressBar, 1000, snapshot.todayProgressPermille, false)
                setTextViewText(
                    R.id.widgetMonthLabelText,
                    context.getString(
                        R.string.widget_large_month_summary,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal,
                        DurationFormat.formatDuration(snapshot.monthSummary.totalMillis),
                        DurationFormat.formatCompactGoal(snapshot.monthSummary.goalMillis)
                    )
                )
                setProgressBar(R.id.widgetMonthProgressBar, 1000, snapshot.monthProgressPermille, false)
                setTextViewText(R.id.widgetNextOfficeText, nextOfficeLabel(context, snapshot))

                bindPunchButton(context, this, snapshot.isIn)
                bindRemoteButton(context, this, snapshot.isTodayRemoteChecked)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetRemoteBtn, toggleRemoteIntent(context, appWidgetId))
            }
        }

        private fun bindLarge(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_large).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work else R.string.widget_out_of_work)
                )
                bindTimerPair(this, snapshot, primaryFallbackTimer(context, snapshot))
                setProgressBar(R.id.widgetProgressBar, 1000, snapshot.todayProgressPermille, false)
                setTextViewText(
                    R.id.widgetSubtitleText,
                    context.getString(
                        R.string.widget_large_month_summary,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal,
                        DurationFormat.formatDuration(snapshot.monthSummary.totalMillis),
                        DurationFormat.formatCompactGoal(snapshot.monthSummary.goalMillis)
                    )
                )
                setTextViewText(R.id.widgetScheduleText, scheduleShortLabel(context, snapshot.todayScheduled))
                bindWeekOrbStrip(this, snapshot)
                bindPunchButton(context, this, snapshot.isIn)
                bindRemoteButton(context, this, snapshot.isTodayRemoteChecked)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetRemoteBtn, toggleRemoteIntent(context, appWidgetId))
            }
        }

        private fun bindXLarge(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_xlarge).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work else R.string.widget_out_of_work)
                )
                setTextViewText(R.id.widgetScheduleText, scheduleShortLabel(context, snapshot.todayScheduled))
                bindTimerPair(this, snapshot, primaryFallbackTimer(context, snapshot))
                setTextViewText(
                    R.id.widgetTodayLabelText,
                    context.getString(
                        R.string.widget_today_of_goal,
                        DurationFormat.formatCompactGoal(snapshot.todaySummary.goalMillis)
                    )
                )
                setProgressBar(R.id.widgetProgressBar, 1000, snapshot.todayProgressPermille, false)
                setTextViewText(
                    R.id.widgetMonthLabelText,
                    context.getString(
                        R.string.widget_month_office_remote,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal,
                        snapshot.monthSummary.remoteDays
                    )
                )
                setTextViewText(
                    R.id.widgetMonthHoursText,
                    context.getString(
                        R.string.widget_hours_ratio,
                        DurationFormat.formatDuration(snapshot.monthSummary.totalMillis),
                        DurationFormat.formatCompactGoal(snapshot.monthSummary.goalMillis)
                    )
                )
                setProgressBar(R.id.widgetMonthProgressBar, 1000, snapshot.monthProgressPermille, false)
                setTextViewText(R.id.widgetNextOfficeText, nextOfficeLabel(context, snapshot))

                bindWeekOrbStrip(this, snapshot)
                bindPunchButton(context, this, snapshot.isIn)
                bindRemoteButton(context, this, snapshot.isTodayRemoteChecked)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetRemoteBtn, toggleRemoteIntent(context, appWidgetId))
            }
        }

        private fun bindFull(context: Context, appWidgetId: Int, snapshot: WidgetSnapshot): RemoteViews {
            return RemoteViews(context.packageName, R.layout.widget_work_toggle_full).apply {
                bindCardChrome(this, snapshot.isIn)
                setTextViewText(
                    R.id.widgetStatusText,
                    context.getString(if (snapshot.isIn) R.string.widget_at_work else R.string.widget_out_of_work)
                )
                bindTimerPair(this, snapshot, primaryFallbackTimer(context, snapshot))
                setProgressBar(R.id.widgetProgressBar, 1000, snapshot.todayProgressPermille, false)
                setTextViewText(
                    R.id.widgetMonthLabelText,
                    context.getString(
                        R.string.widget_month_office_remote,
                        snapshot.monthSummary.officeDaysCompleted,
                        snapshot.monthSummary.officeDaysGoal,
                        snapshot.monthSummary.remoteDays
                    )
                )
                setTextViewText(
                    R.id.widgetMonthHoursText,
                    context.getString(
                        R.string.widget_hours_ratio,
                        DurationFormat.formatDuration(snapshot.monthSummary.totalMillis),
                        DurationFormat.formatCompactGoal(snapshot.monthSummary.goalMillis)
                    )
                )
                setProgressBar(R.id.widgetMonthProgressBar, 1000, snapshot.monthProgressPermille, false)
                setTextViewText(R.id.widgetCalMonthHeader, snapshot.monthSummary.yearMonth.format(MONTH_HEADER_FORMAT))

                bindFullMonthCalendar(context, this, snapshot)
                bindPunchButton(context, this, snapshot.isIn)
                bindRemoteButton(context, this, snapshot.isTodayRemoteChecked)

                setOnClickPendingIntent(R.id.widgetInfoArea, openAppIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetPunchBtn, togglePunchIntent(context, appWidgetId))
                setOnClickPendingIntent(R.id.widgetRemoteBtn, toggleRemoteIntent(context, appWidgetId))
            }
        }

        private fun bindWeekOrbStrip(views: RemoteViews, snapshot: WidgetSnapshot) {
            val count = minOf(snapshot.currentWeek.size, DAY_ORB_IDS.size)
            var i = 0
            while (i < count) {
                val day = snapshot.currentWeek[i]
                views.setImageViewResource(DAY_ORB_IDS[i], orbDrawableFor(day.status, day.isToday))
                i++
            }
        }

        private fun bindFullMonthCalendar(context: Context, views: RemoteViews, snapshot: WidgetSnapshot) {
            val onSolid = ContextCompat.getColor(context, R.color.wt_accent_on)
            val textPrimary = ContextCompat.getColor(context, R.color.wt_text_primary)
            val textSecondary = ContextCompat.getColor(context, R.color.wt_text_secondary)

            var row = 0
            while (row < CAL_ROW_IDS.size) {
                val visible = row < snapshot.monthWeekRows
                views.setViewVisibility(CAL_ROW_IDS[row], if (visible) View.VISIBLE else View.GONE)
                row++
            }

            val blanks = snapshot.monthLeadingBlanks
            val totalDays = snapshot.monthDays.size
            val activeCells = snapshot.monthWeekRows * 7
            var slot = 0
            while (slot < activeCells && slot < CAL_CELL_IDS.size) {
                val cellId = CAL_CELL_IDS[slot]
                val dayIdx = slot - blanks
                if (dayIdx in 0 until totalDays) {
                    val day = snapshot.monthDays[dayIdx]
                    views.setViewVisibility(cellId, View.VISIBLE)
                    views.setTextViewText(cellId, day.date.dayOfMonth.toString())
                    views.setInt(cellId, "setBackgroundResource", orbDrawableFor(day.status, day.isToday))
                    val color = when (day.status) {
                        DayVisualStatus.OFFICE_COMPLETE,
                        DayVisualStatus.OFFICE_HIGH,
                        DayVisualStatus.REMOTE -> onSolid
                        DayVisualStatus.WEEKEND -> textSecondary
                        else -> textPrimary
                    }
                    views.setTextColor(cellId, color)
                } else {
                    views.setViewVisibility(cellId, View.INVISIBLE)
                    views.setTextViewText(cellId, "")
                }
                slot++
            }
        }

        private fun primaryFallbackTimer(context: Context, snapshot: WidgetSnapshot): String {
            return when {
                snapshot.todaySummary.totalMillis > 0L -> DurationFormat.formatDuration(snapshot.todaySummary.totalMillis)
                snapshot.isTodayRemoteChecked -> context.getString(R.string.check_remote)
                else -> "0m"
            }
        }

        private fun nextOfficeLabel(context: Context, snapshot: WidgetSnapshot): String {
            val next = snapshot.nextOfficeDay
            return if (next != null) {
                context.getString(R.string.widget_next_office_short, next.format(SHORT_DATE_FORMAT))
            } else {
                context.getString(R.string.month_all_office_done)
            }
        }

        private fun bindCardChrome(views: RemoteViews, isIn: Boolean) {
            views.setInt(
                R.id.widgetCard,
                "setBackgroundResource",
                if (isIn) R.drawable.bg_widget_card_in else R.drawable.bg_widget_card_out
            )
            views.setImageViewResource(
                R.id.widgetStatusDot,
                if (isIn) R.drawable.bg_widget_dot_in else R.drawable.bg_widget_dot_out
            )
        }

        private fun bindTimerPair(views: RemoteViews, snapshot: WidgetSnapshot, fallbackText: String) {
            if (snapshot.isIn) {
                val base = SystemClock.elapsedRealtime() - snapshot.todaySummary.totalMillis
                views.setViewVisibility(R.id.widgetChronometer, View.VISIBLE)
                views.setViewVisibility(R.id.widgetStaticTimer, View.GONE)
                views.setChronometerCountDown(R.id.widgetChronometer, false)
                views.setChronometer(R.id.widgetChronometer, base, null, true)
            } else {
                views.setViewVisibility(R.id.widgetChronometer, View.GONE)
                views.setViewVisibility(R.id.widgetStaticTimer, View.VISIBLE)
                views.setChronometer(R.id.widgetChronometer, SystemClock.elapsedRealtime(), null, false)
                views.setTextViewText(R.id.widgetStaticTimer, fallbackText)
            }
        }

        private fun bindPunchButton(
            context: Context,
            views: RemoteViews,
            isIn: Boolean,
            compactLabel: Boolean = false
        ) {
            views.setInt(
                R.id.widgetPunchBtn,
                "setBackgroundResource",
                if (isIn) R.drawable.bg_widget_btn_in else R.drawable.bg_widget_btn_out
            )
            val labelRes = when {
                compactLabel && isIn -> R.string.widget_btn_out_short
                compactLabel -> R.string.widget_btn_in_short
                isIn -> R.string.widget_btn_leave
                else -> R.string.widget_btn_arrive
            }
            views.setTextViewText(R.id.widgetPunchBtn, context.getString(labelRes))
            views.setTextColor(
                R.id.widgetPunchBtn,
                ContextCompat.getColor(
                    context,
                    if (isIn) R.color.wt_accent_on_container else R.color.wt_accent_on
                )
            )
        }

        private fun bindRemoteButton(context: Context, views: RemoteViews, isRemoteChecked: Boolean) {
            views.setInt(
                R.id.widgetRemoteBtn,
                "setBackgroundResource",
                if (isRemoteChecked) R.drawable.bg_widget_btn_remote_on else R.drawable.bg_widget_btn_remote_off
            )
            views.setTextColor(
                R.id.widgetRemoteBtn,
                ContextCompat.getColor(
                    context,
                    if (isRemoteChecked) R.color.wt_accent_on else R.color.wt_text_primary
                )
            )
        }

        private fun scheduleShortLabel(context: Context, scheduled: ScheduledDayType): String {
            return when (scheduled) {
                ScheduledDayType.OFFICE -> context.getString(R.string.widget_sched_office)
                ScheduledDayType.REMOTE -> context.getString(R.string.widget_sched_remote)
                ScheduledDayType.WEEKEND -> context.getString(R.string.badge_weekend)
            }
        }

        @DrawableRes
        private fun orbDrawableFor(status: DayVisualStatus, isToday: Boolean): Int {
            if (isToday) {
                return when (status) {
                    DayVisualStatus.OFFICE_COMPLETE,
                    DayVisualStatus.OFFICE_HIGH,
                    DayVisualStatus.OFFICE_LOW -> R.drawable.bg_widget_orb_today_office
                    DayVisualStatus.REMOTE -> R.drawable.bg_widget_orb_today_remote
                    DayVisualStatus.SCHEDULED_OFFICE -> R.drawable.bg_widget_orb_today_scheduled
                    DayVisualStatus.WEEKEND,
                    DayVisualStatus.NONE -> R.drawable.bg_widget_orb_today_empty
                }
            }
            return when (status) {
                DayVisualStatus.OFFICE_COMPLETE -> R.drawable.bg_widget_orb_office
                DayVisualStatus.OFFICE_HIGH,
                DayVisualStatus.OFFICE_LOW -> R.drawable.bg_widget_orb_office_partial
                DayVisualStatus.REMOTE -> R.drawable.bg_widget_orb_remote
                DayVisualStatus.SCHEDULED_OFFICE -> R.drawable.bg_widget_orb_scheduled
                DayVisualStatus.WEEKEND,
                DayVisualStatus.NONE -> R.drawable.bg_widget_orb_empty
            }
        }

        private fun togglePunchIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, WorkToggleWidget::class.java).apply {
                action = ACTION_TOGGLE
                putExtra(EXTRA_WIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                appWidgetId * 10 + 1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun toggleRemoteIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, WorkToggleWidget::class.java).apply {
                action = ACTION_TOGGLE_REMOTE
                putExtra(EXTRA_WIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                appWidgetId * 10 + 2,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun openAppIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                appWidgetId * 10 + 3,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
