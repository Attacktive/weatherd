package xyz.attacktive.weatherd.domain.render

import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.BuildConfig
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.CloudCover
import xyz.attacktive.weatherd.domain.model.CustomSkyGradient
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.GeoLocation
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SkyGradientDirection
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.WeatherLabel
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
import xyz.attacktive.weatherd.domain.weather.moonPhaseFor
import xyz.attacktive.weatherd.util.AppLogger

@OptIn(ExperimentalCoroutinesApi::class)
class WeatherSceneProviderTest {
	@Test
	fun `manual weather follows current location and clock without using stale snapshot timing`() {
		val settings = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 0.0,
			manualLongitude = 0.0,
			manualLocationLabel = "Current place",
			sceneMode = SceneMode.WEATHER_OVERRIDE,
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "RAIN" },
			sceneSimulatorDayPhase = DayPhase.NIGHT,
			sceneSimulatorCelestialProgress = 0.9f,
			celestialPath = CelestialPath.ARC,
			showWeatherLabel = true,
			showLocationLabel = true
		)

		val now = Instant.parse("2026-06-01T12:00:00Z").epochSecond
		val fallback = WeatherSceneState(settings)
		val stale = fallback.copy(
			snapshot = snapshotWith(0, isDay = false),
			snapshotTarget = WeatherSceneTarget.from(settings.copy(manualLongitude = 180.0))
		)

		val manual = provider.paramsFor(now, stale, debugToolsAvailable = false)
		val clock = provider.paramsFor(now, fallback.copy(settings = settings.copy(sceneMode = SceneMode.LIVE)))

		assertEquals(DayPhase.DAY, manual.dayPhase)
		assertEquals(clock.celestialProgress, manual.celestialProgress, 0f)
		assertEquals(clock.moonPhase, manual.moonPhase, 0f)
		assertEquals(PrecipitationKind.RAIN, manual.precipitation?.kind)
		assertEquals("Manual: Rain", manual.overlayLabels?.weather)
		assertEquals("Current place", manual.overlayLabels?.location)
		assertNull(manual.weatherNotice)

		val night = provider.paramsFor(now + 12 * 3600, stale, debugToolsAvailable = false)
		assertEquals(DayPhase.NIGHT, night.dayPhase)
		assertEquals(PrecipitationKind.RAIN, night.precipitation?.kind)

		val device = stale.copy(settings = settings.copy(useDeviceLocation = true), deviceLocation = GeoLocation(0.0, 180.0))
		assertEquals(DayPhase.NIGHT, provider.paramsFor(now, device, debugToolsAvailable = false).dayPhase)
	}

	@Test
	fun `live and manual weather move both twilight windows without shifting the real clock or pinned simulation`() {
		val sunrise = Instant.parse("2026-06-01T06:00:00Z").epochSecond
		val sunset = sunrise + 12 * 3600
		val snapshot = snapshotWith(0).copy(sunriseEpochSeconds = sunrise, sunsetEpochSeconds = sunset)
		val settings = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 0.0,
			manualLongitude = 0.0,
			sunriseOffsetMinutes = -60,
			sunsetOffsetMinutes = 120,
			sunVisible = false,
			celestialPath = CelestialPath.ARC
		)

		val state = WeatherSceneState(settings, snapshot, WeatherSceneTarget.from(settings))

		for (mode in listOf(SceneMode.LIVE, SceneMode.WEATHER_OVERRIDE)) {
			val captured = state.copy(settings = settings.copy(sceneMode = mode))
			val dawn = provider.paramsFor(sunrise - 3600, captured)
			val dusk = provider.paramsFor(sunset + 7200, captured)
			assertEquals(DayPhase.DAWN, dawn.dayPhase)
			assertEquals(0.5f, dawn.celestialProgress, 0f)
			assertEquals(DayPhase.DUSK, dusk.dayPhase)
			assertEquals(0.5f, dusk.celestialProgress, 0f)
			assertEquals(moonPhaseFor(sunset + 7200), dusk.moonPhase, 0f)
			assertEquals(DayPhase.DAY, provider.paramsFor(sunset, captured).dayPhase)
			assertEquals(dawn.celestialProgress, provider.paramsFor(sunrise - 3600 + 86400, captured).celestialProgress, 0f)
			assertEquals(DayPhase.DAWN, provider.paramsFor(sunrise - 3600 + 86400, captured).dayPhase)
			assertEquals(0.5f, provider.paramsFor(sunset + 23400, captured).celestialProgress, 0f)
		}

		val simulation = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorDayPhase = DayPhase.NIGHT, sceneSimulatorCelestialProgress = 0.25f)
		val pinned = provider.paramsFor(sunrise - 3600, state.copy(settings = simulation))
		assertEquals(DayPhase.NIGHT, pinned.dayPhase)
		assertEquals(0.25f, pinned.celestialProgress, 0f)
		assertEquals(-60, pinned.sunriseOffsetMinutes)
		assertEquals(120, pinned.sunsetOffsetMinutes)
		assertEquals(DayPhase.DAWN, provider.paramsFor(sunrise, state.copy(settings = AppSettings())).dayPhase)
	}

	@Test
	fun `a single adjustment preserves the opposite twilight and handles dusk extending into tomorrow`() {
		val midnight = Instant.parse("2026-06-01T00:00:00Z").epochSecond
		val snapshot = snapshotWith(0).copy(sunriseEpochSeconds = midnight + 4 * 3600, sunsetEpochSeconds = midnight + 22 * 3600)
		val dawn = sceneParamsFor(snapshot, midnight + 4 * 3600, sunsetOffsetMinutes = 120)
		val dusk = sceneParamsFor(snapshot, midnight + 22 * 3600, sunriseOffsetMinutes = -120)
		assertEquals(DayPhase.DAWN, dawn.dayPhase)
		assertEquals(0.5f, dawn.celestialProgress, 0f)
		assertEquals(DayPhase.DUSK, dusk.dayPhase)
		assertEquals(0.5f, dusk.celestialProgress, 0f)

		for (day in 0..1) {
			val lateDusk = sceneParamsFor(snapshot, midnight + day * 86400, sunsetOffsetMinutes = 120)
			assertEquals(DayPhase.DUSK, lateDusk.dayPhase)
			assertEquals(0.5f, lateDusk.celestialProgress, 0f)
		}
	}

	@Test
	fun `overlapping twilight windows leave both automatic events intact on short days and short nights`() {
		val sunrise = 1_000_000L

		for ((hours, adjustment) in listOf(5 to 120, 19 to -120)) {
			val sunset = sunrise + hours * 3600
			val snapshot = snapshotWith(0).copy(sunriseEpochSeconds = sunrise, sunsetEpochSeconds = sunset)
			val dawn = sceneParamsFor(snapshot, sunrise, sunriseOffsetMinutes = adjustment, sunsetOffsetMinutes = -adjustment)
			val dusk = sceneParamsFor(snapshot, sunset, sunriseOffsetMinutes = adjustment, sunsetOffsetMinutes = -adjustment)
			assertEquals(DayPhase.DAWN, dawn.dayPhase)
			assertEquals(0.5f, dawn.celestialProgress, 0f)
			assertEquals(DayPhase.DUSK, dusk.dayPhase)
			assertEquals(0.5f, dusk.celestialProgress, 0f)
			assertEquals(adjustment, dawn.sunriseOffsetMinutes)
			assertEquals(-adjustment, dawn.sunsetOffsetMinutes)
		}
	}

	@Test
	fun `incomplete solar events do not invent twilight or move the fallback clock`() {
		val now = 1_000_000L
		val night = snapshotWith(0, isDay = false)

		for (snapshot in listOf(night, night.copy(sunriseEpochSeconds = now + 3600), night.copy(sunsetEpochSeconds = now - 3600))) {
			val automatic = sceneParamsFor(snapshot, now, celestialPath = CelestialPath.ARC)
			val adjusted = sceneParamsFor(snapshot, now, celestialPath = CelestialPath.ARC, sunriseOffsetMinutes = -60, sunsetOffsetMinutes = 60)
			assertEquals(DayPhase.NIGHT, adjusted.dayPhase)
			assertEquals(automatic.celestialProgress, adjusted.celestialProgress, 0f)
			assertEquals(backdropSignature(automatic), backdropSignature(adjusted))
		}
	}

	@Test
	fun `manual weather retains matching provider solar timing when live weather is replaced`() {
		val now = Instant.parse("2026-06-01T12:00:00Z").epochSecond
		val settings = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 0.0,
			manualLongitude = 0.0,
			celestialPath = CelestialPath.ARC,
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "RAIN" }
		)

		val state = WeatherSceneState(
			settings = settings,
			snapshot = snapshotWith(0).copy(
				observedAtEpochSeconds = now,
				sunriseEpochSeconds = now - 2 * 3600,
				sunsetEpochSeconds = now + 10 * 3600
			),
			snapshotTarget = WeatherSceneTarget.from(settings)
		)

		val live = provider.paramsFor(now, state)
		val manual = provider.paramsFor(now, state.copy(settings = settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE)))
		val offline = provider.paramsFor(now, state.copy(snapshot = null, snapshotTarget = null))

		assertEquals(DayPhase.DAY, live.dayPhase)
		assertNotEquals(offline.celestialProgress, live.celestialProgress)
		assertEquals(live.dayPhase, manual.dayPhase)
		assertEquals(live.celestialProgress, manual.celestialProgress, 0f)
		assertEquals(live.moonPhase, manual.moonPhase, 0f)
		assertEquals(PrecipitationKind.RAIN, manual.precipitation?.kind)

		val beforeSunrise = state.copy(snapshot = state.snapshot!!.copy(sunriseEpochSeconds = now + 4 * 3600, sunsetEpochSeconds = now + 10 * 3600))
		val liveNight = provider.paramsFor(now, beforeSunrise)
		val manualNight = provider.paramsFor(now, beforeSunrise.copy(settings = settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE)))
		assertEquals(DayPhase.NIGHT, liveNight.dayPhase)
		assertEquals(liveNight.dayPhase, manualNight.dayPhase)
		assertEquals(liveNight.celestialProgress, manualNight.celestialProgress, 0f)
	}

	@Test
	fun `manual weather uses restored device solar timing until a different fix is known`() {
		val now = Instant.parse("2026-06-01T12:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = true, celestialPath = CelestialPath.ARC)
		val location = GeoLocation(0.0, 0.0)
		val state = WeatherSceneState(
			settings = settings,
			snapshot = snapshotWith(0).copy(
				observedAtEpochSeconds = now,
				sunriseEpochSeconds = now + 4 * 3600,
				sunsetEpochSeconds = now + 10 * 3600
			),
			snapshotTarget = WeatherSceneTarget.from(settings, location),
			restoredSnapshot = true
		)

		val live = provider.paramsFor(now, state)
		val manual = state.copy(settings = settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE))
		val restored = provider.paramsFor(now, manual)
		assertEquals(DayPhase.NIGHT, live.dayPhase)
		assertEquals(live.dayPhase, restored.dayPhase)
		assertEquals(live.celestialProgress, restored.celestialProgress, 0f)

		val differentFix = manual.copy(deviceLocation = GeoLocation(0.0, 1.0))
		val noSnapshot = differentFix.copy(snapshot = null, snapshotTarget = null)
		assertEquals(provider.paramsFor(now, noSnapshot).dayPhase, provider.paramsFor(now, differentFix).dayPhase)
		assertEquals(provider.paramsFor(now, noSnapshot).celestialProgress, provider.paramsFor(now, differentFix).celestialProgress, 0f)
	}

	@Test
	fun `manual weather continues acquisition and live mode receives the fetched snapshot`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 52.52,
			manualLongitude = 13.40,
			sceneMode = SceneMode.WEATHER_OVERRIDE,
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "RAIN" }
		)

		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(73))

		provider.refreshWithResult(1_000_000L, debugToolsAvailable = false)

		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_000L, debugToolsAvailable = false).precipitation?.kind)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)
		assertEquals(PrecipitationKind.SNOW, provider.paramsFor(1_000_000L, debugToolsAvailable = false).precipitation?.kind)
	}

	@Test
	fun `manual scene never writes cache and failed acquisition returns to unavailable live weather`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 52.52,
			manualLongitude = 13.40,
			sceneMode = SceneMode.WEATHER_OVERRIDE,
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "RAIN" }
		)

		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.failure(IllegalStateException("offline"))
		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_000L).precipitation?.kind)
		coVerify(exactly = 0) { weatherCache.save(any()) }

		provider.refreshWithResult(1_000_000L, debugToolsAvailable = false)
		assertNull(provider.paramsFor(1_000_000L).weatherNotice)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)
		assertEquals(WeatherNotice.UNAVAILABLE, provider.paramsFor(1_000_000L).weatherNotice)
		coVerify(exactly = 0) { weatherCache.save(any()) }
	}

	@Test
	fun `cloud size normalization covers live simulated and offline scenes`() {
		val now = Instant.parse("2026-11-12T12:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, cloudSizeScale = 2f)
		val fallback = WeatherSceneState(settings)
		val live = fallback.copy(snapshot = snapshotWith(weatherCode = 0))
		val simulated = fallback.copy(settings = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION))

		for (scene in listOf(fallback, live, simulated)) {
			assertEquals(1.5f, provider.paramsFor(now, scene).cloudSizeScale, 0f)
			val nonFinite = scene.copy(settings = scene.settings.copy(cloudSizeScale = Float.NaN))
			assertEquals(1f, provider.paramsFor(now, nonFinite).cloudSizeScale, 0f)
		}
	}

	@Test
	fun `lake reaches live simulated and offline scenes`() {
		val now = Instant.parse("2026-11-12T12:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, backdropScene = BackdropScene.LAKE)
		val fallback = WeatherSceneState(settings)
		val live = fallback.copy(snapshot = snapshotWith(weatherCode = 0))
		val simulated = fallback.copy(settings = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION))

		for (scene in listOf(fallback, live, simulated)) {
			assertEquals(BackdropScene.LAKE, provider.paramsFor(now, scene).backdropScene)
		}
	}

	@Test
	fun `rolling hills reaches live simulated and offline scenes`() {
		val now = Instant.parse("2026-11-12T12:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, backdropScene = BackdropScene.ROLLING_HILLS)
		val fallback = WeatherSceneState(settings)
		val live = fallback.copy(snapshot = snapshotWith(weatherCode = 0))
		val simulated = fallback.copy(settings = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION))

		for (scene in listOf(fallback, live, simulated)) {
			assertEquals(BackdropScene.ROLLING_HILLS, provider.paramsFor(now, scene).backdropScene)
		}
	}

	@Test
	fun `lone tree season and grass reach live simulated and offline scenes`() {
		val now = Instant.parse("2026-10-31T12:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = 37.57, manualLongitude = 126.98, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, treesEnabled = true, grassEnabled = true, grassHeightScale = 1.3f, grassDensityScale = 0.4f, grassMovementScale = 0.2f)
		val fallback = WeatherSceneState(settings)
		val live = fallback.copy(snapshot = snapshotWith(weatherCode = 0))
		val override = fallback.copy(settings = settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE))
		val simulated = fallback.copy(settings = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION))

		for (scene in listOf(fallback, live, override, simulated)) {
			val params = provider.paramsFor(now, scene)
			assertEquals(BackdropScene.LONE_TREE, params.backdropScene)
			assertEquals(TreeSeason.AUTUMN, params.treeSeason)
			assertTrue(params.treesEnabled)
			assertTrue(params.grassEnabled)
			assertEquals(1.3f, params.grassHeightScale)
			assertEquals(0.4f, params.grassDensityScale)
			assertEquals(0.2f, params.grassMovementScale)

			val bare = provider.paramsFor(now, scene.copy(settings = scene.settings.copy(grassEnabled = false, grassHeightScale = 1f, grassDensityScale = 1f, grassMovementScale = 0.5f)))
			assertFalse(bare.grassEnabled)
			assertEquals(backdropSignature(bare), backdropSignature(params))
		}
	}

	@Test
	fun `auto foliage follows selected latitude in live simulated and offline scenes`() {
		val now = Instant.parse("2026-10-31T12:00:00Z").epochSecond
		val settings = AppSettings(
			backdropScene = BackdropScene.TREESCAPE,
			treesEnabled = false,
			treeSeason = TreeSeason.AUTO,
			useDeviceLocation = false,
			manualLatitude = 37.57,
			manualLongitude = 126.98
		)

		val fallback = WeatherSceneState(settings)
		val live = fallback.copy(snapshot = snapshotWith(weatherCode = 0))
		val simulated = fallback.copy(settings = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION))
		for (scene in listOf(fallback, live, simulated)) {
			val north = provider.paramsFor(now, scene)
			assertEquals(BackdropScene.TREESCAPE, north.backdropScene)
			assertFalse(north.treesEnabled)
			assertEquals(TreeSeason.AUTUMN, north.treeSeason)
			val south = provider.paramsFor(now, scene.copy(settings = scene.settings.copy(manualLatitude = -33.9, manualLongitude = 151.2)))
			assertEquals(BackdropScene.TREESCAPE, south.backdropScene)
			assertEquals(TreeSeason.SPRING, south.treeSeason)
			val winter = provider.paramsFor(now, scene.copy(settings = scene.settings.copy(treeSeason = TreeSeason.WINTER)))
			assertEquals(BackdropScene.TREESCAPE, winter.backdropScene)
			assertEquals(TreeSeason.WINTER, winter.treeSeason)
		}

		val device = fallback.copy(settings = settings.copy(useDeviceLocation = true), deviceLocation = GeoLocation(-33.9, 151.2))
		assertEquals(TreeSeason.SPRING, provider.paramsFor(now, device).treeSeason)
		assertEquals(TreeSeason.SPRING, provider.paramsFor(now, device.copy(deviceLocation = null)).treeSeason)
		val winterOverride = device.copy(settings = device.settings.copy(treeSeason = TreeSeason.WINTER))
		assertEquals(TreeSeason.WINTER, provider.paramsFor(now, winterOverride).treeSeason)
	}

	@Test
	fun `seasonal celebrations share live simulated and offline eligibility without refreshing weather`() = runTest {
		val moments = listOf(
			"2026-10-31T22:00:00Z" to HolidayCelebration.HALLOWEEN,
			"2026-12-24T22:00:00Z" to HolidayCelebration.CHRISTMAS,
			"2027-01-01T22:00:00Z" to HolidayCelebration.NEW_YEAR
		)

		for ((instant, holiday) in moments) {
			val now = Instant.parse(instant).epochSecond
			val settings = AppSettings(useDeviceLocation = false, manualLatitude = 0.0, manualLongitude = 0.0)
			val fallback = WeatherSceneState(settings)
			val live = fallback.copy(
				snapshot = snapshotWith(weatherCode = 0, isDay = false).copy(
					observedAtEpochSeconds = now,
					sunriseEpochSeconds = now - 16 * 3600,
					sunsetEpochSeconds = now - 4 * 3600
				)
			)

			for (state in listOf(fallback, live)) {
				val params = provider.paramsFor(now, state)
				val disabled = provider.paramsFor(now, state.copy(settings = settings.copy(seasonalCelebrationsEnabled = false)))
				assertEquals(DayPhase.NIGHT, params.dayPhase)
				assertEquals(holiday, params.holidayCelebration)
				assertEquals(HolidayCelebration.NONE, disabled.holidayCelebration)
				assertEquals(backdropSignature(params), backdropSignature(disabled))
			}

			for (phase in DayPhase.entries) {
				val simulated = fallback.copy(
					settings = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorDayPhase = phase)
				)

				assertEquals(
					if (phase == DayPhase.NIGHT) {
						holiday
					} else {
						HolidayCelebration.NONE
					},
					provider.paramsFor(now, simulated, debugToolsAvailable = false).holidayCelebration
				)
			}
		}

		coVerify(exactly = 0) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `holiday opt out changes both consumers without rewriting a captured state`() {
		val now = Instant.parse("2026-10-31T22:00:00Z").epochSecond
		persistedSettings.value = AppSettings(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorDayPhase = DayPhase.NIGHT)
		val captured = provider.sceneState.value
		assertEquals(HolidayCelebration.HALLOWEEN, provider.paramsFor(now, captured).holidayCelebration)
		persistedSettings.value = persistedSettings.value.copy(seasonalCelebrationsEnabled = false)
		assertEquals(HolidayCelebration.NONE, provider.paramsFor(now).holidayCelebration)
		assertEquals(HolidayCelebration.HALLOWEEN, provider.paramsFor(now, captured).holidayCelebration)
		assertEquals(HolidayCelebration.NONE, provider.paramsFor(Instant.parse("2026-11-01T12:00:00Z").epochSecond, captured).holidayCelebration)
	}

	@Test
	fun `forced holiday uses artifact gate rather than public simulator availability`() {
		val outsideWindow = Instant.parse("2026-07-04T22:00:00Z").epochSecond
		for (holiday in HolidayCelebration.entries.filter { it != HolidayCelebration.NONE }) {
			for (phase in DayPhase.entries) {
				persistedSettings.value = AppSettings(
					sceneSimulatorEnabled = true,
					sceneMode = SceneMode.FULL_SIMULATION,
					sceneSimulatorDayPhase = phase,
					seasonalCelebrationsEnabled = false,
					forceHolidayCelebration = true,
					forcedHolidayCelebration = holiday
				)

				val expected = if (BuildConfig.DEBUG && phase == DayPhase.NIGHT) {
					holiday
				} else {
					HolidayCelebration.NONE
				}

				assertEquals(expected, provider.paramsFor(outsideWindow, debugToolsAvailable = false).holidayCelebration)
			}
		}

		persistedSettings.value = persistedSettings.value.copy(forceHolidayCelebration = false)
		assertEquals(HolidayCelebration.NONE, provider.paramsFor(outsideWindow, debugToolsAvailable = false).holidayCelebration)
	}

	@Test
	fun `full simulation requires available controls`() {
		assertFalse(sceneSimulatorOverridesWeather(SceneMode.FULL_SIMULATION, false, false))
		assertTrue(sceneSimulatorOverridesWeather(SceneMode.FULL_SIMULATION, true, false))
		assertTrue(sceneSimulatorOverridesWeather(SceneMode.FULL_SIMULATION, false, true))
		assertFalse(sceneSimulatorOverridesWeather(SceneMode.WEATHER_OVERRIDE, true, true))
	}

	@Test
	fun `hidden active simulator returns to live weather when debug tools are unavailable`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			sceneSimulatorEnabled = false,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorDayPhase = DayPhase.DAY
		)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3, isDay = false))

		provider.refreshWithResult(1_000_000L, debugToolsAvailable = false)

		assertEquals(DayPhase.NIGHT, provider.paramsFor(1_000_030L, debugToolsAvailable = false).dayPhase)
		coVerify(exactly = 1) { locationRepository.currentLocation() }

		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `forced refresh reports paused while full simulation is effective`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION
		)

		val result = provider.refreshWithResult(1_000_000L, force = true, debugToolsAvailable = false)

		assertEquals(WeatherRefreshOutcome.PAUSED, result.getOrThrow())
		coVerify(exactly = 0) { locationRepository.currentLocation() }
		coVerify(exactly = 0) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `enabled simulator still overrides weather when debug tools are unavailable`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorDayPhase = DayPhase.DAY
		)

		provider.refreshWithResult(1_000_000L, debugToolsAvailable = false)

		assertEquals(DayPhase.DAY, provider.paramsFor(1_000_030L, debugToolsAvailable = false).dayPhase)
		coVerify(exactly = 0) { locationRepository.currentLocation() }

		coVerify(exactly = 0) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `Lone tree keeps its swing through missing weather and every scene mode`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, woodenSwingEnabled = true, sceneSimulatorEnabled = true)
		val fallback = WeatherSceneState(settings)
		assertTrue(provider.paramsFor(100L, fallback).woodenSwingEnabled)

		for (mode in SceneMode.entries) {
			val state = fallback.copy(settings = settings.copy(sceneMode = mode), snapshot = snapshotWith(0))
			assertTrue(mode.name, provider.paramsFor(100L, state, debugToolsAvailable = true).woodenSwingEnabled)
		}
	}

	@Test
	fun `Lone tree keeps its path walker through missing weather and every scene mode`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true, walkerPauseSeconds = 68, walkerSwingVisitEnabled = true, sceneSimulatorEnabled = true)
		val fallback = WeatherSceneState(settings)
		val fallbackParams = provider.paramsFor(100L, fallback)
		assertTrue(fallbackParams.loneTreeWalkerEnabled)
		assertEquals(75, fallbackParams.walkerPauseSeconds)
		assertTrue(fallbackParams.walkerSwingVisitEnabled)

		for (mode in SceneMode.entries) {
			val state = fallback.copy(settings = settings.copy(sceneMode = mode), snapshot = snapshotWith(0))
			val params = provider.paramsFor(100L, state, debugToolsAvailable = true)
			assertTrue(mode.name, params.loneTreeWalkerEnabled)
			assertEquals(mode.name, 75, params.walkerPauseSeconds)
			assertTrue(mode.name, params.walkerSwingVisitEnabled)
		}
	}

	@Test
	fun `summer visitors reach fallback and every scene mode independently of the swing`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, beesEnabled = true, woodenBenchEnabled = true, loneTreeWalkerEnabled = true, walkerBenchVisitEnabled = true, sceneSimulatorEnabled = true)
		val fallback = WeatherSceneState(settings)
		fun checkVisitors(params: SceneParams) {
			assertTrue(params.beesEnabled)
			assertTrue(params.woodenBenchEnabled)
			assertTrue(params.walkerBenchVisitEnabled)
			assertFalse(params.walkerSwingVisitEnabled)
		}

		checkVisitors(provider.paramsFor(100L, fallback))
		for (mode in SceneMode.entries) {
			val state = fallback.copy(settings = settings.copy(sceneMode = mode), snapshot = snapshotWith(0))
			checkVisitors(provider.paramsFor(100L, state, debugToolsAvailable = true))
		}
	}

	@Test
	fun `Auto never carries an imaginary spring bench visit into summer rain`() {
		val spring = Instant.parse("2026-05-31T23:59:56Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = 37.57, manualLongitude = 126.98, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, loneTreeWalkerEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val clear = WeatherSceneState(settings).withWalkerWeather(186.0, spring)
		val rain = clear.copy(snapshot = snapshotWith(63)).withWalkerWeather(188.0, spring + 2)
		val summer = rain.withWalkerWeather(190.0, spring + 4)
		val params = provider.paramsFor(spring + 4, summer)
		val walker = LoneTreeWalker()
		walker.update(params, 190f)
		assertEquals(TreeSeason.SUMMER, params.treeSeason)
		assertFalse(walker.state.visible)
		assertNull(clear.walkerTrip)
		assertNull(rain.walkerTrip)
	}

	@Test
	fun `calendar-only summer entry preserves a dry bench visit when rain arrives`() {
		val boundary = Instant.parse("2026-06-01T00:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = 37.57, manualLongitude = 126.98, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, loneTreeWalkerEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val spring = WeatherSceneState(settings).withWalkerWeather(184.0, boundary - 2)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(boundary, spring), 186f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		val rain = spring.copy(snapshot = snapshotWith(63)).withWalkerWeather(188.0, boundary + 2)
		val fresh = LoneTreeWalker()
		fresh.update(provider.paramsFor(boundary + 2, rain), 188f)
		assertEquals(WalkerDestination.BENCH, fresh.state.destination)
		assertEquals(1f, fresh.state.seated, 0f)
	}

	@Test
	fun `southern Auto summer entry also preserves a bench visit in rain`() {
		val boundary = Instant.parse("2026-12-01T00:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = -37.57, manualLongitude = 144.96, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, loneTreeWalkerEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val spring = WeatherSceneState(settings).withWalkerWeather(184.0, boundary - 2)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(boundary, spring), 186f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		val rain = spring.copy(snapshot = snapshotWith(63)).withWalkerWeather(188.0, boundary + 2)
		val fresh = LoneTreeWalker()
		fresh.update(provider.paramsFor(boundary + 2, rain), 188f)
		assertEquals(WalkerDestination.BENCH, fresh.state.destination)
		assertEquals(1f, fresh.state.seated, 0f)
	}

	@Test
	fun `calendar-only summer entry keeps a committed swing before alternating`() {
		val boundary = Instant.parse("2026-06-01T00:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = 37.57, manualLongitude = 126.98, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val spring = WeatherSceneState(settings).withWalkerWeather(645.0, boundary - 1)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(boundary - 1, spring), 645f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)

		walker.update(provider.paramsFor(boundary, spring), 646f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		val fresh = LoneTreeWalker()
		fresh.update(provider.paramsFor(boundary, spring), 646f)
		assertEquals(WalkerDestination.SWING, fresh.state.destination)

		fresh.update(provider.paramsFor(boundary + 450, spring), 1096f)
		assertEquals(WalkerDestination.BENCH, fresh.state.destination)
	}

	@Test
	fun `changing the pause keeps the seated swing and shortens only the following gap`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, walkerPauseSeconds = 45)
		val active = WeatherSceneState(settings).withWalkerWeather(457.0, 1457L)
		val preview = LoneTreeWalker()
		preview.update(provider.paramsFor(1640L, active), 640f)
		assertEquals(WalkerDestination.SWING, preview.state.destination)
		assertEquals(1f, preview.state.seated, 0f)

		val changed = active.copy(settings = settings.copy(walkerPauseSeconds = 30)).withWalkerWeather(640.0, 1640L, active)
		val params = provider.paramsFor(1640L, changed)
		for (walker in listOf(preview, LoneTreeWalker())) {
			walker.update(params, 640f)
			assertEquals(WalkerDestination.SWING, walker.state.destination)
			assertEquals(1f, walker.state.seated, 0f)

			walker.update(params, 658f)
			assertEquals(1f, walker.state.seated, 0f)

			walker.update(params, 884f)
			assertFalse(walker.state.visible)

			walker.update(params, 890f)
			assertTrue(walker.state.visible)

			walker.update(params, 1082f)
			assertEquals(WalkerDestination.BENCH, walker.state.destination)
			assertEquals(1f, walker.state.seated, 0f)
		}
	}

	@Test
	fun `adding swing visits during a hidden bench stop starts with the swing after fog lifts`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorEnabled = true, sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "FOG" })
		val fog = WeatherSceneState(settings).withWalkerWeather(0.0, 1000L)
		val both = settings.copy(walkerSwingVisitEnabled = true)
		val hidden = fog.copy(settings = both).withWalkerWeather(186.0, 1186L, fog)
		val clear = hidden.copy(settings = both.copy(sceneSimulatorPresetIndex = 0)).withWalkerWeather(410.0, 1410L, hidden)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(1639L, clear, debugToolsAvailable = true), 639f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(provider.paramsFor(2096L, clear, debugToolsAvailable = true), 1096f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)
	}

	@Test
	fun `summer arriving during deep sleep keeps the swing and shares the next bench with a late surface`() {
		val boundary = Instant.parse("2026-06-01T00:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = 37.57, manualLongitude = 126.98, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val spring = WeatherSceneState(settings).withWalkerWeather(645.0, boundary - 457)
		val preview = LoneTreeWalker()
		preview.update(provider.paramsFor(boundary - 457, spring), 645f)
		assertEquals(WalkerDestination.SWING, preview.state.destination)

		preview.update(provider.paramsFor(boundary + 1, spring), 646f)
		assertEquals(WalkerDestination.SWING, preview.state.destination)
		assertEquals(1f, preview.state.seated, 0f)

		val wallpaper = LoneTreeWalker()
		wallpaper.update(provider.paramsFor(boundary + 458, spring), 1103f)
		assertEquals(WalkerDestination.BENCH, wallpaper.state.destination)
		assertEquals(1f, wallpaper.state.seated, 0f)

		val published = spring.withWalkerWeather(1104.0, boundary + 459)
		preview.update(provider.paramsFor(boundary + 459, published), 1104f)
		assertEquals(WalkerDestination.BENCH, preview.state.destination)
		assertEquals(1f, preview.state.seated, 0f)
	}

	@Test
	fun `a weather publication can observe summer first after deep sleep`() {
		val boundary = Instant.parse("2026-12-01T00:00:00Z").epochSecond
		val settings = AppSettings(useDeviceLocation = false, manualLatitude = -37.57, manualLongitude = 144.96, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.AUTO, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val spring = WeatherSceneState(settings).withWalkerWeather(645.0, boundary - 457)
		val summer = spring.withWalkerWeather(646.0, boundary + 1)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(boundary + 1, summer), 646f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(provider.paramsFor(boundary + 458, summer), 1103f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)
	}

	@Test
	fun `clearing fog during the approach counts the revealed bench visit`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorEnabled = true)
		val clear = WeatherSceneState(settings).withWalkerWeather(0.0, 1000L)
		val fog = clear.copy(settings = settings.copy(sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "FOG" })).withWalkerWeather(430.0, 1430L, clear)
		val restored = fog.copy(settings = settings).withWalkerWeather(600.0, 1600L, fog)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(1639L, restored, debugToolsAvailable = true), 639f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(provider.paramsFor(2096L, restored, debugToolsAvailable = true), 1096f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
	}

	@Test
	fun `fully sheltered trips do not consume alternating destinations`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorEnabled = true)
		for (name in listOf("FOG", "SLEET", "THUNDERSTORM")) {
			val clear = WeatherSceneState(settings).withWalkerWeather(0.0, 1000L)
			val sheltered = clear.copy(settings = settings.copy(sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == name })).withWalkerWeather(430.0, 1430L, clear)
			val restored = sheltered.copy(settings = settings).withWalkerWeather(890.0, 1890L, sheltered)
			val walker = LoneTreeWalker()
			val seatedTime = if (name == "THUNDERSTORM") { 1050f } else { 1100f }
			walker.update(provider.paramsFor(1000L + seatedTime.toLong(), restored, debugToolsAvailable = true), seatedTime)
			assertEquals(name, WalkerDestination.BENCH, walker.state.destination)
			assertEquals(name, 1f, walker.state.seated, 0f)
		}
	}

	@Test
	fun `turning on both visits starts with the swing regardless of uptime and then alternates`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val active = WeatherSceneState(settings).withWalkerWeather(457.0)
		val first = LoneTreeWalker()
		first.update(provider.paramsFor(100L, active), 647f)
		assertEquals(WalkerDestination.SWING, first.state.destination)

		val next = active.copy(snapshot = snapshotWith(0)).withWalkerWeather(950.0)
		val late = LoneTreeWalker()
		late.update(provider.paramsFor(101L, next), 1104f)
		assertEquals(WalkerDestination.BENCH, late.state.destination)
		assertEquals(1f, late.state.seated, 0f)
	}

	@Test
	fun `rain after the walker sits on the bench keeps the seat occupied on a fresh surface`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, loneTreeWalkerEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val clear = WeatherSceneState(settings).withWalkerWeather(186.0)
		val rainy = clear.copy(snapshot = snapshotWith(63)).withWalkerWeather(188.0)
		val preview = LoneTreeWalker()
		preview.update(provider.paramsFor(100L, clear), 186f)
		assertEquals(1f, preview.state.seated, 0f)

		val params = provider.paramsFor(102L, rainy)
		val wallpaper = LoneTreeWalker()
		preview.update(params, 188f)
		wallpaper.update(params, 188f)
		assertEquals(1f, wallpaper.state.seated, 0f)
		assertEquals(preview.state.refX, wallpaper.state.refX, 0.001f)
		assertEquals(preview.state.refY, wallpaper.state.refY, 0.001f)
	}

	@Test
	fun `fresh wallpaper and existing preview share the same trip after rain arrives`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, treeSeason = TreeSeason.WINTER)
		val clear = WeatherSceneState(settings).withWalkerWeather(910.0)
		val rain = clear.copy(snapshot = snapshotWith(63)).withWalkerWeather(910.125)
		val preview = LoneTreeWalker()
		preview.update(provider.paramsFor(100L, clear), 910f)
		preview.update(provider.paramsFor(101L, rain), 910.125f)
		preview.update(provider.paramsFor(190L, rain), 1000f)
		val wallpaper = LoneTreeWalker()
		wallpaper.update(provider.paramsFor(190L, rain), 1000f)
		assertTrue(preview.state.visible)
		assertTrue(wallpaper.state.visible)
		assertEquals(preview.state.refY, wallpaper.state.refY, 0.001f)
		assertTrue(preview.state.footprintCount > 0)
		assertEquals(preview.state.footprintCount, wallpaper.state.footprintCount)
		assertEquals(preview.state.footprints[0].refY, wallpaper.state.footprints[0].refY, 0.001f)
	}

	@Test
	fun `rain after a frozen pause cannot start the next walk until motion resumes`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, treeSeason = TreeSeason.WINTER)
		val clear = WeatherSceneState(settings).withWalkerWeather(896.0)
		val rain = clear.copy(snapshot = snapshotWith(63)).withWalkerWeather(910.0)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(100L, clear), 896f)
		assertFalse(walker.state.visible)

		val rainy = provider.paramsFor(114L, rain)
		walker.update(rainy, 896f)
		assertFalse(walker.state.visible)

		walker.update(rainy, 910f)
		assertTrue(walker.state.visible)

		val fresh = LoneTreeWalker()
		fresh.update(rainy, 910f)
		assertEquals(fresh.state.refY, walker.state.refY, 0.001f)
	}

	@Test
	fun `a frozen return walk keeps its direction and tracks across multiple provider changes`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, treeSeason = TreeSeason.WINTER)
		val clear = WeatherSceneState(settings).withWalkerWeather(825.0)
		val rain = clear.copy(snapshot = snapshotWith(63)).withWalkerWeather(910.0)
		val dryAgain = rain.copy(snapshot = snapshotWith(0)).withWalkerWeather(1400.0)
		val walker = LoneTreeWalker()
		walker.update(provider.paramsFor(100L, clear), 825f)
		assertTrue(walker.state.facingViewer)
		assertTrue(walker.state.footprintCount > 0)

		val position = walker.state.refY
		val track = walker.state.footprints[0].refY
		walker.update(provider.paramsFor(185L, rain), 825f)
		walker.update(provider.paramsFor(675L, dryAgain), 825f)
		assertTrue(walker.state.visible)
		assertTrue(walker.state.facingViewer)
		assertEquals(position, walker.state.refY, 0f)
		assertTrue(walker.state.footprintCount > 0)
		assertEquals(track, walker.state.footprints[0].refY, 0f)
	}

	@Test
	fun `continuous rain never replays a seated visit when the frame clock wraps`() {
		val settings = AppSettings(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true, woodenSwingEnabled = true, walkerSwingVisitEnabled = true)
		val clear = WeatherSceneState(settings).withWalkerWeather(1099.0)
		val rain = clear.copy(snapshot = snapshotWith(63)).withWalkerWeather(1100.0)
		val rainy = provider.paramsFor(100L, rain)
		val walker = LoneTreeWalker()
		walker.update(rainy, 1100f)
		assertEquals(1f, walker.state.seated, 0f)

		val later = 22_700_000_000_000L
		val wrapped = sceneAnimationTimeSeconds(later)
		walker.update(rainy, wrapped, animationSeconds = later / 1e9)
		assertTrue(walker.state.visible)
		assertEquals(0f, walker.state.seated, 0f)

		// The first visit ended at 1,357s including its pause; the rainy walk is now 23s in.
		val outbound = LoneTreeWalker()
		outbound.update(rainy.copy(walkerTrip = null), 9f)
		assertEquals(outbound.state.refY, walker.state.refY, 0.001f)

		val fresh = LoneTreeWalker()
		fresh.update(provider.paramsFor(21_701L, rain), sceneAnimationTimeSeconds(later + 1_000_000_000L), animationSeconds = 22_701.0)
		assertTrue(fresh.state.visible)
		assertEquals(0f, fresh.state.seated, 0f)
		assertTrue(fresh.state.refY < walker.state.refY)
	}

	@Test
	fun `grandparents stay independent of pets and the walker in fallback and every scene mode`() {
		val settings = AppSettings(backdropScene = BackdropScene.VILLAGE, villageGrandparentsEnabled = true, sceneSimulatorEnabled = true)
		val fallback = WeatherSceneState(settings)
		assertTrue(provider.paramsFor(100L, fallback).villageGrandparentsEnabled)

		for (mode in SceneMode.entries) {
			val state = fallback.copy(settings = settings.copy(sceneMode = mode), snapshot = snapshotWith(0))
			val params = provider.paramsFor(100L, state, debugToolsAvailable = true)
			assertTrue(mode.name, params.villageGrandparentsEnabled)
			assertFalse(mode.name, params.villageAnimalsEnabled)
			assertFalse(mode.name, params.loneTreeWalkerEnabled)
		}
	}

	@Test
	fun `Village keeps its animals through missing weather and every scene mode`() {
		val settings = AppSettings(backdropScene = BackdropScene.VILLAGE, villageAnimalsEnabled = true, sceneSimulatorEnabled = true)
		val fallback = WeatherSceneState(settings)
		assertTrue(provider.paramsFor(100L, fallback).villageAnimalsEnabled)

		for (mode in SceneMode.entries) {
			val state = fallback.copy(settings = settings.copy(sceneMode = mode), snapshot = snapshotWith(0))
			assertTrue(mode.name, provider.paramsFor(100L, state, debugToolsAvailable = true).villageAnimalsEnabled)
		}
	}

	@Test
	fun `christmas evergreen decorations follow seasonal celebrations across missing weather and every scene mode`() {
		val christmasMidday = Instant.parse("2026-12-24T12:00:00Z").epochSecond
		val ordinaryDay = Instant.parse("2026-06-15T12:00:00Z").epochSecond
		val settings = AppSettings(
			treesEnabled = true,
			treeStyle = TreeStyle.EVERGREEN,
			seasonalCelebrationsEnabled = true,
			sceneSimulatorEnabled = true,
			sceneSimulatorDayPhase = DayPhase.DAY
		)

		val everyDay = settings.copy(birthdayCelebrationEnabled = true, birthdayEveryDay = true)
		for (selection in listOf(settings, everyDay)) {
			val fallback = WeatherSceneState(selection)
			val fallbackParams = provider.paramsFor(christmasMidday, fallback)
			assertTrue(fallbackParams.christmasTreeEnabled)
			assertEquals(backdropSignature(fallbackParams), backdropSignature(fallbackParams.copy(christmasTreeEnabled = false)))
			assertFalse(provider.paramsFor(ordinaryDay, fallback).christmasTreeEnabled)
			assertFalse(provider.paramsFor(christmasMidday, WeatherSceneState(selection.copy(seasonalCelebrationsEnabled = false))).christmasTreeEnabled)

			for (mode in SceneMode.entries) {
				val state = fallback.copy(settings = selection.copy(sceneMode = mode), snapshot = snapshotWith(0))
				val params = provider.paramsFor(christmasMidday, state, debugToolsAvailable = true)
				assertTrue(mode.name, params.christmasTreeEnabled)
				assertEquals(mode.name, backdropSignature(params), backdropSignature(params.copy(christmasTreeEnabled = false)))
			}
		}

		val forced = WeatherSceneState(
			everyDay.copy(
				seasonalCelebrationsEnabled = false,
				forceHolidayCelebration = true,
				forcedHolidayCelebration = HolidayCelebration.CHRISTMAS
			)
		)

		assertEquals(BuildConfig.DEBUG, provider.paramsFor(ordinaryDay, forced).christmasTreeEnabled)
	}

	@Test
	fun `a Christmas birthday replaces only the night visitor and respects seasonal and debug choices`() {
		val now = LocalDate.of(2026, 12, 25).atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
		val settings = AppSettings(
			treesEnabled = true,
			treeStyle = TreeStyle.EVERGREEN,
			birthdayCelebrationEnabled = true,
			birthdayDate = MonthDay.of(12, 25),
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorDayPhase = DayPhase.NIGHT
		)

		val day = provider.paramsFor(now, WeatherSceneState(settings.copy(sceneSimulatorDayPhase = DayPhase.DAY)))
		val night = provider.paramsFor(now, WeatherSceneState(settings))
		val disabled = provider.paramsFor(now, WeatherSceneState(settings.copy(seasonalCelebrationsEnabled = false)))
		val forced = provider.paramsFor(now, WeatherSceneState(settings.copy(forceHolidayCelebration = true, forcedHolidayCelebration = HolidayCelebration.HALLOWEEN)))

		assertTrue(day.christmasTreeEnabled)
		assertEquals(HolidayCelebration.NONE, day.holidayCelebration)
		assertTrue(night.christmasTreeEnabled)
		assertEquals(HolidayCelebration.BIRTHDAY, night.holidayCelebration)
		assertFalse(disabled.christmasTreeEnabled)
		assertEquals(HolidayCelebration.BIRTHDAY, disabled.holidayCelebration)
		assertEquals(!BuildConfig.DEBUG, forced.christmasTreeEnabled)
		assertEquals(if (BuildConfig.DEBUG) { HolidayCelebration.HALLOWEEN } else { HolidayCelebration.BIRTHDAY }, forced.holidayCelebration)
	}

	@Test
	fun `smoke cadence is shared across scene modes and does not depend on location`() {
		val now = Instant.parse("2026-06-01T06:00:00Z").epochSecond
		val settings = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 45.0,
			manualLongitude = 90.0,
			backdropScene = BackdropScene.ROLLING_HILLS,
			countrysideSmokeEnabled = true,
			treeSeason = TreeSeason.SUMMER,
			sceneSimulatorEnabled = true,
			sceneSimulatorDayPhase = DayPhase.DAY
		)

		val fallback = WeatherSceneState(settings)
		val retained = fallback.copy(
			snapshot = snapshotWith(0),
			snapshotTarget = WeatherSceneTarget.from(settings.copy(manualLatitude = -45.0, manualLongitude = 0.0))
		)

		assertEquals(now, provider.paramsFor(now, fallback).countrysideSmokeSlotStartEpochSeconds)

		for (mode in SceneMode.entries) {
			val withMode = retained.copy(settings = settings.copy(sceneMode = mode, celestialPath = CelestialPath.ARC))
			val on = provider.paramsFor(now, withMode, debugToolsAvailable = true)
			val off = provider.paramsFor(now + 10, withMode, debugToolsAvailable = true)
			assertEquals(mode.name, now, on.countrysideSmokeSlotStartEpochSeconds)
			assertNull(mode.name, off.countrysideSmokeSlotStartEpochSeconds)
			assertEquals(backdropSignature(on), backdropSignature(on.copy(countrysideSmokeSlotStartEpochSeconds = null)))
		}

		val device = fallback.copy(settings = settings.copy(useDeviceLocation = true))

		assertEquals(now, provider.paramsFor(now, device).countrysideSmokeSlotStartEpochSeconds)
		assertEquals(now, provider.paramsFor(now, device.copy(deviceLocation = GeoLocation(0.0, -179.0))).countrysideSmokeSlotStartEpochSeconds)
	}

	@Test
	fun `butterfly opt-in follows scene state across modes without refreshing`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, butterfliesEnabled = true)
		assertTrue(provider.paramsFor(1_000_000L).butterfliesEnabled)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))

		provider.refresh(1_000_000L)

		for (mode in SceneMode.entries) {
			persistedSettings.value = persistedSettings.value.copy(sceneMode = mode, sceneSimulatorEnabled = true, butterfliesEnabled = true)
			val enabled = provider.paramsFor(1_000_030L)
			persistedSettings.value = persistedSettings.value.copy(butterfliesEnabled = false)
			val disabled = provider.paramsFor(1_000_030L)
			assertTrue(mode.name, enabled.butterfliesEnabled)
			assertFalse(mode.name, disabled.butterfliesEnabled)
			assertEquals(backdropSignature(enabled), backdropSignature(disabled))
		}
	}

	@Test
	fun `firefly opt-in follows scene state across modes without refreshing`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, firefliesEnabled = true)
		assertTrue(provider.paramsFor(1_000_000L).firefliesEnabled)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))

		provider.refresh(1_000_000L)

		for (mode in SceneMode.entries) {
			persistedSettings.value = persistedSettings.value.copy(sceneMode = mode, sceneSimulatorEnabled = true, firefliesEnabled = true)
			val enabled = provider.paramsFor(1_000_030L)
			persistedSettings.value = persistedSettings.value.copy(firefliesEnabled = false)
			val disabled = provider.paramsFor(1_000_030L)
			assertTrue(mode.name, enabled.firefliesEnabled)
			assertFalse(mode.name, disabled.firefliesEnabled)
			assertEquals(backdropSignature(enabled), backdropSignature(disabled))
		}
	}

	@Test
	fun `ground haze opt-in follows scene state across modes without invalidating the backdrop`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, groundHazeEnabled = true, groundHazeIntensityScale = 1.7f, sceneryVerticalOffset = 0.08f)
		val fallback = provider.paramsFor(1_000_000L)
		assertTrue(fallback.groundHazeEnabled)
		assertEquals(1.7f, fallback.groundHazeIntensityScale, 0f)
		assertEquals(0.08f, fallback.sceneryVerticalOffset, 0f)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))

		provider.refresh(1_000_000L)

		for (mode in SceneMode.entries) {
			persistedSettings.value = persistedSettings.value.copy(sceneMode = mode, sceneSimulatorEnabled = true, groundHazeEnabled = true)
			val enabled = provider.paramsFor(1_000_030L)
			persistedSettings.value = persistedSettings.value.copy(groundHazeEnabled = false)
			val disabled = provider.paramsFor(1_000_030L)
			assertTrue(mode.name, enabled.groundHazeEnabled)
			assertFalse(mode.name, disabled.groundHazeEnabled)
			assertEquals(1.7f, enabled.groundHazeIntensityScale, 0f)
			assertEquals(0.08f, enabled.sceneryVerticalOffset, 0f)
			assertEquals(1.7f, disabled.groundHazeIntensityScale, 0f)
			assertEquals(backdropSignature(enabled), backdropSignature(enabled.copy(groundHazeIntensityScale = 0f)))
			assertEquals(backdropSignature(enabled), backdropSignature(disabled))
		}
	}

	@Test
	fun `sun opacity follows captured settings across scene modes without invalidating the backdrop`() = runTest {
		val now = 1_000_000L
		persistedSettings.value = AppSettings(useDeviceLocation = true, sunOpacity = 0.45f)
		assertEquals(0.45f, provider.paramsFor(now).sunOpacity, 0.0001f)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))
		provider.refresh(now)
		val rainPreset = SCENE_PRESETS.indexOfFirst { it.name == "RAIN" }
		val captured = provider.sceneState.value
		for (mode in SceneMode.entries) {
			persistedSettings.value = captured.settings.copy(
				sceneMode = mode,
				sceneSimulatorEnabled = true,
				sceneSimulatorPresetIndex = rainPreset,
				sceneSimulatorDayPhase = DayPhase.NIGHT,
				sunOpacity = 0.45f
			)

			val dimmed = provider.paramsFor(now, debugToolsAvailable = false)
			persistedSettings.value = persistedSettings.value.copy(sunOpacity = 1f)
			val full = provider.paramsFor(now, debugToolsAvailable = false)

			assertEquals(mode.name, mode != SceneMode.LIVE, dimmed.precipitation != null)

			if (mode == SceneMode.FULL_SIMULATION) {
				assertEquals(DayPhase.NIGHT, dimmed.dayPhase)
			}

			assertEquals(mode.name, 0.45f, dimmed.sunOpacity, 0.0001f)
			assertEquals(mode.name, 1f, full.sunOpacity, 0.0001f)
			assertEquals(mode.name, backdropSignature(full), backdropSignature(dimmed))
		}

		assertEquals(0.45f, provider.paramsFor(now, captured).sunOpacity, 0.0001f)
		coVerify(exactly = 1) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `bird changes reach live simulation and fallback without replacing captured scenes`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			birdFlockSize = BirdFlockSize.LARGE,
			birdAppearanceInterval = BirdAppearanceInterval.SECONDS_30
		)

		val fallback = provider.paramsFor(1_000_000L)
		assertEquals(BirdFlockSize.LARGE, fallback.birdFlockSize)
		assertEquals(BirdAppearanceInterval.SECONDS_30, fallback.birdAppearanceInterval)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))
		provider.refresh(1_000_000L)

		val captured = provider.sceneState.value
		val live = provider.paramsFor(1_000_030L, captured)
		assertEquals(BirdFlockSize.LARGE, live.birdFlockSize)
		assertEquals(BirdAppearanceInterval.SECONDS_30, live.birdAppearanceInterval)
		assertTrue(showsBirds(live))
		persistedSettings.value = persistedSettings.value.copy(birdFlockSize = BirdFlockSize.OFF)
		assertFalse(showsBirds(provider.paramsFor(1_000_030L)))
		assertTrue(showsBirds(provider.paramsFor(1_000_030L, captured)))
		assertEquals(backdropSignature(live), backdropSignature(provider.paramsFor(1_000_030L)))

		persistedSettings.value = persistedSettings.value.copy(
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = 0,
			sceneSimulatorDayPhase = DayPhase.DAY,
			birdFlockSize = BirdFlockSize.MEDIUM,
			birdAppearanceInterval = BirdAppearanceInterval.MINUTE_1
		)

		val simulated = provider.paramsFor(1_000_030L)
		assertEquals(BirdFlockSize.MEDIUM, simulated.birdFlockSize)
		assertEquals(BirdAppearanceInterval.MINUTE_1, simulated.birdAppearanceInterval)
		assertTrue(showsBirds(simulated))
		coVerify(exactly = 1) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `tree shape changes preserve captured scenes and cached weather across live simulation and fallback`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, treesEnabled = true, treeStyle = TreeStyle.BROADLEAF)
		assertEquals(TreeStyle.BROADLEAF, provider.paramsFor(1_000_000L).treeStyle)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)

		val captured = provider.sceneState.value
		val broadleaf = provider.paramsFor(1_000_030L, captured)
		assertEquals(TreeStyle.BROADLEAF, broadleaf.treeStyle)
		persistedSettings.value = persistedSettings.value.copy(treeStyle = TreeStyle.EVERGREEN)
		val evergreen = provider.paramsFor(1_000_030L)
		assertEquals(broadleaf.copy(treeStyle = TreeStyle.EVERGREEN), evergreen)
		assertEquals(broadleaf, provider.paramsFor(1_000_030L, captured))
		assertEquals(backdropSignature(broadleaf), backdropSignature(evergreen))

		persistedSettings.value = persistedSettings.value.copy(
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorDayPhase = DayPhase.DAY,
			treeStyle = TreeStyle.BROADLEAF
		)

		val simulated = provider.paramsFor(1_000_030L)
		assertEquals(TreeStyle.BROADLEAF, simulated.treeStyle)
		assertTrue(simulated.treesEnabled)
		persistedSettings.value = persistedSettings.value.copy(treesEnabled = false)
		val disabled = provider.paramsFor(1_000_030L)
		assertEquals(simulated.copy(treesEnabled = false), disabled)
		coVerify(exactly = 1) { weatherRepository.current(any(), any()) }
	}

	private val context = mockk<Context>(relaxed = true) {
		every { getString(R.string.weather_clear_sky) } returns "Clear sky"
		every { getString(R.string.weather_rain) } returns "Rain"
		every { getString(R.string.weather_override_manual_condition, "Rain") } returns "Manual: Rain"
	}

	private val locationRepository = mockk<LocationRepository>()
	private val weatherRepository = mockk<WeatherRepository>()
	private val reverseGeocodingRepository = mockk<ReverseGeocodingRepository>()
	private val persistedSettings = MutableStateFlow(AppSettings())
	private val photoState = MutableStateFlow(PhotoBackgroundState(emptySet()))
	private val settingsRepository = mockk<SettingsRepository> {
		every { defaults } returns AppSettings()
		every { settings } returns persistedSettings
	}

	private val photoBackgroundRepository = mockk<PhotoBackgroundRepository> {
		every { state } returns photoState
	}

	private val logger = mockk<AppLogger>(relaxed = true)

	private val applicationScope = CoroutineScope(UnconfinedTestDispatcher())
	private val weatherCache = weatherCacheFixture()
	private val provider by lazy {
		WeatherSceneProvider(context, locationRepository, weatherRepository, reverseGeocodingRepository, settingsRepository, photoBackgroundRepository, logger, applicationScope, weatherCache)
	}

	@After
	fun cancelSettingsCollection() {
		applicationScope.cancel()
	}

	@Test
	fun `changed device fix retains last weather through failure and replaces it on recovery`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L, force = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.520001, 13.40)
		coEvery { weatherRepository.current(any(), any()) } coAnswers {
			assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_060L).precipitation?.kind)
			Result.failure(IllegalStateException("offline"))
		}

		provider.refresh(1_000_060L, force = true)
		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_060L).precipitation?.kind)
		assertEquals(1_000_000L, provider.status.value.lastRefreshEpochSeconds)
		coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 71))
		provider.refresh(1_000_120L, force = true)
		assertEquals(PrecipitationKind.SNOW, provider.paramsFor(1_000_120L).precipitation?.kind)
		assertEquals(1_000_120L, provider.status.value.lastRefreshEpochSeconds)
	}

	@Test
	fun `a failure for another city does not mark current weather stale after returning`() = runTest {
		assertReturningTargetIgnoresOtherFailure(AppSettings(useDeviceLocation = false, manualLatitude = 48.14, manualLongitude = 11.58))
	}

	@Test
	fun `a missing device fix does not mark current weather stale after returning`() = runTest {
		coEvery { locationRepository.currentLocation() } returns null
		assertReturningTargetIgnoresOtherFailure(AppSettings(useDeviceLocation = true))
	}

	private suspend fun assertReturningTargetIgnoresOtherFailure(failingSettings: AppSettings) {
		val berlin = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40, updateIntervalMinutes = 30)
		persistedSettings.value = berlin
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { weatherRepository.current(48.14, 11.58) } returns Result.failure(IllegalStateException("offline"))
		provider.refresh(1_000_000L)

		persistedSettings.value = failingSettings.copy(updateIntervalMinutes = 30)
		provider.refresh(1_000_060L)
		assertEquals(1_000_000L, provider.paramsFor(1_000_060L).weatherNotice?.refreshedAtEpochSeconds)

		persistedSettings.value = berlin
		provider.refresh(1_000_120L)
		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }

		assertNull(provider.paramsFor(1_000_120L).weatherNotice)
		assertNull(provider.status.value.weatherNotice)
	}

	@Test
	fun `obsolete missing device fix cannot mark a newer manual success stale`() = runTest {
		assertObsoleteMissingFixPreservesSuccess(changeToManual = true)
	}

	@Test
	fun `older missing device fix cannot mark a newer same-target success stale`() = runTest {
		assertObsoleteMissingFixPreservesSuccess(changeToManual = false)
	}

	private suspend fun kotlinx.coroutines.test.TestScope.assertObsoleteMissingFixPreservesSuccess(changeToManual: Boolean) {
		val started = CompletableDeferred<Unit>()
		val release = CompletableDeferred<Unit>()
		coEvery { locationRepository.currentLocation() } coAnswers {
			started.complete(Unit)
			release.await()
			null
		}

		val obsolete = async { provider.refresh(1_000_000L, force = true) }

		started.await()
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		if (changeToManual) {
			persistedSettings.value = AppSettings(useDeviceLocation = false, manualLatitude = 48.14, manualLongitude = 11.58)
		}

		coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 63))
		try {
			provider.refresh(1_000_060L, force = true)
		} finally {
			release.complete(Unit)
		}

		obsolete.await()
		assertNull(provider.paramsFor(1_000_060L).weatherNotice)
		assertNull(provider.status.value.weatherNotice)
		assertEquals(1_000_060L, provider.status.value.lastRefreshEpochSeconds)
	}

	@Test
	fun `pending response retains its own place name after simulator location changes`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showLocationLabel = true, sceneSimulatorEnabled = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40) andThen GeoLocation(48.14, 11.58)
		coEvery { reverseGeocodingRepository.placeName(52.52, 13.40) } returns "Berlin"
		coEvery { reverseGeocodingRepository.placeName(48.14, 11.58) } returns "Munich"
		val started = CompletableDeferred<Unit>()
		val response = CompletableDeferred<Result<WeatherSnapshot>>()
		coEvery { weatherRepository.current(52.52, 13.40) } coAnswers {
			started.complete(Unit)
			response.await()
		}

		val refresh = async { provider.refresh(1_000_000L, force = true) }

		started.await()
		try {
			persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.FULL_SIMULATION)
			provider.refresh(1_000_060L, resolveLocationName = true)
		} finally {
			response.complete(Result.success(snapshotWith(weatherCode = 63)))
		}

		refresh.await()
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)
		assertEquals("Berlin", provider.paramsFor(1_000_090L).weatherNotice?.locationLabel)
		assertEquals("Berlin", provider.paramsFor(1_000_090L).overlayLabels?.location)
	}

	@Test
	fun `scene simulator override replaces weather without fetching`() = runTest {
		val presetIndex = SCENE_PRESETS.indexOfFirst { it.name == "SNOW" }

		val preset = SCENE_PRESETS[presetIndex]
		persistedSettings.value = AppSettings(
			backdropScene = BackdropScene.BEACH,
			treesEnabled = true,
			labelVerticalPosition = 0.7f,
			precipitationIntensityScale = 1.5f,
			windIntensityScale = 0.5f,
			cloudIntensityScale = 0.8f,
			cloudSizeScale = 1.6f,
			cloudCountScale = 0.7f,
			cloudContrastScale = 1.4f,
			skyBrightnessScale = 0.8f,
			nightBrightnessScale = 0.35f,
			skySaturationScale = 1.2f,
			skyColorPreset = SkyColorPreset.PASTEL,
			sunVisible = false,
			moonVisible = false,
			sunSizeScale = 1.6f,
			moonSizeScale = 1.35f,
			rainbowSizeScale = 1.25f,
			sunColorPreset = SunColorPreset.GOLDEN,
			sunStyle = SunStyle.RADIANT,
			sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO,
			lensFlareEnabled = false,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = presetIndex,
			sceneSimulatorDayPhase = DayPhase.DUSK,
			sceneSimulatorCelestialProgress = 0.73f
		)

		provider.refresh(1_000_000L)

		val params = provider.paramsFor(1_000_030L)
		assertEquals(DayPhase.DUSK, params.dayPhase)
		assertEquals(preset.cloudiness, params.cloudiness, 0.0001f)
		assertEquals(preset.precipitation, params.precipitation)
		assertEquals(0.73f, params.celestialProgress, 0.0001f)
		assertEquals(BackdropScene.BEACH, params.backdropScene)
		assertTrue(params.treesEnabled)
		assertEquals(0.7f, params.labelVerticalPosition, 0.0001f)
		assertEquals(1.5f, params.precipitationScale, 0.0001f)
		assertEquals(0.5f, params.windScale, 0.0001f)
		assertEquals(0.8f, params.cloudScale, 0.0001f)
		assertEquals(1.5f, params.cloudSizeScale, 0.0001f)
		assertEquals(0.7f, params.cloudCountScale, 0.0001f)
		assertEquals(1.4f, params.cloudContrastScale, 0.0001f)
		assertEquals(0.8f, params.skyBrightnessScale, 0.0001f)
		assertEquals(0.35f, params.nightBrightnessScale, 0.0001f)
		assertEquals(1.2f, params.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.PASTEL, params.skyColorPreset)
		assertFalse(params.sunVisible)
		assertFalse(params.moonVisible)
		assertEquals(1.6f, params.sunSizeScale, 0.0001f)
		assertEquals(1.35f, params.moonSizeScale, 0.0001f)
		assertEquals(SunColorPreset.GOLDEN, params.sunColorPreset)
		assertEquals(SunStyle.RADIANT, params.sunStyle)
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, params.sunbeamMode)
		assertFalse(params.lensFlareEnabled)
		assertEquals(1.25f, params.rainbowSizeScale, 0.0001f)
		assertEquals(moonPhaseFor(1_000_030L), params.moonPhase, 0.0001f)
		coVerify(exactly = 0) { locationRepository.currentLocation() }

		coVerify(exactly = 0) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `simulation resolves an enabled device location label without live weather`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			showWeatherLabel = true,
			showLocationLabel = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION
		)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns "Seoul"
		provider.refresh(1_000_000L)

		assertEquals(OverlayLabels(weather = "Clear sky", location = "Seoul"), provider.paramsFor(1_000_030L).overlayLabels)
	}

	@Test
	fun `simulated weather label uses the localized condition`() {
		every { context.getString(R.string.weather_drizzle) } returns "Pioviggine"
		val settings = AppSettings(
			showWeatherLabel = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "DRIZZLE" }
		)

		assertEquals("Pioviggine", provider.paramsFor(1_000_000L, WeatherSceneState(settings)).overlayLabels?.weather)
	}

	@Test
	fun `simulation preserves enabled labels without waiting for live weather`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 41.9,
			manualLongitude = 12.5,
			manualLocationLabel = "Rome",
			showWeatherLabel = true,
			showLocationLabel = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = 0,
			labelVerticalPosition = 0.65f
		)

		val captured = provider.sceneState.value
		val clear = provider.paramsFor(1_000_000L, captured)
		assertEquals(OverlayLabels(weather = "Clear sky", location = "Rome"), clear.overlayLabels)
		assertEquals(0.65f, clear.labelVerticalPosition, 0.0001f)

		persistedSettings.value = persistedSettings.value.copy(sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "RAIN" })
		assertEquals(OverlayLabels(weather = "Rain", location = "Rome"), provider.paramsFor(1_000_030L).overlayLabels)
		assertEquals(OverlayLabels(weather = "Clear sky", location = "Rome"), provider.paramsFor(1_000_030L, captured).overlayLabels)

		persistedSettings.value = persistedSettings.value.copy(showWeatherLabel = false)
		assertEquals(OverlayLabels(weather = null, location = "Rome"), provider.paramsFor(1_000_030L).overlayLabels)

		persistedSettings.value = persistedSettings.value.copy(showLocationLabel = false)
		assertNull(provider.paramsFor(1_000_030L).overlayLabels)

		persistedSettings.value = persistedSettings.value.copy(showWeatherLabel = true)
		assertEquals(OverlayLabels(weather = "Rain", location = null), provider.paramsFor(1_000_030L).overlayLabels)
	}

	@Test
	fun `scene simulator adopts the real calendar lunar phase at the evaluated moment`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			sceneSimulatorPresetIndex = 0,
			sceneSimulatorDayPhase = DayPhase.NIGHT
		)

		provider.refresh(1_000_000L)

		val epoch = 1_791_225_840L
		val params = provider.paramsFor(epoch)

		assertEquals(moonPhaseFor(epoch), params.moonPhase, 0.0001f)
		assertNotEquals(0.5f, params.moonPhase)
	}

	@Test
	fun `disabling scene simulator returns to cached live weather`() = runTest {
		val live = AppSettings(useDeviceLocation = true, sceneSimulatorEnabled = true)
		persistedSettings.value = live
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)
		val liveParams = provider.paramsFor(1_000_030L)

		persistedSettings.value = live.copy(sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorPresetIndex = 0, sceneSimulatorDayPhase = DayPhase.NIGHT)
		provider.refresh(1_000_060L)
		assertEquals(DayPhase.NIGHT, provider.paramsFor(1_000_060L).dayPhase)

		persistedSettings.value = live
		provider.refresh(1_000_090L)

		assertEquals(liveParams.cloudiness, provider.paramsFor(1_000_090L).cloudiness, 0.0001f)
		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `simulator selection changes while a live weather request remains pending`() = runTest {
		val settings = MutableStateFlow(AppSettings(useDeviceLocation = true, backdropScene = BackdropScene.BEACH, sceneSimulatorEnabled = true))
		every { settingsRepository.settings } returns settings
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)

		val response = CompletableDeferred<Result<WeatherSnapshot>>()
		coEvery { weatherRepository.current(any(), any()) } coAnswers { response.await() }

		val refresh = async { provider.refresh(1_000_060L, force = true) }

		runCurrent()

		try {
			settings.value = settings.value.copy(sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorDayPhase = DayPhase.DUSK)
			runCurrent()
			assertEquals(DayPhase.DUSK, provider.paramsFor(1_000_060L).dayPhase)

			settings.value = settings.value.copy(sceneMode = SceneMode.LIVE)
			runCurrent()
			val live = provider.paramsFor(1_000_060L)
			assertEquals(DayPhase.DAY, live.dayPhase)
			assertEquals(BackdropScene.BEACH, live.backdropScene)
			assertEquals(PrecipitationKind.RAIN, live.precipitation?.kind)
			assertFalse(refresh.isCompleted)

			settings.value = settings.value.copy(sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorDayPhase = DayPhase.NIGHT)
			runCurrent()
			response.complete(Result.success(snapshotWith(weatherCode = 3)))
			refresh.await()
			assertEquals(DayPhase.NIGHT, provider.paramsFor(1_000_090L).dayPhase)

			settings.value = settings.value.copy(sceneMode = SceneMode.LIVE)
			runCurrent()
			assertNull(provider.paramsFor(1_000_090L).precipitation)
		} finally {
			refresh.cancel()
		}
	}

	@Test
	fun `first launch can leave simulation while location remains pending`() = runTest {
		val settings = MutableStateFlow(AppSettings(useDeviceLocation = true, sceneSimulatorEnabled = true))
		every { settingsRepository.settings } returns settings
		val location = CompletableDeferred<GeoLocation?>()
		coEvery { locationRepository.currentLocation() } coAnswers { location.await() }

		val refresh = async { provider.refresh(1_000_000L) }

		runCurrent()

		try {
			settings.value = settings.value.copy(sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorPresetIndex = SCENE_PRESETS.indexOfFirst { it.name == "SNOW" })
			runCurrent()
			assertEquals(PrecipitationKind.SNOW, provider.paramsFor(1_000_030L).precipitation?.kind)

			settings.value = settings.value.copy(sceneMode = SceneMode.LIVE, windIntensityScale = 1.5f, sunStyle = SunStyle.RADIANT, sunbeamMode = SunbeamMode.OFF, moonSizeScale = 1.75f, rainbowSizeScale = 0.75f)
			runCurrent()
			val fallback = provider.paramsFor(1_000_030L)
			assertNull(fallback.precipitation)
			assertEquals(1.5f, fallback.windScale, 0.0001f)
			assertEquals(SunStyle.RADIANT, fallback.sunStyle)
			assertEquals(SunbeamMode.OFF, fallback.sunbeamMode)
			assertEquals(1.75f, fallback.moonSizeScale, 0.0001f)
			assertEquals(0.75f, fallback.rainbowSizeScale, 0.0001f)
			assertFalse(refresh.isCompleted)

			coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 63))
			location.complete(GeoLocation(52.52, 13.40))
			refresh.await()
			assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_030L).precipitation?.kind)
		} finally {
			refresh.cancel()
		}
	}

	@Test
	fun `changing location settings refetches within the throttle window`() = runTest {
		val munich = AppSettings(useDeviceLocation = false, manualLatitude = 48.14, manualLongitude = 11.58)
		persistedSettings.value = munich
		coEvery { weatherRepository.current(48.14, 11.58) } returns Result.success(snapshotWith(weatherCode = 61))

		provider.refresh(1_000_000L)

		val device = AppSettings(useDeviceLocation = true)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_060L)

		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `changing weather provider refetches within the throttle window`() = runTest {
		val openMeteo = AppSettings(useDeviceLocation = true, weatherProvider = WeatherProviderType.OPEN_METEO)
		persistedSettings.value = openMeteo
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)

		persistedSettings.value = openMeteo.copy(weatherProvider = WeatherProviderType.MET_NORWAY)
		provider.refresh(1_000_060L)

		coVerify(exactly = 2) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `an obsolete location response cannot replace a newer request`() = runTest {
		val settings = MutableStateFlow(
			AppSettings(
				useDeviceLocation = false,
				manualLatitude = 44.5,
				manualLongitude = 11.34,
				weatherProvider = WeatherProviderType.ITALIA_METEO
			)
		)

		every { settingsRepository.settings } returns settings
		val firstStarted = CompletableDeferred<Unit>()
		val releaseFirst = CompletableDeferred<Unit>()
		coEvery { weatherRepository.current(44.5, 11.34) } coAnswers {
			firstStarted.complete(Unit)
			releaseFirst.await()
			Result.success(snapshotWith(weatherCode = 3, source = WeatherSource(WeatherProviderType.ITALIA_METEO)))
		}

		coEvery { weatherRepository.current(55.75, 37.61) } returns Result.success(snapshotWith(weatherCode = 61, source = WeatherSource(WeatherProviderType.OPEN_METEO)))

		val obsoleteRefresh = async { provider.refresh(1_000_000L, force = true) }

		firstStarted.await()

		settings.value = settings.value.copy(manualLatitude = 55.75, manualLongitude = 37.61)
		provider.refresh(1_000_060L, force = true)
		releaseFirst.complete(Unit)
		obsoleteRefresh.await()

		assertEquals(1_000_060L, provider.status.value.lastRefreshEpochSeconds)
		assertEquals(WeatherProviderType.OPEN_METEO, provider.status.value.weatherSource?.provider)
	}

	@Test
	fun `obsolete device settings cannot invalidate a newer manual-location request`() = runTest {
		val settings = MutableStateFlow(AppSettings(useDeviceLocation = true))
		every { settingsRepository.settings } returns settings
		val deviceLocationStarted = CompletableDeferred<Unit>()
		val releaseDeviceLocation = CompletableDeferred<Unit>()
		coEvery { locationRepository.currentLocation() } coAnswers {
			deviceLocationStarted.complete(Unit)
			releaseDeviceLocation.await()
			GeoLocation(37.57, 126.98)
		}

		val manualRequestStarted = CompletableDeferred<Unit>()
		val releaseManualRequest = CompletableDeferred<Unit>()
		coEvery { weatherRepository.current(44.5, 11.34) } coAnswers {
			manualRequestStarted.complete(Unit)
			releaseManualRequest.await()
			Result.success(snapshotWith(weatherCode = 3, source = WeatherSource(WeatherProviderType.ITALIA_METEO)))
		}

		val obsoleteRefresh = async { provider.refreshWithResult(1_000_000L, force = true) }

		deviceLocationStarted.await()
		settings.value = settings.value.copy(
			useDeviceLocation = false,
			manualLatitude = 44.5,
			manualLongitude = 11.34,
			weatherProvider = WeatherProviderType.ITALIA_METEO
		)

		val currentRefresh = async { provider.refreshWithResult(1_000_060L, force = true) }

		manualRequestStarted.await()
		releaseDeviceLocation.complete(Unit)
		val obsoleteResult = obsoleteRefresh.await()
		releaseManualRequest.complete(Unit)
		val currentResult = currentRefresh.await()

		assertTrue(obsoleteResult.isSuccess)
		assertTrue(currentResult.isSuccess)
		assertEquals(1_000_060L, provider.status.value.lastRefreshEpochSeconds)
		assertEquals(WeatherProviderType.ITALIA_METEO, provider.status.value.weatherSource?.provider)
		coVerify(exactly = 0) { weatherRepository.current(37.57, 126.98) }

		coVerify(exactly = 1) { weatherRepository.current(44.5, 11.34) }
	}

	@Test
	fun `cache restored after device name resolution retains and persists the matching label`() = runTest {
		val fix = GeoLocation(37.57, 126.98)
		val cached = xyz.attacktive.weatherd.domain.repository.CachedWeather(
			snapshotWith(weatherCode = 63),
			WeatherSceneTarget.from(persistedSettings.value, fix),
			1_000_000L,
			null
		)

		val restore = CompletableDeferred<Unit>()
		coEvery { weatherCache.load() } coAnswers {
			restore.await()
			cached
		}

		coEvery { locationRepository.currentLocation() } returns fix
		coEvery { reverseGeocodingRepository.placeName(fix.latitude, fix.longitude) } returns "Seoul"
		coEvery { weatherRepository.current(any(), any()) } returns Result.failure(IllegalStateException("offline"))
		provider.refresh(1_000_060L, force = true, resolveLocationName = true)
		assertEquals("Seoul", provider.status.value.locationLabel)
		assertNull(provider.sceneState.value.snapshot)

		restore.complete(Unit)
		runCurrent()

		val enriched = cached.copy(locationLabel = "Seoul")
		assertEquals(enriched.notice, provider.status.value.weatherNotice)
		assertTrue(provider.sceneState.value.restoredSnapshot)
		coVerify { weatherCache.save(enriched) }
	}

	@Test
	fun `late device place name backfills retained weather and its persisted record`() = runTest {
		val label = CompletableDeferred<String>()
		val weather = snapshotWith(weatherCode = 3)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } coAnswers { label.await() }

		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(weather)
		provider.refresh(1_000_000L, force = true, resolveLocationName = true)
		assertEquals(WeatherNotice(1_000_000L, null), provider.sceneState.value.snapshotNotice)

		label.complete("Seoul")
		runCurrent()

		val expected = WeatherNotice(1_000_000L, "Seoul")
		assertEquals(expected, provider.sceneState.value.snapshotNotice)
		coVerify { weatherCache.save(match { it.snapshot == weather && it.notice == expected }) }

		coVerify(exactly = 1) { weatherRepository.current(any(), any()) }
	}

	@Test
	fun `a device label completing during a settings switch keeps the manual status`() = runTest {
		val dispatcher = object : CoroutineDispatcher() {
			override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
		}

		val scope = CoroutineScope(dispatcher)
		try {
			val label = CompletableDeferred<String>()
			val manual = AppSettings(useDeviceLocation = false, manualLatitude = 44.5, manualLongitude = 11.34, manualLocationLabel = "Bologna")
			var switchedDuringSave = false
			coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
			coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } coAnswers { label.await() }

			coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 3))
			val raceProvider = WeatherSceneProvider(context, locationRepository, weatherRepository, reverseGeocodingRepository, settingsRepository, photoBackgroundRepository, logger, scope, weatherCache)
			coEvery { weatherCache.save(any()) } coAnswers {
				if (firstArg<xyz.attacktive.weatherd.domain.repository.CachedWeather>().locationLabel == "Seoul") {
					persistedSettings.value = manual
					assertEquals(manual, raceProvider.sceneState.value.settings)
					assertEquals("Bologna", raceProvider.status.value.locationLabel)
					switchedDuringSave = true
				}
			}

			raceProvider.refresh(1_000_000L, force = true, resolveLocationName = true)
			label.complete("Seoul")

			assertTrue(switchedDuringSave)
			assertEquals("Bologna", raceProvider.status.value.locationLabel)
		} finally {
			scope.cancel()
		}
	}

	@Test
	fun `refresh completes with a pending place name and a late label cannot replace a manual city`() = runTest {
		val label = CompletableDeferred<String>()
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } coAnswers { label.await() }

		coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 3))
		val refresh = async { provider.refresh(1_000_000L, force = true, resolveLocationName = true) }

		runCurrent()

		coVerify(exactly = 1) { reverseGeocodingRepository.placeName(37.57, 126.98) }

		assertTrue(refresh.isCompleted)
		assertEquals(1_000_000L, provider.status.value.lastRefreshEpochSeconds)
		persistedSettings.value = AppSettings(useDeviceLocation = false, manualLatitude = 44.5, manualLongitude = 11.34, manualLocationLabel = "Bologna")
		provider.refresh(1_000_060L, force = true)
		label.complete("Seoul")
		runCurrent()

		assertEquals("Bologna", provider.sceneState.value.locationLabel)
		assertEquals("Bologna", provider.status.value.locationLabel)
		assertEquals(1_000_060L, provider.status.value.lastRefreshEpochSeconds)
	}

	@Test
	fun `a newer failed same-target request does not discard an older success`() = runTest {
		val settings = AppSettings(useDeviceLocation = true)
		persistedSettings.value = settings
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		val firstStarted = CompletableDeferred<Unit>()
		val releaseFirst = CompletableDeferred<Unit>()
		var requestCount = 0
		coEvery { weatherRepository.current(52.52, 13.40) } coAnswers {
			requestCount += 1
			if (requestCount == 1) {
				firstStarted.complete(Unit)
				releaseFirst.await()
				Result.success(snapshotWith(weatherCode = 3, source = WeatherSource(WeatherProviderType.OPEN_METEO)))
			} else {
				Result.failure(IllegalStateException("provider unavailable"))
			}
		}

		val firstRefresh = async { provider.refreshWithResult(1_000_000L, force = true) }

		firstStarted.await()
		val newerFailure = provider.refreshWithResult(1_000_060L, force = true)
		releaseFirst.complete(Unit)
		val olderSuccess = firstRefresh.await()

		assertTrue(newerFailure.isFailure)
		assertTrue(olderSuccess.isSuccess)
		assertEquals(1_000_000L, provider.status.value.lastRefreshEpochSeconds)
		assertEquals(WeatherProviderType.OPEN_METEO, provider.status.value.weatherSource?.provider)
		coVerify(exactly = 2) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `a failed provider switch keeps the cached snapshot attribution`() = runTest {
		val settings = MutableStateFlow(AppSettings(useDeviceLocation = true, weatherProvider = WeatherProviderType.OPEN_METEO))
		every { settingsRepository.settings } returns settings
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(
			snapshotWith(
				weatherCode = 3,
				source = WeatherSource(WeatherProviderType.OPEN_METEO)
			)
		) andThen Result.failure(IllegalStateException("provider unavailable"))

		provider.refresh(1_000_000L)
		settings.value = settings.value.copy(weatherProvider = WeatherProviderType.MET_NORWAY)
		provider.refresh(1_000_060L)

		assertEquals(WeatherProviderType.OPEN_METEO, provider.status.value.weatherSource?.provider)
	}

	@Test
	fun `a failed provider switch backs off before retrying`() = runTest {
		val openMeteo = AppSettings(useDeviceLocation = true, weatherProvider = WeatherProviderType.OPEN_METEO)
		persistedSettings.value = openMeteo
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)

		persistedSettings.value = openMeteo.copy(weatherProvider = WeatherProviderType.MET_NORWAY)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.failure(IllegalStateException("provider unavailable"))

		provider.refresh(1_000_060L)
		provider.refresh(1_000_090L)

		coVerify(exactly = 2) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `an unchanged location is throttled within the interval`() = runTest {
		val device = AppSettings(useDeviceLocation = true, updateIntervalMinutes = 30)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)
		provider.refresh(1_000_060L)

		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `celestial appearance settings reach scene params even when refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)

		persistedSettings.value = device.copy(sunVisible = false, moonVisible = false, sunSizeScale = 1.8f, moonSizeScale = 1.45f, rainbowSizeScale = 1.3f, sunColorPreset = SunColorPreset.ORANGE, sunStyle = SunStyle.EDGE_RAYS, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO)
		provider.refresh(1_000_060L)

		val params = provider.paramsFor(1_000_090L)
		assertFalse(params.sunVisible)
		assertFalse(params.moonVisible)
		assertEquals(1.8f, params.sunSizeScale, 0.0001f)
		assertEquals(1.45f, params.moonSizeScale, 0.0001f)
		assertEquals(1.3f, params.rainbowSizeScale, 0.0001f)
		assertEquals(SunColorPreset.ORANGE, params.sunColorPreset)
		assertEquals(SunStyle.EDGE_RAYS, params.sunStyle)
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, params.sunbeamMode)
		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `lens flare setting reaches scene params even when refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, lensFlareEnabled = true)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)
		assertTrue(provider.paramsFor(1_000_030L).lensFlareEnabled)

		persistedSettings.value = device.copy(lensFlareEnabled = false)
		provider.refresh(1_000_060L)

		assertFalse(provider.paramsFor(1_000_090L).lensFlareEnabled)
	}

	@Test
	fun `rainbow size setting reaches scene params even when refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, rainbowSizeScale = 1f)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)
		assertEquals(1f, provider.paramsFor(1_000_030L).rainbowSizeScale, 0.0001f)

		persistedSettings.value = device.copy(rainbowSizeScale = 1.35f)
		provider.refresh(1_000_060L)

		assertEquals(1.35f, provider.paramsFor(1_000_090L).rainbowSizeScale, 0.0001f)
	}

	@Test
	fun `the backdrop choice reaches the scene params even when the refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, backdropScene = BackdropScene.MOUNTAINS)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)
		assertEquals(BackdropScene.MOUNTAINS, provider.paramsFor(1_000_030L).backdropScene)

		// The user switches scenes; the next refresh is inside the throttle window but must still pick the new choice up.
		persistedSettings.value = device.copy(backdropScene = BackdropScene.BEACH)
		provider.refresh(1_000_060L)

		assertEquals(BackdropScene.BEACH, provider.paramsFor(1_000_090L).backdropScene)
	}

	@Test
	fun `a photo import reaches the scene params even when the refresh is throttled`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, backdropScene = BackdropScene.PHOTO)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)
		val initialParams = provider.paramsFor(1_000_030L)

		// The user replaces the photo behind the same bucket: nothing the settings know about changes, so the revision is the only thing that can tell the backdrop cache to redraw.
		photoState.value = photoState.value.copy(revision = 1)
		provider.refresh(1_000_060L)

		val throttledParams = provider.paramsFor(1_000_090L)
		assertEquals(0, initialParams.photoRevision)
		assertEquals(1, throttledParams.photoRevision)
		assertNotEquals(initialParams, throttledParams)
	}

	@Test
	fun `the photo revision reaches the fallback scene before any weather loads`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, backdropScene = BackdropScene.PHOTO, treesEnabled = true)
		coEvery { locationRepository.currentLocation() } returns null
		photoState.value = photoState.value.copy(revision = 7)

		provider.refresh(1_000_000L)

		// No fix, so no snapshot; the clock-lit fallback still has to carry the revision or the very first photo import would never draw.
		assertEquals(7, provider.paramsFor(1_000_030L).photoRevision)
		assertTrue(provider.paramsFor(1_000_030L).treesEnabled)
	}

	@Test
	fun `the photo revision stays out of the params while another scene draws`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, backdropScene = BackdropScene.MOUNTAINS)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))
		photoState.value = photoState.value.copy(revision = 9)

		provider.refresh(1_000_000L)

		// Filling a bucket while the mountains draw must leave the backdrop signature alone, or the wallpaper would throw its cache away to rasterize the same mountains again and crossfade between two identical images.
		assertEquals(0, provider.paramsFor(1_000_030L).photoRevision)

		// Switching into PHOTO is what adopts it, and backdropScene has moved by then, so that frame re-rasterizes either way.
		persistedSettings.value = AppSettings(useDeviceLocation = true, backdropScene = BackdropScene.PHOTO)
		provider.refresh(1_000_060L)

		assertEquals(9, provider.paramsFor(1_000_090L).photoRevision)
	}

	@Test
	fun `the weather label with temperature reaches the scene params`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showWeatherLabel = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L)

		assertEquals(OverlayLabels(weather = "Rain · 10°", location = null), provider.paramsFor(1_000_030L).overlayLabels)
	}

	@Test
	fun `the weather label falls back to the bare temperature for an unknown code`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showWeatherLabel = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 1234))

		provider.refresh(1_000_000L)

		assertEquals("10°", provider.paramsFor(1_000_030L).overlayLabels?.weather)
	}

	@Test
	fun `no labels are drawn when both toggles are off`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showWeatherLabel = false, showLocationLabel = false)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L)

		assertNull(provider.paramsFor(1_000_030L).overlayLabels)
	}

	@Test
	fun `position changes use the latest captured settings without refreshing weather`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 41.9,
			manualLongitude = 12.5,
			manualLocationLabel = "Rome",
			showLocationLabel = true,
			labelVerticalPosition = 0.2f
		)

		val fallbackState = provider.sceneState.value
		assertEquals("Rome", provider.paramsFor(1_000_000L, fallbackState).overlayLabels?.location)
		assertEquals(0.2f, provider.paramsFor(1_000_000L, fallbackState).labelVerticalPosition, 0.0001f)
		coEvery { weatherRepository.current(41.9, 12.5) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)
		val liveState = provider.sceneState.value
		persistedSettings.value = persistedSettings.value.copy(labelVerticalPosition = 0.8f)

		assertEquals(0.8f, provider.paramsFor(1_000_030L).labelVerticalPosition, 0.0001f)
		assertEquals(0.2f, provider.paramsFor(1_000_030L, liveState).labelVerticalPosition, 0.0001f)
		assertEquals(0.2f, provider.paramsFor(1_000_030L, fallbackState).labelVerticalPosition, 0.0001f)
		assertEquals("Rome", provider.paramsFor(1_000_030L).overlayLabels?.location)
	}

	@Test
	fun `a provider failure is returned to background refresh callers`() = runTest {
		val failure = IllegalStateException("provider unavailable")
		persistedSettings.value = AppSettings(useDeviceLocation = false, manualLatitude = 34.06, manualLongitude = -117.65)
		coEvery { weatherRepository.current(34.06, -117.65) } returns Result.failure(failure)

		val result = provider.refreshWithResult(1_000_000L, force = true)

		assertTrue(result.isFailure)
		assertEquals(failure, result.exceptionOrNull())
	}

	@Test
	fun `the manual location label survives fallback when weather refresh fails`() = runTest {
		val ontario = AppSettings(useDeviceLocation = false, manualLatitude = 34.06, manualLongitude = -117.65, manualLocationLabel = "Ontario, California, United States", showLocationLabel = true)
		persistedSettings.value = ontario
		coEvery { weatherRepository.current(34.06, -117.65) } returns Result.failure(IllegalStateException("provider unavailable"))

		provider.refresh(1_000_000L, force = true)

		assertEquals(
			OverlayLabels(weather = null, location = "Ontario, California, United States"),
			provider.paramsFor(1_000_030L).overlayLabels
		)
	}

	@Test
	fun `the manual city label is used without reverse geocoding`() = runTest {
		val munich = AppSettings(useDeviceLocation = false, manualLatitude = 48.14, manualLongitude = 11.58, manualLocationLabel = "Munich, Germany", showWeatherLabel = true, showLocationLabel = true)
		persistedSettings.value = munich
		coEvery { weatherRepository.current(48.14, 11.58) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L)

		assertEquals(OverlayLabels(weather = "Rain · 10°", location = "Munich, Germany"), provider.paramsFor(1_000_030L).overlayLabels)
		coVerify(exactly = 0) { reverseGeocodingRepository.placeName(any(), any()) }
	}

	@Test
	fun `the device place name is reverse geocoded when the location label is on`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showLocationLabel = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns "Seoul"

		provider.refresh(1_000_000L)

		assertEquals("Seoul", provider.paramsFor(1_000_030L).overlayLabels?.location)
	}

	@Test
	fun `a failed reverse geocode hides only the location line`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showWeatherLabel = true, showLocationLabel = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns null

		provider.refresh(1_000_000L)

		assertEquals(OverlayLabels(weather = "Rain · 10°", location = null), provider.paramsFor(1_000_030L).overlayLabels)
	}

	@Test
	fun `the reverse geocode is cached per location fix`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showLocationLabel = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns "Seoul"

		provider.refresh(1_000_000L)
		provider.refresh(1_000_060L, force = true)

		coVerify(exactly = 1) { reverseGeocodingRepository.placeName(37.57, 126.98) }
	}

	@Test
	fun `settings status resolves a device place name even when the wallpaper label is off`() = runTest {
		assertSettingsLocationStatus(AppSettings(useDeviceLocation = true, showLocationLabel = false))
	}

	@Test
	fun `manual mode without a selected city reports the fallback device location`() = runTest {
		assertSettingsLocationStatus(AppSettings(useDeviceLocation = false, showLocationLabel = false))
	}

	@Test
	fun `clearing a manual city retains last success status without inventing a current fix`() = runTest {
		val manual = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 37.57,
			manualLongitude = 126.98,
			manualLocationLabel = "Seoul"
		)

		persistedSettings.value = manual
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L, resolveLocationName = true)

		persistedSettings.value = manual.copy(
			manualLatitude = null,
			manualLongitude = null,
			manualLocationLabel = null
		)

		coEvery { locationRepository.currentLocation() } returns null

		provider.refresh(1_000_060L, resolveLocationName = true)

		assertNull(provider.status.value.locationLabel)
		assertEquals(1_000_000L, provider.status.value.lastRefreshEpochSeconds)
		assertEquals("Seoul", provider.status.value.weatherNotice?.locationLabel)
	}

	@Test
	fun `a forced refresh bypasses the weather interval without forcing a device fix`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, updateIntervalMinutes = 30)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63)) andThen Result.success(snapshotWith(weatherCode = 3))
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns "Seoul"

		provider.refresh(1_000_000L, resolveLocationName = true)
		provider.refresh(1_000_060L, force = true, resolveLocationName = true)

		coVerify(exactly = 2) { locationRepository.currentLocation() }

		coVerify(exactly = 0) { locationRepository.currentLocation(force = true) }

		coVerify(exactly = 2) { weatherRepository.current(37.57, 126.98) }

		assertEquals(
			WeatherSceneStatus(locationLabel = "Seoul", lastRefreshEpochSeconds = 1_000_060L, weatherSource = WeatherSource(WeatherProviderType.OPEN_METEO), weatherCondition = WeatherLabel.OVERCAST, temperatureCelsius = 10.0),
			provider.status.value
		)
	}

	@Test
	fun `label settings reach the scene params even when the refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, showWeatherLabel = true)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L)
		assertEquals("Rain · 10°", provider.paramsFor(1_000_030L).overlayLabels?.weather)

		// The user switches to Fahrenheit; the next refresh is inside the throttle window but must still pick the new unit up.
		persistedSettings.value = device.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT)
		provider.refresh(1_000_060L)

		assertEquals("Rain · 50°", provider.paramsFor(1_000_090L).overlayLabels?.weather)
	}

	@Test
	fun `enabling the location label mid-interval geocodes the cached fix`() = runTest {
		val device = AppSettings(useDeviceLocation = true)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L)

		// The toggle flips inside the throttle window: no weather refetch, but the place name must still appear.
		persistedSettings.value = device.copy(showLocationLabel = true)
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns "Seoul"
		provider.refresh(1_000_060L)

		assertEquals("Seoul", provider.paramsFor(1_000_090L).overlayLabels?.location)
		coVerify(exactly = 1) { weatherRepository.current(37.57, 126.98) }
	}

	@Test
	fun `cloud composition settings reach scene params even when the refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, cloudSizeScale = 1.5f, cloudCountScale = 0.75f)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 3))

		provider.refresh(1_000_000L)

		val initialParams = provider.paramsFor(1_000_030L)
		assertEquals(1.5f, initialParams.cloudSizeScale, 0.0001f)
		assertEquals(0.75f, initialParams.cloudCountScale, 0.0001f)

		persistedSettings.value = device.copy(cloudSizeScale = 0.6f, cloudCountScale = 1.8f)
		provider.refresh(1_000_060L)

		val throttledParams = provider.paramsFor(1_000_090L)
		assertEquals(0.6f, throttledParams.cloudSizeScale, 0.0001f)
		assertEquals(1.8f, throttledParams.cloudCountScale, 0.0001f)
		coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }
	}

	@Test
	fun `intensity scale settings reach the scene params even when the refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, precipitationIntensityScale = 1.5f, windIntensityScale = 0.5f, cloudIntensityScale = 0.8f, cloudContrastScale = 1.3f, skyBrightnessScale = 0.75f, nightBrightnessScale = 0.65f, skySaturationScale = 1.25f, skyColorPreset = SkyColorPreset.WARM, treesEnabled = true)
		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))

		provider.refresh(1_000_000L)

		// A wind of 5.0 km/h against the 40.0 km/h ceiling shapes to 0.2872; the 0.5x user preference rides on windScale.
		val initialParams = provider.paramsFor(1_000_030L)
		assertTrue(initialParams.treesEnabled)
		assertEquals(1.5f, initialParams.precipitationScale, 0.0001f)
		assertEquals(0.5f, initialParams.windScale, 0.0001f)
		assertEquals(0.8f, initialParams.cloudScale, 0.0001f)
		assertEquals(1.3f, initialParams.cloudContrastScale, 0.0001f)
		assertEquals(0.75f, initialParams.skyBrightnessScale, 0.0001f)
		assertEquals(0.65f, initialParams.nightBrightnessScale, 0.0001f)
		assertEquals(1.25f, initialParams.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.WARM, initialParams.skyColorPreset)
		assertEquals(0.2872f, initialParams.windFactor, 0.0001f)

		// The user adjusts the sliders; the next refresh is inside the throttle window but must still pick the new scales up.
		persistedSettings.value = device.copy(precipitationIntensityScale = 0.25f, windIntensityScale = 2f, cloudIntensityScale = 1.5f, cloudContrastScale = 0.7f, skyBrightnessScale = 1.3f, nightBrightnessScale = 0.2f, skySaturationScale = 0.6f, skyColorPreset = SkyColorPreset.CYBERPUNK, treesEnabled = false)
		provider.refresh(1_000_060L)

		// The new wind scale reaches scene params while windFactor stays an honest observation reading.
		val throttledParams = provider.paramsFor(1_000_090L)
		assertFalse(throttledParams.treesEnabled)
		assertEquals(0.25f, throttledParams.precipitationScale, 0.0001f)
		assertEquals(2f, throttledParams.windScale, 0.0001f)
		assertEquals(1.5f, throttledParams.cloudScale, 0.0001f)
		assertEquals(0.7f, throttledParams.cloudContrastScale, 0.0001f)
		assertEquals(1.3f, throttledParams.skyBrightnessScale, 0.0001f)
		assertEquals(0.2f, throttledParams.nightBrightnessScale, 0.0001f)
		assertEquals(0.6f, throttledParams.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.CYBERPUNK, throttledParams.skyColorPreset)
		assertEquals(0.2872f, throttledParams.windFactor, 0.0001f)
	}

	@Test
	fun `preview and wallpaper share a pending ordinary refresh`() = runTest {
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		val response = CompletableDeferred<Result<WeatherSnapshot>>()
		coEvery { weatherRepository.current(any(), any()) } coAnswers { response.await() }

		val preview = async { provider.refresh(1_000_000L) }

		val wallpaper = async { provider.refresh(1_000_000L) }

		runCurrent()

		try {
			coVerify(exactly = 1) { weatherRepository.current(52.52, 13.40) }

			response.complete(Result.failure(IllegalStateException("Offline")))
			preview.await()
			wallpaper.await()
			assertNull(provider.paramsFor(1_000_030L).precipitation)

			coEvery { weatherRepository.current(any(), any()) } returns Result.success(snapshotWith(weatherCode = 63))
			provider.refresh(1_000_060L)
			assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_060L).precipitation?.kind)
		} finally {
			response.complete(Result.failure(IllegalStateException("Canceled")))
			preview.cancel()
			wallpaper.cancel()
		}
	}

	@Test
	fun `returning to an earlier city does not join its obsolete refresh`() = runTest {
		val berlin = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40)
		persistedSettings.value = berlin
		val firstBerlinResponse = CompletableDeferred<Result<WeatherSnapshot>>()
		val munichResponse = CompletableDeferred<Result<WeatherSnapshot>>()
		var berlinCalls = 0
		coEvery { weatherRepository.current(52.52, 13.40) } coAnswers {
			if (berlinCalls++ == 0) {
				firstBerlinResponse.await()
			} else {
				Result.success(snapshotWith(weatherCode = 63))
			}
		}

		coEvery { weatherRepository.current(48.14, 11.58) } coAnswers { munichResponse.await() }

		val firstBerlin = async { provider.refresh(1_000_000L) }

		runCurrent()
		persistedSettings.value = berlin.copy(manualLatitude = 48.14, manualLongitude = 11.58)
		val munich = async { provider.refresh(1_000_010L) }

		runCurrent()
		persistedSettings.value = berlin
		val latestBerlin = async { provider.refresh(1_000_020L) }

		runCurrent()

		try {
			firstBerlinResponse.complete(Result.success(snapshotWith(weatherCode = 3)))
			munichResponse.complete(Result.success(snapshotWith(weatherCode = 71)))
			firstBerlin.await()
			munich.await()
			latestBerlin.await()
			assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_030L).precipitation?.kind)
		} finally {
			firstBerlinResponse.complete(Result.failure(IllegalStateException("Canceled")))
			munichResponse.complete(Result.failure(IllegalStateException("Canceled")))
			firstBerlin.cancel()
			munich.cancel()
			latestBerlin.cancel()
		}
	}

	@Test
	fun `leaving simulation after a city change retains original weather until matching weather arrives`() = runTest {
		val berlin = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40, manualLocationLabel = "Berlin", showWeatherLabel = true, showLocationLabel = true, sceneSimulatorEnabled = true)
		persistedSettings.value = berlin
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)
		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_030L).precipitation?.kind)

		persistedSettings.value = berlin.copy(sceneMode = SceneMode.FULL_SIMULATION)
		provider.refresh(1_000_060L)
		val munich = berlin.copy(manualLatitude = 48.14, manualLongitude = 11.58, manualLocationLabel = "Munich")
		persistedSettings.value = munich.copy(sceneMode = SceneMode.FULL_SIMULATION)
		provider.refresh(1_000_090L)
		persistedSettings.value = munich

		val fallback = provider.paramsFor(1_000_120L)
		assertEquals(PrecipitationKind.RAIN, fallback.precipitation?.kind)
		assertEquals("Berlin", fallback.overlayLabels?.location)
		assertEquals("Berlin", fallback.weatherNotice?.locationLabel)

		val response = CompletableDeferred<Result<WeatherSnapshot>>()
		coEvery { weatherRepository.current(48.14, 11.58) } coAnswers { response.await() }

		val refresh = async { provider.refresh(1_000_120L) }

		runCurrent()
		try {
			assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_120L).precipitation?.kind)
			assertEquals("Berlin", provider.paramsFor(1_000_120L).overlayLabels?.location)
			response.complete(Result.success(snapshotWith(weatherCode = 71)))
			refresh.await()
			assertEquals(PrecipitationKind.SNOW, provider.paramsFor(1_000_150L).precipitation?.kind)
			assertEquals("Munich", provider.paramsFor(1_000_150L).overlayLabels?.location)
		} finally {
			response.complete(Result.failure(IllegalStateException("Canceled")))
			refresh.cancel()
		}
	}

	@Test
	fun `leaving simulation after a provider change accepts weather from its configured fallback`() = runTest {
		val berlin = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40, sceneSimulatorEnabled = true)
		persistedSettings.value = berlin
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)
		persistedSettings.value = berlin.copy(sceneMode = SceneMode.FULL_SIMULATION, weatherProvider = WeatherProviderType.MET_NORWAY)
		provider.refresh(1_000_060L)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)

		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_090L).precipitation?.kind)
		assertEquals(1_000_000L, provider.paramsFor(1_000_090L).weatherNotice?.refreshedAtEpochSeconds)
		provider.refresh(1_000_090L)
		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_120L).precipitation?.kind)
		assertEquals(WeatherProviderType.OPEN_METEO, provider.status.value.weatherSource?.provider)
	}

	@Test
	fun `changing only the fallback provider marks retained weather stale on simulator exit`() = runTest {
		val berlin = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40, sceneSimulatorEnabled = true)
		persistedSettings.value = berlin
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)
		persistedSettings.value = berlin.copy(sceneMode = SceneMode.FULL_SIMULATION, weatherFallbackProvider = WeatherProviderType.MET_NORWAY)
		provider.refresh(1_000_060L)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)

		assertEquals(PrecipitationKind.RAIN, provider.paramsFor(1_000_090L).precipitation?.kind)
		assertEquals(1_000_000L, provider.paramsFor(1_000_090L).weatherNotice?.refreshedAtEpochSeconds)
	}

	@Test
	fun `switching from a manual place to device location retains original weather and label`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40, manualLocationLabel = "Berlin", showLocationLabel = true)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { locationRepository.currentLocation() } returns null
		provider.refresh(1_000_000L)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.FULL_SIMULATION, useDeviceLocation = true)
		provider.refresh(1_000_060L)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)

		val fallback = provider.paramsFor(1_000_090L)
		assertEquals(PrecipitationKind.RAIN, fallback.precipitation?.kind)
		assertEquals("Berlin", fallback.overlayLabels?.location)
		assertEquals("Berlin", fallback.weatherNotice?.locationLabel)
	}

	@Test
	fun `renaming a manual place updates its label without discarding matching weather`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = false, manualLatitude = 52.52, manualLongitude = 13.40, manualLocationLabel = "Berlin", showLocationLabel = true)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		provider.refresh(1_000_000L)
		persistedSettings.value = persistedSettings.value.copy(manualLocationLabel = "Home", cloudIntensityScale = 0.8f)

		val live = provider.paramsFor(1_000_030L)
		assertEquals(PrecipitationKind.RAIN, live.precipitation?.kind)
		assertEquals("Home", live.overlayLabels?.location)
		assertEquals(0.8f, live.cloudScale, 0.0001f)
	}

	@Test
	fun `a known device location change during simulation retains weather without throttling its replacement`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showWeatherLabel = true, showLocationLabel = true, sceneSimulatorEnabled = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40) andThen GeoLocation(48.14, 11.58)
		coEvery { reverseGeocodingRepository.placeName(52.52, 13.40) } returns "Berlin"
		coEvery { reverseGeocodingRepository.placeName(48.14, 11.58) } returns "Munich"
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { weatherRepository.current(48.14, 11.58) } returns Result.success(snapshotWith(weatherCode = 71))
		provider.refresh(1_000_000L)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.FULL_SIMULATION)
		provider.refresh(1_000_060L, resolveLocationName = true)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)

		val fallback = provider.paramsFor(1_000_090L)
		assertEquals(PrecipitationKind.RAIN, fallback.precipitation?.kind)
		assertEquals("Berlin", fallback.overlayLabels?.location)
		assertEquals("Berlin", fallback.weatherNotice?.locationLabel)
		provider.refresh(1_000_090L)
		assertEquals(PrecipitationKind.SNOW, provider.paramsFor(1_000_120L).precipitation?.kind)
	}

	@Test
	fun `a moved device does not join weather still pending for its earlier coordinates`() = runTest {
		persistedSettings.value = AppSettings(useDeviceLocation = true, showLocationLabel = true)
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40) andThen GeoLocation(52.52, 13.40) andThen GeoLocation(48.14, 11.58)
		coEvery { reverseGeocodingRepository.placeName(52.52, 13.40) } returns "Berlin"
		coEvery { reverseGeocodingRepository.placeName(48.14, 11.58) } returns "Munich"
		val berlinResponse = CompletableDeferred<Result<WeatherSnapshot>>()
		var berlinCalls = 0
		coEvery { weatherRepository.current(52.52, 13.40) } coAnswers {
			if (berlinCalls++ == 0) {
				Result.success(snapshotWith(weatherCode = 63))
			} else {
				berlinResponse.await()
			}
		}

		coEvery { weatherRepository.current(48.14, 11.58) } returns Result.success(snapshotWith(weatherCode = 71))
		provider.refresh(1_000_000L)
		val oldRefresh = async { provider.refresh(1_003_600L) }

		runCurrent()
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.FULL_SIMULATION)
		provider.refresh(1_003_610L, resolveLocationName = true)
		persistedSettings.value = persistedSettings.value.copy(sceneMode = SceneMode.LIVE)
		val matchingRefresh = async { provider.refresh(1_003_620L) }

		runCurrent()
		try {
			berlinResponse.complete(Result.success(snapshotWith(weatherCode = 63)))
			oldRefresh.await()
			matchingRefresh.await()
			assertEquals(PrecipitationKind.SNOW, provider.paramsFor(1_003_630L).precipitation?.kind)
			assertEquals("Munich", provider.paramsFor(1_003_630L).overlayLabels?.location)
		} finally {
			berlinResponse.complete(Result.failure(IllegalStateException("Canceled")))
			oldRefresh.cancel()
			matchingRefresh.cancel()
		}
	}

	@Test
	fun `readability overlay settings reach fallback scene params`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			wallpaperDimmingStrength = 0.35f,
			statusBarShadeStrength = 0.45f
		)

		val params = provider.paramsFor(1_000_000L)
		assertEquals(0.35f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0.45f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `readability overlay settings reach live scene params`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 52.52,
			manualLongitude = 13.40,
			wallpaperDimmingStrength = 0.5f,
			statusBarShadeStrength = 0.25f
		)

		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))
		provider.refresh(1_000_000L)

		val params = provider.paramsFor(1_000_030L)
		assertEquals(0.5f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0.25f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `readability overlay settings reach simulated scene params`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			wallpaperDimmingStrength = 0.6f,
			statusBarShadeStrength = 0.15f
		)

		val params = provider.paramsFor(1_000_000L)
		assertEquals(0.6f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0.15f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `sun horizontal position reaches fallback scene params`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			celestialPath = CelestialPath.TOP_EDGE_ARC,
			sunHorizontalPosition = 0.25f,
			sunVerticalOffset = -0.1f
		)

		val params = provider.paramsFor(1_000_000L)

		assertEquals(0.25f, params.sunHorizontalPosition, 0.0001f)
		assertEquals(-0.1f, params.sunVerticalOffset, 0.0001f)
		assertEquals(CelestialPath.TOP_EDGE_ARC, params.celestialPath)
	}

	@Test
	fun `sun horizontal position reaches live scene params even when refresh is throttled`() = runTest {
		val device = AppSettings(useDeviceLocation = true, sunHorizontalPosition = 0.72f)

		persistedSettings.value = device
		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))

		provider.refresh(1_000_000L)
		assertEquals(0.72f, provider.paramsFor(1_000_030L).sunHorizontalPosition, 0.0001f)

		persistedSettings.value = device.copy(sunHorizontalPosition = 0.90f, sunVerticalOffset = -0.2f, celestialPath = CelestialPath.TOP_EDGE_ARC)
		provider.refresh(1_000_060L)

		assertEquals(0.90f, provider.paramsFor(1_000_090L).sunHorizontalPosition, 0.0001f)
		assertEquals(-0.2f, provider.paramsFor(1_000_090L).sunVerticalOffset, 0.0001f)
		assertEquals(CelestialPath.TOP_EDGE_ARC, provider.paramsFor(1_000_090L).celestialPath)
	}

	@Test
	fun `sun horizontal position reaches simulated scene params`() = runTest {
		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			celestialPath = CelestialPath.TOP_EDGE_ARC,
			sunHorizontalPosition = 0.35f,
			sunVerticalOffset = 0.2f
		)

		val params = provider.paramsFor(1_000_000L)

		assertEquals(0.35f, params.sunHorizontalPosition, 0.0001f)
		assertEquals(0.2f, params.sunVerticalOffset, 0.0001f)
		assertEquals(CelestialPath.TOP_EDGE_ARC, params.celestialPath)
	}

	@Test
	fun `custom sky gradient reaches live scene params from app settings`() = runTest {
		val custom = CustomSkyGradient(
			startColor = 0xFF123456.toInt(),
			middleColor = 0xFF789ABC.toInt(),
			endColor = 0xFFDEF012.toInt(),
			threeColors = true,
			startPosition = 0.1f,
			middlePosition = 0.5f,
			endPosition = 0.9f,
			direction = SkyGradientDirection.HORIZONTAL
		)

		persistedSettings.value = AppSettings(
			useDeviceLocation = true,
			skyColorPreset = SkyColorPreset.CUSTOM,
			customSkyGradient = custom
		)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))
		provider.refresh(1_000_000L)

		val params = provider.paramsFor(1_000_000L)
		assertEquals(custom, params.customSkyGradient)
		assertEquals(SkyColorPreset.CUSTOM, params.skyColorPreset)
	}

	@Test
	fun `custom sky gradient reaches simulated scene params from app settings`() = runTest {
		val custom = CustomSkyGradient(
			startColor = 0xFF112233.toInt(),
			endColor = 0xFF445566.toInt(),
			direction = SkyGradientDirection.DIAGONAL
		)

		persistedSettings.value = AppSettings(
			sceneSimulatorEnabled = true,
			sceneMode = SceneMode.FULL_SIMULATION,
			skyColorPreset = SkyColorPreset.CUSTOM,
			customSkyGradient = custom
		)

		val params = provider.paramsFor(1_000_000L)
		assertEquals(custom, params.customSkyGradient)
		assertEquals(SkyColorPreset.CUSTOM, params.skyColorPreset)
	}

	@Test
	fun `custom sky gradient reaches fallback scene params from app settings`() = runTest {
		val custom = CustomSkyGradient(
			startColor = 0xFF223344.toInt(),
			endColor = 0xFF556677.toInt()
		)

		persistedSettings.value = AppSettings(
			useDeviceLocation = false,
			manualLatitude = null,
			manualLongitude = null,
			skyColorPreset = SkyColorPreset.CUSTOM,
			customSkyGradient = custom
		)

		val params = provider.paramsFor(1_000_000L)
		assertEquals(custom, params.customSkyGradient)
		assertEquals(SkyColorPreset.CUSTOM, params.skyColorPreset)
	}

	@Test
	fun `frost opt-in survives fallback live and simulator transitions`() = runTest {
		val settings = AppSettings(useDeviceLocation = true, frostOnGlassEnabled = true)
		persistedSettings.value = settings
		assertTrue(provider.paramsFor(1_000_000L).frostOnGlassEnabled)

		coEvery { locationRepository.currentLocation() } returns GeoLocation(52.52, 13.40)
		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 73))
		provider.refresh(1_000_000L)
		assertTrue(provider.paramsFor(1_000_000L).frostOnGlassEnabled)

		persistedSettings.value = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION)
		assertTrue(provider.paramsFor(1_000_000L).frostOnGlassEnabled)
	}

	@Test
	fun `village backdrop and resolved season reach fallback live and simulated scenes`() = runTest {
		val settings = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 52.52,
			manualLongitude = 13.40,
			backdropScene = BackdropScene.VILLAGE,
			treeSeason = TreeSeason.AUTUMN,
			treesEnabled = true
		)

		persistedSettings.value = settings
		val fallback = provider.paramsFor(1_000_000L)
		assertEquals(BackdropScene.VILLAGE, fallback.backdropScene)
		assertEquals(TreeSeason.AUTUMN, fallback.treeSeason)
		assertTrue(fallback.treesEnabled)

		coEvery { weatherRepository.current(52.52, 13.40) } returns Result.success(snapshotWith(weatherCode = 0))
		provider.refresh(1_000_000L)
		val live = provider.paramsFor(1_000_000L)
		assertEquals(BackdropScene.VILLAGE, live.backdropScene)
		assertEquals(TreeSeason.AUTUMN, live.treeSeason)
		assertTrue(live.treesEnabled)

		persistedSettings.value = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION)
		val simulated = provider.paramsFor(1_000_000L)
		assertEquals(BackdropScene.VILLAGE, simulated.backdropScene)
		assertEquals(TreeSeason.AUTUMN, simulated.treeSeason)
		assertTrue(simulated.treesEnabled)
	}

	@Test
	fun `sky greetings use the captured preferences and local clock in every scene mode`() {
		every { context.getString(R.string.sky_greeting_afternoon) } returns "BUON POMERIGGIO"

		val now = LocalDate.of(2026, 10, 24).atTime(13, 30).atZone(ZoneId.systemDefault()).toEpochSecond()
		val settings = AppSettings(skyGreetingsEnabled = true, skyGreetingDurationSeconds = 8, skyGreetingVerticalPosition = 0.13f, backdropScene = BackdropScene.LONE_TREE)
		val fallback = WeatherSceneState(settings)
		val live = fallback.copy(snapshot = snapshotWith(0))
		val manual = live.copy(settings = settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE))
		val simulation = live.copy(settings = settings.copy(sceneMode = SceneMode.FULL_SIMULATION, sceneSimulatorEnabled = true, sceneSimulatorDayPhase = DayPhase.NIGHT))

		for (state in listOf(fallback, live, manual, simulation)) {
			val enabled = provider.paramsFor(now, state)
			val disabled = provider.paramsFor(now, state.copy(settings = state.settings.copy(skyGreetingsEnabled = false)))

			assertEquals("BUON POMERIGGIO", enabled.skyGreeting?.text)
			assertEquals(8, enabled.skyGreeting?.holdSeconds)
			assertEquals(0.13f, enabled.skyGreeting?.verticalPosition)
			assertNull(disabled.skyGreeting)
			assertEquals(backdropSignature(disabled), backdropSignature(enabled))
		}
	}

	@Test
	fun `sunlit blue pollen and golden undergrass reach fallback live and simulated scenes`() = runTest {
		val settings = AppSettings(
			useDeviceLocation = false,
			manualLatitude = 41.90,
			manualLongitude = 12.49,
			skyColorPreset = SkyColorPreset.SUNLIT_BLUE,
			pollenEnabled = true,
			grassEnabled = true,
			goldenUndergrassEnabled = true
		)

		persistedSettings.value = settings
		val fallback = provider.paramsFor(1_000_000L)
		assertEquals(SkyColorPreset.SUNLIT_BLUE, fallback.skyColorPreset)
		assertTrue(fallback.pollenEnabled)
		assertTrue(fallback.grassEnabled)
		assertTrue(fallback.goldenUndergrassEnabled)

		coEvery { weatherRepository.current(41.90, 12.49) } returns Result.success(snapshotWith(weatherCode = 0))
		provider.refresh(1_000_000L)
		val live = provider.paramsFor(1_000_000L)
		assertEquals(SkyColorPreset.SUNLIT_BLUE, live.skyColorPreset)
		assertTrue(live.pollenEnabled)
		assertTrue(live.goldenUndergrassEnabled)

		persistedSettings.value = settings.copy(sceneSimulatorEnabled = true, sceneMode = SceneMode.FULL_SIMULATION)
		val simulated = provider.paramsFor(1_000_000L)
		assertEquals(SkyColorPreset.SUNLIT_BLUE, simulated.skyColorPreset)
		assertTrue(simulated.pollenEnabled)
		assertTrue(simulated.goldenUndergrassEnabled)
	}

	private suspend fun assertSettingsLocationStatus(settings: AppSettings) {
		persistedSettings.value = settings
		coEvery { locationRepository.currentLocation() } returns GeoLocation(37.57, 126.98)
		coEvery { weatherRepository.current(37.57, 126.98) } returns Result.success(snapshotWith(weatherCode = 63))
		coEvery { reverseGeocodingRepository.placeName(37.57, 126.98) } returns "Seoul"

		provider.refresh(1_000_000L, resolveLocationName = true)

		assertEquals(
			WeatherSceneStatus(locationLabel = "Seoul", lastRefreshEpochSeconds = 1_000_000L, weatherSource = WeatherSource(WeatherProviderType.OPEN_METEO), weatherCondition = WeatherLabel.RAIN, temperatureCelsius = 10.0),
			provider.status.value
		)
	}

	private fun snapshotWith(weatherCode: Int, source: WeatherSource = WeatherSource(WeatherProviderType.OPEN_METEO), isDay: Boolean = true) = WeatherSnapshot(
		observation = WeatherObservation(
			condition = conditionForWmoCode(weatherCode),
			isDay = isDay,
			temperatureCelsius = 10.0,
			precipitationMillimeters = 0.0,
			windSpeedKilometersPerHour = 5.0,
			cloudCover = CloudCover(50)
		),
		observedAtEpochSeconds = 1_000_000L,
		sunriseEpochSeconds = null,
		sunsetEpochSeconds = null,
		source = source
	)
}
