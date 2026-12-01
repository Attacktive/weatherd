package xyz.attacktive.weatherd.domain.model

import java.util.UUID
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
	val bootCount: Int?,
	val processToken: String = overrideProcessToken
)

data class WeatherOverrideTiming(
	val durationMillis: Long,
	val wallDeadlineMillis: Long,
	val elapsedDeadlineMillis: Long,
	val bootCount: Int?,
	val processToken: String? = null
)

private val overrideProcessToken = UUID.randomUUID().toString()
@Volatile private var cachedBootCount: Int? = null

private fun bootCount(context: Context): Int? {
	val count = cachedBootCount ?: synchronized(OverrideClockReading::class.java) {
		cachedBootCount ?: Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).also { cachedBootCount = it }
	}

	return count.takeIf { it >= 0 }
}

internal fun WeatherOverrideTiming.usesElapsedClock(now: OverrideClockReading) = if (bootCount != null && now.bootCount != null) {
	bootCount == now.bootCount
} else {
	processToken != null && processToken == now.processToken
}

fun overrideClockReading(context: Context) = OverrideClockReading(
	wallTimeMillis = System.currentTimeMillis(),
	elapsedRealtimeMillis = SystemClock.elapsedRealtime(),
	bootCount = bootCount(context)
)

fun AppSettings.weatherOverrideRemainingMillis(now: OverrideClockReading): Long? {
	val timing = weatherOverrideTiming ?: return null
	val useElapsed = timing.usesElapsedClock(now)
	val deadline = if (useElapsed) { timing.elapsedDeadlineMillis } else { timing.wallDeadlineMillis }

	val current = if (useElapsed) { now.elapsedRealtimeMillis } else { now.wallTimeMillis }
	if (current >= deadline) {
		return 0L
	}

	if (current < 0 && deadline > Long.MAX_VALUE + current) {
		return timing.durationMillis.coerceAtLeast(0L)
	}

	return (deadline - current).coerceIn(0L, timing.durationMillis.coerceAtLeast(0L))
}
