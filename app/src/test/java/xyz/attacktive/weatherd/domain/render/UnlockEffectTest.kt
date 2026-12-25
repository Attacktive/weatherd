package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunStyle

class UnlockEffectTest {
	@Test
	fun `visible device unlock starts flourish immediately and finishes after duration`() {
		val tracker = UnlockEffectTracker()
		val start = 10_000_000_000L
		tracker.onDeviceUnlock(start, visible = true)

		assertEquals(0f, tracker.progress(start)!!, 0.0001f)
		assertEquals(0.5f, tracker.progress(start + UNLOCK_EFFECT_DURATION_NANOS / 2L)!!, 0.0001f)
		assertNull(tracker.progress(start + UNLOCK_EFFECT_DURATION_NANOS))
		assertNull(tracker.progress(start + UNLOCK_EFFECT_DURATION_NANOS + 100_000_000L))
	}

	@Test
	fun `hidden unlock promotes when surface becomes visible within pending window`() {
		val tracker = UnlockEffectTracker()
		val unlockTime = 20_000_000_000L
		tracker.onDeviceUnlock(unlockTime, visible = false)

		assertNull(tracker.progress(unlockTime + 50_000_000L))

		val visibleTime = unlockTime + 350_000_000L
		assertTrue(tracker.onVisibilityChanged(visible = true, nowNanos = visibleTime))
		assertEquals(0f, tracker.progress(visibleTime)!!, 0.0001f)
		assertEquals(0.25f, tracker.progress(visibleTime + UNLOCK_EFFECT_DURATION_NANOS / 4L)!!, 0.0001f)
	}

	@Test
	fun `expired hidden unlock does not fire later when returning home`() {
		val tracker = UnlockEffectTracker()
		val unlockTime = 30_000_000_000L
		tracker.onDeviceUnlock(unlockTime, visible = false)

		val laterVisible = unlockTime + PENDING_UNLOCK_WINDOW_NANOS + 1L
		assertFalse(tracker.onVisibilityChanged(visible = true, nowNanos = laterVisible))
		assertNull(tracker.progress(laterVisible))
	}

	@Test
	fun `hiding the surface cancels an in-flight flourish`() {
		val tracker = UnlockEffectTracker()
		val start = 40_000_000_000L
		tracker.onDeviceUnlock(start, visible = true)
		assertNotNull(tracker.progress(start + 200_000_000L))

		assertFalse(tracker.onVisibilityChanged(visible = false, nowNanos = start + 300_000_000L))
		assertNull(tracker.progress(start + 400_000_000L))
	}

	@Test
	fun `small negative choreographer vsync jitter keeps the flourish alive`() {
		val tracker = UnlockEffectTracker()
		val triggerTime = 50_000_000_000L
		tracker.triggerImmediate(triggerTime)

		// Frame timestamp 12 ms earlier than System.nanoTime() when the tap or broadcast arrived.
		assertEquals(0f, tracker.progress(triggerTime - 12_000_000L)!!, 0.0001f)
		assertEquals(0.5f, tracker.progress(triggerTime + UNLOCK_EFFECT_DURATION_NANOS / 2L)!!, 0.0001f)
	}

	@Test
	fun `reset clears both active and pending flourishes`() {
		val tracker = UnlockEffectTracker()
		val start = 60_000_000_000L
		tracker.onDeviceUnlock(start, visible = false)
		tracker.reset()
		assertFalse(tracker.onVisibilityChanged(visible = true, nowNanos = start + 100_000_000L))

		tracker.triggerImmediate(start)
		tracker.reset()
		assertNull(tracker.progress(start + 100_000_000L))
	}

	@Test
	fun `envelope is zero at bounds, peaks near mid-early, and dissolves smoothly`() {
		assertEquals(0f, unlockEffectEnvelope(0f), 0f)
		assertEquals(0f, unlockEffectEnvelope(1f), 0f)
		assertEquals(0f, unlockEffectEnvelope(-0.2f), 0f)
		assertEquals(0f, unlockEffectEnvelope(Float.NaN), 0f)

		val peak = unlockEffectEnvelope(0.32f)
		val tail = unlockEffectEnvelope(0.85f)
		assertTrue("Expected strong peak, got $peak", peak > 0.95f)
		assertTrue("Expected soft late tail, got $tail", tail in 0.02f..0.30f)
		assertTrue(peak > tail)
	}

