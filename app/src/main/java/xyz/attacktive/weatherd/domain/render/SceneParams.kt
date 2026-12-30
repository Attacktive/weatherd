package xyz.attacktive.weatherd.domain.render

import kotlin.math.pow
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
import xyz.attacktive.weatherd.domain.model.READABILITY_STRENGTH_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_SATURATION_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.WeatherSnapshot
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
import xyz.attacktive.weatherd.domain.weather.moonPhaseFor
import xyz.attacktive.weatherd.domain.weather.precipitationIntensity

private val DEFAULT_CUSTOM_SKY_GRADIENT = CustomSkyGradient()

/**
 * Everything the renderer needs, as orthogonal features rather than a scene taxonomy: lighting phase, continuous cloud cover, fog, what precipitates (if anything), lightning, wind, and the day-quantized synodic moon phase (0 = new, 0.5 = full — the default keeps previews and fallbacks on a full moon).
 * [celestialProgress] eases the sun/moon along its arc through the current phase.
 * [backdropScene] is the user's horizon scenery choice — a setting, not weather, so it defaults to the bare sky.
 * [treesEnabled] adds optional foreground trees independently of the selected backdrop; [treeStyle] chooses their morphology, while [treeSeason] optionally recolors their foliage.
 * [photoRevision] counts changes to the user's stored photos, which are otherwise invisible to these params: picking a new photo for a bucket that already had one leaves every other field identical, and the wallpaper's backdrop cache would go on drawing the old one until the next phase flip.
 * It is an opaque number and never a file name or a bitmap — the params stay JVM-pure, and the renderer resolves the photo itself.
 * [overlayLabels] is the optional text overlay, already formatted for drawing; null keeps the wallpaper text-free.
 * [labelVerticalPosition] moves the visible overlay block through its full available vertical travel while anchoring the default to the historical baselines, independently of the cached backdrop.
 * [precipitationScale] is the user's preference rather than an observation, so it rides alongside [precipitation] instead of being folded into it: the renderer applies it past its own visibility floor, where it is the drop count the user actually sees.
 * [glassDropletsEnabled] is the user's opt-in preference for screen-anchored rain-on-glass droplets; it does not alter the observed precipitation or the existing falling-rain renderer.
 * [windScale] is the user's preference rather than an observation, so it rides alongside [windFactor] instead of being folded into it: the renderer applies it past its own floors, where it actually moves visible wind effects.
 * [cloudScale] is the user's preference rather than an observation, so it rides alongside [cloudiness] instead of being folded into it: the renderer applies it past its own floors, where it scales cloud opacity.
 * [cloudSizeScale] changes individual fair-weather cloud body geometry, [cloudCountScale] scales rendered cloud coverage, and [cloudContrastScale] changes RGB separation inside cloud artwork without touching its alpha mask.
 * [skyBrightnessScale], [skySaturationScale] and [skyColorPreset] customize the painted phase gradient; brightness also scales weather grayness, the overcast ceiling, and overcast-bank RGB lighting before weather darkening, plus the lower-sky horizon haze without changing opacity.
 * [nightBrightnessScale] dims the completed static night backdrop after weather transforms, so 0 makes the background black without dimming dawn, day, dusk, stars, celestial bodies or animated weather; bitmap mountains and trees also follow this scale, with continuous twilight transitions.
 * [sunVisible], [moonVisible], [sunSizeScale], [sunOpacity], [moonSizeScale], [moonOpacity], [sunColorPreset] and [sunStyle] customize the celestial bodies without changing the time-of-day lighting.
 * [sunHorizontalPosition] anchors the Sun when [celestialPath] is fixed; the saved anchor is ignored during arc travel.
 * [sunbeamMode] controls atmospheric shafts independently of sun artwork and lens flare; partial-cloud openings are the default and clear-sky rays are opt-in.
 * [lensFlareEnabled] is a display preference for camera-style streaks and optical ghosts around the sun; it does not disable the physical corona or atmospheric light shafts.
 * [rainbowSizeScale] scales the destination reach of the procedural prismatic arc when [lensFlareEnabled] is active.
 * [lensFlareMotionEnabled] allows device tilt and motion sensors to subtly deflect camera optical reflections when [lensFlareEnabled] and direct sun are visible.
 * [distantAircraftEnabled] controls the optional procedural aircraft and contrail foreground detail without changing weather classification.
 * [birdFlockSize] and [birdAppearanceInterval] customize foreground flocks without changing their fair-weather daylight eligibility.
 * [humidityHazeDensity] is a restrained atmospheric overlay derived from high humidity; it shares fog drawing without classifying the weather as fog.
 */
