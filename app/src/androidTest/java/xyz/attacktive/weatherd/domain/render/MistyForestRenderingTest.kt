package xyz.attacktive.weatherd.domain.render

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
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class MistyForestRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
	private val forest = MistyForestLayer(resources)
	private val day = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.MISTY_FOREST).copy(windFactor = 0f)

	@Test
	fun mistMovesBetweenStillTreesAndStopsWithTheSceneClock() {
		val first = frame(day, 0f)
		val later = frame(day, 12f)
		assertTrue(later.sameAs(frame(day, 12f)))

		var moving = 0
		for (y in 0 until first.height) {
			for (x in 0 until first.width) {
				if (first.getPixel(x, y) != later.getPixel(x, y)) {
					assertTrue(y in 490..755)

					moving++
				}
			}
		}

		assertTrue("Mist must visibly move even in calm weather", moving > 1000)

		val fog = day.copy(fogDensity = 1f)
		assertTrue(frame(fog, 15f).sameAs(frame(fog, 20f)))
	}

	@Test
	fun raisedForestHasDepthBelowTheOriginalBottomEdge() {
		for (width in listOf(360, 1680)) {
			for (season in TreeSeason.entries.filterNot { it == TreeSeason.AUTO }) {
				val raised = frame(day.copy(treeSeason = season, sceneryVerticalOffset = 0.15f), 0f, width)
				var variedColumns = 0
				for (x in 0 until width) {
					val top = raised.getPixel(x, 670)
					if ((690 until 780 step 10).any { y -> raised.getPixel(x, y) != top }) {
						variedColumns++
					}
				}

				assertTrue("Raised $season forest must not repeat a single row at width $width", variedColumns > width * 0.9f)

				raised.recycle()
			}
		}
	}

	@Test
	fun seasonalRidgesCoverTheBaseAtBothPositionLimits() {
		for (width in listOf(360, 1680)) {
			for (offset in listOf(-0.15f, 0.15f)) {
				val params = day.copy(sceneryVerticalOffset = offset)
				val seasons = TreeSeason.entries.filterNot { it == TreeSeason.AUTO }.map { frame(params.copy(treeSeason = it), 0f, width) }
				for ((index, bitmap) in seasons.withIndex()) {
					for (x in 0 until width) {
						assertEquals(0, Color.alpha(bitmap.getPixel(x, 350)))
						assertEquals(255, Color.alpha(bitmap.getPixel(x, 779)))
					}

					for (previous in 0 until index) {
						assertFalse(bitmap.sameAs(seasons[previous]))
					}
				}

				seasons.forEach { it.recycle() }
			}
		}
	}

	private fun frame(params: SceneParams, seconds: Float, width: Int = 360): Bitmap {
		forest.prewarm(params.treeSeason)
		val bitmap = createBitmap(width, 780)
		val canvas = Canvas(bitmap)
		canvas.translate(0f, -780f * params.sceneryVerticalOffset)
		forest.draw(canvas, width.toFloat(), 780f, params, seconds)

		return bitmap
	}
}
