package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.HolidayCelebration

@RunWith(AndroidJUnit4::class)
class BirthdayCelebrationRenderingTest {
	@Test
	fun bannerFitsBothOrientationsAndDisappearsOutsideItsWindow() {
		val start = SeasonalCelebrationFrame.passStartMillis(200L, SeasonalCelebrationFrame.BIRTHDAY_SLOT_MILLIS, SeasonalCelebrationFrame.BIRTHDAY_DURATION_MILLIS, SeasonalCelebrationFrame.BIRTHDAY_SALT)
		val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.NIGHT, holidayCelebration = HolidayCelebration.BIRTHDAY, birthdayGreeting = "Buon compleanno!", moonSizeScale = 2f)
			.copy(
				overlayLabels = OverlayLabels("Clear", "Rome")
			)

		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			for (position in listOf(0f, 0.09f, 0.35f, 0.75f, 1f)) {
				val configured = params.copy(labelVerticalPosition = position)
				assertTrue(renderedPixels(width, height, configured, start + 1000) > 0)

				val frame = SeasonalCelebrationFrame()
				assertTrue(frame.sample(width.toFloat(), height.toFloat(), configured, start + 1000))
				assertTrue("Greeting needs fireworks even with a large Moon", frame.activeBurstCount > 0)
				assertEquals(0, renderedPixels(width, height, configured, start - 1))
				assertEquals(0, renderedPixels(width, height, configured, start + SeasonalCelebrationFrame.BIRTHDAY_DURATION_MILLIS))
				assertEquals(0, renderedPixels(width, height, configured.copy(nightBrightnessScale = 0f), start + 1000))
				assertEquals(0, renderedPixels(width, height, configured.copy(dayPhase = DayPhase.DAY), start + 1000))
			}
		}
	}

	@Test
	fun translatedGreetingAndTowPlaneFitAtMidpass() {
		val layer = BirthdayBannerLayer()
		val frame = SeasonalCelebrationFrame()
		val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.NIGHT, holidayCelebration = HolidayCelebration.BIRTHDAY, moonSizeScale = 2f)
		val start = SeasonalCelebrationFrame.passStartMillis(200L, SeasonalCelebrationFrame.BIRTHDAY_SLOT_MILLIS, SeasonalCelebrationFrame.BIRTHDAY_DURATION_MILLIS, SeasonalCelebrationFrame.BIRTHDAY_SALT)

		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			for (text in listOf("Happy birthday!", "Buon compleanno!", "Alles Gute zum Geburtstag!", "Feliz cumpleaños!", "Joyeux anniversaire !", "생일 축하해요!", "お誕生日おめでとう！", "生日快乐！")) {
				val bitmap = createBitmap(width, height)

				try {
					assertTrue(frame.sample(width.toFloat(), height.toFloat(), params, start + SeasonalCelebrationFrame.BIRTHDAY_DURATION_MILLIS / 2))

					layer.draw(Canvas(bitmap), width.toFloat(), text, frame)
					val top = frame.birthdayGreetingY - frame.birthdayGreetingHeight * 0.5f
					val bottom = frame.birthdayGreetingY + frame.birthdayGreetingHeight * 0.5f
					var count = 0
					for (y in 0 until height) {
						for (x in 0 until width) {
							if (Color.alpha(bitmap.getPixel(x, y)) > 0) {
								assertTrue("Banner escaped vertically: $text", y >= top - 1 && y <= bottom + 1)
								assertTrue("Whole birthday pass must fit at midpoint: $text", x > 0 && x < width - 1)

								count++
							}
						}
					}

					assertTrue(count > 0)
				} finally {
					bitmap.recycle()
				}
			}
		}
	}

	@Test
	fun birthdayPassEntersFromLeftAndLeavesOnRightWithOrdinaryAircraftOff() {
		val layer = BirthdayBannerLayer()
		val frame = SeasonalCelebrationFrame()
		val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.NIGHT, holidayCelebration = HolidayCelebration.BIRTHDAY, distantAircraftEnabled = false)
		val start = SeasonalCelebrationFrame.passStartMillis(200L, SeasonalCelebrationFrame.BIRTHDAY_SLOT_MILLIS, SeasonalCelebrationFrame.BIRTHDAY_DURATION_MILLIS, SeasonalCelebrationFrame.BIRTHDAY_SALT)
		val width = 360
		val height = 780
		val bitmap = createBitmap(width, height)

		fun boundsAt(elapsed: Long): Rect {
			assertTrue(frame.sample(width.toFloat(), height.toFloat(), params, start + elapsed))
			bitmap.eraseColor(Color.TRANSPARENT)
			layer.draw(Canvas(bitmap), width.toFloat(), "Buon compleanno!", frame)

			val bounds = Rect()
			for (y in 0 until height) {
				for (x in 0 until width) {
					if (Color.alpha(bitmap.getPixel(x, y)) > 0) {
						bounds.union(x, y, x + 1, y + 1)
					}
				}
			}

			return bounds
		}

		try {
			val entry = boundsAt(1000L)
			val middle = boundsAt(6000L)
			val aboveTowline = middle.centerY() - middle.height() / 5
			val bannerEnd = (middle.centerX() until middle.right).first { Color.alpha(bitmap.getPixel(it, aboveTowline)) == 0 }
			assertTrue("Plane wings must be visible ahead of the banner", (bannerEnd until middle.right).any { Color.alpha(bitmap.getPixel(it, aboveTowline)) > 0 })
			val exit = boundsAt(11000L)
			assertTrue("The nose must enter from the left: $entry", !entry.isEmpty && entry.right < width / 2)
			assertTrue("The whole plane and banner must fit: $middle", middle.left > 0 && middle.right < width && middle.contains(width / 2, middle.centerY()))
			assertTrue("The banner must leave last on the right: $exit", !exit.isEmpty && exit.left > width / 2)
			assertEquals("A resumed pass must not restart", middle, boundsAt(6000L))
		} finally {
			bitmap.recycle()
		}
	}

	private fun renderedPixels(width: Int, height: Int, params: SceneParams, epochMillis: Long): Int {
		val bitmap = createBitmap(width, height)
		try {
			SeasonalCelebrationLayer().draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, epochMillis)

			val pixels = IntArray(width * height)
			bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

			return pixels.count { Color.alpha(it) > 0 }
		} finally {
			bitmap.recycle()
		}
	}
}