data class SceneCloudLayers(
	val low: Float,
	val mid: Float,
	val high: Float
)

data class SceneParams(
	val dayPhase: DayPhase,
	val cloudiness: Float,
	val fogDensity: Float,
	val precipitation: Precipitation?,
	val thunder: Boolean,
	val windFactor: Float,
	val cloudLayers: SceneCloudLayers? = null,
	val precipitationScale: Float = 1f,
	val windScale: Float = 1f,
	val cloudScale: Float = 1f,
	val cloudSizeScale: Float = 1f,
	val cloudCountScale: Float = 1f,
	val cloudContrastScale: Float = 1f,
	val skyBrightnessScale: Float = 1f,
	val nightBrightnessScale: Float = 1f,
	val skySaturationScale: Float = 1f,
	val skyColorPreset: SkyColorPreset = SkyColorPreset.NATURAL,
	val customSkyGradient: CustomSkyGradient = CustomSkyGradient(),
	val moonPhase: Float = 0.5f,
	val celestialProgress: Float = 0.5f,
	val backdropScene: BackdropScene = BackdropScene.NONE,
	val photoRevision: Int = 0,
	val overlayLabels: OverlayLabels? = null,
	val weatherNotice: WeatherNotice? = null,
	val sunVisible: Boolean = true,
	val moonVisible: Boolean = true,
	val sunSizeScale: Float = 1f,
	val sunOpacity: Float = 1f,
	val sunHorizontalPosition: Float = DEFAULT_SUN_HORIZONTAL_POSITION,
	val sunVerticalOffset: Float = DEFAULT_SUN_VERTICAL_OFFSET,
	val celestialPath: CelestialPath = CelestialPath.FIXED,
	val sunriseOffsetMinutes: Int = 0,
	val sunsetOffsetMinutes: Int = 0,
	val moonSizeScale: Float = 1f,
	val moonOpacity: Float = 1f,
	val moonTopEdgeArc: Boolean = false,
	val sunColorPreset: SunColorPreset = SunColorPreset.NATURAL,
	val sunStyle: SunStyle = SunStyle.CLASSIC,
	val sunbeamMode: SunbeamMode = SunbeamMode.THROUGH_CLOUDS,
	val lensFlareEnabled: Boolean = true,
	val rainbowSizeScale: Float = 1f,
	val lensFlareMotionEnabled: Boolean = false,
	val humidityHazeDensity: Float = 0f,
	val distantAircraftEnabled: Boolean = true,
	val contrailStyle: ContrailStyle = ContrailStyle.CLASSIC,
	val butterfliesEnabled: Boolean = false,
	val beesEnabled: Boolean = false,
	val firefliesEnabled: Boolean = false,
	val hotAirBalloonsEnabled: Boolean = false,
	val pollenEnabled: Boolean = false,
	val countrysideSmokeSlotStartEpochSeconds: Long? = null,
	val woodenSwingEnabled: Boolean = false,
	val loneTreeWalkerEnabled: Boolean = false,
	val walkerPauseSeconds: Int = 45,
	val walkerSwingVisitEnabled: Boolean = false,
	val woodenBenchEnabled: Boolean = false,
	val walkerBenchVisitEnabled: Boolean = false,
	val walkerTrip: WalkerTripAnchor? = null,
	val villageAnimalsEnabled: Boolean = false,
	val villageGrandparentsEnabled: Boolean = false,
	val glassDropletsEnabled: Boolean = false,
	val frostOnGlassEnabled: Boolean = false,
	val treesEnabled: Boolean = false,
	val christmasTreeEnabled: Boolean = false,
	val grassEnabled: Boolean = false,
	val goldenUndergrassEnabled: Boolean = false,
	val grassFlowersEnabled: Boolean = false,
	val grassHeightScale: Float = 1f,
	val grassDensityScale: Float = 1f,
	val grassMovementScale: Float = 0.5f,
	val groundHazeEnabled: Boolean = false,
	val sceneryVerticalOffset: Float = 0f,
	val groundHazeIntensityScale: Float = 1f,
	val treeStyle: TreeStyle = TreeStyle.EVERGREEN,
	val treeSeason: TreeSeason = TreeSeason.SPRING,
	val labelVerticalPosition: Float = DEFAULT_LABEL_VERTICAL_POSITION,
	val wallpaperDimmingStrength: Float = 0f,
	val statusBarShadeStrength: Float = 0f,
	val birdFlockSize: BirdFlockSize = BirdFlockSize.SMALL,
	val birdAppearanceInterval: BirdAppearanceInterval = BirdAppearanceInterval.NATURAL,
	val holidayCelebration: HolidayCelebration = HolidayCelebration.NONE,
	val birthdayGreeting: String = "",
	val edgeRayPhaseProgress: Float? = null,
	val skyGreeting: SkyGreeting? = null
)

