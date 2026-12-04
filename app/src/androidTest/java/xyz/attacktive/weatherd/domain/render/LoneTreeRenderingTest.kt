package xyz.attacktive.weatherd.domain.render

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
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class LoneTreeRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
	private val layer = LoneTreeLayer(resources)
	private val clear = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, backdropScene = BackdropScene.LONE_TREE)

	@Test
	fun artworkHasExpectedDimensionsAndTransparentSky() {
		val meadows = listOf(R.drawable.lone_tree_meadow_spring, R.drawable.lone_tree_meadow_summer, R.drawable.lone_tree_meadow_autumn, R.drawable.lone_tree_meadow_winter)
		val crowns = listOf(R.drawable.lone_tree_crown_spring, R.drawable.lone_tree_crown_summer, R.drawable.lone_tree_crown_autumn, R.drawable.lone_tree_crown_winter)
		val options = BitmapFactory.Options().apply { inScaled = false }
		for ((meadowId, crownId) in meadows.zip(crowns)) {
			val meadow = BitmapFactory.decodeResource(resources, meadowId, options)!!
			val crown = BitmapFactory.decodeResource(resources, crownId, options)!!
			try {
				assertEquals(1440, meadow.width)
				assertEquals(810, meadow.height)
				assertEquals(470, crown.width)
				assertEquals(345, crown.height)
				assertEquals(0, Color.alpha(meadow.getPixel(0, 0)))
				assertEquals(0, Color.alpha(crown.getPixel(0, 0)))
				for (x in 0 until meadow.width) {
					assertEquals("meadow must not contain sky", 0, Color.alpha(meadow.getPixel(x, 0)))
				}
			} finally {
				meadow.recycle()
				crown.recycle()
			}
		}
	}

	@Test
	fun rendererDrawsTheSelectedSeasonOverTheLiveSky() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		val params = clear.copy(sunVisible = false, moonVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.SPRING)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.AUTUMN)
		val spring = createBitmap(360, 640)
		val autumn = createBitmap(360, 640)
		val sky = createBitmap(360, 640)
		try {
			renderer.render(Canvas(spring), 360, 640, params.copy(treeSeason = TreeSeason.SPRING), timeSeconds = 0f)
			renderer.render(Canvas(autumn), 360, 640, params.copy(treeSeason = TreeSeason.AUTUMN), timeSeconds = 0f)
			renderer.render(Canvas(sky), 360, 640, params.copy(backdropScene = BackdropScene.NONE), timeSeconds = 0f)
			assertEquals(sky.getPixel(180, 80), spring.getPixel(180, 80))
			assertTrue("meadow must be composed over the sky", sky.getPixel(180, 630) != spring.getPixel(180, 630))
			assertFalse("the selected season must reach the renderer", spring.sameAs(autumn))
		} finally {
			spring.recycle()
			autumn.recycle()
			sky.recycle()
		}
	}

	@Test
	fun sceneLeavesSkyOpenAndKeepsOneCenteredTreeAboveAFullWidthMeadow() {
		layer.prewarm(TreeSeason.SPRING)
		for ((width, height) in listOf(360 to 640, 360 to 780, 780 to 360, 1200 to 540)) {
			val bitmap = render(width, height, clear)
			try {
				for (x in 0 until width) {
					assertEquals("upper sky $width x $height", 0, Color.alpha(bitmap.getPixel(x, 0)))
					assertEquals("bottom meadow $width x $height", 255, Color.alpha(bitmap.getPixel(x, height - 1)))
				}

				val horizon = (0 until height).first { y -> (0 until width).count { x -> Color.alpha(bitmap.getPixel(x, y)) > 128 } > width * 0.9f }
				assertTrue("meadow horizon stays near 69% of the viewport", horizon / height.toFloat() in 0.68f..0.70f)
				// Exclude the meadow's uneven skyline; only the tree should contribute to these rows.
				val crownPixels = (0 until horizon - maxOf(3, height / 100)).flatMap { y -> (0 until width).filter { x -> Color.alpha(bitmap.getPixel(x, y)) > 128 }.map { x -> x to y } }
				assertTrue("tree rises above the horizon", crownPixels.isNotEmpty())
				val left = crownPixels.minOf { it.first }
				val right = crownPixels.maxOf { it.first }
				assertTrue("tree stays centered", left > width * 0.2f && right < width * 0.8f)
				assertTrue("tree is not stretched across a wide screen", right - left < height * 0.4f)
				val grounded = groundedPixels(bitmap)
				assertTrue("tree must connect to the meadow", crownPixels.count { grounded[it.second * width + it.first] } > crownPixels.size * 0.75f)
			} finally {
				bitmap.recycle()
			}
		}
	}

	@Test
	fun seasonsAndLightingChangePixelsWithoutFillingTheSky() {
		val seasons = listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)
		val frames = seasons.map { season ->
			layer.prewarm(season)
			render(360, 640, clear.copy(treeSeason = season))
		}

		val night = render(360, 640, clear.copy(treeSeason = TreeSeason.SPRING, dayPhase = DayPhase.NIGHT))
		try {
			for (index in 1 until frames.size) {
				assertFalse("seasons must render different artwork", frames[0].sameAs(frames[index]))
			}

			assertFalse("night must grade the artwork", frames[0].sameAs(night))
			assertEquals(0, Color.alpha(night.getPixel(0, 0)))
		} finally {
			frames.forEach { it.recycle() }
			night.recycle()
		}
	}

	private fun groundedPixels(bitmap: Bitmap): BooleanArray {
		val width = bitmap.width
		val visited = BooleanArray(width * bitmap.height)
		val queue = IntArray(visited.size)
		var start = 0
		var end = 0
		for (x in 0 until width) {
			val index = (bitmap.height - 1) * width + x
			visited[index] = true
			queue[end++] = index
		}

		while (start < end) {
			val index = queue[start++]
			val x = index % width
			val y = index / width
			for (nearY in maxOf(0, y - 1)..minOf(bitmap.height - 1, y + 1)) {
				for (nearX in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
					val neighbor = nearY * width + nearX
					if (!visited[neighbor] && Color.alpha(bitmap.getPixel(nearX, nearY)) > 32) {
						visited[neighbor] = true
						queue[end++] = neighbor
					}
				}
			}
		}

		return visited
	}

	private fun render(width: Int, height: Int, params: SceneParams): Bitmap {
		val bitmap = createBitmap(width, height)
		layer.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params)

		return bitmap
	}
}
