package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

@RunWith(AndroidJUnit4::class)
class BirdRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

	@Test
	fun selectedFlockSizesDrawDistinctBirdsInPortraitAndLandscape() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			for ((size, expected) in listOf(BirdFlockSize.SMALL to 3..5, BirdFlockSize.MEDIUM to 6..8, BirdFlockSize.LARGE to 9..12)) {
				val count = birdSilhouettes(clearParams().copy(birdFlockSize = size), 11f, width, height)
				assertTrue("$size must draw $expected complete birds at ${width}x$height, got $count", count in expected)
			}
		}
	}

	@Test
	fun flocksPassBelowTheLowSunInPortraitAndLandscape() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			for (phase in listOf(DayPhase.DAWN, DayPhase.DUSK)) {
				val params = clearParams().copy(sunVisible = true, birdFlockSize = BirdFlockSize.SMALL, dayPhase = phase, celestialProgress = 0.5f)
				val actual = render(params, 11f, width, height)
				val control = render(params.copy(birdFlockSize = BirdFlockSize.OFF), 11f, width, height)
				val sunBottom = (height * 0.42f + minOf(width, height) * 0.108f).toInt()
				var above = 0
				var below = 0
				for (x in 0 until width) {
					for (y in 0 until height) {
						if (actual.getPixel(x, y) != control.getPixel(x, y)) {
							if (y <= sunBottom) {
								above++
							} else {
								below++
							}
						}
					}
				}

				actual.recycle()
				control.recycle()
				assertEquals("Birds must clear the low sun in $phase at ${width}x$height", 0, above)
				assertTrue("Birds must remain visible below the sun in $phase at ${width}x$height", below > 0)
			}
		}
	}

	@Test
	fun flockStaysAboveSunWhenThereIsNoRoomBelowIt() {
		val params = clearParams().copy(sunVisible = true, birdFlockSize = BirdFlockSize.LARGE, celestialProgress = 0f, sunVerticalOffset = 0.62f)
		val actual = render(params, 11f, 360, 780)
		val control = render(params.copy(birdFlockSize = BirdFlockSize.OFF), 11f, 360, 780)

		try {
			assertTrue((0 until 360).any { x -> (0 until 390).any { y -> actual.getPixel(x, y) != control.getPixel(x, y) } })
			assertTrue((0 until 360).all { x -> (390 until 780).all { y -> actual.getPixel(x, y) == control.getPixel(x, y) } })
		} finally {
			actual.recycle()
			control.recycle()
		}
	}

	@Test
	fun flocksKeepTheirRouteAcrossTheLowSunCutoffUntilTheNextCrossing() {
		for (phase in listOf(DayPhase.DAWN, DayPhase.DUSK)) {
			val renderer = SceneRenderer(resources)
			val params = clearParams().copy(sunVisible = true, birdFlockSize = BirdFlockSize.LARGE, dayPhase = phase, sunVerticalOffset = 0.406f)
			val before = params.copy(celestialProgress = 0.49f)
			val after = params.copy(celestialProgress = 0.51f)
			val startsHigh = phase == DayPhase.DAWN
			assertEquals(startsHigh, flockInUpperHalf(renderer, before, 10f))
			assertEquals(startsHigh, flockInUpperHalf(renderer, after, 11f))
			assertEquals(!startsHigh, flockInUpperHalf(renderer, after, 41f))
		}
	}

	private fun flockInUpperHalf(renderer: SceneRenderer, params: SceneParams, time: Float): Boolean {
		val actual = createBitmap(360, 780)
		val control = render(params.copy(birdFlockSize = BirdFlockSize.OFF), time, 360, 780)

		try {
			renderer.renderForeground(Canvas(actual), 360, 780, params, time)
			val firstBirdRow = (0 until 780).first { y -> (0 until 360).any { x -> actual.getPixel(x, y) != control.getPixel(x, y) } }

			return firstBirdRow < 390
		} finally {
			actual.recycle()
			control.recycle()
		}
	}

	@Test
	fun birdsAvoidTheDiscDuringTheDaylightTransition() {
		val width = 360
		val height = 780
		val params = clearParams().copy(sunVisible = true, birdFlockSize = BirdFlockSize.LARGE, celestialProgress = 0.092f)
		val sunY = height * celestialYFraction(params, width.toFloat(), height.toFloat())
		var crossings = 0
		var discPixels = 0
		for (time in 5..16) {
			val actual = render(params, time.toFloat(), width, height)
			val control = render(params.copy(birdFlockSize = BirdFlockSize.OFF), time.toFloat(), width, height)
			for (x in 230..288) {
				for (y in 100..300) {
					if (actual.getPixel(x, y) != control.getPixel(x, y)) {
						crossings++
						val dx = x - 259
						val dy = y - sunY
						if (dx * dx + dy * dy < 28 * 28) {
							discPixels++
						}
					}
				}
			}

			actual.recycle()
			control.recycle()
		}

		assertTrue("Birds must cross the sun's horizontal position", crossings > 0)
		assertEquals("Birds must not cross the visible solar disc", 0, discPixels)
	}

	@Test
	fun fadedDuskUsesTheSameFlightAsAHiddenSun() {
		val params = clearParams().copy(sunVisible = true, birdFlockSize = BirdFlockSize.LARGE, dayPhase = DayPhase.DUSK, celestialProgress = 0.95f)
		val actual = render(params, 11f, 360, 780)
		val hidden = render(params.copy(sunVisible = false), 11f, 360, 780)
		assertTrue("A faded sun must not alter the flock's flight", actual.sameAs(hidden))
		actual.recycle()
		hidden.recycle()
	}

	@Test
	fun configuredCrossingsFinishOffscreenAndRepeatAfterTheQuietGap() {
		val params = clearParams().copy(birdFlockSize = BirdFlockSize.LARGE)
		assertTrue(birdSilhouettes(params, 11f) in 9..12)
		assertEquals("The full flock must have left the viewport before its crossing ends", 0, birdSilhouettes(params, 22f))
		assertEquals(0, birdSilhouettes(params, 29.99f))
		assertTrue(birdSilhouettes(params, 41f) in 9..12)
		assertEquals(0, birdSilhouettes(params.copy(birdAppearanceInterval = BirdAppearanceInterval.MINUTES_5), 41f))
	}

	@Test
	fun birdControlsDoNotOverrideNightFogRainOrOpaqueClouds() {
		val clear = clearParams()
		val hiddenScenes = listOf(
			clear.copy(birdFlockSize = BirdFlockSize.OFF),
			clear.copy(dayPhase = DayPhase.NIGHT),
			clear.copy(fogDensity = 0.4f),
			clear.copy(precipitation = Precipitation(PrecipitationKind.RAIN, severity = 0.5f, observed = 0.5f)),
			clear.copy(cloudiness = 0.55f)
		)

		for (params in hiddenScenes) {
			assertEquals("Bird preferences must respect scene eligibility: $params", 0, birdSilhouettes(params, 11f))
		}
	}

	private fun birdSilhouettes(params: SceneParams, timeSeconds: Float, width: Int = 360, height: Int = 780): Int {
		val actual = render(params, timeSeconds, width, height)
		val control = render(params.copy(birdFlockSize = BirdFlockSize.OFF), timeSeconds, width, height)
		var silhouettes = 0
		var previousColumnChanged = false
		for (x in 0 until width) {
			var changed = false
			for (y in 0 until height) {
				if (actual.getPixel(x, y) != control.getPixel(x, y)) {
					changed = true
					break
				}
			}

			if (changed && !previousColumnChanged) {
				silhouettes++
			}

			previousColumnChanged = changed
		}

		actual.recycle()
		control.recycle()

		return silhouettes
	}

	private fun render(params: SceneParams, timeSeconds: Float, width: Int, height: Int): Bitmap {
		val bitmap = createBitmap(width, height)
		SceneRenderer(resources).renderForeground(Canvas(bitmap), width, height, params, timeSeconds)

		return bitmap
	}

	private fun clearParams() = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		sunVisible = false,
		moonVisible = false,
		distantAircraftEnabled = false,
		birdAppearanceInterval = BirdAppearanceInterval.SECONDS_30
	)
}
