package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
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
class ButterflyRenderingTest {
	private val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
	private val clear = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, sunVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)

	@Test
	fun activeCrossingIsVisibleOnEveryBackdropIncludingPopulatedPhotos() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff445566.toInt()) }
		renderer.backgroundPhoto = photo
		for (scene in BackdropScene.entries) {
			renderer.prewarmSceneryTexture(scene)

			val params = clear.copy(backdropScene = scene)
			val off = render(params, 8f)
			val on = render(params.copy(butterfliesEnabled = true), 8f)
			assertFalse(scene.name, on.sameAs(off))

			on.recycle()
			off.recycle()
		}

		renderer.backgroundPhoto = null
		photo.recycle()
	}

	@Test
	fun activeCrossingIsVisibleUnderOvercastSkies() {
		val overcast = clear.copy(cloudiness = 1f)
		val off = render(overcast, 8f)
		val on = render(overcast.copy(butterfliesEnabled = true), 8f)
		assertFalse(on.sameAs(off))

		on.recycle()
		off.recycle()
	}

	@Test
	fun sceneTimeMovesTheCrossingAndLeavesQuietGaps() {
		val enabled = clear.copy(butterfliesEnabled = true)
		val active = render(enabled, 8f)
		assertFalse(active.sameAs(render(enabled, 8.25f)))
		assertTrue(active.sameAs(render(enabled, 8f)))
		assertTrue(render(enabled, 20f).sameAs(render(clear, 20f)))
		assertFalse(render(enabled, 33f).sameAs(render(clear, 33f)))
	}

	@Test
	fun autumnSkipsTwoCrossingsThenOnlyOneButterflyReturnsToTheGrass() {
		val field = clear.copy(grassEnabled = true, grassHeightScale = 0.4f, grassMovementScale = 0f)
		val autumn = field.copy(treeSeason = TreeSeason.AUTUMN)
		assertTrue(butterflyBounds(autumn, 8f).top > 380)

		for (time in listOf(33f, 58f)) {
			assertTrue(render(autumn, time).sameAs(render(autumn.copy(butterfliesEnabled = true), time)))
		}

		assertTrue(butterflyBounds(autumn, 83f).top > 380)

		for (season in listOf(TreeSeason.SPRING, TreeSeason.SUMMER)) {
			val pair = butterflyBounds(field.copy(treeSeason = season), 33f)
			assertTrue(pair.top < 380 && pair.bottom > 380)
		}
	}

	@Test
	fun butterflyRestsOnShortGrassThenResumesItsCrossing() {
		val short = clear.copy(grassEnabled = true, grassHeightScale = 0.4f, grassMovementScale = 0f, windFactor = 0.3f)
		val flight = render(clear.copy(butterfliesEnabled = true), 8f)
		for (density in listOf(0.4f, 1.8f)) {
			val field = short.copy(grassDensityScale = density)
			val first = butterflyBounds(field, 6.5f)
			val last = butterflyBounds(field, 9.5f)
			assertTrue(first.top > 380 && first.bottom < 460)
			assertTrue(kotlin.math.abs(first.centerX() - last.centerX()) <= 1)
			assertTrue(kotlin.math.abs(first.bottom - last.bottom) <= 1)
			assertFalse(render(field.copy(butterfliesEnabled = true), 7f).sameAs(render(field.copy(butterfliesEnabled = true), 8f)))
			assertTrue(butterflyBounds(field, 2f).right < first.left)
			assertTrue(butterflyBounds(field, 14f).left > last.right)
			assertTrue(butterflyBounds(field, 33f).top < 380)
			assertTrue(butterflyBounds(field, 58f).bottom < 380)
			assertTrue(render(clear.copy(butterfliesEnabled = true), 8f).sameAs(flight))
		}
	}

	@Test
	fun unavailablePerchKeepsTheButterflyInFlightEvenAfterALanding() {
		val butterflies = ButterflyLayer()
		val grass = GrassLayer()
		val canvas = Canvas(createBitmap(320, 480))
		val field = clear.copy(grassEnabled = true)

		fun crossing(layer: GrassLayer?) = createBitmap(320, 480).also {
			butterflies.draw(Canvas(it), 320f, 480f, 8f, field.treeSeason, layer)
		}

		val flying = crossing(null)
		assertTrue(flying.sameAs(crossing(grass)))

		grass.draw(canvas, 320f, 480f, field, 8f)
		assertFalse(flying.sameAs(crossing(grass)))

		canvas.clipRect(0, 0, 0, 0)
		grass.draw(canvas, 320f, 480f, field, 8f)
		assertTrue(flying.sameAs(crossing(grass)))
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun restingButterflyFollowsDisplayedGrassOnBothCanvases() {
		val field = clear.copy(grassEnabled = true, grassMovementScale = 1f, windFactor = 0.4f)
		HardwareFrameCapture(320, 480).use { capture ->
			for (surface in listOf(null, capture)) {
				val positions = mutableSetOf<Int>()
				for (time in listOf(6.2f, 7.4f, 8.6f, 9.8f)) {
					fun draw(scene: SceneParams) = surface?.capture { renderer.render(it, 320, 480, scene, time) } ?: render(scene, time)

					val grass = draw(field)
					val bounds = differenceBounds(grass, draw(field.copy(butterfliesEnabled = true)))
					val bare = draw(field.copy(grassEnabled = false))
					val x = bounds.centerX()
					positions.add(x)
					val touching = (x - 3..x + 3).any { column ->
						(bounds.bottom..bounds.bottom + 3).any { row -> grass.getPixel(column, row) != bare.getPixel(column, row) }
					}

					assertTrue("No blade under $bounds at $time", touching)
				}

				assertTrue(positions.max() - positions.min() > 3)
			}
		}
	}

	private fun butterflyBounds(params: SceneParams, time: Float) = differenceBounds(render(params, time), render(params.copy(butterfliesEnabled = true), time))

	private fun differenceBounds(off: Bitmap, on: Bitmap): Rect {
		val bounds = Rect()
		for (y in 0 until on.height) {
			for (x in 0 until on.width) {
				if (on.getPixel(x, y) != off.getPixel(x, y)) {
					bounds.union(x, y, x + 1, y + 1)
				}
			}
		}

		assertFalse(bounds.isEmpty)

		return bounds
	}

	private fun render(params: SceneParams, seconds: Float): Bitmap {
		val bitmap = createBitmap(320, 480)
		renderer.render(Canvas(bitmap), bitmap.width, bitmap.height, params, seconds)

		return bitmap
	}
}
