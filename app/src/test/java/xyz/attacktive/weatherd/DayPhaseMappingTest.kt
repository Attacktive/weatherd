package xyz.attacktive.weatherd

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.weather.dayPhaseFor
import xyz.attacktive.weatherd.domain.weather.dayPhaseProgressFor
import xyz.attacktive.weatherd.domain.weather.zonedClockPhaseProgress

class DayPhaseMappingTest {
	private val sunrise = 1_000_000L
	private val sunset = 1_050_000L
	private val secondsPerDay = 86_400L

	@Test
	fun `midday between the twilight windows is day`() {
		assertEquals(DayPhase.DAY, dayPhaseFor(1_025_000L, sunrise, sunset, isDay = true))
	}

	@Test
	fun `the twilight window around sunrise is dawn`() {
		assertEquals(DayPhase.DAWN, dayPhaseFor(sunrise, sunrise, sunset, isDay = true))
		assertEquals(DayPhase.DAWN, dayPhaseFor(sunrise - 600L, sunrise, sunset, isDay = false))
	}

	@Test
	fun `the twilight window around sunset is dusk`() {
		assertEquals(DayPhase.DUSK, dayPhaseFor(sunset, sunrise, sunset, isDay = true))
	}

	@Test
	fun `well after sunset is night`() {
		assertEquals(DayPhase.NIGHT, dayPhaseFor(sunset + 20_000L, sunrise, sunset, isDay = false))
	}

	@Test
	fun `cached sun times repeat on the next day while offline`() {
		val nextDaySunrise = sunrise + secondsPerDay
		val nextDayNoon = (sunrise + sunset) / 2L + secondsPerDay

		assertEquals(DayPhase.DAWN, dayPhaseFor(nextDaySunrise, sunrise, sunset, isDay = false))
		assertEquals(DayPhase.DAY, dayPhaseFor(nextDayNoon, sunrise, sunset, isDay = false))
	}

	@Test
	fun `falls back to is_day when sun times are missing`() {
		assertEquals(DayPhase.DAY, dayPhaseFor(1L, null, null, isDay = true))
		assertEquals(DayPhase.NIGHT, dayPhaseFor(1L, null, null, isDay = false))
	}

