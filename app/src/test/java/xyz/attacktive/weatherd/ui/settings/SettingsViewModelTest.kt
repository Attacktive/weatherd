package xyz.attacktive.weatherd.ui.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.GeoPlace
import xyz.attacktive.weatherd.domain.model.PhotoBucket
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.render.SceneAnimationRestartController
import xyz.attacktive.weatherd.domain.render.WeatherSceneProvider
import xyz.attacktive.weatherd.domain.render.WeatherSceneStatus
import xyz.attacktive.weatherd.domain.repository.AppearancePresetRepository
import xyz.attacktive.weatherd.domain.repository.AppearancePresetStorageState
import xyz.attacktive.weatherd.domain.repository.GeocodingRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundState
import xyz.attacktive.weatherd.domain.repository.SettingsMutation
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.settingsMutationsBetween

/**
 * The photo side of the view model: what the failure flag is allowed to say, and what survives the screen going away.
 * The repositories are mocked because every question here is about scheduling and state rather than about files.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	private val settingsRepository = mockk<SettingsRepository>()
	private val appearancePresetRepository = mockk<AppearancePresetRepository>()
	private val geocodingRepository = mockk<GeocodingRepository>()
	private val photoBackgroundRepository = mockk<PhotoBackgroundRepository>()
	private val sceneProvider = mockk<WeatherSceneProvider>()

	@Before
	fun stubRepositories() {
		every { settingsRepository.defaults } returns AppSettings()
		every { settingsRepository.settings } returns flowOf(AppSettings())
		every { appearancePresetRepository.state } returns flowOf(AppearancePresetStorageState.Ready(emptyList()))
		every { photoBackgroundRepository.state } returns MutableStateFlow(PhotoBackgroundState(emptySet()))
		every { sceneProvider.status } returns MutableStateFlow(WeatherSceneStatus())
		coEvery { photoBackgroundRepository.loadThumbnail(any()) } returns null
		coEvery { sceneProvider.refresh(any(), any(), any()) } returns Unit
	}

	@After
	fun resetMainDispatcher() {
		Dispatchers.resetMain()
	}

	/**
	 * Builds the view model with the test's own scheduler behind both scopes, so that [advanceUntilIdle] drives the application-scoped work too.
	 * The application scope is a scope of the test's making rather than the view model's, which is the whole point of the arrangement under test.
	 */
	private fun TestScope.viewModel(repository: SettingsRepository = settingsRepository): SettingsViewModel {
		val dispatcher = StandardTestDispatcher(testScheduler)
		Dispatchers.setMain(dispatcher)

		return SettingsViewModel(
			application = mockk<Application>(relaxed = true),
			settingsRepository = repository,
			appearancePresetRepository = appearancePresetRepository,
			geocodingRepository = geocodingRepository,
			photoBackgroundRepository = photoBackgroundRepository,
			sceneProvider = sceneProvider,
			sceneAnimationRestartController = SceneAnimationRestartController(),
			applicationScope = CoroutineScope(dispatcher)
		).also {
			testScheduler.runCurrent()
		}
	}


	@Test
	fun `immediate scenery resets win before the settings screen receives slider changes`() = runTest {
		val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
			temporaryFolder.newFile("grass.preferences_pb")
		}

		val repository = SettingsRepository(store)
		val viewModel = viewModel(repository)
		try {
			viewModel.setGrassHeightScale(1.3f)
			viewModel.setGrassDensityScale(0.4f)
			viewModel.setGrassMovementScale(0f)
			viewModel.setGroundHazeIntensityScale(2f)
			viewModel.setGroundHazeIntensityScale(1f)
			viewModel.setWalkerPauseSeconds(90)
			viewModel.setWalkerPauseSeconds(45)
			viewModel.setSceneryVerticalOffset(-0.15f)
			viewModel.setGrassHeightScale(1f)
			runCurrent()

			val sparse = repository.settings.first()
			assertEquals(1f, sparse.grassHeightScale)
			assertEquals(0.4f, sparse.grassDensityScale)
			assertEquals(0f, sparse.grassMovementScale)
			assertEquals(1f, sparse.groundHazeIntensityScale)
			assertEquals(45, sparse.walkerPauseSeconds)
			assertEquals(-0.15f, sparse.sceneryVerticalOffset)

			viewModel.setGrassHeightScale(0.6f)
			viewModel.setGrassDensityScale(1.8f)
			viewModel.setGrassDensityScale(1f)
			viewModel.setGrassMovementScale(1f)
			viewModel.setGrassMovementScale(0.5f)
			viewModel.setGroundHazeIntensityScale(0f)
			viewModel.setSceneryVerticalOffset(0f)
			viewModel.setWalkerPauseSeconds(75)
			runCurrent()

			val short = repository.settings.first()
			assertEquals(0.6f, short.grassHeightScale)
			assertEquals(1f, short.grassDensityScale)
			assertEquals(0.5f, short.grassMovementScale)
			assertEquals(0f, short.groundHazeIntensityScale)
			assertEquals(75, short.walkerPauseSeconds)
			assertEquals(0f, short.sceneryVerticalOffset)
		} finally {
			viewModel.viewModelScope.cancel()
		}
	}

	@Test
	fun `solar reset wins when the previous change has not reached the settings screen`() = runTest {
		val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
			temporaryFolder.newFile("solar.preferences_pb")
		}

		val repository = SettingsRepository(store)
		val viewModel = viewModel(repository)
		try {
			viewModel.setSunriseOffsetMinutes(30)
			viewModel.setSunsetOffsetMinutes(-15)
			viewModel.setSunriseOffsetMinutes(0)
			runCurrent()

			val saved = repository.settings.first()
			assertEquals(0, saved.sunriseOffsetMinutes)
			assertEquals(-15, saved.sunsetOffsetMinutes)
		} finally {
			viewModel.viewModelScope.cancel()
		}
	}

	@Test
	fun `returning to live weather resumes acquisition without disabling simulator controls`() = runTest {
		val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
			temporaryFolder.newFile("simulation.preferences_pb")
		}

		val repository = SettingsRepository(store)
		repository.update(listOf(SettingsMutation.SceneSimulatorEnabled(true), SettingsMutation.SceneModeSelection(SceneMode.FULL_SIMULATION)))
		val viewModel = viewModel(repository)
		try {
			coEvery { sceneProvider.refresh(any(), force = true, resolveLocationName = true) } coAnswers {
				assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
			}

			viewModel.returnToLiveWeather()
			runCurrent()

			coVerify(exactly = 1) { sceneProvider.refresh(any(), force = true, resolveLocationName = true) }

			assertTrue(repository.settings.first().sceneSimulatorEnabled)
		} finally {
			viewModel.viewModelScope.cancel()
		}
	}

	@Test
	fun `manual refresh forces weather and location status resolution`() = runTest {
		val viewModel = viewModel()
		runCurrent()

		viewModel.refreshWeather()
		runCurrent()

		coVerify(exactly = 1) { sceneProvider.refresh(any(), force = true, resolveLocationName = true) }
	}

	@Test
	fun `regional defaults survive a settings change before persisted settings emit`() = runTest {
		val delayedSettings = MutableSharedFlow<AppSettings>()
		val defaults = AppSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT)
		every { settingsRepository.defaults } returns defaults
		every { settingsRepository.settings } returns delayedSettings
		coEvery { settingsRepository.update(any()) } returns Unit
		val viewModel = viewModel()

		assertEquals(defaults, viewModel.settings.value)

		viewModel.applySettingsChange(defaults, defaults.copy(showWeatherLabel = true))
		runCurrent()

		coVerify(exactly = 1) { settingsRepository.update(listOf(SettingsMutation.ShowWeatherLabel(true))) }
	}

	@Test
	fun `settings callback keeps the composition snapshot after newer settings arrive`() {
		var latest = AppSettings(backdropScene = BackdropScene.BEACH)
		lateinit var previousSeen: AppSettings
		lateinit var updatedSeen: AppSettings
		val onSave = settingsChangeCallback(latest) { previous, updated ->
			previousSeen = previous
			updatedSeen = updated
		}

		latest = latest.copy(backdropScene = BackdropScene.MOUNTAINS)
		onSave(AppSettings(backdropScene = BackdropScene.BEACH, showWeatherLabel = true))

		assertEquals(BackdropScene.MOUNTAINS, latest.backdropScene)
		assertEquals(
			listOf(SettingsMutation.ShowWeatherLabel(true)),
			settingsMutationsBetween(previousSeen, updatedSeen)
		)
	}

	@Test
	fun `a stale settings callback mutates only the field the user changed`() = runTest {
		val current = AppSettings(backdropScene = xyz.attacktive.weatherd.domain.model.BackdropScene.MOUNTAINS)
		val stale = AppSettings(backdropScene = xyz.attacktive.weatherd.domain.model.BackdropScene.BEACH)
		every { settingsRepository.settings } returns flowOf(current)
		coEvery { settingsRepository.update(any()) } returns Unit
		val viewModel = viewModel()

		viewModel.applySettingsChange(stale, stale.copy(frameRateCap = xyz.attacktive.weatherd.domain.model.FrameRateCap.FPS_10))
		runCurrent()

		coVerify(exactly = 1) { settingsRepository.update(listOf(SettingsMutation.FrameRate(xyz.attacktive.weatherd.domain.model.FrameRateCap.FPS_10))) }
	}

	@Test
	fun `failed preset mutation exposes retry feedback until dismissed`() = runTest {
		coEvery { appearancePresetRepository.create("Storm", any()) } returns Result.failure(IllegalStateException("disk full"))
		val viewModel = viewModel()

		viewModel.createAppearancePreset("Storm")
		runCurrent()

		assertEquals(AppearancePresetMutationState.Failed, viewModel.appearancePresetMutationState.value)

		viewModel.clearAppearancePresetMutationState()

		assertEquals(AppearancePresetMutationState.Idle, viewModel.appearancePresetMutationState.value)
	}

	@Test
	fun `successful preset mutation reports success so the dialog can close`() = runTest {
		coEvery { appearancePresetRepository.create("Storm", any()) } returns Result.success(Unit)
		val viewModel = viewModel()

		viewModel.createAppearancePreset("Storm")
		runCurrent()

		assertEquals(AppearancePresetMutationState.Succeeded, viewModel.appearancePresetMutationState.value)
	}

	@Test
	fun `a failure raised while another import is in flight does not outlive that import`() = runTest {
		val viewModel = viewModel()
		val slowNight = CompletableDeferred<Result<Unit>>()
		coEvery { photoBackgroundRepository.import(PhotoBucket.DAY, any()) } returns Result.failure(IllegalStateException())
		coEvery { photoBackgroundRepository.import(PhotoBucket.NIGHT, any()) } coAnswers { slowNight.await() }

		viewModel.importPhoto(PhotoBucket.NIGHT, mockk())
		viewModel.importPhoto(PhotoBucket.DAY, mockk())
		advanceUntilIdle()
		assertTrue(viewModel.photoImportFailed.value)

		slowNight.complete(Result.success(Unit))
		advanceUntilIdle()

		assertFalse(viewModel.photoImportFailed.value)
	}

	@Test
	fun `an import finishes even though the screen is gone`() = runTest {
		val viewModel = viewModel()
		val slowImport = CompletableDeferred<Unit>()
		var copied = false
		coEvery { photoBackgroundRepository.import(PhotoBucket.DAY, any()) } coAnswers {
			slowImport.await()
			copied = true

			Result.success(Unit)
		}

		viewModel.importPhoto(PhotoBucket.DAY, mockk())
		advanceUntilIdle()

		viewModel.viewModelScope.cancel()
		slowImport.complete(Unit)
		advanceUntilIdle()

		assertTrue(copied)
		assertFalse(viewModel.photoImportFailed.value)
	}

	@Test
	fun `a clear finishes even though the screen is gone`() = runTest {
		val viewModel = viewModel()
		val gate = CompletableDeferred<Unit>()
		var cleared = false
		coEvery { photoBackgroundRepository.clear(PhotoBucket.DAY) } coAnswers {
			gate.await()
			cleared = true
		}

		viewModel.clearPhoto(PhotoBucket.DAY)
		advanceUntilIdle()

		viewModel.viewModelScope.cancel()
		gate.complete(Unit)
		advanceUntilIdle()

		assertTrue(cleared)
	}

	@Test
	fun `fewer than two trimmed characters produce Idle and never call search`() = runTest {
		val viewModel = viewModel()

		viewModel.onCityQueryChange("  ")
		runCurrent()
		assertEquals(CitySearchState.Idle, viewModel.citySearch.value)

		viewModel.onCityQueryChange("a")
		runCurrent()
		assertEquals(CitySearchState.Idle, viewModel.citySearch.value)

		viewModel.onCityQueryChange(" a ")
		runCurrent()
		assertEquals(CitySearchState.Idle, viewModel.citySearch.value)

		coVerify(exactly = 0) { geocodingRepository.search(any()) }
	}

	@Test
	fun `an eligible query waits 400 ms, then yields Loading and Results`() = runTest {
		val viewModel = viewModel()
		val places = listOf(GeoPlace(name = "Tokyo", latitude = 35.6895, longitude = 139.69171))
		val deferred = CompletableDeferred<Result<List<GeoPlace>>>()
		coEvery { geocodingRepository.search("Tokyo") } coAnswers { deferred.await() }

		viewModel.onCityQueryChange("Tokyo")

		advanceTimeBy(399)
		runCurrent()
		assertEquals(CitySearchState.Idle, viewModel.citySearch.value)

		advanceTimeBy(1)
		runCurrent()
		assertEquals(CitySearchState.Loading, viewModel.citySearch.value)

		deferred.complete(Result.success(places))
		runCurrent()
		assertEquals(CitySearchState.Results(places), viewModel.citySearch.value)
	}

	@Test
	fun `an eligible query waits 400 ms, then yields Empty and Error`() = runTest {
		val viewModel = viewModel()
		coEvery { geocodingRepository.search("EmptyCity") } returns Result.success(emptyList())
		coEvery { geocodingRepository.search("ErrorCity") } returns Result.failure(IllegalStateException("boom"))

		viewModel.onCityQueryChange("EmptyCity")
		advanceTimeBy(400)
		runCurrent()
		assertEquals(CitySearchState.Empty, viewModel.citySearch.value)

		viewModel.onCityQueryChange("ErrorCity")
		advanceTimeBy(400)
		runCurrent()
		assertEquals(CitySearchState.Error("boom"), viewModel.citySearch.value)
	}

	@Test
	fun `immediate search executes without advancing virtual time and is not repeated when the debounce window elapses`() = runTest {
		val viewModel = viewModel()
		val places = listOf(GeoPlace(name = "Rome", latitude = 41.89, longitude = 12.51))
		coEvery { geocodingRepository.search("Rome") } returns Result.success(places)

		viewModel.onCityQueryChange("Rome")
		viewModel.searchCityImmediately("Rome")
		runCurrent()

		assertEquals(CitySearchState.Results(places), viewModel.citySearch.value)
		coVerify(exactly = 1) { geocodingRepository.search("Rome") }

		advanceTimeBy(400)
		runCurrent()
		coVerify(exactly = 1) { geocodingRepository.search("Rome") }
	}

	@Test
	fun `immediate search retries an unchanged query`() = runTest {
		val viewModel = viewModel()
		val places = listOf(GeoPlace(name = "Rome", latitude = 41.89, longitude = 12.51))
		coEvery { geocodingRepository.search("Rome") } returns Result.failure(IllegalStateException("Network failure")) andThen Result.success(places)

		viewModel.onCityQueryChange("Rome")
		advanceTimeBy(400)
		runCurrent()
		assertEquals(CitySearchState.Error("Network failure"), viewModel.citySearch.value)
		coVerify(exactly = 1) { geocodingRepository.search("Rome") }

		viewModel.searchCityImmediately("Rome")
		runCurrent()
		assertEquals(CitySearchState.Results(places), viewModel.citySearch.value)
		coVerify(exactly = 2) { geocodingRepository.search("Rome") }
	}

	@Test
	fun `a later query cancels a blocked earlier query and only the later result reaches citySearch`() = runTest {
		val viewModel = viewModel()
		val slowDeferred = CompletableDeferred<Result<List<GeoPlace>>>()
		val tokyoPlaces = listOf(GeoPlace(name = "Tokyo", latitude = 35.6895, longitude = 139.69171))
		val osakaPlaces = listOf(GeoPlace(name = "Osaka", latitude = 34.6937, longitude = 135.5023))

		coEvery { geocodingRepository.search("Tokyo") } coAnswers { slowDeferred.await() }

		coEvery { geocodingRepository.search("Osaka") } returns Result.success(osakaPlaces)

		viewModel.onCityQueryChange("Tokyo")
		advanceTimeBy(400)
		runCurrent()
		assertEquals(CitySearchState.Loading, viewModel.citySearch.value)

		viewModel.onCityQueryChange("Osaka")
		advanceTimeBy(400)
		runCurrent()

		assertEquals(CitySearchState.Results(osakaPlaces), viewModel.citySearch.value)

		slowDeferred.complete(Result.success(tokyoPlaces))
		advanceUntilIdle()

		assertEquals(CitySearchState.Results(osakaPlaces), viewModel.citySearch.value)
	}

	@Test
	fun `clearing during loading returns to Idle and the canceled request never becomes Error`() = runTest {
		val viewModel = viewModel()
		val deferred = CompletableDeferred<Result<List<GeoPlace>>>()
		coEvery { geocodingRepository.search("Tokyo") } coAnswers { deferred.await() }

		viewModel.onCityQueryChange("Tokyo")
		advanceTimeBy(400)
		runCurrent()
		assertEquals(CitySearchState.Loading, viewModel.citySearch.value)

		viewModel.clearCityQuery()
		runCurrent()
		assertEquals(CitySearchState.Idle, viewModel.citySearch.value)

		deferred.complete(Result.failure(IllegalStateException("Canceled request failure")))
		advanceUntilIdle()

		assertEquals(CitySearchState.Idle, viewModel.citySearch.value)
	}

	@Test
	fun `an eligible query edit cancels an active in-flight request during debounce`() = runTest {
		val viewModel = viewModel()
		val tokyoDeferred = CompletableDeferred<Result<List<GeoPlace>>>()
		val tokyoPlaces = listOf(GeoPlace(name = "Tokyo", latitude = 35.6895, longitude = 139.69171))
		val tokyooPlaces = listOf(GeoPlace(name = "Tokyoo", latitude = 35.0, longitude = 139.0))
		coEvery { geocodingRepository.search("Tokyo") } coAnswers { tokyoDeferred.await() }

		coEvery { geocodingRepository.search("Tokyoo") } returns Result.success(tokyooPlaces)

		viewModel.searchCityImmediately("Tokyo")
		runCurrent()
		assertEquals(CitySearchState.Loading, viewModel.citySearch.value)

		viewModel.onCityQueryChange("Tokyoo")
		runCurrent()

		tokyoDeferred.complete(Result.success(tokyoPlaces))
		runCurrent()

		assertNotEquals(CitySearchState.Results(tokyoPlaces), viewModel.citySearch.value)

		advanceTimeBy(400)
		runCurrent()
		assertEquals(CitySearchState.Results(tokyooPlaces), viewModel.citySearch.value)
	}
}
