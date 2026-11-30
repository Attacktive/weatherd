package xyz.attacktive.weatherd.ui.weatheroverride

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.data.provider.ProviderEvaluationEntryPoint
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.overrideClockReading
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis
import xyz.attacktive.weatherd.domain.repository.SettingsMutation

@RunWith(AndroidJUnit4::class)
class WeatherOverridePickerTest {
	@get:Rule
	val compose = createEmptyComposeRule()

	@Test
	fun durationSurvivesRecreationAndReopenedPickerClearsCorrectionWithoutSimulatorAccess() = runBlocking {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()

		try {
			repository.update(listOf(SettingsMutation.SceneModeSelection(SceneMode.LIVE), SettingsMutation.SceneSimulatorEnabled(false)))
			ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
				compose.onNodeWithText(context.getString(R.string.weather_override_duration_indefinite)).performClick()
				scenario.recreate()
				compose.onNodeWithText(context.getString(R.string.weather_clear_sky)).performClick()
				val selected = withTimeout(5_000) { repository.settings.first { it.sceneMode == SceneMode.WEATHER_OVERRIDE } }
				assertEquals(0, selected.sceneSimulatorPresetIndex)
				assertNull(selected.weatherOverrideRemainingMillis(overrideClockReading(context)))
			}

			ActivityScenario.launch(WeatherOverrideActivity::class.java).use {
				compose.onNodeWithText(context.getString(R.string.weather_override_return_live)).performClick()
				withTimeout(5_000) { repository.settings.first { it.sceneMode == SceneMode.LIVE } }
			}
		} finally {
			repository.save(original)
		}
		Unit
	}
}
