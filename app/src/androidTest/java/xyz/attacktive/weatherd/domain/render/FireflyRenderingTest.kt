package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class FireflyRenderingTest {
	private val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
	private val summerNight = SceneParams(dayPhase = DayPhase.NIGHT, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, moonVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF, treeSeason = TreeSeason.SUMMER)

	@Test
	fun summerNightGlowIsVisibleOnEveryBackdropIncludingPopulatedPhotos() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff223344.toInt()) }
		renderer.backgroundPhoto = photo
		for (scene in BackdropScene.entries) {
			renderer.prewarmSceneryTexture(scene, TreeSeason.SUMMER)

			val params = summerNight.copy(backdropScene = scene)
			val off = render(params, 8f)
			val on = render(params.copy(firefliesEnabled = true), 8f)
			assertFalse(scene.name, on.sameAs(off))

			on.recycle()
			off.recycle()
		}

		renderer.backgroundPhoto = null
		photo.recycle()
	}

	@Test
	fun daylightAndWinterDrawNothing() {
		val day = summerNight.copy(dayPhase = DayPhase.DAY)
		assertTrue(render(day.copy(firefliesEnabled = true), 8f).sameAs(render(day, 8f)))

		val winter = summerNight.copy(treeSeason = TreeSeason.WINTER)
		assertTrue(render(winter.copy(firefliesEnabled = true), 8f).sameAs(render(winter, 8f)))
	}

	@Test
	fun sceneTimeMovesAndPulsesTheGlowsDeterministically() {
		val enabled = summerNight.copy(firefliesEnabled = true)
		assertTrue(render(enabled, 8f).sameAs(render(enabled, 8f)))
		assertNotEquals(glowSignature(enabled, 8f), glowSignature(enabled, 9f))
	}

	private fun glowSignature(enabled: SceneParams, seconds: Float): List<Int> {
		val on = render(enabled, seconds)
		val off = render(enabled.copy(firefliesEnabled = false), seconds)
		val changed = (0 until on.height).flatMap { y ->
			(0 until on.width).filter { x ->
				on.getPixel(x, y) != off.getPixel(x, y)
			}.map { x ->
				y * on.width + x
			}
		}

		on.recycle()
		off.recycle()

		return changed
	}

	private fun render(params: SceneParams, seconds: Float): Bitmap {
		val bitmap = createBitmap(320, 480)
		renderer.render(Canvas(bitmap), bitmap.width, bitmap.height, params, seconds)

		return bitmap
	}
}
