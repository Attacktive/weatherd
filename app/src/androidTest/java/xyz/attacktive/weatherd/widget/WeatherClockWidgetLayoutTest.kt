package xyz.attacktive.weatherd.widget

import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextClock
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
			val views = RemoteViews(context.packageName, R.layout.widget_weather_clock)
			val root = views.apply(context, FrameLayout(context))
			val time = root.findViewById<TextClock>(R.id.clock_time)
			time.text = "23:58"
			root.findViewById<android.widget.TextView>(R.id.clock_weather).text = "☀ −18°"
			val density = context.resources.displayMetrics.density
			for ((width, height) in listOf(230 to 110, 120 to 220, 260 to 64)) {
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
}
