package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class GrassLayerRenderingTest {
	private val layer = GrassLayer()
	private val day = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0.3f, grassEnabled = true)
	private val rain = day.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 1f, 1f), grassMovementScale = 0f)

	@Test
	fun rainMovesOnStillGrassButFreezesWithSceneTime() {
		val first = render(rain)
		assertFalse(first.sameAs(render(rain, 1f)))
		assertTrue(first.sameAs(render(rain)))

		for (kind in listOf(PrecipitationKind.SNOW, PrecipitationKind.SLEET)) {
			val frozen = rain.copy(precipitation = Precipitation(kind, 1f, 1f))
			val clean = createBitmap(320, 640)
			GrassLayer().draw(Canvas(clean), 320f, 640f, frozen, 0f)
			render(rain)
			assertTrue(clean.sameAs(render(frozen)))
			assertTrue(clean.sameAs(render(frozen, 1f)))
		}

		val hidden = rain.copy(precipitationScale = 0f)
		assertFalse(first.sameAs(render(hidden)))
		assertTrue(render(hidden).sameAs(render(hidden, 1f)))
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun fallingDropLeavesTheDisplayedTipWithoutFollowingTheNextGust() {
		val blade = GrassBlade(0.48f, 0.4f, 0f, 0f, 0.005f, 4f, 0)
		val drops = GrassRain(arrayOf(blade))
		val field = GrassFrame(intArrayOf()).apply {
			width = 640f
			height = 640f
			scaledHeight = height
			wind = 2f
			cached = true
		}

		HardwareFrameCapture(640, 640).use { capture ->
			// This tip releases at 1.65 s, between the 19th and 20th hardware poses.
			fun centerX(time: Float): Int {
				val bitmap = capture.capture { canvas ->
					drops.draw(canvas, field, 64, time)
				}

				val columns = (320..410).filter { x -> (380..480).any { y -> Color.alpha(bitmap.getPixel(x, y)) > 32 } }
				assertTrue(columns.isNotEmpty())

				return (columns.first() + columns.last()) / 2
			}

			val attached = centerX(1.64f)
			assertTrue(kotlin.math.abs(centerX(1.66f) - attached) <= 1)
			assertTrue(kotlin.math.abs(centerX(1.76f) - attached) <= 1)
		}
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun rainFollowsTheScrollingWorldWithoutInvalidatingStillBlades() {
		HardwareFrameCapture(320, 640).use { capture ->
			fun frame(params: SceneParams, left: Int, time: Float) = capture.capture { canvas ->
				canvas.translate(-left.toFloat(), 0f)
				layer.draw(canvas, 640f, 640f, params, time)
			}

			val hidden = rain.copy(precipitationScale = 0f)
			val before = frame(hidden, 0, 0f)
			val wet = frame(rain, 0, 0f)
			assertFalse(wet.sameAs(before))
			assertFalse(wet.sameAs(frame(rain, 0, 1f)))

			val scrolled = frame(rain, 80, 0f)
			val scrolledDry = frame(hidden, 80, 0f)
			// Ignore subpixel coverage noise from re-recording the grass at a new clip.
			fun water(wetFrame: Bitmap, dryFrame: Bitmap, left: Int): Set<Int> {
				val pixels = mutableSetOf<Int>()
				for (y in 0 until wetFrame.height) {
					for (x in 100 until 300) {
						val alpha = Color.alpha(wetFrame.getPixel(x - left, y))
						if (alpha - Color.alpha(dryFrame.getPixel(x - left, y)) > 16) {
							pixels.add(y * wetFrame.width + x)
						}
					}
				}

				return pixels
			}

			val overlap = water(wet, before, 0)
			assertTrue(overlap.isNotEmpty())
			assertTrue(overlap == water(scrolled, scrolledDry, 80))
			assertTrue(before.sameAs(frame(hidden, 0, 0f)))
		}
	}

	@Test
	fun rainAttachesLowerOnThinBladesBeforeSlidingOrFalling() {
		val field = GrassFrame(intArrayOf()).apply {
			width = 640f
			height = 640f
			scaledHeight = height
		}

		val bitmap = createBitmap(640, 640)
		fun firstWetRow(position: Float, radius: Float, time: Float): Int {
			val blade = GrassBlade(position, 0.4f, 0f, 0f, radius, 0f, 0)
			bitmap.eraseColor(Color.TRANSPARENT)
			GrassRain(arrayOf(blade)).draw(Canvas(bitmap), field, 64, time)
			val x = field.rootX(blade).toInt()

			return (0 until bitmap.height).first { y -> Color.alpha(bitmap.getPixel(x, y)) > 32 }
		}

		// Both drops are one second old, before either starts moving.
		assertTrue(firstWetRow(0.48f, 0.002f, 0.2f) in 490..550)
		assertTrue(firstWetRow(0.48f, 0.0059f, 0.2f) in 410..460)
		assertTrue(firstWetRow(0.5f, 0.002f, 3.5f) in 490..550)
		assertTrue(firstWetRow(0.5f, 0.0059f, 3.5f) in 455..480)
	}

	@Test
	fun rainAnchorsPreferVisibleBladesWithTranslucentDroplets() {
		val hairline = GrassBlade(0.5f, 0.42f, 0f, 0f, 0.0015f, 0f, 0)
		val sturdy = GrassBlade(0.5f, 0.25f, 0f, 0f, 0.0055f, 0f, 0)
		val drops = GrassRain(arrayOf(hairline, sturdy))
		val field = GrassFrame(intArrayOf()).apply {
			width = 320f
			height = 640f
			scaledHeight = height
		}

		val bitmap = createBitmap(320, 640)
		// Bucket 16 (position 0.5f) is a sliding anchor at full opacity (age = 1.0 s) at t = 3.5 s.
		drops.draw(Canvas(bitmap), field, 64, 3.5f)

		val sturdyTipY = (field.rootY - sturdy.length * field.scaledHeight).toInt()
		var maxAlphaAbove = 0
		var maxAlphaOn = 0
		for (y in 0 until bitmap.height) {
			for (x in 0 until bitmap.width) {
				val alpha = Color.alpha(bitmap.getPixel(x, y))
				if (y < sturdyTipY) {
					maxAlphaAbove = maxOf(maxAlphaAbove, alpha)
				} else {
					maxAlphaOn = maxOf(maxAlphaOn, alpha)
				}
			}
		}

		assertTrue(maxAlphaAbove == 0)
		assertTrue(maxAlphaOn in 48..235)
	}

	@Test
	fun togglingGrassRestoresTheSameForeground() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources, epochDay = 1L)
		fun foreground(enabled: Boolean) = createBitmap(320, 640).also {
			renderer.renderForeground(Canvas(it), it.width, it.height, day.copy(grassEnabled = enabled), 0f, celebrationEpochMillis = 0L)
		}

		val bare = foreground(false)
		val meadow = foreground(true)
		assertFalse(bare.sameAs(meadow))
		assertTrue(bare.sameAs(foreground(false)))
	}

	@Test
	fun onlyActiveWinterLoneTreeSnowBuriesForegroundGrass() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources, epochDay = 1L)
		val snow = day.copy(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.SNOW, 0.65f, 0.65f), goldenUndergrassEnabled = true)
		fun buried(params: SceneParams): Boolean {
			fun frame(enabled: Boolean) = createBitmap(320, 640).also {
				renderer.renderForeground(Canvas(it), it.width, it.height, params.copy(grassEnabled = enabled), 0f, celebrationEpochMillis = 0L)
			}

			val withGrass = frame(true)
			val withoutGrass = frame(false)
			try {
				return withGrass.sameAs(withoutGrass)
			} finally {
				withGrass.recycle()
				withoutGrass.recycle()
			}
		}

		assertTrue(buried(snow))
		assertFalse(buried(snow.copy(precipitationScale = 0f)))
		assertFalse(buried(snow.copy(precipitation = null)))
		assertFalse(buried(snow.copy(precipitation = rain.precipitation)))
		assertFalse(buried(snow.copy(treeSeason = TreeSeason.AUTUMN)))
		assertFalse(buried(snow.copy(backdropScene = BackdropScene.VILLAGE)))
	}

	@Test
	fun seasonRecolorsTheSameGrassWithoutChangingItsSilhouette() {
		val spring = render(day)
		val summer = render(day.copy(treeSeason = TreeSeason.SUMMER))
		val autumn = render(day.copy(treeSeason = TreeSeason.AUTUMN))
		val winter = render(day.copy(treeSeason = TreeSeason.WINTER))
		val samples = (0 until spring.width).filter { Color.alpha(spring.getPixel(it, 630)) == 255 }
		fun red(bitmap: Bitmap) = samples.sumOf { Color.red(bitmap.getPixel(it, 630)) }
		fun green(bitmap: Bitmap) = samples.sumOf { Color.green(bitmap.getPixel(it, 630)) }

		assertTrue(green(spring) > red(spring))
		assertTrue(red(autumn) > green(autumn))
		assertTrue(green(winter) > green(autumn))

		val hsv = FloatArray(3)
		for (x in samples) {
			Color.colorToHSV(summer.getPixel(x, 630), hsv)
			assertTrue("Expected olive summer grass at x=$x, got hue ${hsv[0]}", hsv[0] in 80f..92f)
		}

		val silhouette = spring.extractAlpha()
		for (season in listOf(summer, autumn, winter)) {
			assertTrue(silhouette.sameAs(season.extractAlpha()))
		}
	}

	@Test
	fun heightChangesReachAndDensityAddsBladesWithoutMovingExistingOnes() {
		val short = render(day.copy(grassHeightScale = 0.4f))
		val tall = render(day.copy(grassHeightScale = 1.3f))
		val sparse = render(day.copy(grassDensityScale = 0.4f))
		val dense = render(day.copy(grassDensityScale = 1.8f))
		fun coverage(bitmap: Bitmap, row: Int) = (0 until bitmap.width).sumOf { Color.alpha(bitmap.getPixel(it, row)) }

		assertTrue(coverage(short, 480) == 0)
		assertTrue(coverage(short, 620) > 0)
		assertTrue(coverage(tall, 340) > 0)
		assertTrue(coverage(dense, 550) > coverage(sparse, 550))

		// Extra contours can change edge antialiasing, but the original blade interiors must stay covered.
		val interiors = (0 until sparse.width).filter { Color.alpha(sparse.getPixel(it, 550)) == 255 }
		assertTrue(interiors.isNotEmpty())
		assertTrue(interiors.all { Color.alpha(dense.getPixel(it, 550)) >= 240 })
	}

	@Test
	fun windMovesTipsMoreThanRootsAndFreezingTimeStopsMotion() {
		val breeze = day.copy(windScale = 0.1f)
		val gust = day.copy(windScale = 2f)
		val first = render(gust)
		val second = render(gust, 1f)
		val tips = 400 until 530
		val motion = alphaChange(first, second, tips)
		assertTrue(motion > alphaChange(render(breeze), render(breeze, 1f), tips))
		assertTrue(motion > alphaChange(first, second, 638 until 640))
		assertTrue(first.sameAs(render(gust)))

		val calm = day.copy(windFactor = 0f)
		assertTrue(render(calm).sameAs(render(calm, 1f)))
	}

	@Test
	fun grassMovementScalesOnlyTheWindBend() {
		val still = day.copy(grassMovementScale = 0f)
		val full = day.copy(grassMovementScale = 1f)
		assertTrue(render(still).sameAs(render(still, 1f)))
		assertTrue(render(still).sameAs(render(day.copy(windScale = 0f))))
		assertTrue(render(day).sameAs(render(full.copy(windScale = 0.5f))))
		assertFalse(render(full).sameAs(render(day)))
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun hardwareGrassHoldsOnePoseButImmediatelyReflectsSettingAndLightingChanges() {
		HardwareFrameCapture(320, 640).use { capture ->
			fun frame(params: SceneParams, time: Float, left: Int = 0) = capture.capture { canvas ->
				canvas.translate(-left.toFloat(), 0f)
				layer.draw(canvas, 640f, 640f, params, time)
			}

			val first = frame(day, 0f)
			assertTrue(first.sameAs(frame(day, 0.04f)))
			assertFalse(first.sameAs(frame(day, 0.04f, 320)))
			assertTrue(first.sameAs(frame(day, 0.04f)))
			assertFalse(first.sameAs(frame(day, 0.1f)))

			val still = day.copy(grassMovementScale = 0f, grassHeightScale = 1.3f)
			val tall = frame(still, 0.1f)
			assertTrue(tall.sameAs(frame(still, 2f)))
			assertTrue((0 until tall.width).any { Color.alpha(tall.getPixel(it, 340)) > 0 })
			assertFalse(tall.sameAs(frame(still.copy(dayPhase = DayPhase.NIGHT), 2f)))
			assertFalse(tall.sameAs(frame(still.copy(treeSeason = TreeSeason.AUTUMN), 2f)))
			assertFalse(tall.sameAs(frame(still, 2f, 320)))
			assertTrue(tall.sameAs(frame(still, 2f)))
		}
	}

	@Test
	fun strongWeatherStillRespondsToTheUpperHalfOfTheWindSlider() {
		val storm = day.copy(windFactor = 0.85f)
		assertFalse(render(storm).sameAs(render(storm.copy(windScale = 2f))))
	}

	@Test
	fun gustsLeaveBothSidesOfTheBladeRootAnchored() {
		val blade = GrassBlade(0.5f, 0.4f, 0.1f, 0.03f, 0.005f, 0f, 0)
		val frame = GrassFrame(intArrayOf()).apply {
			height = 400f
			wind = 1f
		}

		val point = FloatArray(2)
		for (time in listOf(0f, 1f)) {
			val path = Path()
			blade.appendTo(path, frame, 100f, 180f, time)
			val contour = PathMeasure(path, false)
			assertTrue(contour.getPosTan(0f, point, null))
			assertTrue(point[0] == 99.08f && point[1] == frame.rootY)
			assertTrue(contour.getPosTan(contour.length, point, null))
			assertTrue(point[0] == 100.92f && point[1] == frame.rootY)
		}
	}

	@Test
	fun transientShortResizeBoundsTheFieldAndRestoresTheOriginalGrass() {
		val before = render(day)
		for (height in listOf(10, 1)) {
			assertTrue(grassBladeCount(2400f, height.toFloat(), 1.8f) in 1..4096)

			render(day.copy(grassDensityScale = 1.8f), width = 2400, height = height)
		}

		assertTrue(before.sameAs(render(day)))
	}

	@Test
	fun wideScrollingWorldKeepsBothEndsAsDenseAsPortrait() {
		fun coverage(worldWidth: Int, left: Int): Int {
			val bitmap = createBitmap(240, 540)
			val canvas = Canvas(bitmap)
			canvas.translate(-left.toFloat(), 0f)
			layer.draw(canvas, worldWidth.toFloat(), 540f, day, 0f)

			return (500 until 540).sumOf { y -> (0 until bitmap.width).sumOf { x -> Color.alpha(bitmap.getPixel(x, y)) } }
		}

		val minimum = coverage(240, 0) * 0.85
		assertTrue(coverage(2400, 0) > minimum)
		assertTrue(coverage(2400, 2160) > minimum)
	}

	@Test
	fun bothEdgesStayCoveredAndFoliageDarkensAtNight() {
		for ((width, height) in listOf(320 to 640, 640 to 320)) {
			val light = render(day, width = width, height = height)
			val dark = render(day.copy(dayPhase = DayPhase.NIGHT), width = width, height = height)
			val roots = height - 3
			val occupied = (0 until width).filter { Color.alpha(light.getPixel(it, roots)) > 200 }
			assertTrue(occupied.any { it < width / 10 })
			assertTrue(occupied.any { it > width * 9 / 10 })
			assertTrue(occupied.sumOf { Color.green(light.getPixel(it, roots)) } > occupied.sumOf { Color.green(dark.getPixel(it, roots)) })
		}
	}

	@Test
	fun flowersFollowSummerGrassHeightAndStayStillWithoutMovement() {
		val summer = day.copy(treeSeason = TreeSeason.SUMMER, grassFlowersEnabled = true, grassMovementScale = 0f)
		val flowers = render(summer)
		assertTrue(flowers.sameAs(render(summer, 3f)))

		fun highestPetal(bitmap: Bitmap) = (0 until bitmap.height).first { y ->
			(0 until bitmap.width).any { x ->
				val pixel = bitmap.getPixel(x, y)
				Color.alpha(pixel) > 160 && Color.red(pixel) > 190 && Color.blue(pixel) > 180
			}
		}

		assertTrue(highestPetal(flowers) < highestPetal(render(summer.copy(grassHeightScale = 0.4f))))

		for (season in listOf(TreeSeason.SPRING, TreeSeason.AUTUMN, TreeSeason.WINTER)) {
			val field = summer.copy(treeSeason = season)
			assertTrue(render(field).sameAs(render(field.copy(grassFlowersEnabled = false))))
		}
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun flowersInvalidateStillGrassAndKeepTheirLandingPointsOnCacheHits() {
		val summer = day.copy(treeSeason = TreeSeason.SUMMER, grassMovementScale = 0f, goldenUndergrassEnabled = true)
		HardwareFrameCapture(320, 640).use { capture ->
			fun frame(params: SceneParams) = capture.capture { canvas ->
				layer.draw(canvas, 320f, 640f, params, 0f)
			}

			val grass = frame(summer)
			val flowers = summer.copy(grassFlowersEnabled = true)
			val first = frame(flowers)
			assertFalse(first.sameAs(grass))
			assertTrue(first.sameAs(frame(flowers.copy(beesEnabled = true))))
			assertTrue(requireNotNull(layer.flowerTargets).count > 0)
			assertTrue(grass.sameAs(frame(summer)))
			assertTrue(layer.flowerTargets == null)
		}
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun goldenUndergrassDrawsWarmBladesBehindGreenGrassAndInvalidatesHardwareCache() {
		val base = day.copy(goldenUndergrassEnabled = false)
		val golden = day.copy(goldenUndergrassEnabled = true)

		val greenOnly = render(base)
		val withUndergrass = render(golden)
		assertFalse(greenOnly.sameAs(withUndergrass))

		val upperRows = 410 until 450
		for (y in upperRows) {
			for (x in 0 until greenOnly.width) {
				assertTrue("Row $y col $x upper green tip must remain untouched by shorter undergrass", greenOnly.getPixel(x, y) == withUndergrass.getPixel(x, y))
			}
		}

		val lowerBand = 560 until 635
		var warmPixelsAdded = 0
		for (y in lowerBand) {
			for (x in 0 until greenOnly.width) {
				val before = greenOnly.getPixel(x, y)
				val after = withUndergrass.getPixel(x, y)
				if (Color.alpha(after) > Color.alpha(before) && Color.red(after) >= 130 && Color.green(after) >= 130 && Color.blue(after) < 105) {
					warmPixelsAdded += 1
				}
			}
		}

		assertTrue("Golden undergrass must visibly fill lower gaps (added=$warmPixelsAdded)", warmPixelsAdded > 100)
		assertTrue(greenOnly.sameAs(render(base)))

		HardwareFrameCapture(320, 640).use { capture ->
			fun hwFrame(params: SceneParams) = capture.capture { canvas ->
				layer.draw(canvas, 320f, 640f, params, 0f)
			}

			val hwBase = hwFrame(base)
			val hwGolden = hwFrame(golden)
			assertFalse(hwBase.sameAs(hwGolden))
			assertTrue(hwBase.sameAs(hwFrame(base)))
		}
	}

	private fun render(params: SceneParams, time: Float = 0f, width: Int = 320, height: Int = 640) = createBitmap(width, height).also {
		layer.draw(Canvas(it), width.toFloat(), height.toFloat(), params, time)
	}

	private fun alphaChange(first: Bitmap, second: Bitmap, rows: IntRange): Int {
		var change = 0
		for (y in rows) {
			for (x in 0 until first.width) {
				change += kotlin.math.abs(Color.alpha(first.getPixel(x, y)) - Color.alpha(second.getPixel(x, y)))
			}
		}

		return change / rows.count()
	}
}
