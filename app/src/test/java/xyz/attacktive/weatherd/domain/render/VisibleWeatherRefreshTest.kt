package xyz.attacktive.weatherd.domain.render

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.CloudCover
import xyz.attacktive.weatherd.domain.model.GeoLocation
import xyz.attacktive.weatherd.domain.model.OverrideClockReading
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.WeatherObservation
import xyz.attacktive.weatherd.domain.model.WeatherOverrideTiming
import xyz.attacktive.weatherd.domain.model.WeatherSnapshot
import xyz.attacktive.weatherd.domain.repository.LocationRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundState
import xyz.attacktive.weatherd.domain.repository.ReverseGeocodingRepository
import xyz.attacktive.weatherd.domain.repository.SettingsMutation
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.WeatherRepository
import xyz.attacktive.weatherd.domain.weather.conditionForWmoCode
import xyz.attacktive.weatherd.util.AppLogger

@OptIn(ExperimentalCoroutinesApi::class)
class VisibleWeatherRefreshTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	@Test
	fun `visible scene keeps acquiring weather after animations settle and stops on cancellation`() = runTest {
		val fixture = Fixture(backgroundScope)
		val visible = backgroundScope.launch {
			fixture.provider.refreshWhileVisible { START_SECONDS + testScheduler.currentTime / 1000 }
		}

		runCurrent()
		coVerify(exactly = 1) { fixture.weather.current(any(), any()) }

		advanceTimeBy(60_000)
		runCurrent()
		coVerify(exactly = 2) { fixture.weather.current(any(), any()) }

		visible.cancel()
		runCurrent()
		advanceTimeBy(120_000)
		runCurrent()
		coVerify(exactly = 2) { fixture.weather.current(any(), any()) }
	}

	@Test
	fun `two visible surfaces share acquisition and one can leave without stopping the other`() = runTest {
		val fixture = Fixture(backgroundScope)
		val response = CompletableDeferred<Result<WeatherSnapshot>>()
		coEvery { fixture.weather.current(any(), any()) } coAnswers { response.await() }

		val preview = backgroundScope.launch { fixture.provider.refreshWhileVisible { START_SECONDS + testScheduler.currentTime / 1000 } }

		val wallpaper = backgroundScope.launch { fixture.provider.refreshWhileVisible { START_SECONDS + testScheduler.currentTime / 1000 } }

		runCurrent()
		coVerify(exactly = 1) { fixture.weather.current(any(), any()) }

		preview.cancel()
		response.complete(Result.success(fixture.snapshot))
		runCurrent()
		advanceTimeBy(60_000)
		runCurrent()
		coVerify(exactly = 2) { fixture.weather.current(any(), any()) }

		wallpaper.cancel()
	}

	@Test
	fun `visible failures back off and recover without a visibility change`() = runTest {
		val fixture = Fixture(backgroundScope)
		coEvery { fixture.weather.current(any(), any()) } returns Result.failure(IllegalStateException("Offline"))
		backgroundScope.launch { fixture.provider.refreshWhileVisible { START_SECONDS + testScheduler.currentTime / 1000 } }

		runCurrent()
		assertEquals(START_SECONDS, fixture.provider.status.value.lastFailureEpochSeconds)
		assertNull(fixture.provider.status.value.lastRefreshEpochSeconds)
		advanceTimeBy(60_000)
		runCurrent()
		coVerify(exactly = 2) { fixture.weather.current(any(), any()) }

		advanceTimeBy(90_000)
		runCurrent()
		coVerify(exactly = 2) { fixture.weather.current(any(), any()) }

		coEvery { fixture.weather.current(any(), any()) } returns Result.success(fixture.snapshot)
		advanceTimeBy(30_000)
		runCurrent()
		coVerify(exactly = 3) { fixture.weather.current(any(), any()) }

		assertNull(fixture.provider.status.value.lastFailureEpochSeconds)
		assertEquals(START_SECONDS + 180, fixture.provider.status.value.lastRefreshEpochSeconds)
	}

	@Test
	fun `failure keeps the last success time and manual refresh bypasses backoff`() = runTest {
		val fixture = Fixture(backgroundScope)
		fixture.provider.refresh(START_SECONDS)
		coEvery { fixture.weather.current(any(), any()) } returns Result.failure(IllegalStateException("Offline"))
		fixture.provider.refresh(START_SECONDS + 60)
		fixture.provider.refresh(START_SECONDS + 90)
		coVerify(exactly = 2) { fixture.weather.current(any(), any()) }

		assertEquals(START_SECONDS, fixture.provider.status.value.lastRefreshEpochSeconds)
		assertNotNull(fixture.provider.status.value.lastFailureEpochSeconds)
		coEvery { fixture.weather.current(any(), any()) } returns Result.success(fixture.snapshot)
		fixture.provider.refresh(START_SECONDS + 91, force = true)
		coVerify(exactly = 3) { fixture.weather.current(any(), any()) }

		assertEquals(START_SECONDS + 91, fixture.provider.status.value.lastRefreshEpochSeconds)
		assertNull(fixture.provider.status.value.lastFailureEpochSeconds)
	}

	@Test
	fun `late failure cannot replace a newer successful forced refresh`() = runTest {
		val fixture = Fixture(backgroundScope)
		val response = CompletableDeferred<Result<WeatherSnapshot>>()
		coEvery { fixture.weather.current(any(), any()) } coAnswers { response.await() }

		val ordinary = async { fixture.provider.refresh(START_SECONDS) }

		runCurrent()
		coEvery { fixture.weather.current(any(), any()) } returns Result.success(fixture.snapshot)
		fixture.provider.refresh(START_SECONDS + 1, force = true)
		response.complete(Result.failure(IllegalStateException("Old failure")))
		ordinary.await()
		assertEquals(START_SECONDS + 1, fixture.provider.status.value.lastRefreshEpochSeconds)
		assertNull(fixture.provider.status.value.lastFailureEpochSeconds)
	}

	@Test
	fun `timed out device geocoding can be retried on a forced refresh at the same coordinates`() = runTest {
		val geocoder = mockk<ReverseGeocodingRepository>()
		var attempts = 0
		coEvery { geocoder.placeName(52.52, 13.40) } coAnswers {
			if (attempts++ == 0) {
				awaitCancellation()
			} else {
				"Berlin"
			}
		}

		val fixture = Fixture(backgroundScope, geocoder)
		val firstRefresh = async { fixture.provider.refresh(START_SECONDS, resolveLocationName = true) }

		runCurrent()
		assertTrue(firstRefresh.isCompleted)
		assertEquals(START_SECONDS, fixture.provider.status.value.lastRefreshEpochSeconds)
		assertNull(fixture.provider.status.value.locationLabel)
		advanceTimeBy(15_000)
		runCurrent()
		fixture.provider.refresh(START_SECONDS + 15, force = true, resolveLocationName = true)
		runCurrent()
		assertEquals("Berlin", fixture.provider.status.value.locationLabel)
	}

	@Test
	fun `location change bypasses the previous targets retry delay`() = runTest {
		val fixture = Fixture(backgroundScope)
		coEvery { fixture.weather.current(any(), any()) } returns Result.failure(IllegalStateException("Offline"))
		fixture.provider.refresh(START_SECONDS)
		fixture.settings.value = fixture.settings.value.copy(useDeviceLocation = false, manualLatitude = 37.57, manualLongitude = 126.98)
		coEvery { fixture.weather.current(any(), any()) } returns Result.success(fixture.snapshot)
		fixture.provider.refresh(START_SECONDS + 1)
		coVerify(exactly = 1) { fixture.weather.current(37.57, 126.98) }

		assertNull(fixture.provider.status.value.lastFailureEpochSeconds)
	}

	@Test
	fun `simulator suppresses acquisition until live mode returns`() = runTest {
		val fixture = Fixture(backgroundScope)
		fixture.settings.value = fixture.settings.value.copy(sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorEnabled = true)
		backgroundScope.launch { fixture.provider.refreshWhileVisible { START_SECONDS + testScheduler.currentTime / 1000 } }

		runCurrent()
		advanceTimeBy(60_000)
		runCurrent()
		coVerify(exactly = 0) { fixture.weather.current(any(), any()) }

		fixture.settings.value = fixture.settings.value.copy(sceneMode = SceneMode.LIVE)
		advanceTimeBy(30_000)
		runCurrent()
		coVerify(exactly = 1) { fixture.weather.current(any(), any()) }
	}

	@Test
	fun `visible override expires at its deadline and cancels when no longer visible`() = runTest {
		val fixture = Fixture(backgroundScope)
		val timing = WeatherOverrideTiming(1_000L, 1_000L, 1_000L, 1)
		fixture.settings.value = fixture.settings.value.copy(sceneMode = SceneMode.WEATHER_OVERRIDE, weatherOverrideTiming = timing)
		coEvery { fixture.repository.update(listOf(SettingsMutation.ExpireWeatherOverride)) } coAnswers {
			fixture.settings.value = fixture.settings.value.copy(sceneMode = SceneMode.LIVE, weatherOverrideTiming = null)
		}

		val clock = { OverrideClockReading(testScheduler.currentTime, testScheduler.currentTime, 1) }

		val visible = backgroundScope.launch { fixture.provider.expireWeatherOverrideWhileVisible(clock) }

		runCurrent()
		advanceTimeBy(999)
		runCurrent()
		assertEquals(SceneMode.WEATHER_OVERRIDE, fixture.provider.sceneState.value.settings.sceneMode)
		advanceTimeBy(1)
		runCurrent()
		assertEquals(SceneMode.LIVE, fixture.provider.sceneState.value.settings.sceneMode)

		fixture.settings.value = fixture.settings.value.copy(sceneMode = SceneMode.WEATHER_OVERRIDE, weatherOverrideTiming = timing.copy(wallDeadlineMillis = 2_000L, elapsedDeadlineMillis = 2_000L))
		runCurrent()
		visible.cancel()
		advanceTimeBy(1_000)
		runCurrent()
		assertEquals(SceneMode.WEATHER_OVERRIDE, fixture.provider.sceneState.value.settings.sceneMode)
	}

	@Test
	fun `already expired override is cleared when visibility starts`() = runTest {
		val fixture = Fixture(backgroundScope)
		fixture.settings.value = fixture.settings.value.copy(
			sceneMode = SceneMode.WEATHER_OVERRIDE,
			weatherOverrideTiming = WeatherOverrideTiming(1_000L, Long.MAX_VALUE, 500L, null),
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "SNOW" }
		)

		runCurrent()
		assertEquals(PrecipitationKind.SNOW, fixture.provider.paramsFor(START_SECONDS).precipitation?.kind)
		coEvery { fixture.repository.update(listOf(SettingsMutation.ExpireWeatherOverride)) } coAnswers {
			fixture.settings.value = fixture.settings.value.copy(sceneMode = SceneMode.LIVE, weatherOverrideTiming = null)
		}

		backgroundScope.launch { fixture.provider.expireWeatherOverrideWhileVisible { OverrideClockReading(Long.MAX_VALUE, 1_000L, null) } }

		runCurrent()
		assertEquals(SceneMode.LIVE, fixture.provider.sceneState.value.settings.sceneMode)
		assertEquals(WeatherNotice.UNAVAILABLE, fixture.provider.paramsFor(START_SECONDS).weatherNotice)
	}

	@Test
	fun `expired override never reaches the first frame while cleanup is suspended`() = runTest {
		val fixture = Fixture(backgroundScope)
		fixture.settings.value = fixture.settings.value.copy(
			sceneMode = SceneMode.WEATHER_OVERRIDE,
			weatherOverrideTiming = WeatherOverrideTiming(1_000L, Long.MAX_VALUE, 1_000L, null, "current process"),
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "SNOW" }
		)

		every { fixture.repository.readOverrideClock() } returns OverrideClockReading(0L, 1_000L, null, "current process")
		coEvery { fixture.repository.update(listOf(SettingsMutation.ExpireWeatherOverride)) } coAnswers { awaitCancellation() }

		runCurrent()
		assertEquals(WeatherNotice.UNAVAILABLE, fixture.provider.paramsFor(START_SECONDS).weatherNotice)
		assertNull(fixture.provider.paramsFor(START_SECONDS).precipitation)
		backgroundScope.launch { fixture.provider.expireWeatherOverrideWhileVisible() }

		runCurrent()

		assertEquals(SceneMode.WEATHER_OVERRIDE, fixture.provider.sceneState.value.settings.sceneMode)
		assertEquals(WeatherNotice.UNAVAILABLE, fixture.provider.paramsFor(START_SECONDS).weatherNotice)
		assertNull(fixture.provider.paramsFor(START_SECONDS).precipitation)
	}

	@Test
	fun `failed expiry write keeps visible refresh alive and retries later`() = runTest {
		val stored = PreferenceDataStoreFactory.create(scope = backgroundScope) { temporaryFolder.newFile("expiry.preferences_pb") }

		var failWrite = false
		var writes = 0
		val dataStore = object : DataStore<Preferences> by stored {
			override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
				writes++
				if (failWrite) {
					failWrite = false
					throw IOException("write failed")
				}

				return stored.updateData(transform)
			}
		}

		val repository = SettingsRepository(dataStore, clock = { OverrideClockReading(testScheduler.currentTime, testScheduler.currentTime, 1) })
		repository.update(listOf(SettingsMutation.SetWeatherOverride(SCENE_PRESETS.indexOfFirst { it.name == "SNOW" }, 1)))
		val fixture = Fixture(backgroundScope, repositoryOverride = repository)
		failWrite = true
		writes = 0
		var checks = 0
		val visible = backgroundScope.launch {
			fixture.provider.refreshWhileVisible {
				checks++
				START_SECONDS + testScheduler.currentTime / 1_000
			}
		}

		runCurrent()
		advanceTimeBy(60_000)
		runCurrent()

		assertTrue(visible.isActive)
		assertEquals(1, writes)
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
		assertNull(fixture.provider.paramsFor(START_SECONDS).precipitation)
		val checksAfterFailure = checks
		advanceTimeBy(1_000)
		runCurrent()
		assertEquals(1, writes)
		advanceTimeBy(30_000)
		runCurrent()
		assertTrue(visible.isActive)
		assertTrue(checks > checksAfterFailure)
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
		assertNull(repository.settings.first().weatherOverrideTiming)
	}

	private class Fixture(scope: CoroutineScope, geocoder: ReverseGeocodingRepository = mockk(), repositoryOverride: SettingsRepository? = null) {
		val settings = MutableStateFlow(AppSettings(useDeviceLocation = true, updateIntervalMinutes = 1, animationIdleTimeout = AnimationIdleTimeout.SECONDS_15))
		val weather = mockk<WeatherRepository>()
		val snapshot = WeatherSnapshot(
			observation = WeatherObservation(conditionForWmoCode(3), true, 10.0, 0.0, 5.0, CloudCover(50)),
			observedAtEpochSeconds = START_SECONDS,
			sunriseEpochSeconds = null,
			sunsetEpochSeconds = null
		)

		private val locations = mockk<LocationRepository> {
			coEvery { currentLocation() } returns GeoLocation(52.52, 13.40)
		}

		val repository = repositoryOverride ?: mockk<SettingsRepository> {
			every { defaults } returns AppSettings()
			every { readOverrideClock() } returns OverrideClockReading(100L, 100L, null)
			every { settings } returns this@Fixture.settings
		}

		private val photos = mockk<PhotoBackgroundRepository> {
			every { state } returns MutableStateFlow(PhotoBackgroundState(emptySet()))
		}

		val provider = WeatherSceneProvider(mockk<Context>(relaxed = true), locations, weather, geocoder, repository, photos, mockk<AppLogger>(relaxed = true), scope, weatherCacheFixture())

		init {
			coEvery { weather.current(any(), any()) } returns Result.success(snapshot)
		}
	}

	companion object {
		private const val START_SECONDS = 1_000_000L
	}
}
