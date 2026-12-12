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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

@RunWith(AndroidJUnit4::class)
class CloudRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

	@Test
	fun partlyCloudyBackdropKeepsClearPhaseSkyUntilTheOvercastDeck() {
		val renderer = SceneRenderer(resources)
		for (phase in listOf(DayPhase.DAY, DayPhase.DAWN, DayPhase.DUSK)) {
			val params = SceneParams(
				dayPhase = phase,
				cloudiness = 0.72f,
				fogDensity = 0f,
				precipitation = null,
				thunder = false,
				windFactor = 0f,
				celestialProgress = 0.5f,
				sunVisible = false
			)

			val clear = createBitmap(WIDTH, HEIGHT)
			val partly = createBitmap(WIDTH, HEIGHT)
			val amplified = createBitmap(WIDTH, HEIGHT)
			val overcast = createBitmap(WIDTH, HEIGHT)

			try {
				renderer.renderBackdrop(Canvas(clear), WIDTH, HEIGHT, params.copy(cloudiness = 0.05f))
				renderer.renderBackdrop(Canvas(partly), WIDTH, HEIGHT, params)
				renderer.renderBackdrop(Canvas(amplified), WIDTH, HEIGHT, params.copy(cloudCountScale = 2f))
				renderer.renderBackdrop(Canvas(overcast), WIDTH, HEIGHT, params.copy(cloudiness = 0.9f))

				assertTrue("$phase partly cloudy must retain the clear sky color between clouds", clear.sameAs(partly))
				assertTrue("$phase Cloud Count must preserve the unobstructed backdrop", clear.sameAs(amplified))
				assertFalse("$phase overcast must still gray the sky", clear.sameAs(overcast))
			} finally {
				clear.recycle()
				partly.recycle()
				amplified.recycle()
				overcast.recycle()
			}
		}
	}

	@Test
	fun cloudCountRetainsBlueGapsInFullyCompositedPartlyCloudyScene() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()

		val params = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.7f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			sunVisible = false,
			moonVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val backdrop = createBitmap(WIDTH, HEIGHT)
		val normal = createBitmap(WIDTH, HEIGHT)
		val amplified = createBitmap(WIDTH, HEIGHT)
		val saturated = createBitmap(WIDTH, HEIGHT)

		try {
			renderer.renderBackdrop(Canvas(backdrop), WIDTH, HEIGHT, params)
			renderer.render(Canvas(normal), WIDTH, HEIGHT, params, TIME_SECONDS)
			renderer.render(Canvas(amplified), WIDTH, HEIGHT, params.copy(cloudCountScale = 2f), TIME_SECONDS)
			renderer.render(Canvas(saturated), WIDTH, HEIGHT, params.copy(cloudiness = 0.75f), TIME_SECONDS)

			val backgroundPixels = IntArray(WIDTH * HEIGHT)
			val normalPixels = IntArray(WIDTH * HEIGHT)
			val amplifiedPixels = IntArray(WIDTH * HEIGHT)
			backdrop.getPixels(backgroundPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
			normal.getPixels(normalPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
			amplified.getPixels(amplifiedPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)

			var normalCloudPixels = 0
			var amplifiedCloudPixels = 0
			var openBluePixels = 0

			for (y in HEIGHT / 10 until HEIGHT / 2) {
				for (x in 0 until WIDTH) {
					val index = y * WIDTH + x
					if (normalPixels[index] != backgroundPixels[index]) {
						normalCloudPixels++
					}

					if (amplifiedPixels[index] != backgroundPixels[index]) {
						amplifiedCloudPixels++
					} else if (Color.blue(backgroundPixels[index]) > Color.red(backgroundPixels[index])) {
						openBluePixels++
					}
				}
			}

			val sampledPixels = WIDTH * (HEIGHT / 2 - HEIGHT / 10)
			assertTrue("The normal partly cloudy sky must have visible clouds", normalCloudPixels > 0)
			assertTrue("Higher Cloud Count must keep substantial cumulus, $normalCloudPixels -> $amplifiedCloudPixels", amplifiedCloudPixels >= normalCloudPixels * 0.7f)
			assertTrue("Higher Cloud Count must leave blue gaps instead of an opaque sheet: $openBluePixels / $sampledPixels", openBluePixels > sampledPixels / 4)
			assertFalse("Cloud Count must change the visible cloud artwork", normal.sameAs(amplified))
			assertTrue("High Cloud Count must retain capped cumulus rather than switching to overcast banks", amplified.sameAs(saturated))
		} finally {
			backdrop.recycle()
			normal.recycle()
			amplified.recycle()
			saturated.recycle()
		}
	}

	@Test
	fun higherFairWeatherCoverAddsUpperCloudsWithoutReplacingTheBaseline() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		val params = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.7f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0f,
			sunVisible = false,
			moonVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val partly = createBitmap(WIDTH, HEIGHT)
		val mostly = createBitmap(WIDTH, HEIGHT)
		try {
			renderer.renderForeground(Canvas(partly), WIDTH, HEIGHT, params, 0f)
			renderer.renderForeground(Canvas(mostly), WIDTH, HEIGHT, params.copy(cloudiness = 0.74f), 0f)
			var addedPixels = 0
			var lostPixels = 0
			for (y in 0 until HEIGHT / 2) {
				for (x in 0 until WIDTH) {
					val before = Color.alpha(partly.getPixel(x, y))
					val after = Color.alpha(mostly.getPixel(x, y))
					if (after > before + 16) {
						addedPixels++
					}

					if (before > after + 16) {
						lostPixels++
					}
				}
			}

			assertTrue("Mostly cloudy must add visible upper formations: $addedPixels", addedPixels > 100)
			assertTrue("The existing partly-cloudy masses must remain: $lostPixels lost", lostPixels < addedPixels / 10)
		} finally {
			partly.recycle()
			mostly.recycle()
		}
	}

	@Test
	fun mostlyClearKeepsOnlyTheSparsePopulationRegardlessOfOpacity() {
		for (opacity in listOf(1f, 2f)) {
			val sparse = renderForeground(0.101f, opacity, SceneCloudLayers(low = 0.101f, mid = 0f, high = 0f))
			val mostlyClear = renderForeground(0.2f, opacity, SceneCloudLayers(low = 0.2f, mid = 0f, high = 0f))
			val scattered = renderForeground(0.27f, opacity, SceneCloudLayers(low = 0.27f, mid = 0f, high = 0f))
			try {
				assertTrue("The sparse fixture must contain clouds", totalAlpha(sparse) > 0)
				assertTrue("Mostly clear must not introduce scattered clouds at opacity $opacity", sparse.sameAs(mostlyClear))
				assertTrue("Higher cover must add scattered clouds", totalAlpha(scattered) > totalAlpha(sparse))
			} finally {
				sparse.recycle()
				mostlyClear.recycle()
				scattered.recycle()
			}
		}
	}

	@Test
	fun halfOpacityKeepsPartlyCloudyVisible() {
		val layers = SceneCloudLayers(low = 0.7f, mid = 0f, high = 0f)
		val half = renderForeground(0.7f, 0.5f, layers)
		val full = renderForeground(0.7f, 1f, layers)
		try {
			val ratio = totalAlpha(half).toFloat() / totalAlpha(full)
			assertTrue("Half opacity must attenuate, not remove, the partly cloudy population: $ratio", ratio in 0.45f..0.65f)
		} finally {
			half.recycle()
			full.recycle()
		}
	}

	@Test
	fun mostlyCloudyPreservesPartlyForegroundOutsideTheRearBank() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		val params = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.7f,
			cloudLayers = SceneCloudLayers(low = 0.7f, mid = 0f, high = 0f),
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			sunVisible = false,
			moonVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val partly = createBitmap(WIDTH, HEIGHT)
		val mostly = createBitmap(WIDTH, HEIGHT)
		val rear = createBitmap(WIDTH, HEIGHT)
		val mostlyParams = params.copy(cloudiness = 0.75f, cloudLayers = SceneCloudLayers(low = 0.75f, mid = 0f, high = 0f))
		try {
			renderer.renderForeground(Canvas(partly), WIDTH, HEIGHT, params, TIME_SECONDS)
			renderer.renderForeground(Canvas(mostly), WIDTH, HEIGHT, mostlyParams, TIME_SECONDS)
			renderer.drawRearCumulusBank(Canvas(rear), WIDTH.toFloat(), HEIGHT.toFloat(), mostlyParams, TIME_SECONDS)
			var openSamples = 0
			for (y in 0 until HEIGHT step 4) {
				for (x in 0 until WIDTH step 4) {
					if (Color.alpha(rear.getPixel(x, y)) == 0) {
						val before = Color.alpha(partly.getPixel(x, y))
						val after = Color.alpha(mostly.getPixel(x, y))
						assertTrue("Only the faint transition bank may change pixels outside the rear formation", abs(before - after) <= 14)

						openSamples++
					}
				}
			}

			assertTrue("The fixture must include open sky beyond the rear bank", openSamples > 100)
		} finally {
			partly.recycle()
			mostly.recycle()
			rear.recycle()
		}
	}

	@Test
	fun rearBankRespectsLowCoverAndCloudOpacity() {
		val renderer = SceneRenderer(resources)
		renderer.prewarmCloudTextures()
		val params = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.75f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f
		)

		val full = createBitmap(WIDTH, HEIGHT)
		val sparse = createBitmap(WIDTH, HEIGHT)
		val hidden = createBitmap(WIDTH, HEIGHT)
		try {
			renderer.drawRearCumulusBank(Canvas(full), WIDTH.toFloat(), HEIGHT.toFloat(), params, TIME_SECONDS)
			renderer.drawRearCumulusBank(Canvas(sparse), WIDTH.toFloat(), HEIGHT.toFloat(), params.copy(cloudiness = 0.65f), TIME_SECONDS)
			renderer.drawRearCumulusBank(Canvas(hidden), WIDTH.toFloat(), HEIGHT.toFloat(), params.copy(cloudScale = 0f), TIME_SECONDS)
			assertFalse("Mostly cloudy must add a visible rear formation", full.sameAs(sparse))
			assertTrue("Sparse cover and disabled clouds must leave the rear formation absent", sparse.sameAs(hidden))
		} finally {
			full.recycle()
			sparse.recycle()
			hidden.recycle()
		}
	}

	@Test
	fun changingCloudSizePreservesRearBankSpacing() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		// This landscape viewport spans two 512-pixel repeats at default size.
		val bank = createBitmap(1024, 479)
		try {
			for (size in listOf(0.75f, 1f, 1.5f)) {
				bank.eraseColor(Color.TRANSPARENT)
				renderer.drawRearCumulusBank(Canvas(bank), 1024f, 478.5f, rearBankNightParams().copy(cloudSizeScale = size), 17f)
				var difference = 0
				var opacity = 0
				for (y in 0 until bank.height step 8) {
					for (x in 0 until 512 step 8) {
						val alpha = Color.alpha(bank.getPixel(x, y))
						opacity += alpha
						difference += abs(alpha - Color.alpha(bank.getPixel(x + 512, y)))
					}
				}

				assertTrue("Repeat must contain clouds at size $size", opacity > 0)
				assertTrue("Cloud Size must not move repeated banks at $size: $difference / $opacity", difference < opacity * 0.02f)
			}
		} finally {
			bank.recycle()
		}
	}

	@Test
	fun rearBankDriftsAtEachSizeAndOrientation() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		val params = rearBankNightParams()

		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			for (size in listOf(0.5f, 1f, 1.5f)) {
				val scene = params.copy(cloudSizeScale = size)
				val rear = createBitmap(width, height)
				val moved = createBitmap(width, height)
				try {
					renderer.drawRearCumulusBank(Canvas(rear), width.toFloat(), height.toFloat(), scene, 17f)
					renderer.drawRearCumulusBank(Canvas(moved), width.toFloat(), height.toFloat(), scene, 57f)
					assertFalse("Rear cloud must drift at size $size", rear.sameAs(moved))
				} finally {
					rear.recycle()
					moved.recycle()
				}
			}
		}
	}

	@Test
	fun lunarSamplingTracksRearBankOpacityWhileItDrifts() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		val params = rearBankNightParams()

		val partly = params.copy(cloudiness = 0.7f, cloudLayers = SceneCloudLayers(low = 0.7f, mid = 0f, high = 0f))
		val probe = floatArrayOf(0f, 0f, 1f)
		for (time in listOf(17f, 57f)) {
			val rear = createBitmap(WIDTH, HEIGHT)
			try {
				renderer.drawRearCumulusBank(Canvas(rear), WIDTH.toFloat(), HEIGHT.toFloat(), params, time)
				val samples = IntArray(2)
				for (y in 0 until HEIGHT step 4) {
					for (x in 0 until WIDTH step 4) {
						val alpha = Color.alpha(rear.getPixel(x, y))
						val category = when {
							alpha in 40..150 -> 0
							alpha > 180 -> 1
							else -> continue
						}

						if (samples[category] >= 8) {
							continue
						}

						val base = renderer.moonCloudOpacity(WIDTH.toFloat(), HEIGHT.toFloat(), x + 0.5f, y + 0.5f, 1f, partly, time, probe)
						val combined = renderer.moonCloudOpacity(WIDTH.toFloat(), HEIGHT.toFloat(), x + 0.5f, y + 0.5f, 1f, params, time, probe)
						val expected = base + (1f - base) * alpha / 255f
						assertTrue("Lunar opacity must follow the rear bank at $x,$y and $time s: $combined vs $expected", abs(combined - expected) < 0.15f)

						samples[category]++
					}
				}

				assertTrue("The fixture must sample translucent rear material", samples[0] > 0)
				assertTrue("The fixture must sample dense rear material", samples[1] > 0)
			} finally {
				rear.recycle()
			}
		}
	}

	private fun rearBankNightParams() = SceneParams(
		dayPhase = DayPhase.NIGHT,
		cloudiness = 0.75f,
		cloudLayers = SceneCloudLayers(low = 0.75f, mid = 0f, high = 0f),
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0.2f,
		sunVisible = false,
		moonVisible = false,
		distantAircraftEnabled = false,
		birdFlockSize = BirdFlockSize.OFF
	)

	@Test
	fun reducingCloudCountInObservedOvercastChangesArtworkNotBackdrop() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		val overcast = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.9f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			sunVisible = false,
			moonVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val normal = createBitmap(WIDTH, HEIGHT)
		val reduced = createBitmap(WIDTH, HEIGHT)
		val scattered = createBitmap(WIDTH, HEIGHT)
		val normalBackdrop = createBitmap(WIDTH, HEIGHT)
		val reducedBackdrop = createBitmap(WIDTH, HEIGHT)

		try {
			renderer.renderForeground(Canvas(normal), WIDTH, HEIGHT, overcast, TIME_SECONDS)
			renderer.renderForeground(Canvas(reduced), WIDTH, HEIGHT, overcast.copy(cloudCountScale = 0.5f), TIME_SECONDS)
			renderer.renderForeground(Canvas(scattered), WIDTH, HEIGHT, overcast.copy(cloudiness = 0.45f), TIME_SECONDS)
			renderer.renderBackdrop(Canvas(normalBackdrop), WIDTH, HEIGHT, overcast)
			renderer.renderBackdrop(Canvas(reducedBackdrop), WIDTH, HEIGHT, overcast.copy(cloudCountScale = 0.5f))

			val reducedPixels = IntArray(WIDTH * HEIGHT)
			val scatteredPixels = IntArray(WIDTH * HEIGHT)
			reduced.getPixels(reducedPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
			scattered.getPixels(scatteredPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
			val differingAlphaPixels = reducedPixels.indices.count { Color.alpha(reducedPixels[it]) != Color.alpha(scatteredPixels[it]) }

			assertFalse("Reducing Cloud Count must change the overcast cloud artwork", normal.sameAs(reduced))
			assertEquals("50% Cloud Count at 90% observed cover must use the 45% scattered-cumulus alpha mask", 0, differingAlphaPixels)
			assertTrue("Observed overcast must retain its gray background regardless of Cloud Count", normalBackdrop.sameAs(reducedBackdrop))
		} finally {
			normal.recycle()
			reduced.recycle()
			scattered.recycle()
			normalBackdrop.recycle()
			reducedBackdrop.recycle()
		}
	}

	@Test
	fun rainAndFogRetainTheirCachedCeilingAtPartialCoverage() {
		val renderer = SceneRenderer(resources)
		val dry = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.72f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0f,
			sunVisible = false
		)

		val wetScenes = mapOf(
			"rain" to dry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.65f, observed = 0.5f)),
			"fog" to dry.copy(fogDensity = 0.5f)
		)

		for ((kind, params) in wetScenes) {
			val withoutCeiling = createBitmap(WIDTH, HEIGHT)
			val withCeiling = createBitmap(WIDTH, HEIGHT)

			try {
				renderer.renderBackdrop(Canvas(withoutCeiling), WIDTH, HEIGHT, params.copy(cloudScale = 0f))
				renderer.renderBackdrop(Canvas(withCeiling), WIDTH, HEIGHT, params)

				assertFalse("$kind at 72% opaque cover must retain the earlier cached ceiling", withoutCeiling.sameAs(withCeiling))
			} finally {
				withoutCeiling.recycle()
				withCeiling.recycle()
			}
		}
	}

	@Test
	fun mostlyCloudyForegroundRendersMovingTextureClouds() {
		val withoutClouds = renderForeground(cloudiness = 0.65f, cloudScale = 0f)
		val withClouds = renderForeground(cloudiness = 0.65f, cloudScale = 1f)

		assertFalse(
			"Mostly cloudy skies must retain moving textured clouds instead of only the cached ceiling",
			withoutClouds.sameAs(withClouds)
		)

		withoutClouds.recycle()
		withClouds.recycle()
	}

	@Test
	fun highCloudsRenderAsUpperSkyCirrus() {
		val layers = SceneCloudLayers(low = 0.05f, mid = 0.05f, high = 0.8f)
		val withoutClouds = renderForeground(
			cloudiness = 0.8f,
			cloudScale = 0f,
			cloudLayers = layers
		)

		val withClouds = renderForeground(
			cloudiness = 0.8f,
			cloudScale = 1f,
			cloudLayers = layers
		)

		val bounds = differenceBounds(withoutClouds, withClouds)

		assertTrue(
			"High cloud must render visible cirrus across the upper sky",
			bounds.width >= (WIDTH * 0.35f).roundToInt()
		)

		assertTrue(
			"Cirrus veils must reach into the upper-middle sky, saw bottom ${bounds.bottom}",
			bounds.bottom >= (HEIGHT * 0.28f).roundToInt()
		)

		assertTrue(
			"Cirrus must stay above the lower cumulus region, but reached ${bounds.bottom}",
			bounds.bottom <= (HEIGHT * 0.38f).roundToInt()
		)

		withoutClouds.recycle()
		withClouds.recycle()
	}

	@Test
	fun cirrusRespectsCoverageFloorAndGrowsAcrossPopulationsWithoutTurningSkyOpaque() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()

		val baseParams = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			sunVisible = false,
			moonVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val emptyFg = renderForeground(cloudiness = 0f, cloudScale = 1f, cloudLayers = SceneCloudLayers(0f, 0f, 0f))
		val floorFg = renderForeground(cloudiness = 0.1f, cloudScale = 1f, cloudLayers = SceneCloudLayers(0f, 0f, 0.1f))
		val lowFg = renderForeground(cloudiness = 0.3f, cloudScale = 1f, cloudLayers = SceneCloudLayers(0f, 0f, 0.3f))
		val midFg = renderForeground(cloudiness = 0.55f, cloudScale = 1f, cloudLayers = SceneCloudLayers(0f, 0f, 0.55f))
		val highFg = renderForeground(cloudiness = 0.85f, cloudScale = 1f, cloudLayers = SceneCloudLayers(0f, 0f, 0.85f))
		val fullLowComposited = createBitmap(WIDTH, HEIGHT)
		val fullHighComposited = createBitmap(WIDTH, HEIGHT)

		try {
			assertTrue("Cirrus floor (10%) must draw no high-cloud veil", emptyFg.sameAs(floorFg))

			val lowAlphaSum = totalAlpha(lowFg)
			val midAlphaSum = totalAlpha(midFg)
			val highAlphaSum = totalAlpha(highFg)
			assertTrue("Low high-cloud coverage must render a faint cirrus veil", lowAlphaSum > 0L)
			assertTrue("Mid high-cloud coverage must add cirrus veil mass ($lowAlphaSum -> $midAlphaSum)", midAlphaSum > lowAlphaSum)
			assertTrue("High coverage must add broken cirrus veil mass ($midAlphaSum -> $highAlphaSum)", highAlphaSum > midAlphaSum)
			assertTrue("Even high cirrus coverage must remain translucent rather than opaque, saw peak alpha ${peakAlpha(highFg)}", peakAlpha(highFg) <= 110)

			renderer.render(Canvas(fullLowComposited), WIDTH, HEIGHT, baseParams.copy(cloudiness = 0.3f, cloudLayers = SceneCloudLayers(0f, 0f, 0.3f)), TIME_SECONDS)
			renderer.render(Canvas(fullHighComposited), WIDTH, HEIGHT, baseParams.copy(cloudiness = 0.85f, cloudLayers = SceneCloudLayers(0f, 0f, 0.85f)), TIME_SECONDS)

			for ((label, composited) in listOf("low cirrus" to fullLowComposited, "high cirrus" to fullHighComposited)) {
				val pixels = IntArray(WIDTH * (HEIGHT / 2))
				composited.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT / 2)
				assertTrue("$label must preserve a blue sky across every upper-sky pixel", pixels.all { Color.blue(it) > Color.red(it) + 25 })
			}
		} finally {
			emptyFg.recycle()
			floorFg.recycle()
			lowFg.recycle()
			midFg.recycle()
			highFg.recycle()
			fullLowComposited.recycle()
			fullHighComposited.recycle()
		}
	}

	@Test
	fun cirrusPopulationTransitionsFadeSmoothlyWithoutPopping() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()

		val baseParams = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			cloudScale = 1f,
			sunVisible = false,
			moonVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val coverages = listOf(0.10f, 0.11f, 0.39f, 0.40f, 0.41f, 0.69f, 0.70f, 0.71f)

		val foregroundFrames = coverages.map { high ->
			createBitmap(WIDTH, HEIGHT).also { bitmap ->
				val params = baseParams.copy(cloudiness = high, cloudLayers = SceneCloudLayers(0f, 0f, high))
				renderer.renderForeground(Canvas(bitmap), WIDTH, HEIGHT, params, TIME_SECONDS)
			}
		}

		val compositedFrames = coverages.map { high ->
			createBitmap(WIDTH, HEIGHT).also { bitmap ->
				val params = baseParams.copy(cloudiness = high, cloudLayers = SceneCloudLayers(0f, 0f, high))
				renderer.render(Canvas(bitmap), WIDTH, HEIGHT, params, TIME_SECONDS)
			}
		}

		try {
			val fgByCoverage = coverages.zip(foregroundFrames).toMap()
			val fullByCoverage = coverages.zip(compositedFrames).toMap()

			val populationTransitions = listOf(
				Triple(0.39f, 0.40f, 0.41f),
				Triple(0.69f, 0.70f, 0.71f)
			)

			for ((below, boundary, above) in populationTransitions) {
				val belowFg = fgByCoverage.getValue(below)
				val boundaryFg = fgByCoverage.getValue(boundary)
				val aboveFg = fgByCoverage.getValue(above)
				assertTrue("Approach to $boundary must increase cirrus mass", totalAlpha(boundaryFg) > totalAlpha(belowFg))
				assertTrue("Exit from $boundary must fade in the next cirrus population", totalAlpha(aboveFg) > totalAlpha(boundaryFg))

				val approachAlphaDelta = maxPixelAlphaDelta(belowFg, boundaryFg)
				val fadeInAlphaDelta = maxPixelAlphaDelta(boundaryFg, aboveFg)
				val approachRgbDelta = maxPixelRgbDelta(fullByCoverage.getValue(below), fullByCoverage.getValue(boundary))
				val fadeInRgbDelta = maxPixelRgbDelta(fullByCoverage.getValue(boundary), fullByCoverage.getValue(above))
				assertTrue("Approach $below -> $boundary must remain smooth, saw alpha delta $approachAlphaDelta", approachAlphaDelta in 1..8)
				assertTrue("Fade-in $boundary -> $above must not pop into view, saw alpha delta $fadeInAlphaDelta", fadeInAlphaDelta in 1..8)
				assertTrue("Composited approach $below -> $boundary must remain smooth, saw RGB delta $approachRgbDelta", approachRgbDelta in 1..8)
				assertTrue("Composited fade-in $boundary -> $above must remain smooth, saw RGB delta $fadeInRgbDelta", fadeInRgbDelta in 1..8)
			}

			val floorAlphaDelta = maxPixelAlphaDelta(fgByCoverage.getValue(0.10f), fgByCoverage.getValue(0.11f))
			val floorRgbDelta = maxPixelRgbDelta(fullByCoverage.getValue(0.10f), fullByCoverage.getValue(0.11f))
			assertTrue("Floor entry 0.10 -> 0.11 must fade in smoothly, saw alpha delta $floorAlphaDelta", floorAlphaDelta in 1..8)
			assertTrue("Composited floor entry 0.10 -> 0.11 must fade in smoothly, saw RGB delta $floorRgbDelta", floorRgbDelta in 1..8)
		} finally {
			foregroundFrames.forEach { it.recycle() }

			compositedFrames.forEach { it.recycle() }
		}
	}

	@Test
	fun cirrusRendersAndDriftsInBothPortraitAndLandscape() {
		val layers = SceneCloudLayers(low = 0.05f, mid = 0.05f, high = 0.8f)
		val orientations = listOf(
			Triple(WIDTH, HEIGHT, 0.38f),
			Triple(HEIGHT, WIDTH, 0.34f)
		)

		for ((w, h, maxBottomFraction) in orientations) {
			val renderer = SceneRenderer(resources, epochDay = 20_000L)
			renderer.prewarmCloudTextures()

			val params = SceneParams(
				dayPhase = DayPhase.DAY,
				cloudiness = 0.8f,
				fogDensity = 0f,
				precipitation = null,
				thunder = false,
				windFactor = 0.3f,
				cloudLayers = layers,
				sunVisible = false,
				moonVisible = false,
				distantAircraftEnabled = false,
				birdFlockSize = BirdFlockSize.OFF
			)

			val withoutCirrus = createBitmap(w, h)
			val early = createBitmap(w, h)
			val later = createBitmap(w, h)

			try {
				renderer.renderForeground(Canvas(withoutCirrus), w, h, params.copy(cloudScale = 0f), TIME_SECONDS)
				renderer.renderForeground(Canvas(early), w, h, params, TIME_SECONDS)
				renderer.renderForeground(Canvas(later), w, h, params, TIME_SECONDS + 40f)

				val bounds = differenceBounds(withoutCirrus, early)

				assertTrue("Cirrus must span the upper sky at ${w}x$h", bounds.width >= (w * 0.35f).roundToInt())
				assertTrue("Cirrus must stay in the upper/mid sky at ${w}x$h, saw bottom ${bounds.bottom}", bounds.bottom <= (h * maxBottomFraction).roundToInt())
				assertFalse("Wind-driven cirrus must drift over time at ${w}x$h", early.sameAs(later))
			} finally {
				withoutCirrus.recycle()
				early.recycle()
				later.recycle()
			}
		}
	}

	@Test
	fun cloudFormationsLeaveTheLowerPortraitSkyOpen() {
		for (cloudiness in listOf(0.4f, 0.7f, 0.742f, 0.9f)) {
			val withoutClouds = renderForeground(cloudiness = cloudiness, cloudScale = 0f)
			val withClouds = renderForeground(cloudiness = cloudiness, cloudScale = 1f)
			val bounds = differenceBounds(withoutClouds, withClouds)

			try {
				if (cloudiness == 0.9f) {
					assertTrue(
						"Overcast must reach the mid-sky and leave the lower sky open, saw bottom ${bounds.bottom}",
						bounds.bottom in (HEIGHT * 0.40f).roundToInt() until (HEIGHT * 0.60f).roundToInt()
					)
				} else {
					assertTrue(
						"Fair-weather clouds must leave the bottom of the portrait clear at cover $cloudiness, saw bottom ${bounds.bottom}",
						bounds.bottom < (HEIGHT * 0.80f).roundToInt()
					)

					if (cloudiness >= 0.7f) {
						var middlePixels = 0
						val farOnly = renderForeground(cloudiness = cloudiness, cloudScale = 1f, cloudLayers = SceneCloudLayers(low = 0f, mid = cloudiness, high = 0f))
						val withoutFar = renderForeground(cloudiness = cloudiness, cloudScale = 0f, cloudLayers = SceneCloudLayers(low = 0f, mid = cloudiness, high = 0f))
						var horizonPixels = 0
						for (y in HEIGHT / 4 until HEIGHT * 3 / 4) {
							for (x in 0 until WIDTH) {
								if (withoutClouds.getPixel(x, y) != withClouds.getPixel(x, y)) {
									if (y < HEIGHT / 2) {
										middlePixels++
									}
								}

								if (y >= HEIGHT / 2 && withoutFar.getPixel(x, y) != farOnly.getPixel(x, y)) {
									horizonPixels++
								}
							}
						}

						farOnly.recycle()
						withoutFar.recycle()

						assertTrue("Fair-weather formations must occupy the middle sky at cover $cloudiness", middlePixels > 100)
						assertTrue("Distant clouds must be visible toward the horizon at cover $cloudiness", horizonPixels > 100)
					}
				}
			} finally {
				withoutClouds.recycle()
				withClouds.recycle()
			}
		}
	}

	@Test
	fun nearCloudsCastShadowsOnFarCloudsWithoutChangingTheirAlpha() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			var shadowedPixels = 0
			for (epochDay in 20_000L..20_003L) {
				val renderer = SceneRenderer(resources, epochDay = epochDay)
				renderer.prewarmCloudTextures()
				val params = SceneParams(
					dayPhase = DayPhase.DAY,
					cloudiness = 0.7f,
					fogDensity = 0f,
					precipitation = null,
					thunder = false,
					windFactor = 0.2f,
					sunVisible = false,
					moonVisible = false,
					distantAircraftEnabled = false,
					birdFlockSize = BirdFlockSize.OFF
				)

				for (time in listOf(TIME_SECONDS, TIME_SECONDS + 60f)) {
					val empty = createBitmap(width, height)
					val near = createBitmap(width, height)
					val far = createBitmap(width, height)
					val both = createBitmap(width, height)
					try {
						renderer.renderForeground(Canvas(empty), width, height, params.copy(cloudLayers = SceneCloudLayers(0f, 0f, 0f)), time)
						renderer.renderForeground(Canvas(near), width, height, params.copy(cloudLayers = SceneCloudLayers(0.3f, 0f, 0f)), time)
						renderer.renderForeground(Canvas(far), width, height, params.copy(cloudLayers = SceneCloudLayers(0f, 0.7f, 0f)), time)
						renderer.renderForeground(Canvas(both), width, height, params.copy(cloudLayers = SceneCloudLayers(0.3f, 0.7f, 0f)), time)

						shadowedPixels += countProjectedShadowPixels(empty, near, far, both)
					} finally {
						empty.recycle()
						near.recycle()
						far.recycle()
						both.recycle()
					}
				}
			}

			assertTrue("Near clouds must darken visible far-cloud RGB at ${width}x$height without covering it", shadowedPixels > 0)
		}
	}

	private fun countProjectedShadowPixels(empty: Bitmap, near: Bitmap, far: Bitmap, both: Bitmap): Int {
		var count = 0
		for (y in far.height / 2 until far.height * 3 / 4) {
			for (x in 0 until far.width) {
				val background = empty.getPixel(x, y)
				val unshadowed = far.getPixel(x, y)
				if (near.getPixel(x, y) != background || Color.alpha(background) != 0 || Color.alpha(unshadowed) == 0) {
					continue
				}

				val shadowed = both.getPixel(x, y)
				assertEquals("A projected shadow must not change far-cloud alpha", Color.alpha(unshadowed), Color.alpha(shadowed))

				if (luminance(shadowed) < luminance(unshadowed)) {
					count++
				}
			}
		}

		return count
	}

	@Test
	fun overcastCloudsContainAScreenDominantPortraitBank() {
		val withoutClouds = renderForeground(cloudiness = 0.9f, cloudScale = 0f)
		val withClouds = renderForeground(cloudiness = 0.9f, cloudScale = 1f)
		val bounds = differenceBounds(withoutClouds, withClouds)

		assertTrue(
			"Overcast composition must cover most of the portrait width, but its changed-pixel span was ${bounds.width}px",
			bounds.width >= (WIDTH * 0.82f).roundToInt()
		)

		withoutClouds.recycle()
		withClouds.recycle()
	}

	@Test
	fun overcastBankHeightStaysBoundedInLandscape() {
		val bankHeight = SceneRenderer.overcastBankHeight(
			width = 780f,
			height = 360f,
			viewports = 1.03f,
			heightScale = 1.10f
		)

		assertTrue(
			"An overcast bank must not grow taller than 55% of a landscape surface, but was $bankHeight",
			bankHeight <= 360f * 0.55f
		)
	}

	@Test
	fun denseFogDoesNotReuseOvercastCloudBanks() {
		assertFalse(
			"Dense fog without precipitation must use fog veils rather than overcast cloud banks",
			SceneRenderer.shouldDrawOvercastBanks(cloudiness = 0.9f, fogDensity = 1f, hasPrecipitation = false)
		)

		assertTrue(
			"Precipitation must retain its cloud deck even when fog is also present",
			SceneRenderer.shouldDrawOvercastBanks(cloudiness = 0.9f, fogDensity = 1f, hasPrecipitation = true)
		)
	}

	@Test
	fun partlyCloudyAddsTexturedCumulusInsteadOfRelyingOnTheSupportBank() {
		val scattered = renderForeground(
			cloudiness = 0.32f,
			cloudScale = 1f,
			cloudLayers = SceneCloudLayers(low = 0.32f, mid = 0f, high = 0f)
		)

		val partly = renderForeground(
			cloudiness = 0.70f,
			cloudScale = 1f,
			cloudLayers = SceneCloudLayers(low = 0.70f, mid = 0f, high = 0f)
		)

		val broken = renderForeground(
			cloudiness = 0.75f,
			cloudScale = 1f,
			cloudLayers = SceneCloudLayers(low = 0.75f, mid = 0f, high = 0f)
		)

		try {
			var scatteredPixels = 0
			var partlyPixels = 0
			var brokenPixels = 0
			for (y in 0 until HEIGHT / 2) {
				for (x in 0 until WIDTH) {
					if (Color.alpha(scattered.getPixel(x, y)) >= 128) {
						scatteredPixels++
					}

					if (Color.alpha(partly.getPixel(x, y)) >= 128) {
						partlyPixels++
					}

					if (Color.alpha(broken.getPixel(x, y)) >= 128) {
						brokenPixels++
					}
				}
			}

			assertTrue("70% low cover should form substantially more opaque cumulus than 32%, but visible pixels were $scatteredPixels -> $partlyPixels", partlyPixels > scatteredPixels * 1.25f)
			assertTrue("Broken cover at 75% must retain comparable textured cloud mass, but visible pixels were $partlyPixels -> $brokenPixels", brokenPixels >= partlyPixels * 0.8f)
		} finally {
			scattered.recycle()
			partly.recycle()
			broken.recycle()
		}
	}

	@Test
	fun partlyCloudyBankStaysFaintInsteadOfCoveringBlueGaps() {
		val renderer = SceneRenderer(resources)
		val params = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.72f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0f,
			cloudScale = 1f,
			sunVisible = false
		)

		assertEquals("The bank must not appear at 65% low cover", 0, renderer.partlyCloudBankAlpha(params.copy(cloudiness = 0.65f)))
		assertEquals("72% low cover must only have a faint support bank", 6, renderer.partlyCloudBankAlpha(params))
		assertEquals("The end of the scattered range must remain subtle", 14, renderer.partlyCloudBankAlpha(params.copy(cloudiness = 0.75f)))
		assertTrue("An explicit cloud opacity preference still controls the bank", renderer.partlyCloudBankAlpha(params.copy(cloudScale = 0.5f)) < renderer.partlyCloudBankAlpha(params))

		renderer.prewarmCloudTextures()
		val bank = createBitmap(WIDTH, HEIGHT)

		try {
			renderer.drawPartlyCloudBank(Canvas(bank), WIDTH.toFloat(), HEIGHT.toFloat(), params, TIME_SECONDS)
			val pixels = IntArray(WIDTH * HEIGHT)
			bank.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
			val strongestAlpha = pixels.maxOf { Color.alpha(it) }

			assertTrue("72% low cover must render a faint rather than full-strength overcast bank", strongestAlpha in 1..6)
		} finally {
			bank.recycle()
		}
	}

	@Test
	fun partlyCloudyBankAppliesContrastScale() {
		val renderer = SceneRenderer(resources)
		renderer.prewarmCloudTextures()

		val soft = createBitmap(WIDTH, HEIGHT)
		val hard = createBitmap(WIDTH, HEIGHT)
		val params = SceneParams(
			dayPhase = DayPhase.DAY,
			cloudiness = 0.75f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			cloudScale = 1f,
			cloudContrastScale = 0.5f
		)

		renderer.drawPartlyCloudBank(Canvas(soft), WIDTH.toFloat(), HEIGHT.toFloat(), params, TIME_SECONDS)
		renderer.drawPartlyCloudBank(Canvas(hard), WIDTH.toFloat(), HEIGHT.toFloat(), params.copy(cloudContrastScale = 1.5f), TIME_SECONDS)

		val softPixels = IntArray(WIDTH * HEIGHT)
		val hardPixels = IntArray(WIDTH * HEIGHT)
		soft.getPixels(softPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
		hard.getPixels(hardPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)

		var changed = 0
		var visible = 0

		for (index in softPixels.indices) {
			val softAlpha = Color.alpha(softPixels[index])
			val hardAlpha = Color.alpha(hardPixels[index])
			if (softAlpha > 0) {
				visible++
				assertEquals("Bank alpha must be invariant to contrast", softAlpha, hardAlpha)
				if (softPixels[index] != hardPixels[index]) {
					changed++
				}
			}
		}

		assertTrue("Partly cloudy bank must render visible pixels", visible > 0)
		assertTrue("Partly cloudy bank pixels must change with contrast scale", changed > 0)

		soft.recycle()
		hard.recycle()
	}

	@Test
	fun denseFogSuppressesLowSunCloudGradeOnScatteredClouds() {
		val renderer = SceneRenderer(resources)
		renderer.prewarmCloudTextures()

		val clearLowSunParams = SceneParams(
			dayPhase = DayPhase.DAWN,
			cloudiness = 0.425f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0f,
			cloudScale = 1f,
			celestialProgress = 0.5f
		)

		assertEquals(
			cloudColorGradeFor(DayPhase.DAWN, 0.5f),
			renderer.cloudGradeFor(clearLowSunParams)
		)

		val denseFogParams = clearLowSunParams.copy(fogDensity = 1f)
		assertEquals(
			CloudColorGrade.IDENTITY,
			renderer.cloudGradeFor(denseFogParams)
		)

		val thunderParams = clearLowSunParams.copy(thunder = true)
		assertEquals(
			CloudColorGrade.IDENTITY,
			renderer.cloudGradeFor(thunderParams)
		)
	}

	@Test
	fun overcastBrightnessChangesLightingWithoutChangingCloudCoverage() {
		for (phase in DayPhase.entries) {
			val normal = renderForeground(cloudiness = 0.9f, cloudScale = 1f, dayPhase = phase)
			val dimmer = renderForeground(cloudiness = 0.9f, cloudScale = 1f, dayPhase = phase, skyBrightnessScale = 0.5f)
			val brighter = renderForeground(cloudiness = 0.9f, cloudScale = 1f, dayPhase = phase, skyBrightnessScale = 1.5f)
			var normalLuminance = 0.0
			var dimmerLuminance = 0.0
			var brighterLuminance = 0.0

			try {
				for (y in 0 until HEIGHT) {
					for (x in 0 until WIDTH) {
						val before = normal.getPixel(x, y)
						val after = dimmer.getPixel(x, y)
						val bright = brighter.getPixel(x, y)
						assertEquals("$phase brightness must not change cloud coverage at ($x, $y)", Color.alpha(before), Color.alpha(after))
						assertEquals("$phase brightening must not change cloud coverage at ($x, $y)", Color.alpha(before), Color.alpha(bright))

						if (Color.alpha(before) >= 96) {
							normalLuminance += luminance(before)
							dimmerLuminance += luminance(after)
							brighterLuminance += luminance(bright)
						}
					}
				}

				assertTrue("Sky brightness must visibly dim $phase overcast detail", dimmerLuminance < normalLuminance * 0.6)
				assertTrue("Sky brightness must visibly lift $phase overcast detail", brighterLuminance > normalLuminance * 1.25)
			} finally {
				normal.recycle()
				dimmer.recycle()
				brighter.recycle()
			}
		}
	}

	@Test
	fun overcastBrightnessReachesBothTheCeilingAndTheLowerSky() {
		val renderer = SceneRenderer(resources)
		for (phase in DayPhase.entries) {
			val params = SceneParams(
				dayPhase = phase,
				cloudiness = 0.9f,
				fogDensity = 0f,
				precipitation = null,
				thunder = false,
				windFactor = 0f
			)

			val normal = createBitmap(WIDTH, HEIGHT)
			val brighter = createBitmap(WIDTH, HEIGHT)

			try {
				renderer.renderBackdrop(Canvas(normal), WIDTH, HEIGHT, params)
				renderer.renderBackdrop(Canvas(brighter), WIDTH, HEIGHT, params.copy(skyBrightnessScale = 1.5f))
				for (y in listOf(HEIGHT / 10, HEIGHT * 8 / 10)) {
					assertTrue(
						"Sky brightness must lift $phase overcast background at height $y",
						luminance(brighter.getPixel(WIDTH / 2, y)) > luminance(normal.getPixel(WIDTH / 2, y)) * 1.15
					)
				}
			} finally {
				normal.recycle()
				brighter.recycle()
			}
		}
	}

	@Test
	fun overcastHorizonHazeHonorsBrightnessInBothDirections() {
		val renderer = SceneRenderer(resources)
		for (phase in listOf(DayPhase.DAY, DayPhase.NIGHT)) {
			val params = SceneParams(
				dayPhase = phase,
				cloudiness = 0.9f,
				fogDensity = 0f,
				precipitation = null,
				thunder = false,
				windFactor = 0f
			)

			val normal = createBitmap(WIDTH, HEIGHT)
			val dimmer = createBitmap(WIDTH, HEIGHT)
			val brighter = createBitmap(WIDTH, HEIGHT)

			try {
				renderer.renderBackdrop(Canvas(normal), WIDTH, HEIGHT, params)
				renderer.renderBackdrop(Canvas(dimmer), WIDTH, HEIGHT, params.copy(skyBrightnessScale = 0.5f))
				renderer.renderBackdrop(Canvas(brighter), WIDTH, HEIGHT, params.copy(skyBrightnessScale = 1.5f))

				for (y in listOf(HEIGHT * 8 / 10, HEIGHT * 95 / 100)) {
					val normalLuminance = luminance(normal.getPixel(WIDTH / 2, y))
					assertTrue("$phase horizon haze must not wash out dimming at height $y", luminance(dimmer.getPixel(WIDTH / 2, y)) < normalLuminance * 0.55)
					assertTrue("$phase horizon haze must brighten with the sky at height $y", luminance(brighter.getPixel(WIDTH / 2, y)) > normalLuminance * 1.3)
				}
			} finally {
				normal.recycle()
				dimmer.recycle()
				brighter.recycle()
			}
		}
	}

	@Test
	fun overcastLightingJoinsNeighboringPhasesWithoutAColorJump() {
		for (brightness in listOf(0.5f, 1f, 1.5f)) {
			val phaseBoundaries = listOf(
				Triple(DayPhase.DAWN, 0f, DayPhase.NIGHT),
				Triple(DayPhase.DAWN, 1f, DayPhase.DAY),
				Triple(DayPhase.DUSK, 0f, DayPhase.DAY),
				Triple(DayPhase.DUSK, 1f, DayPhase.NIGHT)
			)

			for ((phase, progress, neighbor) in phaseBoundaries) {
				val boundary = renderForeground(cloudiness = 0.9f, cloudScale = 1f, dayPhase = phase, celestialProgress = progress, skyBrightnessScale = brightness)
				val adjacent = renderForeground(cloudiness = 0.9f, cloudScale = 1f, dayPhase = neighbor, skyBrightnessScale = brightness)

				try {
					assertTrue("$phase at $progress must meet $neighbor at brightness $brightness", boundary.sameAs(adjacent))
				} finally {
					boundary.recycle()
					adjacent.recycle()
				}
			}
		}
	}

	private fun luminance(color: Int) = Color.red(color) * 0.2126 + Color.green(color) * 0.7152 + Color.blue(color) * 0.0722

	private fun totalAlpha(bitmap: Bitmap): Long {
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
		var sum = 0L
		for (pixel in pixels) {
			sum += Color.alpha(pixel)
		}

		return sum
	}

	private fun peakAlpha(bitmap: Bitmap): Int {
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

		return pixels.maxOf { Color.alpha(it) }
	}

	private fun maxPixelAlphaDelta(first: Bitmap, second: Bitmap) = maxPixelDelta(first, second) { a, b ->
		abs(Color.alpha(a) - Color.alpha(b))
	}

	private fun maxPixelRgbDelta(first: Bitmap, second: Bitmap) = maxPixelDelta(first, second) { a, b ->
		maxOf(
			abs(Color.red(a) - Color.red(b)),
			abs(Color.green(a) - Color.green(b)),
			abs(Color.blue(a) - Color.blue(b))
		)
	}

	private inline fun maxPixelDelta(first: Bitmap, second: Bitmap, channelDelta: (Int, Int) -> Int): Int {
		val firstPixels = IntArray(first.width * first.height)
		val secondPixels = IntArray(second.width * second.height)
		first.getPixels(firstPixels, 0, first.width, 0, 0, first.width, first.height)
		second.getPixels(secondPixels, 0, second.width, 0, 0, second.width, second.height)

		var maxDelta = 0
		for (index in firstPixels.indices) {
			maxDelta = maxOf(maxDelta, channelDelta(firstPixels[index], secondPixels[index]))
		}

		return maxDelta
	}

	private fun renderForeground(
		cloudiness: Float,
		cloudScale: Float,
		cloudLayers: SceneCloudLayers? = null,
		cloudContrastScale: Float = 1f,
		dayPhase: DayPhase = DayPhase.DAY,
		celestialProgress: Float = 0.5f,
		skyBrightnessScale: Float = 1f
	): Bitmap {
		val bitmap = createBitmap(WIDTH, HEIGHT)
		val params = SceneParams(
			dayPhase = dayPhase,
			cloudiness = cloudiness,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			cloudLayers = cloudLayers,
			cloudScale = cloudScale,
			cloudContrastScale = cloudContrastScale,
			celestialProgress = celestialProgress,
			skyBrightnessScale = skyBrightnessScale,
			sunVisible = false,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		renderer.prewarmCloudTextures()
		renderer.renderForeground(Canvas(bitmap), WIDTH, HEIGHT, params, TIME_SECONDS)

		return bitmap
	}

	private fun differenceBounds(first: Bitmap, second: Bitmap): PixelBounds {
		var left = first.width
		var right = -1
		var bottom = -1

		for (y in 0 until first.height) {
			for (x in 0 until first.width) {
				if (first.getPixel(x, y) != second.getPixel(x, y)) {
					left = minOf(left, x)
					right = maxOf(right, x)
					bottom = maxOf(bottom, y)
				}
			}
		}

		return PixelBounds(left, right, bottom)
	}

	private data class PixelBounds(val left: Int, val right: Int, val bottom: Int) {
		val width
			get() = if (right < left) {
				0
			} else {
				right - left + 1
			}
	}

	private companion object {
		const val WIDTH = 360
		const val HEIGHT = 780
		const val TIME_SECONDS = 17f
	}
}
