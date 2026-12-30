package xyz.attacktive.weatherd.domain.repository

import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import xyz.attacktive.weatherd.domain.model.AppearancePresetSnapshot
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.CustomSkyGradient
import xyz.attacktive.weatherd.domain.model.DEFAULT_LABEL_VERTICAL_POSITION
import xyz.attacktive.weatherd.domain.model.DEFAULT_SKY_GREETING_VERTICAL_POSITION
import xyz.attacktive.weatherd.domain.model.DEFAULT_SUN_HORIZONTAL_POSITION
import xyz.attacktive.weatherd.domain.model.DEFAULT_SUN_VERTICAL_OFFSET
import xyz.attacktive.weatherd.domain.model.SavedAppearancePreset
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SkyGradientDirection
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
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

sealed interface AppearancePresetStorageState {
	data class Ready(val presets: List<SavedAppearancePreset>) : AppearancePresetStorageState
	data class Unreadable(val reason: AppearancePresetUnreadableReason) : AppearancePresetStorageState
}

sealed interface AppearancePresetUnreadableReason {
	data class UnsupportedVersion(val version: Int) : AppearancePresetUnreadableReason
	data object Malformed : AppearancePresetUnreadableReason
}

class AppearancePresetNameConflictException(val existingId: String) : IllegalArgumentException()

private class AppearancePresetStorageUnreadableException : IllegalStateException()

@Singleton
class AppearancePresetRepository @Inject constructor(private val dataStore: DataStore<Preferences>) {
	private val json = Json { ignoreUnknownKeys = true }

	val state: Flow<AppearancePresetStorageState> = dataStore.data.map { preferences ->
		decode(preferences[PRESETS_KEY])
	}

	suspend fun create(name: String, snapshot: AppearancePresetSnapshot): Result<Unit> = mutate { presets ->
		val normalizedName = normalizeName(name)
		val conflict = presets.firstOrNull { sameName(it.name, normalizedName) }
		if (conflict != null) {
			throw AppearancePresetNameConflictException(conflict.id)
		}

		presets + SavedAppearancePreset(id = UUID.randomUUID().toString(), name = normalizedName, snapshot = snapshot)
	}

	suspend fun replace(id: String, name: String, snapshot: AppearancePresetSnapshot): Result<Unit> = mutate { presets ->
		val normalizedName = normalizeName(name)
		val existing = presets.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown preset id")
		val conflict = presets.firstOrNull { it.id != id && sameName(it.name, normalizedName) }
		if (conflict != null) {
			throw AppearancePresetNameConflictException(conflict.id)
		}

		presets.map { preset ->
			if (preset.id == existing.id) {
				existing.copy(name = normalizedName, snapshot = snapshot)
			} else {
				preset
			}
		}
	}

	suspend fun rename(id: String, name: String): Result<Unit> = mutate { presets ->
		val normalizedName = normalizeName(name)
		val existing = presets.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown preset id")
		val conflict = presets.firstOrNull { it.id != id && sameName(it.name, normalizedName) }
		if (conflict != null) {
			throw AppearancePresetNameConflictException(conflict.id)
		}

		presets.map { preset ->
			if (preset.id == existing.id) {
				existing.copy(name = normalizedName)
			} else {
				preset
			}
		}
	}

	suspend fun delete(id: String): Result<Unit> = mutate { presets ->
		presets.filterNot { it.id == id }
	}

	private suspend fun mutate(transform: (List<SavedAppearancePreset>) -> List<SavedAppearancePreset>): Result<Unit> = runCatching {
		dataStore.edit { preferences ->
			val decoded = decode(preferences[PRESETS_KEY])
			if (decoded !is AppearancePresetStorageState.Ready) {
				throw AppearancePresetStorageUnreadableException()
			}

			preferences[PRESETS_KEY] = encode(transform(decoded.presets))
		}
	}

	private fun encode(presets: List<SavedAppearancePreset>) = json.encodeToString(
		StoredEnvelope(
			schemaVersion = APPEARANCE_PRESET_SCHEMA_VERSION,
			presets = presets.map { it.toStored() }
		)
	)

