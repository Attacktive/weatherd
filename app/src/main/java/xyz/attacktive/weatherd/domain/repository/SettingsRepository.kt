package xyz.attacktive.weatherd.domain.repository

import java.io.IOException
import java.time.MonthDay
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import android.content.Context
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import xyz.attacktive.weatherd.debugToolsEnabled
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.AppearancePresetSnapshot
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.CLOUD_CONTRAST_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.CLOUD_COUNT_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.CustomSkyGradient
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.FrameRateCap
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.LABEL_VERTICAL_POSITION_RANGE
import xyz.attacktive.weatherd.domain.model.NIGHT_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.OverrideClockReading
import xyz.attacktive.weatherd.domain.model.READABILITY_STRENGTH_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_SATURATION_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.WeatherOverrideTiming
import xyz.attacktive.weatherd.domain.model.WeatherProviderType
import xyz.attacktive.weatherd.domain.model.defaultAppSettings
import xyz.attacktive.weatherd.domain.model.definition
import xyz.attacktive.weatherd.domain.model.normalizeCloudSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassDensityScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassHeightScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassMovementScale
import xyz.attacktive.weatherd.domain.model.normalizeSceneryVerticalOffset
import xyz.attacktive.weatherd.domain.model.normalizeGroundHazeIntensityScale
import xyz.attacktive.weatherd.domain.model.normalizeMoonOpacity
import xyz.attacktive.weatherd.domain.model.normalizeMoonSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeRainbowSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeReadabilityStrength
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingDurationSeconds
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingVerticalPosition
import xyz.attacktive.weatherd.domain.model.normalizeSolarOffsetMinutes
import xyz.attacktive.weatherd.domain.model.normalizeSunHorizontalPosition
import xyz.attacktive.weatherd.domain.model.normalizeSunVerticalOffset
import xyz.attacktive.weatherd.domain.model.normalizeSunOpacity
import xyz.attacktive.weatherd.domain.model.normalizeWalkerPauseSeconds
import xyz.attacktive.weatherd.domain.model.overrideClockReading
import xyz.attacktive.weatherd.domain.model.usesElapsedClock
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis


sealed interface SettingsMutation {
	data class WeatherProvider(val value: WeatherProviderType) : SettingsMutation
	data class WeatherFallbackProvider(val value: WeatherProviderType) : SettingsMutation
	data class UpdateIntervalMinutes(val value: Int) : SettingsMutation
	data class RefreshOnUnlock(val enabled: Boolean) : SettingsMutation
	data class HideStaleWeatherWarning(val enabled: Boolean) : SettingsMutation
	data class UseDeviceLocation(val enabled: Boolean) : SettingsMutation
	data class ManualLocation(val latitude: Double, val longitude: Double, val label: String?) : SettingsMutation
	data object ClearManualLocation : SettingsMutation
	data class Backdrop(val value: BackdropScene) : SettingsMutation
	data class ShowWeatherLabel(val enabled: Boolean) : SettingsMutation
	data class ShowLocationLabel(val enabled: Boolean) : SettingsMutation
	data class TemperatureUnitValue(val value: TemperatureUnit) : SettingsMutation
	data class FrameRate(val value: FrameRateCap) : SettingsMutation
	data class AnimationIdleTimeoutValue(val value: AnimationIdleTimeout) : SettingsMutation
	data class WallpaperScrolling(val enabled: Boolean) : SettingsMutation
	data class PrecipitationIntensity(val value: Float) : SettingsMutation
	data class GlassDropletsEnabled(val enabled: Boolean) : SettingsMutation
	data class FrostOnGlassEnabled(val enabled: Boolean) : SettingsMutation
	data class TreesEnabled(val enabled: Boolean) : SettingsMutation
	data class GrassEnabled(val enabled: Boolean) : SettingsMutation
	data class GoldenUndergrassEnabled(val enabled: Boolean) : SettingsMutation
	data class GrassFlowersEnabled(val enabled: Boolean) : SettingsMutation
	data class GrassHeight(val value: Float) : SettingsMutation
	data class GrassDensity(val value: Float) : SettingsMutation
	data class GrassMovement(val value: Float) : SettingsMutation
	data class GroundHazeEnabled(val enabled: Boolean) : SettingsMutation
	data class SceneryVerticalOffset(val value: Float) : SettingsMutation
	data class GroundHazeIntensityScale(val value: Float) : SettingsMutation
	data class TreeStyle(val value: xyz.attacktive.weatherd.domain.model.TreeStyle) : SettingsMutation
	data class TreeSeason(val value: xyz.attacktive.weatherd.domain.model.TreeSeason) : SettingsMutation
	data class WindIntensity(val value: Float) : SettingsMutation
	data class CloudIntensity(val value: Float) : SettingsMutation
	data class CloudSize(val value: Float) : SettingsMutation
	data class CloudCount(val value: Float) : SettingsMutation
	data class CloudContrast(val value: Float) : SettingsMutation
	data class SkyBrightness(val value: Float) : SettingsMutation
	data class NightBrightness(val value: Float) : SettingsMutation
	data class SkySaturation(val value: Float) : SettingsMutation
	data class SkyColor(val value: SkyColorPreset) : SettingsMutation
	data class SkyGreetingsEnabled(val enabled: Boolean) : SettingsMutation
	data class SkyGreetingDurationSeconds(val value: Int) : SettingsMutation
	data class SkyGreetingVerticalPosition(val value: Float) : SettingsMutation
	data class CustomSky(val value: CustomSkyGradient) : SettingsMutation
	data class SunVisible(val visible: Boolean) : SettingsMutation
	data class MoonVisible(val visible: Boolean) : SettingsMutation
	data class SunSize(val value: Float) : SettingsMutation
	data class SunOpacity(val value: Float) : SettingsMutation
	data class SunHorizontalPosition(val value: Float) : SettingsMutation
	data class SunVerticalOffset(val value: Float) : SettingsMutation
	data class Path(val value: CelestialPath) : SettingsMutation
	data class MoonTopEdgeArc(val enabled: Boolean) : SettingsMutation
	data class SunriseOffsetMinutes(val value: Int) : SettingsMutation
	data class SunsetOffsetMinutes(val value: Int) : SettingsMutation
	data class MoonSize(val value: Float) : SettingsMutation
	data class MoonOpacity(val value: Float) : SettingsMutation
	data class SunColor(val value: SunColorPreset) : SettingsMutation
	data class SunStyle(val value: xyz.attacktive.weatherd.domain.model.SunStyle) : SettingsMutation
	data class SunbeamModeMutation(val value: xyz.attacktive.weatherd.domain.model.SunbeamMode) : SettingsMutation
	data class LensFlareEnabled(val enabled: Boolean) : SettingsMutation
	data class RainbowSize(val value: Float) : SettingsMutation
	data class LensFlareMotionEnabled(val enabled: Boolean) : SettingsMutation
	data class DistantAircraftEnabled(val enabled: Boolean) : SettingsMutation
	data class ContrailStyleSelection(val value: ContrailStyle) : SettingsMutation
	data class ButterfliesEnabled(val enabled: Boolean) : SettingsMutation
	data class BeesEnabled(val enabled: Boolean) : SettingsMutation
	data class FirefliesEnabled(val enabled: Boolean) : SettingsMutation
	data class HotAirBalloonsEnabled(val enabled: Boolean) : SettingsMutation
	data class PollenEnabled(val enabled: Boolean) : SettingsMutation
	data class CountrysideSmokeEnabled(val enabled: Boolean) : SettingsMutation
	data class WoodenSwingEnabled(val enabled: Boolean) : SettingsMutation
	data class WoodenBenchEnabled(val enabled: Boolean) : SettingsMutation
	data class LoneTreeWalkerEnabled(val enabled: Boolean) : SettingsMutation
	data class WalkerPauseSeconds(val value: Int) : SettingsMutation
	data class WalkerSwingVisitEnabled(val enabled: Boolean) : SettingsMutation
	data class WalkerBenchVisitEnabled(val enabled: Boolean) : SettingsMutation
	data class VillageAnimalsEnabled(val enabled: Boolean) : SettingsMutation
	data class VillageGrandparentsEnabled(val enabled: Boolean) : SettingsMutation
	data class BirdFlockSize(val value: xyz.attacktive.weatherd.domain.model.BirdFlockSize) : SettingsMutation
	data class BirdAppearanceInterval(val value: xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval) : SettingsMutation
	data class SceneSimulatorEnabled(val enabled: Boolean) : SettingsMutation
	data class SceneModeSelection(val mode: SceneMode) : SettingsMutation
	data class SetWeatherOverride(val index: Int, val durationMinutes: Int?) : SettingsMutation
	data object ExpireWeatherOverride : SettingsMutation
	data class SceneSimulatorPresetIndex(val index: Int) : SettingsMutation
	data class SceneSimulatorDayPhase(val dayPhase: DayPhase) : SettingsMutation
	data class SceneSimulatorCelestialProgress(val progress: Float) : SettingsMutation
	data class LabelVerticalPosition(val value: Float) : SettingsMutation
	data class WallpaperDimmingStrength(val value: Float) : SettingsMutation
	data class StatusBarShadeStrength(val value: Float) : SettingsMutation
	data class BirthdayCelebrationEnabled(val enabled: Boolean) : SettingsMutation
	data class BirthdayDate(val value: MonthDay?) : SettingsMutation
	data class BirthdayEveryDay(val enabled: Boolean) : SettingsMutation
	data class SeasonalCelebrationsEnabled(val enabled: Boolean) : SettingsMutation
	data class ForceHolidayCelebration(val enabled: Boolean) : SettingsMutation
	data class ForcedHolidayCelebration(val value: HolidayCelebration) : SettingsMutation
}


