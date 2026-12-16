package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class CountrysideSmokeRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
	private val renderer = SceneRenderer(resources)
	private val clear = SceneParams(DayPhase.DAY, 0f, 0f, null, false, 0f, sunVisible = false, moonVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)

	@Test
	fun plumeMovesInItsTerrainRegionAndLeavesTheRestOfTheSceneAlone() {
		for (scene in listOf(BackdropScene.ROLLING_HILLS, BackdropScene.LONE_TREE)) {
			renderer.prewarmSceneryTexture(scene)
			for ((width, height) in listOf(360 to 800, 800 to 360)) {
				val desc = "$scene ${width}x$height"
				val off = clear.copy(backdropScene = scene)
				val on = off.copy(countrysideSmokeSlotStartEpochSeconds = 100L)
				val without = render(width, height, off, 104_250L)
				val with = render(width, height, on, 104_250L)
				val later = render(width, height, on, 105_000L)
				assertFalse(desc, with.sameAs(later))
				assertTrue(desc, changedPixelsStayByField(without, with, scene))

				if (scene == BackdropScene.LONE_TREE) {
					assertOpaqueRidgeIsUnchanged(without, with, on)
				}

				without.recycle()
				with.recycle()
				later.recycle()
			}
		}
	}

	@Test
	fun plumeHasVisibleContrastInTwilightOnBothBackdrops() {
		for (scene in listOf(BackdropScene.ROLLING_HILLS, BackdropScene.LONE_TREE)) {
			renderer.prewarmSceneryTexture(scene)
			for ((phase, progress) in listOf(DayPhase.DAWN to 0.1f, DayPhase.DUSK to 0.9f)) {
				val off = clear.copy(backdropScene = scene, dayPhase = phase, celestialProgress = progress)
				val on = off.copy(countrysideSmokeSlotStartEpochSeconds = 100L)
				val without = render(360, 800, off, 104_250L)
				val with = render(360, 800, on, 104_250L)
				assertTrue("$scene $phase", changedPixelsStayByField(without, with, scene))

				without.recycle()
				with.recycle()
			}
		}
	}

	@Test
	fun unsupportedDarkAndExpiredScenesRemainUnchanged() {
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE)
		val loneTree = clear.copy(backdropScene = BackdropScene.LONE_TREE)
		val cases = listOf(clear to 104_250L, loneTree.copy(dayPhase = DayPhase.NIGHT) to 104_250L, loneTree to 110_000L)
		for ((off, epochMillis) in cases) {
			val on = off.copy(countrysideSmokeSlotStartEpochSeconds = 100L)
			val without = render(360, 800, off, epochMillis)
			val with = render(360, 800, on, epochMillis)
			assertTrue("${off.backdropScene} ${off.dayPhase} $epochMillis", without.sameAs(with))

			without.recycle()
			with.recycle()
		}
	}

	@Test
	fun settledTwilightDoesNotRevealAPlumeThatWasHiddenAtNight() {
		val scene = BackdropScene.LONE_TREE
		renderer.prewarmSceneryTexture(scene)
		val dawn = clear.copy(backdropScene = scene, dayPhase = DayPhase.DAWN)
		val burst = dawn.copy(countrysideSmokeSlotStartEpochSeconds = 100L)
		val without = render(360, 800, dawn, 104_250L)
		render(360, 800, burst.copy(dayPhase = DayPhase.NIGHT), 104_250L).recycle()
		val settledDawn = render(360, 800, burst, 104_250L, motionActive = false)
		assertTrue(without.sameAs(settledDawn))

		without.recycle()
		settledDawn.recycle()
	}

	@Test
	fun smokeSurvivesSwingChangesWhileTheOtherCrownLoads() {
		val scene = BackdropScene.LONE_TREE
		for (enabled in listOf(false, true)) {
			// Evict any spring artwork left by earlier frames.
			renderer.prewarmSceneryTexture(scene, TreeSeason.SUMMER)
			renderer.prewarmSceneryTexture(scene, TreeSeason.WINTER)
			renderer.prewarmSceneryTexture(scene, TreeSeason.SPRING, enabled)
			val current = clear.copy(backdropScene = scene, woodenSwingEnabled = enabled, countrysideSmokeSlotStartEpochSeconds = 100L)
			val requested = current.copy(woodenSwingEnabled = !enabled)
			assertFalse(renderer.isSceneryTextureReady(scene, TreeSeason.SPRING, !enabled))

			val active = render(360, 800, current, 104_250L)
			val pending = render(360, 800, requested, 104_250L)
			val settled = render(360, 800, requested, 105_250L, motionActive = false)
			renderer.prewarmSceneryTexture(scene, TreeSeason.SPRING, !enabled)
			val ready = render(360, 800, requested, 106_250L, motionActive = false)
			val expired = render(360, 800, requested, 110_000L, motionActive = false)
			try {
				assertTrue(active.sameAs(pending))
				assertTrue(active.sameAs(settled))
				assertTrue(changedPixelsStayByField(expired, ready, scene))
			} finally {
				listOf(active, pending, settled, ready, expired).forEach { it.recycle() }
			}
		}
	}

	@Test
	fun settledAnimationHoldsOnlyTheLastVisiblePlumeUntilExpiry() {
		val scene = BackdropScene.LONE_TREE
		renderer.prewarmSceneryTexture(scene)
		val dawn = clear.copy(backdropScene = scene, dayPhase = DayPhase.DAWN)
		val burst = dawn.copy(countrysideSmokeSlotStartEpochSeconds = 100L)
		val without = render(360, 800, dawn, 104_250L)
		val active = render(360, 800, burst, 104_250L)
		val settled = render(360, 800, burst, 105_250L, motionActive = false)
		val expired = render(360, 800, burst, 110_000L, motionActive = false)
		render(360, 800, burst, 104_250L).recycle()
		val slotCleared = render(360, 800, dawn, 105_250L, motionActive = false)
		assertFalse(without.sameAs(active))
		assertTrue(active.sameAs(settled))
		assertTrue(without.sameAs(expired))
		assertTrue(without.sameAs(slotCleared))

		without.recycle()
		active.recycle()
		settled.recycle()
		expired.recycle()
		slotCleared.recycle()
	}

	private fun render(width: Int, height: Int, params: SceneParams, epochMillis: Long, motionActive: Boolean = true): Bitmap {
		val image = createBitmap(width, height)
		val canvas = Canvas(image)
		renderer.renderBackdrop(canvas, width, height, params)
		renderer.renderForeground(canvas, width, height, params, 0f, celebrationEpochMillis = epochMillis, allowNewSmokePlumes = motionActive)

		return image
	}

	private fun changedPixelsStayByField(off: Bitmap, on: Bitmap, scene: BackdropScene): Boolean {
		val width = off.width
		val height = off.height
		val before = IntArray(width * height)
		val after = IntArray(before.size)
		off.getPixels(before, 0, width, 0, 0, width, height)
		on.getPixels(after, 0, width, 0, 0, width, height)
		val terrainBottom = if (scene == BackdropScene.LONE_TREE) {
			7 * height / 10
		} else {
			9 * height / 10
		}

		var changed = 0
		for (index in before.indices) {
			if (before[index] != after[index]) {
				val x = index % width
				val y = index / width
				if (x < 3 * width / 5 || y < height / 3 || y >= terrainBottom) {
					return false
				}

				val old = before[index]
				val new = after[index]
				val lumaDelta = 54 * (Color.red(new) - Color.red(old)) + 183 * (Color.green(new) - Color.green(old)) + 19 * (Color.blue(new) - Color.blue(old))
				if (kotlin.math.abs(lumaDelta) >= 8 * 256) {
					changed++
				}
			}
		}

		return changed > 20
	}

	private fun assertOpaqueRidgeIsUnchanged(off: Bitmap, on: Bitmap, params: SceneParams) {
		val terrain = createBitmap(off.width, off.height)
		val loneTree = LoneTreeLayer(resources, lazy { CountrysideSmokeLayer() })
		loneTree.draw(Canvas(terrain), off.width.toFloat(), off.height.toFloat(), params, smokeAge = null)
		for (y in (off.height * 0.67f).toInt() until (off.height * 0.71f).toInt()) {
			for (x in off.width * 3 / 5 until off.width) {
				if (Color.alpha(terrain.getPixel(x, y)) == 255) {
					assertTrue("The plume must not paint over the ridge at ($x, $y)", off.getPixel(x, y) == on.getPixel(x, y))
				}
			}
		}

		terrain.recycle()
	}
}
