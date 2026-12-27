package xyz.attacktive.weatherd.domain.render

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import xyz.attacktive.weatherd.BuildConfig
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.debugToolsEnabled
import xyz.attacktive.weatherd.di.ApplicationScope
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.GeoLocation
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.OverrideClockReading
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.WeatherLabel
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.WeatherObservation
import xyz.attacktive.weatherd.domain.model.WeatherProviderType
import xyz.attacktive.weatherd.domain.model.WeatherSnapshot
import xyz.attacktive.weatherd.domain.model.WeatherSource
import xyz.attacktive.weatherd.domain.model.normalizeCloudSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeWalkerPauseSeconds
import xyz.attacktive.weatherd.domain.model.normalizeGrassDensityScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassHeightScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassMovementScale
import xyz.attacktive.weatherd.domain.model.normalizeSceneryVerticalOffset
import xyz.attacktive.weatherd.domain.model.normalizeGroundHazeIntensityScale
import xyz.attacktive.weatherd.domain.model.normalizeRainbowSizeScale
import xyz.attacktive.weatherd.domain.model.normalizeSolarOffsetMinutes
import xyz.attacktive.weatherd.domain.model.normalizeSunHorizontalPosition
import xyz.attacktive.weatherd.domain.model.normalizeSunVerticalOffset
import xyz.attacktive.weatherd.domain.model.normalizeSunOpacity
import xyz.attacktive.weatherd.domain.model.resolvedTreeSeason
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis
import xyz.attacktive.weatherd.domain.repository.CachedWeather
import xyz.attacktive.weatherd.domain.repository.LocationRepository
import xyz.attacktive.weatherd.domain.repository.PhotoBackgroundRepository
import xyz.attacktive.weatherd.domain.repository.ReverseGeocodingRepository
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.WeatherCacheRepository
import xyz.attacktive.weatherd.domain.repository.WeatherRepository
import xyz.attacktive.weatherd.domain.repository.expireWeatherOverride
import xyz.attacktive.weatherd.domain.weather.LocalSolarTimesCache
import xyz.attacktive.weatherd.domain.weather.formatWeatherSummary
import xyz.attacktive.weatherd.domain.weather.moonPhaseFor
import xyz.attacktive.weatherd.domain.weather.weatherLabelFor
import xyz.attacktive.weatherd.util.AppLogger

data class WeatherSceneStatus(
	val locationLabel: String? = null,
	val lastRefreshEpochSeconds: Long? = null,
	val weatherSource: WeatherSource? = null,
	val lastFailureEpochSeconds: Long? = null,
	val weatherNotice: WeatherNotice? = null,
	val weatherCondition: WeatherLabel? = null,
	val manualLocation: GeoLocation? = null,
	val temperatureCelsius: Double? = null
)

/** Immutable scene inputs; changing the selected scene never needs to acquire weather. */
data class WeatherSceneState(
	val settings: AppSettings,
	val snapshot: WeatherSnapshot? = null,
	val snapshotTarget: WeatherSceneTarget? = null,
	val deviceLocation: GeoLocation? = null,
	val photoRevision: Int = 0,
	val locationLabel: String? = null,
	val locationLabelTarget: WeatherSceneTarget? = null,
	val snapshotNotice: WeatherNotice? = null,
	val failedRefreshTarget: WeatherSceneTarget? = null,
	val restoredSnapshot: Boolean = false,
	val walkerTrip: WalkerTripAnchor? = null,
	val walkerSchedule: WalkerScheduleSnapshot? = null
) {
	val simulatorActive: Boolean
		get() = sceneSimulatorOverridesWeather(settings.sceneMode, settings.sceneSimulatorEnabled, debugToolsEnabled)

	val weatherNotice: WeatherNotice?
		get() = if (snapshot == null) {
			WeatherNotice.UNAVAILABLE
		} else if (restoredSnapshot || failedRefreshTarget?.matchesWeather(settings, deviceLocation) == true || snapshotTarget?.matchesWeather(settings, deviceLocation) != true) {
			snapshotNotice
		} else {
			null
		}
}

data class WalkerScheduleSnapshot internal constructor(
	internal val clock: Double,
	internal val epochSeconds: Long,
	internal val swing: Boolean,
	internal val bench: Boolean,
	internal val autoBench: Boolean,
	internal val visit: Boolean,
	internal val eligible: Boolean
)

private fun WeatherSceneState.seasonAt(nowEpochSeconds: Long): TreeSeason {
	val latitude = if (WeatherSceneTarget.selectsDeviceLocation(settings)) { deviceLocation?.latitude } else { settings.manualLatitude }

	return resolvedTreeSeason(settings.treeSeason, nowEpochSeconds, latitude)
}

private fun WeatherSceneState.visitsSwing() = settings.woodenSwingEnabled && settings.walkerSwingVisitEnabled

private fun WeatherSceneState.visitsBench(nowEpochSeconds: Long) = settings.woodenBenchEnabled && settings.walkerBenchVisitEnabled && seasonAt(nowEpochSeconds) == TreeSeason.SUMMER

private fun WeatherSceneState.walkerTripAt(nowEpochSeconds: Long): WalkerTripAnchor? {
	val schedule = walkerSchedule ?: return walkerTrip
	if (!schedule.autoBench || schedule.bench || settings.treeSeason != TreeSeason.AUTO || seasonAt(schedule.epochSeconds) == TreeSeason.SUMMER || !visitsBench(nowEpochSeconds)) {
		return walkerTrip
	}

	val now = Instant.ofEpochSecond(nowEpochSeconds).atZone(ZoneOffset.UTC)
	val startMonth = if (now.monthValue in 6..8) { 6 } else { 12 }
	val year = if (startMonth == 12 && now.monthValue < 3) { now.year - 1 } else { now.year }
	val boundary = LocalDate.of(year, startMonth, 1).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
	if (schedule.epochSeconds >= boundary) {
		return walkerTrip
	}

	val clock = schedule.clock + (boundary - schedule.epochSeconds)
	val trip = walkerTrip.forWeather(clock, normalizeWalkerPauseSeconds(settings.walkerPauseSeconds), schedule.visit, schedule.eligible)

	return if (schedule.swing) { trip.withDualVisits(clock, WalkerDestination.SWING) } else { trip }
}

