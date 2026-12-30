package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunStyle

class CelestialArcGeometryTest {
	@Test
	fun topEdgeArcKeepsTheSourceAboveTheScreenAcrossDaylightAndIgnoresBothSliders() {
		for ((width, height) in listOf(360f to 780f, 780f to 360f)) {
			for (size in listOf(0.5f, 1.5f, 2f)) {
				fun top(phase: DayPhase, progress: Float) = params(phase, progress).copy(celestialPath = CelestialPath.TOP_EDGE_ARC, sunSizeScale = size, sunVerticalOffset = 0.7f)
				fun y(phase: DayPhase, progress: Float) = celestialYFraction(top(phase, progress), width, height)

				val noon = y(DayPhase.DAY, 0.5f)
				assertTrue(noon < y(DayPhase.DAY, 0f))
				assertTrue(noon < y(DayPhase.DAY, 1f))
				assertEquals(y(DayPhase.DAWN, 1f), y(DayPhase.DAY, 0f), 0.0001f)
				assertEquals(y(DayPhase.DAY, 1f), y(DayPhase.DUSK, 0f), 0.0001f)

				for (phase in listOf(DayPhase.DAWN, DayPhase.DAY, DayPhase.DUSK)) {
					for (progress in listOf(0f, 0.5f, 1f)) {
						val scene = top(phase, progress)
						assertTrue(y(phase, progress) < 0f)
						assertEquals(celestialXFraction(params(phase, progress)), celestialXFraction(scene), 0f)
						assertEquals(y(phase, progress), celestialYFraction(scene.copy(sunVerticalOffset = -0.3f), width, height), 0f)
					}
				}
			}
		}
	}

	@Test
	fun hiddenStylesShareTheSameTopEdgeTwilightGlow() {
		val hidden = params(DayPhase.DUSK, 0.25f).copy(celestialPath = CelestialPath.TOP_EDGE_ARC, sunVisible = false)
		val rays = hidden.copy(sunStyle = SunStyle.EDGE_RAYS)
		assertEquals(backdropSignature(hidden), backdropSignature(rays))
		assertEquals(celestialYFraction(hidden, 360f, 780f), celestialYFraction(rays, 360f, 780f), 0f)
	}

	@Test
	fun topEdgeArcPreservesTheOrdinaryMoonAndEdgeRays() {
		for (ordinary in listOf(params(DayPhase.NIGHT, 0.25f), params(DayPhase.DAY, 0.5f).copy(sunStyle = SunStyle.EDGE_RAYS))) {
			val top = ordinary.copy(celestialPath = CelestialPath.TOP_EDGE_ARC)
			assertEquals(celestialXFraction(ordinary), celestialXFraction(top), 0f)
			assertEquals(celestialYFraction(ordinary, 360f, 780f), celestialYFraction(top, 360f, 780f), 0f)
		}
	}

	@Test
	fun upperMoonKeepsItsRimJustInsideTheScreenAtThePeak() {
		for ((width, height) in listOf(360f to 780f, 780f to 360f)) {
			for (size in listOf(0.5f, 1f, 2f)) {
				val moon = params(DayPhase.NIGHT, 0.5f).copy(celestialPath = CelestialPath.TOP_EDGE_ARC, moonTopEdgeArc = true, moonSizeScale = size)
				val radius = 36f * size
				fun rim(progress: Float) = height * celestialYFraction(moon.copy(celestialProgress = progress), width, height) - radius

				assertTrue(rim(0.5f) in 1f..height * 0.03f)
				assertTrue(rim(0f) > rim(0.25f))
				assertTrue(rim(0.25f) > rim(0.5f))
				assertEquals(rim(0.25f), rim(0.75f), 0.0001f)
				assertEquals(rim(0f), rim(1f), 0.0001f)
				assertTrue(rim(0f) < height * 0.2f)
			}
		}
	}

	@Test
	fun upperMoonSelectionDoesNotChangeSunMotionOrOtherMoonPaths() {
		for (phase in DayPhase.entries) {
			for (path in CelestialPath.entries) {
				val original = params(phase, 0.25f).copy(celestialPath = path)
				val selected = original.copy(moonTopEdgeArc = true)
				assertEquals(celestialXFraction(original), celestialXFraction(selected), 0f)
				assertEquals(backdropSignature(original), backdropSignature(selected))

				if (phase != DayPhase.NIGHT || path != CelestialPath.TOP_EDGE_ARC) {
					assertEquals(celestialYFraction(original, 360f, 780f), celestialYFraction(selected, 360f, 780f), 0f)
				}
			}
		}
	}

