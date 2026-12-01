package xyz.attacktive.weatherd.widget

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.WeatherCacheRepository
import xyz.attacktive.weatherd.util.LogcatLogger

class ClockWidgetUpdatesTest {
	@Test
	fun startupAndRefreshCompleteWithoutAppWidgetService() = runBlocking {
		val base = InstrumentationRegistry.getInstrumentation().targetContext
		val context = object : ContextWrapper(base) {
			override fun getSystemService(name: String): Any? {
				if (name == Context.APPWIDGET_SERVICE) {
					return null
				}

				return super.getSystemService(name)
			}
		}

		val store = object : DataStore<Preferences> {
			override val data = flowOf(emptyPreferences())
			override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = error("Unexpected write")
		}

		val updates = ClockWidgetUpdates(context, this, WeatherCacheRepository(store, Json, LogcatLogger()), SettingsRepository(store, context))
		updates.startIfInstalled()
		var finished = false
		updates.refresh { finished = true }.join()
		assertTrue(finished)
		updates.stop()
	}

	@Test
	fun partialOpacityDimsDateTimeAndWeatherIncludingColoredGlyphs() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val context = instrumentation.targetContext
		instrumentation.runOnMainSync {
			val views = RemoteViews(context.packageName, R.layout.widget_weather_clock)
			views.setClockOpacity(25)
			views.setViewVisibility(R.id.clock_weather, android.view.View.VISIBLE)
			val root = views.apply(context, FrameLayout(context))
			root.findViewById<TextView>(R.id.clock_date).text = "Tue, Dec 1"
			root.findViewById<TextView>(R.id.clock_time).text = "12:42"
			val weather = root.findViewById<TextView>(R.id.clock_weather)
			weather.text = "🌨︎ −18°"
			root.measure(MeasureSpec.makeMeasureSpec(800, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY))
			root.layout(0, 0, 800, 400)

			for (id in listOf(R.id.clock_date, R.id.clock_time, R.id.clock_weather)) {
				val label = root.findViewById<TextView>(id)
				val bitmap = Bitmap.createBitmap(label.width, label.height, Bitmap.Config.ARGB_8888)
				label.draw(Canvas(bitmap))
				val pixels = IntArray(label.width * label.height)
				bitmap.getPixels(pixels, 0, label.width, 0, 0, label.width, label.height)
				val maxAlpha = pixels.maxOf(Color::alpha)
				assertTrue("${context.resources.getResourceEntryName(id)} peak alpha: $maxAlpha", maxAlpha in 61..65)
			}
		}
	}
}
