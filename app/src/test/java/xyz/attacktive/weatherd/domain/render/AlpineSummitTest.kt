package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.drawsScenery
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot

class AlpineSummitTest {
	private val clearDay = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0f,
		backdropScene = BackdropScene.ALPINE_SUMMIT
	)

	@Test
	fun backdropFlagsAndPresetRoundTrip() {
		assertFalse(BackdropScene.ALPINE_SUMMIT.drawsScenery)
		assertFalse(BackdropScene.ALPINE_SUMMIT.ownsTrees)
		assertFalse(BackdropScene.ALPINE_SUMMIT.hasSeasons)
		assertFalse(BackdropScene.ALPINE_SUMMIT.supportsCountrysideSmoke)
		assertEquals(
			BackdropScene.ALPINE_SUMMIT,
			AppSettings(backdropScene = BackdropScene.ALPINE_SUMMIT).toAppearancePresetSnapshot().backdropScene
		)
	}

	@Test
	fun portraitAnchorsMountainToBottomWithOpenSkyAbove() {
		for ((width, height) in listOf(360f to 780f, 1080f to 2150f, 1264f to 2780f)) {
			val layout = alpineSummitLayout(width, height, ALPINE_SUMMIT_SOURCE_WIDTH, ALPINE_SUMMIT_SOURCE_HEIGHT)

			assertEquals(0f, layout.left, 0.001f)
			assertEquals(width, layout.width, 0.001f)
			assertEquals(width * ALPINE_SUMMIT_SOURCE_HEIGHT / ALPINE_SUMMIT_SOURCE_WIDTH, layout.height, 0.001f)
			assertEquals(height - layout.height, layout.top, 0.001f)
			assertTrue("Keep sky open above the summit at $width × $height", layout.top >= height * 0.45f)
		}
	}

	@Test
	fun wideAndLandscapeViewportsPreserveSummitCenteredWithOpenSky() {
		for ((width, height) in listOf(720f to 780f, 780f to 360f, 1920f to 1080f)) {
			val layout = alpineSummitLayout(width, height, ALPINE_SUMMIT_SOURCE_WIDTH, ALPINE_SUMMIT_SOURCE_HEIGHT)

			assertTrue("Summit must remain below the top sky band at $width × $height", layout.top >= height * 0.20f)
			assertEquals(height, layout.top + layout.height, 0.001f)
			assertEquals((width - layout.width) * 0.5f, layout.left, 0.001f)
		}
	}

	@Test
	fun invalidDimensionsReturnEmptyLayout() {
		val zero = AlpineSummitLayout(0f, 0f, 0f, 0f)
		assertEquals(zero, alpineSummitLayout(0f, 780f, ALPINE_SUMMIT_SOURCE_WIDTH, ALPINE_SUMMIT_SOURCE_HEIGHT))
		assertEquals(zero, alpineSummitLayout(360f, 0f, ALPINE_SUMMIT_SOURCE_WIDTH, ALPINE_SUMMIT_SOURCE_HEIGHT))
		assertEquals(zero, alpineSummitLayout(360f, 780f, 0, ALPINE_SUMMIT_SOURCE_HEIGHT))
		assertEquals(zero, alpineSummitLayout(360f, 780f, ALPINE_SUMMIT_SOURCE_WIDTH, -1))
	}

	@Test
	fun centralMistStrengthensWithMoistureButYieldsToDenseFog() {
		val clear = alpineSummitFaceMistAlpha(clearDay)
		val highClouds = clearDay.copy(cloudiness = 1f, cloudLayers = SceneCloudLayers(low = 0f, mid = 0f, high = 1f))

		assertTrue(clear > 0)
		assertEquals(clear, alpineSummitFaceMistAlpha(highClouds))
		assertTrue(alpineSummitFaceMistAlpha(clearDay.copy(humidityHazeDensity = 0.25f)) > clear)
		assertTrue(alpineSummitFaceMistAlpha(clearDay.copy(cloudiness = 0.8f)) > clear)
		assertTrue(alpineSummitFaceMistAlpha(clearDay.copy(fogDensity = 0.9f, cloudiness = 1f)) < clear)
		assertEquals(0, alpineSummitFaceMistAlpha(clearDay.copy(fogDensity = 1f)))
	}

	@Test
	fun flankMistRespondsToLowCloudsAndFogAndStaysOffInClearSkies() {
		assertEquals(0, alpineSummitFlankMistAlpha(clearDay))
		assertEquals(0, alpineSummitFlankMistAlpha(clearDay.copy(cloudiness = 0.25f)))
		assertEquals(0, alpineSummitFlankMistAlpha(clearDay.copy(cloudiness = 0.9f, cloudLayers = SceneCloudLayers(low = 0.1f, mid = 0.5f, high = 0.9f))))

		val partlyLow = alpineSummitFlankMistAlpha(clearDay.copy(cloudiness = 0.6f))
		val overcastLow = alpineSummitFlankMistAlpha(clearDay.copy(cloudiness = 1f))
		val foggy = alpineSummitFlankMistAlpha(clearDay.copy(fogDensity = 0.9f))

		assertTrue("Low clouds should introduce flank mist", partlyLow > 0)
		assertTrue("Heavier low clouds should strengthen flank mist", overcastLow > partlyLow)
		assertTrue("Dense fog should introduce flank mist even without clouds", foggy > 0)
	}
}
