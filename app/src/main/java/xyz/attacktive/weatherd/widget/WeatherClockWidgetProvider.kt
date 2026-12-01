package xyz.attacktive.weatherd.widget

import javax.inject.Inject
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class WeatherClockWidgetProvider : AppWidgetProvider() {
	@Inject lateinit var updates: ClockWidgetUpdates

	override fun onReceive(context: Context, intent: Intent) {
		super.onReceive(context, intent)
		when (intent.action) {
			AppWidgetManager.ACTION_APPWIDGET_UPDATE, AppWidgetManager.ACTION_APPWIDGET_RESTORED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_LOCALE_CHANGED, ACTION_CLOCK_APPEARANCE_CHANGED -> {
				updates.startIfInstalled()
				val pending = goAsync()
				updates.refresh { pending.finish() }
			}
		}
	}

	override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
		val pending = goAsync()
		updates.refresh { pending.finish() }
	}

	override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
		val preferences = clockPreferences(context)
		val previous = preferences.all
		val editor = preferences.edit()
		for (id in oldWidgetIds) {
			editor.remove(id.toString())
		}

		for ((old, new) in oldWidgetIds.zip(newWidgetIds.toList())) {
			val opacity = previous[old.toString()] as? Int
			if (opacity != null) {
				editor.putInt(new.toString(), opacity)
			}
		}

		editor.apply()
		if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
			val options = android.os.Bundle().apply { putBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED, true) }

			for (id in newWidgetIds) {
				AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, options)
			}
		}
	}

	override fun onDeleted(context: Context, appWidgetIds: IntArray) {
		val editor = clockPreferences(context).edit()
		for (id in appWidgetIds) {
			editor.remove(id.toString())
		}

		editor.apply()
	}

	override fun onDisabled(context: Context) = updates.stop()
}

internal fun clockPreferences(context: Context) = context.getSharedPreferences("weather_clock_widgets", Context.MODE_PRIVATE)

internal fun clockOpacity(context: Context, id: Int) = clockPreferences(context).getInt(id.toString(), 85)

internal const val ACTION_CLOCK_APPEARANCE_CHANGED = "xyz.attacktive.weatherd.CLOCK_APPEARANCE_CHANGED"