/** The two overlay text lines — the current weather ("Rain · 10°") and the place name — each omissible on its own. */
data class OverlayLabels(val weather: String?, val location: String?)

/**
 * The same scene with the fields the backdrop cannot show flattened away, so two params that differ only in those compare equal.
 * The backdrop never draws the moon or the sun's arc, but the procedural twilight sky follows dawn/dusk progress because both the gradient and the glow around the moving sun depend on it.
 * [backgroundPhotoAvailable] comes from the photo repository's resolved bucket state rather than merely [SceneParams.backdropScene], so a missing or corrupt photo keeps the procedural twilight progression in the key.
 * Which photo draws is a function of [SceneParams.dayPhase] and [SceneParams.backdropScene], so a phase flip or a switch away from [BackdropScene.PHOTO] re-rasterizes on its own; [SceneParams.photoRevision] covers the case those two miss, where the photo behind a fixed bucket is replaced or cleared.
 * Every other field is carried through untouched, so a field added later stays backdrop-relevant until someone lists it here.
 * Both the wallpaper's backdrop cache and the in-app preview's remembered backdrop key on this, which is what keeps them redrawing on exactly the same changes.
 */
fun backdropSignature(params: SceneParams, backgroundPhotoAvailable: Boolean = false): SceneParams {
	val usesTwilightGlow = twilightBackdropUsesProgress(params, backgroundPhotoAvailable)
	val backdropCelestialProgress = when {
		!usesTwilightGlow -> 0f
		params.dayPhase == DayPhase.DAWN -> params.celestialProgress.coerceIn(0f, DAWN_DAYLIGHT_FULL)
		else -> params.celestialProgress
	}

	val canShowPositionedGlow = usesTwilightGlow && (params.dayPhase != DayPhase.DAWN || dawnDaylightStrength(params.celestialProgress) < 1f)
	val unpositionedSunStyle = canShowPositionedGlow && params.sunVisible && params.sunStyle == SunStyle.EDGE_RAYS
	val glowFollowsPosition = canShowPositionedGlow && !unpositionedSunStyle
	val backdropSunHorizontalPosition = if (glowFollowsPosition && !params.celestialPath.movesAcrossSky) {
		params.sunHorizontalPosition
	} else {
		DEFAULT_SUN_HORIZONTAL_POSITION
	}

	val backdropCustomSkyGradient = if (params.skyColorPreset == SkyColorPreset.CUSTOM) {
		params.customSkyGradient.normalized()
	} else {
		DEFAULT_CUSTOM_SKY_GRADIENT
	}

	return params.copy(
		windFactor = 0f,
		precipitationScale = 1f,
		windScale = 1f,
		cloudCountScale = 1f,
		moonPhase = 0f,
		celestialProgress = backdropCelestialProgress,
		edgeRayPhaseProgress = null,
		sunHorizontalPosition = backdropSunHorizontalPosition,
		sunVerticalOffset = if (glowFollowsPosition && params.sunStyle != SunStyle.EDGE_RAYS && params.celestialPath != CelestialPath.TOP_EDGE_ARC) { params.sunVerticalOffset } else { DEFAULT_SUN_VERTICAL_OFFSET },
		celestialPath = if (glowFollowsPosition) { params.celestialPath } else { CelestialPath.FIXED },
		sunriseOffsetMinutes = 0,
		sunsetOffsetMinutes = 0,
		customSkyGradient = backdropCustomSkyGradient,
		overlayLabels = null,
		weatherNotice = null,
		labelVerticalPosition = DEFAULT_LABEL_VERTICAL_POSITION,
		cloudSizeScale = 1f,
		cloudContrastScale = 1f,
		sunVisible = true,
		moonVisible = true,
		sunSizeScale = if (glowFollowsPosition && params.celestialPath == CelestialPath.TOP_EDGE_ARC) { params.sunSizeScale } else { 1f },
		sunOpacity = 1f,
		moonSizeScale = 1f,
		moonOpacity = 1f,
		moonTopEdgeArc = false,
		sunColorPreset = SunColorPreset.NATURAL,
		sunStyle = if (unpositionedSunStyle) { SunStyle.EDGE_RAYS } else { SunStyle.CLASSIC },
		sunbeamMode = SunbeamMode.THROUGH_CLOUDS,
		lensFlareEnabled = true,
		rainbowSizeScale = 1f,
		lensFlareMotionEnabled = false,
		distantAircraftEnabled = true,
		contrailStyle = ContrailStyle.CLASSIC,
		butterfliesEnabled = false,
		beesEnabled = false,
		firefliesEnabled = false,
		hotAirBalloonsEnabled = false,
		pollenEnabled = false,
		countrysideSmokeSlotStartEpochSeconds = null,
		woodenSwingEnabled = false,
		loneTreeWalkerEnabled = false,
		walkerPauseSeconds = 45,
		walkerSwingVisitEnabled = false,
		woodenBenchEnabled = false,
		walkerBenchVisitEnabled = false,
		walkerTrip = null,
		villageAnimalsEnabled = false,
		villageGrandparentsEnabled = false,
		glassDropletsEnabled = false,
		frostOnGlassEnabled = false,
		treesEnabled = false,
		christmasTreeEnabled = false,
		grassEnabled = false,
		goldenUndergrassEnabled = false,
		grassFlowersEnabled = false,
		grassHeightScale = 1f,
		grassDensityScale = 1f,
		grassMovementScale = 0.5f,
		groundHazeEnabled = false,
		sceneryVerticalOffset = if (backgroundPhotoAvailable && params.backdropScene == BackdropScene.PHOTO) { params.sceneryVerticalOffset } else { 0f },
		groundHazeIntensityScale = 1f,
		treeStyle = TreeStyle.EVERGREEN,
		treeSeason = TreeSeason.SPRING,
		wallpaperDimmingStrength = 0f,
		statusBarShadeStrength = 0f,
		birdFlockSize = BirdFlockSize.SMALL,
		birdAppearanceInterval = BirdAppearanceInterval.NATURAL,
		holidayCelebration = HolidayCelebration.NONE,
		birthdayGreeting = "",
		skyGreeting = null
	)
}

