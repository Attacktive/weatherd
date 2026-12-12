package xyz.attacktive.weatherd.domain.weather

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.roundToLong
import xyz.attacktive.weatherd.domain.model.DayPhase

/** Use one pair for both phase and progress without changing the cached solar events. */
internal inline fun <T> withSolarOffsets(
	sunrise: Long?,
	sunset: Long?,
	sunriseOffsetMinutes: Int,
	sunsetOffsetMinutes: Int,
	repeatAt: Long? = null,
	resolve: (Long?, Long?) -> T
): T {
	var dawn = sunrise
	var dusk = sunset

	if (sunrise != null && sunset != null && (sunriseOffsetMinutes != 0 || sunsetOffsetMinutes != 0)) {
		val shiftedSunrise = sunrise + sunriseOffsetMinutes * 60L
		val shiftedSunset = sunset + sunsetOffsetMinutes * 60L
		val daylight = shiftedSunset - shiftedSunrise
		if (daylight in VALID_DAYLIGHT_SECONDS) {
			// Only a single provider pair repeats. Offline dates use their own adjacent solar events.
			val rewind = if (repeatAt != null && repeatAt <= shiftedSunset + TWILIGHT_SECONDS - SECONDS_PER_DAY) { SECONDS_PER_DAY } else { 0L }

			dawn = shiftedSunrise - rewind
			dusk = shiftedSunset - rewind
		}
	}

	return resolve(dawn, dusk)
}

/**
 * Classifies a moment into a lighting phase from the sun times, with a twilight window straddling sunrise and sunset.
 * Falls back to [isDay] when sun times are unavailable.
 */
fun dayPhaseFor(nowEpochSeconds: Long, sunriseEpochSeconds: Long?, sunsetEpochSeconds: Long?, isDay: Boolean): DayPhase = dayPhaseFor(
	nowEpochSeconds,
	sunriseEpochSeconds,
	sunsetEpochSeconds,
	isDay,
	observedAtEpochSeconds = null,
	fallbackLongitude = null,
	isDayAuthoritativeWithoutCompleteSolarTimes = false
)

/**
 * Classifies a cached observation at [nowEpochSeconds].
 * When solar timestamps are incomplete, an explicitly authoritative provider classification remains pinned; otherwise fresh [isDay] is trusted for one twilight window before the selected location's longitude-based solar clock keeps cached lighting moving without replacing cached weather.
 */
internal fun dayPhaseFor(
	nowEpochSeconds: Long,
	sunriseEpochSeconds: Long?,
	sunsetEpochSeconds: Long?,
	isDay: Boolean,
	observedAtEpochSeconds: Long?,
	fallbackLongitude: Double?,
	isDayAuthoritativeWithoutCompleteSolarTimes: Boolean = false
): DayPhase {
	if (sunriseEpochSeconds == null || sunsetEpochSeconds == null) {
		return missingSolarTimesDayPhaseFor(
			nowEpochSeconds,
			isDay,
			observedAtEpochSeconds,
			fallbackLongitude,
			isDayAuthoritativeWithoutCompleteSolarTimes
		)
	}

	val solarOffsetSeconds = solarDayOffsetSeconds(nowEpochSeconds, sunsetEpochSeconds)
	val sunrise = sunriseEpochSeconds + solarOffsetSeconds
	val sunset = sunsetEpochSeconds + solarOffsetSeconds

	return when (nowEpochSeconds) {
		in (sunrise - TWILIGHT_SECONDS)..(sunrise + TWILIGHT_SECONDS) -> DayPhase.DAWN
		in (sunset - TWILIGHT_SECONDS)..(sunset + TWILIGHT_SECONDS) -> DayPhase.DUSK
		in sunrise..sunset -> DayPhase.DAY
		else -> DayPhase.NIGHT
	}
}

private fun missingSolarTimesDayPhaseFor(
	nowEpochSeconds: Long,
	isDay: Boolean,
	observedAtEpochSeconds: Long?,
	fallbackLongitude: Double?,
	isDayAuthoritativeWithoutCompleteSolarTimes: Boolean
): DayPhase {
	if (isDayAuthoritativeWithoutCompleteSolarTimes) {
		return providerDayPhase(isDay)
	}

	val observationAgeSeconds = observedAtEpochSeconds?.let { nowEpochSeconds - it }
	if (observationAgeSeconds == null || observationAgeSeconds <= MISSING_SOLAR_IS_DAY_FRESHNESS_SECONDS || fallbackLongitude == null) {
		return providerDayPhase(isDay)
	}

	return when (solarClockHour(nowEpochSeconds, fallbackLongitude)) {
		in DAWN_HOUR until DAY_HOUR -> DayPhase.DAWN
		in DAY_HOUR until DUSK_HOUR -> DayPhase.DAY
		in DUSK_HOUR until NIGHT_HOUR -> DayPhase.DUSK
		else -> DayPhase.NIGHT
	}
}

