package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class LoneTreeBenchRenderingTest {
	@Test
	fun benchVisitorSettlesWithDogAndGroundLanternAtNight() {
		val meadow = RectF(0f, 1600f, 1440f, 2560f)
		val day = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, loneTreeWalkerEnabled = true)
		val night = day.copy(dayPhase = DayPhase.NIGHT)
		val first = Bitmap.createBitmap(1440, 2560, Bitmap.Config.ARGB_8888)
		val later = Bitmap.createBitmap(1440, 2560, Bitmap.Config.ARGB_8888)
		val dark = Bitmap.createBitmap(1440, 2560, Bitmap.Config.ARGB_8888)
		try {
			val layer = LoneTreeWalkerLayer()
			layer.draw(Canvas(first), 2560f, meadow, day, 182f, null)
			layer.draw(Canvas(later), 2560f, meadow, day, 200f, null)
			layer.draw(Canvas(dark), 2560f, meadow, night, 200f, null)
			val facingForward = (672..676).any { x ->
				(1791..1797).any { y ->
					val color = later.getPixel(x, y)
					Color.red(color) > 150 && Color.green(color) > 100 && Color.blue(color) > 75
				}
			}

			assertTrue(first.sameAs(later))
			assertTrue("The seated traveler faces the viewer", facingForward)
			assertTrue((667..671).any { x -> (1814..1820).any { y -> Color.alpha(later.getPixel(x, y)) > 128 } })
			assertTrue((677..681).any { x -> (1814..1820).any { y -> Color.alpha(later.getPixel(x, y)) > 128 } })
			assertTrue("Dog beside bench", (694..708).any { x -> (1822..1836).any { y -> Color.alpha(dark.getPixel(x, y)) > Color.alpha(later.getPixel(x, y)) } })
			assertTrue("Lantern on ground", (650..665).any { x -> (1820..1832).any { y -> Color.alpha(dark.getPixel(x, y)) > Color.alpha(later.getPixel(x, y)) } })
		} finally {
			first.recycle()
			later.recycle()
			dark.recycle()
		}
	}

	@Test
	fun benchDrawsIndependentlyOnlyInSummerLoneTree() {
		val layer = LoneTreeBenchLayer()
		val meadow = RectF(0f, 1600f, 1440f, 2560f)
		val summer = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true)
		val bitmap = Bitmap.createBitmap(1440, 2560, Bitmap.Config.ARGB_8888)
		try {
			val canvas = Canvas(bitmap)
			layer.draw(canvas, 2560f, meadow, summer, null)
			assertTrue((1780..1835).sumOf { y -> (645..703).count { x -> Color.alpha(bitmap.getPixel(x, y)) > 0 } } > 100)

			for (params in listOf(summer.copy(woodenBenchEnabled = false), summer.copy(treeSeason = TreeSeason.WINTER), summer.copy(backdropScene = BackdropScene.VILLAGE))) {
				bitmap.eraseColor(Color.TRANSPARENT)
				layer.draw(canvas, 2560f, meadow, params, null)
				assertEquals(0, Color.alpha(bitmap.getPixel(674, 1814)))
			}
		} finally {
			bitmap.recycle()
		}
	}
}
