package xyz.attacktive.weatherd.domain.render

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
}
