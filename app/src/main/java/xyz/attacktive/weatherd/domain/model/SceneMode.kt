package xyz.attacktive.weatherd.domain.model

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

enum class SceneMode {
	LIVE,
	WEATHER_OVERRIDE,
	FULL_SIMULATION
}

data class OverrideClockReading(
	val wallTimeMillis: Long,
	val elapsedRealtimeMillis: Long,
	val bootCount: Int?
)

data class WeatherOverrideTiming(
	val durationMillis: Long,
	val wallDeadlineMillis: Long,
	val elapsedDeadlineMillis: Long,
	val bootCount: Int?
)

fun overrideClockReading(context: Context) = OverrideClockReading(
	wallTimeMillis = System.currentTimeMillis(),
	elapsedRealtimeMillis = SystemClock.elapsedRealtime(),
	bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
)

fun AppSettings.weatherOverrideRemainingMillis(now: OverrideClockReading): Long? {
	val timing = weatherOverrideTiming ?: return null
	val deadline = if (timing.bootCount != null && timing.bootCount == now.bootCount) timing.elapsedDeadlineMillis else timing.wallDeadlineMillis
	val current = if (timing.bootCount != null && timing.bootCount == now.bootCount) now.elapsedRealtimeMillis else now.wallTimeMillis
	if (current >= deadline) {
		return 0L
	}

	if (current < 0 && deadline > Long.MAX_VALUE + current) {
		return timing.durationMillis.coerceAtLeast(0L)
	}

	return (deadline - current).coerceIn(0L, timing.durationMillis.coerceAtLeast(0L))
}