	@Test
	fun verticalOffsetTranslatesBothSunPathsWithoutClampingOrMovingMoonOrEdgeRays() {
		for (arc in listOf(false, true)) {
			val noon = params(DayPhase.DAY, 0.5f, arc)
			val moon = params(DayPhase.NIGHT, 0.5f, arc)
			val rays = noon.copy(sunStyle = SunStyle.EDGE_RAYS)
			assertEquals(-0.18f, celestialYFraction(noon.copy(sunVerticalOffset = -0.3f), 360f, 780f), 0.0001f)
			assertEquals(0.96f, celestialYFraction(params(DayPhase.DAWN, 1f, arc).copy(sunVerticalOffset = 0.7f), 360f, 780f), 0.0001f)
			assertEquals(0.96f, celestialYFraction(params(DayPhase.DUSK, 0f, arc).copy(sunVerticalOffset = 0.7f), 360f, 780f), 0.0001f)

			for (unchanged in listOf(moon, rays)) {
				assertEquals(celestialYFraction(unchanged, 360f, 780f), celestialYFraction(unchanged.copy(sunVerticalOffset = 0.7f), 360f, 780f), 0f)
			}
		}
	}

	private fun params(phase: DayPhase, progress: Float, enabled: Boolean = true) = SceneParams(
		dayPhase = phase,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		celestialProgress = progress,
		sunHorizontalPosition = 0.31f,
		celestialPath = if (enabled) { CelestialPath.ARC } else { CelestialPath.FIXED }
	)

	@Test
	fun fixedModePreservesSunAndMoonPositions() {
		val sun = params(DayPhase.DAWN, 0.25f, false)
		val moon = params(DayPhase.NIGHT, 0.25f, false)
		assertEquals(0.31f, celestialXFraction(sun), 0.0001f)
		assertEquals(0.5f, celestialYFraction(sun, 360f, 780f), 0.0001f)
		assertEquals(0.72f, celestialXFraction(moon), 0.0001f)
		assertEquals(0.24f, celestialYFraction(moon, 360f, 780f), 0.0001f)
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
		assertEquals(celestialYFraction(dawnEnd, 360f, 780f), celestialYFraction(dayStart, 360f, 780f), 0.0001f)
		assertTrue(celestialXFraction(dayStart) < celestialXFraction(dayMiddle))
		assertTrue(celestialXFraction(dayMiddle) < celestialXFraction(dayEnd))
		assertEquals(celestialXFraction(dayEnd), celestialXFraction(duskStart), 0.0001f)
		assertEquals(celestialYFraction(dayEnd, 360f, 780f), celestialYFraction(duskStart, 360f, 780f), 0.0001f)
		assertTrue(celestialXFraction(duskStart) < celestialXFraction(duskEnd))
	}

	@Test
	fun sunPeaksAtTheSameHeightOnBothPathsWhenTheCoreFits() {
		for (enabled in listOf(false, true)) {
			val noon = params(DayPhase.DAY, 0.5f, enabled)
			assertEquals(0.26f, celestialYFraction(noon.copy(celestialProgress = 0f), 360f, 780f), 0.0001f)
			assertEquals(0.26f, celestialYFraction(noon.copy(celestialProgress = 1f), 360f, 780f), 0.0001f)
			assertEquals(0.12f, celestialYFraction(noon, 360f, 780f), 0.0001f)
			assertEquals(0.12f, celestialYFraction(noon, 780f, 360f), 0.0001f)
			assertEquals(0.12f, celestialYFraction(noon.copy(sunSizeScale = 2f), 360f, 780f), 0.0001f)
		}
	}

	@Test
	fun largeLandscapeSunKeepsRisingSmoothlyThroughTheClearanceZone() {
		for (enabled in listOf(false, true)) {
			val large = params(DayPhase.DAY, 0.5f, enabled).copy(sunSizeScale = 2f)
			fun heightAt(progress: Float) = celestialYFraction(large.copy(celestialProgress = progress), 780f, 360f)

			assertEquals(0.26f, heightAt(0f), 0.0001f)
			assertEquals(0.17f, heightAt(0.5f), 0.0001f)
			assertEquals(0.26f, heightAt(1f), 0.0001f)
			assertTrue(heightAt(0.4f) > heightAt(0.5f))
			assertEquals(heightAt(0.4f), heightAt(0.6f), 0.0001f)
		}
	}

	@Test
	fun moonRisesFromLeftAndSetsAtRightWithHighestPointInMiddle() {
		val rising = params(DayPhase.NIGHT, 0f)
		val overhead = params(DayPhase.NIGHT, 0.5f)
		val setting = params(DayPhase.NIGHT, 1f)
		assertTrue(celestialXFraction(rising) < celestialXFraction(overhead))
		assertTrue(celestialXFraction(overhead) < celestialXFraction(setting))
		assertEquals(celestialYFraction(rising, 360f, 780f), celestialYFraction(setting, 360f, 780f), 0.0001f)
		assertTrue(celestialYFraction(overhead, 360f, 780f) < celestialYFraction(rising, 360f, 780f))
	}
}
