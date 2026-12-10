package me.Integer.WorkTimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.WorkPunchRepository

/**
 * One-tap resizeable home screen widget styled as a LocalWhisper-style floating card.
 *
 * Shows the current work state and toggles it when tapped. Adapts across compact (1x1), standard
 * (2x1-4x1), and expanded (2x2+) layouts, and stays in sync with in-app updates via [refreshAll].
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

        if (intent.action != ACTION_TOGGLE) {
            return
        }

        val appWidgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return
        }

        handleToggle(context)
    }

    private fun handleToggle(context: Context) {
        val repository = WorkPunchRepository(context)
        val updated = repository.toggle(System.currentTimeMillis())

        if (updated !is PunchResult.Success) {
            return
        }

        refreshAll(context)
    }

    companion object {
        const val ACTION_TOGGLE = "me.Integer.WorkTimer.action.TOGGLE"
        private const val EXTRA_WIDGET_ID = "appWidgetId"

        private const val COMPACT_WIDTH_DP = 40f
        private const val COMPACT_HEIGHT_DP = 40f
        private const val STANDARD_WIDTH_DP = 110f
        private const val STANDARD_HEIGHT_DP = 40f
        private const val LARGE_WIDTH_DP = 130f
        private const val LARGE_HEIGHT_DP = 96f

        /**
         * Repaints every placed instance of [WorkToggleWidget].
         */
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
            val isIn = runCatching { WorkPunchRepository(context).state() == PunchState.IN }
                .getOrDefault(false)
            val views = buildResponsiveViews(context, appWidgetManager, appWidgetId, isIn)

            runCatching {
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildResponsiveViews(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            isIn: Boolean
        ): RemoteViews {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val viewMapping = mapOf(
                    SizeF(COMPACT_WIDTH_DP, COMPACT_HEIGHT_DP) to
                        buildLayoutViews(context, appWidgetId, isIn, R.layout.widget_work_toggle_compact),
                    SizeF(STANDARD_WIDTH_DP, STANDARD_HEIGHT_DP) to
                        buildLayoutViews(context, appWidgetId, isIn, R.layout.widget_work_toggle),
                    SizeF(LARGE_WIDTH_DP, LARGE_HEIGHT_DP) to
                        buildLayoutViews(context, appWidgetId, isIn, R.layout.widget_work_toggle_large)
                )
                return RemoteViews(viewMapping)
            }

            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val layoutRes = selectLayoutForOptions(options)
            return buildLayoutViews(context, appWidgetId, isIn, layoutRes)
        }

        @LayoutRes
        private fun selectLayoutForOptions(options: Bundle?): Int {
            val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val minHeight = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            return when {
                minWidth in 1 until STANDARD_WIDTH_DP.toInt() -> R.layout.widget_work_toggle_compact
                minWidth >= LARGE_WIDTH_DP.toInt() && minHeight >= LARGE_HEIGHT_DP.toInt() ->
                    R.layout.widget_work_toggle_large
                else -> R.layout.widget_work_toggle
            }
        }

        private fun buildLayoutViews(
            context: Context,
            appWidgetId: Int,
            isIn: Boolean,
            @LayoutRes layoutRes: Int
        ): RemoteViews {
            return RemoteViews(context.packageName, layoutRes).apply {
                setViewVisibility(R.id.pillIn, if (isIn) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.pillOut, if (isIn) View.GONE else View.VISIBLE)
                setOnClickPendingIntent(R.id.widgetRoot, togglePendingIntent(context, appWidgetId))
            }
        }

        private fun togglePendingIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, WorkToggleWidget::class.java).apply {
                action = ACTION_TOGGLE
                putExtra(EXTRA_WIDGET_ID, appWidgetId)
            }

            return PendingIntent.getBroadcast(
                context,
                appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
