package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.roundToInt
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle

@RunWith(AndroidJUnit4::class)
class DistantAircraftRenderingTest {
	@Test
	fun aircraftAndContrailLifecycle() {
		val params = fairWeatherParams()
		val passStart = findPassStart()
		val layer = DistantAircraftLayer()

		val aircraftAndTrail = renderAircraft(layer, params, passStart + 30f)
		assertTrue(nonTransparentPixelCount(aircraftAndTrail) > 0)
		aircraftAndTrail.recycle()

		val trailOnly = renderAircraft(layer, params, passStart + 65f)
		assertTrue(nonTransparentPixelCount(trailOnly) > 0)
		trailOnly.recycle()

		val expired = renderAircraft(layer, params, passStart + 80f)
		assertEquals(0, nonTransparentPixelCount(expired))
		expired.recycle()

		val disabled = renderAircraft(layer, params.copy(distantAircraftEnabled = false), passStart + 30f)
		assertEquals(0, nonTransparentPixelCount(disabled))
		disabled.recycle()
	}

	@Test
	fun trailsOnlyBrightensTheDuskTrailHeadAndSoftensTheAgedCore() {
		val dusk = fairWeatherParams().copy(dayPhase = DayPhase.DUSK)
		val time = findPassStart() + 30f
		val frame = DistantAircraftFrame()
		assertTrue(frame.sample(WIDTH.toFloat(), HEIGHT.toFloat(), time))

		val layer = DistantAircraftLayer()
		val classic = renderAircraft(layer, dusk, time)
		val trails = renderAircraft(layer, dusk.copy(contrailStyle = ContrailStyle.TRAILS_ONLY), time)

		try {
			assertTrue(trailCoreAlpha(trails, frame, 0.75f) > trailCoreAlpha(classic, frame, 0.75f) + 15)
			assertTrue(trailCoreAlpha(trails, frame, 0.25f) < trailCoreAlpha(classic, frame, 0.25f))
		} finally {
			classic.recycle()
			trails.recycle()
		}
	}

	@Test
	fun trailsOnlyKeepsTheTrailButHidesThePlaneInEveryNonNightPhase() {
		val time = findPassStart() + 30f
		val frame = DistantAircraftFrame()
		assertTrue(frame.sample(WIDTH.toFloat(), HEIGHT.toFloat(), time))

		val aheadX = (frame.planeX + frame.directionX * frame.bodyLength).roundToInt()
		val aheadY = (frame.planeY + frame.directionY * frame.bodyLength).roundToInt()
		val layer = DistantAircraftLayer()
		for (phase in listOf(DayPhase.DAWN, DayPhase.DAY, DayPhase.DUSK)) {
			val params = fairWeatherParams().copy(dayPhase = phase)
			val classic = renderAircraft(layer, params, time)
			val trails = renderAircraft(layer, params.copy(contrailStyle = ContrailStyle.TRAILS_ONLY), time)
			try {
				assertTrue("Classic shows the body in $phase", alphaNear(classic, aheadX, aheadY) > 0)
				assertTrue("Trails only leaves a trail in $phase", trailCoreAlpha(trails, frame, 0.75f) > 0)
				assertEquals("Trails only hides the body in $phase", 0, alphaNear(trails, aheadX, aheadY))
			} finally {
				classic.recycle()
				trails.recycle()
			}
		}
	}

	@Test
	fun trailsOnlyDuskTrailBrightensWithoutStepsAndFeathersAtTheTip() {
		val width = 1272
		val height = 2768
		val time = 11411.265f
		val frame = DistantAircraftFrame()
		assertTrue(frame.sample(width.toFloat(), height.toFloat(), time))

		val params = fairWeatherParams().copy(dayPhase = DayPhase.DUSK, contrailStyle = ContrailStyle.TRAILS_ONLY)
		val trail = renderAircraft(DistantAircraftLayer(), params, time, width, height)
		try {
			val brightness = (50..95).map { trailCoreAlpha(trail, frame, it / 100f) }
			val largestJump = brightness.zipWithNext { before, after -> abs(after - before) }.max()
			val tipAlpha = (980..995 step 5).map { trailCoreAlpha(trail, frame, it / 1000f) }
			val tipPeak = brightness.last()
			val intermediateAlpha = tipPeak / 5..4 * tipPeak / 5

			assertTrue("The dusk trail must brighten continuously; largest alpha jump: $largestJump", largestJump <= 10)
			assertTrue("The tip must stay brighter than the trailing plume", tipPeak > brightness.first() + 70)
			assertTrue("The tip must fade through intermediate alpha levels: $tipAlpha", tipAlpha.filter { it in intermediateAlpha }.distinct().size >= 2)
			assertTrue("The tip must feather before the trail ends", tipAlpha.last() < tipPeak / 2)
		} finally {
			trail.recycle()
		}
	}

