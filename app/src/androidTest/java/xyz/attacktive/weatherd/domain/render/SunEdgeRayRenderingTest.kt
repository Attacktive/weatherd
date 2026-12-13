package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode

@RunWith(AndroidJUnit4::class)
class SunEdgeRayRenderingTest {
	private val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
	private val clear = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, sunStyle = SunStyle.EDGE_RAYS, birdFlockSize = BirdFlockSize.OFF, distantAircraftEnabled = false)

	@Test
	fun raysEnterFromTheApprovedEdgesWithoutDrawingASolarCore() {
		for ((width, height) in listOf(320 to 512, 512 to 320)) {
			val dawn = render(clear.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.5f), width, height)
			val morning = render(clear.copy(celestialProgress = 0.36f), width, height)
			val noon = render(clear.copy(celestialProgress = 0.5f), width, height)
			val dusk = render(clear.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.55f), width, height)
			try {
				val quarter = width / 4
				val dawnLeft = brightestAtTop(dawn, 0, quarter)
				val duskRight = brightestAtTop(dusk, width - quarter, width)
				assertTrue("Dawn must enter from the upper left", dawnLeft > 25 && dawnLeft > brightestAtTop(dawn, width - quarter, width) + 20)
				assertTrue("Dusk must enter from the upper right", duskRight > 25 && duskRight > brightestAtTop(dusk, 0, quarter) + 20)
				assertTrue("Morning and noon must have visible top-edge rays", brightestAtTop(morning, quarter, width - quarter) > 25 && brightestAtTop(noon, quarter, width - quarter) > 25)
				assertTrue("The midday fan must be wider than the morning fan", litSpan(noon) > litSpan(morning) + width / 12)

				val discY = (height * celestialHeightFraction(DayPhase.DAY, 0.5f)).toInt()
				assertTrue("The Sun disc position must not contain a bright opaque core", Color.alpha(noon.getPixel((width * 0.72f).toInt(), discY)) < 140)
			} finally {
				dawn.recycle()
				morning.recycle()
				noon.recycle()
				dusk.recycle()
			}
		}
	}

	@Test
	fun fixedSunPositionAndDiscOpticsDoNotChangeTheFan() {
		val reference = render(clear.copy(sunHorizontalPosition = 0f, sunbeamMode = SunbeamMode.OFF, lensFlareEnabled = false))
		val alternate = render(clear.copy(sunHorizontalPosition = 1f, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO, lensFlareEnabled = true))
		try {
			assertTrue(reference.sameAs(alternate))
		} finally {
			reference.recycle()
			alternate.recycle()
		}
	}

	@Test
	fun shaftsSwayAtFixedSolarPositionAndReturnEachCycle() {
		val noon = clear.copy(celestialProgress = 0.5f)
		for ((width, height) in listOf(320 to 512, 512 to 320)) {
			val left = render(noon, width, height, timeSeconds = 1.5f)
			val right = render(noon, width, height, timeSeconds = 4.5f)
			val repeated = render(noon, width, height, timeSeconds = 7.5f)
			try {
				val leftPeak = centralRayPeakX(left)
				val rightPeak = centralRayPeakX(right)
				assertTrue("Expected sideways sway at ${width}x$height, got shaft peaks $leftPeak and $rightPeak", leftPeak + width / 50 < rightPeak)
				assertTrue("The sway must return to the same frame after a cycle", left.sameAs(repeated))
			} finally {
				left.recycle()
				right.recycle()
				repeated.recycle()
			}
		}
	}

	@Test
	fun scrollingWallpaperKeepsTheRaysAtTheVisibleEdge() {
		val early = clear.copy(celestialProgress = 0f)
		val timeSeconds = 1.5f
		val preview = render(early, timeSeconds = timeSeconds)
		val wallpaper = createBitmap(preview.width, preview.height)
		val canvas = Canvas(wallpaper)
		val offset = 240f
		canvas.translate(-offset, 0f)
		try {
			renderer.renderForeground(canvas, preview.width * 2, preview.height, early, timeSeconds = timeSeconds, viewportWidth = preview.width, viewportLeft = offset)

			assertTrue("Launcher scrolling must not move the ray fan to another page", preview.sameAs(wallpaper))
		} finally {
			preview.recycle()
			wallpaper.recycle()
		}
	}

	@Test
	fun twilightBackdropDoesNotShowAGlowAtTheInactiveSunPosition() {
		val twilight = clear.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.45f)
		val left = twilight.copy(sunHorizontalPosition = 0f)
		val right = twilight.copy(sunHorizontalPosition = 1f)
		val classic = right.copy(sunStyle = SunStyle.CLASSIC)
		val leftFrame = backdrop(left)
		val rightFrame = backdrop(right)
		val classicFrame = backdrop(classic)
		val hiddenEdge = backdrop(right.copy(sunVisible = false))
		try {
			assertTrue("Changing the saved position must not move a twilight glow in Edge rays", leftFrame.sameAs(rightFrame))
			assertTrue("A cached classic glow must be removed when switching styles", !classicFrame.sameAs(rightFrame) && backdropSignature(classic) != backdropSignature(right))
			assertTrue("A hidden Edge rays style must not change ordinary twilight lighting", classicFrame.sameAs(hiddenEdge))
		} finally {
			leftFrame.recycle()
			rightFrame.recycle()
			classicFrame.recycle()
			hiddenEdge.recycle()
		}
	}

	@Test
	fun blockedRaysLeaveTheSameSceneAsHidingTheSun() {
		val blocked = listOf(
			clear.copy(dayPhase = DayPhase.NIGHT),
			clear.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f),
			clear.copy(cloudiness = 1f),
			clear.copy(fogDensity = 1f),
			clear.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f)),
			clear.copy(thunder = true)
		)

		for (params in blocked) {
			val blockedFrame = render(params, timeSeconds = 1.5f)
			val hiddenFrame = render(params.copy(sunVisible = false), timeSeconds = 1.5f)
			try {
				assertTrue("No rays or disc-shaped bright patch in $params", blockedFrame.sameAs(hiddenFrame))
			} finally {
				blockedFrame.recycle()
				hiddenFrame.recycle()
			}
		}
	}

	private fun render(params: SceneParams, width: Int = 320, height: Int = 512, timeSeconds: Float = 0f) = createBitmap(width, height).also {
		renderer.renderForeground(Canvas(it), width, height, params, timeSeconds)
	}

	private fun centralRayPeakX(bitmap: Bitmap): Int {
		val row = bitmap.height / 4
		val shaftWindow = bitmap.width * 55 / 100 until bitmap.width * 65 / 100

		return shaftWindow.maxBy { Color.alpha(bitmap.getPixel(it, row)) }
	}

	private fun brightestAtTop(bitmap: Bitmap, startX: Int, endX: Int) = (startX until endX).maxOf { Color.alpha(bitmap.getPixel(it, 0)) }

	private fun litSpan(bitmap: Bitmap): Int {
		val row = bitmap.height / 4
		val alpha = IntArray(bitmap.width) { Color.alpha(bitmap.getPixel(it, row)) }
		val cutoff = alpha.max() * 0.5f

		return alpha.indexOfLast { it >= cutoff } - alpha.indexOfFirst { it >= cutoff }
	}

	private fun backdrop(params: SceneParams) = createBitmap(320, 512).also {
		renderer.renderBackdrop(Canvas(it), it.width, it.height, params)
	}

}
