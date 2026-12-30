package xyz.attacktive.weatherd.domain.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.drawsScenery
import xyz.attacktive.weatherd.domain.model.toAppearancePresetSnapshot
import xyz.attacktive.weatherd.ui.settings.classicBackdropScenes
import xyz.attacktive.weatherd.ui.settings.featuredBackdropScenes

class CloudMountainTest {
	@Test
	fun freshInstallRetainsBareSky() {
		assertEquals(BackdropScene.NONE, AppSettings().backdropScene)
	}

	@Test
	fun featuredPickerKeepsPhotosAfterBuiltInScenes() {
		assertEquals(
			listOf(BackdropScene.NONE, BackdropScene.CLOUD_MOUNTAINS, BackdropScene.TREESCAPE, BackdropScene.LAKE, BackdropScene.ROLLING_HILLS, BackdropScene.LONE_TREE, BackdropScene.VILLAGE, BackdropScene.ALPINE_SUMMIT, BackdropScene.MISTY_FOREST, BackdropScene.PHOTO),
			featuredBackdropScenes
		)
	}

	@Test
	fun pickerOffersEveryBackdropExactlyOnce() {
		val options = featuredBackdropScenes + classicBackdropScenes
		assertEquals(BackdropScene.entries.size, options.size)
		assertEquals(BackdropScene.entries.toSet(), options.toSet())
		assertTrue(classicBackdropScenes.all { it.drawsScenery })
	}

	@Test
	fun oldAndNewStoredBackdropNamesRemainReadable() {
		for (scene in BackdropScene.entries) {
			assertEquals(scene, BackdropScene.fromName(scene.name))
		}

		assertEquals(BackdropScene.NONE, BackdropScene.fromName("unknown"))
		assertFalse(BackdropScene.CLOUD_MOUNTAINS.drawsScenery)
		assertFalse(BackdropScene.LAKE.drawsScenery)
		assertFalse(BackdropScene.ROLLING_HILLS.drawsScenery)
		assertFalse(BackdropScene.LONE_TREE.drawsScenery)
		assertFalse(BackdropScene.VILLAGE.drawsScenery)
		assertFalse(BackdropScene.ALPINE_SUMMIT.drawsScenery)
		assertFalse(BackdropScene.ALPINE_SUMMIT.ownsTrees)
		assertFalse(BackdropScene.ALPINE_SUMMIT.hasSeasons)
		assertFalse(BackdropScene.VILLAGE.ownsTrees)
		assertTrue(BackdropScene.VILLAGE.hasSeasons)
	}

	@Test
	fun mountainBackdropsParticipateInAppearancePresets() {
		assertEquals(
			BackdropScene.CLOUD_MOUNTAINS,
			AppSettings(backdropScene = BackdropScene.CLOUD_MOUNTAINS).toAppearancePresetSnapshot().backdropScene
		)

		assertEquals(
			BackdropScene.MOUNTAINS,
			AppSettings(backdropScene = BackdropScene.MOUNTAINS).toAppearancePresetSnapshot().backdropScene
		)
	}

	@Test
	fun portraitMountainsRetainOriginalWidthBasedScale() {
		for ((width, height) in listOf(360f to 780f, 1264f to 2780f, 800f to 1280f)) {
			val artworkHeight = cloudMountainArtworkHeight(width, 697, 430)

			assertEquals("Do not enlarge or crop the image based on portrait height at $width × $height", width * 430f / 697f, artworkHeight, 0.001f)
		}
	}

	@Test
	fun portraitMountainSkylineClearsTheBottomIconRowWithoutZooming() {
		val artworkHeight = cloudMountainArtworkHeight(1264f, 697, 430)
		val top = cloudMountainArtworkTop(2780f, artworkHeight)
		val scale = 1264f / 697f

		// The reference launcher's bottom app row starts around y=1960; the ridge spans source rows 38–106.
		assertTrue(top + 106f * scale < 1960f)
		assertTrue("Keep the ridge in the lower half of the screen", top + 38f * scale > 1390f)
		assertEquals(1264f / 697f, artworkHeight / 430f, 0.001f)
	}

	@Test
	fun liftNeverPushesArtworkAboveTheViewport() {
		assertEquals(0f, cloudMountainArtworkTop(400f, 390f), 0.001f)
	}

	@Test
	fun wideLandscapeKeepsTheMountainSkylineVisible() {
		for ((width, height) in listOf(780f to 360f, 1200f to 540f, 1920f to 540f)) {
			val artworkHeight = cloudMountainArtworkHeight(width, 697, 430)
			val top = cloudMountainArtworkTop(height, artworkHeight)
			val scale = width / 697f

			// The submitted image has mountain peaks at approximately source rows 38 through 106.
			assertEquals(0f, top, 0.001f)
			assertTrue(top + 38f * scale >= 0f)
			assertTrue(top + 106f * scale < height)
			assertEquals(scale, artworkHeight / 430f, 0.001f)
		}
	}

	@Test
	fun invalidArtworkDimensionsHaveZeroDrawingHeight() {
		assertEquals(0f, cloudMountainArtworkHeight(0f, 697, 440), 0f)
		assertEquals(0f, cloudMountainArtworkHeight(360f, 0, 440), 0f)
		assertEquals(0f, cloudMountainArtworkHeight(360f, 697, -1), 0f)
	}
}
