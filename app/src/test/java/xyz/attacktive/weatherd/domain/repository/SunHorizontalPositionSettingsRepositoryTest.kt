package xyz.attacktive.weatherd.domain.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DEFAULT_SUN_HORIZONTAL_POSITION
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot

@OptIn(ExperimentalCoroutinesApi::class)
class SunHorizontalPositionSettingsRepositoryTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	@Test
	fun verticalOffsetDiffRepairsInvalidStateWithoutEmittingEquivalentUpdates() {
		for ((raw, expected) in listOf(1f to 0.7f, -1f to -0.3f, Float.NaN to 0f, -0f to 0f)) {
			val invalid = AppSettings(sunVerticalOffset = raw)
			val normalized = invalid.copy(sunVerticalOffset = expected)
			assertEquals(listOf(SettingsMutation.SunVerticalOffset(expected)), settingsMutationsBetween(invalid, invalid))
			assertTrue(settingsMutationsBetween(normalized, invalid).isEmpty())
		}
	}

	@Test
	fun zeroHeightUsesTheSameBitsAsTheDefaultInStorageAndPresets() = runTest {
		val repository = SettingsRepository(dataStore())
		val zero = AppSettings(sunVerticalOffset = -0f)
		repository.save(zero)
		assertEquals(0f.toBits(), repository.settings.first().sunVerticalOffset.toBits())
		assertEquals(0f.toBits(), zero.toAppearancePresetSnapshot().sunVerticalOffset.toBits())
	}

	@Test
	fun verticalOffsetPersistsIndependentlyOfVisibilityAndResetsInvalidInput() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertEquals(0f, initial.sunVerticalOffset, 0f)

		repository.save(initial.copy(sunVerticalOffset = -1f))
		val raised = SettingsRepository(store).settings.first()
		assertEquals(-0.3f, raised.sunVerticalOffset, 0f)

		repository.update(settingsMutationsBetween(raised, raised.copy(sunVisible = false, sunVerticalOffset = 1f)))
		assertEquals(0.7f, repository.settings.first().sunVerticalOffset, 0f)

		repository.update(listOf(SettingsMutation.SunVerticalOffset(Float.NaN)))
		assertEquals(0f, repository.settings.first().sunVerticalOffset, 0f)
	}

	@Test
	fun verticalOffsetSurvivesPresetApplicationAndDefaultsToZeroInVersion34() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		for (offset in listOf(-0.3f, 0.7f)) {
			assertTrue(presets.create("Offset $offset", AppSettings(sunVerticalOffset = offset).toAppearancePresetSnapshot()).isSuccess)

			val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single { it.name == "Offset $offset" }
			settings.applyAppearancePreset(saved.snapshot)
			assertEquals(offset, settings.settings.first().sunVerticalOffset, 0f)
		}

		store.edit { preferences ->
			preferences[key] = preferences[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":34").replace(Regex(""""sunVerticalOffset":-?[0-9.]+,"""), "")
		}

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.first()
		settings.applyAppearancePreset(legacy.snapshot)
		assertEquals(0f, settings.settings.first().sunVerticalOffset, 0f)
	}

	private fun TestScope.dataStore(name: String = "sun-horizontal-position-settings.preferences_pb") = PreferenceDataStoreFactory.create(scope = backgroundScope) {
		temporaryFolder.newFile(name)
	}

	@Test
	fun `celestial arc defaults off and survives save mutations and reopening without changing sun position`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val original = repository.settings.first()
		assertEquals(CelestialPath.FIXED, original.celestialPath)

		repository.save(original.copy(sunHorizontalPosition = 0.25f, celestialPath = CelestialPath.ARC))
		assertEquals(CelestialPath.ARC, SettingsRepository(store).settings.first().celestialPath)

		repository.update(listOf(SettingsMutation.Path(CelestialPath.FIXED)))
		val fixed = repository.settings.first()
		assertEquals(CelestialPath.FIXED, fixed.celestialPath)
		assertEquals(0.25f, fixed.sunHorizontalPosition, 0.0001f)

		repository.update(settingsMutationsBetween(fixed, fixed.copy(celestialPath = CelestialPath.TOP_EDGE_ARC)))
		assertEquals(CelestialPath.TOP_EDGE_ARC, SettingsRepository(store).settings.first().celestialPath)
	}

	@Test
	fun `celestial arc presets round trip and old presets default off`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		assertTrue(presets.create("Arc", AppSettings(celestialPath = CelestialPath.ARC, sunHorizontalPosition = 0.25f).toAppearancePresetSnapshot()).isSuccess)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(CelestialPath.ARC, saved.snapshot.celestialPath)

		val settings = SettingsRepository(store)
		settings.applyAppearancePreset(saved.snapshot)
		assertEquals(CelestialPath.ARC, settings.settings.first().celestialPath)
		assertEquals(0.25f, settings.settings.first().sunHorizontalPosition, 0.0001f)

		val raw = store.data.first()[key]!!
		val legacy = raw.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":21").replace(Regex(""""celestialArcEnabled":true,?"""), "")
		store.edit { it[key] = legacy }

		val old = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals(CelestialPath.FIXED, old.snapshot.celestialPath)

		settings.applyAppearancePreset(old.snapshot)
		assertEquals(CelestialPath.FIXED, settings.settings.first().celestialPath)
	}

	@Test
	fun `older installs default to 0_72 and choices survive save update and reopening`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)

		assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, repository.settings.first().sunHorizontalPosition, 0.0001f)

		repository.save(AppSettings(sunHorizontalPosition = 0.3f))
		assertEquals(0.3f, SettingsRepository(store).settings.first().sunHorizontalPosition, 0.0001f)

		repository.update(listOf(SettingsMutation.SunHorizontalPosition(0.85f)))
		assertEquals(0.85f, SettingsRepository(store).settings.first().sunHorizontalPosition, 0.0001f)
	}

	@Test
	fun `invalid values normalize on write and when reading corrupt preferences`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)

		repository.save(AppSettings(sunHorizontalPosition = -0.5f))
		assertEquals(0f, repository.settings.first().sunHorizontalPosition, 0.0001f)

		repository.update(listOf(SettingsMutation.SunHorizontalPosition(1.5f)))
		assertEquals(1f, repository.settings.first().sunHorizontalPosition, 0.0001f)

		repository.update(listOf(SettingsMutation.SunHorizontalPosition(Float.NaN)))
		assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, repository.settings.first().sunHorizontalPosition, 0.0001f)

		store.edit { it[floatPreferencesKey("sun_horizontal_position")] = Float.NEGATIVE_INFINITY }

		assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, SettingsRepository(store).settings.first().sunHorizontalPosition, 0.0001f)
	}

	@Test
	fun `stale appearance updates do not roll back unrelated settings`() = runTest {
		val repository = SettingsRepository(dataStore())
		val original = repository.settings.first()

		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.BEACH)))
		repository.update(settingsMutationsBetween(original, original.copy(sunHorizontalPosition = 0.25f)))
		assertEquals(BackdropScene.BEACH, repository.settings.first().backdropScene)
		assertEquals(0.25f, repository.settings.first().sunHorizontalPosition, 0.0001f)
	}

	@Test
	fun `appearance presets retain sun horizontal position without replacing weather preferences`() = runTest {
		val store = dataStore()
		val presets = AppearancePresetRepository(store)

		assertTrue(presets.create("Custom Sun Position", AppSettings(sunHorizontalPosition = 0.15f).toAppearancePresetSnapshot()).isSuccess)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		val settings = SettingsRepository(store)

		settings.save(AppSettings(updateIntervalMinutes = 180))
		settings.applyAppearancePreset(saved.snapshot)
		assertEquals(0.15f, settings.settings.first().sunHorizontalPosition, 0.0001f)
		assertEquals(180, settings.settings.first().updateIntervalMinutes)
	}

	@Test
	fun `version fifteen appearance presets missing sun horizontal position keep the existing look`() = runTest {
		val store = dataStore("legacy-sun-horizontal-position.preferences_pb")
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		val presets = AppearancePresetRepository(store)

		assertTrue(presets.create("Previous", AppSettings().toAppearancePresetSnapshot()).isSuccess)

		val current = store.data.first()[key]!!
		val parsed = Json.parseToJsonElement(current).jsonObject
		val v15Presets = parsed["presets"]!!.toString().replace(Regex(""""sunHorizontalPosition":\s*[\d.]+,?"""), "")
		val legacy = """{"schemaVersion":15,"presets":$v15Presets}"""
		val rechecked = Json.parseToJsonElement(legacy).jsonObject["presets"]!!

		assertTrue(rechecked.toString().contains("Previous"))
		assertTrue(!rechecked.toString().contains("sunHorizontalPosition"))

		store.edit { it[key] = legacy }

		val imported = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()

		assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, imported.snapshot.sunHorizontalPosition, 0.0001f)

		val settings = SettingsRepository(store)
		settings.save(AppSettings(sunHorizontalPosition = 0.25f))
		settings.applyAppearancePreset(imported.snapshot)
		assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, settings.settings.first().sunHorizontalPosition, 0.0001f)

		assertTrue(AppearancePresetRepository(store).rename(imported.id, "Migrated").isSuccess)
		val migrated = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		assertEquals("Migrated", migrated.name)
		assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, migrated.snapshot.sunHorizontalPosition, 0.0001f)
	}
}
