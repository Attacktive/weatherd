package xyz.attacktive.weatherd.domain.model

import java.time.MonthDay
import java.util.Locale
import kotlin.math.roundToInt

data class AppSettings(
	val weatherProvider: WeatherProviderType = WeatherProviderType.OPEN_METEO,
	val weatherFallbackProvider: WeatherProviderType = WeatherProviderType.OPEN_METEO,
	val updateIntervalMinutes: Int = 30,
	val refreshOnUnlockEnabled: Boolean = false,
	val hideStaleWeatherWarning: Boolean = false,
	val useDeviceLocation: Boolean = true,
	val manualLatitude: Double? = null,
	val manualLongitude: Double? = null,
	val manualLocationLabel: String? = null,
	val backdropScene: BackdropScene = BackdropScene.NONE,
	val showWeatherLabel: Boolean = false,
	val showLocationLabel: Boolean = false,
	val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
	val frameRateCap: FrameRateCap = FrameRateCap.UNCAPPED,
	val animationIdleTimeout: AnimationIdleTimeout = AnimationIdleTimeout.NEVER,
	val wallpaperScrollingEnabled: Boolean = false,
	val precipitationIntensityScale: Float = 1f,
	val windIntensityScale: Float = 1f,
	val cloudIntensityScale: Float = 1f,
	val cloudSizeScale: Float = 1f,
	val cloudCountScale: Float = 1f,
	val cloudContrastScale: Float = 1f,
	val skyBrightnessScale: Float = 1f,
	val nightBrightnessScale: Float = 1f,
	val skySaturationScale: Float = 1f,
	val skyColorPreset: SkyColorPreset = SkyColorPreset.NATURAL,
	val skyGreetingsEnabled: Boolean = false,
	val skyGreetingDurationSeconds: Int = 5,
	val skyGreetingVerticalPosition: Float = DEFAULT_SKY_GREETING_VERTICAL_POSITION,
	val customSkyGradient: CustomSkyGradient = CustomSkyGradient(),
	val sunVisible: Boolean = true,
	val moonVisible: Boolean = true,
	val sunSizeScale: Float = 1f,
	val sunOpacity: Float = 1f,
	val sunHorizontalPosition: Float = DEFAULT_SUN_HORIZONTAL_POSITION,
	val sunVerticalOffset: Float = DEFAULT_SUN_VERTICAL_OFFSET,
	val celestialPath: CelestialPath = CelestialPath.FIXED,
	val moonTopEdgeArc: Boolean = false,
	val sunriseOffsetMinutes: Int = 0,
	val sunsetOffsetMinutes: Int = 0,
	val moonSizeScale: Float = 1f,
	val moonOpacity: Float = 1f,
	val sunColorPreset: SunColorPreset = SunColorPreset.NATURAL,
	val sunStyle: SunStyle = SunStyle.CLASSIC,
	val sunbeamMode: SunbeamMode = SunbeamMode.THROUGH_CLOUDS,
	val lensFlareEnabled: Boolean = true,
	val rainbowSizeScale: Float = 1f,
	val lensFlareMotionEnabled: Boolean = false,
	val distantAircraftEnabled: Boolean = true,
	val contrailStyle: ContrailStyle = ContrailStyle.CLASSIC,
	val butterfliesEnabled: Boolean = false,
	val beesEnabled: Boolean = false,
	val firefliesEnabled: Boolean = false,
	val hotAirBalloonsEnabled: Boolean = false,
	val pollenEnabled: Boolean = false,
	val countrysideSmokeEnabled: Boolean = false,
	val woodenSwingEnabled: Boolean = false,
	val woodenBenchEnabled: Boolean = false,
	val loneTreeWalkerEnabled: Boolean = false,
	val walkerPauseSeconds: Int = 45,
	val walkerSwingVisitEnabled: Boolean = false,
	val walkerBenchVisitEnabled: Boolean = false,
	val villageAnimalsEnabled: Boolean = false,
	val villageGrandparentsEnabled: Boolean = false,
	val birdFlockSize: BirdFlockSize = BirdFlockSize.SMALL,
	val birdAppearanceInterval: BirdAppearanceInterval = BirdAppearanceInterval.NATURAL,
	val sceneSimulatorEnabled: Boolean = false,
	val sceneMode: SceneMode = SceneMode.LIVE,
	val weatherOverrideTiming: WeatherOverrideTiming? = null,
	val sceneSimulatorPresetIndex: Int = 0,
	val sceneSimulatorDayPhase: DayPhase = DayPhase.DAY,
	val sceneSimulatorCelestialProgress: Float = 0.5f,
	val glassDropletsEnabled: Boolean = false,
	val frostOnGlassEnabled: Boolean = false,
	val treesEnabled: Boolean = false,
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
	val treeSeason: TreeSeason = TreeSeason.AUTO,
	val labelVerticalPosition: Float = DEFAULT_LABEL_VERTICAL_POSITION,
	val wallpaperDimmingStrength: Float = 0f,
	val statusBarShadeStrength: Float = 0f,
	val birthdayCelebrationEnabled: Boolean = false,
	val birthdayDate: MonthDay? = null,
	val birthdayEveryDay: Boolean = false,
	val seasonalCelebrationsEnabled: Boolean = true,
	val forceHolidayCelebration: Boolean = false,
	val forcedHolidayCelebration: HolidayCelebration = HolidayCelebration.HALLOWEEN
)

