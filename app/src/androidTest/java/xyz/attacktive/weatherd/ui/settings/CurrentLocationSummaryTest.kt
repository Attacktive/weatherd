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
import xyz.attacktive.weatherd.domain.model.WeatherLabel
import xyz.attacktive.weatherd.domain.render.WeatherNotice
import xyz.attacktive.weatherd.domain.render.WeatherSceneStatus
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity

class CurrentLocationSummaryTest {
	@get:Rule val compose = createEmptyComposeRule()

	@Test
	fun cityChangeKeepsTheHeadingWithItsWeatherUntilTheStatusUpdates() {
		var settings by mutableStateOf(AppSettings(useDeviceLocation = false, manualLatitude = 40.92, manualLongitude = 14.42, manualLocationLabel = "Brusciano"))
		var weatherStatus by mutableStateOf(WeatherSceneStatus(locationLabel = "Brusciano", lastRefreshEpochSeconds = 1_000_000L, weatherCondition = WeatherLabel.RAIN))
		var cleared = false

		showItalianSummary {
			CurrentLocationSummary(
				settings = settings,
				weatherStatus = weatherStatus,
				refreshInProgress = false,
				onClearManualLocation = { cleared = true },
				onRefresh = {}
			)
		}.use {
			val rain = compose.onNodeWithText("Pioggia")
			val retained = compose.onNodeWithText("Ultimo meteo disponibile per Brusciano")
			val oldCity = compose.onNodeWithText("Brusciano")
			val newCity = compose.onNodeWithText("Napoli")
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
			compose.onNodeWithContentDescription("Cancella città").performClick()
			compose.runOnIdle { assertTrue(cleared) }

			compose.runOnIdle {
				weatherStatus = weatherStatus.copy(locationLabel = "Napoli", weatherNotice = WeatherNotice(1_000_000L, "Brusciano"))
			}

			newCity.assertIsDisplayed()
			oldCity.assertDoesNotExist()
			retained.assertIsDisplayed()
			rain.assertIsDisplayed()
			assertTrue(retained.getUnclippedBoundsInRoot().bottom <= rain.getUnclippedBoundsInRoot().top)
		}
	}

	@Test
	fun noConditionIsShownWhenTheLatestWeatherHasNoRecognizedLabel() {
		var weatherStatus by mutableStateOf(WeatherSceneStatus(weatherNotice = WeatherNotice.UNAVAILABLE))

		showItalianSummary {
			CurrentLocationSummary(
				settings = AppSettings(),
				weatherStatus = weatherStatus,
				refreshInProgress = false,
				onClearManualLocation = {},
				onRefresh = {}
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
				weatherStatus = weatherStatus.copy(lastRefreshEpochSeconds = 1_000_060L, weatherCondition = null)
			}

			compose.onNodeWithText("Brusciano").assertIsDisplayed()
			unavailable.assertDoesNotExist()
			rain.assertDoesNotExist()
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
