package xyz.attacktive.weatherd.domain.render

import androidx.annotation.StringRes
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.CLOUD_CONTRAST_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.CLOUD_COUNT_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.CustomSkyGradient
import xyz.attacktive.weatherd.domain.model.DEFAULT_LABEL_VERTICAL_POSITION
import xyz.attacktive.weatherd.domain.model.DEFAULT_SUN_HORIZONTAL_POSITION
import xyz.attacktive.weatherd.domain.model.DEFAULT_SUN_VERTICAL_OFFSET
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.LABEL_VERTICAL_POSITION_RANGE
import xyz.attacktive.weatherd.domain.model.NIGHT_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SKY_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_SATURATION_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.normalizeCloudSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeWalkerPauseSeconds
import xyz.attacktive.weatherd.domain.model.normalizeGrassDensityScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassHeightScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassMovementScale
import xyz.attacktive.weatherd.domain.model.normalizeSceneryVerticalOffset
import xyz.attacktive.weatherd.domain.model.normalizeGroundHazeIntensityScale
import xyz.attacktive.weatherd.domain.model.normalizeMoonOpacity
import xyz.attacktive.weatherd.domain.model.normalizeMoonSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeRainbowSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeReadabilityStrength
import xyz.attacktive.weatherd.domain.model.normalizeSolarOffsetMinutes
import xyz.attacktive.weatherd.domain.model.normalizeSunHorizontalPosition
import xyz.attacktive.weatherd.domain.model.normalizeSunVerticalOffset
import xyz.attacktive.weatherd.domain.model.normalizeSunOpacity
import xyz.attacktive.weatherd.domain.weather.SEVERITY_DRIZZLE
import xyz.attacktive.weatherd.domain.weather.SEVERITY_HEAVY
import xyz.attacktive.weatherd.domain.weather.SEVERITY_STEADY
import xyz.attacktive.weatherd.domain.weather.SEVERITY_STORM

/** A named feature combination for the debug scene picker; combined with a [DayPhase] via [debugSceneParams]. */
data class ScenePreset(
	val name: String,
	@StringRes val labelRes: Int,
	val cloudiness: Float,
	val cloudLayers: SceneCloudLayers? = null,
	val fogDensity: Float = 0f,
	val precipitation: Precipitation? = null,
	val thunder: Boolean = false,
	val windFactor: Float = 0.3f,
	val humidityHazeDensity: Float = 0f
)

/** Representative feature combinations covering every rendering branch, for previewing without a weather fetch. */
val SCENE_PRESETS = listOf(
	ScenePreset("CLEAR", R.string.weather_clear_sky, cloudiness = 0.05f),
	ScenePreset("MOSTLY CLEAR", R.string.weather_mainly_clear, cloudiness = 0.2f),
	ScenePreset("PARTLY CLOUDY", R.string.weather_partly_cloudy, cloudiness = 0.7f),
	ScenePreset("OVERCAST", R.string.weather_overcast, cloudiness = 0.85f),
	ScenePreset("FOG", R.string.weather_fog, cloudiness = 0.85f, fogDensity = 1f),
	ScenePreset("DRIZZLE", R.string.weather_drizzle, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.RAIN, SEVERITY_DRIZZLE, observed = 0.35f), windFactor = 0.45f),
	ScenePreset("RAIN", R.string.weather_rain, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.RAIN, SEVERITY_STEADY, observed = 0.65f), windFactor = 0.45f),
	ScenePreset("HEAVY RAIN", R.string.weather_heavy_rain, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.RAIN, SEVERITY_HEAVY, observed = 0.9f), windFactor = 0.65f),
	ScenePreset("SLEET", R.string.simulator_sleet, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.SLEET, SEVERITY_STEADY, observed = 0.65f), windFactor = 0.45f),
	ScenePreset("SNOW", R.string.weather_snow, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.SNOW, SEVERITY_STEADY, observed = 0.65f), windFactor = 0.45f),
	ScenePreset("HEAVY SNOW", R.string.weather_heavy_snow, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.SNOW, SEVERITY_HEAVY, observed = 0.9f), windFactor = 0.45f),
	ScenePreset("THUNDERSTORM", R.string.weather_thunderstorm, cloudiness = 0.75f, precipitation = Precipitation(PrecipitationKind.RAIN, SEVERITY_STORM, observed = 0.9f), thunder = true, windFactor = 0.85f),
	ScenePreset(
		"LOW CLOUDS",
		R.string.simulator_low_clouds,
		cloudiness = 0.8f,
		cloudLayers = SceneCloudLayers(low = 0.8f, mid = 0.05f, high = 0.05f)
	),
	ScenePreset(
		"MID CLOUDS",
		R.string.simulator_mid_clouds,
		cloudiness = 0.8f,
		cloudLayers = SceneCloudLayers(low = 0.05f, mid = 0.8f, high = 0.05f)
	),
	ScenePreset(
		"HIGH CLOUDS",
		R.string.simulator_high_clouds,
		cloudiness = 0.8f,
		cloudLayers = SceneCloudLayers(low = 0.05f, mid = 0.05f, high = 0.8f)
	),
	ScenePreset("HUMID HAZE", R.string.simulator_humid_haze, cloudiness = 0.05f, humidityHazeDensity = 0.25f)
)