	@Test
	fun `style classifier maps every preset and day phase to the expected flourish`() {
		fun preset(name: String) = SCENE_PRESETS.first { it.name == name }

		for (clearish in listOf("CLEAR", "MOSTLY CLEAR", "PARTLY CLOUDY", "HIGH CLOUDS", "HUMID HAZE")) {
			assertEquals(clearish, UnlockEffectStyle.SUNNY_BLOOM, unlockEffectStyleFor(debugSceneParams(preset(clearish), DayPhase.DAY)))
			assertEquals("$clearish dawn", UnlockEffectStyle.SUNNY_BLOOM, unlockEffectStyleFor(debugSceneParams(preset(clearish), DayPhase.DAWN)))
			assertEquals("$clearish dusk", UnlockEffectStyle.SUNNY_BLOOM, unlockEffectStyleFor(debugSceneParams(preset(clearish), DayPhase.DUSK)))
			assertEquals("$clearish night", UnlockEffectStyle.NIGHT_SHIMMER, unlockEffectStyleFor(debugSceneParams(preset(clearish), DayPhase.NIGHT)))
		}

		for (cloudy in listOf("OVERCAST", "FOG", "LOW CLOUDS", "MID CLOUDS")) {
			assertEquals(cloudy, UnlockEffectStyle.CLOUDY_LIGHT_BREAK, unlockEffectStyleFor(debugSceneParams(preset(cloudy), DayPhase.DAY)))
			assertEquals("$cloudy night", UnlockEffectStyle.NIGHT_SHIMMER, unlockEffectStyleFor(debugSceneParams(preset(cloudy), DayPhase.NIGHT)))
		}

		for (rainy in listOf("DRIZZLE", "RAIN", "HEAVY RAIN", "SLEET", "THUNDERSTORM")) {
			assertEquals(rainy, UnlockEffectStyle.RAIN_GUST, unlockEffectStyleFor(debugSceneParams(preset(rainy), DayPhase.DAY)))
			assertEquals("$rainy night", UnlockEffectStyle.RAIN_GUST, unlockEffectStyleFor(debugSceneParams(preset(rainy), DayPhase.NIGHT)))
		}

		for (snowy in listOf("SNOW", "HEAVY SNOW")) {
			assertEquals(snowy, UnlockEffectStyle.SNOW_FLURRY, unlockEffectStyleFor(debugSceneParams(preset(snowy), DayPhase.DAY)))
			assertEquals("$snowy night", UnlockEffectStyle.SNOW_FLURRY, unlockEffectStyleFor(debugSceneParams(preset(snowy), DayPhase.NIGHT)))
		}
	}

	@Test
	fun `sunny ray direction interpolates continuously across viewport center while scrolling`() {
		val clear = debugSceneParams(
			SCENE_PRESETS.first { it.name == "CLEAR" },
			DayPhase.DAY,
			celestialPath = CelestialPath.FIXED,
			sunHorizontalPosition = 0.5f,
			unlockEffectEnabled = true
		)

		val viewportWidth = 360f
		val sceneWidth = 720f
		val anchorJustRight = sunnyUnlockAnchorX(clear, viewportWidth, sceneWidth, viewportLeft = 176f)
		val anchorJustLeft = sunnyUnlockAnchorX(clear, viewportWidth, sceneWidth, viewportLeft = 184f)
		val dirJustRight = sunnyUnlockBaseDirection(anchorJustRight, viewportWidth)
		val dirJustLeft = sunnyUnlockBaseDirection(anchorJustLeft, viewportWidth)

		assertTrue("Expected smooth angle change across center, got $dirJustLeft vs $dirJustRight", abs(dirJustRight - dirJustLeft) < 2f)
		assertEquals(0f, sunnyUnlockBaseDirection(viewportWidth * 0.5f, viewportWidth), 0.0001f)
		assertEquals(-28f, sunnyUnlockBaseDirection(0f, viewportWidth), 0.0001f)
		assertEquals(28f, sunnyUnlockBaseDirection(viewportWidth, viewportWidth), 0.0001f)
		assertEquals(-28f, sunnyUnlockBaseDirection(-100f, viewportWidth), 0.0001f)
		assertEquals(28f, sunnyUnlockBaseDirection(viewportWidth + 100f, viewportWidth), 0.0001f)
	}

	@Test
	fun `sunny anchor preserves actual projected origin for top-edge arc, horizontal extremes, and edge rays`() {
		val clearPreset = SCENE_PRESETS.first { it.name == "CLEAR" }
		val viewportWidth = 360f
		val height = 780f

		val topEdge = debugSceneParams(clearPreset, DayPhase.DAY, celestialPath = CelestialPath.TOP_EDGE_ARC, unlockEffectEnabled = true)
		val topEdgeY = sunnyUnlockAnchorY(topEdge, height, viewportWidth)
		assertEquals(height * celestialYFraction(topEdge, viewportWidth, height), topEdgeY, 0.0001f)
		assertTrue("Expected TOP_EDGE_ARC origin above viewport, got $topEdgeY", topEdgeY < 0f)

		val leftExtreme = debugSceneParams(clearPreset, DayPhase.DAY, celestialPath = CelestialPath.FIXED, sunHorizontalPosition = 0f, unlockEffectEnabled = true)
		val rightExtreme = debugSceneParams(clearPreset, DayPhase.DAY, celestialPath = CelestialPath.FIXED, sunHorizontalPosition = 1f, unlockEffectEnabled = true)
		assertEquals(0f, sunnyUnlockAnchorX(leftExtreme, viewportWidth, viewportWidth, viewportLeft = 0f), 0.0001f)
		assertEquals(viewportWidth, sunnyUnlockAnchorX(rightExtreme, viewportWidth, viewportWidth, viewportLeft = 0f), 0.0001f)
		assertEquals(-120f, sunnyUnlockAnchorX(leftExtreme, viewportWidth, sceneWidth = 720f, viewportLeft = 120f), 0.0001f)

		val edgeRays = debugSceneParams(clearPreset, DayPhase.DAY, sunStyle = SunStyle.EDGE_RAYS, unlockEffectEnabled = true)
		val edgeProgress = edgeRayProgress(edgeRays)
		assertEquals(viewportWidth * edgeRaySourceX(edgeProgress), sunnyUnlockAnchorX(edgeRays, viewportWidth, viewportWidth, viewportLeft = 0f), 0.0001f)
		assertEquals(height * edgeRaySourceY(edgeProgress), sunnyUnlockAnchorY(edgeRays, height, viewportWidth), 0.0001f)
	}
}
