package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class GroundRainContactsTest {
	private val rain = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0.5f,
		fogDensity = 0f,
		precipitation = Precipitation(PrecipitationKind.RAIN, 0.8f, 0.8f),
		thunder = false,
		windFactor = 0.3f,
		backdropScene = BackdropScene.LONE_TREE
	)

	@Test
	fun loneTreeImpactsStayOnTheShiftedMeadowInEverySeasonAndViewport() {
		val layer = GroundRainContacts()
		for (season in TreeSeason.entries) {
			for ((width, height) in listOf(360 to 780, 960 to 540)) {
				for (offset in listOf(-0.15f, 0.15f)) {
					val params = rain.copy(treeSeason = season, sceneryVerticalOffset = offset)
					val frame = frame(layer, width, height, params, 1f)
					val pixels = IntArray(width * height)
					frame.getPixels(pixels, 0, width, 0, 0, width, height)
					val first = pixels.indexOfFirst { it != 0 }
					assertTrue("missing rain for $season, $width x $height, offset $offset", first >= 0)
					assertTrue("rain above meadow for $width x $height offset $offset", first / width >= height * (0.70f - offset))

					frame.recycle()
				}
			}
		}
	}

	@Test
	fun impactsChangeOverTimeAndReachBothSidesOfWideMeadow() {
		val layer = GroundRainContacts()
		val first = frame(layer, 960, 540, rain, 0f)
		val later = frame(layer, 960, 540, rain, 0.4f)
		assertFalse(first.sameAs(later))

		val pixels = IntArray(960 * 540)
		var left = false
		var right = false
		for (step in 0 until 8) {
			val bitmap = frame(layer, 960, 540, rain, step * 0.4f)
			bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
			for (index in pixels.indices) {
				if (pixels[index] != 0) {
					val x = index % bitmap.width
					left = left || x < bitmap.width / 4
					right = right || x >= bitmap.width * 3 / 4
				}
			}

			bitmap.recycle()
		}

		assertTrue(left)
		assertTrue(right)

		first.recycle()
		later.recycle()
	}

	@Test
	fun ripplesAppearAlongTheDirtPathAndSplashesAppearOnTheGrass() {
		val layer = GroundRainContacts()
		val width = 360
		val height = 780
		val meadowScale = height / 2560f
		val meadowWidth = minOf(width.toFloat(), 1440f * meadowScale)
		val meadowLeft = (width - meadowWidth) * 0.5f
		var innerPathPixels = 0
		var outerGrassPixels = 0
		val pixels = IntArray(width * height)

		for (step in 0 until 8) {
			val bitmap = frame(layer, width, height, rain, step * 0.25f)
			bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
			for (y in (height * 0.72f).toInt() until height) {
				val refY = y / meadowScale
				for (x in 0 until width) {
					if (pixels[y * width + x] != 0) {
						if (isOnLoneTreeDirtPath(x.toFloat(), refY, meadowLeft, meadowWidth, widthMargin = 0.5f)) {
							innerPathPixels++
						} else if (!isOnLoneTreeDirtPath(x.toFloat(), refY, meadowLeft, meadowWidth, widthMargin = 1.35f)) {
							outerGrassPixels++
						}
					}
				}
			}

			bitmap.recycle()
		}

		assertTrue("expected puddle ripples strictly inside the dirt path, got $innerPathPixels", innerPathPixels > 40)
		assertTrue("expected rain splashes strictly outside the dirt path verge, got $outerGrassPixels", outerGrassPixels > 40)
	}

	@Test
	fun villageImpactsStayBelowTheFencesInBothOrientations() {
		val layer = GroundRainContacts()
		val villageRain = rain.copy(backdropScene = BackdropScene.VILLAGE)
		for ((width, height) in listOf(360 to 780, 960 to 540)) {
			for (offset in listOf(-0.15f, 0.15f)) {
				val params = villageRain.copy(sceneryVerticalOffset = offset)
				val frame = frame(layer, width, height, params, 1f)
				val pixels = IntArray(width * height)
				frame.getPixels(pixels, 0, width, 0, 0, width, height)
				val first = pixels.indexOfFirst { it != 0 }
				val fenceScreenY = loneTreeMeadowScreenY(VILLAGE_WET_LANE_START_ART, height.toFloat(), offset)
				assertTrue("missing Village rain for $width x $height offset $offset", first >= 0)
				assertTrue("Village impacts rose above the fence line at y=${first / width} (fence=$fenceScreenY)", first / width >= fenceScreenY - height * 0.03f)

				frame.recycle()
			}
		}
	}

	@Test
	fun villageRipplesAppearOnTheLaneAndSplashesAppearOnTheMeadow() {
		val layer = GroundRainContacts()
		val villageRain = rain.copy(backdropScene = BackdropScene.VILLAGE)
		val width = 360
		val height = 780
		val meadowScale = height / 2560f
		val meadowWidth = minOf(width.toFloat(), 1440f * meadowScale)
		val meadowLeft = (width - meadowWidth) * 0.5f
		var innerLanePixels = 0
		var outerGrassPixels = 0
		val pixels = IntArray(width * height)

		for (step in 0 until 8) {
			val bitmap = frame(layer, width, height, villageRain, step * 0.25f)
			bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
			for (y in (height * 0.74f).toInt() until height) {
				val refY = y / meadowScale
				for (x in 0 until width) {
					if (pixels[y * width + x] != 0) {
						if (isOnVillageDirtPath(x.toFloat(), refY, meadowLeft, meadowWidth, widthMargin = 0.5f)) {
							innerLanePixels++
						} else if (!isOnVillageDirtPath(x.toFloat(), refY, meadowLeft, meadowWidth, widthMargin = 1.35f)) {
							outerGrassPixels++
						}
					}
				}
			}

			bitmap.recycle()
		}

		assertTrue("expected puddle ripples strictly inside the Village dirt lane, got $innerLanePixels", innerLanePixels > 40)
		assertTrue("expected rain splashes strictly outside the Village dirt lane verge, got $outerGrassPixels", outerGrassPixels > 40)
	}

	@Test
	fun treescapeSplashesStayOnTheShiftedMeadowAcrossOrientations() {
		val layer = GroundRainContacts()
		val treescapeRain = rain.copy(backdropScene = BackdropScene.TREESCAPE)
		val first = frame(layer, 360, 780, treescapeRain, 0f)
		val later = frame(layer, 360, 780, treescapeRain, 0.4f)
		assertFalse("Treescape splashes should animate over time", first.sameAs(later))

		first.recycle()
		later.recycle()

		for ((width, height) in listOf(360 to 780, 960 to 540)) {
			for (offset in listOf(-0.15f, 0.15f)) {
				val params = treescapeRain.copy(sceneryVerticalOffset = offset)
				val frame = frame(layer, width, height, params, 1f)
				val pixels = IntArray(width * height)
				frame.getPixels(pixels, 0, width, 0, 0, width, height)
				val firstPixel = pixels.indexOfFirst { it != 0 }
				val meadowScale = width / TREESCAPE_MEADOW_ART_WIDTH
				val meadowTop = height - minOf(TREESCAPE_MEADOW_ART_HEIGHT * meadowScale, height * 0.34f)
				val expectedTop = meadowTop - height * offset
				assertTrue("missing Treescape splashes for $width x $height offset $offset", firstPixel >= 0)
				assertTrue("Treescape splash rose above meadow at y=${firstPixel / width} (top=$expectedTop)", firstPixel / width >= expectedTop - height * 0.02f)

				frame.recycle()
			}
		}
	}

	@Test
	fun rollingHillsSplashesStayOnForegroundGrassSlopeAndSkipWideCroppedLandscape() {
		val layer = GroundRainContacts()
		val hillsRain = rain.copy(backdropScene = BackdropScene.ROLLING_HILLS)
		val first = frame(layer, 360, 780, hillsRain, 0f)
		val later = frame(layer, 360, 780, hillsRain, 0.4f)
		assertFalse("Rolling hills splashes should animate over time", first.sameAs(later))

		first.recycle()
		later.recycle()

		val width = 360
		val height = 780
		val artScale = maxOf(width / ROLLING_HILLS_ART_WIDTH, height * 0.28f / ROLLING_HILLS_ART_HEIGHT)
		val artHeight = ROLLING_HILLS_ART_HEIGHT * artScale
		val artTop = height - minOf(artHeight, height * 2f / 3f)
		val artBottom = artTop + artHeight
		val pixels = IntArray(width * height)
		for (offset in listOf(0f, 0.15f)) {
			val shifted = hillsRain.copy(sceneryVerticalOffset = offset)
			var splashPixels = 0
			for (step in 0 until 6) {
				val bitmap = frame(layer, width, height, shifted, step * 0.3f)
				bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
				for (index in pixels.indices) {
					if (pixels[index] != 0) {
						splashPixels++
						val x = index % width
						val y = index / width
						val u = x.toFloat() / width
						val slopeY = groundScreenY(artTop + rollingHillsGrassTopV(u) * artHeight, artTop, artBottom, height.toFloat(), offset)
						assertTrue("Rolling hills splash at ($x, $y) offset=$offset rose above foreground grass slope ($slopeY)", y >= slopeY - height * 0.04f)
					}
				}

				bitmap.recycle()
			}

			assertTrue("expected visible Rolling hills grass splashes in portrait offset=$offset, got $splashPixels", splashPixels > 40)
		}

		val blankLandscape = createBitmap(780, 360)
		val landscapeFrame = frame(layer, 780, 360, hillsRain, 1f)
		assertTrue("wide landscape crops foreground grass below screen and should draw no floating splashes", blankLandscape.sameAs(landscapeFrame))

		blankLandscape.recycle()
		landscapeFrame.recycle()
	}

	@Test
	fun snowDisabledPrecipitationAndUnsupportedBackdropsProduceNoImpacts() {
		val layer = GroundRainContacts()
		val blank = createBitmap(360, 780)
		val inactiveCases = listOf(
			rain.copy(precipitationScale = 0f),
			rain.copy(precipitation = null),
			rain.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f)),
			rain.copy(backdropScene = BackdropScene.NONE),
			rain.copy(backdropScene = BackdropScene.LAKE),
			rain.copy(backdropScene = BackdropScene.ALPINE_SUMMIT),
			rain.copy(backdropScene = BackdropScene.CLOUD_MOUNTAINS),
			rain.copy(backdropScene = BackdropScene.MISTY_FOREST)
		)

		for (params in inactiveCases) {
			val bitmap = frame(layer, 360, 780, params, 1f)
			assertTrue("unexpected impacts for ${params.backdropScene}, ${params.precipitation}", blank.sameAs(bitmap))

			bitmap.recycle()
		}

		blank.recycle()
	}

	private fun frame(layer: GroundRainContacts, width: Int, height: Int, params: SceneParams, time: Float): Bitmap {
		val bitmap = createBitmap(width, height)
		layer.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, time)

		return bitmap
	}
}
