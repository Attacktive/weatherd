package xyz.attacktive.weatherd.domain.render

import java.io.File
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase

@RunWith(AndroidJUnit4::class)
class HotAirBalloonRenderingTest {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	private val renderer = SceneRenderer(context.resources, epochDay = 20_000L)
	private val clear = debugSceneParams(SCENE_PRESETS.first { it.name == "CLEAR" }, DayPhase.DAY, distantAircraftEnabled = false)

	@Test
	fun smallBalloonDriftsSlowlyThenLeavesTheSkyEmptyBetweenCrossings() {
		val first = balloonBounds(0f)
		val later = balloonBounds(5f)
		assertTrue(first.width() in 8..28)
		assertTrue(first.height() > first.width())
		assertTrue(first.centerY() in 100..460)
		assertTrue(later.centerX() - first.centerX() in 10..50)
		assertTrue(balloonBounds(90f).isEmpty)
		assertTrue(balloonBounds(180f).width() > 0)
	}

	@Test
	fun cloudsPartiallyObscureTheBalloon() {
		renderer.prewarmCloudTextures()
		val clouds = clear.copy(cloudiness = 0.5f, cloudSizeScale = 1.5f, sunVisible = false, birdFlockSize = BirdFlockSize.OFF)
		val flight = clouds.copy(hotAirBalloonsEnabled = true)
		val layer = HotAirBalloonLayer()
		val scene = createBitmap(360, 640)
		val reference = createBitmap(scene.width, scene.height)
		val sceneCanvas = Canvas(scene)
		val referenceCanvas = Canvas(reference)

		try {
			for (time in 0..65 step 5) {
				val seconds = time.toFloat()
				scene.eraseColor(Color.TRANSPARENT)
				reference.eraseColor(Color.TRANSPARENT)
				renderer.renderForeground(sceneCanvas, scene.width, scene.height, flight, seconds)
				renderer.renderForeground(referenceCanvas, scene.width, scene.height, clouds, seconds)
				if (scene.sameAs(reference)) {
					continue
				}

				layer.draw(referenceCanvas, scene.width.toFloat(), scene.height.toFloat(), seconds)
				if (!scene.sameAs(reference)) {
					return
				}
			}

			error("Expected a visible balloon partially covered by clouds, not painted over them")
		} finally {
			scene.recycle()
			reference.recycle()
		}
	}

	private fun balloonBounds(seconds: Float): Rect {
		val off = createBitmap(540, 960)
		val on = createBitmap(off.width, off.height)
		val bounds = Rect()

		try {
			renderer.render(Canvas(off), off.width, off.height, clear, seconds)
			renderer.render(Canvas(on), on.width, on.height, clear.copy(hotAirBalloonsEnabled = true), seconds)
			if (InstrumentationRegistry.getArguments().getString("captureBalloon") == "true") {
				File(context.filesDir, "balloon-$seconds.png").outputStream().use { on.compress(Bitmap.CompressFormat.PNG, 100, it) }
			}

			val before = IntArray(off.width)
			val after = IntArray(on.width)
			for (y in 0 until on.height) {
				off.getPixels(before, 0, off.width, 0, y, off.width, 1)
				on.getPixels(after, 0, on.width, 0, y, on.width, 1)
				for (x in after.indices) {
					if (before[x] != after[x]) {
						bounds.union(x, y, x + 1, y + 1)
					}
				}
			}
		} finally {
			off.recycle()
			on.recycle()
		}

		return bounds
	}
}