	private fun decode(raw: String?): AppearancePresetStorageState {
		if (raw == null) {
			return AppearancePresetStorageState.Ready(emptyList())
		}

		return try {
			val version = json.parseToJsonElement(raw).jsonObject["schemaVersion"]?.jsonPrimitive?.int ?: throw IllegalArgumentException("Missing schema version")
			if (version !in SUPPORTED_APPEARANCE_PRESET_SCHEMA_VERSIONS) {
				return AppearancePresetStorageState.Unreadable(AppearancePresetUnreadableReason.UnsupportedVersion(version))
			}

			decodeSupportedVersion(json.decodeFromString<StoredEnvelope>(raw))
		} catch (_: Exception) {
			AppearancePresetStorageState.Unreadable(AppearancePresetUnreadableReason.Malformed)
		}
	}

	private fun decodeSupportedVersion(envelope: StoredEnvelope): AppearancePresetStorageState {
		val presets = envelope.presets.map { it.toDomain() }

		require(presets.map { it.id }.distinct().size == presets.size)
		require(presets.map { appearancePresetNameKey(it.name) }.distinct().size == presets.size)

		return AppearancePresetStorageState.Ready(presets)
	}

	private fun normalizeName(name: String): String {
		val normalized = name.trim()
		require(normalized.isNotEmpty())
		require(normalized.length <= APPEARANCE_PRESET_NAME_MAX_LENGTH)

		return normalized
	}

	private fun sameName(first: String, second: String) = appearancePresetNameKey(first) == appearancePresetNameKey(second)
}

@Serializable
private data class StoredEnvelope(
	val schemaVersion: Int,
	val presets: List<StoredPreset>
)

@Serializable
private data class StoredPreset(
	val id: String,
	val name: String,
	val snapshot: StoredSnapshot
) {
	fun toDomain(): SavedAppearancePreset {
		require(id.isNotBlank())
		val normalizedName = name.trim()
		require(normalizedName.isNotEmpty())
		require(normalizedName.length <= APPEARANCE_PRESET_NAME_MAX_LENGTH)

		return SavedAppearancePreset(id = id, name = normalizedName, snapshot = snapshot.toDomain())
	}
}

