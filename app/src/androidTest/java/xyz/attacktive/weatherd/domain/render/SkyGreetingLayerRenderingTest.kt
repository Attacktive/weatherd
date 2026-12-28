package xyz.attacktive.weatherd.domain.render

import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import android.content.res.Configuration
import android.graphics.Bitmap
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
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase

@RunWith(AndroidJUnit4::class)
class SkyGreetingLayerRenderingTest {
	private val greeting = SkyGreeting(1L, "BUON POMERIGGIO", 3)
	private val base = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY).copy(skyGreeting = greeting)

	@Test
	fun nullNegativeAndExpiredFramesAreEmpty() {
		for ((params, elapsed) in listOf(base.copy(skyGreeting = null) to 2000L, base to -1L, base to 5400L)) {
			val bitmap = render(360, 780, params, elapsed)
			try {
				assertEquals(0L, alphaSum(bitmap))
			} finally {
				bitmap.recycle()
			}
		}
	}

	@Test
	fun cubesCascadeSettleAndFade() {
		val frames = listOf(300L, 1000L, 1600L, 2500L, 5000L).map { render(360, 780, base, it) }
		try {
			val early = alphaSum(frames[0])
			val middle = alphaSum(frames[1])
			val settled = alphaSum(frames[2])
			assertTrue("The first cube must enter visibly", early > 0)
			assertTrue("More cubes must enter progressively", middle > early)
			assertTrue("All cubes must settle into view", settled > middle)
			assertTrue("The greeting must remain readable throughout the hold", frames[2].sameAs(frames[3]))
			assertTrue("The greeting must fade after the hold", alphaSum(frames[4]) in 1 until settled)
		} finally {
			frames.forEach { it.recycle() }
		}
	}

	@Test
	fun preferredHeightMovesTheCubesWithinTheAvailableSky() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			fun firstRow(position: Float): Int {
				val params = base.copy(backdropScene = BackdropScene.LONE_TREE, skyGreeting = greeting.copy(verticalPosition = position))
				val bitmap = render(width, height, params, 2000L)
				try {
					return (0 until height).first { y ->
						(0 until width).any { x -> Color.alpha(bitmap.getPixel(x, y)) > 0 }
					}
				} finally {
					bitmap.recycle()
				}
			}

			val upper = firstRow(0f)
			val middle = firstRow(0.2f)
			val lower = firstRow(1f)
			assertTrue(upper >= height * 0.05f - 1 && upper < middle)
			assertEquals(height * 0.1f, (middle - firstRow(0.1f)).toFloat(), 1f)
			assertTrue(lower > middle && lower < height * 0.4f)
		}
	}

	@Test
	fun longTranslationsStayInHighSkyWithReadableLettersInBothOrientations() {
		for ((width, height) in listOf(320 to 640, 640 to 320)) {
			for (text in listOf("BUON POMERIGGIO", "こんにちは")) {
				val params = base.copy(skyGreeting = greeting.copy(text = text), backdropScene = BackdropScene.LONE_TREE, sceneryVerticalOffset = 0.15f)
				val bitmap = render(width, height, params, 2000L)
				try {
					var colored = 0
					var dark = 0
					for (y in 0 until height) {
						for (x in 0 until width) {
							val pixel = bitmap.getPixel(x, y)
							if (Color.alpha(pixel) == 0) {
								continue
							}

							colored++
							assertTrue("Artwork must remain inside the high sky", insideHighSky(x, y, width, height))

							if (isLetterInk(pixel)) {
								dark++
							}
						}
					}

					assertTrue("The translated greeting must be visible", colored > 100)
					assertTrue("Contrasting letter ink must be visible", dark > 5)
				} finally {
					bitmap.recycle()
				}
			}
		}
	}

	private fun insideHighSky(x: Int, y: Int, width: Int, height: Int) = y >= height * 0.12f && y < height * 0.48f && x > 0 && x < width - 1

	private fun isLetterInk(pixel: Int) = Color.red(pixel) < 100 && Color.green(pixel) < 100 && Color.blue(pixel) < 120

	@Test
	fun labelsAndWeatherNoticesDoNotCoverTheGreeting() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
		val labels = OverlayLabels("Clear", "Rome")
		val night = base.copy(skyGreeting = greeting.copy(text = "GOOD NIGHT"))
		val stale = WeatherNotice(1_000_000L, "Rome")
		val cases = listOf(
			night.copy(weatherNotice = stale),
			base.copy(weatherNotice = WeatherNotice.UNAVAILABLE),
			night.copy(overlayLabels = labels, weatherNotice = stale),
			night.copy(skyGreeting = greeting.copy(verticalPosition = 0f), overlayLabels = labels, weatherNotice = stale),
			night.copy(skyGreeting = greeting.copy(verticalPosition = 1f), overlayLabels = labels, labelVerticalPosition = 0.32f, weatherNotice = stale),
			night.copy(overlayLabels = labels, labelVerticalPosition = 0.28f),
			night.copy(overlayLabels = labels, labelVerticalPosition = 0.20f, weatherNotice = stale),
			base.copy(overlayLabels = labels, labelVerticalPosition = 0.35f)
		)

		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			for (params in cases) {
				val overlay = createBitmap(width, height)
				val ordinary = createBitmap(width, height)
				val visible = createBitmap(width, height)
				try {
					renderer.renderForeground(Canvas(ordinary), width, height, params, 0f, includeOverlayLabels = false)
					for (elapsed in listOf(300L, 2000L)) {
						visible.eraseColor(Color.TRANSPARENT)
						renderer.renderForeground(Canvas(visible), width, height, params, 0f, includeOverlayLabels = false, skyGreetingElapsedMillis = elapsed)
						overlay.eraseColor(Color.TRANSPARENT)
						renderer.renderOverlayLabels(Canvas(overlay), width, height, params)
						var changed = 0
						for (y in 0 until height) {
							for (x in 0 until width) {
								if (visible.getPixel(x, y) != ordinary.getPixel(x, y)) {
									assertEquals("Overlay hides greeting at $x,$y in ${width}x$height", 0, Color.alpha(overlay.getPixel(x, y)))

									changed++
								}
							}
						}

						assertTrue("Greeting must remain visible", changed > 10)
					}
				} finally {
					overlay.recycle()
					ordinary.recycle()
					visible.recycle()
				}
			}
		}
	}

	@Test
	fun landscapeCloudMountainsUseTheTransparentSummitMarginButDeferWhenRaised() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
		val params = base.copy(backdropScene = BackdropScene.CLOUD_MOUNTAINS, skyGreeting = greeting.copy(text = "GOOD NIGHT"))
		renderer.prewarmSceneryTexture(params.backdropScene)
		val plain = createBitmap(780, 360)
		val visible = createBitmap(780, 360)
		try {
			assertTrue(renderer.canFitSkyGreeting(780, 360, params))
			assertFalse(renderer.canFitSkyGreeting(780, 360, params.copy(sceneryVerticalOffset = 0.15f)))
			assertTrue(renderer.canFitSkyGreeting(780, 360, params.copy(sceneryVerticalOffset = -0.15f, overlayLabels = OverlayLabels("Clear", "Rome"))))

			renderer.renderForeground(Canvas(plain), 780, 360, params, 0f, includeOverlayLabels = false)
			renderer.renderForeground(Canvas(visible), 780, 360, params, 0f, includeOverlayLabels = false, skyGreetingElapsedMillis = 2000L)
			assertEquals(9, letterColumns(visible, plain, 41))
		} finally {
			plain.recycle()
			visible.recycle()
		}
	}

	@Test
	fun raisedTreescapeDoesNotHideAnyLetterInk() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
		val params = base.copy(backdropScene = BackdropScene.TREESCAPE, sceneryVerticalOffset = 0.15f, skyGreeting = greeting.copy(text = "GOOD NIGHT"), overlayLabels = OverlayLabels("Clear", "Rome"), labelVerticalPosition = 0.2f)
		renderer.prewarmSceneryTexture(params.backdropScene, params.treeSeason)
		val sky = createBitmap(780, 1000)
		val scene = createBitmap(780, 1000)
		try {
			renderer.renderForeground(Canvas(sky), 780, 1000, params, 0f, includeOverlayLabels = false, skyGreetingElapsedMillis = 2000L)
			renderer.renderForeground(Canvas(scene), 780, 1000, params.copy(skyGreeting = null), 0f, includeOverlayLabels = false)
			assertEquals(9, letterColumns(sky, scene, 315))
		} finally {
			sky.recycle()
			scene.recycle()
		}
	}

	@Test
	fun largeStaleNoticeLeavesReadableCubesAndBothWarningLinesInLandscape() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val resources = context.createConfigurationContext(Configuration().apply { fontScale = 2f }).resources
		val renderer = SceneRenderer(resources)
		val params = base.copy(skyGreeting = greeting.copy(text = "GOOD NIGHT"), overlayLabels = OverlayLabels("Clear", "Rome"), weatherNotice = WeatherNotice(1_000_000L, "Rome"))
		val plain = createBitmap(780, 360)
		val visible = createBitmap(780, 360)
		val overlay = createBitmap(780, 360)
		try {
			renderer.renderForeground(Canvas(plain), 780, 360, params, 0f, includeOverlayLabels = false)
			renderer.renderForeground(Canvas(visible), 780, 360, params, 0f, includeOverlayLabels = false, skyGreetingElapsedMillis = 2000L)
			renderer.renderOverlayLabels(Canvas(overlay), 780, 360, params)
			assertEquals(9, letterColumns(visible, plain, 144))
			assertTrue((0 until 360).count { Color.alpha(overlay.getPixel(390, it)) > 0 } > 85)

			for (y in 0 until 360) {
				for (x in 0 until 780) {
					if (visible.getPixel(x, y) != plain.getPixel(x, y)) {
						assertEquals(0, Color.alpha(overlay.getPixel(x, y)))
					}
				}
			}
		} finally {
			plain.recycle()
			visible.recycle()
			overlay.recycle()
		}
	}

	@Test
	fun largeStaleNoticeStaysOnScreenAndClearAtLowAndTightGreetingPositions() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val resources = context.createConfigurationContext(Configuration().apply { fontScale = 2f }).resources
		val renderer = SceneRenderer(resources)
		val notice = WeatherNotice(1_000_000L, "Rome")
		val labels = OverlayLabels("Clear", "Rome")
		val cases = listOf(
			1f to 0.74f,
			0.25f to 0.68f,
			0.25f to 0.69f,
			0.25f to 0.66f,
			1f to 0.85f,
			0f to 0.74f
		)

		val baseline = createBitmap(780, 360)
		val plain = createBitmap(780, 360)
		val visible = createBitmap(780, 360)
		val labelsOnly = createBitmap(780, 360)
		val overlay = createBitmap(780, 360)
		try {
			renderer.renderOverlayLabels(Canvas(baseline), 780, 360, base.copy(skyGreeting = null, overlayLabels = null, weatherNotice = notice))
			val expectedNoticeHeight = (0 until 360).count { Color.alpha(baseline.getPixel(390, it)) > 0 }
			assertTrue("Baseline stale notice must span both lines", expectedNoticeHeight > 85)

			for ((greetingPosition, labelPosition) in cases) {
				val params = base.copy(
					skyGreeting = greeting.copy(text = "GOOD NIGHT", verticalPosition = greetingPosition),
					overlayLabels = labels,
					labelVerticalPosition = labelPosition,
					weatherNotice = notice
				)

				plain.eraseColor(Color.TRANSPARENT)
				visible.eraseColor(Color.TRANSPARENT)
				labelsOnly.eraseColor(Color.TRANSPARENT)
				overlay.eraseColor(Color.TRANSPARENT)
				renderer.renderForeground(Canvas(plain), 780, 360, params, 0f, includeOverlayLabels = false)
				renderer.renderForeground(Canvas(visible), 780, 360, params, 0f, includeOverlayLabels = false, skyGreetingElapsedMillis = 2000L)
				renderer.renderOverlayLabels(Canvas(labelsOnly), 780, 360, params.copy(weatherNotice = null))
				renderer.renderOverlayLabels(Canvas(overlay), 780, 360, params)
				assertEquals("All letters must remain readable at greeting=$greetingPosition labels=$labelPosition", 9, letterColumns(visible, plain, 144))

				val noticeRows = (0 until 360).count { y ->
					val pixel = overlay.getPixel(390, y)

					Color.alpha(pixel) > 0 && pixel != labelsOnly.getPixel(390, y)
				}

				assertTrue("Stale notice clipped at greeting=$greetingPosition labels=$labelPosition ($noticeRows vs $expectedNoticeHeight)", abs(noticeRows - expectedNoticeHeight) <= 1)

				for (y in 0 until 360) {
					for (x in 0 until 780) {
						if (visible.getPixel(x, y) != plain.getPixel(x, y)) {
							assertEquals("Overlay covered greeting at $x,$y (greeting=$greetingPosition labels=$labelPosition)", 0, Color.alpha(overlay.getPixel(x, y)))
						}

						if (Color.alpha(labelsOnly.getPixel(x, y)) > 0) {
							assertEquals("Notice covered labels at $x,$y (greeting=$greetingPosition labels=$labelPosition)", labelsOnly.getPixel(x, y), overlay.getPixel(x, y))
						}
					}
				}
			}
		} finally {
			baseline.recycle()
			plain.recycle()
			visible.recycle()
			labelsOnly.recycle()
			overlay.recycle()
		}
	}

	private fun letterColumns(visible: Bitmap, plain: Bitmap, skyBottom: Int): Int {
		var count = 0
		var inkWidth = 0
		for (x in 0 until visible.width) {
			val ink = (0 until skyBottom).any { y ->
				val pixel = visible.getPixel(x, y)

				pixel != plain.getPixel(x, y) && Color.alpha(pixel) > 200 && Color.red(pixel) < 100 && Color.blue(pixel) < 120
			}

			if (ink) {
				inkWidth++
			} else {
				if (inkWidth >= 2) {
					count++
				}

				inkWidth = 0
			}
		}

		return count
	}

	@Test
	fun raisedLoneTreeKeepsItsLandscapeAndShowsTheGreeting() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val renderer = SceneRenderer(instrumentation.targetContext.resources)
		val params = base.copy(backdropScene = BackdropScene.LONE_TREE, sceneryVerticalOffset = 0.15f)
		renderer.prewarmSceneryTexture(params.backdropScene, params.treeSeason)
		for ((width, height) in listOf(320 to 640, 640 to 320)) {
			fun scene(elapsed: Long) = createBitmap(width, height).also {
				val canvas = Canvas(it)
				renderer.renderBackdrop(canvas, width, height, params)
				renderer.renderForeground(canvas, width, height, params, 0f, skyGreetingElapsedMillis = elapsed)
			}

			val ordinary = scene(-1L)
			val visible = scene(2000L)
			try {
				var changed = 0
				for (y in 0 until height) {
					for (x in 0 until width) {
						if (ordinary.getPixel(x, y) != visible.getPixel(x, y)) {
							assertTrue("Greeting changed the landscape", y < height * 0.4f)

							changed++
						}
					}
				}

				assertTrue("Greeting missing above Lone tree", changed > 100)

				if (InstrumentationRegistry.getArguments().getString("skyGreetingEvidence") == "true") {
					val file = File(instrumentation.targetContext.getExternalFilesDir(null), "sky-greeting-${width}x$height.png")
					FileOutputStream(file).use { visible.compress(Bitmap.CompressFormat.PNG, 100, it) }
				}
			} finally {
				ordinary.recycle()
				visible.recycle()
			}
		}
	}

	private fun render(width: Int, height: Int, params: SceneParams, elapsed: Long): Bitmap {
		val bitmap = createBitmap(width, height)
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
		val plain = createBitmap(width, height)
		try {
			renderer.renderForeground(Canvas(plain), width, height, params, 0f, includeOverlayLabels = false)
			renderer.renderForeground(Canvas(bitmap), width, height, params, 0f, includeOverlayLabels = false, skyGreetingElapsedMillis = elapsed)
			for (y in 0 until height) {
				for (x in 0 until width) {
					if (plain.getPixel(x, y) == bitmap.getPixel(x, y)) {
						bitmap.setPixel(x, y, Color.TRANSPARENT)
					}
				}
			}
		} finally {
			plain.recycle()
		}

		return bitmap
	}

	private fun alphaSum(bitmap: Bitmap): Long {
		var total = 0L
		for (y in 0 until bitmap.height) {
			for (x in 0 until bitmap.width) {
				total += Color.alpha(bitmap.getPixel(x, y))
			}
		}

		return total
	}
}