private fun twilightBackdropUsesProgress(params: SceneParams, backgroundPhotoAvailable: Boolean) =
	!backgroundPhotoAvailable && (params.dayPhase == DayPhase.DAWN || params.dayPhase == DayPhase.DUSK)

/** Observed opaque cloud coverage, independent of how many clouds the user chooses to draw. */
internal fun observedOpaqueCloudiness(params: SceneParams) = params.cloudLayers?.let {
	maxOf(it.low, it.mid)
} ?: params.cloudiness

/** User-adjusted rendered total cloud coverage while preserving the provider's raw observation in [SceneParams.cloudiness]. */
internal fun effectiveCloudiness(params: SceneParams) = scaledCloudiness(params, params.cloudiness)

internal fun effectiveLowCloudiness(params: SceneParams) = scaledCloudiness(params, params.cloudLayers?.low ?: params.cloudiness)

internal fun effectiveMidCloudiness(params: SceneParams) = scaledCloudiness(params, params.cloudLayers?.mid ?: params.cloudiness)

/** High cloud is unknown rather than equal to total cover when the provider has no layer breakdown. */
internal fun effectiveHighCloudiness(params: SceneParams) = params.cloudLayers?.let { scaledCloudiness(params, it.high) } ?: 0f

/** Low and mid layers are the opaque obstruction used by cumulus, overcast, haze, and direct-sun decisions. */
internal fun effectiveOpaqueCloudiness(params: SceneParams) = params.cloudLayers?.let {
	maxOf(scaledCloudiness(params, it.low), scaledCloudiness(params, it.mid))
} ?: effectiveCloudiness(params)

