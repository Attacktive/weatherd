package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.DayPhase

class MistyForestTest {
	private val calm = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY).copy(windFactor = 0f, cloudiness = 0f, cloudLayers = null, fogDensity = 0f)

	@Test
	fun windChangesSpeedWithoutMovingAFrozenFrameOrJumpingAtClockWrap() {
		val drift = ForestDrift()
		val windy = calm.copy(windFactor = 1f)
		val start = drift.advance(21_598f, calm)
		val beforeWrap = drift.advance(21_599f, calm)
		val step = beforeWrap - start
		assertTrue(step > 0f)
		assertEquals(beforeWrap, drift.advance(21_599f, windy), 0f)
		assertEquals(step, drift.advance(0f, calm) - beforeWrap, 0.00001f)

		val zero = drift.advance(0f, calm)
		assertTrue(drift.advance(1f, windy) - zero > step)
	}

	@Test
	fun cloudStrengthensValleyMistButDenseFogReplacesIt() {
		assertTrue(forestMistAlpha(calm) > 0)
		assertTrue(forestMistAlpha(calm.copy(cloudiness = 1f)) > forestMistAlpha(calm))
		assertEquals(0, forestMistAlpha(calm.copy(fogDensity = 1f)))
	}
}
