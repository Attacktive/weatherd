package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase

@RunWith(AndroidJUnit4::class)
class AlpineSummitRenderingTest {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	private val renderer = SceneRenderer(context.resources, epochDay = 20_000L)
	private val day = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		backdropScene = BackdropScene.ALPINE_SUMMIT,
		sunVisible = false,
		moonVisible = false,
		distantAircraftEnabled = false,
		birdFlockSize = BirdFlockSize.OFF
	)

	@Test
	fun summitPreservesPeakAndLiveSkyAcrossAspectRatios() {
		renderer.prewarmSceneryTexture(BackdropScene.ALPINE_SUMMIT)
		for ((width, height) in listOf(360 to 780, 780 to 360, 720 to 780)) {
			val summit = render(width, height, day)
			val sky = render(width, height, day.copy(backdropScene = BackdropScene.NONE))
			try {
				assertEquals("Live sky must remain unobstructed near the top at $width × $height", sky.getPixel(width / 2, height / 8), summit.getPixel(width / 2, height / 8))
				for (x in listOf(width / 8, width / 2, width * 7 / 8)) {
					assertNotEquals("Mountain base must reach the bottom across $width × $height", sky.getPixel(x, height - 2), summit.getPixel(x, height - 2))
				}

				val layout = alpineSummitLayout(width.toFloat(), height.toFloat(), ALPINE_SUMMIT_SOURCE_WIDTH, ALPINE_SUMMIT_SOURCE_HEIGHT)
				val peakY = (layout.top + layout.height * 0.08f).toInt().coerceIn(0, height - 1)
				assertNotEquals("Summit peak must remain visible at $width × $height", sky.getPixel(width / 2, peakY), summit.getPixel(width / 2, peakY))
			} finally {
				summit.recycle()
				sky.recycle()
			}
		}
	}

	@Test
	fun mountainRespondsToDayPhaseAlpenglowAndWeatherContinuously() {
		renderer.prewarmSceneryTexture(BackdropScene.ALPINE_SUMMIT)
		val daylight = foreground(day)
		val night = foreground(day.copy(dayPhase = DayPhase.NIGHT))
		val overcast = foreground(day.copy(cloudiness = 1f, thunder = true))
		val dawnStart = foreground(day.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0f))
		val dawnEnd = foreground(day.copy(dayPhase = DayPhase.DAWN, celestialProgress = 1f))
		val duskStart = foreground(day.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0f))
		val dawnLowSun = foreground(day.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.5f))
		val duskLowSun = foreground(day.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.5f))
		val duskEnd = foreground(day.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f))
		try {
			val x = 180
			val y = 660
			assertTrue("Night must darken the mountain", luminance(night.getPixel(x, y)) < luminance(daylight.getPixel(x, y)))
			assertNotEquals("Storm light must change the mountain", daylight.getPixel(x, y), overcast.getPixel(x, y))
			assertTrue("Dawn must start at night lighting", channelDifference(night.getPixel(x, y), dawnStart.getPixel(x, y)) <= 1)
			assertTrue("Dusk must end at night lighting", channelDifference(night.getPixel(x, y), duskEnd.getPixel(x, y)) <= 1)
			assertTrue("Dawn must finish at daylight lighting", channelDifference(daylight.getPixel(x, y), dawnEnd.getPixel(x, y)) <= 1)
			assertTrue("Dusk must start at daylight lighting", channelDifference(daylight.getPixel(x, y), duskStart.getPixel(x, y)) <= 1)

			for ((phase, lowSun) in listOf("Dawn" to dawnLowSun, "Dusk" to duskLowSun)) {
				var warmthGain = 0L
				var opaquePixels = 0
				for (sampleY in 540 until 760) {
					for (sampleX in 40 until 320) {
						val clear = daylight.getPixel(sampleX, sampleY)
						val warm = lowSun.getPixel(sampleX, sampleY)
						if (Color.alpha(clear) == 255 && Color.alpha(warm) == 255) {
							warmthGain += (Color.red(warm) - Color.blue(warm)) - (Color.red(clear) - Color.blue(clear))
							opaquePixels++
						}
					}
				}

				assertTrue("$phase must retain opaque mountain pixels", opaquePixels > 0)
				assertTrue("$phase alpenglow must warm snow highlights toward red relative to blue", warmthGain > 0)
			}
		} finally {
			listOf(daylight, night, overcast, dawnStart, duskEnd, dawnEnd, duskStart, dawnLowSun, duskLowSun).forEach { it.recycle() }
		}
	}

	@Test
	fun clearDayMistMovesAcrossTheFaceWithoutVeilingThePeak() {
		val layer = AlpineSummitLayer(context.resources)
		layer.prewarm()
		val first = createBitmap(360, 780)
		val later = createBitmap(360, 780)
		try {
			layer.draw(Canvas(first), 360f, 780f, day, 0f)
			layer.draw(Canvas(later), 360f, 780f, day, 12f)
			var movingPixels = 0
			for (y in 520 until 594) {
				for (x in 145 until 230) {
					if (abs(luminance(first.getPixel(x, y)) - luminance(later.getPixel(x, y))) > 5) {
						movingPixels++
					}
				}
			}

			assertTrue("Clear weather should still show drifting vapor on the central face", movingPixels > 200)

			for (y in 410 until 490) {
				for (x in 0 until 360) {
					assertEquals(first.getPixel(x, y), later.getPixel(x, y))
				}
			}

			later.eraseColor(Color.TRANSPARENT)
			layer.draw(Canvas(later), 360f, 780f, day, 0f)
			assertTrue("The same animation time must reproduce the same mist", first.sameAs(later))
		} finally {
			first.recycle()
			later.recycle()
		}
	}

	@Test
	fun lowCloudsIntroduceDriftingFlankMist() {
		renderer.prewarmSceneryTexture(BackdropScene.ALPINE_SUMMIT)
		val layer = AlpineSummitLayer(context.resources)
		val clear = createBitmap(360, 780)
		val cloudy = createBitmap(360, 780)
		val cloudyLater = createBitmap(360, 780)
		try {
			layer.draw(Canvas(clear), 360f, 780f, day, 0f)
			val lowCloudParams = day.copy(cloudiness = 0.85f, cloudLayers = SceneCloudLayers(low = 0.85f, mid = 0f, high = 0f))
			layer.draw(Canvas(cloudy), 360f, 780f, lowCloudParams, 0f)
			layer.draw(Canvas(cloudyLater), 360f, 780f, lowCloudParams, 40f)

			var mistDiff = 0
			var driftDiff = 0
			for (y in 590 until 720) {
				for (x in 40 until 320) {
					if (cloudy.getPixel(x, y) != clear.getPixel(x, y)) {
						mistDiff++
					}

					if (y >= 635 && cloudyLater.getPixel(x, y) != cloudy.getPixel(x, y)) {
						driftDiff++
					}
				}
			}

			assertTrue("Low clouds should veil the mountain flanks with mist", mistDiff > 100)
			assertTrue("Flank mist should drift gently over time", driftDiff > 100)
		} finally {
			clear.recycle()
			cloudy.recycle()
			cloudyLater.recycle()
		}
	}

	@Test
	fun raisingSummitSpreadsTheExtensionAboveTheSnowfield() {
		val layer = AlpineSummitLayer(context.resources)
		layer.prewarm()
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			val lift = height * 0.15f
			val original = createBitmap(width, height)
			val raised = createBitmap(width, height)
			try {
				layer.draw(Canvas(original), width.toFloat(), height.toFloat(), day, 0f)
				val canvas = Canvas(raised)
				canvas.translate(0f, -lift)
				layer.draw(canvas, width.toFloat(), height.toFloat(), day.copy(sceneryVerticalOffset = 0.15f), 0f)

				val peak = width / 2
				assertEquals(lift, (original.ridgeAt(peak) - raised.ridgeAt(peak)).toFloat(), 1f)

				for (x in listOf(4, width - 5)) {
					val shift = original.ridgeAt(x) - raised.ridgeAt(x)
					assertTrue("The shoulders must rise less than the peak at x=$x on $width × $height", shift > 0 && shift < lift * 0.9f)
					assertEquals(255, Color.alpha(raised.getPixel(x, height - 1)))
				}
			} finally {
				original.recycle()
				raised.recycle()
			}
		}
	}

	private fun Bitmap.ridgeAt(x: Int) = (0 until height).first { Color.alpha(getPixel(x, it)) >= 240 }

	@Test
	fun verticalOffsetLiftsMountainWithoutExposingBottomGap() {
		renderer.prewarmSceneryTexture(BackdropScene.ALPINE_SUMMIT)
		val lifted = render(360, 780, day.copy(sceneryVerticalOffset = 0.15f))
		val sky = render(360, 780, day.copy(backdropScene = BackdropScene.NONE))
		try {
			for (x in listOf(45, 180, 315)) {
				assertNotEquals("Lifted mountain must stay grounded at the bottom edge", sky.getPixel(x, 778), lifted.getPixel(x, 778))
			}
		} finally {
			lifted.recycle()
			sky.recycle()
		}
	}

	private fun render(width: Int, height: Int, params: SceneParams): Bitmap {
		val bitmap = createBitmap(width, height)
		renderer.render(Canvas(bitmap), width, height, params, timeSeconds = 0f)
		return bitmap
	}

	private fun foreground(params: SceneParams): Bitmap {
		val bitmap = createBitmap(360, 780)
		renderer.renderForeground(Canvas(bitmap), 360, 780, params, timeSeconds = 0f, includeOverlayLabels = false)
		return bitmap
	}

	private fun luminance(color: Int) = 0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)

	private fun channelDifference(first: Int, second: Int) = maxOf(
		abs(Color.red(first) - Color.red(second)),
		abs(Color.green(first) - Color.green(second)),
		abs(Color.blue(first) - Color.blue(second))
	)
}
