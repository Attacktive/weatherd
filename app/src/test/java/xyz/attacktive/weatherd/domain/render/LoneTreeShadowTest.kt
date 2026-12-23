package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunStyle

class LoneTreeShadowTest {
	private val noon = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, celestialProgress = 0.5f, celestialPath = CelestialPath.ARC)

	private fun project(params: SceneParams, transmission: Float = 1f) = LoneTreeShadow().apply {
		update(params, 360f, 780f, transmission, params.shadowSourceX(360f))
	}

	@Test
	fun lowSunLengthensTheShadowAndNoonCrossesSmoothly() {
		val morning = project(noon.copy(dayPhase = DayPhase.DAWN))
		val evening = project(noon.copy(dayPhase = DayPhase.DUSK))
		val center = project(noon)
		assertTrue(morning.horizontal > 0f && evening.horizontal < 0f)
		assertTrue(morning.depth > center.depth && evening.depth > center.depth)
		assertEquals(0f, center.horizontal, 0.0001f)
		assertTrue(project(noon.copy(celestialProgress = 0.4999f)).horizontal in 0f..0.001f)
		assertTrue(project(noon.copy(celestialProgress = 0.5001f)).horizontal in -0.001f..0f)
	}

	@Test
	fun adjoiningPhasesAgreeOnProjectionAndStrength() {
		for (style in listOf(SunStyle.CLASSIC, SunStyle.EDGE_RAYS)) {
			for ((first, second) in listOf(DayPhase.DAWN to DayPhase.DAY, DayPhase.DAY to DayPhase.DUSK)) {
				val end = project(noon.copy(dayPhase = first, celestialProgress = 1f, sunStyle = style))
				val start = project(noon.copy(dayPhase = second, celestialProgress = 0f, sunStyle = style))
				assertEquals(end.horizontal, start.horizontal, 0.0001f)
				assertEquals(end.depth, start.depth, 0.0001f)
				assertEquals(end.opacity, start.opacity, 0.0001f)
			}
		}
	}

	@Test
	fun edgeRaysFollowTheirViewportSourceInsteadOfTheFixedDisc() {
		val fixed = noon.copy(celestialPath = CelestialPath.FIXED, sunHorizontalPosition = 1f)
		val rays = fixed.copy(sunStyle = SunStyle.EDGE_RAYS, edgeRayPhaseProgress = 0f)
		assertTrue(project(fixed).horizontal < 0f)
		assertTrue(project(rays, 0f).horizontal > 0f)
		assertTrue(project(rays, 0f).opacity > 0f)

		val scrolled = LoneTreeShadow()
		scrolled.update(rays, 1080f, 780f, 1f, rays.shadowSourceX(360f, 720f, 1080f))
		assertTrue(scrolled.horizontal < 0f)
	}

	@Test
	fun stationaryDuskRaysFadeWithoutMovingTheShadow() {
		val dusk = noon.copy(sunStyle = SunStyle.EDGE_RAYS, dayPhase = DayPhase.DUSK)
		val early = project(dusk.copy(celestialProgress = 0.625f))
		val late = project(dusk.copy(celestialProgress = 0.75f))
		assertEquals(early.horizontal, late.horizontal, 0.0001f)
		assertEquals(early.depth, late.depth, 0.0001f)
		assertTrue(early.opacity > late.opacity && late.opacity > 0f)
	}

	@Test
	fun projectedCrownStaysInTheFieldThroughoutTheDay() {
		for (params in listOf(noon, noon.copy(sunStyle = SunStyle.EDGE_RAYS), noon.copy(celestialPath = CelestialPath.FIXED, sunHorizontalPosition = 0f), noon.copy(celestialPath = CelestialPath.FIXED, sunHorizontalPosition = 1f))) {
			var previous: LoneTreeShadow? = null
			for (phase in listOf(DayPhase.DAWN, DayPhase.DAY, DayPhase.DUSK)) {
				for (step in 0..1000) {
					val shadow = project(params.copy(dayPhase = phase, celestialProgress = step / 1000f))
					if (shadow.opacity == 0f) {
						continue
					}

					// The crown's opaque pixels fit within 185 units of center and 290 above the root in a 1440-wide field.
					assertTrue(kotlin.math.abs(shadow.horizontal) * 290f + 185f < 720f)
					assertTrue(shadow.depth > 0f && shadow.depth * 290f < 756f)

					previous?.let {
						assertEquals(it.horizontal, shadow.horizontal, 0.01f)
						assertEquals(it.depth, shadow.depth, 0.01f)
						assertEquals(it.opacity, shadow.opacity, 0.01f)
					}

					previous = shadow
				}
			}
		}
	}

	@Test
	fun onlyDirectSunCastsAShadow() {
		val full = project(noon).opacity
		assertTrue(full > 0f)
		assertEquals(full / 4f, project(noon.copy(sunOpacity = 0.5f), 0.5f).opacity, 0.0001f)
		assertEquals(0f, project(noon, 0f).opacity, 0f)

		for (dark in listOf(noon.copy(dayPhase = DayPhase.NIGHT), noon.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0f), noon.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f), noon.copy(cloudiness = 1f), noon.copy(fogDensity = 0.4f), noon.copy(thunder = true), noon.copy(sunVisible = false))) {
			assertEquals(0f, project(dark).opacity, 0f)
		}
	}
}
