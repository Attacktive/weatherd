package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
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
	@Test
	fun `bench visitor remains seated facing forward at 186 and 188 seconds`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val walker = LoneTreeWalker()
		for (time in listOf(186f, 188f)) {
			walker.update(params, time)
			assertTrue(walker.state.visible)
			assertTrue(walker.state.facingViewer)
			assertEquals(1f, walker.state.seated, 0f)
			assertEquals(674f, walker.state.refX, 0f)
			assertEquals(1830f, walker.state.refY, 0f)
		}
	}

	@Test
	fun `delayed swing artwork cannot change the scheduled destination`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val walker = LoneTreeWalker()
		walker.update(params, 100f, swingReady = false)
		assertTrue(walker.state.visible)
		assertEquals(WalkerDestination.SWING, walker.state.destination)

		walker.update(params, 182f, swingReady = false)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertFalse(walker.state.visible)

		walker.update(params, 182f, swingReady = true)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertTrue(walker.state.visible)
		assertEquals(630f, walker.state.refX, 0.01f)
	}

	@Test
	fun `dual visit activation at a nonzero clock starts with swing without resetting the phase`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val anchor = (null as WalkerTripAnchor?).forWeather(457.0, params.walkerPauseSeconds, true).withDualVisits(457.0, WalkerDestination.NONE)
		val shared = params.copy(walkerTrip = anchor)
		val walker = LoneTreeWalker()
		walker.update(shared, 639f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		val late = LoneTreeWalker()
		late.update(shared, 1096f)
		assertEquals(WalkerDestination.BENCH, late.state.destination)
	}

	@Test
	fun `dual activation during a pause starts the next visit on the swing`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val anchor = (null as WalkerTripAnchor?).forWeather(410.0, params.walkerPauseSeconds, true).withDualVisits(410.0, WalkerDestination.NONE)
		val walker = LoneTreeWalker()
		walker.update(params.copy(walkerTrip = anchor), 639f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(params.copy(walkerTrip = anchor), 1096f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
	}

	@Test
	fun `shortening an elapsed gap starts the next trip at the trail entrance`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, walkerPauseSeconds = 45)
		val walker = LoneTreeWalker()
		walker.update(params, 0f)
		val entrance = walker.state.refY
		walker.update(params, 430f)
		assertFalse(walker.state.visible)

		val trip = WalkerTripAnchor(45, true).forWeather(430.0, 15, true)
		val shorter = params.copy(walkerPauseSeconds = 15, walkerTrip = trip)
		walker.update(shorter, 430f)
		assertFalse(walker.state.visible)

		walker.update(shorter, 444f)
		assertTrue(walker.state.visible)
		assertEquals(entrance, walker.state.refY, 0.001f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
	}

	@Test
	fun `one way walkers agree with a fresh surface after changing the pause`() {
		for (scene in listOf(BackdropScene.VILLAGE, BackdropScene.LONE_TREE)) {
			val params = winterClear.copy(backdropScene = scene, walkerPauseSeconds = 45)
			val existing = LoneTreeWalker()
			existing.update(params, 640f)
			val shorter = params.copy(walkerPauseSeconds = 30)
			existing.update(shorter, 640f)
			existing.update(shorter, 765f)
			val fresh = LoneTreeWalker()
			fresh.update(shorter, 765f)
			assertTrue(existing.state.visible)
			assertTrue(fresh.state.visible)
			assertEquals(fresh.state.refY, existing.state.refY, 0.001f)
		}
	}

	@Test
	fun `shortening a winter gap never revives expired return tracks`() {
		val trip = WalkerTripAnchor(45, true)
		val params = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true, walkerPauseSeconds = 45, walkerTrip = trip)
		val walker = LoneTreeWalker()
		walker.update(params, 430f)
		assertEquals(0, walker.state.footprintCount)

		val shorter = params.copy(walkerPauseSeconds = 15, walkerTrip = trip.forWeather(430.0, 15, true))
		walker.update(shorter, 430f)
		assertEquals(0, walker.state.footprintCount)
	}

	@Test
	fun `changing a future gap cannot erase return tracks from the previous walk`() {
		val trip = WalkerTripAnchor(15, true)
		val params = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true, walkerPauseSeconds = 15, walkerTrip = trip)
		val walker = LoneTreeWalker()
		walker.update(params, 415f)
		val tracks = walker.state.footprintCount
		assertTrue(tracks > 2)

		val longer = params.copy(walkerPauseSeconds = 45, walkerTrip = trip.forWeather(415.0, 45, true))
		walker.update(longer, 415f)
		assertEquals(tracks, walker.state.footprintCount)
	}

	@Test
	fun `dual activation keeps an already committed bench before the first swing`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val anchor = (null as WalkerTripAnchor?).forWeather(182.0, params.walkerPauseSeconds, true).withDualVisits(182.0, WalkerDestination.BENCH)
		val walker = LoneTreeWalker()
		walker.update(params.copy(walkerTrip = anchor), 182f)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)

		walker.update(params.copy(walkerTrip = anchor), 639f)
		assertEquals(WalkerDestination.SWING, walker.state.destination)
	}

	@Test
	fun `isolated walkers agree at the same absolute time regardless of when they join`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val early = LoneTreeWalker()
		early.update(params, 0f)
		early.update(params, 639f)
		val late = LoneTreeWalker()
		late.update(params, 639f)
		assertEquals(WalkerDestination.BENCH, early.state.destination)
		assertEquals(early.state.destination, late.state.destination)
		assertEquals(early.state.refX, late.state.refX, 0f)
	}

	@Test
	fun `summer bench visit sits at the fixed bench and returns`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val walker = LoneTreeWalker()
		walker.update(params, 196f - INITIAL_WALK_PHASE_SECONDS)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(674f, walker.state.refX, 0.01f)
		assertEquals(1830f, walker.state.refY, 0.01f)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(params, 214f - INITIAL_WALK_PHASE_SECONDS)
		assertEquals(674f, walker.state.refX, 0.01f)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(params, 225f - INITIAL_WALK_PHASE_SECONDS)
		assertTrue(walker.state.facingViewer)
		assertTrue(walker.state.refX > 674f)
	}

	@Test
	fun `both visits alternate for late joining renderers`() {
		val params = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val anchor = (null as WalkerTripAnchor?).forWeather(0.0, params.walkerPauseSeconds, true)
		val shared = params.copy(walkerTrip = anchor)
		val first = LoneTreeWalker()
		first.update(shared, 196f - INITIAL_WALK_PHASE_SECONDS)
		assertEquals(WalkerDestination.SWING, first.state.destination)

		val secondTime = 196f - INITIAL_WALK_PHASE_SECONDS + 412f + params.walkerPauseSeconds
		first.update(shared, secondTime)
		val late = LoneTreeWalker()
		late.update(shared, secondTime)
		assertEquals(WalkerDestination.BENCH, first.state.destination)
		assertEquals(first.state.destination, late.state.destination)
		assertEquals(first.state.refX, late.state.refX, 0f)

		first.update(shared, secondTime + 412f + params.walkerPauseSeconds)
		assertEquals(WalkerDestination.SWING, first.state.destination)
	}

	@Test
	fun `rain after bench route divergence preserves the seated visit and pause`() {
		val dry = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true, walkerBenchVisitEnabled = true, walkerPauseSeconds = 15)
		val rain = dry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		val walker = LoneTreeWalker()
		walker.update(dry, 196f - INITIAL_WALK_PHASE_SECONDS)
		walker.update(rain, 197f - INITIAL_WALK_PHASE_SECONDS)
		assertEquals(WalkerDestination.BENCH, walker.state.destination)
		assertEquals(1f, walker.state.seated, 0f)

		walker.update(rain, 415f - INITIAL_WALK_PHASE_SECONDS)
		assertFalse(walker.state.visible)

		walker.update(rain, 428f - INITIAL_WALK_PHASE_SECONDS)
		assertTrue(walker.state.visible)

		walker.update(rain, 592f - INITIAL_WALK_PHASE_SECONDS)
		assertFalse(walker.state.visible)

		walker.update(rain, 603f - INITIAL_WALK_PHASE_SECONDS)
		assertTrue(walker.state.visible)
		assertEquals(WalkerDestination.NONE, walker.state.destination)
	}

	@Test
	fun `rain before divergence cancels bench visit without moving the walker`() {
		val dry = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val rain = dry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		val walker = LoneTreeWalker()
		val reference = LoneTreeWalker()
		walker.update(dry, 100f)
		walker.update(rain, 100.1f)
		reference.update(dry, 100.1f)
		assertEquals(reference.state.refX, walker.state.refX, 0.001f)
		assertEquals(reference.state.refY, walker.state.refY, 0.001f)

		walker.update(rain, 196f - INITIAL_WALK_PHASE_SECONDS)
		assertFalse(walker.state.visible)
	}

	@Test
	fun `shared weather rebase retains alternating destination for a late renderer`() {
		val dry = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		val initial = (null as WalkerTripAnchor?).forWeather(0.0, dry.walkerPauseSeconds, true)
		val seatedTime = 196f - INITIAL_WALK_PHASE_SECONDS + 412f + dry.walkerPauseSeconds
		val rainAnchor = initial.forWeather(seatedTime.toDouble(), dry.walkerPauseSeconds, false)
		val rain = dry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f), walkerTrip = rainAnchor)
		val late = LoneTreeWalker()
		late.update(rain, seatedTime + 1f)
		assertEquals(WalkerDestination.BENCH, late.state.destination)
		assertEquals(674f, late.state.refX, 0.01f)
		assertEquals(1f, late.state.seated, 0f)
	}

	@Test
	fun `bench visit requires summer and both bench switches`() {
		val summer = winterClear.copy(treeSeason = TreeSeason.SUMMER, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		for (params in listOf(summer.copy(treeSeason = TreeSeason.WINTER), summer.copy(woodenBenchEnabled = false), summer.copy(walkerBenchVisitEnabled = false))) {
			val walker = LoneTreeWalker()
			walker.update(params, 196f - INITIAL_WALK_PHASE_SECONDS)
			assertFalse(walker.state.visible)
		}
	}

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
	fun `visibility requires a supported backdrop and opt-in toggle`() {
		assertEquals(1f, loneTreeWalkerVisibility(winterClear), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(winterClear.copy(loneTreeWalkerEnabled = false)), 0.0001f)

		val village = winterClear.copy(backdropScene = BackdropScene.VILLAGE)
		assertEquals(1f, loneTreeWalkerVisibility(village), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(village.copy(thunder = true)), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(village.copy(loneTreeWalkerEnabled = false)), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(winterClear.copy(backdropScene = BackdropScene.NONE)), 0.0001f)
	}

	@Test
	fun `Village follows the lane left of the well and pauses instead of visiting a saved swing`() {
		val village = winterClear.copy(backdropScene = BackdropScene.VILLAGE, woodenSwingEnabled = true, walkerSwingVisitEnabled = true, walkerPauseSeconds = 45)
		val walker = LoneTreeWalker()
		val state = walker.state
		walker.update(village, 0f)
		assertTrue(state.visible)
		assertTrue(state.refX in 650f..690f)
		assertTrue(state.refY in 2020f..2090f)

		walker.update(village, 125f)
		assertTrue(state.visible)
		assertTrue(state.refX in 560f..590f)
		assertTrue(state.refY in 1815f..1850f)
		assertTrue(state.footprintCount > 0)

		for (index in 0 until state.footprintCount) {
			assertTrue(state.footprints[index].refX in 555f..605f)
		}

		walker.update(village, 180f)
		assertFalse(state.visible)

		walker.update(village, 205f)
		assertTrue(state.visible)
		assertTrue(state.refY > 2020f)
	}

	@Test
	fun `walker stays active in snow rain and night but shelters in sleet thunder and heavy fog`() {
		val snow = winterClear.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 0.6f, 0.6f))
		val rain = winterClear.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		val sleet = winterClear.copy(precipitation = Precipitation(PrecipitationKind.SLEET, 0.5f, 0.5f))
		val thunder = winterClear.copy(thunder = true)
		val lightFog = winterClear.copy(fogDensity = 0.5f)
		val heavyFog = winterClear.copy(fogDensity = 0.7f)
		val deepNight = winterClear.copy(dayPhase = DayPhase.NIGHT)
		val earlyDusk = winterClear.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.2f)

		assertEquals(1f, loneTreeWalkerVisibility(snow), 0.0001f)
		assertEquals(1f, loneTreeWalkerVisibility(rain), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(sleet), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(thunder), 0.0001f)
		assertTrue(loneTreeWalkerVisibility(lightFog) in 0.05f..0.95f)
		assertEquals(0f, loneTreeWalkerVisibility(heavyFog), 0.0001f)
		assertEquals(1f, loneTreeWalkerVisibility(deepNight), 0.0001f)
		assertEquals(0f, loneTreeWalkerVisibility(rain.copy(dayPhase = DayPhase.NIGHT, thunder = true)), 0.0001f)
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
		walker.update(winterClear, 205f)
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
		while (cycleTime <= 205f) {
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
	fun `reset clears track burial without changing the trip through the swing`() {
		val visit = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true)
		val snow = visit.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f), precipitationScale = 2f)
		val walker = LoneTreeWalker()
		walker.update(snow, 0f)
		walker.update(snow, 20f)
		walker.resetSnowfall()
		walker.update(snow, 40f)
		val fresh = LoneTreeWalker().apply { update(snow, 40f) }.state
		assertTrue(fresh.footprintCount > 20)
		assertEquals(fresh.footprintCount, walker.state.footprintCount)

		for (index in 0 until fresh.footprintCount) {
			assertEquals(fresh.footprints[index].alpha, walker.state.footprints[index].alpha, 0f)
		}

		walker.update(snow, 190f)
		walker.resetSnowfall()
		walker.update(visit.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f)), 191f)
		assertEquals(1f, walker.state.seated, 0.001f)
	}

	@Test
	fun `weaker snowfall cannot uncover buried tracks or darken fading prints`() {
		val walker = LoneTreeWalker()
		val snow = winterClear.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f), precipitationScale = 2f)
		walker.update(snow, 0f)
		walker.update(snow, 40f)
		val before = walker.state.footprintCount
		val fading = walker.state.footprints[before - 2].alpha
		assertTrue(before in 8..12)

		walker.update(snow.copy(precipitationScale = 0.1f), 40.05f)
		assertEquals(before, walker.state.footprintCount)
		assertTrue(walker.state.footprints[before - 2].alpha <= fading)

		walker.update(winterClear, 80f)
		assertTrue(walker.state.footprintCount > before)
	}

	@Test
	fun `fresh winter snow fills old prints faster without hiding new steps or changing Village`() {
		val snow = winterClear.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
		fun trail(params: SceneParams): LoneTreeWalkerState {
			val walker = LoneTreeWalker()
			walker.update(params, 0f)
			walker.update(params, 20f)

			return walker.state
		}

		val dry = trail(winterClear)
		val covered = trail(snow)
		assertTrue(covered.footprints[1].alpha > 0.9f)
		assertTrue(covered.footprints[10].alpha < dry.footprints[10].alpha * 0.8f)
		assertEquals(dry.footprints[10].alpha, trail(snow.copy(precipitationScale = 0f)).footprints[10].alpha, 0f)
		assertEquals(dry.footprints[10].alpha, trail(snow.copy(backdropScene = BackdropScene.VILLAGE)).footprints[10].alpha, 0f)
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

		val lateQuiet = WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS + 43f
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
	fun `only a dry or snowy visit with both switches on continues past the trunk`() {
		val visit = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true)
		val crossing = 176f - INITIAL_WALK_PHASE_SECONDS
		for (params in listOf(visit, visit.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 0.5f, 0.5f)))) {
			val walker = LoneTreeWalker()
			walker.update(params, crossing)
			assertTrue(walker.state.visible)
			assertTrue(walker.state.refX in 631f..710f)
		}

		for (params in listOf(visit.copy(woodenSwingEnabled = false), visit.copy(walkerSwingVisitEnabled = false), visit.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.4f, 0.5f)))) {
			val walker = LoneTreeWalker()
			walker.update(params, crossing)
			assertFalse(walker.state.visible)
		}
	}

	@Test
	fun `rain changes after multiple trips keep the current trail and tracks but change the next turn`() {
		val dry = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true)
		val rain = dry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		for ((before, after) in listOf(dry to rain, rain to dry)) {
			val walker = LoneTreeWalker()
			val reference = LoneTreeWalker()
			walker.update(before, 910f)
			reference.update(before, 910.125f)
			walker.update(after, 910.125f)
			assertEquals(reference.state.refX, walker.state.refX, 0.001f)
			assertEquals(reference.state.refY, walker.state.refY, 0.001f)
			assertEquals(reference.state.footprintCount, walker.state.footprintCount)

			for (index in 0 until reference.state.footprintCount) {
				assertEquals(reference.state.footprints[index].refY, walker.state.footprints[index].refY, 0.001f)
			}

			val start = if (before == dry) { 900f } else { 806f }
			walker.update(after, start + 176f)
			assertEquals(after == dry, walker.state.visible)
		}
	}

	@Test
	fun `rain cannot teleport a seated rider or resurrect a finished rainy trip`() {
		val dry = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true)
		val rain = dry.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		val rider = LoneTreeWalker()
		rider.update(dry, 1100f)
		rider.update(rain, 1101f)
		assertEquals(1f, rider.state.seated, 0f)

		rider.update(rain, 1356f)
		assertFalse(rider.state.visible)

		rider.update(rain, 1367f)
		assertTrue(rider.state.visible)

		rider.update(rain, 1533f)
		assertFalse(rider.state.visible)

		rider.update(dry, 1534f)
		assertFalse(rider.state.visible)

		rider.update(dry, 1572f)
		assertTrue(rider.state.visible)
	}

	@Test
	fun `seated walker stops making tracks then walks back facing the viewer`() {
		val visit = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true, walkerPauseSeconds = 15)
		val walker = LoneTreeWalker()
		fun at(seconds: Float) = walker.update(visit, seconds - INITIAL_WALK_PHASE_SECONDS)

		at(196f)
		assertEquals(1f, walker.state.seated, 0.001f)
		assertEquals(630f, walker.state.refX, 0.01f)
		assertTrue(walker.state.visible)
		assertFalse(walker.state.behindTree)

		at(214f)
		assertEquals(1f, walker.state.seated, 0.001f)
		assertTrue(walker.state.footprintCount > 0)
		assertTrue(walker.state.footprints[0].alpha < 0.3f)

		at(225f)
		assertEquals(0f, walker.state.seated, 0.001f)
		assertTrue(walker.state.refX > 630f)
		assertTrue(walker.state.facingViewer)

		at(390f)
		assertTrue(walker.state.refY > 1900f)
		assertTrue(walker.state.footprintCount > 0)

		for (index in 0 until walker.state.footprintCount) {
			assertTrue(walker.state.footprints[index].refY < walker.state.refY)
		}

		at(426f)
		assertFalse(walker.state.visible)
		assertTrue(walker.state.footprintCount > 0)

		at(427.1f)
		assertTrue("last return tracks must fade across the cycle boundary", walker.state.footprintCount > 0)
		assertFalse(walker.state.facingViewer)
	}

	@Test
	fun `tracks alternate on both sides of the diagonal crossing in each direction`() {
		val visit = winterClear.copy(woodenSwingEnabled = true, walkerSwingVisitEnabled = true)
		val walker = LoneTreeWalker()
		for (time in listOf(191f, 251f)) {
			walker.update(visit, time - INITIAL_WALK_PHASE_SECONDS)
			assertTrue(walker.state.footprintCount >= 27)

			var lastSide = 0f
			for (index in 0 until 27) {
				val print = walker.state.footprints[index]
				val side = print.refY - 1804f + (print.refX - 630f) * 15.2f / 90f
				assertTrue("track $index at $time should be clear of the centerline", abs(side) > 1f)

				if (index > 0) {
					assertTrue("two steps on the same side at $time", side * lastSide < 0f)
				}

				lastSide = side
			}
		}
	}

	@Test
	fun `pause only changes the gap after a walk`() {
		val walker = LoneTreeWalker()
		for (pause in listOf(15, 45, 300)) {
			val params = winterClear.copy(walkerPauseSeconds = pause)
			walker.update(params, 0f)
			val startY = walker.state.refY
			walker.update(params, 159f + pause - INITIAL_WALK_PHASE_SECONDS)
			assertFalse(walker.state.visible)

			walker.update(params, 160f + pause)
			assertTrue(walker.state.visible)
			assertEquals(startY, walker.state.refY, 0.001f)
		}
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
