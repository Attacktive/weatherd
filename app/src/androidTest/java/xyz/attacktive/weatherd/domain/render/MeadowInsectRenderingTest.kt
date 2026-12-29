package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class MeadowInsectRenderingTest {
	@Test
	fun beesFollowMovingFlowersAndDisappearWhenTargetsAreCleared() {
		val bees = BeeLayer()
		val targets = MeadowFlowerTargets()
		targets.add(120f, 300f)
		fun frame() = createBitmap(320, 480).also { bees.draw(Canvas(it), 320f, 480f, 8f, targets) }

		val first = frame()
		val firstBounds = bounds(first)
		assertFalse(firstBounds.isEmpty)

		targets.clear()
		targets.add(140f, 300f)
		val moved = frame()
		val movedBounds = bounds(moved)
		assertTrue(movedBounds.centerX() - firstBounds.centerX() == 20)

		targets.clear()
		assertTrue(bounds(frame()).isEmpty)
	}

	@Test
	fun beesTransferContinuouslyAcrossTripBoundaries() {
		val bees = BeeLayer()
		val targets = MeadowFlowerTargets()
		targets.add(80f, 300f)
		targets.add(220f, 300f)
		fun frame(time: Float) = createBitmap(320, 480).also { bees.draw(Canvas(it), 320f, 480f, time, targets) }

		val before = bounds(frame(7.99f))
		val after = bounds(frame(8.01f))
		assertTrue(kotlin.math.abs(before.left - after.left) <= 2)
		assertTrue(kotlin.math.abs(before.right - after.right) <= 2)
		assertFalse(frame(5f).sameAs(frame(6f)))
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun beesFollowMovingFlowersOnHardwareCanvas() {
		val bees = BeeLayer()
		val targets = MeadowFlowerTargets()
		HardwareFrameCapture(320, 480).use { capture ->
			targets.add(120f, 300f)
			val first = bounds(capture.capture { bees.draw(it, 320f, 480f, 8f, targets) })
			assertFalse(first.isEmpty)

			targets.clear()
			targets.add(140f, 300f)
			val moved = bounds(capture.capture { bees.draw(it, 320f, 480f, 8f, targets) })
			assertTrue(moved.centerX() - first.centerX() == 20)
		}
	}

	@Test
	fun butterflyRestsOnMovingFlowerAndReturnsToFlightWhenUnavailable() {
		val butterflies = ButterflyLayer()
		val targets = MeadowFlowerTargets()
		targets.add(120f, 300f)
		fun frame() = createBitmap(320, 480).also { butterflies.draw(Canvas(it), 320f, 480f, 58f, TreeSeason.SUMMER, null, targets) }

		val first = bounds(frame())
		assertTrue(first.centerX() in 115..125 && first.bottom in 295..302)

		targets.clear()
		targets.add(140f, 300f)
		val moved = bounds(frame())
		assertTrue(moved.centerX() - first.centerX() == 20)

		targets.clear()
		val flying = bounds(frame())
		assertFalse(flying == moved)
	}

	@Test
	fun flowerBiasedFirefliesFollowTargetsAndFallBackWhenUnavailable() {
		val fireflies = FireflyLayer()
		val targets = MeadowFlowerTargets()
		val params = SceneParams(dayPhase = DayPhase.NIGHT, cloudiness = 0f, treeSeason = TreeSeason.SUMMER, firefliesEnabled = true, windFactor = 0f, fogDensity = 0f, precipitation = null, thunder = false)
		fun frame() = createBitmap(320, 480).also { fireflies.draw(Canvas(it), 320f, 480f, params, 8f, targets) }

		val normal = frame()
		targets.add(120f, 300f)
		val nearFlower = frame()
		assertFalse(normal.sameAs(nearFlower))

		targets.clear()
		assertTrue(normal.sameAs(frame()))
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun rendererButterflyTouchesWindblownBlossomOnSoftwareAndTranslatedHardware() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.SUMMER)
		val params = meadowParams().copy(butterfliesEnabled = true, sceneryVerticalOffset = 0.08f)
		val flowers = LoneTreeWildflowerLayer()
		HardwareFrameCapture(720, 1280).use { hardware ->
			for (surface in listOf(null, hardware)) {
				val positions = mutableListOf<Float>()
				for (time in listOf(56.2f, 58f, 59.8f)) {
					val blossom = createBitmap(720, 1280)
					val flowerCanvas = Canvas(blossom)
					flowerCanvas.translate(-10f, -1280f * params.sceneryVerticalOffset)
					flowers.draw(flowerCanvas, 740f, 1280f, RectF(10f, 800f, 730f, 1280f), params, time)
					assertTrue("No flower target at $time", flowers.flowerTargets.count > 0)

					val x = flowers.flowerTargets.x(0) - 10f
					val y = flowers.flowerTargets.y(0)
					positions.add(x)
					assertTrue("Target misses a rendered blossom at $x,$y", hasInk(blossom, x.toInt(), y.toInt(), 3))

					fun frame(scene: SceneParams) = surface?.capture { canvas ->
						canvas.translate(-10f, 0f)
						renderer.render(canvas, 740, 1280, scene, time)
					} ?: createBitmap(720, 1280).also {
						val canvas = Canvas(it)
						canvas.translate(-10f, 0f)
						renderer.render(canvas, 740, 1280, scene, time)
					}

					val without = frame(params.copy(butterfliesEnabled = false))
					val with = frame(params)
					assertTrue("Butterfly misses the blossom at $x,$y, time $time", differsNear(without, with, x.toInt(), y.toInt(), 7, 10))

					blossom.recycle()
					without.recycle()
					with.recycle()
				}

				assertTrue("Expected blossom movement in wind", positions.max() - positions.min() > 0.1f)
			}
		}
	}

	@Test
	fun rendererFirefliesGlowNearRealFlowers() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.SUMMER)
		val params = meadowParams().copy(dayPhase = DayPhase.NIGHT, firefliesEnabled = true, sceneryVerticalOffset = 0.08f, windFactor = 0f)
		val flowers = LoneTreeWildflowerLayer()
		val blossom = createBitmap(720, 1280)
		val canvas = Canvas(blossom)
		canvas.translate(0f, -1280f * params.sceneryVerticalOffset)
		flowers.draw(canvas, 720f, 1280f, RectF(0f, 800f, 720f, 1280f), params, 8f)
		assertTrue(flowers.flowerTargets.count > 0)

		val x = flowers.flowerTargets.x(0).toInt()
		val y = flowers.flowerTargets.y(0).toInt()
		assertTrue(hasInk(blossom, x, y, 3))

		fun frame(scene: SceneParams) = createBitmap(720, 1280).also {
			renderer.render(Canvas(it), 720, 1280, scene, 8f)
		}

		val without = frame(params.copy(firefliesEnabled = false))
		val with = frame(params)
		assertTrue("No glow above real blossom at $x,$y", differsNear(without, with, x, y - 32, 30, 25))

		val biased = createBitmap(720, 1280)
		val ordinary = createBitmap(720, 1280)
		val fireflies = FireflyLayer()
		fireflies.draw(Canvas(biased), 720f, 1280f, params, 8f, flowers.flowerTargets)
		fireflies.draw(Canvas(ordinary), 720f, 1280f, params, 8f)
		assertTrue("Flower target did not affect nearby glow", differsNear(ordinary, biased, x, y - 32, 30, 25))

		blossom.recycle()
		without.recycle()
		with.recycle()
		biased.recycle()
		ordinary.recycle()
	}

	private fun meadowParams() = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0.6f, sunVisible = false, moonVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER)

	private fun hasInk(bitmap: android.graphics.Bitmap, x: Int, y: Int, radius: Int): Boolean {
		for (row in maxOf(0, y - radius)..minOf(bitmap.height - 1, y + radius)) {
			for (column in maxOf(0, x - radius)..minOf(bitmap.width - 1, x + radius)) {
				if (bitmap.getPixel(column, row) != 0) {
					return true
				}
			}
		}

		return false
	}

	private fun differsNear(first: android.graphics.Bitmap, second: android.graphics.Bitmap, x: Int, y: Int, radiusX: Int, radiusY: Int): Boolean {
		for (row in maxOf(0, y - radiusY)..minOf(first.height - 1, y + radiusY)) {
			for (column in maxOf(0, x - radiusX)..minOf(first.width - 1, x + radiusX)) {
				if (first.getPixel(column, row) != second.getPixel(column, row)) {
					return true
				}
			}
		}

		return false
	}

	private fun bounds(bitmap: android.graphics.Bitmap): Rect {
		val result = Rect()
		for (y in 0 until bitmap.height) {
			for (x in 0 until bitmap.width) {
				if (bitmap.getPixel(x, y) != 0) {
					result.union(x, y, x + 1, y + 1)
				}
			}
		}

		return result
	}
}
