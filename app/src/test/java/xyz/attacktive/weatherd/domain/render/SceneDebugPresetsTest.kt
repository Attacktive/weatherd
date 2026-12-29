package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdAppearanceInterval
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.CustomSkyGradient
import xyz.attacktive.weatherd.domain.model.DEFAULT_SUN_HORIZONTAL_POSITION
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.HolidayCelebration
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SkyGradientDirection
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle

class SceneDebugPresetsTest {
	@Test
	fun `simulation clamps scenery height independently of sky position`() {
		val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, sceneryVerticalOffset = -1f)
		assertEquals(-0.15f, params.sceneryVerticalOffset, 0f)
		assertEquals(backdropSignature(params), backdropSignature(params.copy(sceneryVerticalOffset = 0f)))

		val photo = params.copy(backdropScene = BackdropScene.PHOTO)
		assertFalse(backdropSignature(photo, true) == backdropSignature(photo.copy(sceneryVerticalOffset = 0f), true))
	}

	@Test
	fun `summer meadow visitors affect only the foreground and bees require a dry day`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }
		val original = debugSceneParams(preset, DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER)
		val meadow = debugSceneParams(preset, DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE, treeSeason = TreeSeason.SUMMER, beesEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true)
		assertEquals(original.copy(beesEnabled = true, woodenBenchEnabled = true, walkerBenchVisitEnabled = true), meadow)
		assertEquals(backdropSignature(original), backdropSignature(meadow))
		assertFalse(showsBees(original))
		assertTrue(showsBees(meadow))
		assertFalse(showsBees(meadow.copy(dayPhase = DayPhase.DUSK)))
		assertFalse(showsBees(meadow.copy(dayPhase = DayPhase.NIGHT)))
		assertFalse(showsBees(meadow.copy(dayPhase = DayPhase.DAWN)))
		assertFalse(showsBees(meadow.copy(backdropScene = BackdropScene.VILLAGE)))
		assertFalse(showsBees(meadow.copy(treeSeason = TreeSeason.SPRING)))
		assertFalse(showsBees(meadow.copy(fogDensity = 0.1f)))
		assertFalse(showsBees(meadow.copy(thunder = true)))

		for (condition in listOf("RAIN", "SNOW", "SLEET")) {
			val weather = debugSceneParams(SCENE_PRESETS.first { it.name == condition }, DayPhase.DAY)
			assertFalse(condition, showsBees(meadow.copy(precipitation = weather.precipitation)))
		}
	}

	@Test
	fun `simulated swing changes only the foreground`() {
		val original = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE)
		val swing = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE, woodenSwingEnabled = true)

		assertFalse(original.woodenSwingEnabled)
		assertTrue(swing.woodenSwingEnabled)
		assertEquals(backdropSignature(original), backdropSignature(swing))
	}

	@Test
	fun `simulated path walker changes only the foreground`() {
		val original = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE)
		val walker = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE, loneTreeWalkerEnabled = true, walkerPauseSeconds = 68, walkerSwingVisitEnabled = true)

		assertFalse(original.loneTreeWalkerEnabled)
		assertEquals(45, original.walkerPauseSeconds)
		assertFalse(original.walkerSwingVisitEnabled)
		assertTrue(walker.loneTreeWalkerEnabled)
		assertEquals(75, walker.walkerPauseSeconds)
		assertTrue(walker.walkerSwingVisitEnabled)
		assertEquals(backdropSignature(original), backdropSignature(walker))
	}

	@Test
	fun `simulated grandparents leave the sky and other Village options alone`() {
		val plain = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.VILLAGE)
		val seated = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.VILLAGE, villageGrandparentsEnabled = true)
		assertFalse(plain.villageGrandparentsEnabled)
		assertTrue(seated.villageGrandparentsEnabled)
		assertFalse(seated.villageAnimalsEnabled)
		assertFalse(seated.loneTreeWalkerEnabled)
		assertEquals(backdropSignature(plain), backdropSignature(seated))
	}

	@Test
	fun `simulated village animals change only the foreground`() {
		val original = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.VILLAGE)
		val pets = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.VILLAGE, villageAnimalsEnabled = true)

		assertFalse(original.villageAnimalsEnabled)
		assertTrue(pets.villageAnimalsEnabled)
		assertEquals(backdropSignature(original), backdropSignature(pets))
	}

	@Test
	fun `christmas celebration dresses foreground evergreen across every day phase without altering backdrop`() {
		for (phase in DayPhase.entries) {
			val plain = debugSceneParams(SCENE_PRESETS.first(), phase, treesEnabled = true, treeStyle = TreeStyle.EVERGREEN)
			val festive = debugSceneParams(SCENE_PRESETS.first(), phase, treesEnabled = true, treeStyle = TreeStyle.EVERGREEN, holidayCelebration = HolidayCelebration.CHRISTMAS)
			assertFalse(phase.name, plain.christmasTreeEnabled)
			assertTrue(phase.name, festive.christmasTreeEnabled)
			assertEquals(phase.name, if (phase == DayPhase.NIGHT) HolidayCelebration.CHRISTMAS else HolidayCelebration.NONE, festive.holidayCelebration)
			assertEquals(phase.name, backdropSignature(plain), backdropSignature(festive))
		}

		for (holiday in listOf(HolidayCelebration.NONE, HolidayCelebration.HALLOWEEN, HolidayCelebration.NEW_YEAR, HolidayCelebration.BIRTHDAY)) {
			val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.NIGHT, treesEnabled = true, treeStyle = TreeStyle.EVERGREEN, holidayCelebration = holiday)
			assertFalse(holiday.name, params.christmasTreeEnabled)
		}
	}

	@Test
	fun `simulated grass stays independent of the backdrop and foreground trees`() {
		for (scene in BackdropScene.entries) {
			val bare = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, backdropScene = scene)
			val meadow = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, backdropScene = scene, grassEnabled = true, grassHeightScale = 0.4f, grassDensityScale = 1.8f, grassMovementScale = 0.7f)
			assertFalse(bare.grassEnabled)
			assertEquals(bare.copy(grassEnabled = true, grassHeightScale = 0.4f, grassDensityScale = 1.8f, grassMovementScale = 0.7f), meadow)
			assertEquals(backdropSignature(bare), backdropSignature(meadow))
		}
	}

	@Test
	fun `simulator preserves an eligible smoke slot for daylight rendering`() {
		val clear = SCENE_PRESETS.first { it.name == "CLEAR" }
		val day = debugSceneParams(clear, DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE, countrysideSmokeSlotStartEpochSeconds = 100L)

		assertEquals(4f, countrysideSmokeAgeSeconds(day, 104_000L))
		assertEquals(null, countrysideSmokeAgeSeconds(day.copy(dayPhase = DayPhase.NIGHT), 104_000L))
	}

	@Test
	fun `fireflies glow only through the night in spring and summer`() {
		val night = debugSceneParams(SCENE_PRESETS.first { it.name == "CLEAR" }, DayPhase.NIGHT, firefliesEnabled = true, treeSeason = TreeSeason.SUMMER)
		assertEquals(1f, fireflyVisibility(night), 0f)
		assertEquals(1f, fireflyVisibility(night.copy(treeSeason = TreeSeason.SPRING)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(treeSeason = TreeSeason.AUTUMN)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(treeSeason = TreeSeason.WINTER)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(firefliesEnabled = false)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(dayPhase = DayPhase.DAY)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.5f)), 0f)
		assertEquals(1f, fireflyVisibility(night.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f)), 0f)
		assertEquals(1f, fireflyVisibility(night.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0f)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.6f)), 0f)
		val easing = fireflyVisibility(night.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.85f))
		assertTrue(easing > 0f && easing < 1f)
	}

	@Test
	fun `fireflies hide in rain, snow, fog, thunder, and strong wind but ignore cloud cover`() {
		val night = debugSceneParams(SCENE_PRESETS.first { it.name == "CLEAR" }, DayPhase.NIGHT, firefliesEnabled = true, treeSeason = TreeSeason.SUMMER)
		assertEquals(0f, fireflyVisibility(night.copy(fogDensity = 0.3f)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(thunder = true)), 0f)
		assertEquals(0f, fireflyVisibility(night.copy(windFactor = 0.6f)), 0f)
		assertEquals(1f, fireflyVisibility(night.copy(windFactor = 0.5f)), 0f)
		assertEquals(1f, fireflyVisibility(night.copy(cloudiness = 1f, cloudLayers = null)), 0f)

		for (condition in listOf("RAIN", "SNOW")) {
			val weather = debugSceneParams(SCENE_PRESETS.first { it.name == condition }, DayPhase.NIGHT)
			assertEquals(condition, 0f, fireflyVisibility(night.copy(precipitation = weather.precipitation)), 0f)
		}
	}

	@Test
	fun `ground haze peaks at dawn, softens at night, disappears in daylight, and attenuates with fog or humidity`() {
		val dawn = debugSceneParams(SCENE_PRESETS.first { it.name == "CLEAR" }, DayPhase.DAWN, groundHazeEnabled = true)
		val maximum = debugSceneParams(SCENE_PRESETS.first { it.name == "CLEAR" }, DayPhase.DAWN, groundHazeEnabled = true, groundHazeIntensityScale = 2f)
		assertEquals(2f, maximum.groundHazeIntensityScale, 0f)
		assertEquals(2f, groundHazeVisibility(maximum), 0.0001f)
		assertEquals(0f, groundHazeVisibility(maximum.copy(groundHazeIntensityScale = 0f)), 0f)
		assertEquals(0f, groundHazeVisibility(maximum.copy(dayPhase = DayPhase.DAY)), 0f)

		val dawnPeak = groundHazeVisibility(dawn)
		val night = groundHazeVisibility(dawn.copy(dayPhase = DayPhase.NIGHT))

		assertEquals(1f, dawnPeak, 0.0001f)
		assertTrue(night > 0f && night < dawnPeak)
		assertEquals(0f, groundHazeVisibility(dawn.copy(groundHazeEnabled = false)), 0f)
		assertEquals(0f, groundHazeVisibility(dawn.copy(dayPhase = DayPhase.DAY)), 0f)
		assertEquals(0f, groundHazeVisibility(dawn.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.5f)), 0f)
		assertEquals(night, groundHazeVisibility(dawn.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f)), 0.0001f)
		assertEquals(night, groundHazeVisibility(dawn.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0f)), 0.0001f)
		assertEquals(0f, groundHazeVisibility(dawn.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.9f)), 0f)

		val humid = groundHazeVisibility(dawn.copy(humidityHazeDensity = 0.25f))
		assertTrue(humid > 0f && humid < dawnPeak)
		assertEquals(0f, groundHazeVisibility(dawn.copy(fogDensity = 0.75f)), 0f)
		assertEquals(0f, groundHazeVisibility(dawn.copy(fogDensity = 1f)), 0f)
	}

	@Test
	fun `butterflies require dry daylight regardless of cloud cover, birds, or visible sun`() {
		val clear = debugSceneParams(SCENE_PRESETS.first { it.name == "CLEAR" }, DayPhase.DAY, butterfliesEnabled = true, birdFlockSize = BirdFlockSize.OFF, sunVisible = false)
		assertTrue(showsButterflies(clear.copy(treeSeason = TreeSeason.SPRING)))
		assertTrue(showsButterflies(clear.copy(treeSeason = TreeSeason.SUMMER)))
		assertTrue(showsButterflies(clear.copy(treeSeason = TreeSeason.AUTUMN)))
		assertFalse(showsButterflies(clear.copy(treeSeason = TreeSeason.WINTER)))
		assertTrue(showsButterflies(clear.copy(dayPhase = DayPhase.DAWN)))
		assertTrue(showsButterflies(clear.copy(dayPhase = DayPhase.DUSK)))
		assertFalse(showsButterflies(clear.copy(butterfliesEnabled = false)))
		assertFalse(showsButterflies(clear.copy(dayPhase = DayPhase.NIGHT)))
		assertFalse(showsButterflies(clear.copy(fogDensity = 0.3f)))
		assertFalse(showsButterflies(clear.copy(thunder = true)))
		assertTrue(showsButterflies(clear.copy(cloudiness = 0.3f, cloudLayers = null, cloudCountScale = 2f)))
		assertTrue(showsButterflies(clear.copy(cloudiness = 0.9f, cloudLayers = null, cloudCountScale = 0.5f)))
		assertTrue(showsButterflies(clear.copy(cloudiness = 1f, cloudLayers = SceneCloudLayers(low = 1f, mid = 1f, high = 1f))))

		for (condition in listOf("RAIN", "SNOW", "SLEET")) {
			val weather = debugSceneParams(SCENE_PRESETS.first { it.name == condition }, DayPhase.DAY, butterfliesEnabled = true)
			assertFalse(condition, showsButterflies(clear.copy(precipitation = weather.precipitation)))
		}
	}

	@Test
	fun `sky greetings reach every backdrop without changing simulated weather or cached pixels`() {
		val greeting = SkyGreeting(42, "BUONASERA", 7, verticalPosition = 0.12f)
		for (scene in BackdropScene.entries) {
			val ordinary = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, backdropScene = scene)
			val enabled = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, backdropScene = scene, skyGreeting = greeting)

			assertEquals(ordinary.copy(skyGreeting = greeting), enabled)
			assertEquals(backdropSignature(ordinary), backdropSignature(enabled))
		}
	}

	@Test
	fun `birthday greeting reaches all simulated presets without changing weather or backdrop`() {
		for (preset in SCENE_PRESETS) {
			for (phase in DayPhase.entries) {
				val ordinary = debugSceneParams(preset, phase)
				val birthday = debugSceneParams(preset, phase, holidayCelebration = HolidayCelebration.BIRTHDAY, birthdayGreeting = "Buon compleanno!")
				val expected = if (phase == DayPhase.NIGHT) {
					HolidayCelebration.BIRTHDAY
				} else {
					HolidayCelebration.NONE
				}

				assertEquals(expected, birthday.holidayCelebration)
				assertEquals("Buon compleanno!", birthday.birthdayGreeting)
				assertEquals(ordinary.copy(holidayCelebration = expected, birthdayGreeting = birthday.birthdayGreeting), birthday)
				assertEquals(backdropSignature(ordinary), backdropSignature(birthday))
			}
		}
	}

	@Test
	fun `tree seasons preserve simulator weather and backdrop signature`() {
		val preset = SCENE_PRESETS.first { it.name == "OVERCAST" }

		val original = debugSceneParams(preset, DayPhase.DUSK, treesEnabled = true, treeSeason = TreeSeason.SPRING)
		for (season in TreeSeason.entries) {
			val candidate = debugSceneParams(preset, DayPhase.DUSK, treesEnabled = true, treeSeason = season)
			assertEquals(season, candidate.treeSeason)
			assertEquals(original.copy(treeSeason = season), candidate)
			assertEquals(backdropSignature(original), backdropSignature(candidate))
		}
	}

	@Test
	fun `lone tree and season survive debug scene generation`() {
		for (season in listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)) {
			val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DAY, backdropScene = BackdropScene.LONE_TREE, treeSeason = season)
			assertEquals(BackdropScene.LONE_TREE, params.backdropScene)
			assertEquals(season, params.treeSeason)
		}
	}

	@Test
	fun `village and season survive debug scene generation`() {
		for (season in listOf(TreeSeason.SPRING, TreeSeason.SUMMER, TreeSeason.AUTUMN, TreeSeason.WINTER)) {
			val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, backdropScene = BackdropScene.VILLAGE, treeSeason = season)
			assertEquals(BackdropScene.VILLAGE, params.backdropScene)
			assertEquals(season, params.treeSeason)
		}
	}

	@Test
	fun `holiday visitors leave simulated weather and cached backdrop unchanged`() {
		val preset = SCENE_PRESETS.first { it.name == "SNOW" }

		val ordinary = debugSceneParams(preset, DayPhase.NIGHT)
		val christmas = debugSceneParams(preset, DayPhase.NIGHT, holidayCelebration = HolidayCelebration.CHRISTMAS)

		assertEquals(HolidayCelebration.CHRISTMAS, christmas.holidayCelebration)
		assertEquals(ordinary.precipitation, christmas.precipitation)
		assertEquals(backdropSignature(ordinary), backdropSignature(christmas))
	}

	@Test
	fun `defaults preserve declared wind factor and default scales across every preset`() {
		for (preset in SCENE_PRESETS) {
			val params = debugSceneParams(preset, DayPhase.DAY)

			assertEquals(preset.windFactor, params.windFactor, 0.0001f)
			assertEquals(preset.cloudLayers, params.cloudLayers)
			assertEquals(1f, params.precipitationScale, 0.0001f)
			assertFalse(params.glassDropletsEnabled)
			assertEquals(0f, params.wallpaperDimmingStrength, 0.0001f)
			assertEquals(0f, params.statusBarShadeStrength, 0.0001f)
			assertEquals(1f, params.windScale, 0.0001f)
			assertEquals(1f, params.cloudScale, 0.0001f)
			assertEquals(1f, params.cloudSizeScale, 0.0001f)
			assertEquals(1f, params.cloudCountScale, 0.0001f)
			assertEquals(1f, params.cloudContrastScale, 0.0001f)
			assertEquals(1f, params.skyBrightnessScale, 0.0001f)
			assertEquals(1f, params.nightBrightnessScale, 0.0001f)
			assertEquals(1f, params.skySaturationScale, 0.0001f)
			assertEquals(SkyColorPreset.NATURAL, params.skyColorPreset)
			assertEquals(0.5f, params.moonPhase, 0.0001f)
			assertTrue(params.sunVisible)
			assertTrue(params.moonVisible)
			assertEquals(1f, params.sunSizeScale, 0.0001f)
			assertEquals(1f, params.moonSizeScale, 0.0001f)
			assertEquals(SunColorPreset.NATURAL, params.sunColorPreset)
			assertEquals(SunStyle.CLASSIC, params.sunStyle)
			assertEquals(SunbeamMode.THROUGH_CLOUDS, params.sunbeamMode)
			assertTrue(params.lensFlareEnabled)
			assertEquals(0.5f, params.celestialProgress, 0.0001f)
		}
	}

	@Test
	fun `existing persisted preset indices remain stable`() {
		val persistedPresetNames = listOf(
			"CLEAR",
			"MOSTLY CLEAR",
			"PARTLY CLOUDY",
			"OVERCAST",
			"FOG",
			"DRIZZLE",
			"RAIN",
			"HEAVY RAIN",
			"SLEET",
			"SNOW",
			"HEAVY SNOW",
			"THUNDERSTORM"
		)

		assertEquals(persistedPresetNames, SCENE_PRESETS.take(persistedPresetNames.size).map { it.name })
	}

	@Test
	fun `equal total cloud presets preserve distinct altitude profiles`() {
		val low = debugSceneParams(SCENE_PRESETS.first { it.name == "LOW CLOUDS" }, DayPhase.DAY)
		val mid = debugSceneParams(SCENE_PRESETS.first { it.name == "MID CLOUDS" }, DayPhase.DAY)
		val high = debugSceneParams(SCENE_PRESETS.first { it.name == "HIGH CLOUDS" }, DayPhase.DAY)

		assertEquals(0.8f, low.cloudiness, 0.0001f)
		assertEquals(0.8f, mid.cloudiness, 0.0001f)
		assertEquals(0.8f, high.cloudiness, 0.0001f)
		assertEquals(0.8f, low.cloudLayers!!.low, 0.0001f)
		assertEquals(0.8f, mid.cloudLayers!!.mid, 0.0001f)
		assertEquals(0.8f, high.cloudLayers!!.high, 0.0001f)
	}

	@Test
	fun `non-default precipitation scale reaches scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "RAIN" }

		val params = debugSceneParams(preset, DayPhase.DAY, precipitationScale = 1.8f)

		assertEquals(1.8f, params.precipitationScale, 0.0001f)
	}

	@Test
	fun `rain-on-glass preference reaches scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "RAIN" }

		val params = debugSceneParams(preset, DayPhase.DAY, glassDropletsEnabled = true)

		assertTrue(params.glassDropletsEnabled)
	}

	@Test
	fun `frost opt-in reaches simulated snowfall without invalidating the backdrop`() {
		val preset = SCENE_PRESETS.find { it.name == "SNOW" }!!
		val ordinary = debugSceneParams(preset, DayPhase.DAY)
		val frosted = debugSceneParams(preset, DayPhase.DAY, frostOnGlassEnabled = true)

		assertFalse(ordinary.frostOnGlassEnabled)
		assertTrue(frosted.frostOnGlassEnabled)
		assertEquals(backdropSignature(ordinary), backdropSignature(frosted))
	}

	@Test
	fun `tree morphology and visibility leave simulated weather and backdrop caching unchanged`() {
		for (preset in SCENE_PRESETS) {
			val evergreen = debugSceneParams(preset, DayPhase.DAY, treesEnabled = true)
			val broadleaf = debugSceneParams(preset, DayPhase.DAY, treesEnabled = true, treeStyle = TreeStyle.BROADLEAF)
			val disabled = debugSceneParams(preset, DayPhase.DAY, treesEnabled = false, treeStyle = TreeStyle.BROADLEAF)

			assertEquals(TreeStyle.BROADLEAF, broadleaf.treeStyle)
			assertEquals(evergreen.copy(treeStyle = TreeStyle.BROADLEAF), broadleaf)
			assertEquals(broadleaf.copy(treesEnabled = false), disabled)
			assertEquals(backdropSignature(evergreen), backdropSignature(broadleaf))
			assertEquals(backdropSignature(broadleaf), backdropSignature(disabled))
		}
	}

	@Test
	fun `bird preferences preserve simulated weather gates without changing the backdrop`() {
		val clear = SCENE_PRESETS.first { it.name == "CLEAR" }

		val enabled = debugSceneParams(clear, DayPhase.DAY, birdFlockSize = BirdFlockSize.LARGE, birdAppearanceInterval = BirdAppearanceInterval.SECONDS_30)
		val disabled = debugSceneParams(clear, DayPhase.DAY, birdFlockSize = BirdFlockSize.OFF, birdAppearanceInterval = BirdAppearanceInterval.MINUTES_10)
		val night = debugSceneParams(clear, DayPhase.NIGHT, birdFlockSize = BirdFlockSize.LARGE, birdAppearanceInterval = BirdAppearanceInterval.SECONDS_30)
		val rain = debugSceneParams(SCENE_PRESETS.first { it.name == "RAIN" }, DayPhase.DAY, birdFlockSize = BirdFlockSize.LARGE, birdAppearanceInterval = BirdAppearanceInterval.SECONDS_30)

		assertEquals(BirdFlockSize.LARGE, enabled.birdFlockSize)
		assertEquals(BirdAppearanceInterval.SECONDS_30, enabled.birdAppearanceInterval)
		assertTrue(showsBirds(enabled))
		assertFalse(showsBirds(disabled))
		assertFalse(showsBirds(night))
		assertFalse(showsBirds(rain))
		assertEquals(backdropSignature(enabled), backdropSignature(disabled))
	}

	@Test
	fun `non-default wind scale reaches scene params without mutating wind factor`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val params = debugSceneParams(preset, DayPhase.DAY, windScale = 1.5f)

		assertEquals(preset.windFactor, params.windFactor, 0.0001f)
		assertEquals(1.5f, params.windScale, 0.0001f)
	}

	@Test
	fun `non-default cloud scale reaches scene params without mutating cloudiness`() {
		val preset = SCENE_PRESETS.first { it.name == "PARTLY CLOUDY" }

		val params = debugSceneParams(preset, DayPhase.DAY, cloudScale = 0.5f)

		assertEquals(preset.cloudiness, params.cloudiness, 0.0001f)
		assertEquals(0.5f, params.cloudScale, 0.0001f)
	}

	@Test
	fun `cloud composition preferences reach debug scene params without mutating observed cloudiness`() {
		val preset = SCENE_PRESETS.first { it.name == "PARTLY CLOUDY" }

		val params = debugSceneParams(preset, DayPhase.DAY, cloudSizeScale = 1.8f, cloudCountScale = 0.6f)

		assertEquals(preset.cloudiness, params.cloudiness, 0.0001f)
		assertEquals(1.5f, params.cloudSizeScale, 0.0001f)
		assertEquals(0.6f, params.cloudCountScale, 0.0001f)
	}

	@Test
	fun `sky and cloud appearance preferences reach debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "PARTLY CLOUDY" }

		val params = debugSceneParams(
			preset,
			DayPhase.DAY,
			cloudContrastScale = 1.4f,
			skyBrightnessScale = 0.8f,
			nightBrightnessScale = 0.35f,
			skySaturationScale = 1.2f,
			skyColorPreset = SkyColorPreset.CYBERPUNK,
			labelVerticalPosition = 0.65f
		)

		assertEquals(1.4f, params.cloudContrastScale, 0.0001f)
		assertEquals(0.8f, params.skyBrightnessScale, 0.0001f)
		assertEquals(0.35f, params.nightBrightnessScale, 0.0001f)
		assertEquals(1.2f, params.skySaturationScale, 0.0001f)
		assertEquals(SkyColorPreset.CYBERPUNK, params.skyColorPreset)
		assertEquals(0.65f, params.labelVerticalPosition, 0.0001f)
		assertEquals(backdropSignature(params), backdropSignature(params.copy(labelVerticalPosition = 0.04f)))
	}

	@Test
	fun `celestial appearance preferences reach debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val params = debugSceneParams(preset, DayPhase.DAY, sunVisible = false, moonVisible = false, sunSizeScale = 1.7f, moonSizeScale = 1.35f, sunColorPreset = SunColorPreset.ORANGE, sunStyle = SunStyle.EDGE_RAYS, sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO, celestialProgress = 0.36f)

		assertFalse(params.sunVisible)
		assertFalse(params.moonVisible)
		assertEquals(1.7f, params.sunSizeScale, 0.0001f)
		assertEquals(1.35f, params.moonSizeScale, 0.0001f)
		assertEquals(SunColorPreset.ORANGE, params.sunColorPreset)
		assertEquals(SunStyle.EDGE_RAYS, params.sunStyle)
		assertEquals(SunbeamMode.CLEAR_SKIES_TOO, params.sunbeamMode)
		assertEquals(0.36f, params.celestialProgress, 0.0001f)
	}

	@Test
	fun `trails only reaches a debug dusk scene`() {
		val params = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, contrailStyle = ContrailStyle.TRAILS_ONLY)

		assertEquals(ContrailStyle.TRAILS_ONLY, params.contrailStyle)
	}

	@Test
	fun `lunar phase reaches debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val params = debugSceneParams(preset, DayPhase.NIGHT, moonPhase = 0.81f)

		assertEquals(0.81f, params.moonPhase, 0.0001f)
	}

	@Test
	fun `moon size scale clamps and non-finite values resolve to one in debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		assertEquals(0.5f, debugSceneParams(preset, DayPhase.NIGHT, moonSizeScale = 0.2f).moonSizeScale, 0.0001f)
		assertEquals(2.0f, debugSceneParams(preset, DayPhase.NIGHT, moonSizeScale = 3.5f).moonSizeScale, 0.0001f)
		assertEquals(1.0f, debugSceneParams(preset, DayPhase.NIGHT, moonSizeScale = Float.NaN).moonSizeScale, 0.0001f)
		assertEquals(1.0f, debugSceneParams(preset, DayPhase.NIGHT, moonSizeScale = Float.POSITIVE_INFINITY).moonSizeScale, 0.0001f)
	}

	@Test
	fun `rainbow size scale clamps and non-finite values resolve to one in debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		assertEquals(0.6f, debugSceneParams(preset, DayPhase.DAY, rainbowSizeScale = 0.2f).rainbowSizeScale, 0.0001f)
		assertEquals(1.4f, debugSceneParams(preset, DayPhase.DAY, rainbowSizeScale = 3.5f).rainbowSizeScale, 0.0001f)
		assertEquals(1.0f, debugSceneParams(preset, DayPhase.DAY, rainbowSizeScale = Float.NaN).rainbowSizeScale, 0.0001f)
		assertEquals(1.0f, debugSceneParams(preset, DayPhase.DAY, rainbowSizeScale = Float.POSITIVE_INFINITY).rainbowSizeScale, 0.0001f)
	}

	@Test
	fun `lens flare motion preference reaches debug scene params and gates sensor collection`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val defaultParams = debugSceneParams(preset, DayPhase.DAY)

		assertFalse(defaultParams.lensFlareMotionEnabled)
		assertFalse(lensFlareMotionActive(defaultParams))

		val enabledParams = debugSceneParams(preset, DayPhase.DAY, lensFlareMotionEnabled = true)

		assertTrue(enabledParams.lensFlareMotionEnabled)
		assertTrue(lensFlareMotionActive(enabledParams))

		val flareDisabled = debugSceneParams(preset, DayPhase.DAY, lensFlareEnabled = false, lensFlareMotionEnabled = true)

		assertTrue(flareDisabled.lensFlareMotionEnabled)
		assertFalse(flareDisabled.lensFlareEnabled)
		assertFalse(lensFlareMotionActive(flareDisabled))

		val night = debugSceneParams(preset, DayPhase.NIGHT, lensFlareMotionEnabled = true)

		assertTrue(night.lensFlareMotionEnabled)
		assertFalse(lensFlareMotionActive(night))
	}

	@Test
	fun `celestial progress reaches debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val params = debugSceneParams(preset, DayPhase.DUSK, celestialProgress = 0.73f)

		assertEquals(0.73f, params.celestialProgress, 0.0001f)
	}

	@Test
	fun `high wind scale leaves preset wind factor unchanged`() {
		val thunderstorm = SCENE_PRESETS.first { it.name == "THUNDERSTORM" }

		val params = debugSceneParams(thunderstorm, DayPhase.DAY, windScale = 2f)

		assertEquals(thunderstorm.windFactor, params.windFactor, 0.0001f)
		assertEquals(2f, params.windScale, 0.0001f)
	}

	@Test
	fun `precipitation, wind, and cloud scales are not interchangeable`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }
		// Passing distinct non-default positional arguments ensures they cannot be transposed without failing.
		val params = debugSceneParams(preset, DayPhase.DAY, 0.5f, 1.5f, 0.8f)

		assertEquals(0.5f, params.precipitationScale, 0.0001f)
		assertEquals(1.5f, params.windScale, 0.0001f)
		assertEquals(0.8f, params.cloudScale, 0.0001f)
		assertEquals(preset.windFactor, params.windFactor, 0.0001f)
	}

	@Test
	fun `readability overlay settings reach debug scene params and are clamped to valid range`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val params = debugSceneParams(
			preset = preset,
			dayPhase = DayPhase.DAY,
			wallpaperDimmingStrength = 0.55f,
			statusBarShadeStrength = 1.0f
		)

		assertEquals(0.55f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0.6f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `non-finite readability overlay strengths resolve to off in debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val params = debugSceneParams(
			preset = preset,
			dayPhase = DayPhase.DAY,
			wallpaperDimmingStrength = Float.NaN,
			statusBarShadeStrength = Float.NEGATIVE_INFINITY
		)

		assertEquals(0f, params.wallpaperDimmingStrength, 0.0001f)
		assertEquals(0f, params.statusBarShadeStrength, 0.0001f)
	}

	@Test
	fun `simulation carries normalized solar settings without moving the pinned twilight or rebuilding its backdrop`() {
		val automatic = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, celestialProgress = 0.75f)
		val adjusted = debugSceneParams(SCENE_PRESETS.first(), DayPhase.DUSK, celestialProgress = 0.75f, sunriseOffsetMinutes = -28, sunsetOffsetMinutes = 150)

		assertEquals(-30, adjusted.sunriseOffsetMinutes)
		assertEquals(120, adjusted.sunsetOffsetMinutes)
		assertEquals(DayPhase.DUSK, adjusted.dayPhase)
		assertEquals(0.75f, adjusted.celestialProgress, 0f)
		assertEquals(backdropSignature(automatic), backdropSignature(adjusted))
	}

	@Test
	fun `arc mode can be enabled independently of the debug preset`() {
		val preset = SCENE_PRESETS.first()
		assertEquals(CelestialPath.FIXED, debugSceneParams(preset, DayPhase.NIGHT).celestialPath)

		for (path in CelestialPath.entries) {
			assertEquals(path, debugSceneParams(preset, DayPhase.DAY, celestialPath = path).celestialPath)
		}
	}

	@Test
	fun `debug scene clamps sun opacity and restores the default for non-finite values`() {
		val preset = SCENE_PRESETS.first()

		for ((input, expected) in listOf(-1f to 0.25f, 0.45f to 0.45f, 2f to 1f, Float.NaN to 1f, Float.POSITIVE_INFINITY to 1f)) {
			val params = debugSceneParams(preset, DayPhase.DAY, sunOpacity = input, moonOpacity = 0.8f)

			assertEquals(expected, params.sunOpacity, 0.0001f)
			assertEquals(0.8f, params.moonOpacity, 0.0001f)
		}
	}

	@Test
	fun `sun horizontal position reaches debug scene params and is clamped to valid range`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val normal = debugSceneParams(preset, DayPhase.DAY, sunHorizontalPosition = 0.25f, sunVerticalOffset = -0.12f)
		val clampedLow = debugSceneParams(preset, DayPhase.DAY, sunHorizontalPosition = -0.5f)
		val clampedHigh = debugSceneParams(preset, DayPhase.DAY, sunHorizontalPosition = 1.5f)

		assertEquals(0.25f, normal.sunHorizontalPosition, 0.0001f)
		assertEquals(-0.12f, normal.sunVerticalOffset, 0.0001f)
		assertEquals(0f, clampedLow.sunHorizontalPosition, 0.0001f)
		assertEquals(1f, clampedHigh.sunHorizontalPosition, 0.0001f)
	}

	@Test
	fun `non-finite sun horizontal position restores default in debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		for (nonFinite in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
			val params = debugSceneParams(preset, DayPhase.DAY, sunHorizontalPosition = nonFinite)

			assertEquals(DEFAULT_SUN_HORIZONTAL_POSITION, params.sunHorizontalPosition, 0.0001f)
		}
	}

	@Test
	fun `custom sky gradient propagates explicit configuration to debug scene params`() {
		val preset = SCENE_PRESETS.first { it.name == "CLEAR" }

		val custom = CustomSkyGradient(
			startColor = 0xFF123456.toInt(),
			middleColor = 0xFF654321.toInt(),
			endColor = 0xFFABCDEF.toInt(),
			threeColors = true,
			startPosition = 0.1f,
			middlePosition = 0.4f,
			endPosition = 0.9f,
			direction = SkyGradientDirection.DIAGONAL
		)

		val params = debugSceneParams(
			preset = preset,
			dayPhase = DayPhase.DAY,
			skyColorPreset = SkyColorPreset.CUSTOM,
			customSkyGradient = custom
		)

		assertEquals(custom, params.customSkyGradient)
		assertEquals(SkyColorPreset.CUSTOM, params.skyColorPreset)
	}

	@Test
	fun `pollen and golden undergrass reach debug scene params without changing the backdrop`() {
		val clear = SCENE_PRESETS.first { it.name == "CLEAR" }
		val baseline = debugSceneParams(clear, DayPhase.DAY)
		val updated = debugSceneParams(
			preset = clear,
			dayPhase = DayPhase.DAY,
			skyColorPreset = SkyColorPreset.SUNLIT_BLUE,
			pollenEnabled = true,
			goldenUndergrassEnabled = true
		)

		assertTrue(updated.pollenEnabled)
		assertTrue(updated.goldenUndergrassEnabled)
		assertEquals(SkyColorPreset.SUNLIT_BLUE, updated.skyColorPreset)
		assertEquals(backdropSignature(baseline.copy(skyColorPreset = SkyColorPreset.SUNLIT_BLUE)), backdropSignature(updated))
		assertTrue(backdropSignature(baseline) != backdropSignature(updated))
	}

	@Test
	fun `pollen visibility follows dry daylight, sunset, heavy cloud cover, and sun opacity`() {
		val clear = SCENE_PRESETS.first { it.name == "CLEAR" }
		val enabled = debugSceneParams(clear, DayPhase.DAY, pollenEnabled = true)

		assertEquals(0f, pollenVisibility(enabled.copy(pollenEnabled = false)), 0f)
		assertTrue(pollenVisibility(enabled) > 0.9f)
		assertEquals(0f, pollenVisibility(enabled.copy(dayPhase = DayPhase.NIGHT)), 0f)
		assertEquals(0.4f, pollenVisibility(enabled.copy(sunOpacity = 0.4f)) / pollenVisibility(enabled), 0.01f)
		assertEquals(0f, pollenVisibility(enabled.copy(fogDensity = 0.5f)), 0f)
		assertEquals(0f, pollenVisibility(enabled.copy(thunder = true)), 0f)
		assertEquals(0f, pollenVisibility(enabled.copy(cloudiness = 0.85f)), 0f)
		assertEquals(0f, pollenVisibility(enabled.copy(precipitation = debugSceneParams(SCENE_PRESETS.first { it.name == "RAIN" }, DayPhase.DAY).precipitation)), 0f)

		val earlyDawn = pollenVisibility(enabled.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.1f))
		val lateDawn = pollenVisibility(enabled.copy(dayPhase = DayPhase.DAWN, celestialProgress = 0.5f))
		assertTrue(earlyDawn > 0f && lateDawn > earlyDawn)

		val lateDusk = pollenVisibility(enabled.copy(dayPhase = DayPhase.DUSK, celestialProgress = 0.92f))
		assertEquals(0f, lateDusk, 0f)

		for (season in TreeSeason.entries) {
			assertTrue(season.name, pollenVisibility(enabled.copy(treeSeason = season)) > 0.9f)
		}
	}

}