/** Fresh-install settings, with region-sensitive choices resolved before persistence supplies any overrides. */
fun defaultAppSettings(locale: Locale = Locale.getDefault(Locale.Category.FORMAT)) = AppSettings(
	temperatureUnit = TemperatureUnit.defaultForLocale(locale)
)

/** Selectable weather-refresh intervals in minutes, offered in Settings. */
val UPDATE_INTERVAL_OPTIONS = listOf(15, 30, 60, 120, 180, 360)

/**
 * Bounds for the weather intensity multipliers offered in Settings.
 * The floor is deliberately above zero: a scale of 0 would silently erase rain the user can see out of the window, which reads as a broken wallpaper rather than a setting.
 */
val INTENSITY_SCALE_RANGE = 0.1f..2f

/** Bounds for rendered cloud coverage, independent of cloud body size. */
val CLOUD_COUNT_SCALE_RANGE = 0.5f..2f

fun normalizeSkyGreetingDurationSeconds(value: Int) = value.coerceIn(2, 10)

const val DEFAULT_SKY_GREETING_VERTICAL_POSITION = 0.2f
val SKY_GREETING_VERTICAL_POSITION_RANGE = 0f..1f

fun normalizeSkyGreetingVerticalPosition(value: Float) = if (value.isFinite()) {
	value.coerceIn(SKY_GREETING_VERTICAL_POSITION_RANGE.start, SKY_GREETING_VERTICAL_POSITION_RANGE.endInclusive)
} else {
	DEFAULT_SKY_GREETING_VERTICAL_POSITION
}

const val MIN_WALKER_PAUSE_SECONDS = 15
const val MAX_WALKER_PAUSE_SECONDS = 300
const val WALKER_PAUSE_SECONDS_STEP = 15

fun normalizeWalkerPauseSeconds(value: Int): Int {
	val bounded = value.coerceIn(MIN_WALKER_PAUSE_SECONDS, MAX_WALKER_PAUSE_SECONDS)

	return ((bounded + WALKER_PAUSE_SECONDS_STEP / 2) / WALKER_PAUSE_SECONDS_STEP) * WALKER_PAUSE_SECONDS_STEP
}

internal val GRASS_HEIGHT_SCALE_RANGE = 0.4f..1.3f
internal val GRASS_DENSITY_SCALE_RANGE = 0.4f..1.8f
internal val GRASS_MOVEMENT_SCALE_RANGE = 0f..1f
internal val SCENERY_VERTICAL_OFFSET_RANGE = -0.15f..0.15f
internal val GROUND_HAZE_INTENSITY_SCALE_RANGE = 0f..2f

internal fun normalizeGrassHeightScale(value: Float) = normalizeGrassScale(value, GRASS_HEIGHT_SCALE_RANGE)
internal fun normalizeGrassDensityScale(value: Float) = normalizeGrassScale(value, GRASS_DENSITY_SCALE_RANGE)
internal fun normalizeGrassMovementScale(value: Float) = normalizeGrassScale(value, GRASS_MOVEMENT_SCALE_RANGE, 0.5f)
internal fun normalizeSceneryVerticalOffset(value: Float) = if (value.isFinite()) {
	value.coerceIn(SCENERY_VERTICAL_OFFSET_RANGE)
} else {
	0f
}

internal fun normalizeGroundHazeIntensityScale(value: Float) = if (value.isFinite()) {
	value.coerceIn(GROUND_HAZE_INTENSITY_SCALE_RANGE)
} else {
	1f
}

private fun normalizeGrassScale(value: Float, range: ClosedFloatingPointRange<Float>, default: Float = 1f) = if (value.isFinite()) {
	value.coerceIn(range.start, range.endInclusive)
} else {
	default
}

