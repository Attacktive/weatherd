package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DayPhase

@RunWith(AndroidJUnit4::class)
class UnlockEffectRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

	@Test
	fun disabledOrInactiveUnlockEffectLeavesPixelsUntouched() {
		val effects = SceneScreenEffects(SceneRenderer(resources))
		val clear = debugSceneParams(preset("CLEAR"), DayPhase.DAY, unlockEffectEnabled = false)
		val disabledBitmap = darkCanvas()
		effects.render(Canvas(disabledBitmap), WIDTH, HEIGHT, clear, 0f, unlockEffect = UnlockEffectFrame(progress = 0.35f))

		val enabledIdleBitmap = darkCanvas()
		effects.render(Canvas(enabledIdleBitmap), WIDTH, HEIGHT, clear.copy(unlockEffectEnabled = true), 0f, unlockEffect = null)

		val finishedBitmap = darkCanvas()
		effects.render(Canvas(finishedBitmap), WIDTH, HEIGHT, clear.copy(unlockEffectEnabled = true), 0f, unlockEffect = UnlockEffectFrame(progress = 1f))

		val baseline = darkCanvas()
		assertTrue("Disabled unlock effect must not paint", disabledBitmap.sameAs(baseline))
		assertTrue("Null unlock progress must not paint", enabledIdleBitmap.sameAs(baseline))
		assertTrue("Completed unlock progress must not paint", finishedBitmap.sameAs(baseline))

		disabledBitmap.recycle()
		enabledIdleBitmap.recycle()
		finishedBitmap.recycle()
		baseline.recycle()
	}

	@Test
	fun allFiveWeatherStylesRenderVisibleFlourishesInPortraitAndLandscape() {
		val cases = listOf(
			"CLEAR" to DayPhase.DAY,
			"OVERCAST" to DayPhase.DAY,
			"RAIN" to DayPhase.DAY,
			"SNOW" to DayPhase.DAY,
			"CLEAR" to DayPhase.NIGHT
		)

		val effects = SceneScreenEffects(SceneRenderer(resources))
		for ((presetName, phase) in cases) {
			val params = debugSceneParams(preset(presetName), phase, unlockEffectEnabled = true)
			for ((w, h) in listOf(WIDTH to HEIGHT, HEIGHT to WIDTH)) {
				val baseline = createBitmap(w, h).also { it.eraseColor(BASE_COLOR) }
				val peak = createBitmap(w, h).also { it.eraseColor(BASE_COLOR) }
				effects.render(Canvas(peak), w, h, params, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f))

				val diffPixels = changedPixelCount(baseline, peak)
				assertTrue("Expected visible unlock flourish for $presetName/$phase at ${w}x$h, changed=$diffPixels", diffPixels > 120)

				baseline.recycle()
				peak.recycle()
			}
		}
	}

	@Test
	fun unlockEffectCompositesBeforeReadabilityDimmingAndOverlayLabels() {
		val params = debugSceneParams(
			preset("CLEAR"),
			DayPhase.DAY,
			unlockEffectEnabled = true,
			wallpaperDimmingStrength = 0.5f,
			overlayLabels = OverlayLabels("Clear sky", "Rome")
		)

		val actual = darkCanvas()
		SceneScreenEffects(SceneRenderer(resources)).render(Canvas(actual), WIDTH, HEIGHT, params, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f))

		val expected = darkCanvas()
		val unshaded = params.copy(wallpaperDimmingStrength = 0f, overlayLabels = null)
		SceneScreenEffects(SceneRenderer(resources)).render(Canvas(expected), WIDTH, HEIGHT, unshaded, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f))
		Canvas(expected).drawColor(Color.argb(128, 0, 0, 0))
		SceneRenderer(resources).renderOverlayLabels(Canvas(expected), WIDTH, HEIGHT, params)

		assertTrue("Unlock effect must stay behind readability dimming and overlay labels", actual.sameAs(expected))

		actual.recycle()
		expected.recycle()
	}

	@Test
	fun scrollingSunAcrossViewportCenterDoesNotSnapSunnyRays() {
		val params = debugSceneParams(
			preset("CLEAR"),
			DayPhase.DAY,
			celestialPath = CelestialPath.FIXED,
			sunHorizontalPosition = 0.5f,
			unlockEffectEnabled = true
		)

		val effects = SceneScreenEffects(SceneRenderer(resources))
		val baseline = darkCanvas()
		val sameSideStart = darkCanvas()
		val justRightOfCenter = darkCanvas()
		val justLeftOfCenter = darkCanvas()
		effects.render(Canvas(sameSideStart), WIDTH, HEIGHT, params, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f, sceneWidth = WIDTH * 2, viewportLeft = 177f))
		effects.render(Canvas(justRightOfCenter), WIDTH, HEIGHT, params, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f, sceneWidth = WIDTH * 2, viewportLeft = 179f))
		effects.render(Canvas(justLeftOfCenter), WIDTH, HEIGHT, params, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f, sceneWidth = WIDTH * 2, viewportLeft = 181f))

		assertTrue("Expected visible flourish just right of center", changedPixelCount(baseline, justRightOfCenter) > 120)
		assertTrue("Expected visible flourish just left of center", changedPixelCount(baseline, justLeftOfCenter) > 120)

		val sameSideDelta = meanChannelDelta(sameSideStart, justRightOfCenter)
		val crossCenterDelta = meanChannelDelta(justRightOfCenter, justLeftOfCenter)
		assertTrue(
			"Expected crossing midpoint ($crossCenterDelta) to match an equal same-side scroll step ($sameSideDelta)",
			crossCenterDelta <= sameSideDelta * 1.5f + 1f
		)

		baseline.recycle()
		sameSideStart.recycle()
		justRightOfCenter.recycle()
		justLeftOfCenter.recycle()
	}

	@Test
	fun topEdgeArcAndHorizontalExtremeSunsKeepBloomAnchoredAtProjectedOrigin() {
		val effects = SceneScreenEffects(SceneRenderer(resources))
		val baseline = darkCanvas()

		val topEdge = debugSceneParams(preset("CLEAR"), DayPhase.DAY, celestialPath = CelestialPath.TOP_EDGE_ARC, unlockEffectEnabled = true)
		val topEdgeBitmap = darkCanvas()
		effects.render(Canvas(topEdgeBitmap), WIDTH, HEIGHT, topEdge, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f))
		assertTrue("Expected visible TOP_EDGE_ARC flourish", changedPixelCount(baseline, topEdgeBitmap) > 120)

		val topEdgeX = (WIDTH * celestialXFraction(topEdge)).toInt().coerceIn(0, WIDTH - 1)
		assertTrue("Expected TOP_EDGE_ARC glow to peak at the top edge rather than clamped down at 6% height", brightnessAt(topEdgeBitmap, topEdgeX, 2) > brightnessAt(topEdgeBitmap, topEdgeX, 48))

		val leftSun = debugSceneParams(preset("CLEAR"), DayPhase.DAY, celestialPath = CelestialPath.FIXED, sunHorizontalPosition = 0f, unlockEffectEnabled = true)
		val leftBitmap = darkCanvas()
		effects.render(Canvas(leftBitmap), WIDTH, HEIGHT, leftSun, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f))
		val sunY = (HEIGHT * celestialYFraction(leftSun, WIDTH.toFloat(), HEIGHT.toFloat())).toInt().coerceIn(0, HEIGHT - 1)
		assertTrue("Expected left-extreme bloom to peak at x=0 rather than clamped inward", brightnessAt(leftBitmap, 0, sunY) > brightnessAt(leftBitmap, (WIDTH * 0.08f).toInt(), sunY))

		val rightSun = leftSun.copy(sunHorizontalPosition = 1f)
		val rightBitmap = darkCanvas()
		effects.render(Canvas(rightBitmap), WIDTH, HEIGHT, rightSun, 0f, unlockEffect = UnlockEffectFrame(progress = 0.32f))
		assertTrue("Expected right-extreme bloom to peak at x=width-1 rather than clamped inward", brightnessAt(rightBitmap, WIDTH - 1, sunY) > brightnessAt(rightBitmap, (WIDTH * 0.92f).toInt(), sunY))

		baseline.recycle()
		topEdgeBitmap.recycle()
		leftBitmap.recycle()
		rightBitmap.recycle()
	}

	private fun preset(name: String) = SCENE_PRESETS.first { it.name == name }

	private fun darkCanvas() = createBitmap(WIDTH, HEIGHT).also { it.eraseColor(BASE_COLOR) }

	private fun brightnessAt(bitmap: Bitmap, x: Int, y: Int): Int {
		val pixel = bitmap.getPixel(x, y)

		return Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)
	}

	private fun meanChannelDelta(first: Bitmap, second: Bitmap): Float {
		var total = 0L
		var samples = 0
		for (y in 0 until first.height step 4) {
			for (x in 0 until first.width step 4) {
				val a = first.getPixel(x, y)
				val b = second.getPixel(x, y)
				total += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
				samples++
			}
		}

		return if (samples == 0) { 0f } else { total.toFloat() / samples }
	}

	private fun changedPixelCount(first: Bitmap, second: Bitmap): Int {
		var changed = 0
		for (y in 0 until first.height step 4) {
			for (x in 0 until first.width step 4) {
				val a = first.getPixel(x, y)
				val b = second.getPixel(x, y)
				val delta = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
				if (delta >= 8) {
					changed++
				}
			}
		}

		return changed
	}

	private companion object {
		const val WIDTH = 360
		const val HEIGHT = 780
		val BASE_COLOR = Color.rgb(36, 52, 74)
	}
}