/** Distant aircraft are a fair-weather detail; high cirrus and humidity haze do not classify the scene as grounded. */
internal fun showsDistantAircraft(params: SceneParams) = params.distantAircraftEnabled && fairFlyingWeather(params)

internal fun showsHotAirBalloons(params: SceneParams) = params.hotAirBalloonsEnabled && params.dayPhase == DayPhase.DAY && fairFlyingWeather(params)

private fun fairFlyingWeather(params: SceneParams) = dryFlyingWeather(params) && effectiveOpaqueCloudiness(params) < 0.55f

internal fun showsButterflies(params: SceneParams) = params.butterfliesEnabled && params.treeSeason != TreeSeason.WINTER && params.dayPhase != DayPhase.NIGHT && dryFlyingWeather(params)

internal fun showsGrassFlowers(params: SceneParams) = params.grassEnabled && params.grassFlowersEnabled && params.treeSeason == TreeSeason.SUMMER

internal fun showsBees(params: SceneParams) = params.beesEnabled && (params.backdropScene == BackdropScene.LONE_TREE || showsGrassFlowers(params)) && params.treeSeason == TreeSeason.SUMMER && params.dayPhase == DayPhase.DAY && dryFlyingWeather(params)

private fun dryFlyingWeather(params: SceneParams) = params.precipitation == null && params.fogDensity <= 0f && !params.thunder

/** Fireflies are a calm spring/summer night detail; cloud cover does not hide them. */
internal fun fireflyVisibility(params: SceneParams) = when {
	!params.firefliesEnabled -> 0f
	params.treeSeason != TreeSeason.SPRING && params.treeSeason != TreeSeason.SUMMER -> 0f
	!dryFlyingWeather(params) || params.windFactor >= FIREFLY_MAX_WIND_FACTOR -> 0f
	else -> sceneryNightStrength(params).coerceIn(0f, 1f)
}

/** Sunlit pollen drifts in dry daylight and twilight across every season and fades behind heavy overcast or dimmed sun. */
internal fun pollenVisibility(params: SceneParams): Float {
	if (!params.pollenEnabled || params.dayPhase == DayPhase.NIGHT || !dryFlyingWeather(params)) {
		return 0f
	}

	val progress = params.celestialProgress.coerceIn(0f, 1f)
	val phaseStrength = when (params.dayPhase) {
		DayPhase.DAWN -> dawnSunriseStrength(progress)
		DayPhase.DAY -> 1f
		DayPhase.DUSK -> sunVisibility(DayPhase.DUSK, progress)
		DayPhase.NIGHT -> 0f
	}

	return phaseStrength * directSunCloudFade(params) * normalizeSunOpacity(params.sunOpacity)
}

