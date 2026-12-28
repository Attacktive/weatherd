package xyz.attacktive.weatherd.domain.repository

import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.AppearancePresetSnapshot
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.FrameRateCap
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.OverrideClockReading
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.WeatherProviderType
import xyz.attacktive.weatherd.domain.model.appliedTo
import xyz.attacktive.weatherd.domain.model.defaultAppSettings
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	private fun TestScope.dataStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = backgroundScope) {
		temporaryFolder.newFile("settings.preferences_pb")
	}

	@Test
	fun `defaults are returned before anything is saved`() = runTest {
		val repository = SettingsRepository(dataStore())

		val settings = repository.settings.first()
		assertEquals(defaultAppSettings(), settings)
		assertFalse(settings.sceneSimulatorEnabled)
		assertEquals(SceneMode.LIVE, settings.sceneMode)
		assertFalse(settings.wallpaperScrollingEnabled)
		assertFalse(settings.showWeatherLabel)
		assertFalse(settings.showLocationLabel)
	}

	@Test
	fun `sky greetings retain hidden duration and independent mutations clamp values`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val defaults = repository.settings.first()
		assertFalse(defaults.skyGreetingsEnabled)
		assertEquals(5, defaults.skyGreetingDurationSeconds)

		repository.save(defaults.copy(skyGreetingsEnabled = false, skyGreetingDurationSeconds = 8))
		val hidden = SettingsRepository(store).settings.first()
		assertFalse(hidden.skyGreetingsEnabled)
		assertEquals(8, hidden.skyGreetingDurationSeconds)

		repository.update(settingsMutationsBetween(hidden, hidden.copy(skyGreetingsEnabled = true)))
		repository.update(settingsMutationsBetween(hidden, hidden.copy(skyGreetingDurationSeconds = 99)))
		val updated = SettingsRepository(store).settings.first()
		assertTrue(updated.skyGreetingsEnabled)
		assertEquals(10, updated.skyGreetingDurationSeconds)

		repository.update(listOf(SettingsMutation.SkyGreetingDurationSeconds(-1), SettingsMutation.SkyGreetingsEnabled(false)))
		val disabled = SettingsRepository(store).settings.first()
		assertFalse(disabled.skyGreetingsEnabled)
		assertEquals(2, disabled.skyGreetingDurationSeconds)

		store.edit { it[intPreferencesKey("sky_greeting_duration_seconds")] = 100 }
		assertEquals(10, SettingsRepository(store).settings.first().skyGreetingDurationSeconds)
	}

	@Test
	fun `rolling hills setting survives reopening`() = runTest {
		val dataStore = dataStore()
		SettingsRepository(dataStore).save(AppSettings(backdropScene = BackdropScene.ROLLING_HILLS))

		assertEquals(BackdropScene.ROLLING_HILLS, SettingsRepository(dataStore).settings.first().backdropScene)
	}

	@Test
	fun `village setting survives reopening`() = runTest {
		val dataStore = dataStore()
		SettingsRepository(dataStore).save(AppSettings(backdropScene = BackdropScene.VILLAGE, treeSeason = TreeSeason.WINTER))

		val reopened = SettingsRepository(dataStore).settings.first()
		assertEquals(BackdropScene.VILLAGE, reopened.backdropScene)
		assertEquals(TreeSeason.WINTER, reopened.treeSeason)
	}

	@Test
	fun `village grandparents persist independently through save and mutations`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val defaults = repository.settings.first()
		assertFalse(defaults.villageGrandparentsEnabled)

		repository.save(defaults.copy(backdropScene = BackdropScene.MOUNTAINS, villageGrandparentsEnabled = true, loneTreeWalkerEnabled = true))
		val saved = SettingsRepository(store).settings.first()
		assertTrue(saved.villageGrandparentsEnabled)
		assertFalse(saved.villageAnimalsEnabled)
		assertTrue(saved.loneTreeWalkerEnabled)
		assertEquals(BackdropScene.MOUNTAINS, saved.backdropScene)

		repository.update(settingsMutationsBetween(saved, saved.copy(villageAnimalsEnabled = true)))
		repository.update(settingsMutationsBetween(saved, saved.copy(villageGrandparentsEnabled = false)))
		val updated = SettingsRepository(store).settings.first()
		assertFalse(updated.villageGrandparentsEnabled)
		assertTrue(updated.villageAnimalsEnabled)
		assertTrue(updated.loneTreeWalkerEnabled)
		assertEquals(BackdropScene.MOUNTAINS, updated.backdropScene)

		repository.update(listOf(SettingsMutation.VillageGrandparentsEnabled(true)))
		val enabled = SettingsRepository(store).settings.first()
		assertTrue(enabled.villageGrandparentsEnabled)
		assertTrue(enabled.villageAnimalsEnabled)
	}

	@Test
	fun `temperature defaults follow the regional weather convention`() {
		assertEquals(TemperatureUnit.FAHRENHEIT, defaultAppSettings(Locale.US).temperatureUnit)
		assertEquals(TemperatureUnit.FAHRENHEIT, defaultAppSettings(Locale.Builder().setLanguage("es").setRegion("PR").build()).temperatureUnit)
		assertEquals(TemperatureUnit.CELSIUS, defaultAppSettings(Locale.KOREA).temperatureUnit)
		assertEquals(TemperatureUnit.CELSIUS, defaultAppSettings(Locale.UK).temperatureUnit)
	}

	@Test
	fun `saved settings round-trip`() = runTest {
		val repository = SettingsRepository(dataStore())
		val updated = AppSettings(
			weatherProvider = WeatherProviderType.MET_NORWAY,
			weatherFallbackProvider = WeatherProviderType.DWD_ICON_GLOBAL,
			updateIntervalMinutes = 120,
			useDeviceLocation = false,
			manualLatitude = 35.68,
			manualLongitude = 139.69,
			manualLocationLabel = "Tokyo, Japan",
			backdropScene = BackdropScene.MOUNTAINS,
			showWeatherLabel = false,
			showLocationLabel = true,
			temperatureUnit = TemperatureUnit.FAHRENHEIT,
			frameRateCap = FrameRateCap.FPS_30,
			wallpaperScrollingEnabled = true,
			cloudContrastScale = 1.35f,
			skyBrightnessScale = 0.8f,
			nightBrightnessScale = 0.35f,
			skySaturationScale = 1.25f,
			skyColorPreset = SkyColorPreset.PASTEL,
			sunVisible = false,
			moonVisible = false,
			sunSizeScale = 1.65f,
			moonSizeScale = 1.35f,
			sunColorPreset = SunColorPreset.GOLDEN,
			sunStyle = SunStyle.RADIANT,
			sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO,
			lensFlareEnabled = false,
			rainbowSizeScale = 1.35f,
			lensFlareMotionEnabled = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = 7,
			sceneSimulatorDayPhase = DayPhase.DUSK,
			sceneSimulatorCelestialProgress = 0.73f,
			wallpaperDimmingStrength = 0.4f,
			statusBarShadeStrength = 0.25f,
			seasonalCelebrationsEnabled = false,
			forceHolidayCelebration = true,
			forcedHolidayCelebration = HolidayCelebration.CHRISTMAS
		)

		repository.save(updated)

		assertEquals(updated, repository.settings.first())
	}

	@Test
	fun `lens flare motion opt-in can be disabled after repository reopen`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)

		repository.save(repository.settings.first().copy(lensFlareMotionEnabled = true))

		val reopenedRepository = SettingsRepository(dataStore)
		assertTrue(reopenedRepository.settings.first().lensFlareMotionEnabled)

		reopenedRepository.save(reopenedRepository.settings.first().copy(lensFlareMotionEnabled = false))

		val finalRepository = SettingsRepository(dataStore)
		assertFalse(finalRepository.settings.first().lensFlareMotionEnabled)
	}

	@Test
	fun `an unrecognized stored weather provider falls back to Open-Meteo`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("weather_provider")] = "WEATHER_9000" }

		assertEquals(defaultAppSettings().weatherProvider, repository.settings.first().weatherProvider)
	}

	@Test
	fun `a stored regional fallback is replaced by the global default`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("weather_fallback_provider")] = WeatherProviderType.ITALIA_METEO.name }

		assertEquals(defaultAppSettings().weatherFallbackProvider, repository.settings.first().weatherFallbackProvider)
	}

	@Test
	fun `saving a regional fallback persists the global default instead`() = runTest {
		val repository = SettingsRepository(dataStore())

		repository.save(AppSettings(weatherFallbackProvider = WeatherProviderType.DWD_ICON_D2))

		assertEquals(defaultAppSettings().weatherFallbackProvider, repository.settings.first().weatherFallbackProvider)
	}

	@Test
	fun `an unrecognized stored backdrop scene falls back to NONE`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("backdrop_scene")] = "DISCOTHEQUE" }

		assertEquals(defaultAppSettings().backdropScene, repository.settings.first().backdropScene)
	}

	@Test
	fun `an unrecognized stored temperature unit falls back to default`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "KELVIN" }

		assertEquals(defaultAppSettings().temperatureUnit, repository.settings.first().temperatureUnit)
	}

	@Test
	fun `an unrecognized stored frame rate cap falls back to uncapped`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("frame_rate_cap")] = "FPS_240" }

		assertEquals(defaultAppSettings().frameRateCap, repository.settings.first().frameRateCap)
	}

	@Test
	fun `an unrecognized stored simulator day phase falls back to day`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("scene_simulator_day_phase")] = "MIDNIGHT_BLUE" }

		assertEquals(DayPhase.DAY, repository.settings.first().sceneSimulatorDayPhase)
	}

	@Test
	fun `an unrecognized stored sky color preset falls back to natural`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		dataStore.edit { it[stringPreferencesKey("sky_color_preset")] = "RADIOACTIVE" }

		assertEquals(defaultAppSettings().skyColorPreset, repository.settings.first().skyColorPreset)
	}

	@Test
	fun `clearing manual location removes the coordinates`() = runTest {
		val repository = SettingsRepository(dataStore())
		repository.save(AppSettings(useDeviceLocation = false, manualLatitude = 1.0, manualLongitude = 2.0, manualLocationLabel = "Somewhere"))

		repository.save(AppSettings(useDeviceLocation = false, manualLatitude = null, manualLongitude = null, manualLocationLabel = null))

		val settings = repository.settings.first()
		assertNull(settings.manualLatitude)
		assertNull(settings.manualLongitude)
		assertNull(settings.manualLocationLabel)
	}

	@Test
	fun `round-trips the intensity scales`() = runTest {
		val repository = SettingsRepository(dataStore())

		repository.save(AppSettings(precipitationIntensityScale = 0.4f, windIntensityScale = 1.8f, cloudIntensityScale = 0.6f, cloudSizeScale = 1.7f, cloudCountScale = 0.7f, cloudContrastScale = 1.3f, skyBrightnessScale = 0.8f, nightBrightnessScale = 0.4f, skySaturationScale = 1.2f, skyColorPreset = SkyColorPreset.WARM))

		val settings = repository.settings.first()
		assertEquals(0.4f, settings.precipitationIntensityScale, 0.0001f)
		assertEquals(1.8f, settings.windIntensityScale, 0.0001f)
		assertEquals(0.6f, settings.cloudIntensityScale, 0.0001f)
		assertEquals(1.5f, settings.cloudSizeScale, 0.0001f)
		assertEquals(0.7f, settings.cloudCountScale, 0.0001f)
		assertEquals(1.3f, settings.cloudContrastScale, 0.0001f)
		assertEquals(0.8f, settings.skyBrightnessScale, 0.0001f)
		assertEquals(0.4f, settings.nightBrightnessScale, 0.0001f)
		assertEquals(1.2f, settings.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.WARM, settings.skyColorPreset)
	}

	@Test
	fun `absent intensity scales read as unscaled`() = runTest {
		val repository = SettingsRepository(dataStore())

		val settings = repository.settings.first()

		assertEquals(1f, settings.precipitationIntensityScale, 0.0001f)
		assertEquals(1f, settings.windIntensityScale, 0.0001f)
		assertEquals(1f, settings.cloudIntensityScale, 0.0001f)
		assertEquals(1f, settings.cloudSizeScale, 0.0001f)
		assertEquals(1f, settings.cloudCountScale, 0.0001f)
		assertEquals(1f, settings.cloudContrastScale, 0.0001f)
		assertEquals(1f, settings.skyBrightnessScale, 0.0001f)
		assertEquals(1f, settings.nightBrightnessScale, 0.0001f)
		assertEquals(1f, settings.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.NATURAL, settings.skyColorPreset)
	}

	@Test
	fun `applying a preset changes only appearance-owned settings`() = runTest {
		val repository = SettingsRepository(dataStore())
		val original = AppSettings(
			weatherProvider = WeatherProviderType.MET_NORWAY,
			weatherFallbackProvider = WeatherProviderType.DWD_ICON_GLOBAL,
			updateIntervalMinutes = 120,
			useDeviceLocation = false,
			manualLatitude = 35.68,
			manualLongitude = 139.69,
			manualLocationLabel = "Tokyo, Japan",
			temperatureUnit = TemperatureUnit.FAHRENHEIT,
			frameRateCap = FrameRateCap.FPS_10,
			wallpaperScrollingEnabled = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = 4,
			sceneSimulatorDayPhase = DayPhase.NIGHT,
			sceneSimulatorCelestialProgress = 0.8f
		)

		val preset = AppearancePresetSnapshot(
			backdropScene = BackdropScene.BEACH,
			showWeatherLabel = true,
			showLocationLabel = true,
			precipitationIntensityScale = 0.4f,
			windIntensityScale = 1.7f,
			cloudIntensityScale = 0.6f,
			cloudSizeScale = 1.4f,
			cloudCountScale = 1.5f,
			cloudContrastScale = 1.3f,
			skyBrightnessScale = 0.8f,
			nightBrightnessScale = 0.3f,
			skySaturationScale = 1.2f,
			skyColorPreset = SkyColorPreset.PASTEL,
			sunVisible = false,
			moonVisible = false,
			sunSizeScale = 1.6f,
			moonSizeScale = 1.4f,
			sunColorPreset = SunColorPreset.GOLDEN,
			sunStyle = SunStyle.RADIANT,
			sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO,
			lensFlareEnabled = false,
			rainbowSizeScale = 1.25f,
			lensFlareMotionEnabled = true,
			labelVerticalPosition = 0.33f,
			wallpaperDimmingStrength = 0.35f,
			statusBarShadeStrength = 0.2f
		)

		repository.save(original)
		repository.applyAppearancePreset(preset)

		assertEquals(preset.appliedTo(original), repository.settings.first())
	}

	@Test
	fun `excluded settings and preset appearance survive either transaction order`() = runTest {
		val repository = SettingsRepository(dataStore())
		val original = AppSettings(frameRateCap = FrameRateCap.FPS_30)
		val preset = AppearancePresetSnapshot(
			backdropScene = BackdropScene.MOUNTAINS,
			showWeatherLabel = true,
			showLocationLabel = true,
			precipitationIntensityScale = 0.7f,
			windIntensityScale = 1.4f,
			cloudIntensityScale = 0.8f,
			cloudSizeScale = 1.3f,
			cloudCountScale = 1.2f,
			cloudContrastScale = 1.1f,
			skyBrightnessScale = 0.9f,
			nightBrightnessScale = 0.4f,
			skySaturationScale = 1.1f,
			skyColorPreset = SkyColorPreset.WARM,
			sunVisible = false,
			moonVisible = true,
			sunSizeScale = 1.2f,
			moonSizeScale = 0.85f,
			sunColorPreset = SunColorPreset.ORANGE,
			sunStyle = SunStyle.RADIANT,
			sunbeamMode = SunbeamMode.OFF,
			lensFlareEnabled = true,
			rainbowSizeScale = 0.75f,
			lensFlareMotionEnabled = true,
			labelVerticalPosition = 0.5f
		)

		val excludedMutation = SettingsMutation.FrameRate(FrameRateCap.FPS_10)
		val expected = preset.appliedTo(original).copy(frameRateCap = FrameRateCap.FPS_10)

		repository.save(original)
		repository.applyAppearancePreset(preset)
		repository.update(listOf(excludedMutation))
		assertEquals(expected, repository.settings.first())

		repository.save(original)
		repository.update(listOf(excludedMutation))
		repository.applyAppearancePreset(preset)
		assertEquals(expected, repository.settings.first())
	}

	@Test
	fun `legacy settings keep classic sun and default appearance restores it`() = runTest {
		val store = dataStore()
		store.edit { it[stringPreferencesKey("sun_color_preset")] = SunColorPreset.GOLDEN.name }

		val repository = SettingsRepository(store)
		assertEquals(SunStyle.CLASSIC, repository.settings.first().sunStyle)
		assertEquals(SunColorPreset.GOLDEN, repository.settings.first().sunColorPreset)

		repository.update(listOf(SettingsMutation.SunStyle(SunStyle.RADIANT), SettingsMutation.ShowLocationLabel(true)))
		repository.applyAppearancePreset(defaultAppSettings().toAppearancePresetSnapshot())

		assertEquals(SunStyle.CLASSIC, SettingsRepository(store).settings.first().sunStyle)
	}

	@Test
	fun `sun style mutations preserve unrelated changes from stale settings`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		for (style in SunStyle.entries) {
			repository.save(defaultAppSettings().copy(showLocationLabel = false))
			val stale = repository.settings.first()
			repository.update(settingsMutationsBetween(stale, stale.copy(sunStyle = style)))
			repository.update(settingsMutationsBetween(stale, stale.copy(showLocationLabel = true)))

			val reopened = SettingsRepository(store).settings.first()
			assertEquals(style, reopened.sunStyle)
			assertTrue(reopened.showLocationLabel)

			repository.applyAppearancePreset(defaultAppSettings().toAppearancePresetSnapshot())
			assertEquals(SunStyle.CLASSIC, SettingsRepository(store).settings.first().sunStyle)
		}
	}

	@Test
	fun `legacy settings keep default through clouds sunbeams and default appearance restores it`() = runTest {
		val store = dataStore()
		store.edit { it[stringPreferencesKey("sun_color_preset")] = SunColorPreset.GOLDEN.name }

		val repository = SettingsRepository(store)
		assertEquals(SunbeamMode.THROUGH_CLOUDS, repository.settings.first().sunbeamMode)

		repository.update(listOf(SettingsMutation.SunbeamModeMutation(SunbeamMode.CLEAR_SKIES_TOO), SettingsMutation.ShowLocationLabel(true)))
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, SettingsRepository(store).settings.first().sunbeamMode)
		assertEquals("CLEAR_SKIES_TOO", store.data.first()[stringPreferencesKey("sunbeam_mode")])

		repository.applyAppearancePreset(defaultAppSettings().toAppearancePresetSnapshot())
		assertEquals(SunbeamMode.THROUGH_CLOUDS, SettingsRepository(store).settings.first().sunbeamMode)
	}

	@Test
	fun `sunbeam mode mutations preserve unrelated changes from stale settings`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val stale = repository.settings.first()
		repository.update(settingsMutationsBetween(stale, stale.copy(sunbeamMode = SunbeamMode.OFF)))
		repository.update(settingsMutationsBetween(stale, stale.copy(showLocationLabel = true)))

		val reopened = SettingsRepository(store).settings.first()
		assertEquals(SunbeamMode.OFF, reopened.sunbeamMode)
		assertTrue(reopened.showLocationLabel)
		assertEquals("OFF", store.data.first()[stringPreferencesKey("sunbeam_mode")])

		repository.update(listOf(SettingsMutation.SunbeamModeMutation(SunbeamMode.THROUGH_CLOUDS)))
		assertEquals(SunbeamMode.THROUGH_CLOUDS, SettingsRepository(store).settings.first().sunbeamMode)
		assertTrue(repository.settings.first().showLocationLabel)
	}

	@Test
	fun `settings snapshot diff is replayable as field-specific mutations`() {
		val before = AppSettings(
			backdropScene = BackdropScene.BEACH,
			frameRateCap = FrameRateCap.FPS_30,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION
		)

		val after = before.copy(
			frameRateCap = FrameRateCap.FPS_10,
			sceneSimulatorEnabled = false,
			sceneMode = SceneMode.LIVE,
			moonSizeScale = 1.7f,
			rainbowSizeScale = 1.25f
		)

		assertEquals(
			listOf(
				SettingsMutation.FrameRate(FrameRateCap.FPS_10),
				SettingsMutation.MoonSize(1.7f),
				SettingsMutation.RainbowSize(1.25f),
				SettingsMutation.SceneSimulatorEnabled(false),
				SettingsMutation.SceneModeSelection(SceneMode.LIVE)
			),
			settingsMutationsBetween(before, after)
		)
	}

	@Test
	fun `restore clears timed correction even when devices have equal boot counts`() = runTest {
		val store = dataStore()
		val source = SettingsRepository(store) { OverrideClockReading(1_000_000L, 10_000L, 4, "source") }

		source.update(listOf(SettingsMutation.ShowLocationLabel(true), SettingsMutation.SetWeatherOverride(7, 60)))
		val destination = SettingsRepository(store) { OverrideClockReading(1_100_000L, 20_000L, 4, "destination") }

		destination.clearRestoredWeatherOverride()

		val settings = destination.settings.first()
		assertEquals(SceneMode.LIVE, settings.sceneMode)
		assertNull(settings.weatherOverrideTiming)
		assertTrue(settings.showLocationLabel)
		assertEquals(7, settings.sceneSimulatorPresetIndex)
	}

	@Test
	fun `restore clears indefinite correction`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		repository.update(listOf(SettingsMutation.SetWeatherOverride(3, null)))

		repository.clearRestoredWeatherOverride()

		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
	}

	@Test
	fun `restore preserves full simulation and unrelated settings`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val mutations = listOf(
			SettingsMutation.SceneSimulatorEnabled(true),
			SettingsMutation.SceneSimulatorPresetIndex(5),
			SettingsMutation.SceneSimulatorDayPhase(DayPhase.NIGHT),
			SettingsMutation.ShowLocationLabel(true),
			SettingsMutation.SceneModeSelection(SceneMode.FULL_SIMULATION)
		)

		repository.update(mutations)
		val before = repository.settings.first()

		repository.clearRestoredWeatherOverride()

		assertEquals(before, repository.settings.first())
	}

	@Test
	fun `timed selection survives repository recreation and expires using elapsed time on the same boot`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(1_000_000L, 10_000L, 4)
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(7, 60)))
		now = OverrideClockReading(500_000L, 1_210_000L, 4)
		val restored = SettingsRepository(store) { now }.settings.first()
		assertEquals(SceneMode.WEATHER_OVERRIDE, restored.sceneMode)
		assertEquals(7, restored.sceneSimulatorPresetIndex)
		assertEquals(2_400_000L, restored.weatherOverrideRemainingMillis(now))

		repository.update(listOf(SettingsMutation.TreeSeason(TreeSeason.WINTER)))
		val winter = repository.settings.first()

		assertEquals(TreeSeason.WINTER, winter.treeSeason)
		assertEquals(restored.sceneMode, winter.sceneMode)
		assertEquals(restored.sceneSimulatorPresetIndex, winter.sceneSimulatorPresetIndex)
		assertEquals(restored.weatherOverrideRemainingMillis(now), winter.weatherOverrideRemainingMillis(now))

		now = OverrideClockReading(500_000L, 3_610_000L, 4)
		repository.update(listOf(SettingsMutation.ExpireWeatherOverride))
		now = OverrideClockReading(1L, 1L, 5)
		val expired = SettingsRepository(store) { now }.settings.first()

		assertEquals(SceneMode.LIVE, expired.sceneMode)
		assertEquals(TreeSeason.WINTER, expired.treeSeason)
	}

	@Test
	fun `unknown boot count expires by elapsed time after wall clock rollback`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(10_000_000L, 10_000L, null, "process-one")
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(7, 60)))
		now = OverrideClockReading(1_000_000L, 1_810_000L, null, "process-one")
		assertEquals(1_800_000L, SettingsRepository(store) { now }.settings.first().weatherOverrideRemainingMillis(now))
		now = OverrideClockReading(1_000_000L, 3_610_000L, null, "process-one")
		repository.update(listOf(SettingsMutation.ExpireWeatherOverride))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
	}

	@Test
	fun `unknown boot count reanchors from wall time on process restart`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(10_000_000L, 10_000L, null, "process-one")
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(7, 60)))
		now = OverrideClockReading(10_600_000L, 20L, null, "process-two")
		assertEquals(3_000_000L, SettingsRepository(store) { now }.settings.first().weatherOverrideRemainingMillis(now))
		now = OverrideClockReading(1_000_000L, 3_000_020L, null, "process-two")
		repository.update(listOf(SettingsMutation.ExpireWeatherOverride))
		assertEquals(SceneMode.LIVE, SettingsRepository(store) { now }.settings.first().sceneMode)
	}

	@Test
	fun `unknown boot count restart persists expiry when wall deadline has passed`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(10_000_000L, 10_000L, null, "process-one")
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(7, 60)))
		now = OverrideClockReading(13_600_000L, 20L, null, "process-two")
		assertEquals(SceneMode.LIVE, SettingsRepository(store) { now }.settings.first().sceneMode)
		now = OverrideClockReading(1_000_000L, 30L, null, "process-two")
		assertEquals(SceneMode.LIVE, SettingsRepository(store) { now }.settings.first().sceneMode)
	}

	@Test
	fun `reboot uses wall deadline capped to original duration and stale expiry cannot cancel new override`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(10_000_000L, 100L, 1)
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(2, 30)))
		now = OverrideClockReading(9_000_000L, 50L, 2)
		assertEquals(1_800_000L, repository.settings.first().weatherOverrideRemainingMillis(now))
		now = OverrideClockReading(11_000_000L, 60L, 2)
		assertEquals(1_799_990L, repository.settings.first().weatherOverrideRemainingMillis(now))
		repository.update(listOf(SettingsMutation.SetWeatherOverride(3, null), SettingsMutation.ExpireWeatherOverride))
		val restored = SettingsRepository(store) { now }.settings.first()
		assertEquals(SceneMode.WEATHER_OVERRIDE, restored.sceneMode)
		assertEquals(3, restored.sceneSimulatorPresetIndex)
		assertNull(restored.weatherOverrideRemainingMillis(now))
	}

	@Test
	fun `only selected location changes cancel weather override`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(1, null)))
		repository.update(listOf(SettingsMutation.WeatherProvider(WeatherProviderType.MET_NORWAY), SettingsMutation.UseDeviceLocation(true)))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.ManualLocation(1.0, 2.0, "one")))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.SetWeatherOverride(1, null), SettingsMutation.ManualLocation(1.0, 2.0, "renamed")))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.ManualLocation(1.0, 3.0, "elsewhere")))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
	}

	@Test
	fun `clearing inactive manual location and changing only its label do not cancel device override`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }

		repository.update(listOf(SettingsMutation.ManualLocation(1.0, 2.0, "one"), SettingsMutation.UseDeviceLocation(true)))
		repository.update(listOf(SettingsMutation.SetWeatherOverride(5, null), SettingsMutation.ClearManualLocation))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.UseDeviceLocation(false)))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
	}

	@Test
	fun `expired reboot deadline is persisted and cannot revive after clock rollback`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(1_000_000L, 100L, 1)
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(5, 30)))
		now = OverrideClockReading(2_800_000L, 10L, 2)
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.ExpireWeatherOverride))
		now = OverrideClockReading(1_000_000L, 20L, 2)
		assertEquals(SceneMode.LIVE, SettingsRepository(store) { now }.settings.first().sceneMode)
	}

	@Test
	fun `weather override remains active when advanced simulator is disabled`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(4, null), SettingsMutation.SceneSimulatorEnabled(false)))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
	}

	@Test
	fun `disabling full simulation clears selection and reenabling does not restore it`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }

		repository.update(listOf(SettingsMutation.SceneSimulatorEnabled(true), SettingsMutation.SceneModeSelection(SceneMode.FULL_SIMULATION)))
		repository.update(listOf(SettingsMutation.SceneSimulatorEnabled(false), SettingsMutation.SceneSimulatorEnabled(true)))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
	}

	@Test
	fun `legacy simulator active in debug mode is preserved even when advanced is disabled`() = runTest {
		val store = dataStore()
		store.edit {
			it[booleanPreferencesKey("scene_simulator_enabled")] = false
			it[booleanPreferencesKey("scene_simulator_active")] = true
		}

		val repository = SettingsRepository(store, true) { OverrideClockReading(1_000L, 100L, 1) }

		assertEquals(SceneMode.FULL_SIMULATION, repository.settings.first().sceneMode)
	}

	@Test
	fun `inactive legacy simulator cannot activate when advanced is enabled later`() = runTest {
		val store = dataStore()
		store.edit {
			it[booleanPreferencesKey("scene_simulator_enabled")] = false
			it[booleanPreferencesKey("scene_simulator_active")] = true
			it[intPreferencesKey("scene_simulator_preset_index")] = 8
		}

		val repository = SettingsRepository(store, false) { OverrideClockReading(1_000L, 100L, 1) }

		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.SceneSimulatorEnabled(true)))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
		assertEquals(8, repository.settings.first().sceneSimulatorPresetIndex)
	}

	@Test
	fun `reboot reanchors positive remaining time before a wall clock change`() = runTest {
		val store = dataStore()
		var now = OverrideClockReading(10_000_000L, 100L, 1)
		val repository = SettingsRepository(store) { now }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(2, 30)))
		now = OverrideClockReading(10_600_000L, 20L, 2)
		assertEquals(1_200_000L, SettingsRepository(store) { now }.settings.first().weatherOverrideRemainingMillis(now))
		now = OverrideClockReading(1_000_000L, 600_020L, 2)
		assertEquals(600_000L, SettingsRepository(store) { now }.settings.first().weatherOverrideRemainingMillis(now))
		now = OverrideClockReading(1_000_000L, 1_200_020L, 2)
		repository.update(listOf(SettingsMutation.ExpireWeatherOverride))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
	}

	@Test
	fun `incomplete manual location still selects device and only changing effective target cancels`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }

		repository.update(listOf(SettingsMutation.SetWeatherOverride(1, null), SettingsMutation.UseDeviceLocation(false)))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.ManualLocation(1.0, 2.0, "one")))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.SetWeatherOverride(1, null), SettingsMutation.ManualLocation(1.0, 2.0, "renamed")))
		assertEquals(SceneMode.WEATHER_OVERRIDE, repository.settings.first().sceneMode)
		repository.update(listOf(SettingsMutation.ClearManualLocation))
		assertEquals(SceneMode.LIVE, repository.settings.first().sceneMode)
	}

	@Test(expected = IllegalStateException::class)
	fun `snapshot mapping rejects silently altered override timing`() {
		val before = AppSettings(sceneMode = SceneMode.WEATHER_OVERRIDE)
		val after = before.copy(weatherOverrideTiming = xyz.attacktive.weatherd.domain.model.WeatherOverrideTiming(1L, 1L, 1L, 1))
		settingsMutationsBetween(before, after)
	}



	@Test
	fun `legacy active selection and preset survive migration without resurrecting after live selection`() = runTest {
		val store = dataStore()
		store.edit {
			it[booleanPreferencesKey("scene_simulator_enabled")] = true
			it[booleanPreferencesKey("scene_simulator_active")] = true
			it[intPreferencesKey("scene_simulator_preset_index")] = 9
		}

		val repository = SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }

		assertEquals(SceneMode.FULL_SIMULATION, repository.settings.first().sceneMode)
		assertEquals(9, repository.settings.first().sceneSimulatorPresetIndex)
		repository.update(listOf(SettingsMutation.SceneModeSelection(SceneMode.LIVE)))
		assertEquals(SceneMode.LIVE, SettingsRepository(store) { OverrideClockReading(1_000L, 100L, 1) }.settings.first().sceneMode)
	}

	@Test
	fun `retired unlock effect preference is removed without disturbing wallpaper or unlock refresh settings`() = runTest {
		val store = dataStore()
		val legacyUnlockEffectKey = booleanPreferencesKey("unlock_effect_enabled")
		store.edit {
			it[legacyUnlockEffectKey] = true
			it[booleanPreferencesKey("wallpaper_scrolling_enabled")] = true
			it[booleanPreferencesKey("refresh_on_unlock_enabled")] = true
			it[stringPreferencesKey("tree_season")] = TreeSeason.AUTUMN.name
		}

		val settings = SettingsRepository(store).settings.first()
		assertTrue(settings.wallpaperScrollingEnabled)
		assertTrue(settings.refreshOnUnlockEnabled)
		assertEquals(TreeSeason.AUTUMN, settings.treeSeason)
		assertNull(store.data.first()[legacyUnlockEffectKey])
	}

	@Test
	fun `removing retired unlock effect preference from an unmigrated store preserves legacy spring default`() = runTest {
		val store = dataStore()
		val legacyUnlockEffectKey = booleanPreferencesKey("unlock_effect_enabled")
		store.edit { it[legacyUnlockEffectKey] = true }

		val settings = SettingsRepository(store).settings.first()
		assertEquals(TreeSeason.SPRING, settings.treeSeason)
		assertNull(store.data.first()[legacyUnlockEffectKey])
	}
}
