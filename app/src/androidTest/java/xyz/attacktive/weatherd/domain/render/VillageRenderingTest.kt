package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.roundToInt
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class VillageRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
	private val layer = VillageLayer(resources)
	private val clear = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		backdropScene = BackdropScene.VILLAGE
	)

	@Test
	fun artworkHasExpectedDimensionsTransparentSkyAndOpaqueWindowAnchors() {
		val scenes = listOf(R.drawable.village_scene_spring, R.drawable.village_scene_summer, R.drawable.village_scene_autumn, R.drawable.village_scene_winter)
		val extensions = listOf(R.drawable.village_extension_spring, R.drawable.village_extension_summer, R.drawable.village_extension_autumn, R.drawable.village_extension_winter)
		val options = BitmapFactory.Options().apply { inScaled = false }

		for (index in scenes.indices) {
			val scene = BitmapFactory.decodeResource(resources, scenes[index], options)!!
			val extension = BitmapFactory.decodeResource(resources, extensions[index], options)!!
			try {
				assertEquals(1440, scene.width)
				assertEquals(960, scene.height)
				assertEquals(1440, extension.width)
				assertEquals(960, extension.height)

				for (x in 0 until scene.width) {
					assertEquals("village scene must not contain sky", 0, Color.alpha(scene.getPixel(x, 0)))
					assertEquals("village extension must not contain sky", 0, Color.alpha(extension.getPixel(x, 0)))
				}

				val texture = resources.getResourceEntryName(scenes[index])
				for (window in villageWindows) {
					val px = (window.centerX * scene.width).roundToInt().coerceIn(0, scene.width - 1)
					val py = (window.centerY * scene.height).roundToInt().coerceIn(0, scene.height - 1)
					val alpha = Color.alpha(scene.getPixel(px, py))
					assertTrue("$texture window ($px, $py) has alpha $alpha", alpha >= 220)
				}
			} finally {
				scene.recycle()
				extension.recycle()
			}
		}
	}

	@Test
	fun villageDrawsInLowerRegionAndPreservesUpperSky() {
		val renderer = SceneRenderer(resources)
		renderer.prewarmSceneryTexture(BackdropScene.VILLAGE, TreeSeason.SPRING)

		val sky = createBitmap(360, 640)
		val village = createBitmap(360, 640)
		try {
			renderer.render(Canvas(sky), 360, 640, clear.copy(backdropScene = BackdropScene.NONE), timeSeconds = 0f)
			renderer.render(Canvas(village), 360, 640, clear.copy(treeSeason = TreeSeason.SPRING), timeSeconds = 0f)

			var upperChanged = 0
			for (y in 0 until 360) {
				for (x in 0 until 360) {
					if (sky.getPixel(x, y) != village.getPixel(x, y)) {
						upperChanged++
					}
				}
			}

			assertEquals("upper sky must stay untouched by Village scenery", 0, upperChanged)

			var lowerChanged = 0
			for (y in 420 until 640) {
				for (x in 0 until 360) {
					if (sky.getPixel(x, y) != village.getPixel(x, y)) {
						lowerChanged++
					}
				}
			}

			assertTrue("village terrain should cover the lower region", lowerChanged > 40_000)
		} finally {
			sky.recycle()
			village.recycle()
		}
	}

	@Test
	fun seasonsProduceDistinctVillageRenders() {
		val seasons = listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)
		val bitmaps = seasons.map { season ->
			layer.prewarm(season)
			renderLayer(360, 640, clear.copy(treeSeason = season))
		}

		try {
			for (i in bitmaps.indices) {
				for (j in i + 1 until bitmaps.size) {
					assertFalse("${seasons[i]} and ${seasons[j]} should differ", bitmaps[i].sameAs(bitmaps[j]))
				}
			}
		} finally {
			bitmaps.forEach { it.recycle() }
		}
	}

	@Test
	fun wideLandscapeExtendsSidewaysAcrossBothFlanks() {
		layer.prewarm(TreeSeason.SPRING)
		val wide = renderLayer(1280, 720, clear.copy(treeSeason = TreeSeason.SPRING))
		try {
			assertTrue("left flank meadow should be opaque", Color.alpha(wide.getPixel(40, 680)) >= 240)
			assertTrue("center meadow should be opaque", Color.alpha(wide.getPixel(640, 680)) >= 240)
			assertTrue("right flank meadow should be opaque", Color.alpha(wide.getPixel(1240, 680)) >= 240)
			assertEquals("sky above horizon stays transparent", 0, Color.alpha(wide.getPixel(640, 100)))
		} finally {
			wide.recycle()
		}
	}

	@Test
	fun windowsGlowWarmlyAtNightAndAttenuateWithFog() {
		layer.prewarm(TreeSeason.WINTER)
		val clearNight = renderLayer(720, 1280, clear.copy(dayPhase = DayPhase.NIGHT, treeSeason = TreeSeason.WINTER))
		val foggyNight = renderLayer(720, 1280, clear.copy(dayPhase = DayPhase.NIGHT, treeSeason = TreeSeason.WINTER, fogDensity = 1f))
		val darkNight = renderLayer(720, 1280, clear.copy(dayPhase = DayPhase.NIGHT, treeSeason = TreeSeason.WINTER, nightBrightnessScale = 0f))
		try {
			val heroWindow = villageWindows.first { it.radius >= 0.01f }
			val paneX = (heroWindow.x0 + heroWindow.centerX) * 0.5f
			val paneY = (heroWindow.y0 + heroWindow.centerY) * 0.5f
			val wx = (paneX * 720f).roundToInt()
			val wy = (1280f * (1600f / 2560f) + 1280f * (960f / 2560f) * paneY).roundToInt()

			val clearPixel = clearNight.getPixel(wx, wy)
			val fogPixel = foggyNight.getPixel(wx, wy)
			val darkPixel = darkNight.getPixel(wx, wy)

			assertTrue("lit window should be warm amber (R > B)", Color.red(clearPixel) > Color.blue(clearPixel) + 40)
			assertTrue("lit window should be bright at clear night", Color.red(clearPixel) > 150)
			assertTrue("dense fog should reduce warm window chroma", abs(Color.red(fogPixel) - Color.blue(fogPixel)) < abs(Color.red(clearPixel) - Color.blue(clearPixel)))
			assertTrue("zero night brightness should dim windows", Color.red(darkPixel) < Color.red(clearPixel) - 80)
		} finally {
			clearNight.recycle()
			foggyNight.recycle()
			darkNight.recycle()
		}
	}

	@Test
	fun chimneyWispsAnimateBendWithWindAndClearInRain() {
		layer.prewarm(TreeSeason.WINTER)
		val calm0 = renderLayer(720, 1280, clear.copy(treeSeason = TreeSeason.WINTER), timeSeconds = 0f)
		val calmLater = renderLayer(720, 1280, clear.copy(treeSeason = TreeSeason.WINTER), timeSeconds = 2.5f)
		val windy0 = renderLayer(720, 1280, clear.copy(treeSeason = TreeSeason.WINTER, windFactor = 1f, windScale = 1.6f), timeSeconds = 0f)
		val rainy0 = renderLayer(720, 1280, clear.copy(treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.RAIN, 0.7f, 0.7f)), timeSeconds = 0f)
		try {
			// Sample the transparent sky band directly above the back-center chimney and far ridge.
			val xStart = 345
			val xEnd = 405
			val yStart = 815
			val yEnd = 838

			var calmAlphaSum = 0L
			var calmWeightedX = 0L
			var windyAlphaSum = 0L
			var windyWeightedX = 0L
			var rainyAlphaSum = 0L
			var animatedPixels = 0

			for (y in yStart..yEnd) {
				for (x in xStart..xEnd) {
					val calmPixel = calm0.getPixel(x, y)
					val laterPixel = calmLater.getPixel(x, y)
					val windyPixel = windy0.getPixel(x, y)
					val rainyPixel = rainy0.getPixel(x, y)

					val calmAlpha = Color.alpha(calmPixel)
					val windyAlpha = Color.alpha(windyPixel)
					calmAlphaSum += calmAlpha
					calmWeightedX += calmAlpha.toLong() * x
					windyAlphaSum += windyAlpha
					windyWeightedX += windyAlpha.toLong() * x
					rainyAlphaSum += Color.alpha(rainyPixel)

					if (calmPixel != laterPixel) {
						animatedPixels++
					}
				}
			}

			assertTrue("clear winter sky above chimney should contain visible wisps", calmAlphaSum > 200L)
			assertEquals("rain must suppress chimney wisps", 0L, rainyAlphaSum)
			assertTrue("chimney wisps should animate over time", animatedPixels > 20)
			assertTrue("windy winter sky above chimney should still contain wisps", windyAlphaSum > 100L)

			val calmCentroid = calmWeightedX.toFloat() / calmAlphaSum
			val windyCentroid = windyWeightedX.toFloat() / windyAlphaSum
			assertTrue("wind should bend smoke plume downwind ($calmCentroid -> $windyCentroid)", windyCentroid > calmCentroid + 3f)
		} finally {
			calm0.recycle()
			calmLater.recycle()
			windy0.recycle()
			rainy0.recycle()
		}
	}

	@Test
	fun chimneyWispsSlewOpacityAndBendGraduallyAcrossForwardWindStep() {
		val slewedLayer = VillageLayer(resources).apply { prewarm(TreeSeason.WINTER) }
		val instantLayer = VillageLayer(resources).apply { prewarm(TreeSeason.WINTER) }
		val calmWinter = clear.copy(treeSeason = TreeSeason.WINTER, windFactor = 0f, windScale = 1f)
		val galeWinter = clear.copy(treeSeason = TreeSeason.WINTER, windFactor = 1f, windScale = 2f)

		val calm0 = renderWith(slewedLayer, 720, 1280, calmWinter, timeSeconds = 0f)
		val slewedStep = renderWith(slewedLayer, 720, 1280, galeWinter, timeSeconds = 0.05f)
		val instantStep = renderWith(instantLayer, 720, 1280, galeWinter, timeSeconds = 0.05f)
		val settledStep = renderWith(slewedLayer, 720, 1280, galeWinter, timeSeconds = 1.0f)
		try {
			val slewedStats = sampleSkyBand(slewedStep)
			val instantStats = sampleSkyBand(instantStep)
			val settledStats = sampleSkyBand(settledStep)

			assertTrue("slewed wind step should retain higher opacity than an instantaneous wind drop (${slewedStats.alphaSum} vs ${instantStats.alphaSum})", slewedStats.alphaSum > instantStats.alphaSum)
			assertTrue("slewed wind step should bend less downwind than an instantaneous jump (${slewedStats.centroidX} vs ${instantStats.centroidX})", slewedStats.centroidX + 2f < instantStats.centroidX)
			assertTrue("continued forward time should finish bending downwind (${slewedStats.centroidX} -> ${settledStats.centroidX})", settledStats.centroidX > slewedStats.centroidX + 2f)
		} finally {
			calm0.recycle()
			slewedStep.recycle()
			instantStep.recycle()
			settledStep.recycle()
		}
	}

	private fun sampleSkyBand(bitmap: Bitmap): SkyBandStats {
		var alphaSum = 0L
		var weightedX = 0L
		for (y in 810..834) {
			for (x in 340..435) {
				val alpha = Color.alpha(bitmap.getPixel(x, y))
				alphaSum += alpha
				weightedX += alpha.toLong() * x
			}
		}

		assertTrue("sampled sky band should contain smoke pixels", alphaSum > 100L)

		return SkyBandStats(alphaSum, weightedX.toFloat() / alphaSum)
	}

	private class SkyBandStats(val alphaSum: Long, val centroidX: Float)

	private fun renderWith(target: VillageLayer, width: Int, height: Int, params: SceneParams, timeSeconds: Float): Bitmap {
		val bitmap = createBitmap(width, height)
		target.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, timeSeconds)

		return bitmap
	}

	@Test
	fun optionalForegroundTreesAndGrassLayerInFrontOfVillage() {
		val renderer = SceneRenderer(resources)
		val baseParams = clear.copy(treeSeason = TreeSeason.SPRING)
		val withTrees = baseParams.copy(treesEnabled = true)
		val withGrass = baseParams.copy(grassEnabled = true)
		renderer.prewarmSceneryTexture(BackdropScene.VILLAGE, TreeSeason.SPRING)
		renderer.prewarmTreeTextures(withTrees)

		val bare = createBitmap(360, 640)
		val trees = createBitmap(360, 640)
		val grass = createBitmap(360, 640)
		try {
			renderer.render(Canvas(bare), 360, 640, baseParams, timeSeconds = 0f)
			renderer.render(Canvas(trees), 360, 640, withTrees, timeSeconds = 0f)
			renderer.render(Canvas(grass), 360, 640, withGrass, timeSeconds = 0f)

			assertFalse("optional foreground trees must draw over Village", bare.sameAs(trees))
			assertFalse("optional foreground grass must draw over Village", bare.sameAs(grass))
		} finally {
			bare.recycle()
			trees.recycle()
			grass.recycle()
		}
	}

	@Test
	fun villageLanternLightsTheLaneWithoutAddingTheLoneTreeDog() {
		layer.prewarm(TreeSeason.SPRING)
		val night = clear.copy(dayPhase = DayPhase.NIGHT, treeSeason = TreeSeason.SPRING)
		val off = renderLayer(720, 1280, night)
		val on = renderLayer(720, 1280, night.copy(loneTreeWalkerEnabled = true))
		try {
			assertTrue("bright lamp below the left hand", maxChannel(on, 319, 1015, 326, 1026) > 200)
			assertTrue("warm light reaches the lane", Color.red(on.getPixel(321, 1039)) > Color.red(off.getPixel(321, 1039)) + 30)
			assertEquals("no following dog or lingering light", 0, countRegionPixelDiffs(off, on, 1054, 1090))
		} finally {
			off.recycle()
			on.recycle()
		}
	}

	@Test
	fun grandparentsStayBesideTheLaneOnWideAndNarrowMeadows() {
		for (season in listOf(TreeSeason.SPRING, TreeSeason.WINTER)) {
			layer.prewarm(season)
			val params = clear.copy(treeSeason = season, villageAnimalsEnabled = true, loneTreeWalkerEnabled = true)
			for ((width, height) in listOf(540 to 1200, 1280 to 720)) {
				val without = renderLayer(width, height, params)
				val with = renderLayer(width, height, params.copy(villageGrandparentsEnabled = true))
				try {
					val sceneWidth = minOf(width.toFloat(), height * 0.5625f)
					val left = (width - sceneWidth) / 2f
					val area = IntArray(width * height)
					val baseline = IntArray(width * height)
					with.getPixels(area, 0, width, 0, 0, width, height)
					without.getPixels(baseline, 0, width, 0, 0, width, height)
					var visible = 0
					for (index in area.indices) {
						if (area[index] != baseline[index]) {
							val x = (index % width - left) / sceneWidth
							val y = (index / width).toFloat() / height
							assertTrue("outside the right meadow at $x, $y", x in 0.64f..0.74f && y in 0.74f..0.79f)

							visible++
						}
					}

					assertTrue("missing bench in $season at $width x $height", visible > 80)
				} finally {
					without.recycle()
					with.recycle()
				}
			}
		}
	}

	@Test
	fun grandparentsShelterInPrecipitationThunderFogAndAtNight() {
		layer.prewarm(TreeSeason.SPRING)
		val day = clear.copy(treeSeason = TreeSeason.SPRING)
		val showers = PrecipitationKind.entries.map { day.copy(precipitation = Precipitation(it, 0.6f, 0.5f)) }
		for (scene in showers + listOf(day.copy(thunder = true), day.copy(fogDensity = 0.8f), day.copy(dayPhase = DayPhase.NIGHT))) {
			val off = renderLayer(540, 960, scene)
			val on = renderLayer(540, 960, scene.copy(villageGrandparentsEnabled = true))
			try {
				assertTrue("unexpected outdoor visitors in ${scene.dayPhase}, ${scene.precipitation}", off.sameAs(on))
			} finally {
				off.recycle()
				on.recycle()
			}
		}
	}

	@Test
	fun villageAnimalsDrawInYardAnimateOverTimeAndShelterInRain() {
		layer.prewarm(TreeSeason.SPRING)
		val baseDay = clear.copy(treeSeason = TreeSeason.SPRING)
		val withPets = baseDay.copy(villageAnimalsEnabled = true)
		val rainy = baseDay.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		val foggy = baseDay.copy(fogDensity = 0.8f)
		val night = baseDay.copy(dayPhase = DayPhase.NIGHT)

		val disabledDay = renderLayer(720, 1280, baseDay, timeSeconds = 0f)
		val disabledAt29 = renderLayer(720, 1280, baseDay, timeSeconds = 29f)
		val enabledAt0 = renderLayer(720, 1280, withPets, timeSeconds = 0f)
		val enabledAt29 = renderLayer(720, 1280, withPets, timeSeconds = 29f)
		val rainyDisabled = renderLayer(720, 1280, rainy, timeSeconds = 0f)
		val rainyEnabled = renderLayer(720, 1280, rainy.copy(villageAnimalsEnabled = true), timeSeconds = 0f)
		val foggyDisabled = renderLayer(720, 1280, foggy, timeSeconds = 0f)
		val foggyEnabled = renderLayer(720, 1280, foggy.copy(villageAnimalsEnabled = true), timeSeconds = 0f)
		val nightDisabled = renderLayer(720, 1280, night, timeSeconds = 0f)
		val nightEnabled = renderLayer(720, 1280, night.copy(villageAnimalsEnabled = true), timeSeconds = 0f)
		val darkNightEnabled = renderLayer(720, 1280, night.copy(villageAnimalsEnabled = true, nightBrightnessScale = 0f), timeSeconds = 0f)
		try {
			assertFalse("enabled animals must draw in the Village yard", disabledDay.sameAs(enabledAt0))
			assertEquals("meadow below cottages must stay static without animals", 0, countRegionPixelDiffs(disabledDay, disabledAt29, top = 990, bottom = 1280))
			assertTrue("animals must animate inside the meadow below chimney smoke", countRegionPixelDiffs(enabledAt0, enabledAt29, top = 990, bottom = 1280) > 100)
			assertTrue("rain must shelter Village animals indoors", rainyDisabled.sameAs(rainyEnabled))
			assertTrue("dense fog must shelter Village animals indoors", foggyDisabled.sameAs(foggyEnabled))
			assertFalse("animals must remain visible resting at night", nightDisabled.sameAs(nightEnabled))

			val catX = (720f * 0.305f).roundToInt()
			val catY = (1280f * (1600f / 2560f) + 1280f * (960f / 2560f) * 0.435f).roundToInt()
			val normalLuma = averageLuma(nightEnabled, catX - 10, catY - 10, catX + 10, catY + 2)
			val darkLuma = averageLuma(darkNightEnabled, catX - 10, catY - 10, catX + 10, catY + 2)
			assertTrue("zero night brightness must dim animals ($darkLuma vs $normalLuma)", darkLuma < normalLuma - 4f)
			assertEquals("zero night brightness must leave no lit shadow or rim pixels", 0, maxChannel(darkNightEnabled, catX - 24, catY - 24, catX + 24, catY + 12))
		} finally {
			disabledDay.recycle()
			disabledAt29.recycle()
			enabledAt0.recycle()
			enabledAt29.recycle()
			rainyDisabled.recycle()
			rainyEnabled.recycle()
			foggyDisabled.recycle()
			foggyEnabled.recycle()
			nightDisabled.recycle()
			nightEnabled.recycle()
			darkNightEnabled.recycle()
		}
	}

	@Test
	fun villageAnimalsKeepUpperSkyUntouchedAndStayVisibleInLandscape() {
		val renderer = SceneRenderer(resources)
		renderer.prewarmSceneryTexture(BackdropScene.VILLAGE, TreeSeason.SPRING)

		val sky = createBitmap(360, 640)
		val village = createBitmap(360, 640)
		val landscapeBare = renderLayer(1280, 720, clear.copy(treeSeason = TreeSeason.SPRING), timeSeconds = 10f)
		val landscapePets = renderLayer(1280, 720, clear.copy(treeSeason = TreeSeason.SPRING, villageAnimalsEnabled = true), timeSeconds = 10f)
		try {
			renderer.render(Canvas(sky), 360, 640, clear.copy(backdropScene = BackdropScene.NONE), timeSeconds = 10f)
			renderer.render(Canvas(village), 360, 640, clear.copy(treeSeason = TreeSeason.SPRING, villageAnimalsEnabled = true), timeSeconds = 10f)

			var upperChanged = 0
			for (y in 0 until 360) {
				for (x in 0 until 360) {
					if (sky.getPixel(x, y) != village.getPixel(x, y)) {
						upperChanged++
					}
				}
			}

			assertEquals("upper sky must stay untouched by Village animals", 0, upperChanged)
			assertFalse("animals must remain visible in wide landscape", landscapeBare.sameAs(landscapePets))
			assertEquals("sky above horizon stays transparent in landscape", 0, Color.alpha(landscapePets.getPixel(640, 100)))
		} finally {
			sky.recycle()
			village.recycle()
			landscapeBare.recycle()
			landscapePets.recycle()
		}
	}

	private fun countRegionPixelDiffs(first: Bitmap, second: Bitmap, top: Int, bottom: Int): Int {
		var diffs = 0
		for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(first.height)) {
			for (x in 0 until first.width) {
				if (first.getPixel(x, y) != second.getPixel(x, y)) {
					diffs++
				}
			}
		}

		return diffs
	}

	private fun averageLuma(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Float {
		var sum = 0.0
		var count = 0
		for (y in top.coerceAtLeast(0)..bottom.coerceAtMost(bitmap.height - 1)) {
			for (x in left.coerceAtLeast(0)..right.coerceAtMost(bitmap.width - 1)) {
				val pixel = bitmap.getPixel(x, y)
				sum += 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)
				count++
			}
		}

		return if (count > 0) { (sum / count).toFloat() } else { 0f }
	}

	private fun maxChannel(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int {
		var peak = 0
		for (y in top.coerceAtLeast(0)..bottom.coerceAtMost(bitmap.height - 1)) {
			for (x in left.coerceAtLeast(0)..right.coerceAtMost(bitmap.width - 1)) {
				val pixel = bitmap.getPixel(x, y)
				peak = maxOf(peak, Color.red(pixel), Color.green(pixel), Color.blue(pixel))
			}
		}

		return peak
	}

	@Test
	fun rainAddsWetSheenAlongTheDirtLaneWithoutTouchingWellOrFences() {
		layer.prewarm(TreeSeason.SUMMER, wetPathNeeded = true)
		val baseRain = clear.copy(
			treeSeason = TreeSeason.SUMMER,
			precipitation = Precipitation(PrecipitationKind.RAIN, 0.85f, 0.85f)
		)

		val dryLane = renderLayer(720, 1280, baseRain.copy(precipitationScale = 0f))
		val wetLane = renderLayer(720, 1280, baseRain)
		val liftedDry = renderLayer(720, 1280, baseRain.copy(precipitationScale = 0f, sceneryVerticalOffset = 0.15f))
		val liftedWet = renderLayer(720, 1280, baseRain.copy(sceneryVerticalOffset = 0.15f))
		try {
			var laneChanged = 0
			var outerGrassChanged = 0
			for (y in 1040 until 1260 step 2) {
				val refY = y * 2f
				val centerX = (villageLaneCenterX(refY) * 0.5f).toInt()
				for (dx in -30..30 step 2) {
					val x = (centerX + dx).coerceIn(0, 719)
					if (dryLane.getPixel(x, y) != wetLane.getPixel(x, y)) {
						laneChanged++
					}
				}

				for (x in 40..180 step 4) {
					if (dryLane.getPixel(x, y) != wetLane.getPixel(x, y)) {
						outerGrassChanged++
					}
				}
			}

			val fenceRow = (1922f * 0.5f).toInt()
			val upperSquareChanged = countRegionPixelDiffs(dryLane, wetLane, top = 800, bottom = fenceRow)
			val topFadeY = (VILLAGE_WET_LANE_START_ART * 0.5f).toInt() + 1
			val topFadeCenter = (villageLaneCenterX(topFadeY * 2f) * 0.5f).toInt()
			var maxTopFadeDiff = 0
			for (dx in -20..20) {
				val dryPixel = dryLane.getPixel(topFadeCenter + dx, topFadeY)
				val wetPixel = wetLane.getPixel(topFadeCenter + dx, topFadeY)
				maxTopFadeDiff = maxOf(
					maxTopFadeDiff,
					abs(Color.red(dryPixel) - Color.red(wetPixel)),
					abs(Color.green(dryPixel) - Color.green(wetPixel)),
					abs(Color.blue(dryPixel) - Color.blue(wetPixel))
				)
			}

			assertTrue("expected wet sheen along the Village dirt lane, changed=$laneChanged", laneChanged > 350)
			assertEquals("wet lane must not spill onto the outer meadow grass", 0, outerGrassChanged)
			assertEquals("wet lane must stay strictly below the fences, bushes, and well", 0, upperSquareChanged)
			assertTrue("top of wet lane must fade in gently without a hard puddle sheen edge (maxDiff=$maxTopFadeDiff)", maxTopFadeDiff <= 4)
			assertFalse("lifted rain scene must still show wet dirt lane sheen", liftedDry.sameAs(liftedWet))
		} finally {
			listOf(dryLane, wetLane, liftedDry, liftedWet).forEach { it.recycle() }
		}
	}

	@Test
	fun villageAnimalsFadeUniformlyInModerateFogWithoutInternalOverdraw() {
		val misty = clear.copy(treeSeason = TreeSeason.SPRING, villageAnimalsEnabled = true, fogDensity = 0.5f)
		val expectedAlpha = (255f * villageAnimalsVisibility(misty)).roundToInt()
		val animalsLayer = VillageAnimalsLayer()
		val sceneDestination = android.graphics.RectF(0f, 800f, 720f, 1280f)

		// Sample across sitting, stretching, walking, sniffing, lane play-bow, and resting postures.
		for (timeSeconds in listOf(0f, 5.5f, 10f, 18f, 23f, 45f)) {
			val bitmap = createBitmap(720, 1280)
			try {
				animalsLayer.draw(Canvas(bitmap), sceneDestination, misty, timeSeconds = timeSeconds, lighting = null)

				var maxAlpha = 0
				for (y in 800 until 1280) {
					for (x in 0 until 720) {
						maxAlpha = maxOf(maxAlpha, Color.alpha(bitmap.getPixel(x, y)))
					}
				}

				assertTrue("moderate fog must still draw visible animals at t=$timeSeconds ($maxAlpha)", maxAlpha >= expectedAlpha - 4)
				assertTrue("moderate fog must not compound overlapping fills past layer alpha at t=$timeSeconds ($maxAlpha > $expectedAlpha)", maxAlpha <= expectedAlpha + 2)
			} finally {
				bitmap.recycle()
			}
		}
	}

	private fun renderLayer(width: Int, height: Int, params: SceneParams, timeSeconds: Float = 0f): Bitmap {
		val bitmap = createBitmap(width, height)
		layer.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, timeSeconds)

		return bitmap
	}
}
