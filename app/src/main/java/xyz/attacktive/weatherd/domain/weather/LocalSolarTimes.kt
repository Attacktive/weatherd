package xyz.attacktive.weatherd.domain.weather

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/** [isDay] is authoritative only when polar conditions leave both solar events absent. */
internal data class LocalSolarTimes(
	val sunriseEpochSeconds: Long?,
	val sunsetEpochSeconds: Long?,
	val isDay: Boolean,
	val previousSunsetEpochSeconds: Long? = null,
	val followingSunriseEpochSeconds: Long? = null
)

/** The two events bounding one night must agree on both sides of solar midnight. */
private data class SolarNight(val sunset: Long?, val sunrise: Long?)

private data class SolarDate(val automatic: LocalSolarTimes, val adjusted: LocalSolarTimes) {
	fun nightUntil(next: SolarDate): SolarNight {
		val sunset = adjusted.sunsetEpochSeconds
		val sunrise = next.adjusted.sunriseEpochSeconds
		if (sunset != null && sunrise != null && sunrise - sunset <= 2 * TWILIGHT_SECONDS) {
			return SolarNight(automatic.sunsetEpochSeconds, next.automatic.sunriseEpochSeconds)
		}

		return SolarNight(sunset, sunrise)
	}
}

private class SolarSchedule(val previous: LocalSolarTimes, val current: LocalSolarTimes, val following: LocalSolarTimes) {
	fun activeDay(nowEpochSeconds: Long): LocalSolarTimes {
		val sunrise = current.sunriseEpochSeconds ?: return current
		val previousSunset = current.previousSunsetEpochSeconds
		if (previousSunset != null && nowEpochSeconds <= previousSunset + TWILIGHT_SECONDS && nowEpochSeconds < sunrise - TWILIGHT_SECONDS) {
			return previous
		}

		val sunset = current.sunsetEpochSeconds ?: return current
		if (following.sunriseEpochSeconds != null && nowEpochSeconds > sunset + TWILIGHT_SECONDS) {
			return following
		}

		return current
	}
}

/** Cache adjacent events only when adjusting local twilight or tracing the Moon's overnight arc. */
internal class LocalSolarTimesCache {
	private var cachedSolarDay = Long.MIN_VALUE
	private var cachedLatitude = Double.NaN
	private var cachedLongitude = Double.NaN
	private var cachedTimes: LocalSolarTimes? = null
	private var cachedSunriseOffset = 0
	private var cachedSunsetOffset = 0
	private var schedule: SolarSchedule? = null

	@Synchronized
	fun forLocation(nowEpochSeconds: Long, latitude: Double, longitude: Double, sunriseOffsetMinutes: Int = 0, sunsetOffsetMinutes: Int = 0, celestialArcEnabled: Boolean = false): LocalSolarTimes? {
		if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
			return null
		}

		val longitudeOffsetSeconds = (longitude / 360.0 * SECONDS_PER_DAY).roundToLong()
		val solarDay = Math.floorDiv(nowEpochSeconds + longitudeOffsetSeconds, SECONDS_PER_DAY)
		val today = timesForDate(solarDay, latitude, longitude, sunriseOffsetMinutes, sunsetOffsetMinutes)
		if (today.sunriseEpochSeconds == null) {
			return today
		}

