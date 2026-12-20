package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class GroundHazeRenderingTest {
	private val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
	private val clearDawn = SceneParams(dayPhase = DayPhase.DAWN, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, sunVisible = false, moonVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF, treeSeason = TreeSeason.SPRING)

	@Test
	fun dawnAndNightGroundHazeIsVisibleOnEveryBackdropIncludingPopulatedPhotos() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff223344.toInt()) }
		renderer.backgroundPhoto = photo
		for (phase in listOf(DayPhase.DAWN, DayPhase.NIGHT)) {
			for (scene in BackdropScene.entries) {
				renderer.prewarmSceneryTexture(scene, TreeSeason.SPRING)

				val params = clearDawn.copy(dayPhase = phase, backdropScene = scene)
				val off = render(params, 8f)
				val on = render(params.copy(groundHazeEnabled = true), 8f)
				assertFalse("${phase.name}-${scene.name}", on.sameAs(off))

				on.recycle()
				off.recycle()
			}
		}

		renderer.backgroundPhoto = null
		photo.recycle()
	}

	@Test
	fun intensityScalesGroundHazeFromInvisibleToStrongerThanDefault() {
		for (phase in listOf(DayPhase.DAWN, DayPhase.NIGHT)) {
			val base = clearDawn.copy(dayPhase = phase)
			val normal = hazeDelta(base).lowerBandIntensity
			assertEquals(0L, hazeDelta(base.copy(groundHazeIntensityScale = 0f)).lowerBandIntensity)
			assertTrue(normal > hazeDelta(base.copy(groundHazeIntensityScale = 0.5f)).lowerBandIntensity)
			assertTrue(hazeDelta(base.copy(groundHazeIntensityScale = 2f)).lowerBandIntensity > normal)
		}
	}

	@Test
	fun daylightAndDenseFogDrawNothing() {
		val day = clearDawn.copy(dayPhase = DayPhase.DAY)
		assertTrue(render(day.copy(groundHazeEnabled = true), 8f).sameAs(render(day, 8f)))

		val fog = clearDawn.copy(fogDensity = 1f)
		assertTrue(render(fog.copy(groundHazeEnabled = true), 8f).sameAs(render(fog, 8f)))
	}

	@Test
	fun dawnGroundHazeIsStrongerThanNightAndHugsLowerBand() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff223344.toInt()) }
		renderer.backgroundPhoto = photo
		val photoDawn = clearDawn.copy(backdropScene = BackdropScene.PHOTO)
		val dawnDelta = hazeDelta(photoDawn)
		val nightDelta = hazeDelta(photoDawn.copy(dayPhase = DayPhase.NIGHT))
		renderer.backgroundPhoto = null
		photo.recycle()

		assertEquals(0L, dawnDelta.upperSkyIntensity)
		assertEquals(0L, nightDelta.upperSkyIntensity)
		assertTrue("Expected night ground haze to draw visibly", nightDelta.lowerBandIntensity > 0L)
		assertTrue("Expected dawn ground haze (${dawnDelta.lowerBandIntensity}) to be stronger than night (${nightDelta.lowerBandIntensity})", dawnDelta.lowerBandIntensity > nightDelta.lowerBandIntensity)
	}

	@Test
	fun grassDrawsInFrontOfGroundHaze() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff112233.toInt()) }
		renderer.backgroundPhoto = photo
		val base = clearDawn.copy(backdropScene = BackdropScene.PHOTO, grassMovementScale = 0f, grassDensityScale = 1.8f, grassHeightScale = 1.3f)
		val bare = render(base, 8f)
		val hazeOnly = render(base.copy(groundHazeEnabled = true), 8f)
		val grassOnly = render(base.copy(grassEnabled = true), 8f)
		val hazeWithGrass = render(base.copy(groundHazeEnabled = true, grassEnabled = true), 8f)
		renderer.backgroundPhoto = null
		photo.recycle()

		var unchangedGrassOverHazePixels = 0
		var visibleHazeGapPixels = 0
		for (y in (bare.height * 0.72f).toInt() until bare.height) {
			for (x in 0 until bare.width) {
				val barePixel = bare.getPixel(x, y)
				val hazePixel = hazeOnly.getPixel(x, y)
				val grassPixel = grassOnly.getPixel(x, y)
				val combinedPixel = hazeWithGrass.getPixel(x, y)
				if (hazePixel != barePixel) {
					if (grassPixel != barePixel && combinedPixel == grassPixel) {
						unchangedGrassOverHazePixels++
					} else if (grassPixel == barePixel && combinedPixel == hazePixel) {
						visibleHazeGapPixels++
					}
				}
			}
		}

		bare.recycle()
		hazeOnly.recycle()
		grassOnly.recycle()
		hazeWithGrass.recycle()

		assertTrue("Expected opaque grass pixels to occlude ground haze (matched=$unchangedGrassOverHazePixels)", unchangedGrassOverHazePixels > 500)
		assertTrue("Expected ground haze to remain visible in gaps behind grass (gaps=$visibleHazeGapPixels)", visibleHazeGapPixels > 500)
	}

	@Test
	fun changingWindSpeedAdvancesDriftContinuouslyWithoutTeleporting() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff112233.toInt()) }
		renderer.backgroundPhoto = photo
		val calm = clearDawn.copy(backdropScene = BackdropScene.PHOTO, groundHazeEnabled = true, windFactor = 0f)
		val windy = calm.copy(windFactor = 1f)
		val before = render(calm, 60f)
		val afterSmallStep = render(windy, 60.016f)
		val freshWindy = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources).also {
			it.backgroundPhoto = photo
		}

		val teleported = createBitmap(320, 480).also { bitmap ->
			freshWindy.render(Canvas(bitmap), bitmap.width, bitmap.height, windy, 60.016f)
		}

		renderer.backgroundPhoto = null
		freshWindy.backgroundPhoto = null
		photo.recycle()

		val continuousDiff = totalRgbDiff(before, afterSmallStep)
		val jumpDiff = totalRgbDiff(before, teleported)

		before.recycle()
		afterSmallStep.recycle()
		teleported.recycle()

		assertTrue("Expected continuous wind change ($continuousDiff) to move far less than a fresh teleport ($jumpDiff)", continuousDiff * 5L < jumpDiff)
	}

	private fun totalRgbDiff(first: Bitmap, second: Bitmap): Long {
		var total = 0L
		for (y in 0 until first.height) {
			for (x in 0 until first.width) {
				val a = first.getPixel(x, y)
				val b = second.getPixel(x, y)
				if (a != b) {
					total += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
				}
			}
		}

		return total
	}

	private fun hazeDelta(base: SceneParams): HazeDelta {
		val off = render(base.copy(groundHazeEnabled = false), 8f)
		val on = render(base.copy(groundHazeEnabled = true), 8f)
		val splitY = on.height / 2
		var upper = 0L
		var lower = 0L
		for (y in 0 until on.height) {
			for (x in 0 until on.width) {
				val onPixel = on.getPixel(x, y)
				val offPixel = off.getPixel(x, y)
				if (onPixel != offPixel) {
					val diff = abs(Color.red(onPixel) - Color.red(offPixel)) + abs(Color.green(onPixel) - Color.green(offPixel)) + abs(Color.blue(onPixel) - Color.blue(offPixel))
					if (y < splitY) {
						upper += diff
					} else {
						lower += diff
					}
				}
			}
		}

		on.recycle()
		off.recycle()

		return HazeDelta(upper, lower)
	}

	private fun render(params: SceneParams, seconds: Float): Bitmap {
		val bitmap = createBitmap(320, 480)
		renderer.render(Canvas(bitmap), bitmap.width, bitmap.height, params, seconds)

		return bitmap
	}

	private data class HazeDelta(val upperSkyIntensity: Long, val lowerBandIntensity: Long)
}
