package xyz.attacktive.weatherd.ui.settings

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity

class WalkerPauseSliderTest {
	@get:Rule val compose = createEmptyComposeRule()

	@Test
	fun delayedPreviousSaveDoesNotReplaceAHeldDrag() {
		var saved by mutableIntStateOf(45)
		val commits = mutableListOf<Int>()
		ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
			scenario.onActivity { activity ->
				activity.setContent {
					WeatherdTheme {
						Column { WalkerPauseSlider(saved, 45) { commits.add(it) } }
					}
				}
			}

			val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
			fun current() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

			slider.performSemanticsAction(SemanticsActions.SetProgress) { it(90f) }
			compose.runOnIdle { assertEquals(listOf(90), commits) }
			slider.performTouchInput {
				down(Offset(width * 0.26f, centerY))
				moveTo(Offset(width * 0.38f, centerY))
				moveTo(Offset(width * 0.48f, centerY))
			}

			try {
				assertEquals(150f, current(), 0f)

				compose.runOnIdle { saved = 90 }
				assertEquals(150f, current(), 0f)
			} finally {
				slider.performTouchInput { up() }
			}

			compose.runOnIdle {
				assertEquals(listOf(90, 150), commits)

				saved = 225
			}

			assertEquals(225f, current(), 0f)
		}
	}
}
