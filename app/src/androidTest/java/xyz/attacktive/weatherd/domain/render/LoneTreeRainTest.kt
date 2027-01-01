package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class LoneTreeRainTest {
	private val rain = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0.5f,
		fogDensity = 0f,
		precipitation = Precipitation(PrecipitationKind.RAIN, 0.8f, 0.8f),
		thunder = false,
		windFactor = 0.3f
	)

	@Test
	fun impactsStayOnTheShiftedMeadowInEverySeasonAndViewport() {
		val layer = LoneTreeRain()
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
		val layer = LoneTreeRain()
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
		val layer = LoneTreeRain()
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
	fun snowAndDisabledPrecipitationProduceNoImpacts() {
		val layer = LoneTreeRain()
		val blank = createBitmap(360, 780)
		for (params in listOf(rain.copy(precipitationScale = 0f), rain.copy(precipitation = null), rain.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f)))) {
			val bitmap = frame(layer, 360, 780, params, 1f)
			assertTrue(blank.sameAs(bitmap))

			bitmap.recycle()
		}

		blank.recycle()
	}

	private fun frame(layer: LoneTreeRain, width: Int, height: Int, params: SceneParams, time: Float): Bitmap {
		val bitmap = createBitmap(width, height)
		layer.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, time)

		return bitmap
	}
}
