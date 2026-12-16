package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.TreeSeason

class LoneTreeFoliageTest {
	@Test
	fun autumnHasMoreFlightsThanSpringAndSummerWithoutCrowdingTheTree() {
		fun activity(season: TreeSeason): Int {
			val foliage = LoneTreeFoliage()

			return (0 until 600).sumOf { tick ->
				foliage.update(season, tick * 0.2f, 0f)
				val visible = foliage.flights.count { it.opacity > 0f }
				assertTrue(visible <= 4)

				visible
			}
		}

		val summer = activity(TreeSeason.SUMMER)
		val spring = activity(TreeSeason.SPRING)
		assertEquals(0, activity(TreeSeason.WINTER))
		assertTrue(summer > 0 && summer < spring && spring < activity(TreeSeason.AUTUMN))
	}

	@Test
	fun windChangesAffectNewFlightsWithoutMovingSettledLeaves() {
		val foliage = LoneTreeFoliage()
		val steady = LoneTreeFoliage()
		foliage.update(TreeSeason.AUTUMN, 0f, 0f)
		val airborne = requireNotNull(foliage.flights.find { it.opacity > 0f })
		val initialX = airborne.x
		foliage.update(TreeSeason.AUTUMN, 0f, 1f)
		assertEquals(initialX, airborne.x, 0f)

		foliage.update(TreeSeason.AUTUMN, 12f, 1f)
		steady.update(TreeSeason.AUTUMN, 12f, 0f)
		assertTrue(foliage.flights.indices.any { foliage.flights[it].opacity > 0f && foliage.flights[it].x > steady.flights[it].x })
	}

	@Test
	fun flightsFadeAtBothEndsAndWindCarriesThemFartherWithoutChangingTheirOrigins() {
		val calm = LoneTreeFoliage()
		val windy = LoneTreeFoliage()
		var landings = 0
		calm.update(TreeSeason.AUTUMN, 0f, 0f)
		for (tick in 1..1800) {
			val time = tick / 30f
			windy.update(TreeSeason.AUTUMN, time, 1f)
			for ((index, leaf) in calm.flights.withIndex()) {
				val gust = windy.flights[index]
				assertTrue(abs(leaf.opacity - gust.opacity) < 0.1f)

				if (leaf.opacity > 0f && gust.opacity == 0f) {
					assertTrue(leaf.y > 325f)

					landings++
				}
			}

			calm.update(TreeSeason.AUTUMN, time, 0f)
			for ((index, leaf) in calm.flights.withIndex()) {
				if (leaf.opacity > 0f) {
					assertWindDrift(leaf, windy.flights[index])
				}
			}
		}

		assertTrue(landings > 5)
	}

	private fun assertWindDrift(leaf: LoneTreeFoliage.Flight, windy: LoneTreeFoliage.Flight) {
		val drift = windy.x - leaf.x
		if (leaf.y > 325f) {
			assertTrue(drift > 60f)
		} else if (leaf.opacity < 0.1f) {
			assertTrue(abs(drift) < 5f)
		}
	}
}
