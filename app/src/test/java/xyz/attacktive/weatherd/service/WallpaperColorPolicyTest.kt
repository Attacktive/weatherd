package xyz.attacktive.weatherd.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperColorPolicyTest {
	@Test
	fun `notifies on initial color report`() {
		assertTrue(shouldNotifyWallpaperColors(previous = null, next = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 0)))
	}

	@Test
	fun `suppresses notification when primary color and hints are unchanged`() {
		val reported = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 1)

		assertFalse(shouldNotifyWallpaperColors(previous = reported, next = reported))
	}

	@Test
	fun `notifies when hints change even if primary color is identical`() {
		val previous = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 1)
		val next = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 2)

		assertTrue(shouldNotifyWallpaperColors(previous = previous, next = next))
	}

	@Test
	fun `suppresses notification for hue shifts below threshold including wraparound`() {
		val hue200 = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 1)
		val hue220 = ReportedWallpaperColors(0xFF0055FF.toInt(), hints = 1)
		val hue350 = ReportedWallpaperColors(0xFFFF002A.toInt(), hints = 1)
		val hue15 = ReportedWallpaperColors(0xFFFF4000.toInt(), hints = 1)

		assertFalse(shouldNotifyWallpaperColors(previous = hue200, next = hue220))
		assertFalse(shouldNotifyWallpaperColors(previous = hue350, next = hue15))
	}

	@Test
	fun `notifies when hue shifts at or beyond threshold including wraparound`() {
		val hue200 = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 1)
		val hue235 = ReportedWallpaperColors(0xFF0015FF.toInt(), hints = 1)
		val hue350 = ReportedWallpaperColors(0xFFFF002A.toInt(), hints = 1)
		val hue25 = ReportedWallpaperColors(0xFFFF6A00.toInt(), hints = 1)

		assertTrue(shouldNotifyWallpaperColors(previous = hue200, next = hue235))
		assertTrue(shouldNotifyWallpaperColors(previous = hue350, next = hue25))
	}

	@Test
	fun `notifies on chromatic and achromatic transitions but suppresses between achromatic grays`() {
		val chromatic = ReportedWallpaperColors(0xFF00AAFF.toInt(), hints = 1)
		val darkGray = ReportedWallpaperColors(0xFF101010.toInt(), hints = 1)
		val midGray = ReportedWallpaperColors(0xFF808080.toInt(), hints = 1)

		assertTrue(shouldNotifyWallpaperColors(previous = chromatic, next = darkGray))
		assertTrue(shouldNotifyWallpaperColors(previous = darkGray, next = chromatic))
		assertFalse(shouldNotifyWallpaperColors(previous = darkGray, next = midGray))
	}

	@Test
	fun `extracts expected HSV hues and treats unsaturated or dark colors as achromatic`() {
		assertEquals(0f, argbHueDegrees(0xFFFF0000.toInt())!!, 0.01f)
		assertEquals(120f, argbHueDegrees(0xFF00FF00.toInt())!!, 0.01f)
		assertEquals(240f, argbHueDegrees(0xFF0000FF.toInt())!!, 0.01f)
		assertNull(argbHueDegrees(0xFF808080.toInt()))
		assertNull(argbHueDegrees(0xFF050510.toInt()))
	}
}
