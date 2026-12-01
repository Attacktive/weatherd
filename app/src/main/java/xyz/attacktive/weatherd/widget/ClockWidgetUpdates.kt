package xyz.attacktive.weatherd.widget

import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import dagger.hilt.android.qualifiers.ApplicationContext
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.di.ApplicationScope
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.WeatherLabel
import xyz.attacktive.weatherd.domain.model.WeatherObservation
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.WeatherCacheRepository
import xyz.attacktive.weatherd.domain.weather.weatherLabelFor

@Singleton
class ClockWidgetUpdates @Inject constructor(
	@ApplicationContext private val context: Context,
	@ApplicationScope private val scope: CoroutineScope,
	private val cache: WeatherCacheRepository,
	private val settings: SettingsRepository
) {
	private val manager: AppWidgetManager? = AppWidgetManager.getInstance(context)
	private val provider = ComponentName(context, WeatherClockWidgetProvider::class.java)
	private val publishing = Mutex()
	private var observer: Job? = null

	fun startIfInstalled() {
		if (observer?.isActive == true || manager == null || manager.getAppWidgetIds(provider).isEmpty()) {
			return
		}

		observer = scope.launch {
			val units = settings.settings.map { it.temperatureUnit }.distinctUntilChanged().retryWhen { cause, _ ->
				if (cause is IOException) {
					delay(30_000)
				}

				cause is IOException
			}

			combine(cache.revision, units) { _, _ -> Unit }.collect { publish() }
		}
	}

	fun stop() {
		observer?.cancel()
		observer = null
	}

	fun refresh(finished: () -> Unit) = scope.launch {
		try {
			publish()
		} finally {
			finished()
		}
	}

	private suspend fun publish() = publishing.withLock {
		val manager = manager ?: return@withLock
		val ids = manager.getAppWidgetIds(provider)
		if (ids.isEmpty()) {
			return@withLock
		}

		val observation = cache.load()?.snapshot?.observation?.takeIf { it.temperatureCelsius.isFinite() }

		val temperature = try {
			observation?.let { settings.settings.first().temperatureUnit.format(it.temperatureCelsius) }
		} catch (_: IOException) {
			null
		}

		val locale = context.resources.configuration.locales[0]
		val date = DateFormat.getBestDateTimePattern(locale, "MMMEd")
		val twelve = clockPattern(locale, false)
		val twentyFour = clockPattern(locale, true)
		for (id in ids) {
			val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 64)
			val views = RemoteViews(context.packageName, clockWidgetLayout(height))
			views.setCharSequence(R.id.clock_date, "setFormat12Hour", date)
			views.setCharSequence(R.id.clock_date, "setFormat24Hour", date)
			views.setCharSequence(R.id.clock_time, "setFormat12Hour", twelve)
			views.setCharSequence(R.id.clock_time, "setFormat24Hour", twentyFour)
			views.setClockOpacity(clockOpacity(context, id))
			views.setViewVisibility(R.id.clock_weather, if (temperature == null) { View.GONE } else { View.VISIBLE })
			if (observation != null && temperature != null) {
				val label = weatherLabelFor(observation.condition.label)?.let(context::getString)
				views.setTextViewText(R.id.clock_weather, "${observation.symbol()} $temperature".trimStart())
				views.setContentDescription(R.id.clock_weather, listOfNotNull(label, temperature).joinToString(", "))
			}

			val intent = Intent(context, ClockWidgetConfigurationActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
			views.setOnClickPendingIntent(R.id.clock_widget, PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
			manager.updateAppWidget(id, views)
		}
	}
}

internal fun RemoteViews.setClockOpacity(percent: Int) {
	val color = Color.argb(percent * 255 / 100, 255, 255, 255)
	setTextColor(R.id.clock_date, color)
	setTextColor(R.id.clock_time, color)
	setTextColor(R.id.clock_weather, color)
}

internal fun clockWidgetLayout(heightDp: Int) = if (heightDp < 100) { R.layout.widget_weather_clock_compact } else { R.layout.widget_weather_clock }

internal fun clockPattern(locale: Locale, twentyFour: Boolean): String {
	val pattern = DateFormat.getBestDateTimePattern(locale, if (twentyFour) { "Hm" } else { "hm" })
	val hours = HOUR_FIELD.find(pattern)?.value ?: if (twentyFour) { "HH" } else { "h" }

	return "$hours:mm"
}

private val HOUR_FIELD = Regex("[hHKk]+")

private fun WeatherObservation.symbol() = when {
	condition.thunder -> "ϟ"
	condition.precipitationKind == PrecipitationKind.SNOW -> "❄︎"
	condition.precipitationKind == PrecipitationKind.SLEET -> "🌨︎"
	condition.precipitationKind == PrecipitationKind.RAIN -> "☂︎"
	condition.fog -> "≋"
	condition.label == WeatherLabel.PARTLY_CLOUDY -> "⛅︎"
	condition.label == WeatherLabel.OVERCAST -> "☁︎"
	condition.label == WeatherLabel.CLEAR_SKY || condition.label == WeatherLabel.MAINLY_CLEAR -> if (isDay) { "☀︎" } else { "☾" }
	else -> ""
}