internal fun settingsMutationsBetween(previous: AppSettings, updated: AppSettings): List<SettingsMutation> {
	val sunVerticalOffset = normalizeSunVerticalOffset(updated.sunVerticalOffset)
	val mutations = buildList {
		addIfChanged(previous.weatherProvider, updated.weatherProvider, SettingsMutation::WeatherProvider)
		addIfChanged(previous.weatherFallbackProvider, updated.weatherFallbackProvider, SettingsMutation::WeatherFallbackProvider)
		addIfChanged(previous.updateIntervalMinutes, updated.updateIntervalMinutes, SettingsMutation::UpdateIntervalMinutes)
		addIfChanged(previous.refreshOnUnlockEnabled, updated.refreshOnUnlockEnabled, SettingsMutation::RefreshOnUnlock)
		addIfChanged(previous.hideStaleWeatherWarning, updated.hideStaleWeatherWarning, SettingsMutation::HideStaleWeatherWarning)
		addManualLocationChange(previous, updated)
		addIfChanged(previous.useDeviceLocation, updated.useDeviceLocation, SettingsMutation::UseDeviceLocation)
		addIfChanged(previous.backdropScene, updated.backdropScene, SettingsMutation::Backdrop)
		addIfChanged(previous.showWeatherLabel, updated.showWeatherLabel, SettingsMutation::ShowWeatherLabel)
		addIfChanged(previous.showLocationLabel, updated.showLocationLabel, SettingsMutation::ShowLocationLabel)
		addIfChanged(previous.temperatureUnit, updated.temperatureUnit, SettingsMutation::TemperatureUnitValue)
		addIfChanged(previous.frameRateCap, updated.frameRateCap, SettingsMutation::FrameRate)
		addIfChanged(previous.animationIdleTimeout, updated.animationIdleTimeout, SettingsMutation::AnimationIdleTimeoutValue)
		addIfChanged(previous.wallpaperScrollingEnabled, updated.wallpaperScrollingEnabled, SettingsMutation::WallpaperScrolling)
		addIfChanged(previous.precipitationIntensityScale, updated.precipitationIntensityScale, SettingsMutation::PrecipitationIntensity)
		addIfChanged(previous.glassDropletsEnabled, updated.glassDropletsEnabled, SettingsMutation::GlassDropletsEnabled)
		addIfChanged(previous.frostOnGlassEnabled, updated.frostOnGlassEnabled, SettingsMutation::FrostOnGlassEnabled)
		addIfChanged(previous.treesEnabled, updated.treesEnabled, SettingsMutation::TreesEnabled)
		addIfChanged(previous.grassEnabled, updated.grassEnabled, SettingsMutation::GrassEnabled)
		addIfChanged(previous.goldenUndergrassEnabled, updated.goldenUndergrassEnabled, SettingsMutation::GoldenUndergrassEnabled)
		addIfChanged(previous.grassFlowersEnabled, updated.grassFlowersEnabled, SettingsMutation::GrassFlowersEnabled)
		addIfChanged(previous.grassHeightScale, normalizeGrassHeightScale(updated.grassHeightScale), SettingsMutation::GrassHeight)
		addIfChanged(previous.grassDensityScale, normalizeGrassDensityScale(updated.grassDensityScale), SettingsMutation::GrassDensity)
		addIfChanged(previous.grassMovementScale, normalizeGrassMovementScale(updated.grassMovementScale), SettingsMutation::GrassMovement)
		addIfChanged(previous.treeStyle, updated.treeStyle, SettingsMutation::TreeStyle)
		addIfChanged(previous.treeSeason, updated.treeSeason, SettingsMutation::TreeSeason)
		addIfChanged(previous.windIntensityScale, updated.windIntensityScale, SettingsMutation::WindIntensity)
		addIfChanged(previous.cloudIntensityScale, updated.cloudIntensityScale, SettingsMutation::CloudIntensity)
		addIfChanged(previous.cloudSizeScale, normalizeCloudSizeScale(updated.cloudSizeScale), SettingsMutation::CloudSize)
		addIfChanged(previous.cloudCountScale, updated.cloudCountScale, SettingsMutation::CloudCount)
		addIfChanged(previous.cloudContrastScale, updated.cloudContrastScale, SettingsMutation::CloudContrast)
		addIfChanged(previous.skyBrightnessScale, updated.skyBrightnessScale, SettingsMutation::SkyBrightness)
		addIfChanged(previous.nightBrightnessScale, updated.nightBrightnessScale, SettingsMutation::NightBrightness)
		addIfChanged(previous.skySaturationScale, updated.skySaturationScale, SettingsMutation::SkySaturation)
		addIfChanged(previous.skyColorPreset, updated.skyColorPreset, SettingsMutation::SkyColor)
		addIfChanged(previous.skyGreetingsEnabled, updated.skyGreetingsEnabled, SettingsMutation::SkyGreetingsEnabled)
		addIfChanged(previous.skyGreetingDurationSeconds, normalizeSkyGreetingDurationSeconds(updated.skyGreetingDurationSeconds), SettingsMutation::SkyGreetingDurationSeconds)
		addIfChanged(previous.skyGreetingVerticalPosition, normalizeSkyGreetingVerticalPosition(updated.skyGreetingVerticalPosition), SettingsMutation::SkyGreetingVerticalPosition)
		addIfChanged(previous.customSkyGradient, updated.customSkyGradient, SettingsMutation::CustomSky)
		addIfChanged(previous.sunVisible, updated.sunVisible, SettingsMutation::SunVisible)
		addIfChanged(previous.moonVisible, updated.moonVisible, SettingsMutation::MoonVisible)
		addIfChanged(previous.sunSizeScale, updated.sunSizeScale, SettingsMutation::SunSize)
		addIfChanged(previous.sunOpacity, updated.sunOpacity, SettingsMutation::SunOpacity)
		addIfChanged(previous.sunHorizontalPosition, updated.sunHorizontalPosition, SettingsMutation::SunHorizontalPosition)
		addIfChanged(previous.sunVerticalOffset, sunVerticalOffset, SettingsMutation::SunVerticalOffset)
		addIfChanged(previous.celestialPath, updated.celestialPath, SettingsMutation::Path)
		addIfChanged(previous.moonTopEdgeArc, updated.moonTopEdgeArc, SettingsMutation::MoonTopEdgeArc)
		addIfChanged(previous.sunriseOffsetMinutes, normalizeSolarOffsetMinutes(updated.sunriseOffsetMinutes), SettingsMutation::SunriseOffsetMinutes)
		addIfChanged(previous.sunsetOffsetMinutes, normalizeSolarOffsetMinutes(updated.sunsetOffsetMinutes), SettingsMutation::SunsetOffsetMinutes)
		addIfChanged(previous.moonSizeScale, updated.moonSizeScale, SettingsMutation::MoonSize)
		addIfChanged(previous.moonOpacity, updated.moonOpacity, SettingsMutation::MoonOpacity)
		addIfChanged(previous.sunColorPreset, updated.sunColorPreset, SettingsMutation::SunColor)
		addIfChanged(previous.sunStyle, updated.sunStyle, SettingsMutation::SunStyle)
		addIfChanged(previous.sunbeamMode, updated.sunbeamMode, SettingsMutation::SunbeamModeMutation)
		addIfChanged(previous.lensFlareEnabled, updated.lensFlareEnabled, SettingsMutation::LensFlareEnabled)
		addIfChanged(previous.rainbowSizeScale, updated.rainbowSizeScale, SettingsMutation::RainbowSize)
		addIfChanged(previous.lensFlareMotionEnabled, updated.lensFlareMotionEnabled, SettingsMutation::LensFlareMotionEnabled)
		addIfChanged(previous.distantAircraftEnabled, updated.distantAircraftEnabled, SettingsMutation::DistantAircraftEnabled)
		addIfChanged(previous.contrailStyle, updated.contrailStyle, SettingsMutation::ContrailStyleSelection)
		addIfChanged(previous.butterfliesEnabled, updated.butterfliesEnabled, SettingsMutation::ButterfliesEnabled)
		addIfChanged(previous.beesEnabled, updated.beesEnabled, SettingsMutation::BeesEnabled)
		addIfChanged(previous.firefliesEnabled, updated.firefliesEnabled, SettingsMutation::FirefliesEnabled)
		addIfChanged(previous.hotAirBalloonsEnabled, updated.hotAirBalloonsEnabled, SettingsMutation::HotAirBalloonsEnabled)
		addIfChanged(previous.pollenEnabled, updated.pollenEnabled, SettingsMutation::PollenEnabled)
		addIfChanged(previous.groundHazeEnabled, updated.groundHazeEnabled, SettingsMutation::GroundHazeEnabled)
		addIfChanged(previous.sceneryVerticalOffset, normalizeSceneryVerticalOffset(updated.sceneryVerticalOffset), SettingsMutation::SceneryVerticalOffset)
		addIfChanged(previous.groundHazeIntensityScale, normalizeGroundHazeIntensityScale(updated.groundHazeIntensityScale), SettingsMutation::GroundHazeIntensityScale)
		addIfChanged(previous.countrysideSmokeEnabled, updated.countrysideSmokeEnabled, SettingsMutation::CountrysideSmokeEnabled)
		addIfChanged(previous.woodenSwingEnabled, updated.woodenSwingEnabled, SettingsMutation::WoodenSwingEnabled)
		addIfChanged(previous.woodenBenchEnabled, updated.woodenBenchEnabled, SettingsMutation::WoodenBenchEnabled)
		addIfChanged(previous.loneTreeWalkerEnabled, updated.loneTreeWalkerEnabled, SettingsMutation::LoneTreeWalkerEnabled)
		addIfChanged(previous.walkerPauseSeconds, normalizeWalkerPauseSeconds(updated.walkerPauseSeconds), SettingsMutation::WalkerPauseSeconds)
		addIfChanged(previous.walkerSwingVisitEnabled, updated.walkerSwingVisitEnabled, SettingsMutation::WalkerSwingVisitEnabled)
		addIfChanged(previous.walkerBenchVisitEnabled, updated.walkerBenchVisitEnabled, SettingsMutation::WalkerBenchVisitEnabled)
		addIfChanged(previous.villageAnimalsEnabled, updated.villageAnimalsEnabled, SettingsMutation::VillageAnimalsEnabled)
		addIfChanged(previous.villageGrandparentsEnabled, updated.villageGrandparentsEnabled, SettingsMutation::VillageGrandparentsEnabled)
		addIfChanged(previous.birdFlockSize, updated.birdFlockSize, SettingsMutation::BirdFlockSize)
		addIfChanged(previous.birdAppearanceInterval, updated.birdAppearanceInterval, SettingsMutation::BirdAppearanceInterval)
		addIfChanged(previous.sceneSimulatorEnabled, updated.sceneSimulatorEnabled, SettingsMutation::SceneSimulatorEnabled)
		addIfChanged(previous.sceneMode, updated.sceneMode, SettingsMutation::SceneModeSelection)
		addIfChanged(previous.sceneSimulatorPresetIndex, updated.sceneSimulatorPresetIndex, SettingsMutation::SceneSimulatorPresetIndex)
		addIfChanged(previous.sceneSimulatorDayPhase, updated.sceneSimulatorDayPhase, SettingsMutation::SceneSimulatorDayPhase)
		addIfChanged(previous.sceneSimulatorCelestialProgress, updated.sceneSimulatorCelestialProgress, SettingsMutation::SceneSimulatorCelestialProgress)
		addIfChanged(previous.labelVerticalPosition, updated.labelVerticalPosition, SettingsMutation::LabelVerticalPosition)
		addIfChanged(previous.wallpaperDimmingStrength, updated.wallpaperDimmingStrength, SettingsMutation::WallpaperDimmingStrength)
		addIfChanged(previous.statusBarShadeStrength, updated.statusBarShadeStrength, SettingsMutation::StatusBarShadeStrength)
		addIfChanged(previous.birthdayCelebrationEnabled, updated.birthdayCelebrationEnabled, SettingsMutation::BirthdayCelebrationEnabled)
		addIfChanged(previous.birthdayDate, updated.birthdayDate, SettingsMutation::BirthdayDate)
		addIfChanged(previous.birthdayEveryDay, updated.birthdayEveryDay, SettingsMutation::BirthdayEveryDay)
		addIfChanged(previous.seasonalCelebrationsEnabled, updated.seasonalCelebrationsEnabled, SettingsMutation::SeasonalCelebrationsEnabled)
		addIfChanged(previous.forceHolidayCelebration, updated.forceHolidayCelebration, SettingsMutation::ForceHolidayCelebration)
		addIfChanged(previous.forcedHolidayCelebration, updated.forcedHolidayCelebration, SettingsMutation::ForcedHolidayCelebration)
	}

	val replayed = mutations.fold(previous) { settings, mutation ->
		mutation.appliedTo(settings)
	}

	val normalized = updated.copy(
		cloudSizeScale = normalizeCloudSizeScale(updated.cloudSizeScale),
		skyGreetingDurationSeconds = normalizeSkyGreetingDurationSeconds(updated.skyGreetingDurationSeconds),
		skyGreetingVerticalPosition = normalizeSkyGreetingVerticalPosition(updated.skyGreetingVerticalPosition),
		grassHeightScale = normalizeGrassHeightScale(updated.grassHeightScale),
		grassDensityScale = normalizeGrassDensityScale(updated.grassDensityScale),
		grassMovementScale = normalizeGrassMovementScale(updated.grassMovementScale),
		sceneryVerticalOffset = normalizeSceneryVerticalOffset(updated.sceneryVerticalOffset),
		groundHazeIntensityScale = normalizeGroundHazeIntensityScale(updated.groundHazeIntensityScale),
		walkerPauseSeconds = normalizeWalkerPauseSeconds(updated.walkerPauseSeconds),
		sunVerticalOffset = sunVerticalOffset,
		sunriseOffsetMinutes = normalizeSolarOffsetMinutes(updated.sunriseOffsetMinutes),
		sunsetOffsetMinutes = normalizeSolarOffsetMinutes(updated.sunsetOffsetMinutes)
	)

	check(replayed == normalized) { "Settings mutation mapping is incomplete" }

	return mutations
}

private fun MutableList<SettingsMutation>.addManualLocationChange(previous: AppSettings, updated: AppSettings) {
	val changed = previous.manualLatitude != updated.manualLatitude || previous.manualLongitude != updated.manualLongitude || previous.manualLocationLabel != updated.manualLocationLabel
	if (!changed) {
		return
	}

	if (updated.manualLatitude == null && updated.manualLongitude == null && updated.manualLocationLabel == null) {
		add(SettingsMutation.ClearManualLocation)

		return
	}

	add(
		SettingsMutation.ManualLocation(
			latitude = requireNotNull(updated.manualLatitude),
			longitude = requireNotNull(updated.manualLongitude),
			label = updated.manualLocationLabel
		)
	)
}

private fun <T> MutableList<SettingsMutation>.addIfChanged(previous: T, updated: T, mutation: (T) -> SettingsMutation) {
	if (previous != updated) {
		add(mutation(updated))
	}
}

