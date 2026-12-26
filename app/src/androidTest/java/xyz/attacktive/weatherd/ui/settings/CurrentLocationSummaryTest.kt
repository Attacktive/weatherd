package xyz.attacktive.weatherd.ui.settings

import java.util.Locale
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.GeoLocation
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.model.WeatherLabel
import xyz.attacktive.weatherd.domain.render.WeatherNotice
import xyz.attacktive.weatherd.domain.render.WeatherSceneStatus
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity

class CurrentLocationSummaryTest {
	@get:Rule val compose = createEmptyComposeRule()

	@Test
	fun onlyFullSimulationPausesRefreshAndOffersToReturnToLiveWeather() {
		var settings by mutableStateOf(AppSettings(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION))
		val status = WeatherSceneStatus(lastFailureEpochSeconds = 1_000_060L, weatherNotice = WeatherNotice(1_000_000L, "Brusciano"))

		showItalianSummary {
			CurrentLocationSummary(
				settings = settings,
				weatherStatus = status,
				refreshInProgress = false,
				onClearManualLocation = {},
				onRefresh = {},
				onReturnToLive = { settings = settings.copy(sceneMode = SceneMode.LIVE) }
			)
		}.use {
			val refresh = compose.onNodeWithText("Aggiorna ora")
			val pause = compose.onNodeWithText("Gli aggiornamenti meteo sono sospesi durante la simulazione.")
			val resume = compose.onNodeWithText("Torna al meteo attuale")
			val retry = compose.onNodeWithText("Aggiornamento meteo non riuscito", substring = true)
			refresh.assertIsNotEnabled()
			pause.assertIsDisplayed()
			retry.assertDoesNotExist()
			compose.onNodeWithText("Ultimo meteo disponibile per Brusciano").assertIsDisplayed()

			resume.performClick()
			refresh.assertIsEnabled()
			pause.assertDoesNotExist()
			retry.assertIsDisplayed()
			resume.assertDoesNotExist()

			compose.runOnIdle { settings = settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE) }

			refresh.assertIsEnabled()
			pause.assertDoesNotExist()
			resume.assertDoesNotExist()
		}
	}

	@Test
	fun cityChangeKeepsTheHeadingWithItsWeatherUntilTheStatusUpdates() {
		var settings by mutableStateOf(AppSettings(useDeviceLocation = false, manualLatitude = 40.92, manualLongitude = 14.42, manualLocationLabel = "Brusciano", temperatureUnit = TemperatureUnit.CELSIUS))
		var weatherStatus by mutableStateOf(WeatherSceneStatus(locationLabel = "Brusciano", lastRefreshEpochSeconds = 1_000_000L, weatherCondition = WeatherLabel.RAIN, temperatureCelsius = 18.4, manualLocation = GeoLocation(40.92, 14.42)))
		var cleared = false

		showItalianSummary {
			CurrentLocationSummary(
				settings = settings,
				weatherStatus = weatherStatus,
				refreshInProgress = false,
				onClearManualLocation = { cleared = true },
				onRefresh = {},
				onReturnToLive = {}
			)
		}.use {
			val rain = compose.onNodeWithText("Pioggia · 18°C")
			val retained = compose.onNodeWithText("Ultimo meteo disponibile per Brusciano")
			val oldCity = compose.onNodeWithText("Brusciano")
			val newCity = compose.onNodeWithText("Napoli")
			val clear = compose.onNodeWithContentDescription("Cancella città")
			clear.assertIsEnabled()
			oldCity.assertIsDisplayed()
			rain.assertIsDisplayed()
			retained.assertDoesNotExist()

			compose.runOnIdle {
				settings = settings.copy(manualLatitude = 40.85, manualLongitude = 14.27, manualLocationLabel = "Napoli")
			}

			oldCity.assertIsDisplayed()
			newCity.assertDoesNotExist()
			rain.assertIsDisplayed()
			retained.assertDoesNotExist()
			clear.assertIsNotEnabled()

			compose.runOnIdle {
				weatherStatus = weatherStatus.copy(locationLabel = "Napoli", manualLocation = GeoLocation(40.85, 14.27), weatherNotice = WeatherNotice(1_000_000L, "Brusciano"))
			}

			newCity.assertIsDisplayed()
			oldCity.assertDoesNotExist()
			retained.assertIsDisplayed()
			rain.assertIsDisplayed()
			assertTrue(retained.getUnclippedBoundsInRoot().bottom <= rain.getUnclippedBoundsInRoot().top)

			compose.runOnIdle { settings = settings.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT) }

			rain.assertDoesNotExist()
			compose.onNodeWithText("Pioggia · 65°F").assertIsDisplayed()
			retained.assertIsDisplayed()
			clear.assertIsEnabled().performClick()
			compose.runOnIdle { assertTrue(cleared) }

			compose.runOnIdle { settings = settings.copy(manualLongitude = 14.28) }

			newCity.assertIsDisplayed()
			clear.assertIsNotEnabled()
		}
	}

	@Test
	fun noConditionIsShownWhenTheLatestWeatherHasNoRecognizedLabel() {
		var weatherStatus by mutableStateOf(WeatherSceneStatus(weatherNotice = WeatherNotice.UNAVAILABLE))

		showItalianSummary {
			CurrentLocationSummary(
				settings = AppSettings(temperatureUnit = TemperatureUnit.CELSIUS),
				weatherStatus = weatherStatus,
				refreshInProgress = false,
				onClearManualLocation = {},
				onRefresh = {},
				onReturnToLive = {}
			)
		}.use {
			val unavailable = compose.onNodeWithText("Meteo non disponibile")
			val rain = compose.onNodeWithText("Pioggia")
			val clear = compose.onNodeWithContentDescription("Cancella città")
			unavailable.assertIsDisplayed()
			rain.assertDoesNotExist()
			clear.assertDoesNotExist()

			compose.runOnIdle {
				weatherStatus = WeatherSceneStatus(locationLabel = "Brusciano", lastRefreshEpochSeconds = 1_000_000L, weatherCondition = WeatherLabel.RAIN)
			}

			rain.assertIsDisplayed()
			unavailable.assertDoesNotExist()

			compose.runOnIdle {
				weatherStatus = weatherStatus.copy(lastRefreshEpochSeconds = 1_000_060L, weatherCondition = null, temperatureCelsius = 0.0)
			}

			compose.onNodeWithText("Brusciano").assertIsDisplayed()
			compose.onNodeWithText("0°C").assertIsDisplayed()
			unavailable.assertDoesNotExist()
			rain.assertDoesNotExist()

			compose.runOnIdle { weatherStatus = WeatherSceneStatus(weatherNotice = WeatherNotice.UNAVAILABLE) }

			unavailable.assertIsDisplayed()
			compose.onNodeWithText("°", substring = true).assertDoesNotExist()
		}
	}

	private fun showItalianSummary(content: @Composable () -> Unit) = ActivityScenario.launch(WeatherOverrideActivity::class.java).also { scenario ->
		scenario.onActivity { activity ->
			val configuration = Configuration(activity.resources.configuration).apply { setLocale(Locale.ITALIAN) }

			val localizedContext = activity.createConfigurationContext(configuration)
			activity.setContent {
				CompositionLocalProvider(LocalContext provides localizedContext, LocalResources provides localizedContext.resources) {
					WeatherdTheme {
						Column { content() }
					}
				}
			}
		}
	}
}
