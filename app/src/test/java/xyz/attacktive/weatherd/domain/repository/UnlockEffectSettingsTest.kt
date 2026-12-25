package xyz.attacktive.weatherd.domain.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.defaultAppSettings
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot

@OptIn(ExperimentalCoroutinesApi::class)
class UnlockEffectSettingsTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	private fun TestScope.dataStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = backgroundScope) {
		temporaryFolder.newFile("unlock-effect-settings.preferences_pb")
	}

	@Test
	fun `new installations and legacy preferences default unlock effect to disabled`() = runTest {
		val store = dataStore()
		assertFalse(AppSettings().unlockEffectEnabled)
		assertFalse(SettingsRepository(store).settings.first().unlockEffectEnabled)

		store.edit { it[booleanPreferencesKey("wallpaper_scrolling_enabled")] = true }

		val legacy = SettingsRepository(store).settings.first()
		assertFalse(legacy.unlockEffectEnabled)
		assertTrue(legacy.wallpaperScrollingEnabled)
	}

	@Test
	fun `unlock effect persists across repository instances and can be turned off`() = runTest {
		val store = dataStore()
		SettingsRepository(store).update(listOf(SettingsMutation.UnlockEffectEnabled(true)))

		assertTrue(SettingsRepository(store).settings.first().unlockEffectEnabled)
		assertEquals(true, store.data.first()[booleanPreferencesKey("unlock_effect_enabled")])

		SettingsRepository(store).update(listOf(SettingsMutation.UnlockEffectEnabled(false)))

		assertFalse(SettingsRepository(store).settings.first().unlockEffectEnabled)
	}

	@Test
	fun `full save retains unlock effect alongside other wallpaper preferences`() = runTest {
		val store = dataStore()
		val settings = defaultAppSettings().copy(
			unlockEffectEnabled = true,
			wallpaperScrollingEnabled = true,
			animationIdleTimeout = AnimationIdleTimeout.SECONDS_30
		)

		SettingsRepository(store).save(settings)

		assertEquals(settings, SettingsRepository(store).settings.first())
	}

	@Test
	fun `stale wallpaper callbacks do not overwrite unlock effect`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val original = repository.settings.first()
		val unlockEffect = settingsMutationsBetween(original, original.copy(unlockEffectEnabled = true))
		val scrolling = settingsMutationsBetween(original, original.copy(wallpaperScrollingEnabled = true))
		assertEquals(listOf(SettingsMutation.UnlockEffectEnabled(true)), unlockEffect)

		for (order in listOf(listOf(unlockEffect, scrolling), listOf(scrolling, unlockEffect))) {
			repository.save(original)
			order.forEach { repository.update(it) }

			val settings = repository.settings.first()
			assertTrue(settings.unlockEffectEnabled)
			assertTrue(settings.wallpaperScrollingEnabled)
		}
	}

	@Test
	fun `appearance presets and appearance reset leave unlock effect untouched`() = runTest {
		val repository = SettingsRepository(dataStore())
		for (enabled in listOf(false, true)) {
			repository.update(listOf(SettingsMutation.UnlockEffectEnabled(enabled)))
			val preset = defaultAppSettings().copy(unlockEffectEnabled = !enabled, showWeatherLabel = true).toAppearancePresetSnapshot()
			repository.applyAppearancePreset(preset)

			assertEquals(enabled, repository.settings.first().unlockEffectEnabled)
			assertTrue(repository.settings.first().showWeatherLabel)

			repository.applyAppearancePreset(defaultAppSettings().toAppearancePresetSnapshot())

			assertEquals(enabled, repository.settings.first().unlockEffectEnabled)
		}
	}
}
