package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.DayPhase

class CelestialArcGeometryTest {
	private fun params(phase: DayPhase, progress: Float, enabled: Boolean = true) = SceneParams(
		dayPhase = phase,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		celestialProgress = progress,
		sunHorizontalPosition = 0.31f,
		celestialArcEnabled = enabled
	)

	@Test
	fun fixedModePreservesSunAndMoonPositions() {
		val sun = params(DayPhase.DAWN, 0.25f, false)
		val moon = params(DayPhase.NIGHT, 0.25f, false)
		assertEquals(0.31f, celestialXFraction(sun), 0.0001f)
		assertEquals(0.5f, celestialYFraction(sun), 0.0001f)
		assertEquals(0.72f, celestialXFraction(moon), 0.0001f)
		assertEquals(0.24f, celestialYFraction(moon), 0.0001f)
	}

	@Test
	fun sunMovesLeftToRightAcrossContinuousPhaseJoins() {
		val dawnStart = params(DayPhase.DAWN, 0f)
		val dawnEnd = params(DayPhase.DAWN, 1f)
		val dayStart = params(DayPhase.DAY, 0f)
		val dayMiddle = params(DayPhase.DAY, 0.5f)
		val dayEnd = params(DayPhase.DAY, 1f)
		val duskStart = params(DayPhase.DUSK, 0f)
		val duskEnd = params(DayPhase.DUSK, 1f)
		assertTrue(celestialXFraction(dawnStart) < celestialXFraction(dawnEnd))
		assertEquals(celestialXFraction(dawnEnd), celestialXFraction(dayStart), 0.0001f)
		assertEquals(celestialYFraction(dawnEnd), celestialYFraction(dayStart), 0.0001f)
		assertTrue(celestialXFraction(dayStart) < celestialXFraction(dayMiddle))
		assertTrue(celestialXFraction(dayMiddle) < celestialXFraction(dayEnd))
		assertEquals(celestialXFraction(dayEnd), celestialXFraction(duskStart), 0.0001f)
		assertEquals(celestialYFraction(dayEnd), celestialYFraction(duskStart), 0.0001f)
		assertTrue(celestialXFraction(duskStart) < celestialXFraction(duskEnd))
	}

	@Test
	fun sunPeaksAtTheSameHeightOnBothPathsWithoutMovingTwilightJoins() {
		for (enabled in listOf(false, true)) {
			assertEquals(0.26f, celestialYFraction(params(DayPhase.DAY, 0f, enabled)), 0.0001f)
			assertEquals(0.12f, celestialYFraction(params(DayPhase.DAY, 0.5f, enabled)), 0.0001f)
			assertEquals(0.26f, celestialYFraction(params(DayPhase.DAY, 1f, enabled)), 0.0001f)
		}
	}

	@Test
	fun moonRisesFromLeftAndSetsAtRightWithHighestPointInMiddle() {
		val rising = params(DayPhase.NIGHT, 0f)
		val overhead = params(DayPhase.NIGHT, 0.5f)
		val setting = params(DayPhase.NIGHT, 1f)
		assertTrue(celestialXFraction(rising) < celestialXFraction(overhead))
		assertTrue(celestialXFraction(overhead) < celestialXFraction(setting))
		assertEquals(celestialYFraction(rising), celestialYFraction(setting), 0.0001f)
		assertTrue(celestialYFraction(overhead) < celestialYFraction(rising))
	}
}