private fun providerDayPhase(isDay: Boolean) = if (isDay) {
	DayPhase.DAY
} else {
	DayPhase.NIGHT
}

private fun solarClockHour(nowEpochSeconds: Long, longitude: Double): Int {
	val longitudeOffsetSeconds = (longitude.coerceIn(MIN_LONGITUDE, MAX_LONGITUDE) / FULL_CIRCLE_DEGREES * SECONDS_PER_DAY).roundToLong()

	return Instant.ofEpochSecond(nowEpochSeconds + longitudeOffsetSeconds)
		.atZone(ZoneOffset.UTC)
		.hour
}

/**
 * How far through its current phase window the moment sits, 0..1, quantized to coarse steps so scene params hold stable for minutes at a time.
 * Fixed-position nights retain the historical midpoint; arc nights use the interval between dusk and the following dawn.
 */
fun dayPhaseProgressFor(nowEpochSeconds: Long, sunriseEpochSeconds: Long?, sunsetEpochSeconds: Long?, dayPhase: DayPhase, celestialArcEnabled: Boolean = false, fallbackLongitude: Double? = null): Float {
	if (sunriseEpochSeconds == null || sunsetEpochSeconds == null) {
		return if (celestialArcEnabled) { clockPhaseProgress(nowEpochSeconds, dayPhase, fallbackLongitude) } else { 0.5f }
	}

	if (!celestialArcEnabled && dayPhase == DayPhase.NIGHT) {
		return 0.5f
	}

	return solarPhaseProgress(nowEpochSeconds, sunriseEpochSeconds, sunsetEpochSeconds, dayPhase)
}

private fun solarPhaseProgress(nowEpochSeconds: Long, sunriseEpochSeconds: Long, sunsetEpochSeconds: Long, dayPhase: DayPhase): Float {
	val solarOffsetSeconds = solarDayOffsetSeconds(nowEpochSeconds, sunsetEpochSeconds)
	val sunrise = sunriseEpochSeconds + solarOffsetSeconds
	val sunset = sunsetEpochSeconds + solarOffsetSeconds
	val window = when (dayPhase) {
		DayPhase.DAWN -> (sunrise - TWILIGHT_SECONDS)..(sunrise + TWILIGHT_SECONDS)
		DayPhase.DUSK -> (sunset - TWILIGHT_SECONDS)..(sunset + TWILIGHT_SECONDS)
		DayPhase.NIGHT -> (sunset - SECONDS_PER_DAY + TWILIGHT_SECONDS)..(sunrise - TWILIGHT_SECONDS)
		DayPhase.DAY -> (sunrise + TWILIGHT_SECONDS)..(sunset - TWILIGHT_SECONDS)
	}

	return solarWindowProgress(nowEpochSeconds, window.first, window.last)
}

internal fun LocalSolarTimes.nightProgress(nowEpochSeconds: Long): Float {
	val sunset = sunsetEpochSeconds ?: return 0.5f
	if (nowEpochSeconds > sunset + TWILIGHT_SECONDS) {
		val nextSunrise = followingSunriseEpochSeconds ?: return 0.5f

		return solarWindowProgress(nowEpochSeconds, sunset + TWILIGHT_SECONDS, nextSunrise - TWILIGHT_SECONDS)
	}

	val previousSunset = previousSunsetEpochSeconds ?: return 0.5f
	val sunrise = sunriseEpochSeconds ?: return 0.5f

	return solarWindowProgress(nowEpochSeconds, previousSunset + TWILIGHT_SECONDS, sunrise - TWILIGHT_SECONDS)
}

private fun solarWindowProgress(nowEpochSeconds: Long, start: Long, end: Long): Float {
	if (end <= start) {
		return 0.5f
	}

	val raw = (nowEpochSeconds - start).toFloat() / (end - start).toFloat()
	val stepped = (raw * PROGRESS_STEPS).toInt().toFloat() / PROGRESS_STEPS

	return stepped.coerceIn(0f, 1f)
}