/** Reset coordinate anchored to the historical fixed weather/location baselines. */
const val DEFAULT_LABEL_VERTICAL_POSITION = 0.09f

/** Bounds for the visible overlay block's full travel, with the reset coordinate preserving historical placement. */
val LABEL_VERTICAL_POSITION_RANGE = 0f..1f

/** Bounds for whole-scene wallpaper dimming and top status-bar shading. */
val READABILITY_STRENGTH_RANGE = 0f..0.6f

/** Normalizes a readability strength into [READABILITY_STRENGTH_RANGE], safely resolving non-finite values to off. */
fun normalizeReadabilityStrength(value: Float) = if (value.isFinite()) {
	value.coerceIn(READABILITY_STRENGTH_RANGE.start, READABILITY_STRENGTH_RANGE.endInclusive)
} else {
	0f
}

/** Bounds for Moon size multiplier offered in Settings. */
val MOON_SIZE_SCALE_RANGE = 0.5f..2f

/** Normalizes a Moon size scale into [MOON_SIZE_SCALE_RANGE], safely resolving non-finite values to 1f. */
fun normalizeMoonSizeScale(value: Float) = if (value.isFinite()) {
	value.coerceIn(MOON_SIZE_SCALE_RANGE.start, MOON_SIZE_SCALE_RANGE.endInclusive)
} else {
	1f
}

/** Moon disc opacity range: retain a faint visible disc at minimum, with the historical appearance at 100%. */
val MOON_OPACITY_RANGE = 0.25f..1f

/** Non-finite or malformed opacity resolves to the previous 100% appearance. */
fun normalizeMoonOpacity(value: Float) = if (value.isFinite()) {
	value.coerceIn(MOON_OPACITY_RANGE.start, MOON_OPACITY_RANGE.endInclusive)
} else {
	1f
}

internal const val SOLAR_OFFSET_LIMIT_MINUTES = 120
internal const val SOLAR_OFFSET_STEP_MINUTES = 5

internal fun normalizeSolarOffsetMinutes(minutes: Int): Int {
	val bounded = minutes.coerceIn(-SOLAR_OFFSET_LIMIT_MINUTES, SOLAR_OFFSET_LIMIT_MINUTES)

	return (bounded.toFloat() / SOLAR_OFFSET_STEP_MINUTES).roundToInt() * SOLAR_OFFSET_STEP_MINUTES
}

val SUN_OPACITY_RANGE = 0.25f..1f

fun normalizeSunOpacity(value: Float) = if (value.isFinite()) {
	value.coerceIn(SUN_OPACITY_RANGE.start, SUN_OPACITY_RANGE.endInclusive)
} else {
	1f
}

/** Bounds for the prismatic solar arc; other lens reflections keep their own geometry. */
val RAINBOW_SIZE_SCALE_RANGE = 0.6f..1.4f

/** Preserves the established arc size when a persisted multiplier is non-finite. */
fun normalizeRainbowSizeScale(value: Float) = if (value.isFinite()) {
	value.coerceIn(RAINBOW_SIZE_SCALE_RANGE.start, RAINBOW_SIZE_SCALE_RANGE.endInclusive)
} else {
	1f
}

/** Reset coordinate anchored to the historical fixed 72% Sun horizontal anchor. */
const val DEFAULT_SUN_HORIZONTAL_POSITION = 0.72f

/** Bounds for Sun horizontal center position as a viewport fraction. */
val SUN_HORIZONTAL_POSITION_RANGE = 0f..1f

/** Clamps finite values into [SUN_HORIZONTAL_POSITION_RANGE] and restores [DEFAULT_SUN_HORIZONTAL_POSITION] for non-finite values. */
fun normalizeSunHorizontalPosition(value: Float) = if (value.isFinite()) {
	value.coerceIn(SUN_HORIZONTAL_POSITION_RANGE.start, SUN_HORIZONTAL_POSITION_RANGE.endInclusive)
} else {
	DEFAULT_SUN_HORIZONTAL_POSITION
}

const val DEFAULT_SUN_VERTICAL_OFFSET = 0f
val SUN_VERTICAL_OFFSET_RANGE = -0.3f..0.7f

fun normalizeSunVerticalOffset(value: Float) = if (value.isFinite() && value != 0f) {
	value.coerceIn(SUN_VERTICAL_OFFSET_RANGE.start, SUN_VERTICAL_OFFSET_RANGE.endInclusive)
} else {
	DEFAULT_SUN_VERTICAL_OFFSET
}
