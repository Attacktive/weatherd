package xyz.attacktive.weatherd.domain.model

import java.util.Locale
import kotlin.math.roundToInt

/** The display unit for temperatures reported in Celsius by the weather API. */
enum class TemperatureUnit {
	CELSIUS,
	FAHRENHEIT;

	/** Converts a Celsius reading to this unit, rounds it, and appends [unitLabel], e.g. "23°" by default or "23°C". */
	fun format(temperatureCelsius: Double, unitLabel: String = "°"): String {
		val degrees = when (this) {
			CELSIUS -> temperatureCelsius
			FAHRENHEIT -> temperatureCelsius * 9.0 / 5.0 + 32.0
		}

		return "${degrees.roundToInt()}$unitLabel"
	}

	companion object {
		/** The unit stored under [name], or [CELSIUS] when the value is absent or unrecognized (e.g. read by an older build after a downgrade). */
		fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: CELSIUS

		/** Uses CLDR's weather-unit regions so a fresh install follows the user's regional temperature convention. */
		fun defaultForLocale(locale: Locale) = if (locale.country in FAHRENHEIT_WEATHER_REGIONS) {
			FAHRENHEIT
		} else {
			CELSIUS
		}
	}
}

private val FAHRENHEIT_WEATHER_REGIONS = setOf("BS", "BZ", "KY", "PR", "PW", "US")