		return eventsAt(nowEpochSeconds, today, celestialArcEnabled)
	}

	private fun eventsAt(nowEpochSeconds: Long, today: LocalSolarTimes, celestialArcEnabled: Boolean): LocalSolarTimes {
		val automatic = cachedSunriseOffset == 0 && cachedSunsetOffset == 0
		if (automatic && !celestialArcEnabled) {
			return today
		}

		val days = schedule ?: solarSchedule(today).also { schedule = it }

		return if (automatic) { days.current } else { days.activeDay(nowEpochSeconds) }
	}

	private fun timesForDate(solarDay: Long, latitude: Double, longitude: Double, sunriseOffsetMinutes: Int, sunsetOffsetMinutes: Int): LocalSolarTimes {
		if (solarDay != cachedSolarDay || latitude != cachedLatitude || longitude != cachedLongitude || sunriseOffsetMinutes != cachedSunriseOffset || sunsetOffsetMinutes != cachedSunsetOffset) {
			cachedSolarDay = solarDay
			cachedLatitude = latitude
			cachedLongitude = longitude
			cachedSunriseOffset = sunriseOffsetMinutes
			cachedSunsetOffset = sunsetOffsetMinutes
			cachedTimes = calculateSolarTimes(solarDay, latitude, longitude)
			schedule = null
		}

		return checkNotNull(cachedTimes)
	}

	private fun solarSchedule(times: LocalSolarTimes): SolarSchedule {
		val yesterday = solarDate(calculateSolarTimes(cachedSolarDay - 1, cachedLatitude, cachedLongitude))
		val today = solarDate(times)
		val tomorrow = solarDate(calculateSolarTimes(cachedSolarDay + 1, cachedLatitude, cachedLongitude))
		val before = yesterday.nightUntil(today)
		val after = today.nightUntil(tomorrow)

		return SolarSchedule(
			previous = yesterday.adjusted.copy(sunsetEpochSeconds = before.sunset),
			current = times.copy(
				sunriseEpochSeconds = before.sunrise,
				sunsetEpochSeconds = after.sunset,
				previousSunsetEpochSeconds = before.sunset,
				followingSunriseEpochSeconds = after.sunrise
			),
			following = tomorrow.adjusted.copy(sunriseEpochSeconds = after.sunrise, previousSunsetEpochSeconds = after.sunset)
		)
	}

	private fun solarDate(times: LocalSolarTimes) = withSolarOffsets(times.sunriseEpochSeconds, times.sunsetEpochSeconds, cachedSunriseOffset, cachedSunsetOffset) { sunrise, sunset ->
		val adjusted = if (sunrise == times.sunriseEpochSeconds && sunset == times.sunsetEpochSeconds) {
			times
		} else {
			times.copy(sunriseEpochSeconds = sunrise, sunsetEpochSeconds = sunset)
		}

		SolarDate(times, adjusted)
	}
}

/** NOAA's solar-noon approximation: https://gml.noaa.gov/grad/solcalc/solareqns.PDF */
private fun calculateSolarTimes(solarDay: Long, latitude: Double, longitude: Double): LocalSolarTimes {
	val date = LocalDate.ofEpochDay(solarDay)
	val fractionalYear = 2.0 * PI / date.lengthOfYear() * (date.dayOfYear - 1)
	val equationOfTimeMinutes = 229.18 * (
		0.000075 +
		0.001868 * cos(fractionalYear) -
		0.032077 * sin(fractionalYear) -
		0.014615 * cos(2.0 * fractionalYear) -
		0.040849 * sin(2.0 * fractionalYear)
	)

	val declination = 0.006918 -
		0.399912 * cos(fractionalYear) +
		0.070257 * sin(fractionalYear) -
		0.006758 * cos(2.0 * fractionalYear)+
		0.000907 * sin(2.0 * fractionalYear) -
		0.002697 * cos(3.0 * fractionalYear) +
		0.00148 * sin(3.0 * fractionalYear)

	val latitudeRadians = latitude * PI / 180.0
	val cosineHourAngle = (cos(SUNRISE_ZENITH_RADIANS) - sin(latitudeRadians) * sin(declination)) / (cos(latitudeRadians) * cos(declination))
	if (cosineHourAngle >= 1.0) {
		return LocalSolarTimes(null, null, isDay = false)
	}

	if (cosineHourAngle <= -1.0) {
		return LocalSolarTimes(null, null, isDay = true)
	}

	val hourAngleDegrees = acos(cosineHourAngle) * 180.0 / PI
	val solarNoonMinutes = 720.0 - 4.0 * longitude - equationOfTimeMinutes
	val midnightEpochSeconds = solarDay * SECONDS_PER_DAY

	return LocalSolarTimes(
		sunriseEpochSeconds = midnightEpochSeconds + ((solarNoonMinutes - 4.0 * hourAngleDegrees) * 60.0).roundToLong(),
		sunsetEpochSeconds = midnightEpochSeconds + ((solarNoonMinutes + 4.0 * hourAngleDegrees) * 60.0).roundToLong(),
		isDay = false
	)
}

private const val SECONDS_PER_DAY = 86_400L
private const val SUNRISE_ZENITH_RADIANS = 90.833 * PI / 180.0
