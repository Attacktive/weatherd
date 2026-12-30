package xyz.attacktive.weatherd.domain.render

import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.WeatherSnapshot
import xyz.attacktive.weatherd.domain.model.normalizeMoonSizeScale
import xyz.attacktive.weatherd.domain.weather.LocalSolarTimes
import xyz.attacktive.weatherd.domain.weather.dayPhaseFor
import xyz.attacktive.weatherd.domain.weather.dayPhaseProgressFor
import xyz.attacktive.weatherd.domain.weather.nightProgress
import xyz.attacktive.weatherd.domain.weather.withSolarOffsets

private const val NIGHT_ARC_START_X = 0.10f
private const val NIGHT_ARC_WIDTH = 0.80f
// At maximum size the brightest Starburst core needs the former 17% landscape clearance.
private const val SUN_CORE_CLEARANCE = 0.085f

internal data class SceneTiming(val phase: DayPhase, val progress: Float, val edgeRayPhaseProgress: Float? = null)

internal fun snapshotSceneTiming(nowEpochSeconds: Long, snapshot: WeatherSnapshot, celestialArcEnabled: Boolean, edgeRaysVisible: Boolean, sunriseOffsetMinutes: Int, sunsetOffsetMinutes: Int) =
	withSolarOffsets(snapshot.sunriseEpochSeconds, snapshot.sunsetEpochSeconds, sunriseOffsetMinutes, sunsetOffsetMinutes, repeatAt = nowEpochSeconds) { sunrise, sunset ->
		val phase = dayPhaseFor(
			nowEpochSeconds,
			sunrise,
			sunset,
			snapshot.observation.isDay,
			snapshot.observedAtEpochSeconds,
			snapshot.locationLongitude,
			snapshot.isDayAuthoritativeWithoutCompleteSolarTimes
		)

		sceneTimingFor(nowEpochSeconds, phase, sunrise, sunset, celestialArcEnabled, edgeRaysVisible, !snapshot.isDayAuthoritativeWithoutCompleteSolarTimes, snapshot.locationLongitude)
	}

internal fun localSceneTiming(nowEpochSeconds: Long, times: LocalSolarTimes, celestialArcEnabled: Boolean, edgeRaysVisible: Boolean): SceneTiming {
	val phase = dayPhaseFor(nowEpochSeconds, times.sunriseEpochSeconds, times.sunsetEpochSeconds, times.isDay)
	if (phase == DayPhase.NIGHT && celestialArcEnabled) {
		return SceneTiming(phase, times.nightProgress(nowEpochSeconds))
	}

	return sceneTimingFor(nowEpochSeconds, phase, times.sunriseEpochSeconds, times.sunsetEpochSeconds, celestialArcEnabled, edgeRaysVisible, allowsClockFallback = false)
}

internal fun sceneTimingFor(nowEpochSeconds: Long, phase: DayPhase, sunrise: Long?, sunset: Long?, celestialArcEnabled: Boolean, edgeRaysVisible: Boolean, allowsClockFallback: Boolean, fallbackLongitude: Double? = null): SceneTiming {
	val hasSolarTimes = sunrise != null && sunset != null
	val progress = dayPhaseProgressFor(nowEpochSeconds, sunrise, sunset, phase, celestialArcEnabled && (hasSolarTimes || allowsClockFallback), fallbackLongitude)
	val edgeRayPhaseProgress = if (edgeRaysVisible && !celestialArcEnabled && !hasSolarTimes && allowsClockFallback) {
		daylightClockProgress(nowEpochSeconds, phase, fallbackLongitude)
	} else {
		null
	}

	return SceneTiming(phase, progress, edgeRayPhaseProgress)
}

private fun daylightClockProgress(nowEpochSeconds: Long, phase: DayPhase, longitude: Double?) = if (phase == DayPhase.NIGHT) {
	null
} else {
	dayPhaseProgressFor(nowEpochSeconds, null, null, phase, celestialArcEnabled = true, fallbackLongitude = longitude)
}

internal fun edgeRayProgress(params: SceneParams): Float {
	val progress = (params.edgeRayPhaseProgress ?: params.celestialProgress).coerceIn(0f, 1f)

	return when (params.dayPhase) {
		DayPhase.DAWN -> 0.10f * progress
		DayPhase.DAY -> 0.10f + 0.78f * progress + 0.24f * progress * (1f - progress)
		DayPhase.DUSK -> 0.88f + 0.12f * (progress / 0.6f).coerceAtMost(1f)
		DayPhase.NIGHT -> 0f
	}
}

internal fun edgeRaySourceX(progress: Float) = -0.14f + 1.28f * progress

internal fun edgeRayElevation(progress: Float) = 4f * progress * (1f - progress)

internal fun nightArcProgressAtX(x: Float) = ((x - NIGHT_ARC_START_X) / NIGHT_ARC_WIDTH).coerceIn(0f, 1f)

internal fun moonRadius(span: Float, params: SceneParams) = span * 0.10f * normalizeMoonSizeScale(params.moonSizeScale)

internal fun nightArcYFraction(params: SceneParams, width: Float, height: Float, progress: Float): Float {
	val elevation = 4f * progress * (1f - progress)

	return if (params.moonTopEdgeArc && params.celestialPath == CelestialPath.TOP_EDGE_ARC) {
		// Follow the upper rim rather than the center so even a large Moon clears the top.
		moonRadius(minOf(width, height), params) / height + 0.14f - 0.12f * elevation
	} else {
		0.58f - 0.34f * elevation
	}
}

internal fun celestialXFraction(params: SceneParams): Float {
	if (!params.celestialPath.movesAcrossSky) {
		return if (params.dayPhase == DayPhase.NIGHT) { 0.72f } else { params.sunHorizontalPosition }
	}

	val progress = params.celestialProgress.coerceIn(0f, 1f)

	return when (params.dayPhase) {
		DayPhase.DAWN -> 0.10f + 0.15f * progress
		DayPhase.DAY -> 0.25f + 0.50f * progress
		DayPhase.DUSK -> 0.75f + 0.15f * progress
		DayPhase.NIGHT -> NIGHT_ARC_START_X + NIGHT_ARC_WIDTH * progress
	}
}

internal fun celestialYFraction(params: SceneParams, width: Float, height: Float): Float {
	if (params.dayPhase == DayPhase.NIGHT && params.celestialPath.movesAcrossSky) {
		return nightArcYFraction(params, width, height, params.celestialProgress.coerceIn(0f, 1f))
	}

	if (params.celestialPath == CelestialPath.TOP_EDGE_ARC && (!params.sunVisible || params.sunStyle != SunStyle.EDGE_RAYS)) {
		// Scale the off-screen distance with the artwork so the glow still reaches the edge on wide screens.
		val x = celestialXFraction(params) - 0.5f
		val lift = 0.029f - 0.075f * x * x
		val size = params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)

		return -lift * size * minOf(width, height) / height
	}

	val clearance = if (params.dayPhase == DayPhase.DAY && params.sunStyle != SunStyle.EDGE_RAYS) {
		val size = params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)

		SUN_CORE_CLEARANCE * size * minOf(width, height) / height
	} else {
		0f
	}

	val baseHeight = celestialHeightFraction(params.dayPhase, params.celestialProgress, clearance)

	return if (params.dayPhase == DayPhase.NIGHT || params.sunStyle == SunStyle.EDGE_RAYS) {
		baseHeight
	} else {
		baseHeight + params.sunVerticalOffset
	}
}
