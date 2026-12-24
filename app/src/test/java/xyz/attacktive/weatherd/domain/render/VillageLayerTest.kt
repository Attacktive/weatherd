package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

class VillageLayerTest {
	private val base = SceneParams(
		dayPhase = DayPhase.NIGHT,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		backdropScene = BackdropScene.VILLAGE
	)

	@Test
	fun `window lights stay off during the day and reach full strength at clear night`() {
		assertEquals(0f, villageWindowGlowStrength(base.copy(dayPhase = DayPhase.DAY)), 0.0001f)
		assertEquals(1f, villageWindowGlowStrength(base.copy(dayPhase = DayPhase.NIGHT)), 0.0001f)
	}

	@Test
	fun `window lights transition continuously across every twilight boundary`() {
		assertEquals(0f, villageWindowGlowStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0f)), 0.0001f)
		assertEquals(1f, villageWindowGlowStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f)), 0.0001f)
		assertEquals(1f, villageWindowGlowStrength(base.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0f)), 0.0001f)
		assertEquals(0f, villageWindowGlowStrength(base.copy(dayPhase = DayPhase.DAWN, celestialProgress = 1f)), 0.0001f)

		val midDusk = villageWindowGlowStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.5f))
		assertTrue("mid-dusk glow should be visible ($midDusk)", midDusk > 0.1f && midDusk < 1f)
	}

	@Test
	fun `window lights attenuate with night brightness and fog`() {
		val full = villageWindowGlowStrength(base)
		val dimmed = villageWindowGlowStrength(base.copy(nightBrightnessScale = 0.5f))
		val dark = villageWindowGlowStrength(base.copy(nightBrightnessScale = 0f))
		val misty = villageWindowGlowStrength(base.copy(fogDensity = 0.5f))
		val denseFog = villageWindowGlowStrength(base.copy(fogDensity = 1f))

		assertTrue(dimmed < full)
		assertEquals(0f, dark, 0.0001f)
		assertTrue(misty < full)
		assertEquals(0f, denseFog, 0.0001f)
	}

	@Test
	fun `window anchors stay inside the artwork bounds`() {
		assertTrue(villageWindows.isNotEmpty())
		for (window in villageWindows) {
			assertTrue(window.centerX in 0f..1f)
			assertTrue(window.centerY in 0f..1f)
			assertTrue(window.radius > 0f)
			assertTrue(window.weight in 0f..1f)
		}
	}

	@Test
	fun `chimney smoke scales by season stays active in snow and suppresses in rain or storms`() {
		val clearDay = base.copy(dayPhase = DayPhase.DAY)
		val winter = villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.WINTER))
		val autumn = villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.AUTUMN))
		val spring = villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.SPRING))
		val summer = villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.SUMMER))

		assertEquals(1f, winter, 0.0001f)
		assertTrue(winter > autumn && autumn > spring && spring > summer && summer > 0f)

		val snowy = villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.SNOW, 0.6f, 0.5f)))
		assertTrue("snowfall should retain cozy chimney smoke ($snowy)", snowy > 0.5f && snowy < winter)

		assertEquals(0f, villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.RAIN, 0.4f, 0.4f))), 0.0001f)
		assertEquals(0f, villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.SLEET, 0.4f, 0.4f))), 0.0001f)
		assertEquals(0f, villageChimneySmokeStrength(clearDay.copy(treeSeason = TreeSeason.WINTER, thunder = true)), 0.0001f)
	}

	@Test
	fun `chimney smoke transitions continuously across twilight and attenuates with fog wind and dark night`() {
		val winterDay = villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.DAY, treeSeason = TreeSeason.WINTER))
		val winterNight = villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.NIGHT, treeSeason = TreeSeason.WINTER))

		assertEquals(winterDay, villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0f, treeSeason = TreeSeason.WINTER)), 0.0001f)
		assertEquals(winterNight, villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f, treeSeason = TreeSeason.WINTER)), 0.0001f)
		assertEquals(winterNight, villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0f, treeSeason = TreeSeason.WINTER)), 0.0001f)
		assertEquals(winterDay, villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.DAWN, celestialProgress = 1f, treeSeason = TreeSeason.WINTER)), 0.0001f)

		assertEquals(0f, villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.NIGHT, treeSeason = TreeSeason.WINTER, nightBrightnessScale = 0f)), 0.0001f)
		assertEquals(0f, villageChimneySmokeStrength(base.copy(dayPhase = DayPhase.DAY, treeSeason = TreeSeason.WINTER, fogDensity = 1f)), 0.0001f)

		val windyDay = base.copy(dayPhase = DayPhase.DAY, treeSeason = TreeSeason.WINTER, windFactor = 1f, windScale = 2f)
		val fullWind = villageChimneySmokeStrength(windyDay)
		val slewedWind = villageChimneySmokeStrength(windyDay, effectiveWind = 0.2f)
		assertTrue(fullWind < slewedWind && slewedWind < winterDay)
	}

	@Test
	fun `chimney anchors stay inside the artwork bounds`() {
		assertTrue(villageChimneys.isNotEmpty())
		for (chimney in villageChimneys) {
			assertTrue(chimney.x in 0f..1f)
			assertTrue(chimney.y in 0f..1f)
			assertTrue(chimney.scale > 0f)
			assertTrue(chimney.weight in 0f..1f)
		}
	}

	@Test
	fun `village animals require Village backdrop and opt-in toggle`() {
		val day = base.copy(dayPhase = DayPhase.DAY)
		assertEquals(0f, villageAnimalsVisibility(day), 0.0001f)
		assertEquals(1f, villageAnimalsVisibility(day.copy(villageAnimalsEnabled = true)), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(day.copy(backdropScene = BackdropScene.LONE_TREE, villageAnimalsEnabled = true)), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(day.copy(backdropScene = BackdropScene.NONE, villageAnimalsEnabled = true)), 0.0001f)
	}

	@Test
	fun `village animals stay out in calm snow and shelter in rain sleet thunder and dense fog`() {
		val enabled = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		assertEquals(1f, villageAnimalsVisibility(enabled.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 0.5f, 0.5f))), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(enabled.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.3f, 0.3f))), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(enabled.copy(precipitation = Precipitation(PrecipitationKind.SLEET, 0.3f, 0.3f))), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(enabled.copy(thunder = true)), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(enabled.copy(fogDensity = 0.65f)), 0.0001f)
		assertEquals(0f, villageAnimalsVisibility(enabled.copy(fogDensity = 1f)), 0.0001f)

		val misty = villageAnimalsVisibility(enabled.copy(fogDensity = 0.5f))
		assertTrue("moderate fog should attenuate animals smoothly ($misty)", misty > 0.1f && misty < 0.9f)
	}

	@Test
	fun `village animals settle into restful postures at night and during snow`() {
		val animals = VillageAnimals()
		val night = base.copy(dayPhase = DayPhase.NIGHT, villageAnimalsEnabled = true)
		val snow = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true, precipitation = Precipitation(PrecipitationKind.SNOW, 0.4f, 0.4f))

		for (second in listOf(0f, 18f, 36f, 54f)) {
			animals.update(night, second)
			assertEquals(AnimalPosture.RESTING, animals.cat.posture)
			assertEquals(AnimalPosture.RESTING, animals.dog.posture)

			animals.update(snow, second)
			assertEquals(AnimalPosture.RESTING, animals.cat.posture)
			assertEquals(AnimalPosture.RESTING, animals.dog.posture)
		}
	}

	@Test
	fun `village animals roam smoothly with varied postures and stay inside meadow bounds`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		val catPostures = mutableSetOf<AnimalPosture>()
		val dogPostures = mutableSetOf<AnimalPosture>()
		var minCatX = Float.POSITIVE_INFINITY
		var maxCatX = Float.NEGATIVE_INFINITY
		var minCatY = Float.POSITIVE_INFINITY
		var maxCatY = Float.NEGATIVE_INFINITY
		var minDogX = Float.POSITIVE_INFINITY
		var maxDogX = Float.NEGATIVE_INFINITY
		var minDogY = Float.POSITIVE_INFINITY
		var maxDogY = Float.NEGATIVE_INFINITY

		var prevCatX = Float.NaN
		var prevCatY = Float.NaN
		var prevDogX = Float.NaN
		var prevDogY = Float.NaN
		var prevCatScale = Float.NaN
		var prevDogScale = Float.NaN

		for (tenth in 0..600) {
			val time = tenth * 0.1f
			animals.update(day, time)
			val cat = animals.cat
			val dog = animals.dog

			catPostures.add(cat.posture)
			dogPostures.add(dog.posture)
			minCatX = minOf(minCatX, cat.x)
			maxCatX = maxOf(maxCatX, cat.x)
			minCatY = minOf(minCatY, cat.y)
			maxCatY = maxOf(maxCatY, cat.y)
			minDogX = minOf(minDogX, dog.x)
			maxDogX = maxOf(maxDogX, dog.x)
			minDogY = minOf(minDogY, dog.y)
			maxDogY = maxOf(maxDogY, dog.y)

			assertTrue("cat x out of meadow (${cat.x})", cat.x in 0.16f..0.78f)
			assertTrue("cat y out of meadow (${cat.y})", cat.y in 0.39f..0.72f)
			assertTrue("dog x out of meadow (${dog.x})", dog.x in 0.18f..0.82f)
			assertTrue("dog y out of meadow (${dog.y})", dog.y in 0.39f..0.72f)
			assertTrue("cat depthScale should stay reasonable (${cat.depthScale})", cat.depthScale in 0.85f..1.25f)
			assertTrue("dog depthScale should stay reasonable (${dog.depthScale})", dog.depthScale in 0.85f..1.25f)

			if (!prevCatX.isNaN()) {
				val catStep = hypot((cat.x - prevCatX) * 1440f, (cat.y - prevCatY) * 960f)
				val dogStep = hypot((dog.x - prevDogX) * 1440f, (dog.y - prevDogY) * 960f)
				assertTrue("cat should move continuously without teleporting at t=$time ($catStep)", catStep < 12f)
				assertTrue("dog should move continuously without teleporting at t=$time ($dogStep)", dogStep < 12f)

				if (cat.y > prevCatY + 0.002f) {
					assertTrue("cat depthScale should grow when moving down meadow", cat.depthScale > prevCatScale)
				}

				if (dog.y > prevDogY + 0.002f) {
					assertTrue("dog depthScale should grow when moving down meadow", dog.depthScale > prevDogScale)
				}
			}

			prevCatX = cat.x
			prevCatY = cat.y
			prevDogX = dog.x
			prevDogY = dog.y
			prevCatScale = cat.depthScale
			prevDogScale = dog.depthScale
		}

		assertTrue("cat should walk, stretch, play, sniff, sit, and rest ($catPostures)", catPostures.containsAll(listOf(AnimalPosture.SITTING, AnimalPosture.STRETCHING, AnimalPosture.WALKING, AnimalPosture.PLAYING, AnimalPosture.SNIFFING, AnimalPosture.RESTING)))
		assertTrue("dog should walk, sniff, play, sit, and rest ($dogPostures)", dogPostures.containsAll(listOf(AnimalPosture.SITTING, AnimalPosture.WALKING, AnimalPosture.SNIFFING, AnimalPosture.PLAYING, AnimalPosture.RESTING)))
		assertTrue("cat should roam noticeably across meadow (${maxCatX - minCatX}, ${maxCatY - minCatY})", maxCatX - minCatX > 0.25f && maxCatY - minCatY > 0.15f)
		assertTrue("dog should roam noticeably across meadow (${maxDogX - minDogX}, ${maxDogY - minDogY})", maxDogX - minDogX > 0.35f && maxDogY - minDogY > 0.15f)

		val secondRun = VillageAnimals()
		animals.update(day, 31.4f)
		secondRun.update(day, 31.4f)
		assertEquals(animals.cat.x, secondRun.cat.x, 0.0001f)
		assertEquals(animals.cat.tailAngle, secondRun.cat.tailAngle, 0.0001f)
		assertEquals(animals.dog.x, secondRun.dog.x, 0.0001f)
		assertEquals(animals.dog.stridePhase, secondRun.dog.stridePhase, 0.0001f)
	}

	@Test
	fun `village animals blend smoothly between postures and turns without sudden snaps`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		val prevCat = FloatArray(6) { Float.NaN }
		val prevDog = FloatArray(6) { Float.NaN }
		var sawIntermediateBlend = false

		for (tenth in 0..600) {
			val time = tenth * 0.1f
			animals.update(day, time)
			val catVals = floatArrayOf(animals.cat.sitBlend, animals.cat.restBlend, animals.cat.sniffBlend, animals.cat.bowBlend, animals.cat.strideBlend, animals.cat.facing)
			val dogVals = floatArrayOf(animals.dog.sitBlend, animals.dog.restBlend, animals.dog.sniffBlend, animals.dog.bowBlend, animals.dog.strideBlend, animals.dog.facing)

			if (catVals[0] in 0.15f..0.85f || dogVals[0] in 0.15f..0.85f) {
				sawIntermediateBlend = true
			}

			if (!prevCat[0].isNaN()) {
				for (i in 0..4) {
					assertTrue("cat blend[$i] jumped abruptly at t=$time (${prevCat[i]} -> ${catVals[i]})", abs(catVals[i] - prevCat[i]) <= 0.35f)
					assertTrue("dog blend[$i] jumped abruptly at t=$time (${prevDog[i]} -> ${dogVals[i]})", abs(dogVals[i] - prevDog[i]) <= 0.35f)
				}

				assertTrue("cat facing flipped abruptly at t=$time (${prevCat[5]} -> ${catVals[5]})", abs(catVals[5] - prevCat[5]) <= 0.75f)
				assertTrue("dog facing flipped abruptly at t=$time (${prevDog[5]} -> ${dogVals[5]})", abs(dogVals[5] - prevDog[5]) <= 0.75f)
			}

			catVals.copyInto(prevCat)
			dogVals.copyInto(prevDog)
		}

		assertTrue("postures should pass through intermediate blended frames", sawIntermediateBlend)
	}

	@Test
	fun `projected head stays centered without jumping as facing crosses zero`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		var prevCatFacing = Float.NaN
		var prevCatHeadX = Float.NaN
		var prevDogFacing = Float.NaN
		var prevDogHeadX = Float.NaN
		var catCrossings = 0
		var dogCrossings = 0

		for (step in 0..6000) {
			val time = step * 0.01f
			animals.update(day, time)
			val catHeadX = projectedHeadArtX(animals.cat, isDog = false)
			val dogHeadX = projectedHeadArtX(animals.dog, isDog = true)

			if (!prevCatFacing.isNaN() && ((prevCatFacing >= 0f && animals.cat.facing < 0f) || (prevCatFacing < 0f && animals.cat.facing >= 0f))) {
				catCrossings++
				assertTrue("cat head jumped across turn midpoint at t=$time ($prevCatHeadX -> $catHeadX)", abs(catHeadX - prevCatHeadX) < 1.5f)
			}

			if (!prevDogFacing.isNaN() && ((prevDogFacing >= 0f && animals.dog.facing < 0f) || (prevDogFacing < 0f && animals.dog.facing >= 0f))) {
				dogCrossings++
				assertTrue("dog head jumped across turn midpoint at t=$time ($prevDogHeadX -> $dogHeadX)", abs(dogHeadX - prevDogHeadX) < 1.5f)
			}

			prevCatFacing = animals.cat.facing
			prevCatHeadX = catHeadX
			prevDogFacing = animals.dog.facing
			prevDogHeadX = dogHeadX
		}

		assertTrue("should observe cat turn zero-crossings ($catCrossings)", catCrossings >= 2)
		assertTrue("should observe dog turn zero-crossings ($dogCrossings)", dogCrossings >= 2)
	}

	@Test
	fun `planted paws stay approximately fixed in scene coordinates including vertical walks`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		val prevPaw = FloatArray(2)
		val currPaw = FloatArray(2)
		var verticalStanceSamples = 0
		var totalStanceSamples = 0

		for (isDog in listOf(false, true)) {
			var prevTime = Float.NaN
			var prevBodyX = 0f
			var prevBodyY = 0f
			var prevStrideBlend = 0f
			var prevFacing = Float.NaN
			var prevCos = 0f

			for (step in 0..1200) {
				val time = step * 0.05f
				animals.update(day, time)
				val pose = if (isDog) { animals.dog } else { animals.cat }
				projectedPawArtPosition(pose, isDog = isDog, isFront = false, isNear = true, out = currPaw)
				val bodyX = pose.x * 1440f
				val bodyY = pose.y * 960f
				val stanceCos = cos(pose.stridePhase)
				val steadyFacing = abs(pose.facing) >= 0.99f && prevFacing == pose.facing

				if (!prevTime.isNaN() && steadyFacing && prevStrideBlend >= 0.95f && pose.strideBlend >= 0.95f && prevCos <= -0.55f && stanceCos <= -0.55f) {
					val bodyMove = hypot(bodyX - prevBodyX, bodyY - prevBodyY)
					if (bodyMove > 0.5f) {
						val pawMove = hypot(currPaw[0] - prevPaw[0], currPaw[1] - prevPaw[1])
						totalStanceSamples++
						if (isDog && time in 30.9f..33.1f) {
							verticalStanceSamples++
						}

						assertTrue("planted paw slid too far at t=$time (isDog=$isDog, paw=$pawMove, body=$bodyMove)", pawMove < bodyMove * 0.45f)
					}
				}

				prevTime = time
				prevBodyX = bodyX
				prevBodyY = bodyY
				prevStrideBlend = pose.strideBlend
				prevFacing = pose.facing
				prevCos = stanceCos
				prevPaw[0] = currPaw[0]
				prevPaw[1] = currPaw[1]
			}
		}

		assertTrue("should verify stance contact across many steps ($totalStanceSamples)", totalStanceSamples >= 100)
		assertTrue("should verify stance contact on dog vertical walk ($verticalStanceSamples)", verticalStanceSamples >= 5)
	}

	@Test
	fun `all four projected paws remain continuous across beat boundaries and direction changes`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		val beforePaw = FloatArray(2)
		val afterPaw = FloatArray(2)
		var verifiedDirectionChanges = 0

		for (tenth in 0 until 600) {
			val boundary = tenth * 0.1f
			val beforeTime = if (tenth == 0) { 59.999f } else { boundary - 0.001f }
			val afterTime = boundary + 0.001f

			for (isDog in listOf(false, true)) {
				animals.update(day, beforeTime)
				val beforePose = if (isDog) { animals.dog } else { animals.cat }
				val beforeFacingPositive = beforePose.facing >= 0f
				val beforeDirX = beforePose.moveDirX
				val beforeDirY = beforePose.moveDirY

				animals.update(day, afterTime)
				val afterPose = if (isDog) { animals.dog } else { animals.cat }
				val afterFacingPositive = afterPose.facing >= 0f
				val directionChanged = (beforeDirX * beforeDirX + beforeDirY * beforeDirY) > 0.5f && (afterPose.moveDirX * afterPose.moveDirX + afterPose.moveDirY * afterPose.moveDirY) > 0.5f && (beforeDirX * afterPose.moveDirX + beforeDirY * afterPose.moveDirY) < 0.99f

				if (beforeFacingPositive != afterFacingPositive) {
					continue
				}

				if (directionChanged) {
					verifiedDirectionChanges++
				}

				for (isFront in listOf(false, true)) {
					for (isNear in listOf(false, true)) {
						animals.update(day, beforeTime)
						projectedPawArtPosition(if (isDog) { animals.dog } else { animals.cat }, isDog = isDog, isFront = isFront, isNear = isNear, out = beforePaw)

						animals.update(day, afterTime)
						projectedPawArtPosition(if (isDog) { animals.dog } else { animals.cat }, isDog = isDog, isFront = isFront, isNear = isNear, out = afterPaw)

						val pawJump = hypot(afterPaw[0] - beforePaw[0], afterPaw[1] - beforePaw[1])
						assertTrue("paw jumped across t=$boundary (isDog=$isDog, isFront=$isFront, isNear=$isNear, jump=$pawJump)", pawJump < 0.5f)
					}
				}
			}
		}

		assertTrue("should verify all moving direction-change boundaries ($verifiedDirectionChanges)", verifiedDirectionChanges >= 7)
	}

	@Test
	fun `village animals greet nose-to-nose chase across meadow and nap side-by-side without overlapping`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		var sawNoseGreeting = false
		var sawPlayBowMeetup = false
		var chaseSamples = 0
		var sawSharedNap = false
		var minSeparationArt = Float.POSITIVE_INFINITY

		for (tenth in 0..600) {
			val time = tenth * 0.1f
			animals.update(day, time)
			val cat = animals.cat
			val dog = animals.dog
			val separationArt = hypot((dog.x - cat.x) * 1440f, (dog.y - cat.y) * 960f)
			minSeparationArt = minOf(minSeparationArt, separationArt)

			assertTrue("cat and dog should never overlap at t=$time ($separationArt art units)", separationArt >= 48f)

			val facingEachOther = (dog.x > cat.x && cat.facing > 0f && dog.facing < 0f) || (cat.x > dog.x && cat.facing < 0f && dog.facing > 0f)
			if (facingEachOther && separationArt in 48f..68f && cat.posture == AnimalPosture.SNIFFING && dog.posture == AnimalPosture.SNIFFING) {
				sawNoseGreeting = true
			}

			if (facingEachOther && separationArt in 48f..72f && dog.posture == AnimalPosture.PLAYING) {
				sawPlayBowMeetup = true
			}

			if (cat.posture == AnimalPosture.WALKING && dog.posture == AnimalPosture.WALKING && cat.facing == dog.facing && separationArt in 48f..240f) {
				val dogBehindCat = (cat.facing > 0f && cat.x > dog.x) || (cat.facing < 0f && cat.x < dog.x)
				if (dogBehindCat) {
					chaseSamples++
				}
			}

			if (facingEachOther && separationArt in 68f..96f && cat.posture == AnimalPosture.RESTING && dog.posture == AnimalPosture.RESTING) {
				sawSharedNap = true
			}
		}

		assertTrue("cat and dog should greet nose-to-nose on the dirt lane (minSep=$minSeparationArt)", sawNoseGreeting)
		assertTrue("dog should play-bow directly in front of the cat", sawPlayBowMeetup)
		assertTrue("dog should playfully chase behind the cat across the meadow ($chaseSamples samples)", chaseSamples >= 50)
		assertTrue("cat and dog should share a side-by-side nap in the sunny meadow", sawSharedNap)
	}

	@Test
	fun `walking animals advance ground position proportionally to stride phase without foot sliding`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val animals = VillageAnimals()
		val twoPi = (2.0 * PI).toFloat()

		var prevCatPosture: AnimalPosture? = null
		var prevCatX = 0f
		var prevCatY = 0f
		var prevCatStride = 0f
		var catWalkSamples = 0

		var prevDogPosture: AnimalPosture? = null
		var prevDogX = 0f
		var prevDogY = 0f
		var prevDogStride = 0f
		var dogWalkSamples = 0

		for (tenth in 0..600) {
			val time = tenth * 0.1f
			animals.update(day, time)
			val cat = animals.cat
			val dog = animals.dog

			val catMoving = prevCatPosture == cat.posture && (cat.posture == AnimalPosture.WALKING || cat.posture == AnimalPosture.SNIFFING)
			if (catMoving) {
				val dPhase = cat.stridePhase - prevCatStride
				val distArt = hypot((cat.x - prevCatX) * 1440f, (cat.y - prevCatY) * 960f)
				if (dPhase > 0.05f) {
					val unitsPerCycle = distArt / (dPhase / twoPi)
					catWalkSamples++
					assertTrue("cat stride must match ground displacement at t=$time ($unitsPerCycle art units/cycle)", unitsPerCycle in 20f..36f)
				}
			}

			val dogMoving = prevDogPosture == dog.posture && (dog.posture == AnimalPosture.WALKING || dog.posture == AnimalPosture.SNIFFING)
			if (dogMoving) {
				val dPhase = dog.stridePhase - prevDogStride
				val distArt = hypot((dog.x - prevDogX) * 1440f, (dog.y - prevDogY) * 960f)
				if (dPhase > 0.05f) {
					val unitsPerCycle = distArt / (dPhase / twoPi)
					dogWalkSamples++
					assertTrue("dog stride must match ground displacement at t=$time ($unitsPerCycle art units/cycle)", unitsPerCycle in 26f..46f)
				}
			}

			prevCatPosture = cat.posture
			prevCatX = cat.x
			prevCatY = cat.y
			prevCatStride = cat.stridePhase
			prevDogPosture = dog.posture
			prevDogX = dog.x
			prevDogY = dog.y
			prevDogStride = dog.stridePhase
		}

		assertTrue("should sample many cat walking steps ($catWalkSamples)", catWalkSamples > 80)
		assertTrue("should sample many dog walking steps ($dogWalkSamples)", dogWalkSamples > 100)
	}

	@Test
	fun `village animals normalize non-finite timestamps instead of producing NaN poses`() {
		val day = base.copy(dayPhase = DayPhase.DAY, villageAnimalsEnabled = true)
		val baseline = VillageAnimals().apply { update(day, 0f) }
		val animals = VillageAnimals()

		for (invalid in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
			animals.update(day, invalid)
			for (pose in listOf(animals.cat, animals.dog)) {
				assertTrue("x must be finite for $invalid", pose.x.isFinite())
				assertTrue("y must be finite for $invalid", pose.y.isFinite())
				assertTrue("depthScale must be finite for $invalid", pose.depthScale.isFinite())
				assertTrue("sitBlend must be finite for $invalid", pose.sitBlend.isFinite())
				assertTrue("restBlend must be finite for $invalid", pose.restBlend.isFinite())
				assertTrue("sniffBlend must be finite for $invalid", pose.sniffBlend.isFinite())
				assertTrue("bowBlend must be finite for $invalid", pose.bowBlend.isFinite())
				assertTrue("strideBlend must be finite for $invalid", pose.strideBlend.isFinite())
				assertTrue("tailAngle must be finite for $invalid", pose.tailAngle.isFinite())
				assertTrue("stridePhase must be finite for $invalid", pose.stridePhase.isFinite())
				assertTrue("headNod must be finite for $invalid", pose.headNod.isFinite())
				assertTrue("blink must be finite for $invalid", pose.blink.isFinite())
				assertTrue("earTwitch must be finite for $invalid", pose.earTwitch.isFinite())
				assertTrue("breath must be finite for $invalid", pose.breath.isFinite())
			}

			assertEquals(baseline.cat.x, animals.cat.x, 0.0001f)
			assertEquals(baseline.cat.tailAngle, animals.cat.tailAngle, 0.0001f)
			assertEquals(baseline.dog.x, animals.dog.x, 0.0001f)
			assertEquals(baseline.dog.tailAngle, animals.dog.tailAngle, 0.0001f)
		}
	}
}
