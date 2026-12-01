package xyz.attacktive.weatherd.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity

class WeatherOverrideWidgetProvider : AppWidgetProvider() {
	override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
		val intent = Intent(context, WeatherOverrideActivity::class.java)
		val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
		val views = RemoteViews(context.packageName, R.layout.widget_weather_override)
		views.setOnClickPendingIntent(R.id.weather_override_widget, pendingIntent)
		appWidgetManager.updateAppWidget(appWidgetIds, views)
	}

	override fun onReceive(context: Context, intent: Intent) {
		super.onReceive(context, intent)
		if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
			val manager = AppWidgetManager.getInstance(context)
			onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, WeatherOverrideWidgetProvider::class.java)))
		}
	}
}
