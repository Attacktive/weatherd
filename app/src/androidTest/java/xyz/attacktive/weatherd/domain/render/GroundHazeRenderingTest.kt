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
		val hazeOnly = render(clearDawn.copy(groundHazeEnabled = true), 8f)
		val hazeWithGrass = render(clearDawn.copy(groundHazeEnabled = true, grassEnabled = true), 8f)
		assertFalse(hazeWithGrass.sameAs(hazeOnly))

		hazeOnly.recycle()
		hazeWithGrass.recycle()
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