private fun WeatherSceneState.walkerScheduleAt(clock: Double, nowEpochSeconds: Long): WalkerScheduleSnapshot? {
	if (settings.backdropScene != BackdropScene.LONE_TREE || !settings.loneTreeWalkerEnabled) {
		return null
	}

	val swing = visitsSwing()
	val bench = visitsBench(nowEpochSeconds)
	val autoBench = settings.treeSeason == TreeSeason.AUTO && settings.woodenBenchEnabled && settings.walkerBenchVisitEnabled
	if (!swing && !bench && !autoBench) {
		return null
	}

	val preset = if (simulatorActive || settings.sceneMode == SceneMode.WEATHER_OVERRIDE) {
		SCENE_PRESETS[settings.sceneSimulatorPresetIndex.coerceIn(0, SCENE_PRESETS.lastIndex)]
	} else {
		null
	}

	val condition = if (preset == null) { snapshot?.observation?.condition } else { null }
	val precipitation = preset?.precipitation?.kind ?: condition?.precipitationKind
	val visit = precipitation != PrecipitationKind.RAIN
	val sheltered = precipitation == PrecipitationKind.SLEET || preset?.thunder == true || condition?.thunder == true || condition?.fog == true || (preset?.fogDensity ?: 0f) >= WALKER_FOG_HIDE

	return WalkerScheduleSnapshot(clock, nowEpochSeconds, swing, bench, autoBench, visit, visit && !sheltered)
}

internal fun WeatherSceneState.withWalkerWeather(clock: Double = System.nanoTime() / 1e9, nowEpochSeconds: Long = System.currentTimeMillis() / 1000L, previous: WeatherSceneState = this): WeatherSceneState {
	val schedule = walkerScheduleAt(clock, nowEpochSeconds)
	if (schedule == null || !schedule.swing && !schedule.bench) {
		return if (walkerTrip == null && walkerSchedule == schedule) { this } else { copy(walkerTrip = null, walkerSchedule = schedule) }
	}

	val prior = previous.walkerTripAt(nowEpochSeconds)
	val trip = prior.forWeather(clock, normalizeWalkerPauseSeconds(settings.walkerPauseSeconds), schedule.visit, schedule.eligible)
	val anchor = when {
		!schedule.swing || !schedule.bench -> trip
		prior == null -> trip.withDualVisits(clock, WalkerDestination.NONE)
		!previous.visitsSwing() -> trip.withDualVisits(clock, WalkerDestination.BENCH)
		!previous.visitsBench(nowEpochSeconds) -> trip.withDualVisits(clock, WalkerDestination.SWING)
		else -> trip
	}

	return copy(walkerTrip = anchor, walkerSchedule = schedule)
}

private data class WeatherRefreshTarget(
	val useDeviceLocation: Boolean,
	val latitude: Double?,
	val longitude: Double?,
	val provider: WeatherProviderType,
	val fallbackProvider: WeatherProviderType,
	val showLocationLabel: Boolean,
	val resolveLocationName: Boolean
)

private data class WeatherRequestKey(
	val latitude: Double,
	val longitude: Double,
	val provider: WeatherProviderType,
	val fallbackProvider: WeatherProviderType
)

private data class WeatherRequestToken(
	val key: WeatherRequestKey,
	val generation: Long,
	val sequence: Long
)

private data class WeatherRefreshFailure(
	val request: WeatherRequestToken,
	val target: WeatherSceneTarget,
	val epochSeconds: Long,
	val retryDelaySeconds: Long
)

internal enum class WeatherRefreshOutcome {
	REFRESHED,
	PAUSED,
	SKIPPED
}

internal fun sceneSimulatorOverridesWeather(
	sceneMode: SceneMode,
	sceneSimulatorEnabled: Boolean,
	debugToolsEnabled: Boolean
) = sceneMode == SceneMode.FULL_SIMULATION && (sceneSimulatorEnabled || debugToolsEnabled)

/**
 * Shared source of truth for the current [SceneParams], so the live wallpaper and the in-app preview never disagree about what to draw.
 * Live weather is fetched lazily and cached, including while a weather-only override is displayed.
 * Settings and weather publish independently into one immutable input snapshot, shared by both rendering surfaces.
 */