private const val FIREFLY_MAX_WIND_FACTOR = 0.6f

/** Soft mist hugging the ground: strongest at dawn, fainter at night, gone in daylight, and attenuated by real fog or humidity haze. */
internal fun groundHazeVisibility(params: SceneParams): Float {
	if (!params.groundHazeEnabled) {
		return 0f
	}

	val progress = params.celestialProgress.coerceIn(0f, 1f)
	val phaseStrength = when (params.dayPhase) {
		DayPhase.DAY -> 0f
		DayPhase.DAWN -> (GROUND_HAZE_NIGHT_SCALE + (1f - GROUND_HAZE_NIGHT_SCALE) * dawnSunriseStrength(progress)) * (1f - dawnDaylightStrength(progress))
		DayPhase.DUSK -> GROUND_HAZE_NIGHT_SCALE * duskNightStrength(progress)
		DayPhase.NIGHT -> GROUND_HAZE_NIGHT_SCALE
	}

	val fogAttenuation = (1f - effectiveFogDensity(params) / GROUND_HAZE_FOG_CUTOFF).coerceIn(0f, 1f)

	return phaseStrength * fogAttenuation * normalizeGroundHazeIntensityScale(params.groundHazeIntensityScale)
}

private const val GROUND_HAZE_NIGHT_SCALE = 0.32f
private const val GROUND_HAZE_FOG_CUTOFF = 0.75f

/** Birds retain their existing fair-weather daylight gate independently of the chosen appearance interval. */
internal fun showsBirds(params: SceneParams) = params.birdFlockSize != BirdFlockSize.OFF &&
	params.precipitation == null &&
	params.fogDensity <= 0f &&
	effectiveOpaqueCloudiness(params) < 0.55f &&
	params.dayPhase != DayPhase.NIGHT

private fun scaledCloudiness(params: SceneParams, cloudiness: Float) =
	(cloudiness * params.cloudCountScale.coerceIn(CLOUD_COUNT_SCALE_RANGE.start, CLOUD_COUNT_SCALE_RANGE.endInclusive)).coerceIn(0f, 1f)

/** Smoothly maps relative humidity above 85% onto a restrained 0..0.25 atmospheric overlay, unless provider-reported fog already owns the shared geometry. */
internal fun humidityHazeDensityFor(relativeHumidityPercent: Double?, reportedFog: Boolean = false): Float {
	if (reportedFog || relativeHumidityPercent == null || !relativeHumidityPercent.isFinite()) {
		return 0f
	}

	val humidity = relativeHumidityPercent.coerceIn(0.0, 100.0)
	val progress = ((humidity - 85.0) / 15.0).coerceIn(0.0, 1.0)
	val smoothstep = progress * progress * (3.0 - 2.0 * progress)

	return (0.25 * smoothstep).toFloat()
}

/** Drawing strength for the shared fog geometry; this is not a weather classifier. */
internal fun effectiveFogDensity(params: SceneParams) = maxOf(
	params.fogDensity.coerceIn(0f, 1f),
	params.humidityHazeDensity.coerceIn(0f, 0.25f)
)