/**
 * Combines a preset with a day phase and user scales into render parameters.
 * Debug mode is a weather simulator, so it pins the weather while carrying the user's display preferences for the renderer to apply.
 */
fun debugSceneParams(
	preset: ScenePreset,
	dayPhase: DayPhase,
	precipitationScale: Float = 1f,
	windScale: Float = 1f,
	cloudScale: Float = 1f,
	cloudSizeScale: Float = 1f,
	cloudCountScale: Float = 1f,
	cloudContrastScale: Float = 1f,
	skyBrightnessScale: Float = 1f,
	nightBrightnessScale: Float = 1f,
	skySaturationScale: Float = 1f,
	skyColorPreset: SkyColorPreset = SkyColorPreset.NATURAL,
	customSkyGradient: CustomSkyGradient = CustomSkyGradient(),
	moonPhase: Float = 0.5f,
	sunVisible: Boolean = true,
	moonVisible: Boolean = true,
	sunSizeScale: Float = 1f,
	sunOpacity: Float = 1f,
	moonSizeScale: Float = 1f,
	sunHorizontalPosition: Float = DEFAULT_SUN_HORIZONTAL_POSITION,
	sunVerticalOffset: Float = DEFAULT_SUN_VERTICAL_OFFSET,
	celestialPath: CelestialPath = CelestialPath.FIXED,
	sunriseOffsetMinutes: Int = 0,
	sunsetOffsetMinutes: Int = 0,
	moonOpacity: Float = 1f,
	moonTopEdgeArc: Boolean = false,
	sunColorPreset: SunColorPreset = SunColorPreset.NATURAL,
	sunStyle: SunStyle = SunStyle.CLASSIC,
	sunbeamMode: SunbeamMode = SunbeamMode.THROUGH_CLOUDS,
	lensFlareEnabled: Boolean = true,
	rainbowSizeScale: Float = 1f,
	celestialProgress: Float = 0.5f,
	lensFlareMotionEnabled: Boolean = false,
	distantAircraftEnabled: Boolean = true,
	contrailStyle: ContrailStyle = ContrailStyle.CLASSIC,
	butterfliesEnabled: Boolean = false,
	beesEnabled: Boolean = false,
	firefliesEnabled: Boolean = false,
	hotAirBalloonsEnabled: Boolean = false,
	pollenEnabled: Boolean = false,
	countrysideSmokeSlotStartEpochSeconds: Long? = null,
	woodenSwingEnabled: Boolean = false,
	loneTreeWalkerEnabled: Boolean = false,
	walkerPauseSeconds: Int = 45,
	walkerSwingVisitEnabled: Boolean = false,
	woodenBenchEnabled: Boolean = false,
	walkerBenchVisitEnabled: Boolean = false,
	walkerTrip: WalkerTripAnchor? = null,
	villageAnimalsEnabled: Boolean = false,
	villageGrandparentsEnabled: Boolean = false,
	glassDropletsEnabled: Boolean = false,
	frostOnGlassEnabled: Boolean = false,
	treesEnabled: Boolean = false,
	grassEnabled: Boolean = false,
	goldenUndergrassEnabled: Boolean = false,
	grassFlowersEnabled: Boolean = false,
	grassHeightScale: Float = 1f,
	grassDensityScale: Float = 1f,
	grassMovementScale: Float = 0.5f,
	groundHazeEnabled: Boolean = false,
	sceneryVerticalOffset: Float = 0f,
	groundHazeIntensityScale: Float = 1f,
	treeStyle: TreeStyle = TreeStyle.EVERGREEN,
	treeSeason: TreeSeason = TreeSeason.SPRING,
	labelVerticalPosition: Float = DEFAULT_LABEL_VERTICAL_POSITION,
	wallpaperDimmingStrength: Float = 0f,
	statusBarShadeStrength: Float = 0f,
	birdFlockSize: BirdFlockSize = BirdFlockSize.SMALL,
	birdAppearanceInterval: BirdAppearanceInterval = BirdAppearanceInterval.NATURAL,
	holidayCelebration: HolidayCelebration = HolidayCelebration.NONE,
	birthdayGreeting: String = "",
	backdropScene: BackdropScene = BackdropScene.NONE,
	photoRevision: Int = 0,
	overlayLabels: OverlayLabels? = null,
	edgeRayPhaseProgress: Float? = null,
	christmasTreeEnabled: Boolean = holidayCelebration == HolidayCelebration.CHRISTMAS,
	skyGreeting: SkyGreeting? = null
) = SceneParams(
	dayPhase = dayPhase,
	cloudiness = preset.cloudiness,
	fogDensity = preset.fogDensity,
	cloudLayers = preset.cloudLayers,
	precipitation = preset.precipitation,
	thunder = preset.thunder,
	windFactor = preset.windFactor,
	precipitationScale = precipitationScale,
	windScale = windScale,
	cloudScale = cloudScale,
	cloudSizeScale = normalizeCloudSizeScale(cloudSizeScale),
	cloudCountScale = cloudCountScale.coerceIn(CLOUD_COUNT_SCALE_RANGE.start, CLOUD_COUNT_SCALE_RANGE.endInclusive),
	cloudContrastScale = cloudContrastScale.coerceIn(CLOUD_CONTRAST_SCALE_RANGE.start, CLOUD_CONTRAST_SCALE_RANGE.endInclusive),
	skyBrightnessScale = skyBrightnessScale.coerceIn(SKY_BRIGHTNESS_SCALE_RANGE.start, SKY_BRIGHTNESS_SCALE_RANGE.endInclusive),
	nightBrightnessScale = nightBrightnessScale.coerceIn(NIGHT_BRIGHTNESS_SCALE_RANGE.start, NIGHT_BRIGHTNESS_SCALE_RANGE.endInclusive),
	skySaturationScale = skySaturationScale.coerceIn(SKY_SATURATION_SCALE_RANGE.start, SKY_SATURATION_SCALE_RANGE.endInclusive),
	skyColorPreset = skyColorPreset,
	customSkyGradient = customSkyGradient,
	moonPhase = moonPhase,
	sunVisible = sunVisible,
	moonVisible = moonVisible,
	sunSizeScale = sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive),
	sunOpacity = normalizeSunOpacity(sunOpacity),
	moonSizeScale = normalizeMoonSizeScale(moonSizeScale),
	sunHorizontalPosition = normalizeSunHorizontalPosition(sunHorizontalPosition),
	sunVerticalOffset = normalizeSunVerticalOffset(sunVerticalOffset),
	celestialPath = celestialPath,
	sunriseOffsetMinutes = normalizeSolarOffsetMinutes(sunriseOffsetMinutes),
	sunsetOffsetMinutes = normalizeSolarOffsetMinutes(sunsetOffsetMinutes),
	moonOpacity = normalizeMoonOpacity(moonOpacity),
	moonTopEdgeArc = moonTopEdgeArc,
	sunColorPreset = sunColorPreset,
	sunStyle = sunStyle,
	sunbeamMode = sunbeamMode,
	lensFlareEnabled = lensFlareEnabled,
	rainbowSizeScale = normalizeRainbowSizeScale(rainbowSizeScale),
	celestialProgress = celestialProgress,
	edgeRayPhaseProgress = edgeRayPhaseProgress,
	backdropScene = backdropScene,
	photoRevision = photoRevision,
	overlayLabels = overlayLabels,
	lensFlareMotionEnabled = lensFlareMotionEnabled,
	distantAircraftEnabled = distantAircraftEnabled,
	contrailStyle = contrailStyle,
	butterfliesEnabled = butterfliesEnabled,
	beesEnabled = beesEnabled,
	firefliesEnabled = firefliesEnabled,
	hotAirBalloonsEnabled = hotAirBalloonsEnabled,
	pollenEnabled = pollenEnabled,
	countrysideSmokeSlotStartEpochSeconds = countrysideSmokeSlotStartEpochSeconds,
	woodenSwingEnabled = woodenSwingEnabled,
	loneTreeWalkerEnabled = loneTreeWalkerEnabled,
	walkerPauseSeconds = normalizeWalkerPauseSeconds(walkerPauseSeconds),
	walkerSwingVisitEnabled = walkerSwingVisitEnabled,
	woodenBenchEnabled = woodenBenchEnabled,
	walkerBenchVisitEnabled = walkerBenchVisitEnabled,
	walkerTrip = walkerTrip,
	villageAnimalsEnabled = villageAnimalsEnabled,
	villageGrandparentsEnabled = villageGrandparentsEnabled,
	birdFlockSize = birdFlockSize,
	birdAppearanceInterval = birdAppearanceInterval,
	holidayCelebration = visibleHolidayCelebration(dayPhase, holidayCelebration),
	birthdayGreeting = birthdayGreeting,
	skyGreeting = skyGreeting,
	glassDropletsEnabled = glassDropletsEnabled,
	frostOnGlassEnabled = frostOnGlassEnabled,
	treesEnabled = treesEnabled,
	christmasTreeEnabled = christmasTreeEnabled,
	grassEnabled = grassEnabled,
	goldenUndergrassEnabled = goldenUndergrassEnabled,
	grassFlowersEnabled = grassFlowersEnabled,
	grassHeightScale = normalizeGrassHeightScale(grassHeightScale),
	grassDensityScale = normalizeGrassDensityScale(grassDensityScale),
	grassMovementScale = normalizeGrassMovementScale(grassMovementScale),
	groundHazeEnabled = groundHazeEnabled,
	sceneryVerticalOffset = normalizeSceneryVerticalOffset(sceneryVerticalOffset),
	groundHazeIntensityScale = normalizeGroundHazeIntensityScale(groundHazeIntensityScale),
	treeStyle = treeStyle,
	treeSeason = treeSeason,
	labelVerticalPosition = labelVerticalPosition.coerceIn(LABEL_VERTICAL_POSITION_RANGE.start, LABEL_VERTICAL_POSITION_RANGE.endInclusive),
	wallpaperDimmingStrength = normalizeReadabilityStrength(wallpaperDimmingStrength),
	statusBarShadeStrength = normalizeReadabilityStrength(statusBarShadeStrength),
	humidityHazeDensity = preset.humidityHazeDensity
)
