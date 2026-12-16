package xyz.attacktive.weatherd.domain.render

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

class LoneTreeBirdsTest {
	private val fairDay = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0.1f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0.2f,
		backdropScene = BackdropScene.LONE_TREE,
		birdFlockSize = BirdFlockSize.SMALL
	)

	@Test
	fun birdsLandOnTheExtendedLeftBranchesWithTheSwingEnabled() {
		val birds = LoneTreeBirds()
		val params = fairDay.copy(woodenSwingEnabled = true)
		val leftPerches = mutableSetOf<Float>()
		for (second in 0..1200) {
			birds.update(params, second.toFloat())
			for (visitor in birds.visitors) {
				if (visitor.perched && visitor.x < 235f) {
					leftPerches.add(visitor.x)
				}
			}
		}

		assertEquals(setOf(154f, 151f), leftPerches)
	}

	@Test
	fun disabledWeatherNightAndThunderSuppressTreeBirds() {
		assertTrue(showsLoneTreeBirds(fairDay))
		assertTrue(showsLoneTreeBirds(fairDay.copy(dayPhase = DayPhase.DAWN)))
		assertTrue(showsLoneTreeBirds(fairDay.copy(dayPhase = DayPhase.DUSK)))

		val suppressed = listOf(
			fairDay.copy(birdFlockSize = BirdFlockSize.OFF),
			fairDay.copy(dayPhase = DayPhase.NIGHT),
			fairDay.copy(precipitation = Precipitation(PrecipitationKind.RAIN, severity = 0.5f, observed = 0.5f)),
			fairDay.copy(fogDensity = 0.2f),
			fairDay.copy(thunder = true),
			fairDay.copy(cloudiness = 0.6f)
		)

		val birds = LoneTreeBirds()
		for (params in suppressed) {
			assertFalse(showsLoneTreeBirds(params))

			for (second in 0..48) {
				birds.update(params, second.toFloat())
				assertTrue(birds.visitors.all { it.opacity == 0f })
			}
		}
	}

	@Test
	fun birdAppearanceIntervalDoesNotAlterTreeLocalCadence() {
		val natural = LoneTreeBirds()
		val slowInterval = LoneTreeBirds()
		val naturalParams = fairDay.copy(birdAppearanceInterval = BirdAppearanceInterval.NATURAL)
		val tenMinutesParams = fairDay.copy(birdAppearanceInterval = BirdAppearanceInterval.MINUTES_10)

		for (tick in 0..288) {
			val time = tick * 0.5f
			natural.update(naturalParams, time)
			slowInterval.update(tenMinutesParams, time)
			for (index in natural.visitors.indices) {
				val first = natural.visitors[index]
				val second = slowInterval.visitors[index]
				assertEquals(first.opacity, second.opacity, 0f)
				assertEquals(first.x, second.x, 0f)
				assertEquals(first.y, second.y, 0f)
				assertEquals(first.perched, second.perched)
				assertEquals(first.perchIndex, second.perchIndex)
			}
		}
	}

	@Test
	fun visitorCountsStayRestrainedAndShareNoPerch() {
		fun measure(size: BirdFlockSize, maxAllowed: Int): Int {
			val birds = LoneTreeBirds()
			val params = fairDay.copy(birdFlockSize = size)
			var activeSamples = 0
			for (tick in 0 until 2304) {
				birds.update(params, tick * 0.5f)
				val visible = birds.visitors.count { it.opacity > 0f }
				assertTrue("$size drew $visible birds (max $maxAllowed)", visible <= maxAllowed)

				val perchedIndices = birds.visitors.filter { it.opacity > 0f && it.perched }.map { it.perchIndex }
				assertEquals("perched birds must occupy distinct branches", perchedIndices.size, perchedIndices.toSet().size)
				assertTrue(perchedIndices.all { it in loneTreeBirdPerches.indices })

				activeSamples += visible
			}

			return activeSamples
		}

		val smallActivity = measure(BirdFlockSize.SMALL, maxAllowed = 2)
		val mediumActivity = measure(BirdFlockSize.MEDIUM, maxAllowed = 2)
		val largeActivity = measure(BirdFlockSize.LARGE, maxAllowed = 3)
		assertTrue(smallActivity > 0)
		assertTrue(mediumActivity >= smallActivity)
		assertTrue(largeActivity > smallActivity)
	}

	@Test
	fun perchingVisitApproachesRestsOnExactBranchAndDepartsSmoothly() {
		val birds = LoneTreeBirds()
		birds.update(fairDay, 0f)
		assertTrue("initial quiet lead-in keeps t=0 clear", birds.visitors.all { it.opacity == 0f })

		var sawApproach = false
		var perchedTicks = 0
		var sawDeparture = false
		var previousActive = false
		var previousX = 0f
		var previousY = 0f

		for (tick in 0..480) {
			val time = tick * 0.1f
			birds.update(fairDay, time)
			val visitor = birds.visitors[0]
			if (visitor.opacity > 0f) {
				assertEquals("bird stays opaque while flying and perched", 1f, visitor.opacity, 0f)

				if (previousActive) {
					val step = hypot(visitor.x - previousX, visitor.y - previousY)
					assertTrue("unexpected jump of $step at t=$time", step < 35f)
				}

				if (visitor.perched) {
					val perch = loneTreeBirdPerches[visitor.perchIndex]
					assertEquals(perch.footX, visitor.x, 0f)
					assertEquals(perch.footY, visitor.y, 0f)

					perchedTicks++
				} else if (perchedTicks == 0) {
					sawApproach = true
				} else {
					sawDeparture = true
				}

				previousActive = true
				previousX = visitor.x
				previousY = visitor.y
			} else {
				previousActive = false
			}
		}

		assertTrue("expected approach phase", sawApproach)
		assertTrue("expected perched stay >= 6s (ticks=$perchedTicks)", perchedTicks >= 60)
		assertTrue("expected departure phase", sawDeparture)

		birds.update(fairDay, LONE_TREE_BIRD_SLOT_SECONDS - 0.1f)
		assertEquals(0f, birds.visitors[0].opacity, 0f)
	}

	@Test
	fun flightsEnterAndExitBeyondWideViewportEdgesWithoutFadingMidSky() {
		val leftEdge = -820f
		val rightEdge = 1290f
		val birds = LoneTreeBirds()
		var firstX = Float.NaN
		var lastX = Float.NaN
		var activeTicks = 0

		for (tick in 0..960) {
			val time = tick * 0.05f
			birds.update(fairDay, time, leftEdge = leftEdge, rightEdge = rightEdge)
			val visitor = birds.visitors[0]
			if (visitor.opacity > 0f) {
				assertEquals(1f, visitor.opacity, 0f)

				if (firstX.isNaN()) {
					firstX = visitor.x
				}

				lastX = visitor.x
				activeTicks++
			}
		}

		val enteredLeft = firstX <= leftEdge + 20f
		val enteredRight = firstX >= rightEdge - 20f
		val exitedOpposite = if (enteredLeft) { lastX >= rightEdge - 20f } else { lastX <= leftEdge + 20f }
		assertTrue(activeTicks > 0)
		assertTrue("bird must enter beyond the viewport edge (firstX=$firstX)", enteredLeft || enteredRight)
		assertTrue("bird must exit beyond the opposite viewport edge (firstX=$firstX, lastX=$lastX)", exitedOpposite)
	}

	@Test
	fun flyPastsTravelInBothDirectionsAcrossSlots() {
		val large = fairDay.copy(birdFlockSize = BirdFlockSize.LARGE)
		var sawLeftToRight = false
		var sawRightToLeft = false
		for (slot in 0 until 48) {
			val direction = flyPastDirectionsInSlot(large, slot)
			sawLeftToRight = sawLeftToRight || (direction and 1) != 0
			sawRightToLeft = sawRightToLeft || (direction and 2) != 0
		}

		assertTrue("expected at least one left-to-right fly-past", sawLeftToRight)
		assertTrue("expected at least one right-to-left fly-past", sawRightToLeft)
	}

	@Test
	fun samplingIsPureFunctionOfTimeAndHandlesNegativeOrNonFiniteTime() {
		val birds = LoneTreeBirds()
		for (invalid in listOf(-1f, -48f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
			birds.update(fairDay, invalid)
			assertTrue(birds.visitors.all { it.opacity == 0f })
		}

		birds.update(fairDay, 16f)
		val firstX = birds.visitors[0].x
		val firstY = birds.visitors[0].y
		val firstOpacity = birds.visitors[0].opacity

		birds.update(fairDay, 120f)
		birds.update(fairDay, 16f)
		assertEquals(firstOpacity, birds.visitors[0].opacity, 0f)
		assertEquals(firstX, birds.visitors[0].x, 0f)
		assertEquals(firstY, birds.visitors[0].y, 0f)
	}

	private fun flyPastDirectionsInSlot(params: SceneParams, slot: Int): Int {
		var mask = 0
		for (index in 0 until 3) {
			val direction = classifyFlyPastDirection(params, slot, index)
			if (direction > 0f) {
				mask = mask or 1
			} else if (direction < 0f) {
				mask = mask or 2
			}
		}

		return mask
	}

	private fun classifyFlyPastDirection(params: SceneParams, slot: Int, visitorIndex: Int): Float {
		val birds = LoneTreeBirds()
		val slotStart = slot * LONE_TREE_BIRD_SLOT_SECONDS
		var firstX = Float.NaN
		var lastX = Float.NaN
		var facing = 0f
		for (second in 4..26) {
			birds.update(params, slotStart + second)
			val visitor = birds.visitors[visitorIndex]
			if (visitor.perched) {
				return 0f
			}

			if (visitor.opacity > 0f) {
				if (firstX.isNaN()) {
					firstX = visitor.x
					facing = visitor.facing
				}

				lastX = visitor.x
			}
		}

		return verifiedFlyPastDirection(firstX, lastX, facing)
	}

	private fun verifiedFlyPastDirection(firstX: Float, lastX: Float, facing: Float): Float {
		if (firstX.isNaN()) {
			return 0f
		}

		if (facing > 0f) {
			assertTrue("left-to-right fly-past must advance rightward ($firstX -> $lastX)", lastX > firstX)
		} else {
			assertTrue("right-to-left fly-past must advance leftward ($firstX -> $lastX)", lastX < firstX)
		}

		return facing
	}
}