/** Derives render parameters from a weather snapshot for the given moment. */
fun sceneParamsFor(
	snapshot: WeatherSnapshot,
	nowEpochSeconds: Long,
	backdropScene: BackdropScene = BackdropScene.NONE,
	photoRevision: Int = 0,
	overlayLabels: OverlayLabels? = null,
	weatherNotice: WeatherNotice? = null,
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
	christmasTreeEnabled: Boolean = holidayCelebration == HolidayCelebration.CHRISTMAS,
	skyGreeting: SkyGreeting? = null
): SceneParams {
	val observation = snapshot.observation
	val condition = observation.condition
	val sunriseOffset = normalizeSolarOffsetMinutes(sunriseOffsetMinutes)
	val sunsetOffset = normalizeSolarOffsetMinutes(sunsetOffsetMinutes)
	val timing = snapshotSceneTiming(nowEpochSeconds, snapshot, celestialPath.movesAcrossSky, sunVisible && sunStyle == SunStyle.EDGE_RAYS, sunriseOffset, sunsetOffset)
	val dayPhase = timing.phase

	val cloudLayers = observation.cloudCover.layers?.let {
		SceneCloudLayers(
			low = (it.lowPercent / 100f).coerceIn(0f, 1f),
			mid = (it.midPercent / 100f).coerceIn(0f, 1f),
			high = (it.highPercent / 100f).coerceIn(0f, 1f)
		)
	}

	return SceneParams(
		dayPhase = dayPhase,
		cloudiness = (observation.cloudCoverPercent / 100f).coerceIn(0f, 1f),
		fogDensity = if (condition.fog) {
			1f
		} else {
			0f
		},
		precipitation = condition.precipitationKind?.let {
			Precipitation(kind = it, severity = condition.severity, observed = shapedIntensity(precipitationIntensity(observation.precipitationMillimeters)))
		},
		thunder = condition.thunder,
		cloudLayers = cloudLayers,
		// Both scales are carried preferences that the renderer applies past its own floors, which is what makes the sliders span their advertised range.
		windFactor = shapedIntensity((observation.windSpeedKilometersPerHour / MAX_WIND_KILOMETERS_PER_HOUR).toFloat()),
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
		customSkyGradient = customSkyGradient.normalized(),
		sunVisible = sunVisible,
		moonVisible = moonVisible,
		sunSizeScale = sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive),
		sunOpacity = normalizeSunOpacity(sunOpacity),
		moonSizeScale = normalizeMoonSizeScale(moonSizeScale),
		moonOpacity = normalizeMoonOpacity(moonOpacity),
		moonTopEdgeArc = moonTopEdgeArc,
		sunHorizontalPosition = normalizeSunHorizontalPosition(sunHorizontalPosition),
		sunVerticalOffset = normalizeSunVerticalOffset(sunVerticalOffset),
		celestialPath = celestialPath,
		sunriseOffsetMinutes = sunriseOffset,
		sunsetOffsetMinutes = sunsetOffset,
		sunColorPreset = sunColorPreset,
		sunStyle = sunStyle,
		sunbeamMode = sunbeamMode,
		moonPhase = moonPhaseFor(nowEpochSeconds),
		celestialProgress = timing.progress,
		edgeRayPhaseProgress = timing.edgeRayPhaseProgress,
		backdropScene = backdropScene,
		photoRevision = photoRevision,
		overlayLabels = overlayLabels,
		weatherNotice = weatherNotice,
		lensFlareEnabled = lensFlareEnabled,
		rainbowSizeScale = normalizeRainbowSizeScale(rainbowSizeScale),
		lensFlareMotionEnabled = lensFlareMotionEnabled,
		humidityHazeDensity = humidityHazeDensityFor(observation.relativeHumidityPercent, condition.fog),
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
		birdFlockSize = birdFlockSize,
		birdAppearanceInterval = birdAppearanceInterval,
		holidayCelebration = visibleHolidayCelebration(dayPhase, holidayCelebration),
		birthdayGreeting = birthdayGreeting,
		skyGreeting = skyGreeting
	)
}

/**
 * Lifts a normalized weather reading off the floor before the renderer sees it.
 * A plain `value / ceiling` leaves everyday weather — a 10 km/h breeze, 1 mm of rain — in the bottom quarter of a range built to reach a gale, so the scene reads the same on most days.
 * The gamma expands that crowded low end and barely touches the top, where a storm should still look like a storm.
 */
private fun shapedIntensity(normalized: Float) = normalized.coerceIn(0f, 1f)
	.pow(INTENSITY_GAMMA)
	.coerceIn(0f, 1f)

private const val INTENSITY_GAMMA = 0.6f
private const val MAX_WIND_KILOMETERS_PER_HOUR = 40.0
