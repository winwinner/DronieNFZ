package com.nfz.tracker

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NfzWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { updateWidget(context, appWidgetManager, it) }
    }
}

fun updateWidget(context: Context, appWidgetManager: AppWidgetManager, widgetId: Int) {
    val prefs = context.getSharedPreferences("nfz_prefs", Context.MODE_PRIVATE)
    val status = prefs.getString("widget_status", "—") ?: "—"
    val time = prefs.getString("widget_time", "нет данных") ?: "нет данных"
    val views = RemoteViews(context.packageName, R.layout.widget_nfz)
    views.setTextViewText(R.id.widget_status, status)
    views.setTextViewText(R.id.widget_time, time)
    val intent = Intent(context, MainActivity::class.java)
    val pi = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    views.setOnClickPendingIntent(R.id.widget_root, pi)
    appWidgetManager.updateAppWidget(widgetId, views)
}

fun pushWidgetUpdate(context: Context, zonesCount: Int, firstZone: String?) {
    val status = when {
        zonesCount == 0 -> "Открытое небо"
        firstZone != null -> "${firstZone.take(20)}${if (zonesCount > 1) " +${zonesCount - 1}" else ""}"
        else -> "Зон: $zonesCount"
    }
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    context.getSharedPreferences("nfz_prefs", Context.MODE_PRIVATE).edit()
        .putString("widget_status", status)
        .putString("widget_time", "Обновлено: $time")
        .apply()

    val manager = AppWidgetManager.getInstance(context)
    val cn = ComponentName(context, NfzWidget::class.java)
    val ids = manager.getAppWidgetIds(cn)
    if (ids.isNotEmpty()) {
        ids.forEach { updateWidget(context, manager, it) }
    }
    // Broadcast на случай если getAppWidgetIds не сработал
    val updateIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
        component = cn
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
    }
    context.sendBroadcast(updateIntent)
}
