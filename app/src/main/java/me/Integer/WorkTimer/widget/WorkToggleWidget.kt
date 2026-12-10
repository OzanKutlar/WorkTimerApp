package me.Integer.WorkTimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.WorkPunchRepository

/**
 * One-tap home screen widget styled as a LocalWhisper-style floating card.
 *
 * Shows the current work state and toggles it when tapped. Every placed instance is kept in sync
 * both on widget taps and on in-app punch, undo, or clear actions via [refreshAll].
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

            val views = RemoteViews(context.packageName, R.layout.widget_work_toggle)
            views.setViewVisibility(R.id.pillIn, if (isIn) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.pillOut, if (isIn) View.GONE else View.VISIBLE)
            views.setOnClickPendingIntent(R.id.widgetRoot, togglePendingIntent(context, appWidgetId))

            runCatching {
                appWidgetManager.updateAppWidget(appWidgetId, views)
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
