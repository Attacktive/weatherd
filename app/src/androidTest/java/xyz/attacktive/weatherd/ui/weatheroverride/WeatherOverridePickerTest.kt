package xyz.attacktive.weatherd.ui.weatheroverride

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import androidx.activity.compose.setContent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.data.provider.ProviderEvaluationEntryPoint
import xyz.attacktive.weatherd.di.StorageModule
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.overrideClockReading
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis
import xyz.attacktive.weatherd.domain.repository.SettingsMutation
import xyz.attacktive.weatherd.domain.repository.SettingsRepository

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
			repository.update(listOf(SettingsMutation.SceneModeSelection(SceneMode.LIVE), SettingsMutation.SceneSimulatorEnabled(false), SettingsMutation.TreeSeason(TreeSeason.AUTO)))
			ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
				val liveButton = context.getString(R.string.weather_override_return_live)
				val clearSky = context.getString(R.string.weather_clear_sky)
				compose.onNodeWithText(context.getString(R.string.tree_season_auto)).performClick()
				withBlockedWrites {
					compose.onNodeWithText(context.getString(R.string.tree_season_winter)).performClick()
					compose.onNodeWithText(liveButton).assertIsNotEnabled()
					scrollToOption(clearSky).assertIsNotEnabled()
				}

				val winter = withTimeout(5_000) { repository.settings.first { it.treeSeason == TreeSeason.WINTER } }

				assertEquals(SceneMode.LIVE, winter.sceneMode)
				scrollToOption(liveButton).assertIsEnabled()
				scrollToOption(clearSky).assertIsEnabled()

				scrollToOption(context.getString(R.string.weather_override_duration_indefinite)).performClick()
				scenario.recreate()
				scrollToOption(context.getString(R.string.weather_clear_sky)).performClick()
				val selected = withTimeout(5_000) { repository.settings.first { it.sceneMode == SceneMode.WEATHER_OVERRIDE } }

				assertEquals(0, selected.sceneSimulatorPresetIndex)
				assertNull(selected.weatherOverrideRemainingMillis(overrideClockReading(context)))
			}

			ActivityScenario.launch(WeatherOverrideActivity::class.java).use {
				compose.onNodeWithText(context.getString(R.string.tree_season_winter)).assertExists()

				compose.onNodeWithText(context.getString(R.string.weather_override_return_live)).performClick()
				val live = withTimeout(5_000) { repository.settings.first { it.sceneMode == SceneMode.LIVE } }

				assertEquals(TreeSeason.WINTER, live.treeSeason)
			}
		} finally {
			repository.save(original)
		}

		Unit
	}

	@Test
	fun selectedWeatherPersistsAndPickerClosesAfterRecreationDuringWrite() = runBlocking {
		assertPendingWriteSurvivesRecreation(
			initialMode = SceneMode.LIVE,
			button = R.string.weather_clear_sky,
			expectedMode = SceneMode.WEATHER_OVERRIDE
		)
	}

	@Test
	fun returnToLivePersistsAndPickerClosesAfterRecreationDuringWrite() = runBlocking {
		assertPendingWriteSurvivesRecreation(
			initialMode = SceneMode.WEATHER_OVERRIDE,
			button = R.string.weather_override_return_live,
			expectedMode = SceneMode.LIVE
		)
	}

	@Test
	fun retryAfterStorageFailureSavesTheSelectedWeatherAndClosesThePicker() = runBlocking {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val store = StorageModule.provideDataStore(context)
		var failNextWrite = true
		val repository = SettingsRepository(
			object : DataStore<Preferences> by store {
				override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
					if (failNextWrite) {
						failNextWrite = false
						throw IOException("Storage full")
					}

					return store.updateData(transform)
				}
			}
		)

		val realRepository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = realRepository.settings.first()
		try {
			realRepository.update(listOf(SettingsMutation.SceneModeSelection(SceneMode.LIVE)))
			ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
				scenario.onActivity { activity ->
					val viewModel = WeatherOverridePickerViewModel(repository)
					activity.setContent { WeatherOverrideScreen(viewModel, activity::finish) }
				}

				scrollToOption(context.getString(R.string.weather_clear_sky)).performClick()
				compose.onNodeWithText(context.getString(R.string.weather_override_save_failed)).assertExists()
				assertEquals(SceneMode.LIVE, realRepository.settings.first().sceneMode)

				compose.onNodeWithText(context.getString(R.string.weather_override_retry)).performClick()
				val saved = withTimeout(5_000) { realRepository.settings.first { it.sceneMode == SceneMode.WEATHER_OVERRIDE } }

				assertEquals(0, saved.sceneSimulatorPresetIndex)
				compose.waitUntil(5_000) { scenario.state == Lifecycle.State.DESTROYED }
			}
		} finally {
			realRepository.save(original)
		}
	}

	private fun scrollToOption(text: String): SemanticsNodeInteraction {
		compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))

		return compose.onNodeWithText(text)
	}

	private suspend fun withBlockedWrites(action: () -> Unit) = coroutineScope {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val started = CompletableDeferred<Unit>()
		val release = CompletableDeferred<Unit>()
		val blocker = async(Dispatchers.IO) {
			StorageModule.provideDataStore(context).updateData { preferences ->
				started.complete(Unit)
				release.await()
				preferences
			}
		}

		try {
			withTimeout(5_000) { started.await() }
			action()
		} finally {
			release.complete(Unit)
			blocker.await()
		}
	}

	private suspend fun assertPendingWriteSurvivesRecreation(initialMode: SceneMode, button: Int, expectedMode: SceneMode) {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val repository = EntryPointAccessors.fromApplication(context.applicationContext, ProviderEvaluationEntryPoint::class.java).settingsRepository()
		val original = repository.settings.first()

		try {
			if (initialMode == SceneMode.WEATHER_OVERRIDE) {
				repository.update(listOf(SettingsMutation.SetWeatherOverride(1, null)))
			} else {
				repository.update(listOf(SettingsMutation.SceneModeSelection(initialMode)))
			}

			ActivityScenario.launch(WeatherOverrideActivity::class.java).use { scenario ->
				val option = scrollToOption(context.getString(button))
				withBlockedWrites {
					option.performClick()
					scenario.recreate()
				}

				val persisted = withTimeout(5_000) { repository.settings.first { it.sceneMode == expectedMode } }

				if (expectedMode == SceneMode.WEATHER_OVERRIDE) {
					assertEquals(0, persisted.sceneSimulatorPresetIndex)
				}

				compose.waitUntil(5_000) { scenario.state == Lifecycle.State.DESTROYED }
			}
		} finally {
			repository.save(original)
		}
	}
}