@Serializable
private data class StoredSnapshot(
	val backdropScene: String,
	val showWeatherLabel: Boolean,
	val showLocationLabel: Boolean,
	val precipitationIntensityScale: Float,
	val glassDropletsEnabled: Boolean = false,
	val frostOnGlassEnabled: Boolean = false,
	val windIntensityScale: Float,
	val cloudIntensityScale: Float,
	val cloudSizeScale: Float,
	val cloudCountScale: Float,
	val cloudContrastScale: Float,
	val skyBrightnessScale: Float,
	val nightBrightnessScale: Float,
	val skySaturationScale: Float,
	val skyColorPreset: String,
	val skyGreetingsEnabled: Boolean = false,
	val skyGreetingDurationSeconds: Int = 5,
	val skyGreetingVerticalPosition: Float = DEFAULT_SKY_GREETING_VERTICAL_POSITION,
	val sunVisible: Boolean,
	val moonVisible: Boolean,
	val sunSizeScale: Float,
	val sunOpacity: Float = 1f,
	val sunHorizontalPosition: Float = DEFAULT_SUN_HORIZONTAL_POSITION,
	val sunVerticalOffset: Float = DEFAULT_SUN_VERTICAL_OFFSET,
	val celestialArcEnabled: Boolean = false,
	val topEdgeArc: Boolean = false,
	val moonTopEdgeArc: Boolean = false,
	val sunriseOffsetMinutes: Int = 0,
	val sunsetOffsetMinutes: Int = 0,
	val moonSizeScale: Float = 1f,
	val moonOpacity: Float = 1f,
	val sunColorPreset: String,
	val sunStyle: String = SunStyle.CLASSIC.name,
	val sunbeamMode: String = SunbeamMode.THROUGH_CLOUDS.name,
	val lensFlareEnabled: Boolean,
	val rainbowSizeScale: Float = 1f,
	val lensFlareMotionEnabled: Boolean,
	val distantAircraftEnabled: Boolean = true,
	val contrailStyle: String = ContrailStyle.CLASSIC.name,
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
	val birdFlockSize: String = BirdFlockSize.SMALL.name,
	val birdAppearanceInterval: String = BirdAppearanceInterval.NATURAL.name,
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
	val treeStyle: String = TreeStyle.EVERGREEN.name,
	val treeSeason: String = TreeSeason.SPRING.name,
	val labelVerticalPosition: Float = DEFAULT_LABEL_VERTICAL_POSITION,
	val wallpaperDimmingStrength: Float = 0f,
	val statusBarShadeStrength: Float = 0f,
	val seasonalCelebrationsEnabled: Boolean = true,
	val customSkyGradient: StoredCustomSkyGradient = StoredCustomSkyGradient(),
) {
	fun toDomain() = AppearancePresetSnapshot(
		backdropScene = enumValue(backdropScene, BackdropScene.entries),
		showWeatherLabel = showWeatherLabel,
		showLocationLabel = showLocationLabel,
		precipitationIntensityScale = precipitationIntensityScale,
		glassDropletsEnabled = glassDropletsEnabled,
		frostOnGlassEnabled = frostOnGlassEnabled,
		windIntensityScale = windIntensityScale,
		cloudIntensityScale = cloudIntensityScale,
		cloudSizeScale = normalizeCloudSizeScale(cloudSizeScale),
		cloudCountScale = cloudCountScale,
		cloudContrastScale = cloudContrastScale,
		skyBrightnessScale = skyBrightnessScale,
		nightBrightnessScale = nightBrightnessScale,
		skySaturationScale = skySaturationScale,
		skyColorPreset = enumValue(skyColorPreset, SkyColorPreset.entries),
		skyGreetingsEnabled = skyGreetingsEnabled,
		skyGreetingDurationSeconds = normalizeSkyGreetingDurationSeconds(skyGreetingDurationSeconds),
		skyGreetingVerticalPosition = normalizeSkyGreetingVerticalPosition(skyGreetingVerticalPosition),
		customSkyGradient = customSkyGradient.toDomain(),
		sunVisible = sunVisible,
		moonVisible = moonVisible,
		sunSizeScale = sunSizeScale,
		sunOpacity = normalizeSunOpacity(sunOpacity),
		sunHorizontalPosition = normalizeSunHorizontalPosition(sunHorizontalPosition),
		sunVerticalOffset = normalizeSunVerticalOffset(sunVerticalOffset),
		celestialPath = CelestialPath.fromStored(celestialArcEnabled, topEdgeArc),
		moonTopEdgeArc = moonTopEdgeArc,
		sunriseOffsetMinutes = normalizeSolarOffsetMinutes(sunriseOffsetMinutes),
		sunsetOffsetMinutes = normalizeSolarOffsetMinutes(sunsetOffsetMinutes),
		moonSizeScale = normalizeMoonSizeScale(moonSizeScale),
		moonOpacity = normalizeMoonOpacity(moonOpacity),
		sunColorPreset = enumValue(sunColorPreset, SunColorPreset.entries),
		sunStyle = enumValue(sunStyle, SunStyle.entries),
		sunbeamMode = enumValue(sunbeamMode, SunbeamMode.entries),
		lensFlareEnabled = lensFlareEnabled,
		rainbowSizeScale = normalizeRainbowSizeScale(rainbowSizeScale),
		lensFlareMotionEnabled = lensFlareMotionEnabled,
		distantAircraftEnabled = distantAircraftEnabled,
		contrailStyle = enumValue(contrailStyle, ContrailStyle.entries),
		butterfliesEnabled = butterfliesEnabled,
		beesEnabled = beesEnabled,
		firefliesEnabled = firefliesEnabled,
		hotAirBalloonsEnabled = hotAirBalloonsEnabled,
		pollenEnabled = pollenEnabled,
		countrysideSmokeEnabled = countrysideSmokeEnabled,
		woodenSwingEnabled = woodenSwingEnabled,
		woodenBenchEnabled = woodenBenchEnabled,
		loneTreeWalkerEnabled = loneTreeWalkerEnabled,
		walkerPauseSeconds = normalizeWalkerPauseSeconds(walkerPauseSeconds),
		walkerSwingVisitEnabled = walkerSwingVisitEnabled,
		walkerBenchVisitEnabled = walkerBenchVisitEnabled,
		villageAnimalsEnabled = villageAnimalsEnabled,
		villageGrandparentsEnabled = villageGrandparentsEnabled,
		birdFlockSize = enumValue(birdFlockSize, BirdFlockSize.entries),
		birdAppearanceInterval = enumValue(birdAppearanceInterval, BirdAppearanceInterval.entries),
		treesEnabled = treesEnabled,
		grassEnabled = grassEnabled,
		goldenUndergrassEnabled = goldenUndergrassEnabled,
		grassFlowersEnabled = grassFlowersEnabled,
		grassHeightScale = normalizeGrassHeightScale(grassHeightScale),
		grassDensityScale = normalizeGrassDensityScale(grassDensityScale),
		grassMovementScale = normalizeGrassMovementScale(grassMovementScale),
		groundHazeEnabled = groundHazeEnabled,
		sceneryVerticalOffset = normalizeSceneryVerticalOffset(sceneryVerticalOffset),
		groundHazeIntensityScale = normalizeGroundHazeIntensityScale(groundHazeIntensityScale),
		treeStyle = enumValue(treeStyle, TreeStyle.entries),
		treeSeason = enumValue(treeSeason, TreeSeason.entries),
		labelVerticalPosition = labelVerticalPosition,
		wallpaperDimmingStrength = normalizeReadabilityStrength(wallpaperDimmingStrength),
		statusBarShadeStrength = normalizeReadabilityStrength(statusBarShadeStrength),
		seasonalCelebrationsEnabled = seasonalCelebrationsEnabled
	)
}