private fun SettingsMutation.appliedTo(settings: AppSettings) = when (this) {
	is SettingsMutation.WeatherProvider -> settings.copy(weatherProvider = value)
	is SettingsMutation.WeatherFallbackProvider -> settings.copy(weatherFallbackProvider = value)
	is SettingsMutation.UpdateIntervalMinutes -> settings.copy(updateIntervalMinutes = value)
	is SettingsMutation.RefreshOnUnlock -> settings.copy(refreshOnUnlockEnabled = enabled)
	is SettingsMutation.HideStaleWeatherWarning -> settings.copy(hideStaleWeatherWarning = enabled)
	is SettingsMutation.UseDeviceLocation -> settings.copy(useDeviceLocation = enabled)
	is SettingsMutation.ManualLocation -> settings.copy(useDeviceLocation = false, manualLatitude = latitude, manualLongitude = longitude, manualLocationLabel = label)
	SettingsMutation.ClearManualLocation -> settings.copy(manualLatitude = null, manualLongitude = null, manualLocationLabel = null)
	is SettingsMutation.Backdrop -> settings.copy(backdropScene = value)
	is SettingsMutation.ShowWeatherLabel -> settings.copy(showWeatherLabel = enabled)
	is SettingsMutation.ShowLocationLabel -> settings.copy(showLocationLabel = enabled)
	is SettingsMutation.TemperatureUnitValue -> settings.copy(temperatureUnit = value)
	is SettingsMutation.FrameRate -> settings.copy(frameRateCap = value)
	is SettingsMutation.AnimationIdleTimeoutValue -> settings.copy(animationIdleTimeout = value)
	is SettingsMutation.WallpaperScrolling -> settings.copy(wallpaperScrollingEnabled = enabled)
	is SettingsMutation.PrecipitationIntensity -> settings.copy(precipitationIntensityScale = value)
	is SettingsMutation.GlassDropletsEnabled -> settings.copy(glassDropletsEnabled = enabled)
	is SettingsMutation.FrostOnGlassEnabled -> settings.copy(frostOnGlassEnabled = enabled)
	is SettingsMutation.TreesEnabled -> settings.copy(treesEnabled = enabled)
	is SettingsMutation.GrassEnabled -> settings.copy(grassEnabled = enabled)
	is SettingsMutation.GoldenUndergrassEnabled -> settings.copy(goldenUndergrassEnabled = enabled)
	is SettingsMutation.GrassFlowersEnabled -> settings.copy(grassFlowersEnabled = enabled)
	is SettingsMutation.GrassHeight -> settings.copy(grassHeightScale = normalizeGrassHeightScale(value))
	is SettingsMutation.GrassDensity -> settings.copy(grassDensityScale = normalizeGrassDensityScale(value))
	is SettingsMutation.GrassMovement -> settings.copy(grassMovementScale = normalizeGrassMovementScale(value))
	is SettingsMutation.GroundHazeEnabled -> settings.copy(groundHazeEnabled = enabled)
	is SettingsMutation.SceneryVerticalOffset -> settings.copy(sceneryVerticalOffset = normalizeSceneryVerticalOffset(value))
	is SettingsMutation.GroundHazeIntensityScale -> settings.copy(groundHazeIntensityScale = normalizeGroundHazeIntensityScale(value))
	is SettingsMutation.TreeStyle -> settings.copy(treeStyle = value)
	is SettingsMutation.TreeSeason -> settings.copy(treeSeason = value)
	is SettingsMutation.WindIntensity -> settings.copy(windIntensityScale = value)
	is SettingsMutation.CloudIntensity -> settings.copy(cloudIntensityScale = value)
	is SettingsMutation.CloudSize -> settings.copy(cloudSizeScale = normalizeCloudSizeScale(value))
	is SettingsMutation.CloudCount -> settings.copy(cloudCountScale = value)
	is SettingsMutation.CloudContrast -> settings.copy(cloudContrastScale = value)
	is SettingsMutation.SkyBrightness -> settings.copy(skyBrightnessScale = value)
	is SettingsMutation.NightBrightness -> settings.copy(nightBrightnessScale = value)
	is SettingsMutation.SkySaturation -> settings.copy(skySaturationScale = value)
	is SettingsMutation.SkyColor -> settings.copy(skyColorPreset = value)
	is SettingsMutation.SkyGreetingsEnabled -> settings.copy(skyGreetingsEnabled = enabled)
	is SettingsMutation.SkyGreetingDurationSeconds -> settings.copy(skyGreetingDurationSeconds = normalizeSkyGreetingDurationSeconds(value))
	is SettingsMutation.SkyGreetingVerticalPosition -> settings.copy(skyGreetingVerticalPosition = normalizeSkyGreetingVerticalPosition(value))
	is SettingsMutation.CustomSky -> settings.copy(customSkyGradient = value.normalized())
	is SettingsMutation.SunVisible -> settings.copy(sunVisible = visible)
	is SettingsMutation.MoonVisible -> settings.copy(moonVisible = visible)
	is SettingsMutation.SunSize -> settings.copy(sunSizeScale = value)
	is SettingsMutation.SunOpacity -> settings.copy(sunOpacity = normalizeSunOpacity(value))
	is SettingsMutation.SunHorizontalPosition -> settings.copy(sunHorizontalPosition = normalizeSunHorizontalPosition(value))
	is SettingsMutation.SunVerticalOffset -> settings.copy(sunVerticalOffset = normalizeSunVerticalOffset(value))
	is SettingsMutation.Path -> settings.copy(celestialPath = value)
	is SettingsMutation.MoonTopEdgeArc -> settings.copy(moonTopEdgeArc = enabled)
	is SettingsMutation.SunriseOffsetMinutes -> settings.copy(sunriseOffsetMinutes = normalizeSolarOffsetMinutes(value))
	is SettingsMutation.SunsetOffsetMinutes -> settings.copy(sunsetOffsetMinutes = normalizeSolarOffsetMinutes(value))
	is SettingsMutation.MoonSize -> settings.copy(moonSizeScale = value)
	is SettingsMutation.MoonOpacity -> settings.copy(moonOpacity = normalizeMoonOpacity(value))
	is SettingsMutation.SunColor -> settings.copy(sunColorPreset = value)
	is SettingsMutation.SunStyle -> settings.copy(sunStyle = value)
	is SettingsMutation.SunbeamModeMutation -> settings.copy(sunbeamMode = value)
	is SettingsMutation.LensFlareEnabled -> settings.copy(lensFlareEnabled = enabled)
	is SettingsMutation.RainbowSize -> settings.copy(rainbowSizeScale = value)
	is SettingsMutation.LensFlareMotionEnabled -> settings.copy(lensFlareMotionEnabled = enabled)
	is SettingsMutation.DistantAircraftEnabled -> settings.copy(distantAircraftEnabled = enabled)
	is SettingsMutation.ContrailStyleSelection -> settings.copy(contrailStyle = value)
	is SettingsMutation.ButterfliesEnabled -> settings.copy(butterfliesEnabled = enabled)
	is SettingsMutation.BeesEnabled -> settings.copy(beesEnabled = enabled)
	is SettingsMutation.FirefliesEnabled -> settings.copy(firefliesEnabled = enabled)
	is SettingsMutation.HotAirBalloonsEnabled -> settings.copy(hotAirBalloonsEnabled = enabled)
	is SettingsMutation.PollenEnabled -> settings.copy(pollenEnabled = enabled)
	is SettingsMutation.CountrysideSmokeEnabled -> settings.copy(countrysideSmokeEnabled = enabled)
	is SettingsMutation.WoodenSwingEnabled -> settings.copy(woodenSwingEnabled = enabled)
	is SettingsMutation.WoodenBenchEnabled -> settings.copy(woodenBenchEnabled = enabled)
	is SettingsMutation.LoneTreeWalkerEnabled -> settings.copy(loneTreeWalkerEnabled = enabled)
	is SettingsMutation.WalkerPauseSeconds -> settings.copy(walkerPauseSeconds = normalizeWalkerPauseSeconds(value))
	is SettingsMutation.WalkerSwingVisitEnabled -> settings.copy(walkerSwingVisitEnabled = enabled)
	is SettingsMutation.WalkerBenchVisitEnabled -> settings.copy(walkerBenchVisitEnabled = enabled)
	is SettingsMutation.VillageAnimalsEnabled -> settings.copy(villageAnimalsEnabled = enabled)
	is SettingsMutation.VillageGrandparentsEnabled -> settings.copy(villageGrandparentsEnabled = enabled)
	is SettingsMutation.BirdFlockSize -> settings.copy(birdFlockSize = value)
	is SettingsMutation.BirdAppearanceInterval -> settings.copy(birdAppearanceInterval = value)
	is SettingsMutation.SceneSimulatorEnabled -> settings.copy(
		sceneSimulatorEnabled = enabled,
		sceneMode = if (!enabled && settings.sceneMode == SceneMode.FULL_SIMULATION) { SceneMode.LIVE } else { settings.sceneMode }
	)
	is SettingsMutation.SceneModeSelection -> settings.copy(sceneMode = mode, weatherOverrideTiming = null)
	is SettingsMutation.SetWeatherOverride -> settings.copy(sceneMode = SceneMode.WEATHER_OVERRIDE, sceneSimulatorPresetIndex = index.coerceAtLeast(0))
	SettingsMutation.ExpireWeatherOverride -> settings
	is SettingsMutation.SceneSimulatorPresetIndex -> settings.copy(sceneSimulatorPresetIndex = index.coerceAtLeast(0))
	is SettingsMutation.SceneSimulatorDayPhase -> settings.copy(sceneSimulatorDayPhase = dayPhase)
	is SettingsMutation.SceneSimulatorCelestialProgress -> settings.copy(sceneSimulatorCelestialProgress = progress.coerceIn(0f, 1f))
	is SettingsMutation.LabelVerticalPosition -> settings.copy(labelVerticalPosition = value.coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive))
	is SettingsMutation.WallpaperDimmingStrength -> settings.copy(wallpaperDimmingStrength = normalizeReadabilityStrength(value))
	is SettingsMutation.StatusBarShadeStrength -> settings.copy(statusBarShadeStrength = normalizeReadabilityStrength(value))
	is SettingsMutation.BirthdayCelebrationEnabled -> settings.copy(birthdayCelebrationEnabled = enabled)
	is SettingsMutation.BirthdayDate -> settings.copy(birthdayDate = value)
	is SettingsMutation.BirthdayEveryDay -> settings.copy(birthdayEveryDay = enabled)
	is SettingsMutation.SeasonalCelebrationsEnabled -> settings.copy(seasonalCelebrationsEnabled = enabled)
	is SettingsMutation.ForceHolidayCelebration -> settings.copy(forceHolidayCelebration = enabled)
	is SettingsMutation.ForcedHolidayCelebration -> settings.copy(forcedHolidayCelebration = value)
}

