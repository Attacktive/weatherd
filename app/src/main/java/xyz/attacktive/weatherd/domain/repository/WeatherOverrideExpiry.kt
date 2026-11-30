package xyz.attacktive.weatherd.domain.repository

import java.io.IOException
import kotlinx.coroutines.delay

internal suspend fun SettingsRepository.expireWeatherOverride() {
	while (true) {
		try {
			update(listOf(SettingsMutation.ExpireWeatherOverride))

			return
		} catch (_: IOException) {
			delay(30_000L)
		}
	}
}