@Singleton
class WeatherSceneProvider @Inject constructor(
	@ApplicationContext private val context: Context,
	private val locationRepository: LocationRepository,
	private val weatherRepository: WeatherRepository,
	private val reverseGeocodingRepository: ReverseGeocodingRepository,
	private val settingsRepository: SettingsRepository,
	private val photoBackgroundRepository: PhotoBackgroundRepository,
	private val logger: AppLogger,
	@ApplicationScope private val applicationScope: CoroutineScope,
	private val weatherCacheRepository: WeatherCacheRepository
) {
	private val _status = MutableStateFlow(WeatherSceneStatus(weatherNotice = WeatherNotice.UNAVAILABLE))
	val status: StateFlow<WeatherSceneStatus> = _status.asStateFlow()

	private val _sceneState = MutableStateFlow(WeatherSceneState(settingsRepository.defaults))
	val sceneState: StateFlow<WeatherSceneState> = _sceneState.asStateFlow()

	private val snapshot: WeatherSnapshot?
		get() = _sceneState.value.snapshot

	private val localSolarTimes = LocalSolarTimesCache()

	@Volatile private var lastRefreshEpochSeconds = 0L
	@Volatile private var lastLocationKey: String? = null
	@Volatile private var lastAttemptedWeatherProvider: WeatherProviderType? = null
	@Volatile private var lastAttemptedWeatherFallbackProvider: WeatherProviderType? = null

	private val refreshLock = Any()
	private var pendingRefreshTarget: WeatherRefreshTarget? = null
	private var pendingRefresh: Deferred<Result<WeatherRefreshOutcome>>? = null
	private val weatherRequestLock = Any()
	private var activeWeatherRequestKey: WeatherRequestKey? = null
	private var weatherRequestGeneration = 0L
	private var weatherRequestSequence = 0L
	private var lastPublishedWeatherRequestSequence = 0L
	@Volatile private var refreshFailure: WeatherRefreshFailure? = null
	private val locationLabel: String?
		get() = _sceneState.value.locationLabel

	private val deviceFixLock = Any()
	private val lastDeviceFix: GeoLocation?
		get() = _sceneState.value.deviceLocation

	@Volatile private var geocodedKey: String? = null
	private var labelLookup: Job? = null
	private val cacheWrites = MutableStateFlow<CachedWeather?>(null)

	init {
		applicationScope.launch(start = CoroutineStart.UNDISPATCHED) {
			combine(settingsRepository.settings, photoBackgroundRepository.state) { settings, photos ->
				val photoRevision = if (settings.backdropScene == BackdropScene.PHOTO) {
					photos.revision
				} else {
					0
				}

				settings to photoRevision
			}.collect { (settings, revision) ->
				_sceneState.update { it.copy(settings = settings, photoRevision = revision).withWalkerWeather(previous = it) }

				publishStatus()
			}
		}

		applicationScope.launch {
			val cached = weatherCacheRepository.load()
			if (cached != null) {
				synchronized(weatherRequestLock) {
					if (snapshot == null) {
						val restored = withResolvedDeviceLabel(cached, sceneState.value)
						_sceneState.update {
							it.copy(
								snapshot = cached.snapshot,
								snapshotTarget = cached.target,
								snapshotNotice = restored.notice,
								restoredSnapshot = true
							).withWalkerWeather()
						}

						if (restored !== cached) {
							cacheWrites.value = restored
						}

						lastRefreshEpochSeconds = cached.refreshedAtEpochSeconds
						publishStatus()
					}
				}
			}

			cacheWrites.filterNotNull().collect { weatherCacheRepository.save(it) }
		}
	}

	/** The scene to draw at [nowEpochSeconds]; a clock-lit clear sky until the first weather fetch lands. */
	fun paramsFor(nowEpochSeconds: Long, state: WeatherSceneState = sceneState.value, debugToolsAvailable: Boolean = debugToolsEnabled): SceneParams = with(state.settings) {
		val effectiveTreeSeason = state.seasonAt(nowEpochSeconds)
		val smokeSlot = countrysideSmokeSlotStartEpochSeconds(countrysideSmokeEnabled, backdropScene, nowEpochSeconds)

		val now = Instant.ofEpochSecond(nowEpochSeconds)
		val holiday = resolvedHolidayCelebration(
			now = now,
			enabled = seasonalCelebrationsEnabled,
			force = forceHolidayCelebration,
			forced = forcedHolidayCelebration,
			debugBuild = BuildConfig.DEBUG,
			birthday = birthdayCelebrationAt(now, birthdayCelebrationEnabled, birthdayDate, birthdayEveryDay)
		)

		if (sceneSimulatorOverridesWeather(sceneMode, sceneSimulatorEnabled, debugToolsAvailable)) {
			return@with simulatorParams(nowEpochSeconds, state, holiday, effectiveTreeSeason, smokeSlot)
		}

		if (sceneMode == SceneMode.WEATHER_OVERRIDE && !weatherOverrideExpired(state.settings)) {
			return@with simulatorParams(nowEpochSeconds, state, holiday, effectiveTreeSeason, smokeSlot, manualWeather = true)
		}

		val snapshot = state.snapshot ?: return@with fallbackParams(nowEpochSeconds, state, holiday, effectiveTreeSeason, smokeSlot)

		sceneParamsFor(
			weatherNotice = state.weatherNotice.takeUnless { hideStaleWeatherWarning },
			snapshot = snapshot,
			nowEpochSeconds = nowEpochSeconds,
			holidayCelebration = holiday.skyVisitor,
			christmasTreeEnabled = holiday.christmasTreeEnabled,
			birthdayGreeting = birthdayGreetingFor(holiday.skyVisitor),
			backdropScene = backdropScene,
			photoRevision = state.photoRevision,
			overlayLabels = overlayLabels(snapshot, state),
			precipitationScale = precipitationIntensityScale,
			windScale = windIntensityScale,
			cloudScale = cloudIntensityScale,
			cloudSizeScale = normalizeCloudSizeScale(cloudSizeScale),
			cloudCountScale = cloudCountScale,
			cloudContrastScale = cloudContrastScale,
			skyBrightnessScale = skyBrightnessScale,
			nightBrightnessScale = nightBrightnessScale,
			skySaturationScale = skySaturationScale,
			skyColorPreset = skyColorPreset,
			customSkyGradient = customSkyGradient,
			sunVisible = sunVisible,
			moonVisible = moonVisible,
			sunSizeScale = sunSizeScale,
			sunOpacity = sunOpacity,
			sunriseOffsetMinutes = sunriseOffsetMinutes,
			sunsetOffsetMinutes = sunsetOffsetMinutes,
			moonSizeScale = moonSizeScale,
			moonOpacity = moonOpacity,
			sunHorizontalPosition = sunHorizontalPosition,
			sunVerticalOffset = sunVerticalOffset,
			celestialPath = celestialPath,
			sunColorPreset = sunColorPreset,
			sunStyle = sunStyle,
			sunbeamMode = sunbeamMode,
			lensFlareEnabled = lensFlareEnabled,
			rainbowSizeScale = rainbowSizeScale,
			lensFlareMotionEnabled = lensFlareMotionEnabled,
			distantAircraftEnabled = distantAircraftEnabled,
			contrailStyle = contrailStyle,
			butterfliesEnabled = butterfliesEnabled,
			beesEnabled = beesEnabled,
			firefliesEnabled = firefliesEnabled,
			pollenEnabled = pollenEnabled,
			countrysideSmokeSlotStartEpochSeconds = smokeSlot,
			woodenSwingEnabled = woodenSwingEnabled,
			loneTreeWalkerEnabled = loneTreeWalkerEnabled,
			walkerPauseSeconds = normalizeWalkerPauseSeconds(walkerPauseSeconds),
			walkerSwingVisitEnabled = walkerSwingVisitEnabled,
			woodenBenchEnabled = woodenBenchEnabled,
			walkerBenchVisitEnabled = walkerBenchVisitEnabled,
			walkerTrip = state.walkerTripAt(nowEpochSeconds),
			villageAnimalsEnabled = villageAnimalsEnabled,
			villageGrandparentsEnabled = villageGrandparentsEnabled,
			birdFlockSize = birdFlockSize,
			birdAppearanceInterval = birdAppearanceInterval,
			glassDropletsEnabled = glassDropletsEnabled,
			frostOnGlassEnabled = frostOnGlassEnabled,
			treesEnabled = treesEnabled,
			grassEnabled = grassEnabled,
			goldenUndergrassEnabled = goldenUndergrassEnabled,
			grassHeightScale = normalizeGrassHeightScale(grassHeightScale),
			grassDensityScale = normalizeGrassDensityScale(grassDensityScale),
			grassMovementScale = normalizeGrassMovementScale(grassMovementScale),
			groundHazeEnabled = groundHazeEnabled,
			sceneryVerticalOffset = normalizeSceneryVerticalOffset(sceneryVerticalOffset),
			groundHazeIntensityScale = normalizeGroundHazeIntensityScale(groundHazeIntensityScale),
			treeStyle = treeStyle,
			treeSeason = effectiveTreeSeason,
			labelVerticalPosition = labelVerticalPosition,
			wallpaperDimmingStrength = wallpaperDimmingStrength,
			statusBarShadeStrength = statusBarShadeStrength
		)
	}

	/**
	 * Fetches fresh weather for the current location, unless a fetch succeeded within the user's configured refresh interval; [force] bypasses only that weather throttle and keeps the normal device-location freshness policy.
	 * A change in location settings (device↔manual, or a new city) or weather provider also bypasses the interval, so the scene tracks the new source on the next refresh instead of waiting out the throttle.
	 * No-ops without a location fix or permission, leaving the last known scene in place.
	 */
	suspend fun refresh(nowEpochSeconds: Long, force: Boolean = false, resolveLocationName: Boolean = false) {
		if (force) {
			refreshWithResult(nowEpochSeconds, force = true, resolveLocationName = resolveLocationName)

			return
		}

		val settings = settingsRepository.settings.first()
		val target = WeatherRefreshTarget(
			useDeviceLocation = settings.useDeviceLocation,
			latitude = settings.manualLatitude,
			longitude = settings.manualLongitude,
			provider = settings.weatherProvider,
			fallbackProvider = settings.weatherFallbackProvider,
			showLocationLabel = settings.showLocationLabel,
			resolveLocationName = resolveLocationName
		)

		val request = synchronized(refreshLock) {
			pendingRefresh?.takeIf { pendingRefreshTarget == target && !it.isCompleted } ?: applicationScope.async(start = CoroutineStart.LAZY) {
				refreshWithResult(nowEpochSeconds, resolveLocationName = resolveLocationName)
			}.also { pending ->
				pendingRefreshTarget = target
				pendingRefresh = pending
				pending.invokeOnCompletion {
					synchronized(refreshLock) {
						if (pendingRefresh === pending) {
							pendingRefresh = null
							pendingRefreshTarget = null
						}
					}
				}
			}
		}

		request.await()
	}

	/** The refresh result for background callers that need to distinguish provider failure, a completed refresh, and an intentional skip. */
	internal suspend fun refreshWithResult(nowEpochSeconds: Long, force: Boolean = false, resolveLocationName: Boolean = false, debugToolsAvailable: Boolean = debugToolsEnabled): Result<WeatherRefreshOutcome> {
		if (force) {
			synchronized(refreshLock) {
				pendingRefresh = null
				pendingRefreshTarget = null
			}
		}

		val settings = settingsRepository.settings.first()
		if (sceneSimulatorOverridesWeather(settings.sceneMode, settings.sceneSimulatorEnabled, debugToolsAvailable)) {
			refreshSimulatorStatus(settings, resolveLocationName)

			return Result.success(WeatherRefreshOutcome.PAUSED)
		}

		refreshLocationLabel(settings, resolveLocationName)

		val locationKey = locationKey(settings)
		if (weatherRefreshIsThrottled(settings, locationKey, nowEpochSeconds, force)) {
			return Result.success(WeatherRefreshOutcome.SKIPPED)
		}

		val publishedBeforeLocation = synchronized(weatherRequestLock) { lastPublishedWeatherRequestSequence }

		val location = resolveLocation(settings)
		if (location == null) {
			if (weatherRequestIsCurrent(settings)) {
				synchronized(weatherRequestLock) {
					if (lastPublishedWeatherRequestSequence == publishedBeforeLocation) {
						_sceneState.update { it.copy(failedRefreshTarget = WeatherSceneTarget.from(settings, it.deviceLocation)) }

						publishStatus()
					}
				}
			}

			logger.debug(TAG, "no location fix; keeping ${weatherFallbackDescription()}")

			return Result.success(WeatherRefreshOutcome.SKIPPED)
		}

		if (!weatherRequestIsCurrent(settings)) {
			logger.debug(TAG, "discarding obsolete weather request before location update")

			return Result.success(WeatherRefreshOutcome.SKIPPED)
		}

		// The device fix is remembered and the label refreshed again now that one exists — the first refresh has nothing cached for the pre-throttle pass to geocode.
		rememberDeviceFix(settings, location)
		refreshLocationLabel(settings, resolveLocationName)

		if (!weatherRequestIsCurrent(settings)) {
			logger.debug(TAG, "discarding obsolete weather request before fetch")

			return Result.success(WeatherRefreshOutcome.SKIPPED)
		}

		/*
		 * A provider change is an immediate-refresh trigger, not a retry policy.
		 * Consume it when the request is attempted so a failing provider does not bypass the normal interval on every visibility change.
		 */
		lastAttemptedWeatherProvider = settings.weatherProvider
		lastAttemptedWeatherFallbackProvider = settings.weatherFallbackProvider
		val request = beginWeatherRequest(settings, location)
		val requestState = sceneState.value
		val requestLocationLabel = if (!WeatherSceneTarget.selectsDeviceLocation(settings)) {
			settings.manualLocationLabel
		} else {
			requestState.locationLabel.takeIf { requestState.locationLabelTarget?.matchesLocation(settings, location) == true }
		}

		val weatherResult = weatherRepository.current(location.latitude, location.longitude)
		if (weatherResult.isFailure) {
			publishWeatherFailure(request, settings, location, nowEpochSeconds)

			return weatherResult.map { WeatherRefreshOutcome.REFRESHED }
		}

		val latestSettings = settingsRepository.settings.first()

		return weatherResult.map { weather ->
			if (!publishWeatherResponse(request, settings, latestSettings, weather, nowEpochSeconds, locationKey, location, requestLocationLabel)) {
				logger.debug(TAG, "discarding obsolete weather response")

				return@map WeatherRefreshOutcome.SKIPPED
			}

			val cloudCover = weather.observation.cloudCover
			logger.debug(TAG, "weather refreshed: provider=${weather.source.provider}, condition=${weather.observation.condition.label}, cloud=${cloudCover.totalPercent}%${cloudLayerDescription(weather)}")

			WeatherRefreshOutcome.REFRESHED
		}
	}

	private fun weatherRefreshIsThrottled(settings: AppSettings, locationKey: String, nowEpochSeconds: Long, force: Boolean): Boolean {
		val state = sceneState.value
		val failure = refreshFailure?.takeIf { it.target.matchesWeather(settings, state.deviceLocation) }
		if (failure != null) {
			return !force && nowEpochSeconds >= failure.epochSeconds && nowEpochSeconds - failure.epochSeconds < failure.retryDelaySeconds
		}

		if (state.restoredSnapshot) {
			return false
		}

		val locationChanged = locationKey != lastLocationKey || state.snapshotTarget?.matchesLocation(settings, state.deviceLocation) == false
		val weatherProviderChanged = settings.weatherProvider != lastAttemptedWeatherProvider || settings.weatherFallbackProvider != lastAttemptedWeatherFallbackProvider
		val minRefreshSeconds = settings.updateIntervalMinutes * SECONDS_PER_MINUTE

		return !force && !locationChanged && !weatherProviderChanged && nowEpochSeconds >= lastRefreshEpochSeconds && nowEpochSeconds - lastRefreshEpochSeconds < minRefreshSeconds
	}

	/** A failed target retries with bounded backoff; obsolete failures cannot replace newer success or failure state. */
	private suspend fun publishWeatherFailure(request: WeatherRequestToken, settings: AppSettings, location: GeoLocation, nowEpochSeconds: Long) {
		if (!weatherRequestIsCurrent(settings)) {
			return
		}

		synchronized(weatherRequestLock) {
			val previous = refreshFailure
			if (request.generation != weatherRequestGeneration || request.key != activeWeatherRequestKey || request.sequence <= lastPublishedWeatherRequestSequence || request.sequence <= (previous?.request?.sequence ?: 0L)) {
				return@synchronized
			}

			val target = WeatherSceneTarget.from(settings, location)
			val delay = if (previous?.target == target) {
				(previous.retryDelaySeconds * 2).coerceAtMost(MAX_RETRY_SECONDS)
			} else {
				INITIAL_RETRY_SECONDS
			}

			refreshFailure = WeatherRefreshFailure(request, target, nowEpochSeconds, delay)
			_sceneState.update { it.copy(failedRefreshTarget = target) }

			publishStatus()
		}
	}

	private fun weatherFallbackDescription() = if (snapshot == null) {
		"fallback scene"
	} else {
		"last snapshot"
	}

	private fun cloudLayerDescription(weather: WeatherSnapshot): String {
		val layers = weather.observation.cloudCover.layers ?: return ", layers=unavailable"

		return ", low=${layers.lowPercent}%, mid=${layers.midPercent}%, high=${layers.highPercent}%"
	}

	private fun beginWeatherRequest(settings: AppSettings, location: GeoLocation) = synchronized(weatherRequestLock) {
		val key = WeatherRequestKey(
			latitude = location.latitude,
			longitude = location.longitude,
			provider = settings.weatherProvider,
			fallbackProvider = settings.weatherFallbackProvider
		)

		if (key != activeWeatherRequestKey) {
			activeWeatherRequestKey = key
			weatherRequestGeneration += 1
			lastPublishedWeatherRequestSequence = 0
		}

		weatherRequestSequence += 1

		WeatherRequestToken(
			key = key,
			generation = weatherRequestGeneration,
			sequence = weatherRequestSequence
		)
	}

	private fun publishWeatherResponse(
		request: WeatherRequestToken,
		requestSettings: AppSettings,
		latestSettings: AppSettings,
		weather: WeatherSnapshot,
		nowEpochSeconds: Long,
		locationKey: String,
		location: GeoLocation,
		requestLocationLabel: String?
	): Boolean {
		if (!sameWeatherRequest(requestSettings, latestSettings)) {
			return false
		}

		return synchronized(weatherRequestLock) {
			if (request.generation != weatherRequestGeneration || request.key != activeWeatherRequestKey || request.sequence <= lastPublishedWeatherRequestSequence) {
				false
			} else {
				lastPublishedWeatherRequestSequence = request.sequence
				if (request.sequence > (refreshFailure?.request?.sequence ?: 0L)) {
					refreshFailure = null
				}

				val target = WeatherSceneTarget.from(requestSettings, location)
				val state = sceneState.value
				val label = requestLocationLabel ?: state.locationLabel.takeIf { state.locationLabelTarget?.matchesLocation(requestSettings, location) == true }

				val cached = CachedWeather(weather, target, nowEpochSeconds, label)
				_sceneState.update {
					it.copy(
						snapshot = weather,
						snapshotTarget = target,
						snapshotNotice = cached.notice,
						failedRefreshTarget = refreshFailure?.target,
						restoredSnapshot = false
					).withWalkerWeather()
				}

				cacheWrites.value = cached

				lastRefreshEpochSeconds = nowEpochSeconds
				lastLocationKey = locationKey
				publishStatus()
				true
			}
		}
	}

	internal suspend fun expireWeatherOverrideWhileVisible(clock: () -> OverrideClockReading = settingsRepository::readOverrideClock) {
		sceneState.map { it.settings }.distinctUntilChanged().collectLatest { settings ->
			if (settings.sceneMode != SceneMode.WEATHER_OVERRIDE) {
				return@collectLatest
			}

			while (true) {
				val remaining = settings.weatherOverrideRemainingMillis(clock()) ?: return@collectLatest
				if (remaining <= 0L) {
					settingsRepository.expireWeatherOverride()

					return@collectLatest
				}

				delay(remaining)
			}
		}
	}

	private fun weatherOverrideExpired(settings: AppSettings) = settings.weatherOverrideTiming != null && settings.weatherOverrideRemainingMillis(settingsRepository.readOverrideClock()) == 0L

	private fun matchingSolarSnapshot(state: WeatherSceneState): WeatherSnapshot? {
		val target = state.snapshotTarget ?: return null
		val unknownDeviceFix = state.restoredSnapshot && target.useDeviceLocation && state.deviceLocation == null && WeatherSceneTarget.selectsDeviceLocation(state.settings)

		return state.snapshot.takeIf { unknownDeviceFix || target.matchesLocation(state.settings, state.deviceLocation) }
	}

	private fun localTiming(nowEpochSeconds: Long, state: WeatherSceneState): SceneTiming {
		val settings = state.settings
		val usesDeviceLocation = WeatherSceneTarget.selectsDeviceLocation(settings)
		val latitude = if (usesDeviceLocation) { state.deviceLocation?.latitude } else { settings.manualLatitude }

		val longitude = if (usesDeviceLocation) { state.deviceLocation?.longitude } else { settings.manualLongitude }

		val solarTimes = if (latitude != null && longitude != null) {
			localSolarTimes.forLocation(
				nowEpochSeconds,
				latitude,
				longitude,
				normalizeSolarOffsetMinutes(settings.sunriseOffsetMinutes),
				normalizeSolarOffsetMinutes(settings.sunsetOffsetMinutes),
				settings.celestialPath.movesAcrossSky
			)
		} else {
			null
		}

		val edgeRaysVisible = settings.sunVisible && settings.sunStyle == SunStyle.EDGE_RAYS

		if (solarTimes == null) {
			return sceneTimingFor(nowEpochSeconds, clockDayPhase(nowEpochSeconds), null, null, settings.celestialPath.movesAcrossSky, edgeRaysVisible, allowsClockFallback = true)
		}

		return localSceneTiming(nowEpochSeconds, solarTimes, settings.celestialPath.movesAcrossSky, edgeRaysVisible)
	}

	private fun simulatorTiming(nowEpochSeconds: Long, state: WeatherSceneState, manualWeather: Boolean): SceneTiming {
		if (!manualWeather) {
			return SceneTiming(state.settings.sceneSimulatorDayPhase, state.settings.sceneSimulatorCelestialProgress.coerceIn(0f, 1f))
		}

		val snapshot = matchingSolarSnapshot(state) ?: return localTiming(nowEpochSeconds, state)

		val settings = state.settings

		return snapshotSceneTiming(
			nowEpochSeconds,
			snapshot,
			settings.celestialPath.movesAcrossSky,
			settings.sunVisible && settings.sunStyle == SunStyle.EDGE_RAYS,
			normalizeSolarOffsetMinutes(settings.sunriseOffsetMinutes),
			normalizeSolarOffsetMinutes(settings.sunsetOffsetMinutes)
		)
	}

	/** The persisted simulator scene, carrying the same display preferences as live weather while replacing its meteorological fields. */
	private fun simulatorParams(nowEpochSeconds: Long, state: WeatherSceneState, holiday: ResolvedCelebration, season: TreeSeason, smokeSlot: Long?, manualWeather: Boolean = false) = with(state.settings) {
		val preset = SCENE_PRESETS[sceneSimulatorPresetIndex.coerceIn(0, SCENE_PRESETS.lastIndex)]
		val timing = simulatorTiming(nowEpochSeconds, state, manualWeather)

		val weatherLabel = if (!showWeatherLabel) {
			null
		} else if (manualWeather) {
			context.getString(R.string.weather_override_manual_condition, context.getString(preset.labelRes))
		} else {
			context.getString(preset.labelRes)
		}

		debugSceneParams(
			preset = preset,
			dayPhase = timing.phase,
			holidayCelebration = holiday.skyVisitor,
			christmasTreeEnabled = holiday.christmasTreeEnabled,
			birthdayGreeting = birthdayGreetingFor(holiday.skyVisitor),
			precipitationScale = precipitationIntensityScale,
			windScale = windIntensityScale,
			cloudScale = cloudIntensityScale,
			cloudSizeScale = normalizeCloudSizeScale(cloudSizeScale),
			cloudCountScale = cloudCountScale,
			cloudContrastScale = cloudContrastScale,
			skyBrightnessScale = skyBrightnessScale,
			nightBrightnessScale = nightBrightnessScale,
			skySaturationScale = skySaturationScale,
			skyColorPreset = skyColorPreset,
			customSkyGradient = customSkyGradient,
			moonPhase = moonPhaseFor(nowEpochSeconds),
			sunVisible = sunVisible,
			moonVisible = moonVisible,
			sunSizeScale = sunSizeScale,
			sunOpacity = sunOpacity,
			sunriseOffsetMinutes = sunriseOffsetMinutes,
			sunsetOffsetMinutes = sunsetOffsetMinutes,
			moonSizeScale = moonSizeScale,
			moonOpacity = moonOpacity,
			sunColorPreset = sunColorPreset,
			sunHorizontalPosition = sunHorizontalPosition,
			sunVerticalOffset = sunVerticalOffset,
			celestialPath = celestialPath,
			sunStyle = sunStyle,
			sunbeamMode = sunbeamMode,
			lensFlareEnabled = lensFlareEnabled,
			rainbowSizeScale = rainbowSizeScale,
			celestialProgress = timing.progress,
			edgeRayPhaseProgress = timing.edgeRayPhaseProgress,
			lensFlareMotionEnabled = lensFlareMotionEnabled,
			distantAircraftEnabled = distantAircraftEnabled,
			contrailStyle = contrailStyle,
			butterfliesEnabled = butterfliesEnabled,
			beesEnabled = beesEnabled,
			firefliesEnabled = firefliesEnabled,
			pollenEnabled = pollenEnabled,
			countrysideSmokeSlotStartEpochSeconds = smokeSlot,
			woodenSwingEnabled = woodenSwingEnabled,
			loneTreeWalkerEnabled = loneTreeWalkerEnabled,
			walkerPauseSeconds = normalizeWalkerPauseSeconds(walkerPauseSeconds),
			walkerSwingVisitEnabled = walkerSwingVisitEnabled,
			woodenBenchEnabled = woodenBenchEnabled,
			walkerBenchVisitEnabled = walkerBenchVisitEnabled,
			walkerTrip = state.walkerTripAt(nowEpochSeconds),
			villageAnimalsEnabled = villageAnimalsEnabled,
			villageGrandparentsEnabled = villageGrandparentsEnabled,
			birdFlockSize = birdFlockSize,
			birdAppearanceInterval = birdAppearanceInterval,
			glassDropletsEnabled = glassDropletsEnabled,
			frostOnGlassEnabled = frostOnGlassEnabled,
			treesEnabled = treesEnabled,
			grassEnabled = grassEnabled,
			goldenUndergrassEnabled = goldenUndergrassEnabled,
			grassHeightScale = normalizeGrassHeightScale(grassHeightScale),
			grassDensityScale = normalizeGrassDensityScale(grassDensityScale),
			grassMovementScale = normalizeGrassMovementScale(grassMovementScale),
			groundHazeEnabled = groundHazeEnabled,
			sceneryVerticalOffset = normalizeSceneryVerticalOffset(sceneryVerticalOffset),
			groundHazeIntensityScale = normalizeGroundHazeIntensityScale(groundHazeIntensityScale),
			treeStyle = treeStyle,
			treeSeason = season,
			labelVerticalPosition = labelVerticalPosition,
			wallpaperDimmingStrength = wallpaperDimmingStrength,
			statusBarShadeStrength = statusBarShadeStrength,
			backdropScene = backdropScene,
			photoRevision = state.photoRevision,
			overlayLabels = overlayLabels(snapshot = null, state = state, simulatedWeather = weatherLabel)
		)
	}

	/** Manual coordinates win only when the user opted out of device location and actually set a place; otherwise the device fix. */
	private suspend fun resolveLocation(settings: AppSettings): GeoLocation? {
		val manual = selectedManualLocation(settings)
		if (manual != null) {
			return manual
		}

		return locationRepository.currentLocation()
	}

	private fun manualLocation(settings: AppSettings): GeoLocation? {
		val latitude = settings.manualLatitude
		val longitude = settings.manualLongitude

		return if (latitude != null && longitude != null) {
			GeoLocation(latitude, longitude)
		} else {
			null
		}
	}

	private fun selectedManualLocation(settings: AppSettings) = if (settings.useDeviceLocation) {
		null
	} else {
		manualLocation(settings)
	}

	/**
	 * Keeps [locationLabel] current: the user's own words in manual mode, a reverse-geocoded place name in device mode.
	 * Device geocoding is cached per fix.
	 * It normally runs only for the wallpaper label, while Settings can explicitly request the same place name for its status row.
	 */
	private fun refreshLocationLabel(settings: AppSettings, resolveForStatus: Boolean) {
		if (selectedManualLocation(settings) != null) {
			publishLocationLabel(settings, settings.manualLocationLabel)
			geocodedKey = null
			publishStatus()

			return
		}

		if (!settings.showLocationLabel && !resolveForStatus) {
			return
		}

		val fix = lastDeviceFix
		if (fix == null) {
			publishLocationLabel(settings, null)
			geocodedKey = null
			publishStatus()

			return
		}

		val fixKey = locationFixKey(fix)
		if (fixKey == geocodedKey && locationLabel != null) {
			publishStatus()

			return
		}

		startDeviceLabelLookup(fix, fixKey)
	}

	private fun startDeviceLabelLookup(fix: GeoLocation, fixKey: String) {
		val lookup = synchronized(deviceFixLock) {
			if (fix != lastDeviceFix || labelLookup?.isCompleted == false) {
				return
			}

			applicationScope.launch(start = CoroutineStart.LAZY) {
				resolveDeviceLabel(fix, fixKey)
			}.also { labelLookup = it }
		}

		lookup.start()
	}

	private suspend fun resolveDeviceLabel(fix: GeoLocation, fixKey: String) {
		val label = try {
			withTimeoutOrNull(PLACE_NAME_TIMEOUT_MILLIS) {
				reverseGeocodingRepository.placeName(fix.latitude, fix.longitude)
			}
		} catch (canceled: CancellationException) {
			throw canceled
		} catch (failure: Exception) {
			logger.error(TAG, "Device place name unavailable", failure)
			null
		}

		synchronized(deviceFixLock) {
			val current = sceneState.value.settings
			if (lastDeviceFix != fix || !WeatherSceneTarget.selectsDeviceLocation(current)) {
				return
			}

			publishLocationLabel(current, label, fix)
			geocodedKey = fixKey
			if (label != null) {
				retainResolvedLabel(current, fix, label)
			}

			publishStatus()
		}
	}

	private fun withResolvedDeviceLabel(cached: CachedWeather, state: WeatherSceneState): CachedWeather {
		if (cached.locationLabel != null || !cached.target.useDeviceLocation || !cached.target.matchesLocation(state.settings, state.deviceLocation)) {
			return cached
		}

		val label = displayedLocationLabel(state) ?: return cached

		return cached.copy(locationLabel = label)
	}

	private fun retainResolvedLabel(settings: AppSettings, fix: GeoLocation, label: String) = synchronized(weatherRequestLock) {
		val state = sceneState.value
		val weather = state.snapshot ?: return@synchronized
		val target = state.snapshotTarget ?: return@synchronized
		val refreshedAt = state.snapshotNotice?.refreshedAtEpochSeconds ?: return@synchronized
		if (state.snapshotNotice.locationLabel == null && target.matchesLocation(settings, fix)) {
			val updated = CachedWeather(weather, target, refreshedAt, label)
			_sceneState.update { it.copy(snapshotNotice = updated.notice) }

			cacheWrites.value = updated
		}
	}

	private fun publishLocationLabel(settings: AppSettings, label: String?, deviceLocation: GeoLocation? = null) {
		val target = WeatherSceneTarget.from(settings, deviceLocation)
		_sceneState.update { it.copy(locationLabel = label, locationLabelTarget = target) }
	}

	private fun displayedLocationLabel(state: WeatherSceneState): String? {
		val settings = state.settings
		if (!WeatherSceneTarget.selectsDeviceLocation(settings)) {
			return settings.manualLocationLabel
		}

		return state.locationLabel.takeIf { state.locationLabelTarget?.matchesLocation(settings, state.deviceLocation) == true }
	}

	private suspend fun refreshSimulatorStatus(settings: AppSettings, resolveLocationName: Boolean) {
		if (!resolveLocationName && !settings.showLocationLabel) {
			return
		}

		refreshStatusLocation(settings)
	}

	private suspend fun refreshStatusLocation(settings: AppSettings) {
		val location = resolveLocation(settings)
		if (location != null) {
			rememberDeviceFix(settings, location)
		}

		refreshLocationLabel(settings, resolveForStatus = true)
	}

	private fun rememberDeviceFix(settings: AppSettings, location: GeoLocation) = synchronized(deviceFixLock) {
		if (selectedManualLocation(settings) != null) {
			return@synchronized
		}

		if (location != lastDeviceFix) {
			labelLookup?.cancel()
			labelLookup = null
			_sceneState.update { it.copy(deviceLocation = location, locationLabel = null, locationLabelTarget = null).withWalkerWeather(previous = it) }

			publishStatus()

			geocodedKey = null
		}
	}

	@Synchronized
	private fun publishStatus() {
		val state = sceneState.value
		val settings = state.settings
		val lastUpdated = state.snapshotNotice?.refreshedAtEpochSeconds
		val observation = state.snapshot?.observation

		_status.value = WeatherSceneStatus(
			locationLabel = displayedLocationLabel(state),
			lastRefreshEpochSeconds = lastUpdated,
			weatherSource = state.snapshot?.source,
			lastFailureEpochSeconds = refreshFailure?.takeIf { it.target.matchesWeather(settings, state.deviceLocation) }?.epochSeconds,
			weatherNotice = state.weatherNotice,
			weatherCondition = observation?.condition?.label,
			temperatureCelsius = observation?.temperatureCelsius,
			manualLocation = selectedManualLocation(settings)
		)
	}

	private fun locationFixKey(location: GeoLocation) = "${location.latitude},${location.longitude}"

	private suspend fun weatherRequestIsCurrent(settings: AppSettings) = sameWeatherRequest(settings, settingsRepository.settings.first())

	private fun sameWeatherRequest(first: AppSettings, second: AppSettings) = first.weatherProvider == second.weatherProvider &&
		first.weatherFallbackProvider == second.weatherFallbackProvider &&
		first.useDeviceLocation == second.useDeviceLocation &&
		first.manualLatitude == second.manualLatitude &&
		first.manualLongitude == second.manualLongitude

	/** The formatted overlay lines, or null when nothing is toggled on — the renderer skips the text pass entirely. */
	private fun overlayLabels(snapshot: WeatherSnapshot?, state: WeatherSceneState, simulatedWeather: String? = null): OverlayLabels? = with(state.settings) {
		val weather = if (showWeatherLabel) {
			simulatedWeather ?: snapshot?.let { weatherText(it.observation, temperatureUnit) }
		} else {
			null
		}

		val location = if (showLocationLabel) {
			if (snapshot != null && state.snapshotTarget?.matchesLocation(state.settings, state.deviceLocation) != true) {
				state.snapshotNotice?.locationLabel
			} else {
				displayedLocationLabel(state)
			}
		} else {
			null
		}

		if (weather == null && location == null) {
			null
		} else {
			OverlayLabels(weather, location)
		}
	}

	/** "Rain · 10°" — or the bare temperature when the provider has no matching display label. */
	private fun weatherText(observation: WeatherObservation, temperatureUnit: TemperatureUnit) = formatWeatherSummary(
		weatherLabelFor(observation.condition.label)?.let(context::getString),
		temperatureUnit.format(observation.temperatureCelsius)
	)

	/** A cheap signature of the effective location source; changing device↔manual or choosing a new city triggers a refetch even mid-interval. */
	private fun locationKey(settings: AppSettings) = selectedManualLocation(settings)?.let(::locationFixKey) ?: "device"

	private fun clockDayPhase(nowEpochSeconds: Long) = when (Instant.ofEpochSecond(nowEpochSeconds).atZone(ZoneId.systemDefault()).hour) {
		in DAWN_HOUR until DAY_HOUR -> DayPhase.DAWN
		in DAY_HOUR until DUSK_HOUR -> DayPhase.DAY
		in DUSK_HOUR until NIGHT_HOUR -> DayPhase.DUSK
		else -> DayPhase.NIGHT
	}

	/** Derives offline lighting from the captured location; only an unknown location needs a coarse local-clock approximation. */
	private fun fallbackParams(nowEpochSeconds: Long, state: WeatherSceneState, holiday: ResolvedCelebration, season: TreeSeason, smokeSlot: Long?): SceneParams = with(state.settings) {
		val timing = localTiming(nowEpochSeconds, state)

		SceneParams(
			weatherNotice = WeatherNotice.UNAVAILABLE.takeUnless { hideStaleWeatherWarning },
			dayPhase = timing.phase,
			holidayCelebration = visibleHolidayCelebration(timing.phase, holiday.skyVisitor),
			birthdayGreeting = birthdayGreetingFor(holiday.skyVisitor),
			cloudiness = 0.05f,
			fogDensity = 0f,
			precipitation = null,
			thunder = false,
			windFactor = 0.2f,
			moonPhase = moonPhaseFor(nowEpochSeconds),
			celestialProgress = timing.progress,
			edgeRayPhaseProgress = timing.edgeRayPhaseProgress,
			backdropScene = backdropScene,
			photoRevision = state.photoRevision,
			precipitationScale = precipitationIntensityScale,
			windScale = windIntensityScale,
			cloudScale = cloudIntensityScale,
			cloudSizeScale = normalizeCloudSizeScale(cloudSizeScale),
			cloudCountScale = cloudCountScale,
			cloudContrastScale = cloudContrastScale,
			skyBrightnessScale = skyBrightnessScale,
			nightBrightnessScale = nightBrightnessScale,
			skySaturationScale = skySaturationScale,
			skyColorPreset = skyColorPreset,
			customSkyGradient = customSkyGradient,
			sunVisible = sunVisible,
			moonVisible = moonVisible,
			sunSizeScale = sunSizeScale,
			sunOpacity = normalizeSunOpacity(sunOpacity),
			sunriseOffsetMinutes = normalizeSolarOffsetMinutes(sunriseOffsetMinutes),
			sunsetOffsetMinutes = normalizeSolarOffsetMinutes(sunsetOffsetMinutes),
			moonSizeScale = moonSizeScale,
			moonOpacity = moonOpacity,
			sunHorizontalPosition = normalizeSunHorizontalPosition(sunHorizontalPosition),
			sunVerticalOffset = normalizeSunVerticalOffset(sunVerticalOffset),
			celestialPath = celestialPath,
			sunColorPreset = sunColorPreset,
			sunStyle = sunStyle,
			sunbeamMode = sunbeamMode,
			lensFlareEnabled = lensFlareEnabled,
			rainbowSizeScale = normalizeRainbowSizeScale(rainbowSizeScale),
			lensFlareMotionEnabled = lensFlareMotionEnabled,
			distantAircraftEnabled = distantAircraftEnabled,
			contrailStyle = contrailStyle,
			butterfliesEnabled = butterfliesEnabled,
			beesEnabled = beesEnabled,
			firefliesEnabled = firefliesEnabled,
			pollenEnabled = pollenEnabled,
			countrysideSmokeSlotStartEpochSeconds = smokeSlot,
			woodenSwingEnabled = woodenSwingEnabled,
			loneTreeWalkerEnabled = loneTreeWalkerEnabled,
			walkerPauseSeconds = normalizeWalkerPauseSeconds(walkerPauseSeconds),
			walkerSwingVisitEnabled = walkerSwingVisitEnabled,
			woodenBenchEnabled = woodenBenchEnabled,
			walkerBenchVisitEnabled = walkerBenchVisitEnabled,
			walkerTrip = state.walkerTripAt(nowEpochSeconds),
			villageAnimalsEnabled = villageAnimalsEnabled,
			villageGrandparentsEnabled = villageGrandparentsEnabled,
			birdFlockSize = birdFlockSize,
			birdAppearanceInterval = birdAppearanceInterval,
			glassDropletsEnabled = glassDropletsEnabled,
			frostOnGlassEnabled = frostOnGlassEnabled,
			treesEnabled = treesEnabled,
			christmasTreeEnabled = holiday.christmasTreeEnabled,
			grassEnabled = grassEnabled,
			goldenUndergrassEnabled = goldenUndergrassEnabled,
			grassHeightScale = normalizeGrassHeightScale(grassHeightScale),
			grassDensityScale = normalizeGrassDensityScale(grassDensityScale),
			grassMovementScale = normalizeGrassMovementScale(grassMovementScale),
			groundHazeEnabled = groundHazeEnabled,
			sceneryVerticalOffset = normalizeSceneryVerticalOffset(sceneryVerticalOffset),
			groundHazeIntensityScale = normalizeGroundHazeIntensityScale(groundHazeIntensityScale),
			treeStyle = treeStyle,
			treeSeason = season,
			labelVerticalPosition = labelVerticalPosition,
			wallpaperDimmingStrength = wallpaperDimmingStrength,
			statusBarShadeStrength = statusBarShadeStrength,
			overlayLabels = overlayLabels(snapshot = null, state = state)
		)
	}

	private fun birthdayGreetingFor(holiday: HolidayCelebration) = if (holiday == HolidayCelebration.BIRTHDAY) {
		context.getString(R.string.birthday_greeting)
	} else {
		""
	}

	companion object {
		private const val PLACE_NAME_TIMEOUT_MILLIS = 15_000L
		private const val TAG = "WeatherSceneProvider"
		private const val SECONDS_PER_MINUTE = 60L
		private const val INITIAL_RETRY_SECONDS = 60L
		private const val MAX_RETRY_SECONDS = 15L * SECONDS_PER_MINUTE
		private const val DAWN_HOUR = 5
		private const val DAY_HOUR = 7
		private const val DUSK_HOUR = 17
		private const val NIGHT_HOUR = 19
	}
}