/** Persists [AppSettings] to a DataStore; defaults are resolved once when the repository is created and reused for absent keys. */
@Singleton
class SettingsRepository internal constructor(
	private val dataStore: DataStore<Preferences>,
	private val debugToolsAvailable: Boolean = debugToolsEnabled,
	private val clock: () -> OverrideClockReading = { OverrideClockReading(System.currentTimeMillis(), SystemClock.elapsedRealtime(), null) }
) {
	@Inject constructor(dataStore: DataStore<Preferences>, @ApplicationContext context: Context) : this(dataStore, debugToolsEnabled, { overrideClockReading(context) })
	val defaults = defaultAppSettings()
	private val json = Json { ignoreUnknownKeys = true }

	internal fun readOverrideClock() = clock()

	private fun storedCustomSkyGradient(preferences: Preferences): CustomSkyGradient {
		val raw = preferences[Keys.CUSTOM_SKY_GRADIENT]
		if (raw == null) {
			return defaults.customSkyGradient
		}

		return try {
			json.decodeFromString<CustomSkyGradient>(raw).normalized()
		} catch (_: Exception) {
			defaults.customSkyGradient
		}
	}

	private object Keys {
		val WEATHER_PROVIDER = stringPreferencesKey("weather_provider")
		val WEATHER_FALLBACK_PROVIDER = stringPreferencesKey("weather_fallback_provider")
		val UPDATE_INTERVAL_MINUTES = intPreferencesKey("update_interval_minutes")
		val REFRESH_ON_UNLOCK_ENABLED = booleanPreferencesKey("refresh_on_unlock_enabled")
		val HIDE_STALE_WEATHER_WARNING = booleanPreferencesKey("hide_stale_weather_warning")
		val USE_DEVICE_LOCATION = booleanPreferencesKey("use_device_location")
		val MANUAL_LATITUDE = doublePreferencesKey("manual_latitude")
		val MANUAL_LONGITUDE = doublePreferencesKey("manual_longitude")
		val MANUAL_LOCATION_LABEL = stringPreferencesKey("manual_location_label")
		val BACKDROP_SCENE = stringPreferencesKey("backdrop_scene")
		val SHOW_WEATHER_LABEL = booleanPreferencesKey("show_weather_label")
		val SHOW_LOCATION_LABEL = booleanPreferencesKey("show_location_label")
		val TEMPERATURE_UNIT = stringPreferencesKey("temperature_unit")
		val FRAME_RATE_CAP = stringPreferencesKey("frame_rate_cap")
		val ANIMATION_IDLE_TIMEOUT = stringPreferencesKey("animation_idle_timeout")
		val WALLPAPER_SCROLLING_ENABLED = booleanPreferencesKey("wallpaper_scrolling_enabled")
		val LEGACY_UNLOCK_EFFECT_ENABLED = booleanPreferencesKey("unlock_effect_enabled")
		val PRECIPITATION_INTENSITY_SCALE = floatPreferencesKey("precipitation_intensity_scale")
		val GLASS_DROPLETS_ENABLED = booleanPreferencesKey("glass_droplets_enabled")
		val FROST_ON_GLASS_ENABLED = booleanPreferencesKey("frost_on_glass_enabled")
		val TREES_ENABLED = booleanPreferencesKey("trees_enabled")
		val GRASS_ENABLED = booleanPreferencesKey("grass_enabled")
		val GOLDEN_UNDERGRASS_ENABLED = booleanPreferencesKey("golden_undergrass_enabled")
		val GRASS_FLOWERS_ENABLED = booleanPreferencesKey("grass_flowers_enabled")
		val GRASS_HEIGHT_SCALE = floatPreferencesKey("grass_height_scale")
		val GRASS_DENSITY_SCALE = floatPreferencesKey("grass_density_scale")
		val GRASS_MOVEMENT_SCALE = floatPreferencesKey("grass_movement_scale")
		val TREE_STYLE = stringPreferencesKey("tree_style")
		val TREE_SEASON = TREE_SEASON_PREFERENCE_KEY
		val WIND_INTENSITY_SCALE = floatPreferencesKey("wind_intensity_scale")
		val CLOUD_INTENSITY_SCALE = floatPreferencesKey("cloud_intensity_scale")
		val CLOUD_SIZE_SCALE = floatPreferencesKey("cloud_size_scale")
		val CLOUD_COUNT_SCALE = floatPreferencesKey("cloud_count_scale")
		val CLOUD_CONTRAST_SCALE = floatPreferencesKey("cloud_contrast_scale")
		val SKY_BRIGHTNESS_SCALE = floatPreferencesKey("sky_brightness_scale")
		val NIGHT_BRIGHTNESS_SCALE = floatPreferencesKey("night_brightness_scale")
		val SKY_SATURATION_SCALE = floatPreferencesKey("sky_saturation_scale")
		val SKY_COLOR_PRESET = stringPreferencesKey("sky_color_preset")
		val SKY_GREETINGS_ENABLED = booleanPreferencesKey("sky_greetings_enabled")
		val SKY_GREETING_DURATION_SECONDS = intPreferencesKey("sky_greeting_duration_seconds")
		val SKY_GREETING_VERTICAL_POSITION = floatPreferencesKey("sky_greeting_vertical_position")
		val CUSTOM_SKY_GRADIENT = stringPreferencesKey("custom_sky_gradient")
		val SUN_VISIBLE = booleanPreferencesKey("sun_visible")
		val MOON_VISIBLE = booleanPreferencesKey("moon_visible")
		val SUN_SIZE_SCALE = floatPreferencesKey("sun_size_scale")
		val SUN_OPACITY = floatPreferencesKey("sun_opacity")
		val SUN_HORIZONTAL_POSITION = floatPreferencesKey("sun_horizontal_position")
		val SUN_VERTICAL_OFFSET = floatPreferencesKey("sun_vertical_offset")
		val CELESTIAL_ARC_ENABLED = booleanPreferencesKey("celestial_arc_enabled")
		val TOP_EDGE_ARC = booleanPreferencesKey("top_edge_arc")
		val MOON_TOP_EDGE_ARC = booleanPreferencesKey("moon_top_edge_arc")
		val SUNRISE_OFFSET_MINUTES = intPreferencesKey("sunrise_offset_minutes")
		val SUNSET_OFFSET_MINUTES = intPreferencesKey("sunset_offset_minutes")
		val MOON_SIZE_SCALE = floatPreferencesKey("moon_size_scale")
		val MOON_OPACITY = floatPreferencesKey("moon_opacity")
		val SUN_COLOR_PRESET = stringPreferencesKey("sun_color_preset")
		val SUN_STYLE = stringPreferencesKey("sun_style")
		val SUNBEAM_MODE = stringPreferencesKey("sunbeam_mode")
		val LENS_FLARE_ENABLED = booleanPreferencesKey("lens_flare_enabled")
		val RAINBOW_SIZE_SCALE = floatPreferencesKey("rainbow_size_scale")
		val LENS_FLARE_MOTION_ENABLED = booleanPreferencesKey("lens_flare_motion_enabled")
		val DISTANT_AIRCRAFT_ENABLED = booleanPreferencesKey("distant_aircraft_enabled")
		val CONTRAIL_STYLE = stringPreferencesKey("contrail_style")
		val BUTTERFLIES_ENABLED = booleanPreferencesKey("butterflies_enabled")
		val BEES_ENABLED = booleanPreferencesKey("bees_enabled")
		val FIREFLIES_ENABLED = booleanPreferencesKey("fireflies_enabled")
		val HOT_AIR_BALLOONS_ENABLED = booleanPreferencesKey("hot_air_balloons_enabled")
		val POLLEN_ENABLED = booleanPreferencesKey("pollen_enabled")
		val GROUND_HAZE_ENABLED = booleanPreferencesKey("ground_haze_enabled")
		val SCENERY_VERTICAL_OFFSET = floatPreferencesKey("scenery_vertical_offset")
		val GROUND_HAZE_INTENSITY_SCALE = floatPreferencesKey("ground_haze_intensity_scale")
		val COUNTRYSIDE_SMOKE_ENABLED = booleanPreferencesKey("countryside_smoke_enabled")
		val WOODEN_SWING_ENABLED = booleanPreferencesKey("wooden_swing_enabled")
		val WOODEN_BENCH_ENABLED = booleanPreferencesKey("wooden_bench_enabled")
		val LONE_TREE_WALKER_ENABLED = booleanPreferencesKey("lone_tree_walker_enabled")
		val WALKER_PAUSE_SECONDS = intPreferencesKey("walker_pause_seconds")
		val WALKER_SWING_VISIT_ENABLED = booleanPreferencesKey("walker_swing_visit_enabled")
		val WALKER_BENCH_VISIT_ENABLED = booleanPreferencesKey("walker_bench_visit_enabled")
		val VILLAGE_ANIMALS_ENABLED = booleanPreferencesKey("village_animals_enabled")
		val VILLAGE_GRANDPARENTS_ENABLED = booleanPreferencesKey("village_grandparents_enabled")
		val BIRD_FLOCK_SIZE = stringPreferencesKey("bird_flock_size")
		val BIRD_APPEARANCE_INTERVAL = stringPreferencesKey("bird_appearance_interval")
		val SCENE_SIMULATOR_ENABLED = booleanPreferencesKey("scene_simulator_enabled")
		val SCENE_SIMULATOR_ACTIVE = booleanPreferencesKey("scene_simulator_active")
		val SCENE_MODE = stringPreferencesKey("scene_mode")
		val OVERRIDE_DURATION = longPreferencesKey("weather_override_duration")
		val OVERRIDE_WALL_DEADLINE = longPreferencesKey("weather_override_wall_deadline")
		val OVERRIDE_ELAPSED_DEADLINE = longPreferencesKey("weather_override_elapsed_deadline")
		val OVERRIDE_BOOT_COUNT = intPreferencesKey("weather_override_boot_count")
		val OVERRIDE_PROCESS_TOKEN = stringPreferencesKey("weather_override_process_token")
		val SCENE_SIMULATOR_PRESET_INDEX = intPreferencesKey("scene_simulator_preset_index")
		val SCENE_SIMULATOR_DAY_PHASE = stringPreferencesKey("scene_simulator_day_phase")
		val SCENE_SIMULATOR_CELESTIAL_PROGRESS = floatPreferencesKey("scene_simulator_celestial_progress")
		val LABEL_VERTICAL_POSITION = floatPreferencesKey("label_vertical_position")
		val WALLPAPER_DIMMING_STRENGTH = floatPreferencesKey("wallpaper_dimming_strength")
		val STATUS_BAR_SHADE_STRENGTH = floatPreferencesKey("status_bar_shade_strength")
		val BIRTHDAY_CELEBRATION_ENABLED = booleanPreferencesKey("birthday_celebration_enabled")
		val BIRTHDAY_DATE = stringPreferencesKey("birthday_date")
		val BIRTHDAY_EVERY_DAY = booleanPreferencesKey("birthday_every_day")
		val SEASONAL_CELEBRATIONS_ENABLED = booleanPreferencesKey("seasonal_celebrations_enabled")
		val FORCE_HOLIDAY_CELEBRATION = booleanPreferencesKey("force_holiday_celebration")
		val FORCED_HOLIDAY_CELEBRATION = stringPreferencesKey("forced_holiday_celebration")
	}

	private suspend fun normalizedScenePreferences(original: Preferences): Preferences {
		val hasRetiredPreferences = original[Keys.LEGACY_UNLOCK_EFFECT_ENABLED] != null
		if (!hasRetiredPreferences && !needsNormalization(original)) {
			return original
		}

		return try {
			dataStore.edit {
				it.removeRetiredPreferences()
				it.normalizeSceneSelection()
			}
		} catch (_: IOException) {
			original.toMutablePreferences().apply {
				removeRetiredPreferences()
				normalizeSceneSelection()
			}
		}
	}

	val settings: Flow<AppSettings> = dataStore.data.map { original ->
		val preferences = normalizedScenePreferences(original)
		AppSettings(
			weatherProvider = enumOrDefault(preferences[Keys.WEATHER_PROVIDER], WeatherProviderType.entries, defaults.weatherProvider),
			weatherFallbackProvider = globalWeatherProviderOrDefault(preferences[Keys.WEATHER_FALLBACK_PROVIDER], defaults.weatherFallbackProvider),
			updateIntervalMinutes = preferences[Keys.UPDATE_INTERVAL_MINUTES] ?: defaults.updateIntervalMinutes,
			refreshOnUnlockEnabled = preferences[Keys.REFRESH_ON_UNLOCK_ENABLED] ?: defaults.refreshOnUnlockEnabled,
			hideStaleWeatherWarning = preferences[Keys.HIDE_STALE_WEATHER_WARNING] ?: defaults.hideStaleWeatherWarning,
			useDeviceLocation = preferences[Keys.USE_DEVICE_LOCATION] ?: defaults.useDeviceLocation,
			manualLatitude = preferences[Keys.MANUAL_LATITUDE],
			manualLongitude = preferences[Keys.MANUAL_LONGITUDE],
			manualLocationLabel = preferences[Keys.MANUAL_LOCATION_LABEL],
			backdropScene = enumOrDefault(preferences[Keys.BACKDROP_SCENE], BackdropScene.entries, defaults.backdropScene),
			showWeatherLabel = preferences[Keys.SHOW_WEATHER_LABEL] ?: defaults.showWeatherLabel,
			showLocationLabel = preferences[Keys.SHOW_LOCATION_LABEL] ?: defaults.showLocationLabel,
			temperatureUnit = enumOrDefault(preferences[Keys.TEMPERATURE_UNIT], TemperatureUnit.entries, defaults.temperatureUnit),
			frameRateCap = enumOrDefault(preferences[Keys.FRAME_RATE_CAP], FrameRateCap.entries, defaults.frameRateCap),
			animationIdleTimeout = enumOrDefault(preferences[Keys.ANIMATION_IDLE_TIMEOUT], AnimationIdleTimeout.entries, defaults.animationIdleTimeout),
			wallpaperScrollingEnabled = preferences[Keys.WALLPAPER_SCROLLING_ENABLED] ?: defaults.wallpaperScrollingEnabled,
			precipitationIntensityScale = preferences[Keys.PRECIPITATION_INTENSITY_SCALE] ?: defaults.precipitationIntensityScale,
			glassDropletsEnabled = preferences[Keys.GLASS_DROPLETS_ENABLED] ?: defaults.glassDropletsEnabled,
			frostOnGlassEnabled = preferences[Keys.FROST_ON_GLASS_ENABLED] ?: defaults.frostOnGlassEnabled,
			treesEnabled = preferences[Keys.TREES_ENABLED] ?: defaults.treesEnabled,
			grassEnabled = preferences[Keys.GRASS_ENABLED] ?: defaults.grassEnabled,
			goldenUndergrassEnabled = preferences[Keys.GOLDEN_UNDERGRASS_ENABLED] ?: defaults.goldenUndergrassEnabled,
			grassFlowersEnabled = preferences[Keys.GRASS_FLOWERS_ENABLED] ?: defaults.grassFlowersEnabled,
			grassHeightScale = normalizeGrassHeightScale(preferences[Keys.GRASS_HEIGHT_SCALE] ?: defaults.grassHeightScale),
			grassDensityScale = normalizeGrassDensityScale(preferences[Keys.GRASS_DENSITY_SCALE] ?: defaults.grassDensityScale),
			grassMovementScale = normalizeGrassMovementScale(preferences[Keys.GRASS_MOVEMENT_SCALE] ?: defaults.grassMovementScale),
			treeStyle = enumOrDefault(preferences[Keys.TREE_STYLE], TreeStyle.entries, defaults.treeStyle),
			treeSeason = storedTreeSeason(preferences),
			windIntensityScale = preferences[Keys.WIND_INTENSITY_SCALE] ?: defaults.windIntensityScale,
			cloudIntensityScale = preferences[Keys.CLOUD_INTENSITY_SCALE] ?: defaults.cloudIntensityScale,
			cloudSizeScale = normalizeCloudSizeScale(preferences[Keys.CLOUD_SIZE_SCALE] ?: defaults.cloudSizeScale),
			cloudCountScale = (preferences[Keys.CLOUD_COUNT_SCALE] ?: defaults.cloudCountScale).coerceIn(CLOUD_COUNT_SCALE_RANGE.start, CLOUD_COUNT_SCALE_RANGE.endInclusive),
			cloudContrastScale = (preferences[Keys.CLOUD_CONTRAST_SCALE] ?: defaults.cloudContrastScale).coerceIn(CLOUD_CONTRAST_SCALE_RANGE.start, CLOUD_CONTRAST_SCALE_RANGE.endInclusive),
			skyBrightnessScale = (preferences[Keys.SKY_BRIGHTNESS_SCALE] ?: defaults.skyBrightnessScale).coerceIn(SKY_BRIGHTNESS_SCALE_RANGE.start, SKY_BRIGHTNESS_SCALE_RANGE.endInclusive),
			nightBrightnessScale = (preferences[Keys.NIGHT_BRIGHTNESS_SCALE] ?: defaults.nightBrightnessScale).coerceIn(NIGHT_BRIGHTNESS_SCALE_RANGE.start, NIGHT_BRIGHTNESS_SCALE_RANGE.endInclusive),
			skySaturationScale = (preferences[Keys.SKY_SATURATION_SCALE] ?: defaults.skySaturationScale).coerceIn(SKY_SATURATION_SCALE_RANGE.start, SKY_SATURATION_SCALE_RANGE.endInclusive),
			skyColorPreset = enumOrDefault(preferences[Keys.SKY_COLOR_PRESET], SkyColorPreset.entries, defaults.skyColorPreset),
			skyGreetingsEnabled = preferences[Keys.SKY_GREETINGS_ENABLED] ?: defaults.skyGreetingsEnabled,
			skyGreetingDurationSeconds = normalizeSkyGreetingDurationSeconds(preferences[Keys.SKY_GREETING_DURATION_SECONDS] ?: defaults.skyGreetingDurationSeconds),
			skyGreetingVerticalPosition = normalizeSkyGreetingVerticalPosition(preferences[Keys.SKY_GREETING_VERTICAL_POSITION] ?: defaults.skyGreetingVerticalPosition),
			customSkyGradient = storedCustomSkyGradient(preferences),
			sunVisible = preferences[Keys.SUN_VISIBLE] ?: defaults.sunVisible,
			moonVisible = preferences[Keys.MOON_VISIBLE] ?: defaults.moonVisible,
			sunSizeScale = (preferences[Keys.SUN_SIZE_SCALE] ?: defaults.sunSizeScale).coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive),
			sunOpacity = normalizeSunOpacity(preferences[Keys.SUN_OPACITY] ?: defaults.sunOpacity),
			sunHorizontalPosition = normalizeSunHorizontalPosition(preferences[Keys.SUN_HORIZONTAL_POSITION] ?: defaults.sunHorizontalPosition),
			sunVerticalOffset = normalizeSunVerticalOffset(preferences[Keys.SUN_VERTICAL_OFFSET] ?: defaults.sunVerticalOffset),
			celestialPath = CelestialPath.fromStored(preferences[Keys.CELESTIAL_ARC_ENABLED] == true, preferences[Keys.TOP_EDGE_ARC] == true),
			moonTopEdgeArc = preferences[Keys.MOON_TOP_EDGE_ARC] ?: defaults.moonTopEdgeArc,
			sunriseOffsetMinutes = normalizeSolarOffsetMinutes(preferences[Keys.SUNRISE_OFFSET_MINUTES] ?: defaults.sunriseOffsetMinutes),
			sunsetOffsetMinutes = normalizeSolarOffsetMinutes(preferences[Keys.SUNSET_OFFSET_MINUTES] ?: defaults.sunsetOffsetMinutes),
			moonSizeScale = normalizeMoonSizeScale(preferences[Keys.MOON_SIZE_SCALE] ?: defaults.moonSizeScale),
			moonOpacity = normalizeMoonOpacity(preferences[Keys.MOON_OPACITY] ?: defaults.moonOpacity),
			sunColorPreset = enumOrDefault(preferences[Keys.SUN_COLOR_PRESET], SunColorPreset.entries, defaults.sunColorPreset),
			sunStyle = enumOrDefault(preferences[Keys.SUN_STYLE], SunStyle.entries, defaults.sunStyle),
			sunbeamMode = enumOrDefault(preferences[Keys.SUNBEAM_MODE], SunbeamMode.entries, defaults.sunbeamMode),
			lensFlareEnabled = preferences[Keys.LENS_FLARE_ENABLED] ?: defaults.lensFlareEnabled,
			rainbowSizeScale = normalizeRainbowSizeScale(preferences[Keys.RAINBOW_SIZE_SCALE] ?: defaults.rainbowSizeScale),
			lensFlareMotionEnabled = preferences[Keys.LENS_FLARE_MOTION_ENABLED] ?: defaults.lensFlareMotionEnabled,
			distantAircraftEnabled = preferences[Keys.DISTANT_AIRCRAFT_ENABLED] ?: defaults.distantAircraftEnabled,
			contrailStyle = enumOrDefault(preferences[Keys.CONTRAIL_STYLE], ContrailStyle.entries, defaults.contrailStyle),
			butterfliesEnabled = preferences[Keys.BUTTERFLIES_ENABLED] ?: defaults.butterfliesEnabled,
			beesEnabled = preferences[Keys.BEES_ENABLED] ?: defaults.beesEnabled,
			firefliesEnabled = preferences[Keys.FIREFLIES_ENABLED] ?: defaults.firefliesEnabled,
			hotAirBalloonsEnabled = preferences[Keys.HOT_AIR_BALLOONS_ENABLED] ?: defaults.hotAirBalloonsEnabled,
			pollenEnabled = preferences[Keys.POLLEN_ENABLED] ?: defaults.pollenEnabled,
			groundHazeEnabled = preferences[Keys.GROUND_HAZE_ENABLED] ?: defaults.groundHazeEnabled,
			sceneryVerticalOffset = normalizeSceneryVerticalOffset(preferences[Keys.SCENERY_VERTICAL_OFFSET] ?: defaults.sceneryVerticalOffset),
			groundHazeIntensityScale = normalizeGroundHazeIntensityScale(preferences[Keys.GROUND_HAZE_INTENSITY_SCALE] ?: defaults.groundHazeIntensityScale),
			countrysideSmokeEnabled = preferences[Keys.COUNTRYSIDE_SMOKE_ENABLED] ?: defaults.countrysideSmokeEnabled,
			woodenSwingEnabled = preferences[Keys.WOODEN_SWING_ENABLED] ?: defaults.woodenSwingEnabled,
			woodenBenchEnabled = preferences[Keys.WOODEN_BENCH_ENABLED] ?: defaults.woodenBenchEnabled,
			loneTreeWalkerEnabled = preferences[Keys.LONE_TREE_WALKER_ENABLED] ?: defaults.loneTreeWalkerEnabled,
			walkerPauseSeconds = normalizeWalkerPauseSeconds(preferences[Keys.WALKER_PAUSE_SECONDS] ?: defaults.walkerPauseSeconds),
			walkerSwingVisitEnabled = preferences[Keys.WALKER_SWING_VISIT_ENABLED] ?: defaults.walkerSwingVisitEnabled,
			walkerBenchVisitEnabled = preferences[Keys.WALKER_BENCH_VISIT_ENABLED] ?: defaults.walkerBenchVisitEnabled,
			villageAnimalsEnabled = preferences[Keys.VILLAGE_ANIMALS_ENABLED] ?: defaults.villageAnimalsEnabled,
			villageGrandparentsEnabled = preferences[Keys.VILLAGE_GRANDPARENTS_ENABLED] ?: defaults.villageGrandparentsEnabled,
			birdFlockSize = enumOrDefault(preferences[Keys.BIRD_FLOCK_SIZE], BirdFlockSize.entries, defaults.birdFlockSize),
			birdAppearanceInterval = enumOrDefault(preferences[Keys.BIRD_APPEARANCE_INTERVAL], BirdAppearanceInterval.entries, defaults.birdAppearanceInterval),
			sceneSimulatorEnabled = preferences[Keys.SCENE_SIMULATOR_ENABLED] ?: defaults.sceneSimulatorEnabled,
			sceneMode = storedSceneMode(preferences),
			weatherOverrideTiming = storedOverrideTiming(preferences),
			sceneSimulatorPresetIndex = (preferences[Keys.SCENE_SIMULATOR_PRESET_INDEX] ?: defaults.sceneSimulatorPresetIndex).coerceAtLeast(0),
			sceneSimulatorDayPhase = enumOrDefault(preferences[Keys.SCENE_SIMULATOR_DAY_PHASE], DayPhase.entries, defaults.sceneSimulatorDayPhase),
			sceneSimulatorCelestialProgress = (preferences[Keys.SCENE_SIMULATOR_CELESTIAL_PROGRESS] ?: defaults.sceneSimulatorCelestialProgress).coerceIn(0f, 1f),
			labelVerticalPosition = (preferences[Keys.LABEL_VERTICAL_POSITION] ?: defaults.labelVerticalPosition).coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive),
			wallpaperDimmingStrength = normalizeReadabilityStrength(preferences[Keys.WALLPAPER_DIMMING_STRENGTH] ?: defaults.wallpaperDimmingStrength),
			statusBarShadeStrength = normalizeReadabilityStrength(preferences[Keys.STATUS_BAR_SHADE_STRENGTH] ?: defaults.statusBarShadeStrength),
			birthdayCelebrationEnabled = preferences[Keys.BIRTHDAY_CELEBRATION_ENABLED] ?: defaults.birthdayCelebrationEnabled,
			birthdayDate = storedBirthdayDate(preferences[Keys.BIRTHDAY_DATE]),
			birthdayEveryDay = preferences[Keys.BIRTHDAY_EVERY_DAY] ?: defaults.birthdayEveryDay,
			seasonalCelebrationsEnabled = preferences[Keys.SEASONAL_CELEBRATIONS_ENABLED] ?: defaults.seasonalCelebrationsEnabled,
			forceHolidayCelebration = preferences[Keys.FORCE_HOLIDAY_CELEBRATION] ?: defaults.forceHolidayCelebration,
			forcedHolidayCelebration = enumOrDefault(preferences[Keys.FORCED_HOLIDAY_CELEBRATION], HolidayCelebration.entries, defaults.forcedHolidayCelebration)
		)
	}


	suspend fun update(mutations: List<SettingsMutation>) {
		if (mutations.isEmpty()) {
			return
		}

		dataStore.edit { preferences ->
			preferences.removeRetiredPreferences()
			preferences.normalizeSceneSelection()
			// The production DataStore migration already initializes this key; preserve the same behavior in unmigrated test stores.
			if (preferences[Keys.TREE_SEASON] == null) {
				preferences[Keys.TREE_SEASON] = storedTreeSeason(preferences).name
			}

			val oldLatitude = preferences[Keys.MANUAL_LATITUDE]
			val oldLongitude = preferences[Keys.MANUAL_LONGITUDE]
			val oldDevice = (preferences[Keys.USE_DEVICE_LOCATION] ?: defaults.useDeviceLocation) || oldLatitude == null || oldLongitude == null

			mutations.forEach { mutation ->
				preferences.applyMutation(mutation)
			}

			val newDevice = (preferences[Keys.USE_DEVICE_LOCATION] ?: defaults.useDeviceLocation) || preferences[Keys.MANUAL_LATITUDE] == null || preferences[Keys.MANUAL_LONGITUDE] == null
			val locationChanged = oldDevice != newDevice || (!oldDevice && !newDevice && (oldLatitude != preferences[Keys.MANUAL_LATITUDE] || oldLongitude != preferences[Keys.MANUAL_LONGITUDE]))
			if (locationChanged && storedSceneMode(preferences) == SceneMode.WEATHER_OVERRIDE) {
				preferences.selectSceneMode(SceneMode.LIVE)
			}
		}
	}

	internal suspend fun clearRestoredWeatherOverride() {
		dataStore.edit { preferences ->
			if (storedSceneMode(preferences) == SceneMode.WEATHER_OVERRIDE) {
				preferences.selectSceneMode(SceneMode.LIVE)
			}
		}
	}

	suspend fun applyAppearancePreset(snapshot: AppearancePresetSnapshot) {
		dataStore.edit { preferences ->
			preferences.writeAppearancePreset(snapshot)
		}
	}

	internal suspend fun save(settings: AppSettings) {
		dataStore.edit { preferences ->
			preferences[Keys.WEATHER_PROVIDER] = settings.weatherProvider.name
			preferences[Keys.WEATHER_FALLBACK_PROVIDER] = settings.weatherFallbackProvider.takeIf { it.definition.isGlobal }?.name ?: defaults.weatherFallbackProvider.name
			preferences[Keys.UPDATE_INTERVAL_MINUTES] = settings.updateIntervalMinutes
			preferences[Keys.REFRESH_ON_UNLOCK_ENABLED] = settings.refreshOnUnlockEnabled
			preferences[Keys.HIDE_STALE_WEATHER_WARNING] = settings.hideStaleWeatherWarning
			preferences[Keys.USE_DEVICE_LOCATION] = settings.useDeviceLocation
			preferences.putOrRemove(Keys.MANUAL_LATITUDE, settings.manualLatitude)
			preferences.putOrRemove(Keys.MANUAL_LONGITUDE, settings.manualLongitude)
			preferences.putOrRemove(Keys.MANUAL_LOCATION_LABEL, settings.manualLocationLabel)
			preferences[Keys.BACKDROP_SCENE] = settings.backdropScene.name
			preferences[Keys.SHOW_WEATHER_LABEL] = settings.showWeatherLabel
			preferences[Keys.SHOW_LOCATION_LABEL] = settings.showLocationLabel
			preferences[Keys.TEMPERATURE_UNIT] = settings.temperatureUnit.name
			preferences[Keys.FRAME_RATE_CAP] = settings.frameRateCap.name
			preferences[Keys.ANIMATION_IDLE_TIMEOUT] = settings.animationIdleTimeout.name
			preferences[Keys.WALLPAPER_SCROLLING_ENABLED] = settings.wallpaperScrollingEnabled
			preferences.remove(Keys.LEGACY_UNLOCK_EFFECT_ENABLED)
			preferences[Keys.PRECIPITATION_INTENSITY_SCALE] = settings.precipitationIntensityScale
			preferences[Keys.GLASS_DROPLETS_ENABLED] = settings.glassDropletsEnabled
			preferences[Keys.FROST_ON_GLASS_ENABLED] = settings.frostOnGlassEnabled
			preferences[Keys.TREES_ENABLED] = settings.treesEnabled
			preferences[Keys.GRASS_ENABLED] = settings.grassEnabled
			preferences[Keys.GOLDEN_UNDERGRASS_ENABLED] = settings.goldenUndergrassEnabled
			preferences[Keys.GRASS_FLOWERS_ENABLED] = settings.grassFlowersEnabled
			preferences[Keys.GRASS_HEIGHT_SCALE] = normalizeGrassHeightScale(settings.grassHeightScale)
			preferences[Keys.GRASS_DENSITY_SCALE] = normalizeGrassDensityScale(settings.grassDensityScale)
			preferences[Keys.GRASS_MOVEMENT_SCALE] = normalizeGrassMovementScale(settings.grassMovementScale)
			preferences[Keys.TREE_STYLE] = settings.treeStyle.name
			preferences[Keys.TREE_SEASON] = settings.treeSeason.name
			preferences[Keys.WIND_INTENSITY_SCALE] = settings.windIntensityScale
			preferences[Keys.CLOUD_INTENSITY_SCALE] = settings.cloudIntensityScale
			preferences[Keys.CLOUD_SIZE_SCALE] = normalizeCloudSizeScale(settings.cloudSizeScale)
			preferences[Keys.CLOUD_COUNT_SCALE] = settings.cloudCountScale.coerceIn(CLOUD_COUNT_SCALE_RANGE.start, CLOUD_COUNT_SCALE_RANGE.endInclusive)
			preferences[Keys.CLOUD_CONTRAST_SCALE] = settings.cloudContrastScale.coerceIn(CLOUD_CONTRAST_SCALE_RANGE.start, CLOUD_CONTRAST_SCALE_RANGE.endInclusive)
			preferences[Keys.SKY_BRIGHTNESS_SCALE] = settings.skyBrightnessScale.coerceIn(SKY_BRIGHTNESS_SCALE_RANGE.start, SKY_BRIGHTNESS_SCALE_RANGE.endInclusive)
			preferences[Keys.NIGHT_BRIGHTNESS_SCALE] = settings.nightBrightnessScale.coerceIn(NIGHT_BRIGHTNESS_SCALE_RANGE.start, NIGHT_BRIGHTNESS_SCALE_RANGE.endInclusive)
			preferences[Keys.SKY_SATURATION_SCALE] = settings.skySaturationScale.coerceIn(SKY_SATURATION_SCALE_RANGE.start, SKY_SATURATION_SCALE_RANGE.endInclusive)
			preferences[Keys.SKY_COLOR_PRESET] = settings.skyColorPreset.name
			preferences[Keys.SKY_GREETINGS_ENABLED] = settings.skyGreetingsEnabled
			preferences[Keys.SKY_GREETING_DURATION_SECONDS] = normalizeSkyGreetingDurationSeconds(settings.skyGreetingDurationSeconds)
			preferences[Keys.SKY_GREETING_VERTICAL_POSITION] = normalizeSkyGreetingVerticalPosition(settings.skyGreetingVerticalPosition)
			preferences[Keys.CUSTOM_SKY_GRADIENT] = json.encodeToString(settings.customSkyGradient.normalized())
			preferences[Keys.SUN_VISIBLE] = settings.sunVisible
			preferences[Keys.MOON_VISIBLE] = settings.moonVisible
			preferences[Keys.SUN_SIZE_SCALE] = settings.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
			preferences[Keys.SUN_OPACITY] = normalizeSunOpacity(settings.sunOpacity)
			preferences[Keys.SUN_HORIZONTAL_POSITION] = normalizeSunHorizontalPosition(settings.sunHorizontalPosition)
			preferences[Keys.SUN_VERTICAL_OFFSET] = normalizeSunVerticalOffset(settings.sunVerticalOffset)
			preferences.writeCelestialPath(settings.celestialPath)
			preferences[Keys.MOON_TOP_EDGE_ARC] = settings.moonTopEdgeArc
			preferences[Keys.SUNRISE_OFFSET_MINUTES] = normalizeSolarOffsetMinutes(settings.sunriseOffsetMinutes)
			preferences[Keys.SUNSET_OFFSET_MINUTES] = normalizeSolarOffsetMinutes(settings.sunsetOffsetMinutes)
			preferences[Keys.MOON_SIZE_SCALE] = normalizeMoonSizeScale(settings.moonSizeScale)
			preferences[Keys.MOON_OPACITY] = normalizeMoonOpacity(settings.moonOpacity)
			preferences[Keys.SUN_COLOR_PRESET] = settings.sunColorPreset.name
			preferences[Keys.SUN_STYLE] = settings.sunStyle.name
			preferences[Keys.SUNBEAM_MODE] = settings.sunbeamMode.name
			preferences[Keys.LENS_FLARE_ENABLED] = settings.lensFlareEnabled
			preferences[Keys.RAINBOW_SIZE_SCALE] = normalizeRainbowSizeScale(settings.rainbowSizeScale)
			preferences[Keys.LENS_FLARE_MOTION_ENABLED] = settings.lensFlareMotionEnabled
			preferences[Keys.DISTANT_AIRCRAFT_ENABLED] = settings.distantAircraftEnabled
			preferences[Keys.CONTRAIL_STYLE] = settings.contrailStyle.name
			preferences[Keys.BUTTERFLIES_ENABLED] = settings.butterfliesEnabled
			preferences[Keys.BEES_ENABLED] = settings.beesEnabled
			preferences[Keys.FIREFLIES_ENABLED] = settings.firefliesEnabled
			preferences[Keys.HOT_AIR_BALLOONS_ENABLED] = settings.hotAirBalloonsEnabled
			preferences[Keys.POLLEN_ENABLED] = settings.pollenEnabled
			preferences[Keys.GROUND_HAZE_ENABLED] = settings.groundHazeEnabled
			preferences[Keys.SCENERY_VERTICAL_OFFSET] = normalizeSceneryVerticalOffset(settings.sceneryVerticalOffset)
			preferences[Keys.GROUND_HAZE_INTENSITY_SCALE] = normalizeGroundHazeIntensityScale(settings.groundHazeIntensityScale)
			preferences[Keys.COUNTRYSIDE_SMOKE_ENABLED] = settings.countrysideSmokeEnabled
			preferences[Keys.WOODEN_SWING_ENABLED] = settings.woodenSwingEnabled
			preferences[Keys.WOODEN_BENCH_ENABLED] = settings.woodenBenchEnabled
			preferences[Keys.LONE_TREE_WALKER_ENABLED] = settings.loneTreeWalkerEnabled
			preferences[Keys.WALKER_PAUSE_SECONDS] = normalizeWalkerPauseSeconds(settings.walkerPauseSeconds)
			preferences[Keys.WALKER_SWING_VISIT_ENABLED] = settings.walkerSwingVisitEnabled
			preferences[Keys.WALKER_BENCH_VISIT_ENABLED] = settings.walkerBenchVisitEnabled
			preferences[Keys.VILLAGE_ANIMALS_ENABLED] = settings.villageAnimalsEnabled
			preferences[Keys.VILLAGE_GRANDPARENTS_ENABLED] = settings.villageGrandparentsEnabled
			preferences[Keys.BIRD_FLOCK_SIZE] = settings.birdFlockSize.name
			preferences[Keys.BIRD_APPEARANCE_INTERVAL] = settings.birdAppearanceInterval.name
			preferences[Keys.SCENE_SIMULATOR_ENABLED] = settings.sceneSimulatorEnabled
			preferences[Keys.SCENE_MODE] = settings.sceneMode.name
			preferences.writeOverrideTiming(settings.weatherOverrideTiming)
			preferences[Keys.SCENE_SIMULATOR_PRESET_INDEX] = settings.sceneSimulatorPresetIndex
			preferences[Keys.SCENE_SIMULATOR_DAY_PHASE] = settings.sceneSimulatorDayPhase.name
			preferences[Keys.SCENE_SIMULATOR_CELESTIAL_PROGRESS] = settings.sceneSimulatorCelestialProgress.coerceIn(0f, 1f)
			preferences[Keys.LABEL_VERTICAL_POSITION] = settings.labelVerticalPosition.coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive)
			preferences[Keys.WALLPAPER_DIMMING_STRENGTH] = normalizeReadabilityStrength(settings.wallpaperDimmingStrength)
			preferences[Keys.STATUS_BAR_SHADE_STRENGTH] = normalizeReadabilityStrength(settings.statusBarShadeStrength)
			preferences[Keys.BIRTHDAY_CELEBRATION_ENABLED] = settings.birthdayCelebrationEnabled
			preferences.putOrRemove(Keys.BIRTHDAY_DATE, settings.birthdayDate?.toString())
			preferences[Keys.BIRTHDAY_EVERY_DAY] = settings.birthdayEveryDay
			preferences[Keys.SEASONAL_CELEBRATIONS_ENABLED] = settings.seasonalCelebrationsEnabled
			preferences[Keys.FORCE_HOLIDAY_CELEBRATION] = settings.forceHolidayCelebration
			preferences[Keys.FORCED_HOLIDAY_CELEBRATION] = settings.forcedHolidayCelebration.name
		}
	}

	private fun MutablePreferences.applyMutation(mutation: SettingsMutation) {
		when (mutation) {
			is SettingsMutation.WeatherProvider -> this[Keys.WEATHER_PROVIDER] = mutation.value.name
			is SettingsMutation.WeatherFallbackProvider -> this[Keys.WEATHER_FALLBACK_PROVIDER] = mutation.value.takeIf { it.definition.isGlobal }?.name ?: defaults.weatherFallbackProvider.name
			is SettingsMutation.UpdateIntervalMinutes -> this[Keys.UPDATE_INTERVAL_MINUTES] = mutation.value
			is SettingsMutation.RefreshOnUnlock -> this[Keys.REFRESH_ON_UNLOCK_ENABLED] = mutation.enabled
			is SettingsMutation.HideStaleWeatherWarning -> this[Keys.HIDE_STALE_WEATHER_WARNING] = mutation.enabled
			is SettingsMutation.UseDeviceLocation -> this[Keys.USE_DEVICE_LOCATION] = mutation.enabled
			is SettingsMutation.ManualLocation -> {
				this[Keys.USE_DEVICE_LOCATION] = false
				this[Keys.MANUAL_LATITUDE] = mutation.latitude
				this[Keys.MANUAL_LONGITUDE] = mutation.longitude
				putOrRemove(Keys.MANUAL_LOCATION_LABEL, mutation.label)
			}
			SettingsMutation.ClearManualLocation -> {
				remove(Keys.MANUAL_LATITUDE)
				remove(Keys.MANUAL_LONGITUDE)
				remove(Keys.MANUAL_LOCATION_LABEL)
			}
			is SettingsMutation.Backdrop -> this[Keys.BACKDROP_SCENE] = mutation.value.name
			is SettingsMutation.ShowWeatherLabel -> this[Keys.SHOW_WEATHER_LABEL] = mutation.enabled
			is SettingsMutation.ShowLocationLabel -> this[Keys.SHOW_LOCATION_LABEL] = mutation.enabled
			is SettingsMutation.TemperatureUnitValue -> this[Keys.TEMPERATURE_UNIT] = mutation.value.name
			is SettingsMutation.FrameRate -> this[Keys.FRAME_RATE_CAP] = mutation.value.name
			is SettingsMutation.AnimationIdleTimeoutValue -> this[Keys.ANIMATION_IDLE_TIMEOUT] = mutation.value.name
			is SettingsMutation.WallpaperScrolling -> this[Keys.WALLPAPER_SCROLLING_ENABLED] = mutation.enabled
			is SettingsMutation.PrecipitationIntensity -> this[Keys.PRECIPITATION_INTENSITY_SCALE] = mutation.value
			is SettingsMutation.GlassDropletsEnabled -> this[Keys.GLASS_DROPLETS_ENABLED] = mutation.enabled
			is SettingsMutation.FrostOnGlassEnabled -> this[Keys.FROST_ON_GLASS_ENABLED] = mutation.enabled
			is SettingsMutation.TreesEnabled -> this[Keys.TREES_ENABLED] = mutation.enabled
			is SettingsMutation.GrassEnabled -> this[Keys.GRASS_ENABLED] = mutation.enabled
			is SettingsMutation.GoldenUndergrassEnabled -> this[Keys.GOLDEN_UNDERGRASS_ENABLED] = mutation.enabled
			is SettingsMutation.GrassFlowersEnabled -> this[Keys.GRASS_FLOWERS_ENABLED] = mutation.enabled
			is SettingsMutation.GrassHeight -> this[Keys.GRASS_HEIGHT_SCALE] = normalizeGrassHeightScale(mutation.value)
			is SettingsMutation.GrassDensity -> this[Keys.GRASS_DENSITY_SCALE] = normalizeGrassDensityScale(mutation.value)
			is SettingsMutation.GrassMovement -> this[Keys.GRASS_MOVEMENT_SCALE] = normalizeGrassMovementScale(mutation.value)
			is SettingsMutation.TreeStyle -> this[Keys.TREE_STYLE] = mutation.value.name
			is SettingsMutation.TreeSeason -> this[Keys.TREE_SEASON] = mutation.value.name
			is SettingsMutation.WindIntensity -> this[Keys.WIND_INTENSITY_SCALE] = mutation.value
			is SettingsMutation.CloudIntensity -> this[Keys.CLOUD_INTENSITY_SCALE] = mutation.value
			is SettingsMutation.CloudSize -> this[Keys.CLOUD_SIZE_SCALE] = normalizeCloudSizeScale(mutation.value)
			is SettingsMutation.CloudCount -> this[Keys.CLOUD_COUNT_SCALE] = mutation.value.coerceIn(CLOUD_COUNT_SCALE_RANGE.start, CLOUD_COUNT_SCALE_RANGE.endInclusive)
			is SettingsMutation.CloudContrast -> this[Keys.CLOUD_CONTRAST_SCALE] = mutation.value.coerceIn(CLOUD_CONTRAST_SCALE_RANGE.start, CLOUD_CONTRAST_SCALE_RANGE.endInclusive)
			is SettingsMutation.SkyBrightness -> this[Keys.SKY_BRIGHTNESS_SCALE] = mutation.value.coerceIn(SKY_BRIGHTNESS_SCALE_RANGE.start, SKY_BRIGHTNESS_SCALE_RANGE.endInclusive)
			is SettingsMutation.NightBrightness -> this[Keys.NIGHT_BRIGHTNESS_SCALE] = mutation.value.coerceIn(NIGHT_BRIGHTNESS_SCALE_RANGE.start, NIGHT_BRIGHTNESS_SCALE_RANGE.endInclusive)
			is SettingsMutation.SkySaturation -> this[Keys.SKY_SATURATION_SCALE] = mutation.value.coerceIn(SKY_SATURATION_SCALE_RANGE.start, SKY_SATURATION_SCALE_RANGE.endInclusive)
			is SettingsMutation.SkyColor -> this[Keys.SKY_COLOR_PRESET] = mutation.value.name
			is SettingsMutation.SkyGreetingsEnabled -> this[Keys.SKY_GREETINGS_ENABLED] = mutation.enabled
			is SettingsMutation.SkyGreetingDurationSeconds -> this[Keys.SKY_GREETING_DURATION_SECONDS] = normalizeSkyGreetingDurationSeconds(mutation.value)
			is SettingsMutation.SkyGreetingVerticalPosition -> this[Keys.SKY_GREETING_VERTICAL_POSITION] = normalizeSkyGreetingVerticalPosition(mutation.value)
			is SettingsMutation.CustomSky -> this[Keys.CUSTOM_SKY_GRADIENT] = json.encodeToString(mutation.value.normalized())
			is SettingsMutation.SunVisible -> this[Keys.SUN_VISIBLE] = mutation.visible
			is SettingsMutation.MoonVisible -> this[Keys.MOON_VISIBLE] = mutation.visible
			is SettingsMutation.SunSize -> this[Keys.SUN_SIZE_SCALE] = mutation.value.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
			is SettingsMutation.SunOpacity -> this[Keys.SUN_OPACITY] = normalizeSunOpacity(mutation.value)
			is SettingsMutation.SunHorizontalPosition -> this[Keys.SUN_HORIZONTAL_POSITION] = normalizeSunHorizontalPosition(mutation.value)
			is SettingsMutation.SunVerticalOffset -> this[Keys.SUN_VERTICAL_OFFSET] = normalizeSunVerticalOffset(mutation.value)
			is SettingsMutation.Path -> writeCelestialPath(mutation.value)
			is SettingsMutation.MoonTopEdgeArc -> this[Keys.MOON_TOP_EDGE_ARC] = mutation.enabled
			is SettingsMutation.SunriseOffsetMinutes -> this[Keys.SUNRISE_OFFSET_MINUTES] = normalizeSolarOffsetMinutes(mutation.value)
			is SettingsMutation.SunsetOffsetMinutes -> this[Keys.SUNSET_OFFSET_MINUTES] = normalizeSolarOffsetMinutes(mutation.value)
			is SettingsMutation.MoonSize -> this[Keys.MOON_SIZE_SCALE] = normalizeMoonSizeScale(mutation.value)
			is SettingsMutation.MoonOpacity -> this[Keys.MOON_OPACITY] = normalizeMoonOpacity(mutation.value)
			is SettingsMutation.SunColor -> this[Keys.SUN_COLOR_PRESET] = mutation.value.name
			is SettingsMutation.SunStyle -> this[Keys.SUN_STYLE] = mutation.value.name
			is SettingsMutation.SunbeamModeMutation -> this[Keys.SUNBEAM_MODE] = mutation.value.name
			is SettingsMutation.LensFlareEnabled -> this[Keys.LENS_FLARE_ENABLED] = mutation.enabled
			is SettingsMutation.RainbowSize -> this[Keys.RAINBOW_SIZE_SCALE] = normalizeRainbowSizeScale(mutation.value)
			is SettingsMutation.LensFlareMotionEnabled -> this[Keys.LENS_FLARE_MOTION_ENABLED] = mutation.enabled
			is SettingsMutation.DistantAircraftEnabled -> this[Keys.DISTANT_AIRCRAFT_ENABLED] = mutation.enabled
			is SettingsMutation.ContrailStyleSelection -> this[Keys.CONTRAIL_STYLE] = mutation.value.name
			is SettingsMutation.ButterfliesEnabled -> this[Keys.BUTTERFLIES_ENABLED] = mutation.enabled
			is SettingsMutation.BeesEnabled -> this[Keys.BEES_ENABLED] = mutation.enabled
			is SettingsMutation.FirefliesEnabled -> this[Keys.FIREFLIES_ENABLED] = mutation.enabled
			is SettingsMutation.HotAirBalloonsEnabled -> this[Keys.HOT_AIR_BALLOONS_ENABLED] = mutation.enabled
			is SettingsMutation.PollenEnabled -> this[Keys.POLLEN_ENABLED] = mutation.enabled
			is SettingsMutation.GroundHazeEnabled -> this[Keys.GROUND_HAZE_ENABLED] = mutation.enabled
			is SettingsMutation.SceneryVerticalOffset -> this[Keys.SCENERY_VERTICAL_OFFSET] = normalizeSceneryVerticalOffset(mutation.value)
			is SettingsMutation.GroundHazeIntensityScale -> this[Keys.GROUND_HAZE_INTENSITY_SCALE] = normalizeGroundHazeIntensityScale(mutation.value)
			is SettingsMutation.CountrysideSmokeEnabled -> this[Keys.COUNTRYSIDE_SMOKE_ENABLED] = mutation.enabled
			is SettingsMutation.WoodenSwingEnabled -> this[Keys.WOODEN_SWING_ENABLED] = mutation.enabled
			is SettingsMutation.WoodenBenchEnabled -> this[Keys.WOODEN_BENCH_ENABLED] = mutation.enabled
			is SettingsMutation.LoneTreeWalkerEnabled -> this[Keys.LONE_TREE_WALKER_ENABLED] = mutation.enabled
			is SettingsMutation.WalkerPauseSeconds -> this[Keys.WALKER_PAUSE_SECONDS] = normalizeWalkerPauseSeconds(mutation.value)
			is SettingsMutation.WalkerSwingVisitEnabled -> this[Keys.WALKER_SWING_VISIT_ENABLED] = mutation.enabled
			is SettingsMutation.WalkerBenchVisitEnabled -> this[Keys.WALKER_BENCH_VISIT_ENABLED] = mutation.enabled
			is SettingsMutation.VillageAnimalsEnabled -> this[Keys.VILLAGE_ANIMALS_ENABLED] = mutation.enabled
			is SettingsMutation.VillageGrandparentsEnabled -> this[Keys.VILLAGE_GRANDPARENTS_ENABLED] = mutation.enabled
			is SettingsMutation.BirdFlockSize -> this[Keys.BIRD_FLOCK_SIZE] = mutation.value.name
			is SettingsMutation.BirdAppearanceInterval -> this[Keys.BIRD_APPEARANCE_INTERVAL] = mutation.value.name
			is SettingsMutation.SceneSimulatorEnabled -> {
				if (!mutation.enabled && storedSceneMode(this) == SceneMode.FULL_SIMULATION) {
					selectSceneMode(SceneMode.LIVE)
				}

				this[Keys.SCENE_SIMULATOR_ENABLED] = mutation.enabled
			}
			is SettingsMutation.SceneModeSelection -> {
				require(mutation.mode != SceneMode.WEATHER_OVERRIDE)
				selectSceneMode(mutation.mode)
			}
			is SettingsMutation.SetWeatherOverride -> {
				val duration = mutation.durationMinutes?.let {
					require(it > 0)
					it.toLong() * 60_000L
				}

				val timing = duration?.let {
					val now = clock()
					WeatherOverrideTiming(it, now.wallTimeMillis + it, now.elapsedRealtimeMillis + it, now.bootCount, now.processToken)
				}

				this[Keys.SCENE_SIMULATOR_PRESET_INDEX] = mutation.index.coerceAtLeast(0)
				this[Keys.SCENE_MODE] = SceneMode.WEATHER_OVERRIDE.name
				writeOverrideTiming(timing)
			}
			SettingsMutation.ExpireWeatherOverride -> {
				val settings = AppSettings(sceneMode = storedSceneMode(this), weatherOverrideTiming = storedOverrideTiming(this))
				if (settings.sceneMode == SceneMode.WEATHER_OVERRIDE && (settings.weatherOverrideRemainingMillis(clock()) ?: Long.MAX_VALUE) <= 0L) {
					selectSceneMode(SceneMode.LIVE)
				}
			}
			is SettingsMutation.SceneSimulatorPresetIndex -> this[Keys.SCENE_SIMULATOR_PRESET_INDEX] = mutation.index.coerceAtLeast(0)
			is SettingsMutation.SceneSimulatorDayPhase -> this[Keys.SCENE_SIMULATOR_DAY_PHASE] = mutation.dayPhase.name
			is SettingsMutation.SceneSimulatorCelestialProgress -> this[Keys.SCENE_SIMULATOR_CELESTIAL_PROGRESS] = mutation.progress.coerceIn(0f, 1f)
			is SettingsMutation.LabelVerticalPosition -> this[Keys.LABEL_VERTICAL_POSITION] = mutation.value.coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive)
			is SettingsMutation.WallpaperDimmingStrength -> this[Keys.WALLPAPER_DIMMING_STRENGTH] = normalizeReadabilityStrength(mutation.value)
			is SettingsMutation.StatusBarShadeStrength -> this[Keys.STATUS_BAR_SHADE_STRENGTH] = normalizeReadabilityStrength(mutation.value)
			is SettingsMutation.BirthdayCelebrationEnabled -> this[Keys.BIRTHDAY_CELEBRATION_ENABLED] = mutation.enabled
			is SettingsMutation.BirthdayDate -> putOrRemove(Keys.BIRTHDAY_DATE, mutation.value?.toString())
			is SettingsMutation.BirthdayEveryDay -> this[Keys.BIRTHDAY_EVERY_DAY] = mutation.enabled
			is SettingsMutation.SeasonalCelebrationsEnabled -> this[Keys.SEASONAL_CELEBRATIONS_ENABLED] = mutation.enabled
			is SettingsMutation.ForceHolidayCelebration -> this[Keys.FORCE_HOLIDAY_CELEBRATION] = mutation.enabled
			is SettingsMutation.ForcedHolidayCelebration -> this[Keys.FORCED_HOLIDAY_CELEBRATION] = mutation.value.name
		}
	}

	private fun storedSceneMode(preferences: Preferences): SceneMode {
		val stored = preferences[Keys.SCENE_MODE]
		if (stored != null) {
			return enumOrDefault(stored, SceneMode.entries, SceneMode.LIVE)
		}

		return if (preferences[Keys.SCENE_SIMULATOR_ACTIVE] == true && (preferences[Keys.SCENE_SIMULATOR_ENABLED] == true || debugToolsAvailable)) { SceneMode.FULL_SIMULATION } else { SceneMode.LIVE }
	}

	private fun needsNormalization(preferences: Preferences): Boolean {
		if (preferences[Keys.SCENE_MODE] == null && preferences[Keys.SCENE_SIMULATOR_ACTIVE] != null) {
			return true
		}

		val timing = storedOverrideTiming(preferences) ?: return false
		if (storedSceneMode(preferences) != SceneMode.WEATHER_OVERRIDE) {
			return false
		}

		val now = clock()

		return !timing.usesElapsedClock(now)
	}

	private fun MutablePreferences.removeRetiredPreferences() {
		if (this[Keys.LEGACY_UNLOCK_EFFECT_ENABLED] == null) {
			return
		}

		if (this[Keys.TREE_SEASON] == null) {
			this[Keys.TREE_SEASON] = storedTreeSeason(this).name
		}

		remove(Keys.LEGACY_UNLOCK_EFFECT_ENABLED)
	}

	private fun MutablePreferences.normalizeSceneSelection() {
		if (this[Keys.SCENE_MODE] == null && this[Keys.SCENE_SIMULATOR_ACTIVE] != null) {
			this[Keys.SCENE_MODE] = storedSceneMode(this).name
		}

		val timing = storedOverrideTiming(this) ?: return
		if (storedSceneMode(this) != SceneMode.WEATHER_OVERRIDE) {
			return
		}

		val now = clock()
		if (timing.usesElapsedClock(now)) {
			return
		}

		val remaining = AppSettings(weatherOverrideTiming = timing).weatherOverrideRemainingMillis(now) ?: return
		if (remaining <= 0L) {
			selectSceneMode(SceneMode.LIVE)

			return
		}

		writeOverrideTiming(WeatherOverrideTiming(remaining, now.wallTimeMillis + remaining, now.elapsedRealtimeMillis + remaining, now.bootCount, now.processToken))
	}

	private fun storedOverrideTiming(preferences: Preferences): WeatherOverrideTiming? {
		val duration = preferences[Keys.OVERRIDE_DURATION] ?: return null
		val wall = preferences[Keys.OVERRIDE_WALL_DEADLINE] ?: return WeatherOverrideTiming(0L, 0L, 0L, null)
		val elapsed = preferences[Keys.OVERRIDE_ELAPSED_DEADLINE] ?: return WeatherOverrideTiming(0L, 0L, 0L, null)

		return WeatherOverrideTiming(duration.coerceAtLeast(0L), wall, elapsed, preferences[Keys.OVERRIDE_BOOT_COUNT], preferences[Keys.OVERRIDE_PROCESS_TOKEN])
	}

	private fun MutablePreferences.writeOverrideTiming(timing: WeatherOverrideTiming?) {
		putOrRemove(Keys.OVERRIDE_DURATION, timing?.durationMillis)
		putOrRemove(Keys.OVERRIDE_WALL_DEADLINE, timing?.wallDeadlineMillis)
		putOrRemove(Keys.OVERRIDE_ELAPSED_DEADLINE, timing?.elapsedDeadlineMillis)
		putOrRemove(Keys.OVERRIDE_BOOT_COUNT, timing?.bootCount)
		putOrRemove(Keys.OVERRIDE_PROCESS_TOKEN, timing?.processToken)
	}

	private fun MutablePreferences.selectSceneMode(mode: SceneMode) {
		this[Keys.SCENE_MODE] = mode.name
		writeOverrideTiming(null)
	}

	private fun MutablePreferences.writeCelestialPath(path: CelestialPath) {
		this[Keys.CELESTIAL_ARC_ENABLED] = path.movesAcrossSky
		this[Keys.TOP_EDGE_ARC] = path == CelestialPath.TOP_EDGE_ARC
	}

	private fun MutablePreferences.writeAppearancePreset(snapshot: AppearancePresetSnapshot) {
		this[Keys.BACKDROP_SCENE] = snapshot.backdropScene.name
		this[Keys.SHOW_WEATHER_LABEL] = snapshot.showWeatherLabel
		this[Keys.SHOW_LOCATION_LABEL] = snapshot.showLocationLabel
		this[Keys.PRECIPITATION_INTENSITY_SCALE] = snapshot.precipitationIntensityScale
		this[Keys.GLASS_DROPLETS_ENABLED] = snapshot.glassDropletsEnabled
		this[Keys.FROST_ON_GLASS_ENABLED] = snapshot.frostOnGlassEnabled
		this[Keys.TREES_ENABLED] = snapshot.treesEnabled
		this[Keys.GRASS_ENABLED] = snapshot.grassEnabled
		this[Keys.GOLDEN_UNDERGRASS_ENABLED] = snapshot.goldenUndergrassEnabled
		this[Keys.GRASS_FLOWERS_ENABLED] = snapshot.grassFlowersEnabled
		this[Keys.GRASS_HEIGHT_SCALE] = normalizeGrassHeightScale(snapshot.grassHeightScale)
		this[Keys.GRASS_DENSITY_SCALE] = normalizeGrassDensityScale(snapshot.grassDensityScale)
		this[Keys.GRASS_MOVEMENT_SCALE] = normalizeGrassMovementScale(snapshot.grassMovementScale)
		this[Keys.TREE_STYLE] = snapshot.treeStyle.name
		this[Keys.TREE_SEASON] = snapshot.treeSeason.name
		this[Keys.WIND_INTENSITY_SCALE] = snapshot.windIntensityScale
		this[Keys.CLOUD_INTENSITY_SCALE] = snapshot.cloudIntensityScale
		this[Keys.CLOUD_SIZE_SCALE] = normalizeCloudSizeScale(snapshot.cloudSizeScale)
		this[Keys.CLOUD_COUNT_SCALE] = snapshot.cloudCountScale.coerceIn(CLOUD_COUNT_SCALE_RANGE.start, CLOUD_COUNT_SCALE_RANGE.endInclusive)
		this[Keys.CLOUD_CONTRAST_SCALE] = snapshot.cloudContrastScale.coerceIn(CLOUD_CONTRAST_SCALE_RANGE.start, CLOUD_CONTRAST_SCALE_RANGE.endInclusive)
		this[Keys.SKY_BRIGHTNESS_SCALE] = snapshot.skyBrightnessScale.coerceIn(SKY_BRIGHTNESS_SCALE_RANGE.start, SKY_BRIGHTNESS_SCALE_RANGE.endInclusive)
		this[Keys.NIGHT_BRIGHTNESS_SCALE] = snapshot.nightBrightnessScale.coerceIn(NIGHT_BRIGHTNESS_SCALE_RANGE.start, NIGHT_BRIGHTNESS_SCALE_RANGE.endInclusive)
		this[Keys.SKY_SATURATION_SCALE] = snapshot.skySaturationScale.coerceIn(SKY_SATURATION_SCALE_RANGE.start, SKY_SATURATION_SCALE_RANGE.endInclusive)
		this[Keys.SKY_COLOR_PRESET] = snapshot.skyColorPreset.name
		this[Keys.SKY_GREETINGS_ENABLED] = snapshot.skyGreetingsEnabled
		this[Keys.SKY_GREETING_DURATION_SECONDS] = normalizeSkyGreetingDurationSeconds(snapshot.skyGreetingDurationSeconds)
		this[Keys.SKY_GREETING_VERTICAL_POSITION] = normalizeSkyGreetingVerticalPosition(snapshot.skyGreetingVerticalPosition)
		this[Keys.CUSTOM_SKY_GRADIENT] = json.encodeToString(snapshot.customSkyGradient.normalized())
		this[Keys.SUN_VISIBLE] = snapshot.sunVisible
		this[Keys.MOON_VISIBLE] = snapshot.moonVisible
		this[Keys.SUN_SIZE_SCALE] = snapshot.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
		this[Keys.SUN_OPACITY] = normalizeSunOpacity(snapshot.sunOpacity)
		this[Keys.SUN_HORIZONTAL_POSITION] = normalizeSunHorizontalPosition(snapshot.sunHorizontalPosition)
		this[Keys.SUN_VERTICAL_OFFSET] = normalizeSunVerticalOffset(snapshot.sunVerticalOffset)
		writeCelestialPath(snapshot.celestialPath)
		this[Keys.MOON_TOP_EDGE_ARC] = snapshot.moonTopEdgeArc
		this[Keys.SUNRISE_OFFSET_MINUTES] = normalizeSolarOffsetMinutes(snapshot.sunriseOffsetMinutes)
		this[Keys.SUNSET_OFFSET_MINUTES] = normalizeSolarOffsetMinutes(snapshot.sunsetOffsetMinutes)
		this[Keys.MOON_SIZE_SCALE] = normalizeMoonSizeScale(snapshot.moonSizeScale)
		this[Keys.MOON_OPACITY] = normalizeMoonOpacity(snapshot.moonOpacity)
		this[Keys.SUN_COLOR_PRESET] = snapshot.sunColorPreset.name
		this[Keys.SUN_STYLE] = snapshot.sunStyle.name
		this[Keys.SUNBEAM_MODE] = snapshot.sunbeamMode.name
		this[Keys.LENS_FLARE_ENABLED] = snapshot.lensFlareEnabled
		this[Keys.RAINBOW_SIZE_SCALE] = normalizeRainbowSizeScale(snapshot.rainbowSizeScale)
		this[Keys.LENS_FLARE_MOTION_ENABLED] = snapshot.lensFlareMotionEnabled
		this[Keys.DISTANT_AIRCRAFT_ENABLED] = snapshot.distantAircraftEnabled
		this[Keys.CONTRAIL_STYLE] = snapshot.contrailStyle.name
		this[Keys.BUTTERFLIES_ENABLED] = snapshot.butterfliesEnabled
		this[Keys.BEES_ENABLED] = snapshot.beesEnabled
		this[Keys.FIREFLIES_ENABLED] = snapshot.firefliesEnabled
		this[Keys.HOT_AIR_BALLOONS_ENABLED] = snapshot.hotAirBalloonsEnabled
		this[Keys.POLLEN_ENABLED] = snapshot.pollenEnabled
		this[Keys.GROUND_HAZE_ENABLED] = snapshot.groundHazeEnabled
		this[Keys.SCENERY_VERTICAL_OFFSET] = normalizeSceneryVerticalOffset(snapshot.sceneryVerticalOffset)
		this[Keys.GROUND_HAZE_INTENSITY_SCALE] = normalizeGroundHazeIntensityScale(snapshot.groundHazeIntensityScale)
		this[Keys.COUNTRYSIDE_SMOKE_ENABLED] = snapshot.countrysideSmokeEnabled
		this[Keys.WOODEN_SWING_ENABLED] = snapshot.woodenSwingEnabled
		this[Keys.WOODEN_BENCH_ENABLED] = snapshot.woodenBenchEnabled
		this[Keys.LONE_TREE_WALKER_ENABLED] = snapshot.loneTreeWalkerEnabled
		this[Keys.WALKER_PAUSE_SECONDS] = normalizeWalkerPauseSeconds(snapshot.walkerPauseSeconds)
		this[Keys.WALKER_SWING_VISIT_ENABLED] = snapshot.walkerSwingVisitEnabled
		this[Keys.WALKER_BENCH_VISIT_ENABLED] = snapshot.walkerBenchVisitEnabled
		this[Keys.VILLAGE_ANIMALS_ENABLED] = snapshot.villageAnimalsEnabled
		this[Keys.VILLAGE_GRANDPARENTS_ENABLED] = snapshot.villageGrandparentsEnabled
		this[Keys.BIRD_FLOCK_SIZE] = snapshot.birdFlockSize.name
		this[Keys.BIRD_APPEARANCE_INTERVAL] = snapshot.birdAppearanceInterval.name
		this[Keys.LABEL_VERTICAL_POSITION] = snapshot.labelVerticalPosition.coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive)
		this[Keys.WALLPAPER_DIMMING_STRENGTH] = normalizeReadabilityStrength(snapshot.wallpaperDimmingStrength)
		this[Keys.STATUS_BAR_SHADE_STRENGTH] = normalizeReadabilityStrength(snapshot.statusBarShadeStrength)
		this[Keys.SEASONAL_CELEBRATIONS_ENABLED] = snapshot.seasonalCelebrationsEnabled
	}

}

private fun storedBirthdayDate(value: String?): MonthDay? = try {
	value?.let(MonthDay::parse)
} catch (_: DateTimeParseException) {
	null
}

private fun globalWeatherProviderOrDefault(name: String?, default: WeatherProviderType): WeatherProviderType {
	val provider = enumOrDefault(name, WeatherProviderType.entries, default)

	return if (provider.definition.isGlobal) { provider } else { default }
}

private fun <T : Enum<T>> enumOrDefault(name: String?, values: Iterable<T>, default: T) = values.firstOrNull { it.name == name } ?: default

/** Writes [value] under [key], or clears the key when [value] is null, so cleared settings revert to their default on read. */
private fun <T> MutablePreferences.putOrRemove(key: Preferences.Key<T>, value: T?) {
	if (value != null) {
		this[key] = value
	} else {
		remove(key)
	}
}
