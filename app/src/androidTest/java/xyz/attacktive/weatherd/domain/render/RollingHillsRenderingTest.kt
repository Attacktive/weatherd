package xyz.attacktive.weatherd.domain.render

import java.io.File
import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeStyle

@RunWith(AndroidJUnit4::class)
class RollingHillsRenderingTest {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	private val renderer = SceneRenderer(context.resources, epochDay = 20_000L)
	private val day = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		backdropScene = BackdropScene.ROLLING_HILLS,
		sunVisible = false,
		moonVisible = false,
		distantAircraftEnabled = false,
		birdFlockSize = BirdFlockSize.OFF
	)

	@Test
	fun artworkMatchesGroundRainDimensions() {
		val options = BitmapFactory.Options().apply { inScaled = false }
		val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.rolling_hills, options)!!
		try {
			assertEquals(ROLLING_HILLS_ART_WIDTH.toInt(), bitmap.width)
			assertEquals(ROLLING_HILLS_ART_HEIGHT.toInt(), bitmap.height)
		} finally {
			bitmap.recycle()
		}
	}

	@Test
	fun hillsCoverBottomWithoutReplacingLiveSkyAtDifferentSurfaceSizes() {
		renderer.prewarmSceneryTexture(BackdropScene.ROLLING_HILLS)
		for ((width, height) in listOf(360 to 780, 780 to 360, 720 to 780)) {
			val hills = render(width, height, day)
			val sky = render(width, height, day.copy(backdropScene = BackdropScene.NONE))
			try {
				assertEquals("The live sky must remain visible above the hills", sky.getPixel(width / 2, height / 8), hills.getPixel(width / 2, height / 8))
				if (width > height) {
					assertNotEquals("Wide screens should show terrain above the midpoint", sky.getPixel(width / 2, height * 9 / 20), hills.getPixel(width / 2, height * 9 / 20))
				}

				for (x in listOf(width / 8, width / 2, width * 7 / 8)) {
					assertNotEquals("The landscape must reach the bottom across the surface", sky.getPixel(x, height - 2), hills.getPixel(x, height - 2))
				}
			} finally {
				hills.recycle()
				sky.recycle()
			}
		}
	}

	@Test
	fun hillsRespondToWeatherAndTransitionContinuouslyAtPhaseBoundaries() {
		renderer.prewarmSceneryTexture(BackdropScene.ROLLING_HILLS)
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
			val y = 778
			assertTrue("Night must darken the ground", luminance(night.getPixel(x, y)) < luminance(daylight.getPixel(x, y)))
			assertNotEquals("Storm light must change the ground", daylight.getPixel(x, y), overcast.getPixel(x, y))
			assertTrue("Dawn must start at night lighting", channelDifference(night.getPixel(x, y), dawnStart.getPixel(x, y)) <= 1)
			assertTrue("Dusk must end at night lighting", channelDifference(night.getPixel(x, y), duskEnd.getPixel(x, y)) <= 1)
			assertTrue("Dawn must finish at daylight lighting", channelDifference(daylight.getPixel(x, y), dawnEnd.getPixel(x, y)) <= 1)
			assertTrue("Dusk must start at daylight lighting", channelDifference(daylight.getPixel(x, y), duskStart.getPixel(x, y)) <= 1)
			for ((phase, lowSun) in listOf("Dawn" to dawnLowSun, "Dusk" to duskLowSun)) {
				var warmthGain = 0L
				var opaquePixels = 0
				for (sampleY in 600 until 780) {
					for (sampleX in 0 until 360) {
						val clear = daylight.getPixel(sampleX, sampleY)
						val warm = lowSun.getPixel(sampleX, sampleY)
						if (Color.alpha(clear) == 255 && Color.alpha(warm) == 255) {
							warmthGain += (Color.red(warm) - Color.blue(warm)) - (Color.red(clear) - Color.blue(clear))
							opaquePixels++
						}
					}
				}

				assertTrue("$phase must retain opaque terrain", opaquePixels > 0)
				assertTrue("$phase low sun must shift the terrain toward red relative to blue", warmthGain > 0)
			}
		} finally {
			listOf(daylight, night, overcast, dawnStart, duskEnd, dawnEnd, duskStart, dawnLowSun, duskLowSun).forEach { it.recycle() }
		}
	}

	@Test
	fun hilltopWindowsGlowAfterSunsetAndDimInFog() {
		renderer.prewarmSceneryTexture(BackdropScene.ROLLING_HILLS)
		val night = day.copy(dayPhase = DayPhase.NIGHT, nightBrightnessScale = 1f)
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			fun windowWarmth(params: SceneParams): Int {
				val bitmap = render(width, height, params)
				val top = height - minOf(width * 589f / 845f, height * 2f / 3f)
				val x = (width * 0.674f).toInt()
				val y = (top + width * 72f / 845f).toInt()
				var warmth = 0
				for (row in y - 2..y + 2) {
					for (column in x - 2..x + 2) {
						val color = bitmap.getPixel(column, row)
						warmth = maxOf(warmth, Color.red(color) - Color.blue(color))
					}
				}

				bitmap.recycle()

				return warmth
			}

			val lit = windowWarmth(night)
			assertTrue("Warm windows at night", lit > 30)
			assertTrue("Fog dims windows", lit > windowWarmth(night.copy(fogDensity = 1f)))
			assertTrue("Dusk reaches night strength", abs(lit - windowWarmth(night.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f))) <= 2)
		}
	}

	@Test
	fun optionalTreesRemainIndependentOfHills() {
		val withTrees = day.copy(treesEnabled = true)
		renderer.prewarmSceneryTexture(BackdropScene.ROLLING_HILLS)
		renderer.prewarmTreeTextures(withTrees)
		val bare = render(360, 780, day)
		val wooded = render(360, 780, withTrees)
		try {
			var changed = 0
			for (y in 390 until 780) {
				for (x in 0 until 360) {
					if (bare.getPixel(x, y) != wooded.getPixel(x, y)) {
						changed++
					}
				}
			}

			assertTrue("Enabling optional trees must add them over the landscape", changed > 360 * 780 / 20)
		} finally {
			bare.recycle()
			wooded.recycle()
		}
	}

	@Test
	fun captureFullScenesWhenRequested() {
		val capture = InstrumentationRegistry.getArguments().getString("rollingHillsEvidence") ?: return
		renderer.prewarmSceneryTexture(BackdropScene.ROLLING_HILLS)
		renderer.prewarmCloudTextures()
		renderer.prewarmMoonPhase(day.moonPhase)
		val sample = day.copy(sunVisible = true, moonVisible = true)
		for (style in TreeStyle.entries) {
			val still = sample.copy(treesEnabled = true, treeStyle = style)
			val windy = still.copy(windFactor = 1f)
			renderer.prewarmTreeTextures(still)
			val bitmap = createBitmap(360, 780)
			val canvas = Canvas(bitmap)
			val timings = Array(2) { LongArray(32) }
			for (frame in -8 until 32) {
				for (index in 0..1) {
					val params = if (index == 0) { still } else { windy }
					val start = System.nanoTime()
					renderer.render(canvas, 360, 780, params, timeSeconds = frame * 0.1f)
					if (frame >= 0) {
						timings[index][frame] = System.nanoTime() - start
					}

					if (index == 1 && (frame == 0 || frame == 15)) {
						File(context.getExternalFilesDir(null), "rolling_hills_${capture}_${style}_$frame.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
					}
				}
			}

			bitmap.recycle()
			android.util.Log.i("RollingHills", "$style median software frame ns: still=${timings[0].sorted()[16]} windy=${timings[1].sorted()[16]}")
		}

		val scenes = mapOf(
			"day" to sample,
			"dawn" to sample.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.4f),
			"dusk" to sample.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.5f),
			"night" to sample.copy(dayPhase = DayPhase.NIGHT),
			"fog" to sample.copy(fogDensity = 0.8f),
			"storm" to sample.copy(cloudiness = 1f, thunder = true, precipitation = Precipitation(PrecipitationKind.RAIN, 0.8f, 0.8f))
		)

		for ((width, height) in listOf(360 to 780, 780 to 360, 720 to 780)) {
			for ((name, params) in scenes) {
				val bitmap = render(width, height, params)
				try {
					File(context.getExternalFilesDir(null), "rolling_hills_${capture}_${name}_${width}x$height.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
				} finally {
					bitmap.recycle()
				}
			}
		}
	}

	private fun render(width: Int, height: Int, params: SceneParams): Bitmap {
		val bitmap = createBitmap(width, height)
		renderer.render(Canvas(bitmap), width, height, params, timeSeconds = 0f)

		return bitmap
	}

	private fun foreground(params: SceneParams): Bitmap {
		val bitmap = createBitmap(360, 780)
		renderer.renderForeground(Canvas(bitmap), 360, 780, params, timeSeconds = 0f)

		return bitmap
	}

	private fun luminance(color: Int) = Color.red(color) + Color.green(color) + Color.blue(color)

	private fun channelDifference(first: Int, second: Int) = maxOf(
		abs(Color.red(first) - Color.red(second)),
		abs(Color.green(first) - Color.green(second)),
		abs(Color.blue(first) - Color.blue(second))
	)
}