private fun SavedAppearancePreset.toStored() = StoredPreset(
	id = id,
	name = name,
	snapshot = snapshot.toStored()
)

private fun AppearancePresetSnapshot.toStored() = StoredSnapshot(
	backdropScene = backdropScene.name,
	showWeatherLabel = showWeatherLabel,
	showLocationLabel = showLocationLabel,
	precipitationIntensityScale = precipitationIntensityScale,
	glassDropletsEnabled = glassDropletsEnabled,
	frostOnGlassEnabled = frostOnGlassEnabled,
	windIntensityScale = windIntensityScale,
	cloudIntensityScale = cloudIntensityScale,
	cloudSizeScale = normalizeCloudSizeScale(cloudSizeScale),
	cloudCountScale = cloudCountScale,
	cloudContrastScale = cloudContrastScale,
	skyBrightnessScale = skyBrightnessScale,
	nightBrightnessScale = nightBrightnessScale,
	skySaturationScale = skySaturationScale,
	skyColorPreset = skyColorPreset.name,
	skyGreetingsEnabled = skyGreetingsEnabled,
	skyGreetingDurationSeconds = normalizeSkyGreetingDurationSeconds(skyGreetingDurationSeconds),
	skyGreetingVerticalPosition = normalizeSkyGreetingVerticalPosition(skyGreetingVerticalPosition),
	customSkyGradient = customSkyGradient.toStored(),
	sunVisible = sunVisible,
	moonVisible = moonVisible,
	sunSizeScale = sunSizeScale,
	sunOpacity = normalizeSunOpacity(sunOpacity),
	moonSizeScale = normalizeMoonSizeScale(moonSizeScale),
	sunHorizontalPosition = normalizeSunHorizontalPosition(sunHorizontalPosition),
	sunVerticalOffset = normalizeSunVerticalOffset(sunVerticalOffset),
	celestialArcEnabled = celestialPath.movesAcrossSky,
	topEdgeArc = celestialPath == CelestialPath.TOP_EDGE_ARC,
	moonTopEdgeArc = moonTopEdgeArc,
	sunriseOffsetMinutes = normalizeSolarOffsetMinutes(sunriseOffsetMinutes),
	sunsetOffsetMinutes = normalizeSolarOffsetMinutes(sunsetOffsetMinutes),
	moonOpacity = normalizeMoonOpacity(moonOpacity),
	sunColorPreset = sunColorPreset.name,
	sunStyle = sunStyle.name,
	sunbeamMode = sunbeamMode.name,
	lensFlareEnabled = lensFlareEnabled,
	rainbowSizeScale = normalizeRainbowSizeScale(rainbowSizeScale),
	lensFlareMotionEnabled = lensFlareMotionEnabled,
	distantAircraftEnabled = distantAircraftEnabled,
	contrailStyle = contrailStyle.name,
	butterfliesEnabled = butterfliesEnabled,
	beesEnabled = beesEnabled,
	firefliesEnabled = firefliesEnabled,
	hotAirBalloonsEnabled = hotAirBalloonsEnabled,
	pollenEnabled = pollenEnabled,
	countrysideSmokeEnabled = countrysideSmokeEnabled,
	woodenSwingEnabled = woodenSwingEnabled,
	woodenBenchEnabled = woodenBenchEnabled,
	loneTreeWalkerEnabled = loneTreeWalkerEnabled,
	walkerPauseSeconds = normalizeWalkerPauseSeconds(walkerPauseSeconds),
	walkerSwingVisitEnabled = walkerSwingVisitEnabled,
	walkerBenchVisitEnabled = walkerBenchVisitEnabled,
	villageAnimalsEnabled = villageAnimalsEnabled,
	villageGrandparentsEnabled = villageGrandparentsEnabled,
	birdFlockSize = birdFlockSize.name,
	birdAppearanceInterval = birdAppearanceInterval.name,
	treesEnabled = treesEnabled,
	grassEnabled = grassEnabled,
	goldenUndergrassEnabled = goldenUndergrassEnabled,
	grassFlowersEnabled = grassFlowersEnabled,
	grassHeightScale = normalizeGrassHeightScale(grassHeightScale),
	grassDensityScale = normalizeGrassDensityScale(grassDensityScale),
	grassMovementScale = normalizeGrassMovementScale(grassMovementScale),
	groundHazeEnabled = groundHazeEnabled,
	sceneryVerticalOffset = normalizeSceneryVerticalOffset(sceneryVerticalOffset),
	groundHazeIntensityScale = normalizeGroundHazeIntensityScale(groundHazeIntensityScale),
	treeStyle = treeStyle.name,
	treeSeason = treeSeason.name,
	labelVerticalPosition = labelVerticalPosition,
	wallpaperDimmingStrength = normalizeReadabilityStrength(wallpaperDimmingStrength),
	statusBarShadeStrength = normalizeReadabilityStrength(statusBarShadeStrength),
	seasonalCelebrationsEnabled = seasonalCelebrationsEnabled
)

