package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class LoneTreeRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
	private val layer = LoneTreeLayer(resources, lazy { CountrysideSmokeLayer() })
	private val clear = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0f, backdropScene = BackdropScene.LONE_TREE)

	@Test
	fun artworkHasExpectedDimensionsAndTransparentSky() {
		val meadows = listOf(R.drawable.lone_tree_meadow_spring, R.drawable.lone_tree_meadow_summer, R.drawable.lone_tree_meadow_autumn, R.drawable.lone_tree_meadow_winter)
		val crowns = listOf(R.drawable.lone_tree_crown_spring, R.drawable.lone_tree_crown_summer, R.drawable.lone_tree_crown_autumn, R.drawable.lone_tree_crown_winter)
		val extensions = listOf(R.drawable.lone_tree_extension_spring, R.drawable.lone_tree_extension_summer, R.drawable.lone_tree_extension_autumn, R.drawable.lone_tree_extension_winter)
		val options = BitmapFactory.Options().apply { inScaled = false }
		for (index in meadows.indices) {
			val meadow = BitmapFactory.decodeResource(resources, meadows[index], options)!!
			val crown = BitmapFactory.decodeResource(resources, crowns[index], options)!!
			val extension = BitmapFactory.decodeResource(resources, extensions[index], options)!!
			try {
				assertEquals(1440, meadow.width)
				assertEquals(960, meadow.height)
				assertEquals(470, crown.width)
				assertEquals(345, crown.height)
				assertEquals(1440, extension.width)
				assertEquals(960, extension.height)
				assertEquals(0, Color.alpha(meadow.getPixel(0, 0)))
				assertEquals(0, Color.alpha(crown.getPixel(0, 0)))

				val texture = resources.getResourceEntryName(crowns[index])
				for (perch in loneTreeBirdPerches) {
					val alpha = Color.alpha(crown.getPixel(perch.branchX, perch.branchY))
					assertTrue("$texture bird perch ($perch) has alpha $alpha", alpha >= 220)
				}

				if (crowns[index] != R.drawable.lone_tree_crown_winter) {
					for (origin in loneTreeFoliageOrigins) {
						val alpha = Color.alpha(crown.getPixel(origin.x, origin.y))
						assertTrue("$texture launch point ($origin) has alpha $alpha", alpha >= 220)
					}
				}

				assertRidgesBlockSky(meadow, resources.getResourceEntryName(meadows[index]))
				assertRidgesBlockSky(extension, resources.getResourceEntryName(extensions[index]))
			} finally {
				meadow.recycle()
				extension.recycle()
				crown.recycle()
			}
		}
	}

	@Test
	fun longerBranchSupportsBothRopesBirdsAndFoliage() {
		val crowns = listOf(R.drawable.lone_tree_swing_spring, R.drawable.lone_tree_swing_summer, R.drawable.lone_tree_swing_autumn, R.drawable.lone_tree_swing_winter)
		for (id in crowns) {
			val crown = BitmapFactory.decodeResource(resources, id)
			try {
				assertTrue(Color.alpha(crown.getPixel(131, 246)) >= 220)
				assertTrue(Color.alpha(crown.getPixel(159, 249)) >= 220)

				for (perch in swingBirdPerches) {
					assertTrue("$id $perch", Color.alpha(crown.getPixel(perch.branchX, perch.branchY)) >= 220)
				}

				if (id != R.drawable.lone_tree_swing_winter) {
					for (origin in swingFoliageOrigins) {
						assertTrue("$id $origin", Color.alpha(crown.getPixel(origin.x, origin.y)) >= 220)
					}
				}
			} finally {
				crown.recycle()
			}
		}
	}

	@Test
	fun pendingSwingChangeKeepsThePreparedSceneUntilItsReplacementIsReady() {
		for (enabled in listOf(false, true)) {
			layer.prewarm(TreeSeason.SUMMER)
			layer.prewarm(TreeSeason.SPRING)
			layer.prewarm(TreeSeason.WINTER, enabled)
			val current = clear.copy(treeSeason = TreeSeason.WINTER, woodenSwingEnabled = enabled)
			val requested = current.copy(woodenSwingEnabled = !enabled)
			assertFalse(layer.isTextureReady(TreeSeason.WINTER, !enabled))

			val before = render(720, 1280, current)
			val pending = render(720, 1280, requested)
			layer.prewarm(TreeSeason.WINTER, !enabled)
			val ready = render(720, 1280, requested)
			try {
				assertTrue(before.sameAs(pending))
				assertFalse(before.sameAs(ready))
			} finally {
				listOf(before, pending, ready).forEach { it.recycle() }
			}
		}
	}

	@Test
	fun gustsMoveEveryCrownButKeepRootsFixed() {
		for (season in listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)) {
			for (extended in listOf(false, true)) {
				layer.prewarm(season, extended)
				val params = clear.copy(treeSeason = season, woodenSwingEnabled = extended, windFactor = 0.9f, birdFlockSize = BirdFlockSize.OFF, sunVisible = false)
				val gust = render(720, 1280, params, 1.4f)
				val recovery = render(720, 1280, params, 3.4f)
				val replay = render(720, 1280, params, 1.4f)
				try {
					assertTrue(gust.sameAs(replay))
					assertTrue("stationary $season crown, swing=$extended", (760..820).sumOf { y -> (240..480).count { x -> gust.getPixel(x, y) != recovery.getPixel(x, y) } } > 100)

					for (y in 896..902) {
						assertTrue("sliding $season roots at $y", (350..370).all { x -> gust.getPixel(x, y) == recovery.getPixel(x, y) })
					}
				} finally {
					gust.recycle()
					recovery.recycle()
					replay.recycle()
				}
			}
		}
	}

	@Test
	fun rainAddsWetSheenAlongTheDirtPathAndClearsWhenDisabledOrSnowing() {
		layer.prewarm(TreeSeason.SUMMER, wetPathNeeded = true)
		val baseRain = clear.copy(
			treeSeason = TreeSeason.SUMMER,
			birdFlockSize = BirdFlockSize.OFF,
			sunVisible = false,
			precipitation = Precipitation(PrecipitationKind.RAIN, 0.85f, 0.85f)
		)

		val dryTrail = render(720, 1280, baseRain.copy(precipitationScale = 0f), 0f)
		val wetTrail = render(720, 1280, baseRain, 0f)
		val liftedDry = render(720, 1280, baseRain.copy(precipitationScale = 0f, sceneryVerticalOffset = 0.15f), 0f)
		val liftedWet = render(720, 1280, baseRain.copy(sceneryVerticalOffset = 0.15f), 0f)
		try {
			var trailChanged = 0
			var outerGrassChanged = 0
			for (y in 1050 until 1260 step 2) {
				val refY = y * 2f
				val centerX = (loneTreeTrailCenterX(refY) * 0.5f).toInt()
				for (dx in -35..35 step 2) {
					val x = (centerX + dx).coerceIn(0, 719)
					if (dryTrail.getPixel(x, y) != wetTrail.getPixel(x, y)) {
						trailChanged++
					}
				}

				for (x in 520..700 step 4) {
					if (dryTrail.getPixel(x, y) != wetTrail.getPixel(x, y)) {
						outerGrassChanged++
					}
				}
			}

			assertTrue("expected wet sheen along the dirt path, changed=$trailChanged", trailChanged > 400)
			assertEquals("wet path must not spill onto the far meadow grass", 0, outerGrassChanged)
			assertFalse("lifted rain scene must still show wet dirt path sheen", liftedDry.sameAs(liftedWet))
		} finally {
			listOf(dryTrail, wetTrail, liftedDry, liftedWet).forEach { it.recycle() }
		}
	}

	@Test
	fun freshSnowAddsBrightRimsAndDeeperShadowsToWinterFootprints() {
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, loneTreeWalkerEnabled = true)
		val snow = winter.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
		val meadow = RectF(0f, 1600f, 1440f, 2560f)
		val ground = Color.rgb(190, 190, 190)
		fun tracks(params: SceneParams) = createBitmap(1440, 960).also { bitmap ->
			bitmap.eraseColor(ground)
			val canvas = Canvas(bitmap)
			canvas.translate(0f, -meadow.top)
			val walker = LoneTreeWalkerLayer()
			walker.prepare(2560f, meadow, params, 0f, lighting = null)
			walker.drawFootprints(canvas, meadow)
		}

		val dry = tracks(winter)
		val fresh = tracks(snow)
		try {
			val dryRow = IntArray(dry.width)
			val freshRow = IntArray(fresh.width)
			var highlights = 0
			var shadows = 0
			for (y in 0 until dry.height) {
				dry.getPixels(dryRow, 0, dry.width, 0, y, dry.width, 1)
				fresh.getPixels(freshRow, 0, fresh.width, 0, y, fresh.width, 1)
				for (x in dryRow.indices) {
					val light = Color.red(freshRow[x])
					if (light > Color.red(ground) + 10) {
						highlights++
					}

					if (dryRow[x] != ground && light < Color.red(dryRow[x]) - 10) {
						shadows++
					}
				}
			}

			assertTrue("snow should raise a bright rim above the surrounding trail", highlights > 10)
			assertTrue("snow should darken the recess inside existing tracks", shadows > 10)
		} finally {
			dry.recycle()
			fresh.recycle()
		}
	}

	@Test
	fun resumedSnowfallShowsTheSameWinterTracksAsAFreshScene() {
		layer.prewarm(TreeSeason.WINTER)
		val snow = clear.copy(
			treeSeason = TreeSeason.WINTER,
			precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f),
			precipitationScale = 2f,
			loneTreeWalkerEnabled = true
		)

		render(720, 1280, snow, 0f).recycle()
		layer.resetSnowfall()
		val resumed = render(720, 1280, snow, 40f)
		val fresh = createBitmap(720, 1280)
		try {
			val newLayer = LoneTreeLayer(resources, lazy { CountrysideSmokeLayer() })
			newLayer.draw(Canvas(fresh), 720f, 1280f, snow, smokeAge = null, animationTimeNanos = 40_000_000_000L)
			assertTrue("time spent hidden must not bury the returning walker's tracks", fresh.sameAs(resumed))
		} finally {
			resumed.recycle()
			fresh.recycle()
		}
	}

	@Test
	fun reachingFullSnowDepthDoesNotExposeTheMeadowAtTheHorizon() {
		val snow = clear.copy(treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f), sunVisible = false)
		layer.prewarm(TreeSeason.WINTER)
		render(720, 1280, snow, 0f).recycle()
		val almostFull = render(720, 1280, snow, 29.99f)
		val full = render(720, 1280, snow, 30f)
		try {
			for (y in 875..895) {
				for (x in 10..240 step 5) {
					val before = Color.red(almostFull.getPixel(x, y))
					val after = Color.red(full.getPixel(x, y))
					assertTrue("snow receded at $x,$y: $before to $after", after >= before - 2)
				}
			}
		} finally {
			almostFull.recycle()
			full.recycle()
		}
	}

	@Test
	fun exposedBarkKeepsSharpEdgesAsSnowDeepens() {
		layer.prewarm(TreeSeason.WINTER)
		val snow = clear.copy(treeSeason = TreeSeason.WINTER, sunVisible = false, precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
		val sharpColumns = listOf(0f, 35f).map { time ->
			val frame = render(1440, 2560, snow, time)
			try {
				(710..855).count { x ->
					(2390..2445).any { y ->
						Color.green(frame.getPixel(x, y)) - Color.green(frame.getPixel(x, y + 1)) > 90
					}
				}
			} finally {
				frame.recycle()
			}
		}

		assertTrue("sharp columns on the fallen branch in settled and deep snow: $sharpColumns", sharpColumns.all { it > 50 })
	}

	@Test
	fun winterGrassStonesAndBranchesStayGroundedAsSnowCoversTheirBases() {
		layer.prewarm(TreeSeason.WINTER)
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, sunVisible = false)
		val snow = winter.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
		val bare = render(720, 1280, winter)
		val settled = render(720, 1280, snow)
		val deep = render(720, 1280, snow, 35f)
		try {
			for (region in listOf(Rect(402, 1154, 442, 1203), Rect(54, 1146, 101, 1175), Rect(343, 1180, 404, 1222))) {
				fun exposed(frame: Bitmap) = (region.top until region.bottom).sumOf { y ->
					(region.left until region.right).count { x -> Color.blue(frame.getPixel(x, y)) < 161 }
				}

				val fresh = exposed(settled)
				val covered = exposed(deep)
				assertTrue("missing dry winter detail at $region", exposed(bare) > fresh)
				assertTrue("snow should bury the base but leave exposed tips at $region ($fresh to $covered)", covered in 1 until fresh)
			}
		} finally {
			bare.recycle()
			settled.recycle()
			deep.recycle()
		}
	}

	@Test
	fun freshSnowBuildsOnWinterGroundAndBranchesAndClearsBetweenShowers() {
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, birdFlockSize = BirdFlockSize.OFF, sunVisible = false)
		for (swing in listOf(false, true)) {
			layer.prewarm(TreeSeason.WINTER, swing)
			val snow = winter.copy(woodenSwingEnabled = swing, precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
			val inactive = render(720, 1280, snow.copy(precipitationScale = 0f), 99f)
			val start = render(720, 1280, snow, 100f)
			val covered = render(720, 1280, snow, 140f)
			val frozen = render(720, 1280, snow, 140f)
			val shimmer = render(720, 1280, snow, 141f)
			layer.resetSnowfall()
			val resumed = render(720, 1280, snow, 200f)
			render(720, 1280, snow, 240f).recycle()
			val disabled = render(720, 1280, snow.copy(precipitationScale = 0f), 242f)
			val restart = render(720, 1280, snow, 260f)
			try {
				assertTrue("the first frame must cover the dirt track", (240..265).count { x -> Color.blue(start.getPixel(x, 1180)) > Color.blue(inactive.getPixel(x, 1180)) + 10 } > 18)
				assertTrue("the meadow must be covered before buildup", (450..680).count { x -> Color.blue(start.getPixel(x, 1180)) > Color.blue(inactive.getPixel(x, 1180)) + 5 } > 120)
				assertTrue("fresh snow must narrow the compressed trail", (275..315).count { x -> Color.red(covered.getPixel(x, 1180)) > Color.red(start.getPixel(x, 1180)) + 5 } > 10)
				assertTrue("bare branches should collect snow", (770..798).sumOf { y -> (260..460).count { x -> start.getPixel(x, y) != covered.getPixel(x, y) } } > 50)
				assertEquals("sky stays transparent", 0, Color.alpha(covered.getPixel(100, 770)))
				assertTrue("same clock must freeze the snow", covered.sameAs(frozen))
				assertFalse("sunlit snow should sparkle after buildup", covered.sameAs(shimmer))
				assertTrue("a new visible session must not count time spent hidden", start.sameAs(resumed))
				assertTrue("zero intensity must restore the original ground", inactive.sameAs(disabled))
				assertTrue(start.sameAs(restart))
			} finally {
				listOf(inactive, start, covered, frozen, shimmer, resumed, disabled, restart).forEach { it.recycle() }
			}

			render(720, 1280, winter, 261f).recycle()
		}
	}

	@Test
	fun winterShadowFollowsGustsAndZeroIntensityRestoresStillArtwork() {
		layer.prewarm(TreeSeason.WINTER)
		val calm = clear.copy(treeSeason = TreeSeason.WINTER, birdFlockSize = BirdFlockSize.OFF, sunHorizontalPosition = 0f)
		val wind = calm.copy(windFactor = 1f)
		val original = render(720, 1280, calm)
		val gust = render(720, 1280, wind, 1.4f)
		val recovery = render(720, 1280, wind, 3.4f)
		val disabled = render(720, 1280, wind.copy(windScale = 0f), 1.4f)
		try {
			assertTrue(original.sameAs(disabled))
			assertTrue("static winter shadow", (910..1040).any { y -> (360..719).any { x -> gust.getPixel(x, y) != recovery.getPixel(x, y) } })
		} finally {
			listOf(original, gust, recovery, disabled).forEach { it.recycle() }
		}
	}

	@Test
	fun swingMovesOnlyInWindAndSwitchingItOffRestoresTheOriginalTree() {
		val original = clear.copy(treeSeason = TreeSeason.WINTER, birdFlockSize = BirdFlockSize.OFF)
		val still = original.copy(woodenSwingEnabled = true)
		val gust = still.copy(windFactor = 1f, windScale = 2f)
		layer.prewarm(TreeSeason.WINTER)
		val before = render(720, 1280, original)
		layer.prewarm(TreeSeason.WINTER, woodenSwingEnabled = true)
		val rest = render(720, 1280, still)
		val calm = render(720, 1280, gust.copy(windScale = 0f), 0.8f)
		val moving = render(720, 1280, gust, 0.8f)
		val frozen = render(720, 1280, gust, 0.8f)
		val returning = render(720, 1280, gust, 2.4f)
		val withoutSwing = gust.copy(woodenSwingEnabled = false)
		val movingTree = render(720, 1280, withoutSwing, 0.8f)
		val returningTree = render(720, 1280, withoutSwing, 2.4f)
		val after = render(720, 1280, original)
		try {
			assertTrue(before.sameAs(after))
			assertFalse(before.sameAs(rest))
			assertTrue(rest.sameAs(calm))
			assertTrue(moving.sameAs(frozen))

			for ((frame, tree) in listOf(moving to movingTree, returning to returningTree)) {
				val changed = (280..360).filter { x -> frame.getPixel(x, 892) != tree.getPixel(x, 892) }
				assertTrue("seat row: $changed", changed.first() >= 300 && changed.last() <= 330)

				if (frame === moving) {
					assertTrue(changed.first() > 306)
				} else {
					assertTrue(changed.last() < 323)
				}

				for (y in 895..904) {
					assertTrue((295..335).all { x -> frame.getPixel(x, y) == tree.getPixel(x, y) })
				}
			}
		} finally {
			listOf(before, rest, calm, moving, frozen, returning, movingTree, returningTree, after).forEach { it.recycle() }
		}
	}

	@Test
	fun perchedBirdsRideTheBranchWithoutChangingTheirSchedule() {
		val motion = LoneTreeMotion(RectF(0f, 0f, 470f, 345f))
		val params = clear.copy(birdFlockSize = BirdFlockSize.LARGE, windFactor = 1f, windScale = 2f)
		val still = LoneTreeBirds()
		val moving = LoneTreeBirds()
		var travel = 0f
		for (tick in 0..300) {
			val time = tick / 10f
			still.update(params, time)
			moving.update(params, time, bend = motion.prepare(params, time))
			for (index in still.visitors.indices) {
				val reference = still.visitors[index]
				val bird = moving.visitors[index]
				assertEquals(reference.perchIndex, bird.perchIndex)
				assertEquals(reference.opacity, bird.opacity, 0f)

				if (bird.perched) {
					assertEquals(reference.y, bird.y, 0f)

					travel = maxOf(travel, kotlin.math.abs(bird.x - reference.x))
				}
			}
		}

		assertTrue("perched birds stayed fixed", travel > 1f)
	}

	@Test
	fun aLeafRevealedMidFlightKeepsItsReleasePoint() {
		val motion = LoneTreeMotion(RectF(0f, 0f, 470f, 345f))
		val wind = clear.copy(windFactor = 1f, windScale = 2f)
		val continuous = LoneTreeFoliage()
		val fixed = LoneTreeFoliage()
		var shifted = false
		for (tick in 0..100) {
			val time = tick / 10f
			motion.prepare(wind, time)
			continuous.update(TreeSeason.AUTUMN, time, 1f, motion = motion)
			fixed.update(TreeSeason.AUTUMN, time, 1f)
			val fresh = LoneTreeFoliage()
			fresh.update(TreeSeason.AUTUMN, time, 1f, motion = motion)
			for ((index, leaf) in continuous.flights.withIndex()) {
				if (leaf.opacity > 0f) {
					assertEquals(leaf.x, fresh.flights[index].x, 0.001f)

					shifted = shifted || kotlin.math.abs(leaf.x - fixed.flights[index].x) > 0.5f
				}
			}
		}

		assertTrue("leaves still started at the unbent crown", shifted)
	}

	@Test
	fun pathWalkerDrawsAlongTrailWithSeasonalOutfitsAndWeatherAccessories() {
		val winterOff = clear.copy(treeSeason = TreeSeason.WINTER, birdFlockSize = BirdFlockSize.OFF)
		val winterOn = winterOff.copy(loneTreeWalkerEnabled = true, windFactor = 0.45f)
		val rainyOn = winterOn.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.6f, 0.6f))
		val rainyOff = rainyOn.copy(loneTreeWalkerEnabled = false)
		val nightOn = winterOn.copy(dayPhase = DayPhase.NIGHT)
		val nightOff = nightOn.copy(loneTreeWalkerEnabled = false)
		layer.prewarm(TreeSeason.WINTER)
		val off = render(720, 1280, winterOff, 0f)
		val onStart = render(720, 1280, winterOn, 0f)
		val onRepeat = render(720, 1280, winterOn, 0f)
		val onLater = render(720, 1280, winterOn, 12f)
		val rainEnabled = render(720, 1280, rainyOn, 0f)
		val rainDisabled = render(720, 1280, rainyOff, 0f)
		val nightEnabled = render(720, 1280, nightOn, 0f)
		val nightDisabled = render(720, 1280, nightOff, 0f)
		try {
			assertFalse("winter walker must draw over the path", off.sameAs(onStart))
			assertTrue("fixed frame time must be deterministic", onStart.sameAs(onRepeat))
			assertFalse("walker must advance along the path over time", onStart.sameAs(onLater))
			assertTrue("umbrella must span the space above the head", (335..373).count { x -> rainEnabled.getPixel(x, 971) != rainDisabled.getPixel(x, 971) } > 20)
			assertTrue("lantern must light the path", (338..347).any { x -> Color.red(nightEnabled.getPixel(x, 1028)) > Color.red(nightDisabled.getPixel(x, 1028)) + 30 })
			assertTrue("dog must follow below and beside the walker", (1042..1049).any { y -> (324..334).any { x -> nightEnabled.getPixel(x, y) != nightDisabled.getPixel(x, y) } })
			assertTrue("winter walker should include red scarf accents", hasRedScarfPixel(onStart))
		} finally {
			listOf(off, onStart, onRepeat, onLater, rainEnabled, rainDisabled, nightEnabled, nightDisabled).forEach { it.recycle() }
		}

		// Verify all four seasonal outfits render cleanly, remain distinct, and keep torso connected to legs throughout the stride.
		val walkerLayer = LoneTreeWalkerLayer()
		val meadow = RectF(0f, 800f, 720f, 1280f)
		val seasons = listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)
		val seasonal = seasons.map { season ->
			createBitmap(720, 1280).also { bitmap ->
				walkerLayer.prepare(1280f, meadow, winterOn.copy(treeSeason = season), 0f, lighting = null)
				walkerLayer.drawFigure(Canvas(bitmap), meadow, winterOn.copy(treeSeason = season))
			}
		}

		try {
			for (index in seasonal.indices) {
				assertContinuousWalkerSilhouette(seasonal[index], seasons[index].name)

				if (index > 0) {
					assertFalse("seasons must wear distinct outfits", seasonal[0].sameAs(seasonal[index]))
				}
			}
		} finally {
			seasonal.forEach { it.recycle() }
		}

		assertBehindTreeOcclusion(winterOn)
		captureIssue612EvidenceIfRequested()
	}

	@Test
	fun seatedWalkerMovesWithTheSwingInCalmAirAndLeavesNoFloatingRiderWhenSheltering() {
		val visit = clear.copy(treeSeason = TreeSeason.WINTER, birdFlockSize = BirdFlockSize.OFF, woodenSwingEnabled = true, loneTreeWalkerEnabled = true, walkerSwingVisitEnabled = true)
		layer.prewarm(TreeSeason.WINTER, woodenSwingEnabled = true)
		for (width in listOf(540, 1000)) {
			val scale = minOf(width / 1440f, 0.5f)
			val center = (width / 2 - 90 * scale).toInt()
			val seat = (902 - 21 * scale).toInt()
			val empty = render(width, 1280, visit.copy(loneTreeWalkerEnabled = false), 190f)
			val seated = render(width, 1280, visit, 190f)
			val later = render(width, 1280, visit, 192f)
			val frozen = render(width, 1280, visit, 190f)
			try {
				assertTrue(seated.sameAs(frozen))

				for (y in seat - 7..seat) {
					assertTrue("rider must meet the seat at width $width, y=$y", (center - 7..center + 7).any { x -> seated.getPixel(x, y) != empty.getPixel(x, y) })
				}

				assertTrue("rider must move with the seat", (center - 7..center + 7).any { x -> seated.getPixel(x, seat - 5) != later.getPixel(x, seat - 5) })
			} finally {
				listOf(empty, seated, later, frozen).forEach { it.recycle() }
			}
		}

		val storm = visit.copy(dayPhase = DayPhase.NIGHT, thunder = true)
		val sheltered = render(720, 1280, storm, 190f)
		val off = render(720, 1280, storm.copy(loneTreeWalkerEnabled = false), 190f)
		try {
			assertTrue(sheltered.sameAs(off))
		} finally {
			sheltered.recycle()
			off.recycle()
		}
	}

	@Test
	fun continuousRainDoesNotDrawTheSameRiderAfterSixHours() {
		val renderer = SceneRenderer(resources)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.WINTER, woodenSwingEnabled = true)
		val trip = WalkerTripAnchor(45, true).forWeather(1100.0, 45, false)
		val rain = clear.copy(treeSeason = TreeSeason.WINTER, woodenSwingEnabled = true, loneTreeWalkerEnabled = true, walkerSwingVisitEnabled = true, walkerTrip = trip, precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f))
		fun frame(seconds: Double) = createBitmap(360, 640).also {
			renderer.renderForeground(Canvas(it), 360, 640, rain, 1100f, celebrationEpochMillis = 0L, animationTimeNanos = (seconds * 1e9).toLong())
		}

		val seated = frame(1100.0)
		val walking = frame(22_700.0)
		val settled = frame(22_700.0)
		try {
			assertFalse(seated.sameAs(walking))
			assertTrue(walking.sameAs(settled))
		} finally {
			seated.recycle()
			walking.recycle()
			settled.recycle()
		}
	}

	private fun assertBehindTreeOcclusion(winterOn: SceneParams) {
		val winterOff = winterOn.copy(loneTreeWalkerEnabled = false)
		val enteringBehindTime = 132f - INITIAL_WALK_PHASE_SECONDS
		val enteringState = LoneTreeWalker().apply { update(winterOn, enteringBehindTime) }.state
		assertTrue("entering behind-tree probe must be visible behind the root line", enteringState.visible && enteringState.behindTree)

		// Positive control: right after crossing the root line, the walker is drawn in the behind-tree pass and still visible to the right of the trunk above the footprints.
		val enteringOn = render(720, 1280, winterOn, enteringBehindTime)
		val enteringOff = render(720, 1280, winterOff, enteringBehindTime)
		try {
			val upperBodyVisible = (888..896).any { y ->
				(365..375).any { x -> enteringOn.getPixel(x, y) != enteringOff.getPixel(x, y) }
			}

			assertTrue("behind-tree pass must still draw the walker to the right of the trunk", upperBodyVisible)
		} finally {
			enteringOn.recycle()
			enteringOff.recycle()
		}

		// Occlusion check: once directly behind the trunk center, the tree occludes the walker.
		val behindTreeTime = WALK_DURATION_SECONDS - INITIAL_WALK_PHASE_SECONDS - 4f
		val behindOn = render(720, 1280, winterOn, behindTreeTime)
		val behindOff = render(720, 1280, winterOff, behindTreeTime)
		try {
			for (y in 888..898) {
				assertEquals("tree trunk must occlude walker behind it at y=$y", behindOff.getPixel(360, y), behindOn.getPixel(360, y))
			}
		} finally {
			behindOn.recycle()
			behindOff.recycle()
		}
	}

	private fun assertContinuousWalkerSilhouette(bitmap: Bitmap, label: String) {
		var topY = -1
		var bottomY = -1
		for (y in 940 until 1060) {
			val hasOpaque = (320 until 390).any { x -> Color.alpha(bitmap.getPixel(x, y)) >= 180 }
			if (hasOpaque) {
				if (topY == -1) {
					topY = y
				}

				bottomY = y
			}
		}

		assertTrue("$label walker should render with full height (top=$topY, bottom=$bottomY)", topY != -1 && bottomY - topY >= 35)

		for (y in topY..bottomY) {
			val hasOpaque = (320 until 390).any { x -> Color.alpha(bitmap.getPixel(x, y)) >= 180 }
			assertTrue("$label walker silhouette has a horizontal gap at y=$y (span=$topY..$bottomY)", hasOpaque)
		}
	}

	private fun captureIssue612EvidenceIfRequested() {
		val tag = InstrumentationRegistry.getArguments().getString("issue612Evidence") ?: return
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val previewRenderer = SceneRenderer(context.resources, epochDay = 20_000L).apply { prewarmCloudTextures() }
		val base = clear.copy(
			cloudiness = 0.2f,
			windFactor = 0.35f,
			woodenSwingEnabled = true,
			loneTreeWalkerEnabled = true,
			grassEnabled = true,
			birdFlockSize = BirdFlockSize.OFF
		)

		fun capture(name: String, params: SceneParams, time: Float) {
			previewRenderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, params.treeSeason, woodenSwingEnabled = true)
			val frame = createBitmap(720, 1560)
			try {
				previewRenderer.render(Canvas(frame), 720, 1560, params, timeSeconds = time)
				FileOutputStream(File(context.getExternalFilesDir(null), "issue612_${tag}_$name.png")).use { out ->
					frame.compress(Bitmap.CompressFormat.PNG, 100, out)
				}
			} finally {
				frame.recycle()
			}
		}

		for (season in listOf(TreeSeason.WINTER, TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN)) {
			capture(season.name.lowercase(), base.copy(treeSeason = season), 0f)
		}

		val visit = base.copy(treeSeason = TreeSeason.WINTER, walkerSwingVisitEnabled = true)
		val night = visit.copy(dayPhase = DayPhase.NIGHT)
		val rain = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f)
		capture("swing", visit, 190f)
		capture("night", night, 0f)
		val dusk = visit.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.75f)
		capture("approach", dusk, 167f)
		capture("lower", dusk, 179f)
		capture("night_swing", night, 190f)
		capture("lift", night, 203f)
		capture("turn", night, 205f)
		capture("return", night, 384f)
		capture("rain", visit.copy(precipitation = rain), 0f)
		capture("night_rain", night.copy(precipitation = rain), 0f)
	}

	private fun hasRedScarfPixel(bitmap: Bitmap): Boolean {
		for (y in 900 until 1060) {
			for (x in 280 until 440) {
				val pixel = bitmap.getPixel(x, y)
				if (Color.red(pixel) > 135 && Color.red(pixel) - Color.green(pixel) > 65 && Color.red(pixel) - Color.blue(pixel) > 65) {
					return true
				}
			}
		}

		return false
	}

	@Test
	fun rendererDrawsTheSelectedSeasonOverTheLiveSky() {
		val renderer = SceneRenderer(resources, epochDay = 20_000L)
		val params = clear.copy(sunVisible = false, moonVisible = false, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.SPRING)
		renderer.prewarmSceneryTexture(BackdropScene.LONE_TREE, TreeSeason.AUTUMN)
		val spring = createBitmap(360, 640)
		val autumn = createBitmap(360, 640)
		val sky = createBitmap(360, 640)
		try {
			renderer.render(Canvas(spring), 360, 640, params.copy(treeSeason = TreeSeason.SPRING), timeSeconds = 0f)
			renderer.render(Canvas(autumn), 360, 640, params.copy(treeSeason = TreeSeason.AUTUMN), timeSeconds = 0f)
			renderer.render(Canvas(sky), 360, 640, params.copy(backdropScene = BackdropScene.NONE), timeSeconds = 0f)
			assertEquals(sky.getPixel(180, 80), spring.getPixel(180, 80))
			assertTrue("meadow must be composed over the sky", sky.getPixel(180, 630) != spring.getPixel(180, 630))
			assertFalse("the selected season must reach the renderer", spring.sameAs(autumn))
		} finally {
			spring.recycle()
			autumn.recycle()
			sky.recycle()
		}
	}

	@Test
	fun sceneLeavesSkyOpenAndKeepsOneCenteredTreeAboveAFullWidthMeadow() {
		layer.prewarm(TreeSeason.SPRING)
		for ((width, height) in listOf(360 to 640, 360 to 780, 780 to 360, 1200 to 540)) {
			val bitmap = render(width, height, clear)
			try {
				for (x in 0 until width) {
					assertEquals("upper sky $width x $height", 0, Color.alpha(bitmap.getPixel(x, 0)))
					assertEquals("bottom meadow $width x $height", 255, Color.alpha(bitmap.getPixel(x, height - 1)))
				}

				val horizon = (0 until height).first { y -> (0 until width).count { x -> Color.alpha(bitmap.getPixel(x, y)) >= 245 } > width * 0.9f }
				assertTrue("distant ridge stays near 65% of the viewport", horizon / height.toFloat() in 0.64f..0.66f)

				for (x in 0 until width) {
					assertEquals("ridge blocks sky at x=$x in $width x $height", 255, Color.alpha(bitmap.getPixel(x, height * 66 / 100)))
				}

				for (fraction in listOf(0.05f, 0.10f, 0.90f, 0.95f)) {
					val x = (width * fraction).toInt()
					val farBlue = Color.blue(bitmap.getPixel(x, height * 66 / 100))
					val nearBlue = Color.blue(bitmap.getPixel(x, height * 68 / 100))
					assertTrue("spring ridge behind the green foothills looks bluer at x=$x in $width x $height", farBlue > nearBlue + 10)
				}

				// Only the crown rises above the top of the meadow artwork.
				val crownPixels = (0 until height * 1600 / 2560).flatMap { y -> (0 until width).filter { x -> Color.alpha(bitmap.getPixel(x, y)) >= 240 }.map { x -> x to y } }
				assertTrue("tree rises above the horizon", crownPixels.isNotEmpty())
				val left = crownPixels.minOf { it.first }
				val right = crownPixels.maxOf { it.first }
				assertTrue("tree stays centered", left > width * 0.2f && right < width * 0.8f)
				assertTrue("tree is not stretched across a wide screen", right - left < height * 0.4f)
				val grounded = groundedPixels(bitmap)
				assertTrue("tree must connect to the meadow", crownPixels.count { grounded[it.second * width + it.first] } > crownPixels.size * 0.75f)
			} finally {
				bitmap.recycle()
			}
		}
	}

	@Test
	fun landscapeKeepsPortraitMeadowPixelsAtTheSameScale() {
		layer.prewarm(TreeSeason.SPRING)
		val unlit = clear.copy(sunVisible = false)
		val portrait = render(360, 640, unlit)
		// Keep the root pixels on the same 8-pixel dither phase in both canvases.
		val offset = 416
		val landscape = render(portrait.width + 2 * offset, 640, unlit)
		try {
			for (y in 400 until 640 step 7) {
				for (x in 0 until 360 step 7) {
					assertEquals("central meadow at $x,$y", portrait.getPixel(x, y), landscape.getPixel(x + offset, y))
				}
			}

			for (x in 0 until landscape.width) {
				assertEquals("landscape meadow covers $x", 255, Color.alpha(landscape.getPixel(x, 639)))
			}
		} finally {
			portrait.recycle()
			landscape.recycle()
		}
	}

	@Test
	fun snowCoversTheSameFallenBranchesOnBothSidesOfAWideMeadow() {
		layer.prewarm(TreeSeason.WINTER)
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, sunVisible = false)
		val snow = winter.copy(precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
		for (frame in listOf(render(1440, 1280, winter), render(1440, 1280, snow), render(1440, 1280, snow, 35f))) {
			try {
				for ((x, y) in listOf(226 to 1013, 1158 to 1100)) {
					val exposed = (x - 16..x + 16).count { col ->
						(y - 6..y + 6).any { row -> Color.green(frame.getPixel(col, row)) < 155 }
					}

					assertTrue("lost branch near $x,$y ($exposed columns)", exposed >= 24)
				}
			} finally {
				frame.recycle()
			}
		}
	}

	@Test
	fun wideningTheSnowyMeadowRevealsMoreDriftsWithoutStretchingThem() {
		layer.prewarm(TreeSeason.WINTER)
		val snow = clear.copy(treeSeason = TreeSeason.WINTER, precipitation = Precipitation(PrecipitationKind.SNOW, 1f, 1f))
		val narrow = render(720, 640, snow)
		val wide = render(1200, 640, snow)
		try {
			for (y in 470 until 640 step 9) {
				for (x in 0 until 720 step 7) {
					assertEquals("snow drift at $x,$y", narrow.getPixel(x, y), wide.getPixel(x + 240, y))
				}
			}
		} finally {
			narrow.recycle()
			wide.recycle()
		}
	}

	@Test
	fun tallPhoneKeepsOriginalMeadowAndCrownGeometry() {
		layer.prewarm(TreeSeason.WINTER)
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, sunVisible = false)
		val actual = render(360, 780, winter)
		val expected = createBitmap(360, 780)
		val options = BitmapFactory.Options().apply { inScaled = false }
		val meadow = BitmapFactory.decodeResource(resources, R.drawable.lone_tree_meadow_winter, options)!!
		val crown = BitmapFactory.decodeResource(resources, R.drawable.lone_tree_crown_winter, options)!!
		try {
			val canvas = Canvas(expected)
			val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
			SceneryLighting(SceneryPlane.NEAR).applyTo(paint, winter)
			canvas.drawBitmap(meadow, null, RectF(0f, 1600f * 780f / 2560f, 360f, 780f), paint)
			val crownTop = 1804f * 780f / 2560f - 85f
			canvas.drawBitmap(crown, null, RectF(121.25f, crownTop, 238.75f, crownTop + 86.25f), paint)
			assertTrue("tall screens retain the portrait composition without winter wildflowers", expected.sameAs(actual))
		} finally {
			meadow.recycle()
			crown.recycle()
			expected.recycle()
			actual.recycle()
		}
	}

	@Test
	fun liftingTheMeadowKeepsFlowersInTheNewForeground() {
		val bitmap = createBitmap(360, 640)
		val canvas = Canvas(bitmap)
		canvas.translate(0f, -96f)
		LoneTreeWildflowerLayer().draw(canvas, 360f, 640f, RectF(0f, 400f, 360f, 640f), clear.copy(treeSeason = TreeSeason.SPRING, sceneryVerticalOffset = 0.15f), 0f)
		assertTrue(collectBlossomCoordinates(bitmap).any { it.second > 544 })

		bitmap.recycle()
	}

	@Test
	fun wildflowersAppearAcrossSeasonalMeadowAndStayAbsentInWinter() {
		assertWinterMatchesRawArtwork()

		val springChanges = measureWildflowerDiff(TreeSeason.SPRING)
		val summerChanges = measureWildflowerDiff(TreeSeason.SUMMER)
		val autumnChanges = measureWildflowerDiff(TreeSeason.AUTUMN)
		assertTrue("spring should add sparse wildflowers below the horizon ($springChanges px)", springChanges > 50)
		assertTrue("summer should add sparse wildflowers below the horizon ($summerChanges px)", summerChanges > 50)
		assertTrue("autumn should add fewer muted blooms than spring (autumn=$autumnChanges, spring=$springChanges)", autumnChanges in 10 until springChanges / 2)
	}

	@Test
	fun insectTargetsStayOnVisibleBlossomsInLiftedAndScrolledMeadows() {
		val flowers = LoneTreeWildflowerLayer()
		val bitmap = createBitmap(720, 1280)
		try {
			for (offset in listOf(-0.15f, 0f, 0.15f)) {
				val summer = clear.copy(treeSeason = TreeSeason.SUMMER, beesEnabled = true, sceneryVerticalOffset = offset, windFactor = 0.6f)
				for (left in listOf(0, 720, 1440)) {
					bitmap.eraseColor(Color.TRANSPARENT)
					val canvas = Canvas(bitmap)
					canvas.translate(-left.toFloat(), -1280f * offset)
					flowers.draw(canvas, 2160f, 1280f, RectF(720f, 800f, 1440f, 1280f), summer, 1.5f)
					val targets = flowers.flowerTargets
					val visible = (0 until targets.count).filter { targets.x(it).toInt() - left in 0 until bitmap.width }
					assertTrue("no visible flowers at $left, $offset", visible.isNotEmpty())

					for (index in visible) {
						val x = targets.x(index).toInt() - left
						val y = targets.y(index).toInt()
						assertTrue("target at $x,$y misses its blossom", Color.alpha(bitmap.getPixel(x, y)) > 0)
					}
				}
			}
		} finally {
			bitmap.recycle()
		}
	}

	@Test
	fun aLauncherSwipeDoesNotSwitchFlowerDestinations() {
		val flowers = LoneTreeWildflowerLayer()
		val bitmap = createBitmap(720, 1280)
		val summer = clear.copy(treeSeason = TreeSeason.SUMMER, butterfliesEnabled = true, windFactor = 0.45f)
		fun positions(left: Float): List<Pair<Float, Float>> {
			val canvas = Canvas(bitmap)
			canvas.translate(-left, 0f)
			flowers.draw(canvas, 806f, 1280f, RectF(43f, 800f, 763f, 1280f), summer, 58f)
			val targets = flowers.flowerTargets

			return List(targets.count) { targets.x(it) to targets.y(it) }
		}

		try {
			val initial = positions(0f)
			assertTrue(initial.any { it.first in 86f..720f })
			assertEquals(initial, positions(43f))
			assertEquals(initial, positions(86f))
		} finally {
			bitmap.recycle()
		}
	}

	@Test
	fun leavingTheSummerMeadowClearsInsectTargetsEvenWhileWaitingForArtwork() {
		val params = clear.copy(treeSeason = TreeSeason.SUMMER, beesEnabled = true)
		layer.prewarm(TreeSeason.SPRING)
		layer.prewarm(TreeSeason.SUMMER)
		assertFalse(layer.isMeadowReady(TreeSeason.AUTUMN))

		val canvas = Canvas(createBitmap(360, 640))
		layer.draw(canvas, 360f, 640f, params, null)
		assertTrue(layer.flowerTargets.count > 0)

		layer.draw(canvas, 360f, 640f, params.copy(treeSeason = TreeSeason.AUTUMN), null)
		assertEquals(0, layer.flowerTargets.count)

		layer.draw(canvas, 360f, 640f, params, null)
		layer.draw(canvas, 360f, 640f, params.copy(backdropScene = BackdropScene.VILLAGE), null)
		assertEquals(0, layer.flowerTargets.count)
	}

	@Test
	fun summerPoppiesAndLavenderStayInTheirOwnSeasonAndMoveOnlyInWind() {
		val flowers = LoneTreeWildflowerLayer()
		val summer = clear.copy(treeSeason = TreeSeason.SUMMER, windFactor = 0.6f)
		fun frame(params: SceneParams, time: Float) = createBitmap(720, 1280).also {
			flowers.draw(Canvas(it), 720f, 1280f, RectF(0f, 800f, 720f, 1280f), params, time)
		}

		val first = frame(summer, 0f)
		val later = frame(summer, 1.5f)
		val calm = frame(summer.copy(windFactor = 0f), 0f)
		val disabled = frame(summer.copy(windScale = 0f), 1.5f)
		val spring = frame(clear.copy(treeSeason = TreeSeason.SPRING), 0f)
		try {
			assertTrue("zero intensity must match still air", calm.sameAs(disabled))

			fun hasPoppy(bitmap: Bitmap, x: Int, y: Int): Boolean {
				val pixel = bitmap.getPixel(x, y)

				return Color.alpha(pixel) > 180 && Color.red(pixel) > 170 && Color.green(pixel) < 100
			}

			assertTrue("poppies should sway", (920..1279).any { y -> (0..719).any { x -> hasPoppy(first, x, y) && !hasPoppy(later, x, y) } })
			assertFalse("summer poppies must not carry over to spring", (920..1279).any { y -> (0..719).any { x -> hasPoppy(spring, x, y) } })

			fun hasLavender(bitmap: Bitmap, x: Int, y: Int): Boolean {
				val pixel = bitmap.getPixel(x, y)

				return Color.alpha(pixel) > 150 && Color.blue(pixel) > Color.green(pixel) + 40
			}

			val lavenderRows = 878..903
			val lavenderColumns = 373..410
			assertTrue("lavender belongs between trunk and trail", lavenderRows.any { y -> lavenderColumns.any { x -> hasLavender(first, x, y) && spring.getPixel(x, y) == Color.TRANSPARENT } })
			assertTrue("lavender should sway", lavenderRows.any { y -> lavenderColumns.any { x -> hasLavender(first, x, y) && !hasLavender(later, x, y) } })
		} finally {
			listOf(first, later, calm, disabled, spring).forEach { it.recycle() }
		}
	}

	@Test
	fun summerVergeSwaysOnBothSidesOfTheLiftedTrailWithoutCoveringTheWalkersRoute() {
		val flowers = LoneTreeWildflowerLayer()
		val summer = clear.copy(treeSeason = TreeSeason.SUMMER, windFactor = 0.8f, sceneryVerticalOffset = 0.15f)
		fun frame(time: Float) = createBitmap(360, 640).also {
			val canvas = Canvas(it)
			canvas.translate(0f, -96f)
			flowers.draw(canvas, 360f, 640f, RectF(0f, 400f, 360f, 640f), summer, time)
		}

		val first = frame(0f)
		val later = frame(1.5f)
		try {
			var left = 0
			var right = 0
			for (y in 500..639) {
				// The last 72 pixels of the original meadow now cover 168 pixels.
				val originalY = 568 + (y - 472) * 3 / 7
				val center = trailCenterOnPortrait(originalY)
				val halfWidth = 2 + (originalY - 440) / 5
				for (dx in -3..3) {
					assertEquals("trail at $y", Color.TRANSPARENT, first.getPixel(center + dx, y))
				}

				for (dx in halfWidth..halfWidth + 8) {
					if (first.getPixel(center - dx, y) != later.getPixel(center - dx, y)) {
						left++
					}

					if (first.getPixel(center + dx, y) != later.getPixel(center + dx, y)) {
						right++
					}
				}
			}

			assertTrue("expected windblown tufts on both verges ($left, $right)", left > 60 && right > 60)
		} finally {
			first.recycle()
			later.recycle()
		}
	}

	@Test
	fun calmFoliageMovesButBareBranchesStayStill() {
		for (season in listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)) {
			layer.prewarm(season)
			val params = clear.copy(treeSeason = season, birdFlockSize = BirdFlockSize.OFF)
			val initial = render(720, 1280, params)
			try {
				val moved = (1..24).any { second ->
					val next = render(720, 1280, params, second.toFloat())
					try {
						!initial.sameAs(next)
					} finally {
						next.recycle()
					}
				}

				assertEquals("falling foliage in $season", season != TreeSeason.WINTER, moved)
			} finally {
				initial.recycle()
			}
		}
	}

	@Test
	fun treeBirdsApproachPerchAndRespectFairDaylightGates() {
		layer.prewarm(TreeSeason.WINTER)
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, sunVisible = false, birdFlockSize = BirdFlockSize.SMALL)
		val (approachTime, perchTime) = findBirdSampleTimes(winter)

		assertTrue("expected an active on-screen approach sample", approachTime > 0f)
		assertTrue("expected an active perched sample", perchTime > approachTime)

		val approaching = render(720, 1280, winter, approachTime)
		val perched = render(720, 1280, winter, perchTime)
		val disabled = render(720, 1280, winter.copy(birdFlockSize = BirdFlockSize.OFF), perchTime)
		val nightEnabled = render(720, 1280, winter.copy(dayPhase = DayPhase.NIGHT), perchTime)
		val nightDisabled = render(720, 1280, winter.copy(dayPhase = DayPhase.NIGHT, birdFlockSize = BirdFlockSize.OFF), perchTime)
		val thunderEnabled = render(720, 1280, winter.copy(thunder = true), perchTime)
		val thunderDisabled = render(720, 1280, winter.copy(thunder = true, birdFlockSize = BirdFlockSize.OFF), perchTime)
		try {
			assertFalse("approaching bird must draw on-screen when Birds is enabled", approaching.sameAs(disabled))
			assertFalse("perched bird must draw when Birds is enabled", perched.sameAs(disabled))
			assertFalse("approaching bird must move before perching", approaching.sameAs(perched))
			assertTrue("tree birds must stay absent at night", nightEnabled.sameAs(nightDisabled))
			assertTrue("tree birds must stay absent during thunder", thunderEnabled.sameAs(thunderDisabled))
		} finally {
			approaching.recycle()
			perched.recycle()
			disabled.recycle()
			nightEnabled.recycle()
			nightDisabled.recycle()
			thunderEnabled.recycle()
			thunderDisabled.recycle()
		}
	}

	@Test
	fun fallingLeavesDimWithTheCrownAtNight() {
		layer.prewarm(TreeSeason.AUTUMN)
		val autumn = clear.copy(treeSeason = TreeSeason.AUTUMN, sunVisible = false)
		val day = render(1440, 2560, autumn)
		val later = render(1440, 2560, autumn, 1f)
		val night = render(1440, 2560, autumn.copy(dayPhase = DayPhase.NIGHT, nightBrightnessScale = 0.2f))
		try {
			var coloredPixels = 0
			for (y in 1720 until 1804) {
				for (x in 500 until 940) {
					val pixel = day.getPixel(x, y)
					if (Color.red(pixel) - Color.red(later.getPixel(x, y)) > 25) {
						assertTrue("falling leaves should dim at night", Color.red(night.getPixel(x, y)) < Color.red(pixel) / 2)

						coloredPixels++
					}
				}
			}

			assertTrue(coloredPixels > 0)
		} finally {
			day.recycle()
			later.recycle()
			night.recycle()
		}
	}

	@Test
	fun wildflowersSwayWithWindAndStayStillWhenCalm() {
		layer.prewarm(TreeSeason.SPRING)
		fun meadow(params: SceneParams, time: Float): Bitmap {
			val scene = render(360, 640, params, time)
			try {
				return Bitmap.createBitmap(scene, 0, 455, 360, 185)
			} finally {
				scene.recycle()
			}
		}

		val calm = clear.copy(treeSeason = TreeSeason.SPRING, windFactor = 0f)
		val calmFirst = meadow(calm, 0f)
		val calmSecond = meadow(calm, 1.5f)
		val windy = clear.copy(treeSeason = TreeSeason.SPRING, windFactor = 0.6f)
		val windyFirst = meadow(windy, 0f)
		val windyRepeat = meadow(windy, 0f)
		val windySecond = meadow(windy, 1.5f)
		try {
			assertTrue("calm wildflowers must not drift over time", calmFirst.sameAs(calmSecond))
			assertTrue("fixed frame time must be deterministic", windyFirst.sameAs(windyRepeat))
			assertFalse("windy wildflowers must sway between frames", windyFirst.sameAs(windySecond))
		} finally {
			calmFirst.recycle()
			calmSecond.recycle()
			windyFirst.recycle()
			windyRepeat.recycle()
			windySecond.recycle()
		}
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun hardwareWildflowersMatchFreshFramesAfterResizingAndScrollingBetweenSeasons() {
		val layer = LoneTreeWildflowerLayer()
		HardwareFrameCapture(360, 640).use { capture ->
			fun frame(flowers: LoneTreeWildflowerLayer, season: TreeSeason, height: Float, left: Int, time: Float) = capture.capture { canvas ->
				canvas.translate(-left.toFloat(), 0f)
				val halfWidth = height * (720f / 2560f)
				val meadow = RectF(540f - halfWidth, height * 0.625f, 540f + halfWidth, height)
				flowers.draw(canvas, 1080f, height, meadow, clear.copy(treeSeason = season, windFactor = 0.6f), time)
			}

			val first = frame(layer, TreeSeason.SPRING, 640f, 360, 0f)
			assertTrue(collectBlossomCoordinates(first).isNotEmpty())
			assertFalse(first.sameAs(frame(layer, TreeSeason.SPRING, 640f, 360, 1.5f)))

			val summer = frame(layer, TreeSeason.SUMMER, 640f, 360, 0f)
			assertFalse(first.sameAs(summer))
			assertTrue(summer.sameAs(frame(LoneTreeWildflowerLayer(), TreeSeason.SUMMER, 640f, 360, 0f)))

			val autumn = frame(layer, TreeSeason.AUTUMN, 480f, 180, 1f)
			assertTrue(autumn.sameAs(frame(LoneTreeWildflowerLayer(), TreeSeason.AUTUMN, 480f, 180, 1f)))
			assertTrue(frame(layer, TreeSeason.SPRING, 96f, 360, 1f).sameAs(frame(LoneTreeWildflowerLayer(), TreeSeason.SPRING, 96f, 360, 1f)))
			assertTrue(frame(layer, TreeSeason.WINTER, 640f, 720, 1f).sameAs(createBitmap(360, 640)))
			assertTrue(first.sameAs(frame(layer, TreeSeason.SPRING, 640f, 360, 0f)))
		}
	}

	@Test
	fun wildflowerBlossomsFollowNightAndWeatherLighting() {
		val wildflowers = LoneTreeWildflowerLayer()
		val day = renderWildflowers(wildflowers, clear.copy(treeSeason = TreeSeason.SPRING))
		val night = renderWildflowers(wildflowers, clear.copy(treeSeason = TreeSeason.SPRING, dayPhase = DayPhase.NIGHT))
		val overcast = renderWildflowers(wildflowers, clear.copy(treeSeason = TreeSeason.SPRING, cloudiness = 1f))

		try {
			val blossomPixels = collectBlossomCoordinates(day)
			assertTrue("expected opaque daytime blossom pixels (found ${blossomPixels.size})", blossomPixels.size >= 40)

			val dayLuminance = averageLuminance(day, blossomPixels)
			val nightLuminance = averageLuminance(night, blossomPixels)
			val overcastLuminance = averageLuminance(overcast, blossomPixels)
			val dayChroma = averageChroma(day, blossomPixels)
			val overcastChroma = averageChroma(overcast, blossomPixels)

			assertTrue("night lighting must darken wildflower blossoms (day=$dayLuminance, night=$nightLuminance)", nightLuminance < dayLuminance * 0.55f)
			assertTrue("overcast lighting must dim wildflower blossoms (day=$dayLuminance, overcast=$overcastLuminance)", overcastLuminance < dayLuminance * 0.9f)
			assertTrue("overcast lighting must desaturate wildflower blossoms (day=$dayChroma, overcast=$overcastChroma)", overcastChroma < dayChroma)
		} finally {
			day.recycle()
			night.recycle()
			overcast.recycle()
		}
	}

	@Test
	fun evictedSeasonsCanBePreparedAgainWithoutDisplacingRecentlyDrawnArtwork() {
		layer.prewarm(TreeSeason.SPRING)
		layer.prewarm(TreeSeason.SUMMER)
		val spring = render(360, 640, clear)
		try {
			layer.prewarm(TreeSeason.AUTUMN)
			assertTrue(layer.isTextureReady(TreeSeason.SPRING))
			assertTrue(layer.isTextureReady(TreeSeason.AUTUMN))
			assertFalse(layer.isTextureReady(TreeSeason.SUMMER))
			layer.prewarm(TreeSeason.SUMMER)
			val summer = render(360, 640, clear.copy(treeSeason = TreeSeason.SUMMER))
			try {
				assertFalse(spring.sameAs(summer))
				assertEquals(255, Color.alpha(summer.getPixel(180, 639)))
			} finally {
				summer.recycle()
			}
		} finally {
			spring.recycle()
		}
	}

	@Test
	fun evictionDoesNotRecycleArtworkAlreadyBeingDrawn() {
		layer.prewarm(TreeSeason.SPRING)
		val bitmap = createBitmap(360, 640)
		var evicted = false
		val canvas = object : Canvas(bitmap) {
			override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) {
				if (!evicted) {
					evicted = true
					layer.prewarm(TreeSeason.SUMMER)
					layer.prewarm(TreeSeason.AUTUMN)
				}

				super.drawBitmap(bitmap, src, dst, paint)
			}
		}

		try {
			layer.draw(canvas, 360f, 640f, clear, smokeAge = null)
			assertFalse(layer.isTextureReady(TreeSeason.SPRING))
			assertEquals(255, Color.alpha(bitmap.getPixel(180, 639)))
		} finally {
			bitmap.recycle()
		}
	}

	@Test
	fun seasonsAndLightingChangePixelsWithoutFillingTheSky() {
		val seasons = listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)
		val frames = seasons.map { season ->
			layer.prewarm(season)
			render(360, 640, clear.copy(treeSeason = season))
		}

		layer.prewarm(TreeSeason.SPRING)
		val night = render(360, 640, clear.copy(treeSeason = TreeSeason.SPRING, dayPhase = DayPhase.NIGHT))
		try {
			for (index in 1 until frames.size) {
				assertFalse("seasons must render different artwork", frames[0].sameAs(frames[index]))
			}

			assertFalse("night must grade the artwork", frames[0].sameAs(night))
			assertEquals(0, Color.alpha(night.getPixel(0, 0)))
		} finally {
			frames.forEach { it.recycle() }
			night.recycle()
		}
	}

	@Test
	fun castShadowMovesOppositeTheSunWithoutChangingTheSky() {
		layer.prewarm(TreeSeason.SPRING)
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			val east = render(width, height, clear.copy(sunHorizontalPosition = 0f))
			val west = render(width, height, clear.copy(sunHorizontalPosition = 1f))
			var moment = 0L
			try {
				for (y in 0 until height) {
					for (x in 0 until width) {
						val difference = Color.green(west.getPixel(x, y)) - Color.green(east.getPixel(x, y))
						if (difference != 0) {
							assertTrue("shadow above roots at $x,$y", y >= height * 0.70f)

							moment += difference * (x - width / 2)
						}
					}
				}

				assertTrue("expected darker grass opposite the Sun", moment > 0L)
			} finally {
				east.recycle()
				west.recycle()
			}
		}
	}

	private fun findBirdSampleTimes(params: SceneParams): Pair<Float, Float> {
		val birds = LoneTreeBirds()
		var approachTime = -1f
		for (tick in 0..480) {
			val time = tick * 0.1f
			birds.update(params, time)
			val visitor = birds.visitors[0]
			if (approachTime < 0f && isOnScreenApproach(visitor)) {
				approachTime = time
			}

			if (visitor.perched && visitor.opacity == 1f) {
				return approachTime to time
			}
		}

		return approachTime to -1f
	}

	private fun isOnScreenApproach(visitor: LoneTreeBirds.Visitor) =
		!visitor.perched && visitor.opacity > 0f && visitor.x in 40f..430f

	private fun groundedPixels(bitmap: Bitmap): BooleanArray {
		val width = bitmap.width
		val visited = BooleanArray(width * bitmap.height)
		val queue = IntArray(visited.size)
		var start = 0
		var end = 0
		for (x in 0 until width) {
			val index = (bitmap.height - 1) * width + x
			visited[index] = true
			queue[end++] = index
		}

		while (start < end) {
			val index = queue[start++]
			val x = index % width
			val y = index / width
			for (nearY in maxOf(0, y - 1)..minOf(bitmap.height - 1, y + 1)) {
				for (nearX in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
					val neighbor = nearY * width + nearX
					if (!visited[neighbor] && Color.alpha(bitmap.getPixel(nearX, nearY)) >= 240) {
						visited[neighbor] = true
						queue[end++] = neighbor
					}
				}
			}
		}

		return visited
	}

	private fun assertRidgesBlockSky(bitmap: Bitmap, texture: String) {
		val ridgeHeight = 180
		val pixels = IntArray(bitmap.width * ridgeHeight)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, ridgeHeight)
		for (x in 0 until bitmap.width) {
			assertEquals("$texture must not contain sky", 0, Color.alpha(pixels[x]))

			val skyline = (1 until ridgeHeight).first { y -> Color.alpha(pixels[y * bitmap.width + x]) > 0 }
			assertTrue("$texture missing distant ridge at x=$x", skyline < 90)
			assertTrue("$texture leaks sky below the feathered edge at x=$x", (skyline + 4 until ridgeHeight).all { y -> Color.alpha(pixels[y * bitmap.width + x]) == 255 })
		}
	}

	private fun assertWinterMatchesRawArtwork() {
		val winter = clear.copy(treeSeason = TreeSeason.WINTER, sunVisible = false)
		layer.prewarm(TreeSeason.WINTER)
		val rendered = render(360, 640, winter)
		val raw = renderRawPortrait(winter, R.drawable.lone_tree_meadow_winter, R.drawable.lone_tree_crown_winter)
		try {
			assertTrue("winter snow must show no wildflowers", raw.sameAs(rendered))
		} finally {
			rendered.recycle()
			raw.recycle()
		}
	}

	private fun measureWildflowerDiff(season: TreeSeason): Int {
		val params = clear.copy(treeSeason = season, sunVisible = false)
		val (meadowId, crownId) = when (season) {
			TreeSeason.AUTO, TreeSeason.SPRING -> R.drawable.lone_tree_meadow_spring to R.drawable.lone_tree_crown_spring
			TreeSeason.SUMMER -> R.drawable.lone_tree_meadow_summer to R.drawable.lone_tree_crown_summer
			TreeSeason.AUTUMN -> R.drawable.lone_tree_meadow_autumn to R.drawable.lone_tree_crown_autumn
			TreeSeason.WINTER -> R.drawable.lone_tree_meadow_winter to R.drawable.lone_tree_crown_winter
		}

		layer.prewarm(season)
		val rendered = render(360, 640, params)
		val raw = renderRawPortrait(params, meadowId, crownId)
		try {
			return countMeadowDiffAndAssertExclusions(raw, rendered, season)
		} finally {
			rendered.recycle()
			raw.recycle()
		}
	}

	private fun countMeadowDiffAndAssertExclusions(raw: Bitmap, rendered: Bitmap, season: TreeSeason): Int {
		val lavender = if (season == TreeSeason.SUMMER) { Rect(184, 437, 207, 452) } else { Rect() }
		var changed = 0
		for (y in 0 until raw.height) {
			for (x in 0 until raw.width) {
				if (raw.getPixel(x, y) != rendered.getPixel(x, y)) {
					assertTrue("only the summer bush can rise above the tree base ($x,$y)", y >= 452 || lavender.contains(x, y))

					changed++
				}
			}

			if (y >= 460) {
				val centerX = trailCenterOnPortrait(y)
				for (dx in -2..2) {
					val x = centerX + dx
					assertEquals("wildflowers must avoid dirt path center at ($x, $y)", raw.getPixel(x, y), rendered.getPixel(x, y))
				}
			}
		}

		return changed
	}

	private fun trailCenterOnPortrait(y: Int): Int {
		val refY = y * 4f
		val z = (refY - 1760f) / 800f
		val refX = 956f - 232f * z / (z + 0.08f) - 420f * z * z

		return (refX * 0.25f).toInt()
	}

	private fun renderRawPortrait(params: SceneParams, meadowRes: Int, crownRes: Int): Bitmap {
		val expected = createBitmap(360, 640)
		val options = BitmapFactory.Options().apply { inScaled = false }
		val meadow = BitmapFactory.decodeResource(resources, meadowRes, options)!!
		val crown = BitmapFactory.decodeResource(resources, crownRes, options)!!
		try {
			val canvas = Canvas(expected)
			val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
			SceneryLighting(SceneryPlane.NEAR).applyTo(paint, params)
			canvas.drawBitmap(meadow, null, RectF(0f, 400f, 360f, 640f), paint)
			val crownBounds = RectF(121.25f, 451f - 85f, 238.75f, 451f - 85f + 86.25f)
			canvas.drawBitmap(crown, null, crownBounds, paint)
			LoneTreeFoliageLayer().draw(canvas, crownBounds, params, 0f, paint.colorFilter)
		} finally {
			meadow.recycle()
			crown.recycle()
		}

		return expected
	}

	private fun renderWildflowers(wildflowers: LoneTreeWildflowerLayer, params: SceneParams): Bitmap {
		val bitmap = createBitmap(360, 640)
		wildflowers.draw(Canvas(bitmap), 360f, 640f, RectF(0f, 400f, 360f, 640f), params, timeSeconds = 0f)

		return bitmap
	}

	private fun collectBlossomCoordinates(bitmap: Bitmap): List<Pair<Int, Int>> {
		val coordinates = ArrayList<Pair<Int, Int>>()
		for (y in 455 until bitmap.height) {
			for (x in 0 until bitmap.width) {
				if (isDaytimeBlossomPixel(bitmap.getPixel(x, y))) {
					coordinates.add(x to y)
				}
			}
		}

		return coordinates
	}

	private fun isDaytimeBlossomPixel(pixel: Int) =
		Color.alpha(pixel) == 255 && maxOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel)) > 150

	private fun averageLuminance(bitmap: Bitmap, coordinates: List<Pair<Int, Int>>): Float {
		var total = 0f
		for ((x, y) in coordinates) {
			val pixel = bitmap.getPixel(x, y)
			total += 0.299f * Color.red(pixel) + 0.587f * Color.green(pixel) + 0.114f * Color.blue(pixel)
		}

		return total / coordinates.size
	}

	private fun averageChroma(bitmap: Bitmap, coordinates: List<Pair<Int, Int>>): Float {
		var total = 0f
		for ((x, y) in coordinates) {
			val pixel = bitmap.getPixel(x, y)
			val red = Color.red(pixel)
			val green = Color.green(pixel)
			val blue = Color.blue(pixel)
			total += maxOf(red, green, blue) - minOf(red, green, blue)
		}

		return total / coordinates.size
	}

	private fun render(width: Int, height: Int, params: SceneParams, timeSeconds: Float = 0f): Bitmap {
		val bitmap = createBitmap(width, height)
		layer.draw(Canvas(bitmap), width.toFloat(), height.toFloat(), params, smokeAge = null, animationTimeNanos = (timeSeconds * 1e9).toLong())

		return bitmap
	}
}
