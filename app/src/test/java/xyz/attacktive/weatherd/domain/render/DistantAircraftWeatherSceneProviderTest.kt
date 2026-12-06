package xyz.attacktive.weatherd.domain.render

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import android.content.Context
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.CloudCover
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.WeatherObservation
import xyz.attacktive.weatherd.domain.model.WeatherProviderType
import xyz.attacktive.weatherd.domain.model.WeatherSnapshot
import xyz.attacktive.weatherd.domain.model.WeatherSource
import xyz.attacktive.weatherd.domain.repository.LocationRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundState
import xyz.attacktive.weatherd.domain.repository.ReverseGeocodingRepository
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.WeatherRepository
import xyz.attacktive.weatherd.domain.weather.conditionForWmoCode
import xyz.attacktive.weatherd.util.AppLogger

@OptIn(ExperimentalCoroutinesApi::class)
class DistantAircraftWeatherSceneProviderTest {
	private val persistedSettings = MutableStateFlow(
		AppSettings(
			useDeviceLocation = false,
			manualLatitude = 52.52,
			manualLongitude = 13.40,
			distantAircraftEnabled = false,
			contrailStyle = ContrailStyle.TRAILS_ONLY
		)
	)

	private val settingsRepository = mockk<SettingsRepository> {
		every { defaults } returns AppSettings()
		every { settings } returns persistedSettings
	}

	private val locationRepository = mockk<LocationRepository>()
	private val weatherRepository = mockk<WeatherRepository>()
	private val reverseGeocodingRepository = mockk<ReverseGeocodingRepository>()
	private val photoBackgroundRepository = mockk<PhotoBackgroundRepository> {
		every { state } returns MutableStateFlow(PhotoBackgroundState(emptySet()))
	}

	private val applicationScope = CoroutineScope(UnconfinedTestDispatcher())
	private val provider = WeatherSceneProvider(
		context = mockk<Context>(relaxed = true),
		locationRepository = locationRepository,
		weatherRepository = weatherRepository,
		reverseGeocodingRepository = reverseGeocodingRepository,
		settingsRepository = settingsRepository,
		photoBackgroundRepository = photoBackgroundRepository,
		logger = mockk<AppLogger>(relaxed = true),
		applicationScope = applicationScope,
		weatherCacheRepository = weatherCacheFixture()
	)

	@After
	fun cancelScope() {
		applicationScope.cancel()
	}

	@Test
	fun `aircraft preference reaches live simulator and fallback params`() = runTest {
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(clearSnapshot())

		provider.refresh(1_000_000L)

		val live = provider.paramsFor(1_000_030L)
		assertFalse(live.distantAircraftEnabled)
		assertEquals(ContrailStyle.TRAILS_ONLY, live.contrailStyle)

		persistedSettings.value = persistedSettings.value.copy(
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "CLEAR" },
			sceneSimulatorDayPhase = DayPhase.DAY
		)

		val simulation = provider.paramsFor(1_000_060L, debugToolsAvailable = false)
		assertFalse(simulation.distantAircraftEnabled)
		assertEquals(ContrailStyle.TRAILS_ONLY, simulation.contrailStyle)

		val fallbackState = WeatherSceneState(
			settings = AppSettings(distantAircraftEnabled = false, contrailStyle = ContrailStyle.TRAILS_ONLY)
		)

		val fallback = provider.paramsFor(1_000_090L, state = fallbackState, debugToolsAvailable = false)
		assertFalse(fallback.distantAircraftEnabled)
		assertEquals(ContrailStyle.TRAILS_ONLY, fallback.contrailStyle)
	}

	private fun clearSnapshot() = WeatherSnapshot(
		observation = WeatherObservation(
			condition = conditionForWmoCode(0),
			isDay = true,
			temperatureCelsius = 10.0,
			precipitationMillimeters = 0.0,
			windSpeedKilometersPerHour = 5.0,
			cloudCover = CloudCover(10)
		),
		observedAtEpochSeconds = 1_000_000L,
		sunriseEpochSeconds = null,
		sunsetEpochSeconds = null,
		source = WeatherSource(WeatherProviderType.OPEN_METEO)
	)
}
