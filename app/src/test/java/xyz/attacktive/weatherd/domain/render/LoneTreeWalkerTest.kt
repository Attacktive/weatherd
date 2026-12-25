package xyz.attacktive.weatherd.domain.render

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

class LoneTreeWalkerTest {
	private val winterClear = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0.1f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0.25f,
		backdropScene = BackdropScene.LONE_TREE,
		treeSeason = TreeSeason.WINTER,
		loneTreeWalkerEnabled = true
	)

	@Test
	fun `visibility requires Lone tree backdrop and opt-in toggle`() {
		assertEquals(1f, loneTreeWalkerVisibility(winterClear), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(winterClear.copy(loneTreeWalkerEnabled = false)), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(winterClear.copy(backdropScene = BackdropScene.VILLAGE)), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(winterClear.copy(backdropScene = BackdropScene.NONE)), 0.0001f)
	}

	@Test
	fun `walker stays active in snow and shelters during rain sleet thunder heavy fog and deep night`() {
		val snow = winterClear.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 0.6f, 0.6f))
		val rain = winterClear.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		val sleet = winterClear.copy(precipitation = Precipitation(PrecipitationKind.SLEET, 0.5f, 0.5f))
		val thunder = winterClear.copy(thunder = true)
		val lightFog = winterClear.copy(fogDensity = 0.5f)
		val heavyFog = winterClear.copy(fogDensity = 0.7f)
		val deepNight = winterClear.copy(dayPhase = DayPhase.NIGHT)
		val earlyDusk = winterClear.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.2f)

		assertEquals(1f, loneTreeWalkerVisibility(snow), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(rain), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(sleet), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(thunder), 0.0001f)
		assertTrue(loneTreeWalkerVisibility(lightFog) in 0.05f..0.95f)
		assertEquals(0f, loneTreeWalkerVisibility(heavyFog), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(deepNight), 0.0001f)
		assertTrue(loneTreeWalkerVisibility(earlyDusk) > 0.5f)
	}

	@Test
	fun `walker follows trail branches around the trunk disappears behind the tree and rests during quiet interval`() {
		val walker = LoneTreeWalker()
		walker.update(winterClear, 0f)
		val startY = walker.state.refY
		val startHeight = walker.state.heightArt
		assertTrue(walker.state.visible)
		assertFalse(walker.state.behindTree)
		assertTrue("expected scenic midground start (refY=$startY)", startY in 1940f..2080f)
		assertEquals(loneTreeTrailCenterX(startY), walker.state.refX, 0.001f)

		walker.update(winterClear, 20f)
		val midY = walker.state.refY
		val midHeight = walker.state.heightArt
		assertTrue(walker.state.visible)
		assertFalse(walker.state.behindTree)
		assertTrue("walker must move up toward the tree", midY < startY - 40f)
		assertTrue("perspective height must shrink with distance", midHeight < startHeight - 10f)
		assertEquals(loneTreeWalkerPathX(midY), walker.state.refX, 0.001f)

		// Passes right of the trunk when crossing root height, then slips behind the trunk to fade out.
		val rootX = loneTreeWalkerPathX(TREE_ROOT_Y)
		assertTrue("walker should clear the trunk right edge at root height (x=$rootX)", rootX > TREE_TRUNK_X + 12f)

		val behindTreeTime = WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS - 6f
		walker.update(winterClear, behindTreeTime)
		assertTrue(walker.state.visible)
		assertTrue(walker.state.behindTree)
		assertTrue("walker should tuck near trunk center behind the tree (x=${walker.state.refX})", walker.state.refX in (TREE_TRUNK_X - 2f)..(TREE_TRUNK_X + 10f))
		assertTrue("walker should begin fading behind the trunk (alpha=${walker.state.alpha})", walker.state.alpha in 0.01f..0.95f)

		// Quiet interval occurs after WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS.
		val quietTime = WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS + 10f
		walker.update(winterClear, quietTime)
		assertFalse(walker.state.visible)
		assertEquals(0f, walker.state.alpha, 0.0001f)

		// Next cycle restarts deterministically.
		walker.update(winterClear, WALKER_CYCLE_SECONDS)
		assertEquals(startY, walker.state.refY, 0.01f)
		assertEquals(startHeight, walker.state.heightArt, 0.01f)
	}

	@Test
	fun `screen speed slows monotonically with distance and stays calm approaching the tree`() {
		val walker = LoneTreeWalker()
		fun speedAtCycleTime(cycleTime: Float): Float {
			val baseTime = cycleTime - INITIAL_WALK_PHASE_SECONDS
			walker.update(winterClear, baseTime)
			val x0 = walker.state.refX
			val y0 = walker.state.refY
			walker.update(winterClear, baseTime + 0.5f)
			val dx = walker.state.refX - x0
			val dy = walker.state.refY - y0

			return hypot(dx, dy) / 0.5f
		}

		val foreground = speedAtCycleTime(2f)
		val midground = speedAtCycleTime(25f)
		val branching = speedAtCycleTime(75f)
		val approachingTree = speedAtCycleTime(120f)
		val behindTree = speedAtCycleTime(152f)

		assertTrue("expected midground ($midground) slower than foreground ($foreground)", midground < foreground * 0.5f)
		assertTrue("expected branching ($branching) slower than midground ($midground)", branching < midground * 0.5f)
		assertTrue("expected approaching tree ($approachingTree) slower than branching ($branching)", approachingTree < branching)
		assertTrue("expected behind tree ($behindTree) no faster than approaching tree ($approachingTree)", behindTree <= approachingTree)
		assertTrue("expected calm pace behind the tree ($behindTree art px/s)", behindTree < 1.2f)
	}

	@Test
	fun `footprints never cross the painted meadow horizon at any point in the cycle`() {
		val walker = LoneTreeWalker()
		var checked = 0
		var cycleTime = 0f
		while (cycleTime <= WALKER_CYCLE_SECONDS) {
			walker.update(winterClear, cycleTime - INITIAL_WALK_PHASE_SECONDS)
			for (index in 0 until walker.state.footprintCount) {
				val print = walker.state.footprints[index]
				val topEdgeY = print.refY - loneTreeFootprintMaxRadiusArt(print.depthZ)
				val ridgeY = loneTreeTrailHorizonY(print.refX)
				assertTrue("footprint at (${print.refX}, ${print.refY}) crossed ridge $ridgeY at cycleTime=$cycleTime", topEdgeY > ridgeY)

				checked++
			}

			cycleTime += 1f
		}

		assertTrue("expected footprints across the winter walk cycle", checked > 500)
	}

	@Test
	fun `snow footprints trail alternatingly behind the walker in winter or snowfall and stay absent in dry warm seasons`() {
		val walker = LoneTreeWalker()
		walker.update(winterClear, 0f)
		assertTrue("winter trail should have visible footprints", walker.state.footprintCount >= 6)

		var previousAlpha = 2f
		for (index in 0 until walker.state.footprintCount) {
			val print = walker.state.footprints[index]
			assertTrue("footprints must stay behind the walker", print.refY >= walker.state.refY - 0.1f)
			if (index >= 1) {
				assertTrue("older footprints must fade smoothly", print.alpha <= previousAlpha + 0.08f)

				previousAlpha = print.alpha
			}
		}

		// Footprints persist briefly after disappearing behind the tree and vanish completely by the end of the quiet interval.
		val justAfterExit = WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS + 2f
		walker.update(winterClear, justAfterExit)
		assertFalse(walker.state.visible)
		assertTrue(walker.state.footprintCount > 0)

		val lateQuiet = WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS + WALKER_QUIET_INTERVAL_SECONDS - 2f
		walker.update(winterClear, lateQuiet)
		assertEquals(0, walker.state.footprintCount)

		// Dry spring/summer/autumn leave no footprints; snowfall in autumn does.
		for (season in listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN)) {
			walker.update(winterClear.copy(treeSeason = season), 0f)
			assertEquals(season.name, 0, walker.state.footprintCount)
		}

		walker.update(winterClear.copy(treeSeason = TreeSeason.AUTUMN, precipitation = Precipitation(PrecipitationKind.SNOW, 0.5f, 0.5f)), 0f)
		assertTrue(walker.state.footprintCount >= 6)
	}

	@Test
	fun `non-finite time safely resolves to deterministic initial pose`() {
		val walker = LoneTreeWalker()
		walker.update(winterClear, Float.NaN)
		val nanY = walker.state.refY
		walker.update(winterClear, 0f)
		assertEquals(walker.state.refY, nanY, 0.001f)
	}
}
