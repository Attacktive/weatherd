package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.HolidayCelebration

class EvergreenDecorationLayerTest {
	@Test
	fun `lights stay off in daylight and peak at full night`() {
		val day = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, celestialProgress = 0.5f, treesEnabled = true, holidayCelebration = HolidayCelebration.CHRISTMAS)
		val night = day.copy(dayPhase = DayPhase.NIGHT)

		assertEquals(0f, evergreenLightStrength(day), 0.0001f)
		assertEquals(1f, evergreenLightStrength(night), 0.0001f)
	}

	@Test
	fun `dusk warms into lights and dawn fades them out`() {
		val base = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, celestialProgress = 0f, treesEnabled = true, holidayCelebration = HolidayCelebration.CHRISTMAS)
		val earlyDusk = evergreenLightStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.25f))
		val lateDusk = evergreenLightStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.9f))
		val earlyDawn = evergreenLightStrength(base.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.1f))
		val lateDawn = evergreenLightStrength(base.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.9f))

		assertTrue(earlyDusk > 0f)
		assertTrue(lateDusk > earlyDusk)
		assertTrue(earlyDawn > lateDawn)
		assertTrue(lateDawn < 0.2f)
	}

	@Test
	fun `night brightness and fog attenuate light strength`() {
		val clearNight = debugSceneParams(SCENE_PRESETS.first(), DayPhase.NIGHT, celestialProgress = 0.5f, treesEnabled = true, holidayCelebration = HolidayCelebration.CHRISTMAS)
		val dimmedNight = clearNight.copy(nightBrightnessScale = 0.4f)
		val foggyNight = clearNight.copy(fogDensity = 1f)

		assertEquals(0.4f, evergreenLightStrength(dimmedNight), 0.0001f)
		assertEquals(0.35f, evergreenLightStrength(foggyNight), 0.0001f)
	}

	@Test
	fun `twinkle stays deterministic bounded and safe for non-finite clocks`() {
		assertEquals(1f, evergreenLightTwinkle(Float.NaN, phase = 0.5f, rate = 2f), 0.0001f)
		assertEquals(1f, evergreenLightTwinkle(Float.POSITIVE_INFINITY, phase = 0.5f, rate = 2f), 0.0001f)

		for (step in 0..40) {
			val sample = evergreenLightTwinkle(step * 0.35f, phase = 1.1f, rate = 1.9f)
			assertTrue("Expected twinkle in [0.56, 1.0], got $sample", sample in 0.56f..1.0f)
		}
	}

	@Test
	fun `anchors stay within evergreen artwork bounds`() {
		assertTrue(EVERGREEN_STAR_X in 0f..EVERGREEN_ARTWORK_WIDTH)
		assertTrue(EVERGREEN_STAR_Y in 0f..EVERGREEN_ARTWORK_HEIGHT)

		for (ornament in evergreenOrnamentAnchors) {
			assertTrue(ornament.x in 0f..EVERGREEN_ARTWORK_WIDTH)
			assertTrue(ornament.y in 0f..EVERGREEN_ARTWORK_HEIGHT)
			assertTrue(ornament.radius > 0f)
			assertTrue(ornament.colorIndex in 0..2)
		}

		for (light in evergreenLightAnchors) {
			assertTrue(light.x in 0f..EVERGREEN_ARTWORK_WIDTH)
			assertTrue(light.y in 0f..EVERGREEN_ARTWORK_HEIGHT)
			assertTrue(light.rate > 0f)
			assertTrue(light.colorIndex in 0..3)
		}
	}
}