@Serializable
private data class StoredCustomSkyGradient(
	val startColor: Int = 0xFF32C5F4.toInt(),
	val middleColor: Int = 0xFFABEBFA.toInt(),
	val endColor: Int = 0xFFFFFFFF.toInt(),
	val threeColors: Boolean = false,
	val startPosition: Float = 0f,
	val middlePosition: Float = 0.5f,
	val endPosition: Float = 1f,
	val direction: String = SkyGradientDirection.VERTICAL.name
) {
	fun toDomain() = CustomSkyGradient(
		startColor = startColor,
		middleColor = middleColor,
		endColor = endColor,
		threeColors = threeColors,
		startPosition = startPosition,
		middlePosition = middlePosition,
		endPosition = endPosition,
		direction = enumValue(direction, SkyGradientDirection.entries)
	).normalized()
}

private fun CustomSkyGradient.toStored() = StoredCustomSkyGradient(
	startColor = startColor,
	middleColor = middleColor,
	endColor = endColor,
	threeColors = threeColors,
	startPosition = startPosition,
	middlePosition = middlePosition,
	endPosition = endPosition,
	direction = direction.name
)

private fun <T : Enum<T>> enumValue(name: String, values: Iterable<T>) = values.firstOrNull { it.name == name } ?: throw IllegalArgumentException("Unknown enum value")

internal fun appearancePresetNameKey(name: String) = Normalizer.normalize(name.trim().lowercase(Locale.ROOT), Normalizer.Form.NFC)

/** Bump whenever persisted preset snapshot fields or their supported values change. */
internal const val APPEARANCE_PRESET_SCHEMA_VERSION = 55
internal const val APPEARANCE_PRESET_NAME_MAX_LENGTH = 40
internal const val APPEARANCE_PRESETS_KEY_NAME = "appearance_presets_json"
private val SUPPORTED_APPEARANCE_PRESET_SCHEMA_VERSIONS = 1..APPEARANCE_PRESET_SCHEMA_VERSION
private val PRESETS_KEY = stringPreferencesKey(APPEARANCE_PRESETS_KEY_NAME)
