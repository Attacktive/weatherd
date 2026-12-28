package xyz.attacktive.weatherd.domain.render

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.AnimationIdleTimeout

@RunWith(AndroidJUnit4::class)
class SkyGreetingHistoryResetTest {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

	@After
	fun clearGreetingPrefs() {
		context.getSharedPreferences("sky_greetings", Context.MODE_PRIVATE).edit(commit = true) { clear() }
	}

	@Test
	fun resetClearsBothSurfacesAndReplaysCurrentSlot() = runBlocking {
		val preferences = context.getSharedPreferences("sky_greetings", Context.MODE_PRIVATE)
		preferences.edit(commit = true) { clear() }
		assertFalse(observeSkyGreetingHistory(context).first())

		val previewPlayback = loadSkyGreetingPlayback(context, preview = true)
		val wallpaperPlayback = loadSkyGreetingPlayback(context, preview = false)
		val greeting = SkyGreeting(42L, "GOOD AFTERNOON", 2)
		val idle = AnimationIdleTimeout.NEVER
		assertEquals(0L, previewPlayback.elapsedMillis(greeting, 0L, 0L, idle))
		assertEquals(0L, wallpaperPlayback.elapsedMillis(greeting, 0L, 0L, idle))
		assertTrue(observeSkyGreetingHistory(context).first())
		assertTrue(previewPlayback.elapsedMillis(greeting, 5_000_000_000L, 0L, idle) < 0L)
		assertTrue(wallpaperPlayback.elapsedMillis(greeting, 5_000_000_000L, 0L, idle) < 0L)

		val observed = mutableListOf<Boolean>()
		val collector = launch { observeSkyGreetingHistory(context).collect(observed::add) }
		try {
			withTimeout(5_000L) {
				while (observed.lastOrNull() != true) {
					delay(25L)
				}
			}

			resetSkyGreetingHistory(context)
			withTimeout(5_000L) {
				while (observed.lastOrNull() != false) {
					delay(25L)
				}
			}
		} finally {
			collector.cancel()
		}

		assertFalse(observeSkyGreetingHistory(context).first())
		assertFalse(preferences.contains("preview"))
		assertFalse(preferences.contains("wallpaper"))
		assertEquals(0L, previewPlayback.elapsedMillis(greeting, 6_000_000_000L, 6_000_000_000L, idle))
		assertEquals(0L, wallpaperPlayback.elapsedMillis(greeting, 6_000_000_000L, 6_000_000_000L, idle))
	}

	@Test
	fun claimObservingPreferenceRemovalDuringResetIsNotCutOffOnNextFrame() = runBlocking {
		val preferences = context.getSharedPreferences("sky_greetings", Context.MODE_PRIVATE)
		preferences.edit(commit = true) { putLong("preview", 41L) }

		val playback = loadSkyGreetingPlayback(context, preview = true)
		val greeting = SkyGreeting(42L, "GOOD AFTERNOON", 2)
		val idle = AnimationIdleTimeout.NEVER
		var triggered = false
		var claimedDuringReset = -1L
		val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
			if (!triggered && key == "preview" && !prefs.contains("preview")) {
				triggered = true
				claimedDuringReset = playback.elapsedMillis(greeting, 0L, 0L, idle)
			}
		}

		preferences.registerOnSharedPreferenceChangeListener(listener)
		try {
			resetSkyGreetingHistory(context)
		} finally {
			preferences.unregisterOnSharedPreferenceChangeListener(listener)
		}

		val nextFrameElapsed = withContext(Dispatchers.Main) {
			playback.elapsedMillis(greeting, 500_000_000L, 0L, idle)
		}

		assertTrue(triggered)
		assertEquals(0L, claimedDuringReset)
		assertEquals(500L, nextFrameElapsed)
	}

	@Test
	fun resetConcurrentlyWithMainThreadClaimsNeverCutsOffGreeting() = runBlocking {
		val preferences = context.getSharedPreferences("sky_greetings", Context.MODE_PRIVATE)
		val idle = AnimationIdleTimeout.NEVER
		repeat(40) { index ->
			val slot = 100L + index
			preferences.edit(commit = true) { putLong("preview", slot - 1L) }

			val playback = loadSkyGreetingPlayback(context, preview = true)
			val greeting = SkyGreeting(slot, "GOOD MORNING", 2)
			val resetJob = launch(Dispatchers.Default) { resetSkyGreetingHistory(context) }
			val firstElapsed = withContext(Dispatchers.Main) {
				playback.elapsedMillis(greeting, 0L, 0L, idle)
			}

			resetJob.join()
			val secondElapsed = withContext(Dispatchers.Main) {
				playback.elapsedMillis(greeting, 500_000_000L, 0L, idle)
			}

			assertEquals(0L, firstElapsed)
			assertTrue("Expected greeting to continue or replay cleanly on slot $slot, got $secondElapsed", secondElapsed == 0L || secondElapsed == 500L)
		}
	}
}
