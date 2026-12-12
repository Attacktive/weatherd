package xyz.attacktive.weatherd.domain.weather

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/** [isDay] is authoritative only when polar conditions leave both solar events absent. */
internal data class LocalSolarTimes(val sunriseEpochSeconds: Long?, val sunsetEpochSeconds: Long?, val isDay: Boolean)

/** Cache the local solar date and at most one neighbor for twilight that crosses midnight. */
internal class LocalSolarTimesCache {
	private var cachedSolarDay = Long.MIN_VALUE
	private var cachedLatitude = Double.NaN
	private var cachedLongitude = Double.NaN
	private var cachedTimes: LocalSolarTimes? = null
	private var cachedSunriseOffset = 0
	private var cachedSunsetOffset = 0
	private var adjacentSolarDay = Long.MIN_VALUE
	private var adjacentTimes: LocalSolarTimes? = null

	@Synchronized
	fun forLocation(nowEpochSeconds: Long, latitude: Double, longitude: Double, sunriseOffsetMinutes: Int = 0, sunsetOffsetMinutes: Int = 0): LocalSolarTimes? {
		if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
			return null
		}

		val longitudeOffsetSeconds = (longitude / 360.0 * SECONDS_PER_DAY).roundToLong()
		val solarDay = Math.floorDiv(nowEpochSeconds + longitudeOffsetSeconds, SECONDS_PER_DAY)
		val today = timesForDate(solarDay, latitude, longitude, sunriseOffsetMinutes, sunsetOffsetMinutes)

		if (sunriseOffsetMinutes == 0 && sunsetOffsetMinutes == 0) {
			return today
		}

		return activeSolarDay(nowEpochSeconds, today)
	}

	private fun timesForDate(solarDay: Long, latitude: Double, longitude: Double, sunriseOffsetMinutes: Int, sunsetOffsetMinutes: Int): LocalSolarTimes {
		if (solarDay != cachedSolarDay || latitude != cachedLatitude || longitude != cachedLongitude || sunriseOffsetMinutes != cachedSunriseOffset || sunsetOffsetMinutes != cachedSunsetOffset) {
			cachedSolarDay = solarDay
			cachedLatitude = latitude
			cachedLongitude = longitude
			cachedSunriseOffset = sunriseOffsetMinutes
			cachedSunsetOffset = sunsetOffsetMinutes
			cachedTimes = timesOn(solarDay)
			adjacentTimes = null
		}

		return checkNotNull(cachedTimes)
	}

	private fun activeSolarDay(nowEpochSeconds: Long, today: LocalSolarTimes): LocalSolarTimes {
		val sunrise = today.sunriseEpochSeconds ?: return today
		val sunset = today.sunsetEpochSeconds ?: return today

		return when {
			nowEpochSeconds < sunrise - TWILIGHT_SECONDS -> {
				val yesterday = adjacentDay(cachedSolarDay - 1)
				val previousSunset = yesterday.sunsetEpochSeconds ?: return today

				if (nowEpochSeconds <= previousSunset + TWILIGHT_SECONDS) { yesterday } else { today }
			}

			nowEpochSeconds > sunset + TWILIGHT_SECONDS -> {
				val tomorrow = adjacentDay(cachedSolarDay + 1)

				if (tomorrow.sunriseEpochSeconds != null) { tomorrow } else { today }
			}

			else -> today
		}
	}

	private fun adjacentDay(day: Long): LocalSolarTimes {
		if (day != adjacentSolarDay || adjacentTimes == null) {
			adjacentTimes = timesOn(day)
			adjacentSolarDay = day
		}

		return checkNotNull(adjacentTimes)
	}

	private fun timesOn(day: Long): LocalSolarTimes {
		val times = calculateSolarTimes(day, cachedLatitude, cachedLongitude)
		if (cachedSunriseOffset == 0 && cachedSunsetOffset == 0) {
			return times
		}

		return withSolarOffsets(times.sunriseEpochSeconds, times.sunsetEpochSeconds, cachedSunriseOffset, cachedSunsetOffset) { sunrise, sunset ->
			times.copy(sunriseEpochSeconds = sunrise, sunsetEpochSeconds = sunset)
		}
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
