package xyz.attacktive.weatherd.widget

import kotlin.math.abs
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity

class ClockWidgetConfigurationCompactHeightTest {
	@get:Rule val compose = createEmptyComposeRule()

	@Test
	fun saveIsReachableInCompactHeight() {
		var saved = false
		val saveLabel = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.save)
		ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
			scenario.onActivity { activity ->
				activity.setContent {
					Box(Modifier.height(180.dp)) {
						ClockWidgetConfigurationContent(
							opacity = 100,
							onOpacityChange = {},
							exampleDate = "Tue, Dec 1",
							exampleTime = "23:58",
							onCancel = {},
							onSave = { saved = true }
						)
					}
				}
			}

			compose.onNodeWithText(saveLabel)
				.performScrollTo()
				.assertIsDisplayed()
				.performTouchInput { click() }

			compose.runOnIdle { assertTrue(saved) }
		}
	}

	@Test
	fun sliderFadesDateWeatherAndTimeTogether() {
		var opacity by mutableIntStateOf(100)
		ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
			scenario.onActivity { activity ->
				activity.setContent {
					ClockWidgetConfigurationContent(
						opacity = opacity,
						onOpacityChange = { opacity = it },
						exampleDate = "Tue, Dec 1",
						exampleTime = "23:58",
						onCancel = {},
						onSave = {}
					)
				}
			}

			val tags = listOf("clock_preview_date", "clock_preview_weather", "clock_preview_time")
			fun capture() = tags.map { compose.onNodeWithTag(it).captureToImage().toPixelMap() }

			fun setOpacity(value: Float) {
				compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
					.performSemanticsAction(SemanticsActions.SetProgress) { it(value) }

				compose.waitForIdle()
			}

			val full = capture()
			setOpacity(50f)
			val half = capture()
			setOpacity(0f)
			val transparent = capture()
			for (index in tags.indices) {
				fun difference(image: androidx.compose.ui.graphics.PixelMap): Float {
					var total = 0f
					for (y in 0 until image.height) {
						for (x in 0 until image.width) {
							val pixel = image[x, y]
							val baseline = transparent[index][x, y]
							total += abs(pixel.red - baseline.red) + abs(pixel.green - baseline.green) + abs(pixel.blue - baseline.blue)
						}
					}

					return total
				}

				val halfDifference = difference(half[index])
				val fullDifference = difference(full[index])
				assertTrue("${tags[index]} should fade at 50%", halfDifference > 0f && halfDifference < fullDifference)
			}

			compose.runOnIdle { assertTrue(opacity == 0) }

			setOpacity(100f)
			compose.runOnIdle { assertTrue(opacity == 100) }
		}
	}
}
