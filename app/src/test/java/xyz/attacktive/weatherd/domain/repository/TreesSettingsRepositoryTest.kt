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
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot

@OptIn(ExperimentalCoroutinesApi::class)
class TreesSettingsRepositoryTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	private fun TestScope.dataStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = backgroundScope) {
		temporaryFolder.newFile("trees-settings.preferences_pb")
	}

	@Test
	fun `meadow preferences persist independently and retain hidden selections`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.beesEnabled)
		assertFalse(initial.woodenBenchEnabled)
		assertFalse(initial.walkerBenchVisitEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(beesEnabled = true)))
		repository.update(settingsMutationsBetween(initial, initial.copy(woodenBenchEnabled = true)))
		repository.update(settingsMutationsBetween(initial, initial.copy(walkerBenchVisitEnabled = true)))
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.MOUNTAINS)))
		val hidden = SettingsRepository(store).settings.first()
		assertTrue(hidden.beesEnabled)
		assertTrue(hidden.woodenBenchEnabled)
		assertTrue(hidden.walkerBenchVisitEnabled)

		repository.save(hidden.copy(woodenBenchEnabled = false))
		val saved = SettingsRepository(store).settings.first()
		assertTrue(saved.beesEnabled)
		assertFalse(saved.woodenBenchEnabled)
		assertTrue(saved.walkerBenchVisitEnabled)

		repository.update(listOf(SettingsMutation.BeesEnabled(false), SettingsMutation.WalkerBenchVisitEnabled(false)))
		val reset = SettingsRepository(store).settings.first()
		assertFalse(reset.beesEnabled)
		assertFalse(reset.woodenBenchEnabled)
		assertFalse(reset.walkerBenchVisitEnabled)
	}

	@Test
	fun `walker visit preferences normalize and survive settings changes`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertEquals(45, initial.walkerPauseSeconds)
		assertFalse(initial.walkerSwingVisitEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(walkerPauseSeconds = 67, walkerSwingVisitEnabled = true)))
		repository.update(listOf(SettingsMutation.LoneTreeWalkerEnabled(false)))
		val reopened = SettingsRepository(store).settings.first()
		assertEquals(60, reopened.walkerPauseSeconds)
		assertTrue(reopened.walkerSwingVisitEnabled)

		repository.update(listOf(SettingsMutation.WalkerPauseSeconds(Int.MAX_VALUE)))
		assertEquals(300, repository.settings.first().walkerPauseSeconds)

		repository.save(reopened.copy(walkerPauseSeconds = Int.MIN_VALUE))
		assertEquals(15, SettingsRepository(store).settings.first().walkerPauseSeconds)

		store.edit { it[intPreferencesKey("walker_pause_seconds")] = 68 }
		assertEquals(75, SettingsRepository(store).settings.first().walkerPauseSeconds)
	}

	@Test
	fun `grass survives a tree change and resets independently`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val original = repository.settings.first()
		assertFalse(original.grassEnabled)

		repository.update(settingsMutationsBetween(original, original.copy(grassEnabled = true)))
		repository.update(listOf(SettingsMutation.TreesEnabled(true)))
		val meadow = SettingsRepository(store).settings.first()
		assertTrue(meadow.grassEnabled)
		assertTrue(meadow.treesEnabled)

		repository.save(meadow.copy(grassEnabled = false))
		val forest = SettingsRepository(store).settings.first()
		assertFalse(forest.grassEnabled)
		assertTrue(forest.treesEnabled)
	}

	@Test
	fun `stale grass slider edits preserve each other and survive disabling grass`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first().copy(grassEnabled = true)
		repository.save(initial)
		repository.update(settingsMutationsBetween(initial, initial.copy(grassHeightScale = 1.3f)))
		repository.update(settingsMutationsBetween(initial, initial.copy(grassDensityScale = 0.4f)))
		repository.update(settingsMutationsBetween(initial, initial.copy(grassMovementScale = -1f)))
		repository.update(settingsMutationsBetween(initial, initial.copy(grassEnabled = false)))
		val hidden = SettingsRepository(store).settings.first()
		assertFalse(hidden.grassEnabled)
		assertEquals(1.3f, hidden.grassHeightScale)
		assertEquals(0.4f, hidden.grassDensityScale)
		assertEquals(0f, hidden.grassMovementScale)

		repository.update(settingsMutationsBetween(hidden, hidden.copy(grassHeightScale = -1f, grassDensityScale = 2f, grassMovementScale = 2f)))
		assertEquals(0.4f, repository.settings.first().grassHeightScale)
		assertEquals(1.8f, repository.settings.first().grassDensityScale)
		assertEquals(1f, repository.settings.first().grassMovementScale)

		repository.save(hidden.copy(grassHeightScale = Float.NaN, grassDensityScale = Float.POSITIVE_INFINITY, grassMovementScale = Float.NaN))
		assertEquals(1f, repository.settings.first().grassHeightScale)
		assertEquals(1f, repository.settings.first().grassDensityScale)
		assertEquals(0.5f, repository.settings.first().grassMovementScale)
	}

	@Test
	fun `scenery position survives reload and rejects invalid values`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertEquals(0f, initial.sceneryVerticalOffset)

		repository.update(settingsMutationsBetween(initial, initial.copy(sceneryVerticalOffset = 0.2f)))
		assertEquals(0.15f, SettingsRepository(store).settings.first().sceneryVerticalOffset)

		repository.save(initial.copy(sceneryVerticalOffset = -0.2f))
		assertEquals(-0.15f, repository.settings.first().sceneryVerticalOffset)

		repository.update(listOf(SettingsMutation.SceneryVerticalOffset(Float.NaN)))
		assertEquals(0f, repository.settings.first().sceneryVerticalOffset)
	}

	@Test
	fun `ground haze intensity persists independently of its toggle and normalizes updates and saves`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertEquals(1f, initial.groundHazeIntensityScale)

		repository.update(settingsMutationsBetween(initial, initial.copy(groundHazeIntensityScale = 1.5f)))
		repository.update(settingsMutationsBetween(initial, initial.copy(groundHazeEnabled = true)))
		repository.update(listOf(SettingsMutation.GroundHazeEnabled(false)))
		val hidden = SettingsRepository(store).settings.first()
		assertFalse(hidden.groundHazeEnabled)
		assertEquals(1.5f, hidden.groundHazeIntensityScale)

		repository.update(listOf(SettingsMutation.GroundHazeIntensityScale(-1f)))
		assertEquals(0f, repository.settings.first().groundHazeIntensityScale)

		repository.update(listOf(SettingsMutation.GroundHazeIntensityScale(3f)))
		assertEquals(2f, repository.settings.first().groundHazeIntensityScale)

		repository.update(listOf(SettingsMutation.GroundHazeIntensityScale(Float.NaN)))
		assertEquals(1f, repository.settings.first().groundHazeIntensityScale)

		repository.save(hidden.copy(groundHazeIntensityScale = Float.POSITIVE_INFINITY))
		assertEquals(1f, SettingsRepository(store).settings.first().groundHazeIntensityScale)

		repository.save(hidden.copy(groundHazeIntensityScale = 0f))
		assertEquals(0f, SettingsRepository(store).settings.first().groundHazeIntensityScale)

		store.edit { it[floatPreferencesKey("ground_haze_intensity_scale")] = Float.NEGATIVE_INFINITY }
		assertEquals(1f, SettingsRepository(store).settings.first().groundHazeIntensityScale)
	}

	@Test
	fun `fresh tree season defaults to auto and survives toggles and reopen`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		assertEquals(TreeSeason.AUTO, repository.settings.first().treeSeason)

		repository.update(listOf(SettingsMutation.TreeSeason(TreeSeason.AUTUMN)))
		assertEquals(TreeSeason.AUTUMN, SettingsRepository(dataStore).settings.first().treeSeason)
		repository.update(listOf(SettingsMutation.TreesEnabled(false)))

		val persisted = SettingsRepository(dataStore).settings.first()
		assertFalse(persisted.treesEnabled)
		assertEquals(TreeSeason.AUTUMN, persisted.treeSeason)
	}

	@Test
	fun `fresh auto choice survives the first unrelated settings edit`() = runTest {
		val dataStore = dataStore()
		val repository = SettingsRepository(dataStore)
		assertEquals(TreeSeason.AUTO, repository.settings.first().treeSeason)
		repository.update(listOf(SettingsMutation.TreesEnabled(true)))

		val loaded = SettingsRepository(dataStore).settings.first()
		assertTrue(loaded.treesEnabled)
		assertEquals(TreeSeason.AUTO, loaded.treeSeason)
	}

	@Test
	fun `legacy saved settings keep spring when season preference is absent`() = runTest {
		val dataStore = dataStore()
		dataStore.edit { preferences ->
			preferences[booleanPreferencesKey("trees_enabled")] = true
		}

		val repository = SettingsRepository(dataStore)
		assertEquals(TreeSeason.SPRING, repository.settings.first().treeSeason)
		repository.update(listOf(SettingsMutation.TreeStyle(TreeStyle.BROADLEAF)))
		assertEquals(TreeSeason.SPRING, SettingsRepository(dataStore).settings.first().treeSeason)

		repository.update(listOf(SettingsMutation.TreeSeason(TreeSeason.AUTO)))
		assertEquals(TreeSeason.AUTO, SettingsRepository(dataStore).settings.first().treeSeason)
	}

	@Test
	fun `stale tree season changes preserve newer tree style and scenery`() = runTest {
		val repository = SettingsRepository(dataStore())
		val stale = repository.settings.first()
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.PHOTO), SettingsMutation.TreeStyle(TreeStyle.BROADLEAF)))
		repository.update(settingsMutationsBetween(stale, stale.copy(treeSeason = TreeSeason.WINTER)))

		val persisted = repository.settings.first()
		assertEquals(BackdropScene.PHOTO, persisted.backdropScene)
		assertEquals(TreeStyle.BROADLEAF, persisted.treeStyle)
		assertEquals(TreeSeason.WINTER, persisted.treeSeason)
	}

	@Test
	fun `forest preset retains hidden foreground trees when leaving the forest`() = runTest {
		val store = dataStore()
		val settings = SettingsRepository(store)
		val forest = AppSettings(backdropScene = BackdropScene.MISTY_FOREST, treeSeason = TreeSeason.AUTO, treesEnabled = true, treeStyle = TreeStyle.BROADLEAF)
		val presets = AppearancePresetRepository(store)
		assertTrue(presets.create("Forest", forest.toAppearancePresetSnapshot()).isSuccess)

		val snapshot = (AppearancePresetRepository(store).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		settings.applyAppearancePreset(snapshot)
		val restored = settings.settings.first()
		assertEquals(BackdropScene.MISTY_FOREST, restored.backdropScene)
		assertTrue(restored.backdropScene.ownsTrees)
		assertTrue(restored.backdropScene.hasSeasons)
		assertEquals(TreeSeason.AUTO, restored.treeSeason)

		settings.update(listOf(SettingsMutation.Backdrop(BackdropScene.NONE)))
		val bare = settings.settings.first()
		assertTrue(bare.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, bare.treeStyle)
	}

	@Test
	fun `appearance presets restore tree seasons and leave weather preferences untouched`() = runTest {
		val dataStore = dataStore()
		val presets = AppearancePresetRepository(dataStore)
		assertTrue(presets.create("Winter", AppSettings(backdropScene = BackdropScene.TREESCAPE, treeSeason = TreeSeason.WINTER, treesEnabled = false).toAppearancePresetSnapshot()).isSuccess)
		val snapshot = (AppearancePresetRepository(dataStore).state.first() as AppearancePresetStorageState.Ready).presets.single().snapshot
		assertEquals(BackdropScene.TREESCAPE, snapshot.backdropScene)
		assertEquals(TreeSeason.WINTER, snapshot.treeSeason)

		val settings = SettingsRepository(dataStore)
		settings.save(AppSettings(treeSeason = TreeSeason.SUMMER, updateIntervalMinutes = 180))
		settings.applyAppearancePreset(snapshot)

		val restored = settings.settings.first()
		assertEquals(BackdropScene.TREESCAPE, restored.backdropScene)
		assertFalse(restored.treesEnabled)
		assertEquals(TreeSeason.WINTER, restored.treeSeason)
		assertEquals(180, restored.updateIntervalMinutes)
	}

	@Test
	fun `disabling trees keeps the chosen shape across updates and reopening`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val defaults = repository.settings.first()
		assertFalse(defaults.treesEnabled)
		assertEquals(TreeStyle.EVERGREEN, defaults.treeStyle)

		repository.save(AppSettings(treesEnabled = true, treeStyle = TreeStyle.BROADLEAF))
		val enabled = SettingsRepository(store).settings.first()
		assertTrue(enabled.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, enabled.treeStyle)

		repository.update(listOf(SettingsMutation.TreesEnabled(false)))
		val hidden = SettingsRepository(store).settings.first()
		assertFalse(hidden.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, hidden.treeStyle)

		repository.update(listOf(SettingsMutation.TreeStyle(TreeStyle.EVERGREEN)))
		assertEquals(TreeStyle.EVERGREEN, SettingsRepository(store).settings.first().treeStyle)
	}

	@Test
	fun `tree toggle from a stale appearance snapshot preserves a newer backdrop`() = runTest {
		val repository = SettingsRepository(dataStore())
		val stale = repository.settings.first()
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.PHOTO)))
		repository.update(settingsMutationsBetween(stale, stale.copy(treesEnabled = true)))

		val persisted = repository.settings.first()
		assertTrue(persisted.treesEnabled)
		assertEquals(BackdropScene.PHOTO, persisted.backdropScene)
	}

	@Test
	fun `saved appearance presets restore trees in both directions without replacing weather preferences`() = runTest {
		val dataStore = dataStore()
		val presets = AppearancePresetRepository(dataStore)
		assertTrue(presets.create("Forest", AppSettings(treesEnabled = true).toAppearancePresetSnapshot()).isSuccess)
		assertTrue(presets.create("Open sky", AppSettings(treesEnabled = false, treeStyle = TreeStyle.BROADLEAF).toAppearancePresetSnapshot()).isSuccess)

		val restored = (AppearancePresetRepository(dataStore).state.first() as AppearancePresetStorageState.Ready).presets
		val settings = SettingsRepository(dataStore)
		settings.save(AppSettings(updateIntervalMinutes = 180, manualLatitude = 41.9, manualLongitude = 12.5))

		settings.applyAppearancePreset(restored.first { it.name == "Forest" }.snapshot)
		assertTrue(settings.settings.first().treesEnabled)

		val openSky = restored.first { it.name == "Open sky" }.snapshot
		assertFalse(openSky.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, openSky.treeStyle)

		settings.applyAppearancePreset(openSky)
		val persisted = settings.settings.first()
		assertFalse(persisted.treesEnabled)
		assertEquals(TreeStyle.BROADLEAF, persisted.treeStyle)
		assertEquals(180, persisted.updateIntervalMinutes)
		assertEquals(41.9, persisted.manualLatitude!!, 0.0)
		assertEquals(12.5, persisted.manualLongitude!!, 0.0)
	}

	@Test
	fun `legacy settings missing tree style default to evergreen`() = runTest {
		val dataStore = dataStore()
		dataStore.edit { preferences ->
			preferences[booleanPreferencesKey("trees_enabled")] = true
		}

		val settings = SettingsRepository(dataStore).settings.first()
		assertTrue(settings.treesEnabled)
		assertEquals(TreeStyle.EVERGREEN, settings.treeStyle)
		assertEquals(TreeSeason.SPRING, settings.treeSeason)
	}

	@Test
	fun `stale tree-style mutation preserves newer backdrop and tree toggle`() = runTest {
		val repository = SettingsRepository(dataStore())
		val stale = repository.settings.first()
		repository.update(listOf(SettingsMutation.Backdrop(BackdropScene.PHOTO), SettingsMutation.TreesEnabled(true)))
		repository.update(settingsMutationsBetween(stale, stale.copy(treeStyle = TreeStyle.BROADLEAF)))

		val persisted = repository.settings.first()
		assertEquals(TreeStyle.BROADLEAF, persisted.treeStyle)
		assertTrue(persisted.treesEnabled)
		assertEquals(BackdropScene.PHOTO, persisted.backdropScene)
	}

	@Test
	fun `balloons persist independently of aircraft through incremental and full saves`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.hotAirBalloonsEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(hotAirBalloonsEnabled = true)))
		val saved = SettingsRepository(store).settings.first()
		assertTrue(saved.hotAirBalloonsEnabled)
		assertEquals(initial.distantAircraftEnabled, saved.distantAircraftEnabled)

		repository.save(initial)
		assertFalse(repository.settings.first().hotAirBalloonsEnabled)
	}

	@Test
	fun `golden undergrass survives disabling grass and pollen persists independently`() = runTest {
		val store = dataStore()
		val repository = SettingsRepository(store)
		val initial = repository.settings.first()
		assertFalse(initial.goldenUndergrassEnabled)
		assertFalse(initial.grassFlowersEnabled)
		assertFalse(initial.pollenEnabled)

		repository.update(settingsMutationsBetween(initial, initial.copy(grassEnabled = true, goldenUndergrassEnabled = true, grassFlowersEnabled = true, pollenEnabled = true)))
		repository.update(listOf(SettingsMutation.GrassEnabled(false)))

		val hidden = SettingsRepository(store).settings.first()
		assertFalse(hidden.grassEnabled)
		assertTrue(hidden.goldenUndergrassEnabled)
		assertTrue(hidden.grassFlowersEnabled)
		assertTrue(hidden.pollenEnabled)

		repository.save(hidden.copy(grassEnabled = true))
		assertTrue(SettingsRepository(store).settings.first().grassFlowersEnabled)
	}
}
