package xyz.attacktive.weatherd.widget

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity
import xyz.attacktive.weatherd.R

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
							example = "23:58",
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
}
