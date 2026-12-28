package xyz.attacktive.weatherd.domain.render

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout
import xyz.attacktive.weatherd.domain.model.DEFAULT_SKY_GREETING_VERTICAL_POSITION
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingDurationSeconds
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingVerticalPosition

internal const val SKY_GREETING_ENTRANCE_MILLIS = 1600L
internal const val SKY_GREETING_FADE_MILLIS = 800L
private const val SKY_GREETINGS_PREFERENCES = "sky_greetings"
private const val PREVIEW_GREETING_KEY = "preview"
private const val WALLPAPER_GREETING_KEY = "wallpaper"
private val skyGreetingResetGeneration = AtomicLong(0L)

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
internal class SkyGreetingPlayback(private val claim: (Long) -> Boolean, private val generation: () -> Long = { 0L }) {
	private var sampledSlot = Long.MIN_VALUE
	private var startedAtNanos: Long? = null
	private var observedGeneration = generation()

	inline fun elapsedMillis(greeting: SkyGreeting?, frameNanos: Long, motionStartedAtNanos: Long, timeout: AnimationIdleTimeout, canStart: () -> Boolean = { true }): Long {
		syncGeneration()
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

	@PublishedApi
	internal fun syncGeneration() {
		val currentGeneration = generation()
		if (observedGeneration != currentGeneration) {
			observedGeneration = currentGeneration
			sampledSlot = Long.MIN_VALUE
			startedAtNanos = null
		}
	}

	private fun fitsMotionWindow(greeting: SkyGreeting, elapsedNanos: Long, timeout: AnimationIdleTimeout) = timeout == AnimationIdleTimeout.NEVER || elapsedNanos.coerceAtLeast(0L) + greeting.durationMillis * 1_000_000L <= timeout.seconds * 1_000_000_000L
}

internal suspend fun loadSkyGreetingPlayback(context: Context, preview: Boolean) = withContext(Dispatchers.IO) {
	val preferences = context.getSharedPreferences(SKY_GREETINGS_PREFERENCES, Context.MODE_PRIVATE)
	val key = if (preview) { PREVIEW_GREETING_KEY } else { WALLPAPER_GREETING_KEY }
	// Finish the initial disk read off the render thread.
	// Both surfaces claim on the main thread, where apply publishes to other engines before the asynchronous disk write.
	preferences.contains(key)
	SkyGreetingPlayback(
		claim = { slot ->
			if (preferences.getLong(key, Long.MIN_VALUE) >= slot) {
				false
			} else {
				preferences.edit { putLong(key, slot) }
				true
			}
		},
		generation = skyGreetingResetGeneration::get
	)
}

internal fun observeSkyGreetingHistory(context: Context): Flow<Boolean> = callbackFlow {
	val preferences = context.getSharedPreferences(SKY_GREETINGS_PREFERENCES, Context.MODE_PRIVATE)
	fun hasHistory() = preferences.contains(PREVIEW_GREETING_KEY) || preferences.contains(WALLPAPER_GREETING_KEY)
	val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(hasHistory()) }
	preferences.registerOnSharedPreferenceChangeListener(listener)
	trySend(hasHistory())
	awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
}.flowOn(Dispatchers.IO).distinctUntilChanged()

internal suspend fun resetSkyGreetingHistory(context: Context) {
	val preferences = withContext(Dispatchers.IO) {
		context.getSharedPreferences(SKY_GREETINGS_PREFERENCES, Context.MODE_PRIVATE).also {
			it.contains(PREVIEW_GREETING_KEY)
		}
	}

	withContext(Dispatchers.Main.immediate) {
		// Claims run on main; bump generation and clear prefs in one main-thread turn so a claim cannot interleave between them.
		skyGreetingResetGeneration.incrementAndGet()
		preferences.edit {
			remove(PREVIEW_GREETING_KEY)
			remove(WALLPAPER_GREETING_KEY)
		}
	}
}
