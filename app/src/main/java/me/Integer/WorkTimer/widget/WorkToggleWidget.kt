package me.Integer.WorkTimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import me.Integer.WorkTimer.R
import me.Integer.WorkTimer.data.PunchResult
import me.Integer.WorkTimer.data.PunchState
import me.Integer.WorkTimer.data.WorkPunchRepository

/**
 * One-tap home screen widget.
 *
 * Shows nothing but the current state and toggles it when tapped. The ticking timer deliberately
 * lives in the app: `RemoteViews` only repaints when the host process runs something, and a widget
 * that self-schedules every second would drain the battery for a number the user is not looking at.
 *
 * The whole card is a single tap target, so there is no dead zone to miss.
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

    /**
     * Flips the punch state and repaints every instance of the widget.
     *
     * Repainting all instances rather than just the tapped one keeps the home screen consistent when
     * the widget is placed in more than one location.
     */
    private fun handleToggle(context: Context) {
        val repository = WorkPunchRepository(context)
        val updated = repository.toggle(System.currentTimeMillis())

        if (updated !is PunchResult.Success) {
            // Nothing actionable to surface on a widget. The stored state is left untouched so a
            // subsequent tap can retry.
            return
        }

        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            android.content.ComponentName(context, WorkToggleWidget::class.java)
        )
        for (appWidgetId in ids) {
            updateWidget(context, manager, appWidgetId)
        }
    }

    /**
     * Renders one widget instance.
     *
     * Wrapped in `runCatching` so a corrupt state degrades to the out-of-work pill rather than
     * throwing inside the launcher's process.
     */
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

        val rendered = runCatching {
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }.isSuccess

        if (!rendered) {
            // Nothing further to do; the next onUpdate or tap will retry.
            return
        }
    }

    /**
     * Builds the tap [PendingIntent] for one widget instance.
     *
     * [PendingIntent.FLAG_IMMUTABLE] is mandatory at `targetSdk` 31+, which this app exceeds. Each
     * instance gets a distinct request code so their PendingIntents never collide.
     */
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

    companion object {
        const val ACTION_TOGGLE = "me.Integer.WorkTimer.action.TOGGLE"
        private const val EXTRA_WIDGET_ID = "appWidgetId"
    }
}