	@Test
	fun trailsOnlyWidensTheTrailPerpendicularToItsPath() {
		val width = 1080
		val height = 1920
		val time = findPassStart() + 30f
		val frame = DistantAircraftFrame()
		assertTrue(frame.sample(width.toFloat(), height.toFloat(), time))

		val x = frame.trailStartX + (frame.trailEndX - frame.trailStartX) * 0.6875f
		val y = frame.trailStartY + (frame.trailEndY - frame.trailStartY) * 0.6875f
		val layer = DistantAircraftLayer()
		fun paintedWidth(bitmap: Bitmap) = (-16..16).count { offset ->
			val sampleX = (x - frame.directionY * offset).roundToInt()
			val sampleY = (y + frame.directionX * offset).roundToInt()
			Color.alpha(bitmap.getPixel(sampleX, sampleY)) >= 4
		}

		for (phase in listOf(DayPhase.DAWN, DayPhase.DAY)) {
			val params = fairWeatherParams().copy(dayPhase = phase)
			val classic = renderAircraft(layer, params, time, width, height)
			val trails = renderAircraft(layer, params.copy(contrailStyle = ContrailStyle.TRAILS_ONLY), time, width, height)
			try {
				val classicWidth = paintedWidth(classic)
				val trailsWidth = paintedWidth(trails)
				assertTrue("Expected a roughly fourfold $phase trail width: Classic=$classicWidth, Trails only=$trailsWidth", trailsWidth.toFloat() / classicWidth in 3.5f..4.8f)
			} finally {
				classic.recycle()
				trails.recycle()
			}
		}
	}

	@Test
	fun trailsOnlyDoesNotDrawANightFlyby() {
		val params = fairWeatherParams().copy(dayPhase = DayPhase.NIGHT, contrailStyle = ContrailStyle.TRAILS_ONLY)
		val layer = DistantAircraftLayer()
		val passStart = findPassStart()
		val inFlight = renderAircraft(layer, params, passStart + 30f)
		val afterExit = renderAircraft(layer, params, passStart + 65f)
		try {
			assertEquals("No aircraft or lights during a night flight", 0, nonTransparentPixelCount(inFlight))
			assertEquals("No lingering night contrail", 0, nonTransparentPixelCount(afterExit))
		} finally {
			inFlight.recycle()
			afterExit.recycle()
		}
	}

