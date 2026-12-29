package xyz.attacktive.weatherd.domain.repository

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot

class SkyGreetingVerticalPositionSettingsRepositoryTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	@Test
	fun `save mutation and stored values normalize while preserving hidden position`() = runTest {
		val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { temporaryFolder.newFile("greeting.preferences_pb") }
		val repository = SettingsRepository(store)
		assertEquals(0.2f, repository.settings.first().skyGreetingVerticalPosition, 0f)

		repository.save(AppSettings(skyGreetingsEnabled = false, skyGreetingVerticalPosition = 0.73f))
		assertEquals(0.73f, SettingsRepository(store).settings.first().skyGreetingVerticalPosition, 0f)

		repository.update(listOf(SettingsMutation.SkyGreetingVerticalPosition(2f)))
		assertEquals(1f, repository.settings.first().skyGreetingVerticalPosition, 0f)

		repository.update(listOf(SettingsMutation.SkyGreetingVerticalPosition(-1f)))
		assertEquals(0f, repository.settings.first().skyGreetingVerticalPosition, 0f)

		val mutations = settingsMutationsBetween(AppSettings(), AppSettings(skyGreetingVerticalPosition = 0.65f))
		repository.update(mutations)
		assertEquals(0.65f, repository.settings.first().skyGreetingVerticalPosition, 0f)

		for (value in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
			repository.save(AppSettings(skyGreetingVerticalPosition = value))
			assertEquals(0.2f, repository.settings.first().skyGreetingVerticalPosition, 0f)

			repository.update(listOf(SettingsMutation.SkyGreetingVerticalPosition(value)))
			assertEquals(0.2f, repository.settings.first().skyGreetingVerticalPosition, 0f)

			store.edit { it[floatPreferencesKey("sky_greeting_vertical_position")] = value }
			assertEquals(0.2f, repository.settings.first().skyGreetingVerticalPosition, 0f)
		}
	}

	@Test
	fun `preset round trip retains hidden position and version 50 defaults missing position`() = runTest {
		val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { temporaryFolder.newFile("greeting-presets.preferences_pb") }
		val presets = AppearancePresetRepository(store)
		val settings = SettingsRepository(store)
		val key = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
		assertTrue(presets.create("Greeting", AppSettings(skyGreetingsEnabled = false, skyGreetingVerticalPosition = 0.73f).toAppearancePresetSnapshot()).isSuccess)
		assertEquals(APPEARANCE_PRESET_SCHEMA_VERSION, Json.parseToJsonElement(store.data.first()[key]!!).jsonObject.getValue("schemaVersion").jsonPrimitive.int)

		val saved = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(saved.snapshot)
		assertFalse(settings.settings.first().skyGreetingsEnabled)
		assertEquals(0.73f, settings.settings.first().skyGreetingVerticalPosition, 0f)

		settings.applyAppearancePreset(saved.snapshot.copy(skyGreetingVerticalPosition = Float.NaN))
		assertEquals(0.2f, settings.settings.first().skyGreetingVerticalPosition, 0f)

		store.edit { it[key] = it[key]!!.replace("\"skyGreetingVerticalPosition\":0.73", "\"skyGreetingVerticalPosition\":2.0") }
		val outOfRange = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(outOfRange.snapshot)
		assertEquals(1f, settings.settings.first().skyGreetingVerticalPosition, 0f)

		store.edit { it[key] = it[key]!!.replace("\"schemaVersion\":$APPEARANCE_PRESET_SCHEMA_VERSION", "\"schemaVersion\":50").replace(",\"skyGreetingVerticalPosition\":2.0", "") }

		val legacy = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single()
		settings.applyAppearancePreset(legacy.snapshot)
		assertEquals(0.2f, settings.settings.first().skyGreetingVerticalPosition, 0f)
	}
}
