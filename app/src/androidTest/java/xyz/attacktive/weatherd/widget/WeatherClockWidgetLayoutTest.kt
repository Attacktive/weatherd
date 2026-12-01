package xyz.attacktive.weatherd.widget

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextClock
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.R

class WeatherClockWidgetLayoutTest {
	@Test
	fun fullTimeFitsBothWideAndNarrowLauncherCells() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val context = instrumentation.targetContext

		instrumentation.runOnMainSync {
			val density = context.resources.displayMetrics.density

			for ((width, height) in listOf(230 to 110, 120 to 220, 260 to 64)) {
				val root = RemoteViews(context.packageName, clockWidgetLayout(height)).apply(context, FrameLayout(context))
				val time = root.findViewById<TextClock>(R.id.clock_time)
				time.text = "23:58"
				root.findViewById<TextView>(R.id.clock_weather).text = "☀ −18°"
				root.findViewById<TextView>(R.id.clock_weather).visibility = View.VISIBLE
				val w = (width * density).toInt()
				val h = (height * density).toInt()
				root.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
				root.layout(0, 0, w, h)
				assertTrue(time.text.contains(':'))
				assertTrue("${time.text} clipped in ${width}x$height", time.paint.measureText(time.text.toString()) <= time.width + 1)
				assertTrue(time.layout.height <= time.height + 1)
			}
		}
	}

	@Test
	fun headerLabelsGrowWithTheWidgetAndFitOnOneLine() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val context = instrumentation.targetContext

		instrumentation.runOnMainSync {
			lateinit var date: TextClock
			lateinit var weather: TextView
			val metrics = context.resources.displayMetrics
			val maximum = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f, metrics)

			fun resize(width: Int, height: Int, showWeather: Boolean = true) {
				val root = RemoteViews(context.packageName, clockWidgetLayout(height)).apply(context, FrameLayout(context))
				date = root.findViewById(R.id.clock_date)
				weather = root.findViewById(R.id.clock_weather)
				date.text = "Wed, Sep 30"
				weather.text = "☀ −18°"
				weather.visibility = if (showWeather) {
					View.VISIBLE
				} else {
					View.GONE
				}

				val w = (width * metrics.density).toInt()
				val h = (height * metrics.density).toInt()
				root.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
				root.layout(0, 0, w, h)

				for (label in listOf(date, weather).filter { it.visibility == View.VISIBLE }) {
					assertTrue(label.layout.getEllipsisCount(0) > 0 || label.paint.measureText(label.text.toString()) <= label.width + 1)
					assertTrue(label.layout.height <= label.height + 1)
				}
			}

			resize(150, 64)

			val compactDate = date.textSize
			val compactWeather = weather.textSize
			resize(320, 180)
			assertTrue("Date: compact=$compactDate, large=${date.textSize}, maximum=$maximum, width=${date.width}, height=${date.height}", date.textSize > compactDate && date.textSize <= maximum + 1)
			assertTrue("Weather: compact=$compactWeather, large=${weather.textSize}, maximum=$maximum, width=${weather.width}, height=${weather.height}", weather.textSize > compactWeather && weather.textSize <= maximum + 1)

			val headerHeight = weather.height
			resize(320, 360)
			assertTrue("Header grew after reaching its maximum text size", weather.height <= headerHeight + 1)
			assertTrue("Date did not reach 22sp", date.textSize >= maximum - 1)
			assertTrue("Weather did not reach 22sp", weather.textSize >= maximum - 1)

			val sharedWidth = date.width
			resize(320, 180, showWeather = false)
			assertTrue(date.width > sharedWidth)
		}
	}

	@Test
	fun minimumHeightFitsHeaderAndTimeAtDoubleFontScale() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val base = instrumentation.targetContext
		val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { fontScale = 2f })

		instrumentation.runOnMainSync {
			val root = RemoteViews(context.packageName, clockWidgetLayout(64)).apply(context, FrameLayout(context))
			val date = root.findViewById<TextClock>(R.id.clock_date)
			val weather = root.findViewById<TextView>(R.id.clock_weather)
			val time = root.findViewById<TextClock>(R.id.clock_time)
			date.text = "Wed, Sep 30"
			weather.text = "☀ −18°"
			weather.visibility = View.VISIBLE
			time.text = "23:58"
			val density = context.resources.displayMetrics.density
			val width = (260 * density).toInt()
			val height = (64 * density).toInt()
			root.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
			root.layout(0, 0, width, height)

			for (label in listOf(date, weather, time)) {
				assertTrue(label.resources.configuration.fontScale == 2f)
				assertTrue("${label.text}: ${label.layout.height}px line in ${label.height}px", label.layout.height <= label.height + 1)
				assertTrue(label.paint.measureText(label.text.toString()) <= label.width + 1)
			}
		}
	}

	@Test
	fun narrowWidgetKeepsCompleteWeatherAtDoubleFontScale() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val base = instrumentation.targetContext
		val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { fontScale = 2f })

		instrumentation.runOnMainSync {
			val root = RemoteViews(context.packageName, clockWidgetLayout(64)).apply(context, FrameLayout(context))
			val date = root.findViewById<TextClock>(R.id.clock_date)
			val weather = root.findViewById<TextView>(R.id.clock_weather)
			date.text = "Wed, Sep 30"
			weather.text = "☀︎ -18°"
			weather.visibility = View.VISIBLE
			val density = context.resources.displayMetrics.density
			val width = (120 * density).toInt()
			val height = (64 * density).toInt()
			root.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
			root.layout(0, 0, width, height)

			assertTrue("Weather text clipped: ${weather.text}", weather.paint.measureText(weather.text.toString()) <= weather.width + 1)
			assertTrue("Weather: textSize=${weather.textSize}, width=${weather.width}, height=${weather.height}, layoutHeight=${weather.layout.height}, lines=${weather.layout.lineCount}, maxHeight=${weather.maxHeight}", weather.layout.height <= weather.height + 1)
			assertTrue("Weather text ellipsized", weather.layout.getEllipsisCount(0) == 0)
			assertTrue("Weather line omits part of the temperature", weather.layout.getLineEnd(0) == weather.text.length)
			assertTrue("Date has no room for an ellipsis", date.width >= date.paint.measureText("…"))
		}
	}

	@Test
	fun tallNarrowWidgetKeepsWeatherAndRecognizableDateAtLargeFontScales() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val base = instrumentation.targetContext

		instrumentation.runOnMainSync {
			for (scale in listOf(1.3f, 2f)) {
				val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { fontScale = scale })
				val views = RemoteViews(context.packageName, clockWidgetLayout(220)).apply {
					setTextViewText(R.id.clock_weather, "☀︎ -18°")
					setViewVisibility(R.id.clock_weather, View.VISIBLE)
				}

				assertNarrowHeader(views, context)
			}
		}
	}

	@Test
	fun publishedWidgetAdaptsWhenHostFontScaleChanges() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val base = instrumentation.targetContext
		val publisher = base.createConfigurationContext(Configuration(base.resources.configuration).apply { fontScale = 1f })
		val host = base.createConfigurationContext(Configuration(base.resources.configuration).apply { fontScale = 2f })

		instrumentation.runOnMainSync {
			val views = RemoteViews(publisher.packageName, clockWidgetLayout(64)).apply {
				setTextViewText(R.id.clock_weather, "☀︎ -18°")
				setViewVisibility(R.id.clock_weather, View.VISIBLE)
			}

			assertNarrowHeader(views, publisher, 260, 64)
			assertNarrowHeader(views, host, 260, 64)
		}
	}

	private fun assertNarrowHeader(views: RemoteViews, context: Context, widthDp: Int = 120, heightDp: Int = 220) {
		val root = views.apply(context, FrameLayout(context))
		val date = root.findViewById<TextClock>(R.id.clock_date)
		val weather = root.findViewById<TextView>(R.id.clock_weather)
		val time = root.findViewById<TextClock>(R.id.clock_time)
		date.text = "Wed, Sep 30"
		time.text = "23:58"
		val density = context.resources.displayMetrics.density
		val width = (widthDp * density).toInt()
		val height = (heightDp * density).toInt()
		root.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
		root.layout(0, 0, width, height)

		assertTrue("Host font scale was not applied", weather.resources.configuration.fontScale == context.resources.configuration.fontScale)
		assertTrue("Weather text changed: ${weather.text}", weather.text.toString() == "☀︎ -18°")
		assertTrue("Weather text clipped: ${weather.text}", weather.paint.measureText(weather.text.toString()) <= weather.width + 1)
		assertTrue("Weather line clipped vertically", weather.layout.height <= weather.height + 1)
		assertTrue("Weather text ellipsized", weather.layout.getEllipsisCount(0) == 0)
		assertTrue("Weather line omits part of the temperature", weather.layout.getLineEnd(0) == weather.text.length)
		assertTrue("Date line clipped vertically", date.layout.height <= date.height + 1)
		assertTrue("Time line clipped vertically", time.layout.height <= time.height + 1)
		assertTrue("Time text clipped horizontally", time.paint.measureText(time.text.toString()) <= time.width + 1)
		val visibleEnd = if (date.layout.getEllipsisCount(0) > 0) {
			date.layout.getEllipsisStart(0)
		} else {
			date.layout.getLineVisibleEnd(0)
		}

		assertTrue("Date has no recognizable visible characters", date.text.take(visibleEnd).any { it.isLetterOrDigit() })
	}
}
