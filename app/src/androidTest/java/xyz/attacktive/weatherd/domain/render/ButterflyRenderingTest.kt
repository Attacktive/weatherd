package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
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
	fun sceneTimeMovesTheCrossingAndLeavesQuietGaps() {
		val enabled = clear.copy(butterfliesEnabled = true)
		val active = render(enabled, 8f)
		assertFalse(active.sameAs(render(enabled, 8.25f)))
		assertTrue(active.sameAs(render(enabled, 8f)))
		assertTrue(render(enabled, 35f).sameAs(render(clear, 35f)))
		assertFalse(render(enabled, 61f).sameAs(render(clear, 61f)))
	}

	private fun render(params: SceneParams, seconds: Float): Bitmap {
		val bitmap = createBitmap(320, 480)
		renderer.render(Canvas(bitmap), bitmap.width, bitmap.height, params, seconds)

		return bitmap
	}
}
