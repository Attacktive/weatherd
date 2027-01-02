package xyz.attacktive.weatherd.domain.repository

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.FrameRateCap
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.appliedTo
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot

class AppearancePresetRepositoryTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	private fun TestScope.dataStore(name: String = "preset-settings.preferences_pb"): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = backgroundScope) {
		temporaryFolder.newFile(name)
	}

	@Test
	fun `moon upper arc presets retain hidden selection and legacy top edge presets turn it off`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val source = AppSettings(moonVisible = false, celestialPath = CelestialPath.TOP_EDGE_ARC, moonTopEdgeArc = true)
		assertTrue(presets.create("Moon", source.toAppearancePresetSnapshot()).isSuccess)

		val raw = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertTrue(saved.moonTopEdgeArc)
		assertTrue(saved.appliedTo(AppSettings()).moonTopEdgeArc)

		settings.applyAppearancePreset(saved)
		val restored = SettingsRepository(store).settings.first()
		assertFalse(restored.moonVisible)
		assertEquals(CelestialPath.TOP_EDGE_ARC, restored.celestialPath)
		assertTrue(restored.moonTopEdgeArc)

		store.edit {
			it[key] = raw.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":53")
				.replace(",\"moonTopEdgeArc\":true", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertFalse(legacy.moonTopEdgeArc)
		assertFalse(legacy.appliedTo(restored).moonTopEdgeArc)

		settings.applyAppearancePreset(legacy)
		val migrated = SettingsRepository(store).settings.first()
		assertEquals(CelestialPath.TOP_EDGE_ARC, migrated.celestialPath)
		assertFalse(migrated.moonTopEdgeArc)
	}

	@Test
	fun `flowers survive preset round trip and version 52 presets clear them`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val source = AppSettings(grassEnabled = false, grassFlowersEnabled = true)
		assertTrue(presets.create("Flowers", source.toAppearancePresetSnapshot()).isSuccess)

		val bank = Json.parseToJsonElement(store.data.first()[key]!!).jsonObject
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, bank.getValue("schemaVersion").jsonPrimitive.int)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		assertFalse(settings.settings.first().grassEnabled)
		assertTrue(SettingsRepository(store).settings.first().grassFlowersEnabled)

		store.edit {
			it[key] = it[key]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":52")
				.replace(",\"grassFlowersEnabled\":true", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		assertFalse(SettingsRepository(store).settings.first().grassFlowersEnabled)
	}

	@Test
	fun `sky greetings presets retain hidden duration and migrate schema 49 defaults`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		assertTrue(presets.create("Greeting", AppSettings(skyGreetingsEnabled = false, skyGreetingDurationSeconds = 9).toAppearancePresetSnapshot()).isSuccess)

		val bank = Json.parseToJsonElement(store.data.first()[key]!!).jsonObject
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, bank.getValue("schemaVersion").jsonPrimitive.int)

		settings.save(AppSettings(skyGreetingsEnabled = true, skyGreetingDurationSeconds = 3))
		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		assertFalse(settings.settings.first().skyGreetingsEnabled)
		assertEquals(9, settings.settings.first().skyGreetingDurationSeconds)

		settings.applyAppearancePreset(saved.snapshot.copy(skyGreetingsEnabled = true, skyGreetingDurationSeconds = -1))
		assertTrue(settings.settings.first().skyGreetingsEnabled)
		assertEquals(2, settings.settings.first().skyGreetingDurationSeconds)

		store.edit { it[key] = it[key]!!.replace("\"skyGreetingDurationSeconds\":9", "\"skyGreetingDurationSeconds\":99") }
		val malformed = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(malformed.snapshot)
		assertEquals(10, settings.settings.first().skyGreetingDurationSeconds)

		store.edit {
			it[key] = it[key]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":49")
				.replace(",\"skyGreetingsEnabled\":false", "")
				.replace(",\"skyGreetingDurationSeconds\":99", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		assertFalse(settings.settings.first().skyGreetingsEnabled)
		assertEquals(5, settings.settings.first().skyGreetingDurationSeconds)
	}

	@Test
	fun `meadow preset restores hidden choices and v48 missing fields disable them`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val source = AppSettings(backdropScene = BackdropScene.MOUNTAINS, beesEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		assertTrue(presets.create("Meadow", source.toAppearancePresetSnapshot()).isSuccess)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		val restored = SettingsRepository(store).settings.first()
		assertEquals(BackdropScene.MOUNTAINS, restored.backdropScene)
		assertTrue(restored.beesEnabled)
		assertTrue(restored.woodenBenchEnabled)
		assertTrue(restored.walkerBenchVisitEnabled)

		store.edit {
			it[key] = it[key]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":48")
				.replace(",\"beesEnabled\":true", "")
				.replace(",\"woodenBenchEnabled\":true", "")
				.replace(",\"walkerBenchVisitEnabled\":true", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		val migrated = SettingsRepository(store).settings.first()
		assertFalse(migrated.beesEnabled)
		assertFalse(migrated.woodenBenchEnabled)
		assertFalse(migrated.walkerBenchVisitEnabled)
		assertEquals(BackdropScene.MOUNTAINS, migrated.backdropScene)
	}

	@Test
	fun `village grandparents presets restore hidden choice and older presets disable it`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val source = AppSettings(backdropScene = BackdropScene.MOUNTAINS, villageGrandparentsEnabled = true, villageAnimalsEnabled = false, loneTreeWalkerEnabled = true)
		assertTrue(presets.create("Grandparents", source.toAppearancePresetSnapshot()).isSuccess)

		settings.save(AppSettings(villageAnimalsEnabled = true, showWeatherLabel = true, frameRateCap = FrameRateCap.FPS_10))
		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		val restored = SettingsRepository(store).settings.first()
		assertTrue(restored.villageGrandparentsEnabled)
		assertFalse(restored.villageAnimalsEnabled)
		assertTrue(restored.loneTreeWalkerEnabled)
		assertEquals(BackdropScene.MOUNTAINS, restored.backdropScene)
		assertEquals(FrameRateCap.FPS_10, restored.frameRateCap)

		store.edit {
			it[key] = it[key]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":47")
				.replace(",\"villageGrandparentsEnabled\":true", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		val migrated = settings.settings.first()
		assertFalse(migrated.villageGrandparentsEnabled)
		assertFalse(migrated.villageAnimalsEnabled)
		assertTrue(migrated.loneTreeWalkerEnabled)
		assertEquals(BackdropScene.MOUNTAINS, migrated.backdropScene)
		assertEquals(FrameRateCap.FPS_10, migrated.frameRateCap)
	}

	@Test
	fun `walker visit presets restore normalized values and legacy defaults`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val bankKey = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val source = AppSettings(loneTreeWalkerEnabled = true, walkerPauseSeconds = 68, walkerSwingVisitEnabled = true)
		assertTrue(presets.create("Walker", source.toAppearancePresetSnapshot()).isSuccess)

		val bank = Json.parseToJsonElement(store.data.first()[bankKey]!!).jsonObject
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, bank.getValue("schemaVersion").jsonPrimitive.int)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		assertEquals(75, SettingsRepository(store).settings.first().walkerPauseSeconds)
		assertTrue(SettingsRepository(store).settings.first().walkerSwingVisitEnabled)

		store.edit { it[bankKey] = it[bankKey]!!.replace("\"walkerPauseSeconds\":75", "\"walkerPauseSeconds\":999") }
		val malformed = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(malformed.snapshot)
		assertEquals(300, settings.settings.first().walkerPauseSeconds)

		store.edit {
			it[bankKey] = it[bankKey]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":46")
				.replace(",\"walkerPauseSeconds\":999", "")
				.replace(",\"walkerSwingVisitEnabled\":true", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		assertEquals(45, settings.settings.first().walkerPauseSeconds)
		assertFalse(settings.settings.first().walkerSwingVisitEnabled)
		assertTrue(settings.settings.first().loneTreeWalkerEnabled)
	}

	@Test
	fun `top edge preset restores both hidden coordinates and old arc presets stay ordinary`() = runTest {
		val store = dataStore()
		val settings = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val top = settings.settings.first().copy(backdropScene = BackdropScene.VILLAGE, celestialPath = CelestialPath.TOP_EDGE_ARC, sunHorizontalPosition = 0.25f, sunVerticalOffset = -0.14f)
		assertTrue(presets.create("High", top.toAppearancePresetSnapshot()).isSuccess)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		val restored = settings.settings.first()
		assertEquals(CelestialPath.TOP_EDGE_ARC, restored.celestialPath)
		assertEquals(0.25f, restored.sunHorizontalPosition, 0f)
		assertEquals(-0.14f, restored.sunVerticalOffset, 0f)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":41").replace("\"topEdgeArc\":true,", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		val applied = settings.settings.first()
		assertEquals(BackdropScene.VILLAGE, applied.backdropScene)
		assertEquals(CelestialPath.ARC, applied.celestialPath)
	}

	@Test
	fun `solar adjustments reset independently and survive a preset round trip`() = runTest {
		val store = dataStore()
		val settings = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val original = settings.settings.first()
		settings.update(settingsMutationsBetween(original, original.copy(sunriseOffsetMinutes = -30, sunsetOffsetMinutes = 45)))

		val adjusted = SettingsRepository(store).settings.first()
		assertEquals(-30, adjusted.sunriseOffsetMinutes)
		assertEquals(45, adjusted.sunsetOffsetMinutes)
		assertTrue(presets.create("Longer days", adjusted.toAppearancePresetSnapshot()).isSuccess)

		settings.update(listOf(SettingsMutation.SunriseOffsetMinutes(0)))
		assertEquals(0, settings.settings.first().sunriseOffsetMinutes)
		assertEquals(45, settings.settings.first().sunsetOffsetMinutes)

		settings.update(settingsMutationsBetween(original, original.copy(sunriseOffsetMinutes = -777, sunsetOffsetMinutes = 13)))
		assertEquals(-120, settings.settings.first().sunriseOffsetMinutes)
		assertEquals(15, settings.settings.first().sunsetOffsetMinutes)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		assertEquals(-30, settings.settings.first().sunriseOffsetMinutes)
		assertEquals(45, settings.settings.first().sunsetOffsetMinutes)
	}

	@Test
	fun `applying a version 29 preset restores full sun opacity`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val bankKey = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val opacityKey = floatPreferencesKey("sun_opacity")
		assertTrue(presets.create("Old sky", AppSettings().toAppearancePresetSnapshot()).isSuccess)

		store.edit {
			it[bankKey] = it[bankKey]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":29")
				.replace(",\"sunOpacity\":1.0", "")
			it[opacityKey] = 0.35f
		}

		val legacy = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)

		assertEquals(1f, store.data.first()[opacityKey] ?: -1f, 0.0001f)
	}

	@Test
	fun `reapplying a saved appearance restores the selected sun opacity`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val original = repository.settings.first()
		repository.update(settingsMutationsBetween(original, original.copy(sunOpacity = 0.35f)))

		val dimmed = SettingsRepository(store).settings.first()
		assertEquals(0.35f, dimmed.sunOpacity, 0.0001f)
		assertTrue(presets.create("Soft sun", dimmed.toAppearancePresetSnapshot()).isSuccess)

		repository.update(listOf(SettingsMutation.SunOpacity(1f)))
		val restored = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(restored.snapshot)

		assertEquals(0.35f, repository.settings.first().sunOpacity, 0.0001f)
	}

	@Test
	fun `soft yellow survives preset application and leaves legacy golden intact`() = runTest {
		val softYellow = SunColorPreset.SOFT_YELLOW

		val store = dataStore()
		val settings = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		assertTrue(presets.create("Golden", AppSettings(sunColorPreset = SunColorPreset.GOLDEN).toAppearancePresetSnapshot()).isSuccess)

		store.edit { it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":27") }
		val initial = settings.settings.first()
		settings.update(settingsMutationsBetween(initial, initial.copy(sunColorPreset = softYellow)))
		val persisted = SettingsRepository(store).settings.first()
		assertEquals(softYellow, persisted.sunColorPreset)

		assertTrue(presets.create("Soft yellow", persisted.toAppearancePresetSnapshot()).isSuccess)

		val bank = Json.parseToJsonElement(store.data.first()[key]!!).jsonObject
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, bank.getValue("schemaVersion").jsonPrimitive.int)

		val reopened = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.associateBy { it.name }
		settings.applyAppearancePreset(reopened.getValue("Golden").snapshot)
		assertEquals(SunColorPreset.GOLDEN, settings.settings.first().sunColorPreset)

		settings.applyAppearancePreset(reopened.getValue("Soft yellow").snapshot)
		assertEquals(softYellow, settings.settings.first().sunColorPreset)
	}

	@Test
	fun `reapplying edge rays restores the style without losing the other solar preferences`() = runTest {
		val store = dataStore()
		val settings = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val edge = AppSettings(sunStyle = SunStyle.EDGE_RAYS, sunHorizontalPosition = 0.25f, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO, lensFlareEnabled = true)
		assertTrue(presets.create("Edge rays", edge.toAppearancePresetSnapshot()).isSuccess)

		val reopened = AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready
		settings.applyAppearancePreset(reopened.presets.single().snapshot)
		val restored = SettingsRepository(store).settings.first()

		assertEquals(SunStyle.EDGE_RAYS, restored.sunStyle)
		assertEquals(0.25f, restored.sunHorizontalPosition, 0.0001f)
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, restored.sunbeamMode)
		assertTrue(restored.lensFlareEnabled)
	}

	@Test
	fun `version 31 soft glow presets restore automatic solar times without losing separate solar controls`() = runTest {
		val store = dataStore()
		val settings = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val bankKey = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val source = AppSettings(sunStyle = SunStyle.SOFT_GLOW, sunHorizontalPosition = 0.25f, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO, lensFlareEnabled = false, rainbowSizeScale = 1.3f)
		assertTrue(presets.create("Soft glow", source.toAppearancePresetSnapshot()).isSuccess)

		store.edit {
			it[bankKey] = it[bankKey]!!
				.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":31")
				.replace(",\"sunriseOffsetMinutes\":0", "")
				.replace(",\"sunsetOffsetMinutes\":0", "")
		}

		settings.save(AppSettings(sunriseOffsetMinutes = 60, sunsetOffsetMinutes = -20))
		val bank = AppearancePresetRepository(store).state.first()
		assertTrue("A version 31 bank must be readable", bank is AppearancePresetStorageState.Ready)

		settings.applyAppearancePreset((bank as AppearancePresetStorageState.Ready).presets.single().snapshot)
		val restored = SettingsRepository(store).settings.first()
		assertEquals(0, restored.sunriseOffsetMinutes)
		assertEquals(0, restored.sunsetOffsetMinutes)
		assertEquals(SunStyle.SOFT_GLOW, restored.sunStyle)
		assertEquals(0.25f, restored.sunHorizontalPosition, 0.0001f)
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, restored.sunbeamMode)
		assertFalse(restored.lensFlareEnabled)
		assertEquals(1.3f, restored.rainbowSizeScale, 0.0001f)
	}

	@Test
	fun `a version twenty six preset resets trails only to classic`() = runTest {
		val store = dataStore()
		val bankKey = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val styleKey = stringPreferencesKey("contrail_style")
		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Old sky", AppSettings().toAppearancePresetSnapshot()).isSuccess)

		store.edit {
			it[bankKey] = it[bankKey]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":26")
				.replace(",\"contrailStyle\":\"CLASSIC\"", "")

			it[styleKey] = "TRAILS_ONLY"
		}

		val legacy = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		SettingsRepository(store).applyAppearancePreset(legacy.snapshot)

		assertEquals("CLASSIC", store.data.first()[styleKey])
	}

	@Test
	fun `applying a pre-position preset restores the original framing`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Raised", AppSettings(sceneryVerticalOffset = 0.12f).toAppearancePresetSnapshot()).isSuccess)

		suspend fun restore() {
			val preset = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
			repository.applyAppearancePreset(preset.snapshot)
		}

		restore()
		assertEquals(0.12f, repository.settings.first().sceneryVerticalOffset)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":43")
				.replace(",\"sceneryVerticalOffset\":0.12", "")
		}

		restore()
		assertEquals(0f, repository.settings.first().sceneryVerticalOffset)
	}

	@Test
	fun `ground haze intensity survives preset round trips and defaults in older presets`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val original = AppSettings(groundHazeEnabled = false, groundHazeIntensityScale = 1.5f)
		assertTrue(presets.create("Haze", original.toAppearancePresetSnapshot()).isSuccess)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(saved.snapshot)
		val restored = SettingsRepository(store).settings.first()
		assertFalse(restored.groundHazeEnabled)
		assertEquals(1.5f, restored.groundHazeIntensityScale)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":39")
				.replace(",\"groundHazeIntensityScale\":1.5", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(legacy.snapshot)
		assertEquals(1f, SettingsRepository(store).settings.first().groundHazeIntensityScale)
	}

	@Test
	fun `ground haze preset intensity is normalized when saved and applied`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val repository = SettingsRepository(store)
		assertTrue(presets.create("Strong haze", AppSettings(groundHazeIntensityScale = 3f).toAppearancePresetSnapshot()).isSuccess)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(saved.snapshot)
		assertEquals(2f, repository.settings.first().groundHazeIntensityScale)

		repository.applyAppearancePreset(saved.snapshot.copy(groundHazeIntensityScale = Float.NaN))
		assertEquals(1f, repository.settings.first().groundHazeIntensityScale)
	}

	@Test
	fun `grass presets restore all scales and older banks reset only missing fields`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val meadow = AppSettings(grassEnabled = true, grassHeightScale = 1.3f, grassDensityScale = 0.4f, grassMovementScale = 0.7f, backdropScene = BackdropScene.LONE_TREE)
		assertTrue(presets.create("Meadow", meadow.toAppearancePresetSnapshot()).isSuccess)

		suspend fun applySavedPreset() {
			val bank = AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready
			repository.applyAppearancePreset(bank.presets.single().snapshot)
		}

		applySavedPreset()
		assertTrue(repository.settings.first().grassEnabled)
		assertEquals(1.3f, repository.settings.first().grassHeightScale)
		assertEquals(0.4f, repository.settings.first().grassDensityScale)
		assertEquals(0.7f, repository.settings.first().grassMovementScale)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":36")
				.replace(",\"grassMovementScale\":0.7", "")
		}

		applySavedPreset()
		assertEquals(0.5f, repository.settings.first().grassMovementScale)
		assertEquals(1.3f, repository.settings.first().grassHeightScale)

		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":36", "\"schemaVersion\":33")
				.replace(",\"grassHeightScale\":1.3", "")
				.replace(",\"grassDensityScale\":0.4", "")
		}

		applySavedPreset()
		assertTrue(repository.settings.first().grassEnabled)
		assertEquals(1f, repository.settings.first().grassHeightScale)
		assertEquals(1f, repository.settings.first().grassDensityScale)

		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":33", "\"schemaVersion\":32")
				.replace(",\"grassEnabled\":true", "")
		}

		applySavedPreset()
		assertFalse(repository.settings.first().grassEnabled)
		assertEquals(BackdropScene.LONE_TREE, repository.settings.first().backdropScene)
	}

	@Test
	fun `older presets remove the swing but saved selections survive a change of scenery`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val original = repository.settings.first()
		assertFalse(original.woodenSwingEnabled)

		val tree = original.copy(backdropScene = BackdropScene.LONE_TREE, woodenSwingEnabled = true)
		repository.update(settingsMutationsBetween(original, tree))
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.NONE)))
		val hidden = SettingsRepository(store).settings.first()
		assertTrue(hidden.woodenSwingEnabled)

		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Swing", hidden.toAppearancePresetSnapshot()).isSuccess)

		repository.save(original)
		val saved = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(saved.snapshot)
		assertTrue(repository.settings.first().woodenSwingEnabled)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":35")
				.replace(",\"woodenSwingEnabled\":true", "")
		}

		val legacy = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(legacy.snapshot)
		assertFalse(repository.settings.first().woodenSwingEnabled)
	}

	@Test
	fun `older presets hide lone tree walker but saved selections survive a change of scenery`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val original = repository.settings.first()
		assertFalse(original.loneTreeWalkerEnabled)

		val loneTree = original.copy(backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true)
		repository.update(settingsMutationsBetween(original, loneTree))
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.NONE)))
		val hidden = SettingsRepository(store).settings.first()
		assertTrue(hidden.loneTreeWalkerEnabled)

		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Winter walk", hidden.toAppearancePresetSnapshot()).isSuccess)

		repository.save(original)
		val saved = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(saved.snapshot)
		assertTrue(repository.settings.first().loneTreeWalkerEnabled)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":45")
				.replace(",\"loneTreeWalkerEnabled\":true", "")
		}

		val legacy = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(legacy.snapshot)
		assertFalse(repository.settings.first().loneTreeWalkerEnabled)
	}

	@Test
	fun `older presets hide village animals but saved selections survive a change of scenery`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val original = repository.settings.first()
		assertFalse(original.villageAnimalsEnabled)

		val village = original.copy(backdropScene = BackdropScene.VILLAGE, villageAnimalsEnabled = true)
		repository.update(settingsMutationsBetween(original, village))
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.NONE)))
		val hidden = SettingsRepository(store).settings.first()
		assertTrue(hidden.villageAnimalsEnabled)

		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Village pets", hidden.toAppearancePresetSnapshot()).isSuccess)

		repository.save(original)
		val saved = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(saved.snapshot)
		assertTrue(repository.settings.first().villageAnimalsEnabled)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":42")
				.replace(",\"villageAnimalsEnabled\":true", "")
		}

		val legacy = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(legacy.snapshot)
		assertFalse(repository.settings.first().villageAnimalsEnabled)
	}

	@Test
	fun `switching scenery preserves smoke and a v25 preset switches it off`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.countrysideSmokeEnabled)

		val hills = initial.copy(backdropScene = BackdropScene.ROLLING_HILLS, countrysideSmokeEnabled = true)
		repository.update(settingsMutationsBetween(initial, hills))
		val persisted = SettingsRepository(store).settings.first()
		assertTrue(persisted.countrysideSmokeEnabled)

		repository.update(settingsMutationsBetween(persisted, persisted.copy(backdropScene = BackdropScene.PHOTO)))
		val photo = SettingsRepository(store).settings.first()
		repository.update(settingsMutationsBetween(photo, photo.copy(backdropScene = BackdropScene.LONE_TREE)))
		assertTrue(SettingsRepository(store).settings.first().countrysideSmokeEnabled)

		val presets = AppearancePresetRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		assertTrue(presets.create("Hills with smoke", hills.toAppearancePresetSnapshot()).isSuccess)
		val currentBank = store.data.first()[key]!!
		val reopened = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.save(repository.settings.first().copy(countrysideSmokeEnabled = false))
		repository.applyAppearancePreset(reopened.snapshot)
		assertTrue(repository.settings.first().countrysideSmokeEnabled)

		store.edit {
			it[key] = currentBank.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":25")
				.replace(",\"countrysideSmokeEnabled\":true", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(legacy.snapshot)
		assertFalse(repository.settings.first().countrysideSmokeEnabled)
	}

	@Test
	fun `opted in butterflies survive reopening and an older preset switches them off`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.butterfliesEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(butterfliesEnabled = true)))
		assertTrue(SettingsRepository(store).settings.first().butterfliesEnabled)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Old sky", initial.toAppearancePresetSnapshot()).isSuccess)

		val raw = store.data.first()[key]!!
		store.edit { it[key] = raw.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":23").replace("\"butterfliesEnabled\":false,", "") }
		val old = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(old.snapshot)
		assertFalse(SettingsRepository(store).settings.first().butterfliesEnabled)
	}

	@Test
	fun `opted in fireflies survive reopening and an older preset switches them off`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.firefliesEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(firefliesEnabled = true)))
		val reopened = SettingsRepository(store).settings.first()
		assertTrue(reopened.firefliesEnabled)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Glowing", reopened.toAppearancePresetSnapshot()).isSuccess)
		assertTrue((presets.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot.firefliesEnabled)

		val raw = store.data.first()[key]!!
		store.edit { it[key] = raw.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":37").replace("\"firefliesEnabled\":true,", "") }
		val old = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(old.snapshot)
		assertFalse(SettingsRepository(store).settings.first().firefliesEnabled)
	}

	@Test
	fun `opted in ground haze survives reopening and an older preset switches it off`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.groundHazeEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(groundHazeEnabled = true)))
		val reopened = SettingsRepository(store).settings.first()
		assertTrue(reopened.groundHazeEnabled)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Misty", reopened.toAppearancePresetSnapshot()).isSuccess)
		assertTrue((presets.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot.groundHazeEnabled)

		val raw = store.data.first()[key]!!
		store.edit { it[key] = raw.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":38").replace("\"groundHazeEnabled\":true,", "") }
		val old = (presets.state.first() as AppearancePresetStorageState.Ready).presets.single()
		repository.applyAppearancePreset(old.snapshot)
		assertFalse(SettingsRepository(store).settings.first().groundHazeEnabled)
	}

	@Test
	fun `create rename replace delete and reopen preserve stable identity`() = runTest {
		val dataStore = dataStore()
		val repository = AppearancePresetRepository(dataStore)
		val firstSnapshot = AppSettings(backdropScene = BackdropScene.BEACH, sunbeamMode = SunbeamMode.OFF).toAppearancePresetSnapshot()
		val secondSnapshot = AppSettings(backdropScene = BackdropScene.MOUNTAINS, skyColorPreset = SkyColorPreset.PASTEL, glassDropletsEnabled = true, distantAircraftEnabled = false, butterfliesEnabled = true, sunStyle = SunStyle.RADIANT, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO, rainbowSizeScale = 1.35f).toAppearancePresetSnapshot()

		assertTrue(repository.create("Coast", firstSnapshot).isSuccess)

		val created = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(firstSnapshot, created.snapshot)
		assertTrue(repository.rename(created.id, "Evening coast").isSuccess)
		assertTrue(repository.replace(created.id, "Evening coast", secondSnapshot).isSuccess)

		val reopened = AppearancePresetRepository(dataStore)
		val replaced = (reopened.state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(created.id, replaced.id)
		assertEquals("Evening coast", replaced.name)
		assertEquals(secondSnapshot, replaced.snapshot)
		assertTrue(replaced.snapshot.glassDropletsEnabled)
		assertFalse(replaced.snapshot.distantAircraftEnabled)
		val settings = SettingsRepository(dataStore)
		settings.applyAppearancePreset(replaced.snapshot)
		assertTrue(settings.settings.first().butterfliesEnabled)
		assertEquals(1.35f, replaced.snapshot.rainbowSizeScale, 0.0001f)

		assertTrue(reopened.delete(created.id).isSuccess)
		assertTrue((reopened.state.first() as AppearancePresetStorageState.Ready).presets.isEmpty())
	}

	@Test
	fun `lake preset survives reopening and application`() = runTest {
		val dataStore = dataStore()
		val presets = AppearancePresetRepository(dataStore)
		assertTrue(presets.create("Lake", AppSettings(backdropScene = BackdropScene.LAKE).toAppearancePresetSnapshot()).isSuccess)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val raw = dataStore.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val snapshot = (AppearancePresetRepository(dataStore).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(BackdropScene.LAKE, snapshot.backdropScene)

		val settings = SettingsRepository(dataStore)
		settings.applyAppearancePreset(snapshot)
		assertEquals(BackdropScene.LAKE, SettingsRepository(dataStore).settings.first().backdropScene)
	}

	@Test
	fun `rolling hills preset survives reopening and application`() = runTest {
		val dataStore = dataStore()
		val presets = AppearancePresetRepository(dataStore)
		assertTrue(presets.create("Hills", AppSettings(backdropScene = BackdropScene.ROLLING_HILLS).toAppearancePresetSnapshot()).isSuccess)

		val raw = dataStore.data.first()[stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val snapshot = (AppearancePresetRepository(dataStore).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(BackdropScene.ROLLING_HILLS, snapshot.backdropScene)

		val settings = SettingsRepository(dataStore)
		settings.applyAppearancePreset(snapshot)
		assertEquals(BackdropScene.ROLLING_HILLS, SettingsRepository(dataStore).settings.first().backdropScene)
	}

	@Test
	fun `version twenty four bank upgrades while lone tree presets round trip and switch`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val oldSettings = AppSettings(backdropScene = BackdropScene.TREESCAPE, butterfliesEnabled = true, treesEnabled = true, treeStyle = TreeStyle.BROADLEAF, treeSeason = TreeSeason.AUTUMN)
		assertTrue(presets.create("Old", oldSettings.toAppearancePresetSnapshot()).isSuccess)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit { it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":24") }

		val old = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(oldSettings.toAppearancePresetSnapshot(), old.snapshot)
		val loneSettings = oldSettings.copy(backdropScene = BackdropScene.LONE_TREE, butterfliesEnabled = false, treeSeason = TreeSeason.WINTER)
		assertTrue(presets.create("Lone", loneSettings.toAppearancePresetSnapshot()).isSuccess)
		val raw = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val reopened = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets
		val settings = SettingsRepository(store)
		settings.applyAppearancePreset(reopened.single { it.name == "Lone" }.snapshot)
		val lone = SettingsRepository(store).settings.first()
		assertEquals(BackdropScene.LONE_TREE, lone.backdropScene)
		assertEquals(TreeSeason.WINTER, lone.treeSeason)
		assertTrue(lone.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, lone.treeStyle)
		assertFalse(lone.butterfliesEnabled)
		settings.applyAppearancePreset(reopened.single { it.name == "Old" }.snapshot)
		val restored = SettingsRepository(store).settings.first()
		assertEquals(BackdropScene.TREESCAPE, restored.backdropScene)
		assertEquals(TreeSeason.AUTUMN, restored.treeSeason)
		assertTrue(restored.butterfliesEnabled)
		assertTrue(restored.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, restored.treeStyle)
	}

	@Test
	fun `version forty bank upgrades while village presets round trip and preserve optional trees`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val existing = AppSettings(backdropScene = BackdropScene.LONE_TREE, treesEnabled = true, treeStyle = TreeStyle.EVERGREEN, treeSeason = TreeSeason.AUTUMN)
		assertTrue(presets.create("Existing", existing.toAppearancePresetSnapshot()).isSuccess)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		store.edit { it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":40") }

		val villageSettings = existing.copy(backdropScene = BackdropScene.VILLAGE, treeSeason = TreeSeason.WINTER, grassEnabled = true)
		assertTrue(presets.create("Village", villageSettings.toAppearancePresetSnapshot()).isSuccess)

		val raw = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val reopened = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets
		val settings = SettingsRepository(store)
		settings.applyAppearancePreset(reopened.single { it.name == "Village" }.snapshot)

		val applied = SettingsRepository(store).settings.first()
		assertEquals(BackdropScene.VILLAGE, applied.backdropScene)
		assertEquals(TreeSeason.WINTER, applied.treeSeason)
		assertTrue(applied.treesEnabled)
		assertTrue(applied.grassEnabled)
	}

	@Test
	fun `version twenty beach preset remains readable and is upgraded on write`() = runTest {
		val dataStore = dataStore()
		val repository = AppearancePresetRepository(dataStore)
		assertTrue(repository.create("Beach", AppSettings(backdropScene = BackdropScene.BEACH).toAppearancePresetSnapshot()).isSuccess)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		dataStore.edit { preferences ->
			preferences[key] = preferences[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":20")
		}

		val beach = (AppearancePresetRepository(dataStore).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(BackdropScene.BEACH, beach.snapshot.backdropScene)
		assertTrue(repository.rename(beach.id, "Coast").isSuccess)
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(dataStore.data.first()[key]!!).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
	}

	@Test
	fun `version twenty two lake preset remains readable and is upgraded on write`() = runTest {
		val dataStore = dataStore()
		val repository = AppearancePresetRepository(dataStore)
		assertTrue(repository.create("Lake", AppSettings(backdropScene = BackdropScene.LAKE).toAppearancePresetSnapshot()).isSuccess)

		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		dataStore.edit { preferences ->
			preferences[key] = preferences[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":22")
		}

		val lake = (AppearancePresetRepository(dataStore).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(BackdropScene.LAKE, lake.snapshot.backdropScene)
		assertTrue(repository.rename(lake.id, "Lakeside").isSuccess)
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(dataStore.data.first()[key]!!).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
	}

	@Test
	fun `versions one and two presets migrate aircraft to enabled`() = runTest {
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val versionOneDataStore = dataStore("preset-settings-v1.preferences_pb")
		val versionOneRaw = """{"schemaVersion":1,"presets":[{"id":"legacy-1","name":"Legacy 1","snapshot":{"backdropScene":"NONE","showWeatherLabel":false,"showLocationLabel":false,"precipitationIntensityScale":1.0,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","lensFlareEnabled":true,"lensFlareMotionEnabled":false}}]}"""
		versionOneDataStore.edit { preferences ->
			preferences[key] = versionOneRaw
		}

		val versionOneSnapshot = (AppearancePresetRepository(versionOneDataStore).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertTrue(versionOneSnapshot.distantAircraftEnabled)
		assertFalse(versionOneSnapshot.butterfliesEnabled)
		assertFalse(versionOneSnapshot.glassDropletsEnabled)
		assertFalse(versionOneSnapshot.treesEnabled)
		assertEquals(SunStyle.CLASSIC, versionOneSnapshot.sunStyle)
		assertEquals(0.09f, versionOneSnapshot.labelVerticalPosition, 0.0001f)
		assertEquals(0f, versionOneSnapshot.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, versionOneSnapshot.statusBarShadeStrength, 0.0001f)

		val versionTwoDataStore = dataStore("preset-settings-v2.preferences_pb")
		val versionTwoRaw = """{"schemaVersion":2,"presets":[{"id":"legacy-2","name":"Legacy 2","snapshot":{"backdropScene":"NONE","showWeatherLabel":false,"showLocationLabel":false,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","lensFlareEnabled":true,"lensFlareMotionEnabled":false}}]}"""
		versionTwoDataStore.edit { preferences ->
			preferences[key] = versionTwoRaw
		}

		val versionTwoSnapshot = (AppearancePresetRepository(versionTwoDataStore).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertTrue(versionTwoSnapshot.distantAircraftEnabled)
		assertTrue(versionTwoSnapshot.glassDropletsEnabled)
		assertFalse(versionTwoSnapshot.treesEnabled)
		assertEquals(SunStyle.CLASSIC, versionTwoSnapshot.sunStyle)
		assertEquals(0.09f, versionTwoSnapshot.labelVerticalPosition, 0.0001f)
		assertEquals(0f, versionTwoSnapshot.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, versionTwoSnapshot.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `version three presets missing trees field default trees to disabled`() = runTest {
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val legacyV3DataStore = dataStore("preset-settings-v3-legacy.preferences_pb")
		val legacyV3Raw = """{"schemaVersion":3,"presets":[{"id":"legacy-3","name":"Legacy 3","snapshot":{"backdropScene":"NONE","showWeatherLabel":false,"showLocationLabel":false,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true}}]}"""
		legacyV3DataStore.edit { preferences ->
			preferences[key] = legacyV3Raw
		}

		val legacyV3Snapshot = (AppearancePresetRepository(legacyV3DataStore).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertFalse(legacyV3Snapshot.treesEnabled)
		assertTrue(legacyV3Snapshot.distantAircraftEnabled)
		assertTrue(legacyV3Snapshot.glassDropletsEnabled)
		assertEquals(SunStyle.CLASSIC, legacyV3Snapshot.sunStyle)
		assertEquals(0.09f, legacyV3Snapshot.labelVerticalPosition, 0.0001f)
		assertEquals(0f, legacyV3Snapshot.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, legacyV3Snapshot.statusBarShadeStrength, 0.0001f)
		assertEquals(legacyV3Raw, legacyV3DataStore.data.first()[key])

		val repository = AppearancePresetRepository(legacyV3DataStore)
		assertTrue(repository.rename("legacy-3", "Legacy forest").isSuccess)

		val rewritten = legacyV3DataStore.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(rewritten).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val migrated = (AppearancePresetRepository(legacyV3DataStore).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertFalse(migrated.snapshot.treesEnabled)
		assertTrue(migrated.snapshot.glassDropletsEnabled)
		assertTrue(migrated.snapshot.distantAircraftEnabled)
	}

	@Test
	fun `version four presets retain their appearance and migrate sun style to classic`() = runTest {
		val store = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val raw = """{"schemaVersion":4,"presets":[{"id":"legacy-4","name":"Legacy 4","snapshot":{"backdropScene":"NONE","showWeatherLabel":false,"showLocationLabel":false,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":false,"treesEnabled":true}}]}"""
		store.edit { it[key] = raw }

		val repository = AppearancePresetRepository(store)
		val snapshot = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(SunStyle.CLASSIC, snapshot.sunStyle)
		assertEquals(0.09f, snapshot.labelVerticalPosition, 0.0001f)
		assertTrue(snapshot.treesEnabled)
		assertFalse(snapshot.distantAircraftEnabled)
		assertEquals(raw, store.data.first()[key])
		assertTrue(repository.rename("legacy-4", "Migrated").isSuccess)
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(store.data.first()[key]!!).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
		assertEquals(snapshot, (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot)
	}

	@Test
	fun `new preset schema preserves tree and aircraft choices while excluding older writers`() = runTest {
		val dataStore = dataStore()
		val repository = AppearancePresetRepository(dataStore)
		val snapshot = AppSettings(treesEnabled = true, distantAircraftEnabled = false, sunStyle = SunStyle.STARBURST).toAppearancePresetSnapshot()
		assertTrue(repository.create("No aircraft", snapshot).isSuccess)

		val reopened = AppearancePresetRepository(dataStore)
		val restored = (reopened.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertFalse(restored.distantAircraftEnabled)
		assertTrue(restored.treesEnabled)
		assertEquals(SunStyle.STARBURST, restored.sunStyle)
		assertEquals(0.09f, restored.labelVerticalPosition, 0.0001f)

		val raw = dataStore.data.first()[stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
	}

	@Test
	fun `version eight presets missing readability overlay fields default them to off`() = runTest {
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val store = dataStore("preset-settings-v8.preferences_pb")
		val raw = """{"schemaVersion":8,"presets":[{"id":"legacy-8","name":"Legacy 8","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"treesEnabled":false,"labelVerticalPosition":0.35}}]}"""
		store.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(store)
		val snapshot = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(0f, snapshot.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, snapshot.statusBarShadeStrength, 0.0001f)
		assertEquals(0.35f, snapshot.labelVerticalPosition, 0.0001f)
		assertEquals(raw, store.data.first()[key])

		assertTrue(repository.rename("legacy-8", "Migrated 8").isSuccess)

		val rewritten = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(rewritten).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val migrated = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(0f, migrated.snapshot.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, migrated.snapshot.statusBarShadeStrength, 0.0001f)
		assertEquals(0.35f, migrated.snapshot.labelVerticalPosition, 0.0001f)
	}

	@Test
	fun `version nine presets missing bird behavior fields default them to small and natural`() = runTest {
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val store = dataStore("preset-settings-v9.preferences_pb")
		val raw = """{"schemaVersion":9,"presets":[{"id":"legacy-9","name":"Legacy 9","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"treesEnabled":false,"labelVerticalPosition":0.35,"wallpaperDimmingStrength":0.1,"statusBarShadeStrength":0.2}}]}"""
		store.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(store)
		val snapshot = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(BirdFlockSize.SMALL, snapshot.birdFlockSize)
		assertEquals(BirdAppearanceInterval.NATURAL, snapshot.birdAppearanceInterval)
		assertEquals(raw, store.data.first()[key])

		assertTrue(repository.rename("legacy-9", "Migrated 9").isSuccess)

		val rewritten = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(rewritten).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val migrated = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(BirdFlockSize.SMALL, migrated.snapshot.birdFlockSize)
		assertEquals(BirdAppearanceInterval.NATURAL, migrated.snapshot.birdAppearanceInterval)
	}

	@Test
	fun `version ten presets missing sunbeam mode default to through clouds`() = runTest {
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val store = dataStore("preset-settings-v10.preferences_pb")
		val raw = """{"schemaVersion":10,"presets":[{"id":"legacy-10","name":"Legacy 10","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"treesEnabled":false,"birdFlockSize":"SMALL","birdAppearanceInterval":"NATURAL","labelVerticalPosition":0.35,"wallpaperDimmingStrength":0.1,"statusBarShadeStrength":0.2}}]}"""
		store.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(store)
		val snapshot = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(SunbeamMode.THROUGH_CLOUDS, snapshot.sunbeamMode)
		assertEquals(raw, store.data.first()[key])
		assertTrue(repository.rename("legacy-10", "Migrated 10").isSuccess)

		val rewritten = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(rewritten).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val migrated = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(SunbeamMode.THROUGH_CLOUDS, migrated.snapshot.sunbeamMode)
	}

	@Test
	fun `presets containing invalid bird behavior enum values make storage unreadable`() = runTest {
		val dataStore = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		dataStore.edit { preferences ->
			preferences[key] = """{"schemaVersion":10,"presets":[{"id":"bad-enum","name":"Bad Enum","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"treesEnabled":false,"birdFlockSize":"MASSIVE","birdAppearanceInterval":"NATURAL","labelVerticalPosition":0.09,"wallpaperDimmingStrength":0.0,"statusBarShadeStrength":0.0}}]}"""
		}

		val repository = AppearancePresetRepository(dataStore)

		assertEquals(
			AppearancePresetStorageState.Unreadable(AppearancePresetUnreadableReason.Malformed),
			repository.state.first()
		)
	}

	@Test
	fun `duplicate names are rejected case-insensitively`() = runTest {
		val repository = AppearancePresetRepository(dataStore())
		val snapshot = AppSettings().toAppearancePresetSnapshot()

		assertTrue(repository.create("Storm", snapshot).isSuccess)
		assertTrue(repository.create("storm", snapshot).isFailure)
	}

	@Test
	fun `unicode-equivalent names are rejected without corrupting the preset bank`() = runTest {
		val repository = AppearancePresetRepository(dataStore())
		val snapshot = AppSettings().toAppearancePresetSnapshot()

		assertTrue(repository.create("İstanbul", snapshot).isSuccess)
		assertTrue(repository.create("i\u0307stanbul", snapshot).isFailure)

		val state = repository.state.first()
		assertTrue(state is AppearancePresetStorageState.Ready)
		assertEquals(listOf("İstanbul"), (state as AppearancePresetStorageState.Ready).presets.map { it.name })
	}

	@Test
	fun `malformed storage is reported and mutations leave the bytes untouched`() = runTest {
		val dataStore = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		dataStore.edit { preferences ->
			preferences[key] = "{ definitely-not-json"
		}

		val repository = AppearancePresetRepository(dataStore)
		val before = dataStore.data.first()[key]

		assertTrue(repository.state.first() is AppearancePresetStorageState.Unreadable)
		assertTrue(repository.create("Safe", AppSettings().toAppearancePresetSnapshot()).isFailure)
		assertEquals(before, dataStore.data.first()[key])
	}

	@Test
	fun `unsupported newer schema is reported and mutations leave the bytes untouched`() = runTest {
		val dataStore = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val raw = """{"schemaVersion":999,"presets":[]}"""
		dataStore.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(dataStore)
		val state = repository.state.first()

		assertEquals(
			AppearancePresetStorageState.Unreadable(AppearancePresetUnreadableReason.UnsupportedVersion(999)),
			state
		)

		assertTrue(repository.delete("anything").isFailure)
		assertEquals(raw, dataStore.data.first()[key])
	}

	@Test
	fun `missing current-schema snapshot fields make storage unreadable`() = runTest {
		val dataStore = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		dataStore.edit { preferences ->
			preferences[key] = """{"schemaVersion":$APPEARANCE_PRESET_SCHEMA_VERSION,"presets":[{"id":"id","name":"Broken","snapshot":{}}]}"""
		}

		val repository = AppearancePresetRepository(dataStore)

		assertEquals(
			AppearancePresetStorageState.Unreadable(AppearancePresetUnreadableReason.Malformed),
			repository.state.first()
		)
	}

	@Test
	fun `version twelve presets missing tree style default to evergreen and retain trees enabled`() = runTest {
		val store = dataStore("preset-settings-v12.preferences_pb")
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val raw = """{"schemaVersion":12,"presets":[{"id":"legacy-12","name":"Legacy 12","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"moonSizeScale":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","sunbeamMode":"THROUGH_CLOUDS","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"birdFlockSize":"SMALL","birdAppearanceInterval":"NATURAL","treesEnabled":true,"labelVerticalPosition":0.09,"wallpaperDimmingStrength":0.0,"statusBarShadeStrength":0.0}}]}"""
		store.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(store)
		val snapshot = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(TreeStyle.EVERGREEN, snapshot.treeStyle)
		assertTrue(snapshot.treesEnabled)

		val rewritten = store.data.first()[key]!!
		assertEquals(raw, rewritten)

		assertTrue(repository.rename("legacy-12", "Migrated 12").isSuccess)

		val updatedRaw = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(updatedRaw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val migrated = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(TreeStyle.EVERGREEN, migrated.snapshot.treeStyle)
		assertTrue(migrated.snapshot.treesEnabled)
	}

	@Test
	fun `broadleaf tree style presets roundtrip through save and reload without losing style when trees disabled`() = runTest {
		val store = dataStore("preset-settings-broadleaf-disabled.preferences_pb")
		val repository = AppearancePresetRepository(store)
		val snapshot = AppSettings(treesEnabled = false, treeStyle = TreeStyle.BROADLEAF).toAppearancePresetSnapshot()
		assertTrue(repository.create("Disabled broadleaf", snapshot).isSuccess)

		val reopened = AppearancePresetRepository(store)
		val restored = (reopened.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertFalse(restored.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, restored.treeStyle)

		val raw = store.data.first()[stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
	}

	@Test
	fun `presets containing invalid tree style enum values make storage unreadable and mutations leave bytes untouched`() = runTest {
		val dataStore = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val raw = """{"schemaVersion":$APPEARANCE_PRESET_SCHEMA_VERSION,"presets":[{"id":"bad-tree-enum","name":"Bad Tree Enum","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"moonSizeScale":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","sunbeamMode":"THROUGH_CLOUDS","lensFlareEnabled":true,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"birdFlockSize":"SMALL","birdAppearanceInterval":"NATURAL","treesEnabled":false,"treeStyle":"BONSAI","labelVerticalPosition":0.09,"wallpaperDimmingStrength":0.0,"statusBarShadeStrength":0.0}}]}"""
		dataStore.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(dataStore)

		assertEquals(
			AppearancePresetStorageState.Unreadable(AppearancePresetUnreadableReason.Malformed),
			repository.state.first()
		)

		assertTrue(repository.create("Ignored", AppSettings().toAppearancePresetSnapshot()).isFailure)
		assertEquals(raw, dataStore.data.first()[key])
	}

	@Test
	fun `version sixteen presets missing seasonal celebrations default to true and retain all other fields`() = runTest {
		val store = dataStore("preset-settings-v16.preferences_pb")
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val raw = """{"schemaVersion":16,"presets":[{"id":"legacy-16","name":"Legacy 16","snapshot":{"backdropScene":"NONE","showWeatherLabel":true,"showLocationLabel":true,"precipitationIntensityScale":1.0,"glassDropletsEnabled":true,"windIntensityScale":1.0,"cloudIntensityScale":1.0,"cloudSizeScale":1.0,"cloudCountScale":1.0,"cloudContrastScale":1.0,"skyBrightnessScale":1.0,"nightBrightnessScale":1.0,"skySaturationScale":1.0,"skyColorPreset":"NATURAL","sunVisible":true,"moonVisible":true,"sunSizeScale":1.0,"sunHorizontalPosition":0.72,"moonSizeScale":1.0,"moonOpacity":1.0,"sunColorPreset":"NATURAL","sunStyle":"CLASSIC","sunbeamMode":"THROUGH_CLOUDS","lensFlareEnabled":true,"rainbowSizeScale":1.0,"lensFlareMotionEnabled":false,"distantAircraftEnabled":true,"birdFlockSize":"SMALL","birdAppearanceInterval":"NATURAL","treesEnabled":false,"treeStyle":"EVERGREEN","labelVerticalPosition":0.09,"wallpaperDimmingStrength":0.0,"statusBarShadeStrength":0.0}}]}"""
		store.edit { preferences ->
			preferences[key] = raw
		}

		val repository = AppearancePresetRepository(store)
		val snapshot = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertTrue(snapshot.seasonalCelebrationsEnabled)
		assertTrue(snapshot.distantAircraftEnabled)

		val rewritten = store.data.first()[key]!!
		assertEquals(raw, rewritten)
		assertTrue(repository.rename("legacy-16", "Migrated 16").isSuccess)

		val updatedRaw = store.data.first()[key]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(updatedRaw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val migrated = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertTrue(migrated.snapshot.seasonalCelebrationsEnabled)
	}

	@Test
	fun `seasonal celebrations disabled presets roundtrip through save and reload without losing preference`() = runTest {
		val store = dataStore("preset-settings-seasonal-disabled.preferences_pb")
		val repository = AppearancePresetRepository(store)
		val snapshot = AppSettings(seasonalCelebrationsEnabled = false).toAppearancePresetSnapshot()
		assertTrue(repository.create("Disabled celebrations", snapshot).isSuccess)

		val reopened = AppearancePresetRepository(store)
		val restored = (reopened.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertFalse(restored.seasonalCelebrationsEnabled)

		val raw = store.data.first()[stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)]!!
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(raw).jsonObject.getValue("schemaVersion").jsonPrimitive.int)
	}

	@Test
	fun legacyCloudSizeNormalizesOnReadWithoutRewritingThePresetBank() = runTest {
		val store = dataStore("preset-cloud-size-legacy.preferences_pb")
		val repository = AppearancePresetRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val snapshot = AppSettings(cloudSizeScale = 1f, cloudCountScale = 1.7f).toAppearancePresetSnapshot()
		assertTrue(repository.create("Legacy cloud", snapshot).isSuccess)

		val original = store.data.first()[key]!!
		val legacy = original.replace("\"cloudSizeScale\":1.0", "\"cloudSizeScale\":2.0")
		assertTrue(legacy != original)

		store.edit { it[key] = legacy }

		val restored = (repository.state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(1.5f, restored.snapshot.cloudSizeScale, 0f)
		assertEquals(1.7f, restored.snapshot.cloudCountScale, 0f)
		assertEquals(legacy, store.data.first()[key])
		assertTrue(repository.rename(restored.id, "Updated cloud").isSuccess)

		val rewritten = store.data.first()[key]!!
		assertEquals(1.5f, storedCloudSize(rewritten), 0f)
		assertEquals(1.5f, (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot.cloudSizeScale, 0f)
	}

	@Test
	fun directPresetWritesNormalizeLegacyAndNonFiniteCloudSizes() = runTest {
		for ((index, value) in listOf(2f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).withIndex()) {
			val store = dataStore("preset-cloud-size-write-$index.preferences_pb")
			val repository = AppearancePresetRepository(store)
			val rawSnapshot = AppSettings().toAppearancePresetSnapshot().copy(cloudSizeScale = value)
			assertTrue(repository.create("Cloud", rawSnapshot).isSuccess)

			val raw = store.data.first()[stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)]!!
			val expected = if (value.isFinite()) {
				1.5f
			} else {
				1f
			}

			assertEquals(expected, storedCloudSize(raw), 0f)
			assertEquals(expected, (repository.state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot.cloudSizeScale, 0f)
		}
	}

	@Test
	fun `adding misty forest upgrades a v55 bank without losing existing presets`() = runTest {
		val store = dataStore()
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val original = AppSettings(backdropScene = BackdropScene.TREESCAPE, hotAirBalloonsEnabled = true).toAppearancePresetSnapshot()
		assertTrue(AppearancePresetRepository(store).create("Original", original).isSuccess)

		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":55")
		}

		val forest = AppSettings(backdropScene = BackdropScene.MISTY_FOREST).toAppearancePresetSnapshot()
		assertTrue(AppearancePresetRepository(store).create("Forest", forest).isSuccess)

		val bank = Json.parseToJsonElement(store.data.first()[key]!!).jsonObject
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, bank.getValue("schemaVersion").jsonPrimitive.int)

		val restored = AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready
		assertEquals(mapOf("Original" to original, "Forest" to forest), restored.presets.associate { it.name to it.snapshot })
	}

	@Test
	fun `version 57 restores blinding glare and upgrades a v56 bank without losing existing presets`() = runTest {
		val store = dataStore("blinding-glare.preferences_pb")
		val settings = SettingsRepository(store)
		val presets = AppearancePresetRepository(store)
		val bankKey = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val existing = AppSettings(sunStyle = SunStyle.SOFT_GLOW).toAppearancePresetSnapshot()
		assertTrue(presets.create("Existing", existing).isSuccess)

		store.edit {
			it[bankKey] = it[bankKey]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":56")
		}

		val source = AppSettings(
			sunStyle = SunStyle.BLINDING_GLARE,
			sunHorizontalPosition = 0.30f,
			sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO,
			lensFlareEnabled = true,
			rainbowSizeScale = 1.25f
		)

		assertTrue(AppearancePresetRepository(store).create("Blinding glare", source.toAppearancePresetSnapshot()).isSuccess)

		val bankJson = Json.parseToJsonElement(store.data.first()[bankKey]!!).jsonObject
		assertEquals(57, bankJson.getValue("schemaVersion").jsonPrimitive.int)
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, bankJson.getValue("schemaVersion").jsonPrimitive.int)

		val bank = AppearancePresetRepository(store).state.first()
		assertTrue("A version 57 bank must be readable", bank is AppearancePresetStorageState.Ready)

		val saved = (bank as AppearancePresetStorageState.Ready).presets.associate { it.name to it.snapshot }
		assertEquals(existing, saved["Existing"])

		settings.applyAppearancePreset(saved.getValue("Blinding glare"))
		val restored = SettingsRepository(store).settings.first()
		assertEquals(SunStyle.BLINDING_GLARE, restored.sunStyle)
		assertEquals(0.30f, restored.sunHorizontalPosition, 0.0001f)
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, restored.sunbeamMode)
		assertTrue(restored.lensFlareEnabled)
		assertEquals(1.25f, restored.rainbowSizeScale, 0.0001f)
	}

	@Test
	fun `balloons roundtrip independently and applying a v54 preset disables them`() = runTest {
		val store = dataStore("balloons.preferences_pb")
		val repository = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val snapshot = AppSettings(hotAirBalloonsEnabled = true, distantAircraftEnabled = false).toAppearancePresetSnapshot()
		assertTrue(repository.create("Balloon ride", snapshot).isSuccess)

		suspend fun applyStoredPreset() {
			val bank = AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready
			settings.applyAppearancePreset(bank.presets.single().snapshot)
		}

		applyStoredPreset()
		assertTrue(settings.settings.first().hotAirBalloonsEnabled)
		assertFalse(settings.settings.first().distantAircraftEnabled)

		store.edit {
			it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":54")
				.replace("\"hotAirBalloonsEnabled\":true,", "")
		}

		applyStoredPreset()
		assertFalse(settings.settings.first().hotAirBalloonsEnabled)
	}

	@Test
	fun `sunlit blue pollen and golden undergrass roundtrip and older presets default new toggles off`() = runTest {
		val store = dataStore("preset-v45.preferences_pb")
		val repository = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val snapshot = AppSettings(
			skyColorPreset = SkyColorPreset.SUNLIT_BLUE,
			pollenEnabled = true,
			grassEnabled = true,
			goldenUndergrassEnabled = true
		).toAppearancePresetSnapshot()

		assertTrue(repository.create("Spring meadow", snapshot).isSuccess)

		val restored = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(restored.snapshot)
		val applied = settings.settings.first()
		assertEquals(SkyColorPreset.SUNLIT_BLUE, applied.skyColorPreset)
		assertTrue(applied.pollenEnabled)
		assertTrue(applied.goldenUndergrassEnabled)

		val raw = store.data.first()[key]!!
		store.edit {
			it[key] = raw.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":44")
				.replace("\"pollenEnabled\":true,", "")
				.replace("\"goldenUndergrassEnabled\":true,", "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		val legacyApplied = settings.settings.first()
		assertEquals(SkyColorPreset.SUNLIT_BLUE, legacyApplied.skyColorPreset)
		assertFalse(legacyApplied.pollenEnabled)
		assertFalse(legacyApplied.goldenUndergrassEnabled)
	}

	private fun storedCloudSize(raw: String) = Json.parseToJsonElement(raw).jsonObject.getValue("presets").jsonArray.single().jsonObject.getValue("snapshot").jsonObject.getValue("cloudSizeScale").jsonPrimitive.float
}