	@Test
	fun `fresh is_day remains authoritative when solar times are missing`() {
		assertEquals(
			DayPhase.DAY,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = null,
				isDay = true,
				observedAtEpochSeconds = EVENING_EPOCH_SECONDS - 45L * 60L,
				fallbackLongitude = 0.0
			)
		)
	}

	@Test
	fun `stale missing solar times follow the selected location clock across the night boundary`() {
		assertEquals(
			DayPhase.DUSK,
			dayPhaseFor(
				nowEpochSeconds = NIGHT_BOUNDARY_EPOCH_SECONDS - 1L,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = null,
				isDay = true,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = 0.0
			)
		)

		assertEquals(
			DayPhase.NIGHT,
			dayPhaseFor(
				nowEpochSeconds = NIGHT_BOUNDARY_EPOCH_SECONDS,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = null,
				isDay = true,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = 0.0
			)
		)
	}

	@Test
	fun `stale missing solar times shift with the selected location longitude`() {
		assertEquals(
			DayPhase.NIGHT,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = null,
				isDay = true,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = 0.0
			)
		)

		assertEquals(
			DayPhase.DAY,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = null,
				isDay = false,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = -120.0
			)
		)
	}

	@Test
	fun `provider-reported no-event lighting remains authoritative after the freshness window`() {
		assertEquals(
			DayPhase.NIGHT,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = null,
				isDay = false,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = -120.0,
				isDayAuthoritativeWithoutCompleteSolarTimes = true
			)
		)
	}

	@Test
	fun `stale partial solar times use the same clock fallback`() {
		assertEquals(
			DayPhase.NIGHT,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = NOON_EPOCH_SECONDS - 6L * 60L * 60L,
				sunsetEpochSeconds = null,
				isDay = true,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = 0.0
			)
		)

		assertEquals(
			DayPhase.NIGHT,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = null,
				sunsetEpochSeconds = EVENING_EPOCH_SECONDS + 60L * 60L,
				isDay = true,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = 0.0
			)
		)
	}

	@Test
	fun `valid solar times remain authoritative for a stale snapshot`() {
		assertEquals(
			DayPhase.DAY,
			dayPhaseFor(
				nowEpochSeconds = EVENING_EPOCH_SECONDS,
				sunriseEpochSeconds = NOON_EPOCH_SECONDS - 6L * 60L * 60L,
				sunsetEpochSeconds = EVENING_EPOCH_SECONDS + 60L * 60L,
				isDay = false,
				observedAtEpochSeconds = NOON_EPOCH_SECONDS,
				fallbackLongitude = 0.0
			)
		)
	}

	@Test
	fun `progress runs from the start of dawn to its end`() {
		assertEquals(0f, dayPhaseProgressFor(sunrise - 2_700L, sunrise, sunset, DayPhase.DAWN), 0.0001f)
		assertEquals(0.5f, dayPhaseProgressFor(sunrise, sunrise, sunset, DayPhase.DAWN), 0.0001f)
		assertEquals(1f, dayPhaseProgressFor(sunrise + 2_700L, sunrise, sunset, DayPhase.DAWN), 0.0001f)
	}

	@Test
	fun `progress at midday sits midway through the day window`() {
		assertEquals(0.5f, dayPhaseProgressFor(1_025_000L, sunrise, sunset, DayPhase.DAY), 0.0001f)
	}

	@Test
	fun `cached sun times keep progress aligned on the next day`() {
		val nextDaySunrise = sunrise + secondsPerDay
		val nextDayNoon = (sunrise + sunset) / 2L + secondsPerDay

		assertEquals(0.5f, dayPhaseProgressFor(nextDaySunrise, sunrise, sunset, DayPhase.DAWN), 0.0001f)
		assertEquals(0.5f, dayPhaseProgressFor(nextDayNoon, sunrise, sunset, DayPhase.DAY), 0.0001f)
	}

	@Test
	fun `progress steps hold stable between nearby moments`() {
		val early = dayPhaseProgressFor(sunrise - 2_699L, sunrise, sunset, DayPhase.DAWN)
		val stillEarly = dayPhaseProgressFor(sunrise - 2_600L, sunrise, sunset, DayPhase.DAWN)

		assertEquals(early, stillEarly, 0.0001f)
	}

	@Test
	fun `night and missing sun times pin progress to the midpoint`() {
		assertEquals(0.5f, dayPhaseProgressFor(sunset + 20_000L, sunrise, sunset, DayPhase.NIGHT), 0.0001f)
		assertEquals(0.5f, dayPhaseProgressFor(1L, null, null, DayPhase.DAY), 0.0001f)
	}

	@Test
	fun `night arc crosses midnight without restarting when solar times roll forward`() {
		val nightStart = sunset + 2_700L
		val duration = sunrise + secondsPerDay - 2_700L - nightStart
		for (quarter in 1..3) {
			val now = nightStart + duration * quarter / 4
			for (offset in listOf(0L, secondsPerDay)) {
				assertEquals(quarter / 4f, dayPhaseProgressFor(now, sunrise + offset, sunset + offset, DayPhase.NIGHT, celestialArcEnabled = true), 0.0001f)
			}
		}
	}

	@Test
	fun `reported night without sun times stays at moonset past the fallback dawn boundary`() {
		assertEquals(1f, dayPhaseProgressFor(5L * 3600L, null, null, DayPhase.NIGHT, true, 0.0), 0.0001f)
		assertEquals(1f, dayPhaseProgressFor(5L * 3600L + 60L, null, null, DayPhase.NIGHT, true, 0.0), 0.0001f)
	}

	@Test
	fun `fallback night progresses through both instances of a repeated hour`() {
		val zone = ZoneId.of("America/New_York")
		val duskEnd = Instant.parse("2025-11-01T23:00:00Z").epochSecond
		val midnight = Instant.parse("2025-11-02T04:00:00Z").epochSecond
		val first = Instant.parse("2025-11-02T05:30:00Z").epochSecond
		val second = Instant.parse("2025-11-02T06:30:00Z").epochSecond

		assertEquals(0f, zonedClockPhaseProgress(duskEnd, DayPhase.NIGHT, zone), 0.0001f)
		assertEquals(14f / 32f, zonedClockPhaseProgress(midnight, DayPhase.NIGHT, zone), 0.0001f)
		assertEquals(18f / 32f, zonedClockPhaseProgress(first, DayPhase.NIGHT, zone), 0.0001f)
		assertEquals(21f / 32f, zonedClockPhaseProgress(second, DayPhase.NIGHT, zone), 0.0001f)
	}

	@Test
	fun `fallback night uses elapsed time through spring forward and clamps after dawn`() {
		val zone = ZoneId.of("America/New_York")
		val afterJump = Instant.parse("2025-03-09T07:00:00Z").epochSecond
		val afterDawn = Instant.parse("2025-03-09T09:30:00Z").epochSecond

		assertEquals(24f / 32f, zonedClockPhaseProgress(afterJump, DayPhase.NIGHT, zone), 0.0001f)
		assertEquals(1f, zonedClockPhaseProgress(afterDawn, DayPhase.NIGHT, zone), 0.0001f)
	}

	private companion object {
		const val NOON_EPOCH_SECONDS = 1_791_806_400L // 2026-10-12T12:00:00Z
		const val NIGHT_BOUNDARY_EPOCH_SECONDS = 1_791_831_600L // 2026-10-12T19:00:00Z
		const val EVENING_EPOCH_SECONDS = 1_791_835_200L // 2026-10-12T20:00:00Z
	}
}
