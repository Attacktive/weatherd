package xyz.attacktive.weatherd.domain.render

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import androidx.core.content.edit
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout
import xyz.attacktive.weatherd.domain.model.DEFAULT_SKY_GREETING_VERTICAL_POSITION
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingDurationSeconds
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingVerticalPosition

internal const val SKY_GREETING_ENTRANCE_MILLIS = 1600L
internal const val SKY_GREETING_FADE_MILLIS = 800L

data class SkyGreeting(val slot: Long, val text: String, val holdSeconds: Int, val verticalPosition: Float = DEFAULT_SKY_GREETING_VERTICAL_POSITION) {
	internal val durationMillis get() = SKY_GREETING_ENTRANCE_MILLIS + holdSeconds * 1000L + SKY_GREETING_FADE_MILLIS
}

internal inline fun skyGreetingAt(epochSeconds: Long, holdSeconds: Int, zone: ZoneId = ZoneId.systemDefault(), verticalPosition: Float = DEFAULT_SKY_GREETING_VERTICAL_POSITION, text: (Int) -> String): SkyGreeting {
	val local = Instant.ofEpochSecond(epochSeconds).atZone(zone)
	val day = local.toLocalDate().toEpochDay() * 4L
	val duration = normalizeSkyGreetingDurationSeconds(holdSeconds)
	val position = normalizeSkyGreetingVerticalPosition(verticalPosition)

	// The hours after midnight belong to the preceding evening's night, even across a clock change.
	return when (local.hour) {
		in 5..11 -> SkyGreeting(day, text(R.string.sky_greeting_morning), duration, position)
		in 12..17 -> SkyGreeting(day + 1, text(R.string.sky_greeting_afternoon), duration, position)
		in 18..21 -> SkyGreeting(day + 2, text(R.string.sky_greeting_evening), duration, position)
		else -> SkyGreeting(if (local.hour < 5) { day - 1 } else { day + 3 }, text(R.string.sky_greeting_night), duration, position)
	}
}

/** Only a visible, drawable frame with enough motion time left may consume a slot. */
internal class SkyGreetingPlayback(private val claim: (Long) -> Boolean) {
	private var sampledSlot = Long.MIN_VALUE
	private var startedAtNanos: Long? = null

	inline fun elapsedMillis(greeting: SkyGreeting?, frameNanos: Long, motionStartedAtNanos: Long, timeout: AnimationIdleTimeout, canStart: () -> Boolean = { true }): Long {
		if (greeting == null) {
			startedAtNanos = null

			return -1L
		}

		if (sampledSlot != greeting.slot) {
			if (!fitsMotionWindow(greeting, frameNanos - motionStartedAtNanos, timeout) || !canStart()) {
				return -1L
			}

			sampledSlot = greeting.slot
			startedAtNanos = if (claim(greeting.slot)) { frameNanos } else { null }
		}

		val start = startedAtNanos ?: return -1L
		val elapsed = (frameNanos - start) / 1_000_000L
		if (elapsed >= greeting.durationMillis) {
			startedAtNanos = null

			return -1L
		}

		return elapsed
	}

	private fun fitsMotionWindow(greeting: SkyGreeting, elapsedNanos: Long, timeout: AnimationIdleTimeout) = timeout == AnimationIdleTimeout.NEVER || elapsedNanos.coerceAtLeast(0L) + greeting.durationMillis * 1_000_000L <= timeout.seconds * 1_000_000_000L
}

internal suspend fun loadSkyGreetingPlayback(context: Context, preview: Boolean) = withContext(Dispatchers.IO) {
	val preferences = context.getSharedPreferences("sky_greetings", Context.MODE_PRIVATE)
	val key = if (preview) { "preview" } else { "wallpaper" }
	// Finish the initial disk read off the render thread.
	// Both surfaces claim on the main thread, where apply publishes to other engines before the asynchronous disk write.
	preferences.contains(key)
	SkyGreetingPlayback { slot ->
		if (preferences.getLong(key, Long.MIN_VALUE) >= slot) {
			false
		} else {
			preferences.edit { putLong(key, slot) }
			true
		}
	}
}