private fun clockPhaseProgress(nowEpochSeconds: Long, dayPhase: DayPhase, longitude: Double?): Float {
	if (longitude != null && longitude.isFinite()) {
		val offset = (longitude.coerceIn(MIN_LONGITUDE, MAX_LONGITUDE) / FULL_CIRCLE_DEGREES * SECONDS_PER_DAY).roundToLong()
		val seconds = Math.floorMod(nowEpochSeconds + offset, SECONDS_PER_DAY)

		return quantizeClockProgress(clockPhaseFraction(seconds, dayPhase))
	}

	return zonedClockPhaseProgress(nowEpochSeconds, dayPhase, ZoneId.systemDefault())
}

internal fun zonedClockPhaseProgress(nowEpochSeconds: Long, dayPhase: DayPhase, zone: ZoneId) =
	quantizeClockProgress(zonedClockPhaseFraction(nowEpochSeconds, dayPhase, zone))

private fun zonedClockPhaseFraction(nowEpochSeconds: Long, dayPhase: DayPhase, zone: ZoneId): Float {
	val now = Instant.ofEpochSecond(nowEpochSeconds).atZone(zone)
	if (dayPhase == DayPhase.NIGHT) {
		return localNightFraction(now)
	}

	return clockPhaseFraction(now.toLocalTime().toSecondOfDay().toLong(), dayPhase)
}

private fun localNightFraction(now: ZonedDateTime): Float {
	val nightDate = if (now.hour < (DAWN_HOUR + NIGHT_HOUR) / 2) { now.toLocalDate().minusDays(1) } else { now.toLocalDate() }

	val nightStart = nightDate.atTime(NIGHT_HOUR, 0).atZone(now.zone).toEpochSecond()
	val dawnStart = nightDate.plusDays(1).atTime(DAWN_HOUR, 0).atZone(now.zone).toEpochSecond()

	return (now.toEpochSecond() - nightStart).toFloat() / (dawnStart - nightStart).toFloat()
}

private fun clockPhaseFraction(seconds: Long, dayPhase: DayPhase): Float {
	val hour = seconds / 3600f

	return when (dayPhase) {
		DayPhase.DAWN -> (hour - DAWN_HOUR) / (DAY_HOUR - DAWN_HOUR)
		DayPhase.DAY -> (hour - DAY_HOUR) / (DUSK_HOUR - DAY_HOUR)
		DayPhase.DUSK -> (hour - DUSK_HOUR) / (NIGHT_HOUR - DUSK_HOUR)
		DayPhase.NIGHT -> {
			val overnightHour = if (hour < (DAWN_HOUR + NIGHT_HOUR) / 2f) { hour + 24f } else { hour }

			(overnightHour - NIGHT_HOUR) / (24 + DAWN_HOUR - NIGHT_HOUR)
		}
	}
}

private fun quantizeClockProgress(progress: Float) = (progress.coerceIn(0f, 1f) * PROGRESS_STEPS).toInt().toFloat() / PROGRESS_STEPS

/** Repeats cached solar times every 24 hours after their dusk window ends so day/night lighting keeps moving while weather is offline. */
private fun solarDayOffsetSeconds(nowEpochSeconds: Long, sunsetEpochSeconds: Long): Long {
	val duskEndEpochSeconds = sunsetEpochSeconds + TWILIGHT_SECONDS
	if (nowEpochSeconds <= duskEndEpochSeconds) {
		return 0L
	}

	val elapsedAfterDuskEnd = nowEpochSeconds - duskEndEpochSeconds
	val daysToAdvance = (elapsedAfterDuskEnd + SECONDS_PER_DAY - 1L) / SECONDS_PER_DAY

	return daysToAdvance * SECONDS_PER_DAY
}

private const val SECONDS_PER_DAY = 24L * 60L * 60L
internal const val TWILIGHT_SECONDS = 45L * 60L
private val VALID_DAYLIGHT_SECONDS = (2 * TWILIGHT_SECONDS + 1) until (SECONDS_PER_DAY - 2 * TWILIGHT_SECONDS)
private const val MISSING_SOLAR_IS_DAY_FRESHNESS_SECONDS = TWILIGHT_SECONDS
private const val FULL_CIRCLE_DEGREES = 360.0
private const val MIN_LONGITUDE = -180.0
private const val MAX_LONGITUDE = 180.0
private const val DAWN_HOUR = 5
private const val DAY_HOUR = 7
private const val DUSK_HOUR = 17
private const val NIGHT_HOUR = 19

/** Progress quantization steps; at 32 a typical 90-minute twilight ticks roughly every three minutes. */
private const val PROGRESS_STEPS = 32
