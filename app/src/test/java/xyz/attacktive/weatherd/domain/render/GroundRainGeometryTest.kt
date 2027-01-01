package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

class GroundRainGeometryTest {
	private val loneTreeDry = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0.7f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0.3f,
		backdropScene = BackdropScene.LONE_TREE
	)

	@Test
	fun wetPathStrengthActivatesOnlyForRainOnLoneTreeAndVillageAndScalesWithIntensity() {
		val drizzle = loneTreeDry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.25f, 0.35f))
		val heavy = loneTreeDry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.9f, 0.9f))
		val snow = loneTreeDry.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 0.9f, 0.9f))
		val sleet = loneTreeDry.copy(precipitation = Precipitation(PrecipitationKind.SLEET, 0.9f, 0.9f))

		assertEquals(0f, wetPathStrength(loneTreeDry), 0f)
		assertEquals(0f, wetPathStrength(snow), 0f)
		assertEquals(0f, wetPathStrength(sleet), 0f)
		assertEquals(0f, wetPathStrength(heavy.copy(precipitationScale = 0f)), 0f)

		for (scene in listOf(BackdropScene.TREESCAPE, BackdropScene.ROLLING_HILLS, BackdropScene.LAKE, BackdropScene.NONE)) {
			assertEquals(0f, wetPathStrength(heavy.copy(backdropScene = scene)), 0f)
		}

		val drizzleStrength = wetPathStrength(drizzle)
		val heavyStrength = wetPathStrength(heavy)
		val villageHeavy = wetPathStrength(heavy.copy(backdropScene = BackdropScene.VILLAGE))
		val boostedStrength = wetPathStrength(heavy.copy(precipitationScale = 2f))
		assertTrue("drizzle should dampen the path", drizzleStrength > 0f)
		assertTrue("heavier rain should deepen wet path sheen", heavyStrength > drizzleStrength)
		assertEquals("Village should match Lone tree wet path strength", heavyStrength, villageHeavy, 0f)
		assertTrue("precipitation scale should boost sheen within cap", boostedStrength >= heavyStrength && boostedStrength <= 1.2f)
	}

	@Test
	fun meadowScreenYTracksVerticalOffsetAndKeepsBottomAnchoredWhenLifted() {
		val height = 1280f
		assertEquals(1920f * height / 2560f, loneTreeMeadowScreenY(1920f, height, 0f), 0.01f)
		assertEquals(1920f * height / 2560f + height * 0.1f, loneTreeMeadowScreenY(1920f, height, -0.1f), 0.01f)
		assertEquals(1920f * height / 2560f - height * 0.15f, loneTreeMeadowScreenY(1920f, height, 0.15f), 0.01f)
		assertEquals(height, loneTreeMeadowScreenY(2560f, height, 0.15f), 0.01f)
		assertEquals(1093.33f, loneTreeMeadowScreenY(2400f, height, 0.15f), 0.05f)
		assertEquals(620f - 81f, groundScreenY(620f, 356f, 1201f, 540f, 0.15f), 0.01f)
	}

	@Test
	fun dirtPathHitTestsMatchTrailCentersAndRejectGrassFlanks() {
		val meadowLeft = 100f
		val meadowWidth = 720f
		val refY = 2280f
		val loneCenterX = meadowLeft + loneTreeTrailCenterX(refY) / 1440f * meadowWidth
		val villageCenterX = meadowLeft + villageLaneCenterX(refY) / 1440f * meadowWidth

		assertTrue(isOnLoneTreeDirtPath(loneCenterX, refY, meadowLeft, meadowWidth))
		assertFalse(isOnLoneTreeDirtPath(meadowLeft + 20f, refY, meadowLeft, meadowWidth))
		assertFalse(isOnLoneTreeDirtPath(meadowLeft + meadowWidth - 20f, refY, meadowLeft, meadowWidth))
		assertFalse(isOnLoneTreeDirtPath(loneCenterX, 1750f, meadowLeft, meadowWidth))
		assertFalse(isOnLoneTreeDirtPath(10f, refY, meadowLeft, meadowWidth))

		assertTrue(isOnVillageDirtPath(villageCenterX, refY, meadowLeft, meadowWidth))
		assertFalse(isOnVillageDirtPath(meadowLeft + 20f, refY, meadowLeft, meadowWidth))
		assertFalse(isOnVillageDirtPath(meadowLeft + meadowWidth - 20f, refY, meadowLeft, meadowWidth))
		assertFalse(isOnVillageDirtPath(villageCenterX, 1790f, meadowLeft, meadowWidth))
		assertFalse(isOnVillageDirtPath(10f, refY, meadowLeft, meadowWidth))
	}

	@Test
	fun villageWetLaneStartsStrictlyBelowFrontFencesAndWell() {
		val startCenter = villageLaneCenterX(VILLAGE_WET_LANE_START_ART)
		val startHalfWidth = villageLaneHalfWidth(VILLAGE_WET_LANE_START_ART)

		assertTrue("wet lane must begin below the lowest fence post (y=1920)", VILLAGE_WET_LANE_START_ART > 1920f)
		assertTrue("wet lane left edge must stay clear of the left fence end (x=618)", startCenter - startHalfWidth * 1.22f > 618f)
		assertTrue("wet lane right edge must stay clear of the right fence start (x=796)", startCenter + startHalfWidth * 1.22f < 796f)
	}

	@Test
	fun rollingHillsGrassSlopeDescendsAcrossTheForegroundAndStaysBelowTreeTrunks() {
		val left = rollingHillsGrassTopV(0f)
		val mid = rollingHillsGrassTopV(0.5f)
		val right = rollingHillsGrassTopV(1f)

		assertTrue("left grass crest must sit below the left olive trunk", left >= 0.68f)
		assertTrue("right grass crest must sit below the right olive trunk", right >= 0.85f && right < 0.95f)
		assertTrue("grass crest should slope downward from left to right", left < mid && mid < right)
	}

	@Test
	fun rainPhasesStayDistributedAcrossTheCycleForSmallPrefixes() {
		val cycle = 1.45f
		for (count in listOf(4, 8, 16)) {
			val phases = (0 until count).map { groundRainPhase(it, cycle, 0.17f) }.sorted()
			var maxGap = cycle - phases.last() + phases.first()
			for (index in 1 until phases.size) {
				maxGap = maxOf(maxGap, phases[index] - phases[index - 1])
			}

			assertTrue("phases for count=$count clustered with maxGap=$maxGap", maxGap < cycle * 0.45f)
		}
	}

	@Test
	fun rainWrapPadCoversMaximumScaledStreakAndForegroundDropExtent() {
		for (scale in listOf(0.65f, 1f, 2f, 3f)) {
			for (stretch in listOf(0.72f, 1f, 1.3f)) {
				val pad = rainWrapPad(scale, scale, stretch)
				val maxNear = SceneRenderer.MAX_NEAR_RAIN_LENGTH * stretch * scale
				val maxClose = SceneRenderer.MAX_CLOSE_RAIN_LENGTH * stretch * scale + SceneRenderer.MAX_CLOSE_RAIN_WIDTH * scale * 0.5f
				assertTrue("wrapPad=$pad must exceed near=$maxNear at scale=$scale stretch=$stretch", pad > maxNear)
				assertTrue("wrapPad=$pad must exceed close=$maxClose at scale=$scale stretch=$stretch", pad > maxClose)
			}
		}
	}
}