	@Test
	fun nightAircraftHasNavigationLightsWithoutALingeringContrail() {
		val params = fairWeatherParams().copy(dayPhase = DayPhase.NIGHT)
		val layer = DistantAircraftLayer()
		val passStart = findPassStart()
		val aircraft = renderAircraft(layer, params, passStart + 30f)
		val trailOnly = renderAircraft(layer, params, passStart + 65f)
		val disabled = renderAircraft(layer, params.copy(distantAircraftEnabled = false), passStart + 30f)

		try {
			val pixels = IntArray(WIDTH * HEIGHT)
			aircraft.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)

			assertTrue("A night aircraft must carry a red navigation light", pixels.any { Color.alpha(it) > 100 && Color.red(it) > Color.green(it) * 2 })
			assertTrue("A night aircraft must carry a green navigation light", pixels.any { Color.alpha(it) > 100 && Color.green(it) > Color.red(it) * 2 })
			assertTrue("A night aircraft must carry a white tail light", pixels.any { Color.alpha(it) > 100 && Color.red(it) > 200 && Color.green(it) > 200 && Color.blue(it) > 200 })
			assertEquals("Night flights must not leave a bright contrail", 0, nonTransparentPixelCount(trailOnly))
			assertEquals("Disabling aircraft must also remove their lights", 0, nonTransparentPixelCount(disabled))
		} finally {
			aircraft.recycle()
			trailOnly.recycle()
			disabled.recycle()
		}
	}

	@Test
	fun navigationLightsFollowBothFlightDirectionsAndStrobesRemainVisibleAtFiveFps() {
		val params = fairWeatherParams().copy(dayPhase = DayPhase.NIGHT)
		val frame = DistantAircraftFrame()
		val layer = DistantAircraftLayer()
		val directions = mutableSetOf<Boolean>()

		for (slot in 0 until 120) {
			frame.sample(WIDTH.toFloat(), HEIGHT.toFloat(), slot * 180f + 90f)

			val time = frame.passStartSeconds + 30f
			frame.sample(WIDTH.toFloat(), HEIGHT.toFloat(), time)

			if (!directions.add(frame.directionX > 0f)) {
				continue
			}

			val aircraft = renderAircraft(layer, params, time)
			try {
				val pixels = IntArray(WIDTH * HEIGHT)
				aircraft.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)

				val red = pixels.indices.filter { Color.alpha(pixels[it]) > 100 && Color.red(pixels[it]) > Color.green(pixels[it]) * 2 }

				val green = pixels.indices.filter { Color.alpha(pixels[it]) > 100 && Color.green(pixels[it]) > Color.red(pixels[it]) * 2 }

				val portOffsets = red.map { pixel ->
					(pixel % WIDTH + 0.5f - frame.planeX) * frame.directionY - (pixel / WIDTH + 0.5f - frame.planeY) * frame.directionX
				}

				val starboardOffsets = green.map { pixel ->
					(pixel % WIDTH + 0.5f - frame.planeX) * frame.directionY - (pixel / WIDTH + 0.5f - frame.planeY) * frame.directionX
				}

				assertTrue("Red navigation light must stay to port of the travel direction", portOffsets.isNotEmpty() && portOffsets.all { it > 0f })
				assertTrue("Green navigation light must stay to starboard of the travel direction", starboardOffsets.isNotEmpty() && starboardOffsets.all { it < 0f })

				for (pixel in red + green) {
					assertTrue("Navigation lights must travel with the aircraft", abs(pixel % WIDTH - frame.planeX) < WIDTH * 0.05f && abs(pixel / WIDTH - frame.planeY) < HEIGHT * 0.02f)
					assertTrue("Wing lights must mirror with the aircraft's heading", (pixel % WIDTH - frame.planeX) * frame.directionX < 0f)
				}
			} finally {
				aircraft.recycle()
			}

			val whiteStrengths = (0..9).map { step ->
				val bitmap = renderAircraft(layer, params, time + step * 0.2f)
				try {
					val pixels = IntArray(WIDTH * HEIGHT)

					bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)

					pixels.sumOf { pixel ->
						if (Color.red(pixel) > 200 && Color.green(pixel) > 200 && Color.blue(pixel) > 200) {
							Color.alpha(pixel)
						} else {
							0
						}
					}
				} finally {
					bitmap.recycle()
				}
			}

			assertTrue("A strobe must visibly brighten the steady tail light at five frames per second: $whiteStrengths", whiteStrengths.max() > whiteStrengths.min() * 1.5f)
			if (directions.size == 2) {
				return
			}
		}

		error("Both aircraft headings must be exercised")
	}

	@Test
	fun aircraftCrossesInFrontOfEverySunDiscInBothOrientations() {
		val params = fairWeatherParams().copy(
			celestialProgress = 0.15f,
			sunColorPreset = SunColorPreset.WHITE,
			lensFlareEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val renderer = sceneRenderer()
		for ((width, height) in listOf(WIDTH to HEIGHT, HEIGHT to WIDTH)) {
			val time = findSolarTransit(width, height)
			val frame = DistantAircraftFrame()
			frame.sample(width.toFloat(), height.toFloat(), time)

			val x = frame.planeX.roundToInt()
			val y = frame.planeY.roundToInt()

			for (style in SunStyle.entries.filterNot { it == SunStyle.EDGE_RAYS }) {
				renderer.prewarmSunTexture(style, params.sunColorPreset, params.dayPhase)
				val styled = params.copy(sunStyle = style)
				val withoutAircraft = renderScene(renderer, styled.copy(distantAircraftEnabled = false), time, width, height)
				val withAircraft = renderScene(renderer, styled, time, width, height)

				try {
					val solarPixel = withoutAircraft.getPixel(x, y)
					val transitPixel = withAircraft.getPixel(x, y)

					assertTrue("The transit fixture must cross the bright $style solar disc", Color.red(solarPixel) > 230)
					assertTrue("The aircraft must remain visible in front of the $style sun at ${width}x$height", Color.red(solarPixel) - Color.red(transitPixel) > 15)
				} finally {
					withoutAircraft.recycle()
					withAircraft.recycle()
				}
			}
		}
	}

	@Test
	fun denseCloudsStillOccludeAircraft() {
		val params = fairWeatherParams().copy(
			cloudiness = 0.5f,
			cloudSizeScale = 1.5f,
			sunVisible = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val renderer = sceneRenderer()
		val frame = DistantAircraftFrame()
		var maxCloudAlpha = 0
		for (time in 0 until 21_600 step 5) {
			if (!frame.sample(WIDTH.toFloat(), HEIGHT.toFloat(), time.toFloat()) || frame.planeOpacity < 1f) {
				continue
			}

			val x = frame.planeX.roundToInt()
			val y = frame.planeY.roundToInt()
			if (x !in 0 until WIDTH || y !in 0 until HEIGHT) {
				continue
			}

			val clouds = renderScene(renderer, params.copy(distantAircraftEnabled = false), time.toFloat())
			try {
				maxCloudAlpha = maxOf(maxCloudAlpha, Color.alpha(clouds.getPixel(x, y)))
				if (Color.alpha(clouds.getPixel(x, y)) < 240) {
					continue
				}

				val scene = renderScene(renderer, params, time.toFloat())
				try {
					val cloudPixel = clouds.getPixel(x, y)
					val occludedPixel = scene.getPixel(x, y)
					DistantAircraftLayer().draw(Canvas(clouds), WIDTH.toFloat(), HEIGHT.toFloat(), params, time.toFloat())

					val exposedPixel = clouds.getPixel(x, y)
					val exposedContrast = colorDistance(cloudPixel, exposedPixel)
					if (exposedContrast <= 20) {
						continue
					}

					assertTrue("A dense cloud must cover the aircraft rather than leave it painted on top", colorDistance(cloudPixel, occludedPixel) < exposedContrast / 4)
				} finally {
					scene.recycle()
				}

				return
			} finally {
				clouds.recycle()
			}
		}

		error("No dense cloud crossing found in one scene-clock period; maximum cloud alpha was $maxCloudAlpha")
	}

	private fun sceneRenderer() = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources, epochDay = 20_000L).apply {
		prewarmCloudTextures()
	}

	private fun renderScene(renderer: SceneRenderer, params: SceneParams, timeSeconds: Float, width: Int = WIDTH, height: Int = HEIGHT): Bitmap {
		val bitmap = createBitmap(width, height)
		renderer.renderForeground(Canvas(bitmap), width, height, params, timeSeconds)

		return bitmap
	}

	private fun findSolarTransit(width: Int, height: Int): Float {
		val frame = DistantAircraftFrame()
		for (step in 0 until 86_400) {
			val time = step * 0.25f

			val hasAircraft = frame.sample(width.toFloat(), height.toFloat(), time)
			val nearSunX = abs(frame.planeX - width * 0.72f) < 1f
			val nearSunY = abs(frame.planeY - height * 0.2141f) < 1f
			if (hasAircraft && nearSunX && nearSunY) {
				return time
			}
		}

		error("No solar transit found in one scene-clock period")
	}

	private fun colorDistance(first: Int, second: Int) =
		abs(Color.red(first) - Color.red(second)) + abs(Color.green(first) - Color.green(second)) + abs(Color.blue(first) - Color.blue(second))

	private fun trailCoreAlpha(bitmap: Bitmap, frame: DistantAircraftFrame, fraction: Float): Int {
		val x = (frame.trailStartX + (frame.trailEndX - frame.trailStartX) * fraction).roundToInt()
		val y = (frame.trailStartY + (frame.trailEndY - frame.trailStartY) * fraction).roundToInt()

		return alphaNear(bitmap, x, y)
	}

	private fun alphaNear(bitmap: Bitmap, x: Int, y: Int) = (y - 1..y + 1).maxOf { row ->
		(x - 1..x + 1).maxOf { column -> Color.alpha(bitmap.getPixel(column, row)) }
	}

	private fun renderAircraft(layer: DistantAircraftLayer, params: SceneParams, timeSeconds: Float, width: Int = WIDTH, height: Int = HEIGHT): Bitmap {
		val bitmap = createBitmap(width, height)
		layer.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, timeSeconds)

		return bitmap
	}

	private fun nonTransparentPixelCount(bitmap: Bitmap): Int {
		val pixels = IntArray(WIDTH * HEIGHT)
		bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)

		return pixels.count { Color.alpha(it) > 0 }
	}

	private fun findPassStart(): Float {
		val frame = DistantAircraftFrame()
		for (slot in 0 until 120) {
			val slotStart = slot * 180f
			for (step in 10..170) {
				if (frame.sample(WIDTH.toFloat(), HEIGHT.toFloat(), slotStart + step)) {
					return frame.passStartSeconds
				}
			}
		}

		error("No active aircraft pass found in one scene-clock period")
	}

	private fun fairWeatherParams() = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f
	)

	private companion object {
		const val WIDTH = 360
		const val HEIGHT = 780
	}
}
