package xyz.attacktive.weatherd.service

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class WallpaperColorExtractionTest {
	@Test
	fun darkNightSkyReportsDarkThemeSupportWithoutDarkText() {
		assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)

		val backdrop = createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
		backdrop.eraseColor(0xFF05070D.toInt())

		try {
			val colors = extractWallpaperColors(backdrop)
			val reported = colors.toReported()

			assertEquals(0, reported.hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT)
			assertTrue(reported.hints and WallpaperColors.HINT_SUPPORTS_DARK_THEME != 0)
			assertEquals(colors.primaryColor.toArgb(), reported.primaryArgb)
		} finally {
			backdrop.recycle()
		}
	}

	@Test
	fun brightDaySkyReportsDarkTextSupport() {
		assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)

		val backdrop = createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
		backdrop.eraseColor(0xFFBFDFFF.toInt())

		try {
			val colors = extractWallpaperColors(backdrop)
			val reported = colors.toReported()

			assertTrue(reported.hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0)
			assertEquals(colors.primaryColor.toArgb(), reported.primaryArgb)
		} finally {
			backdrop.recycle()
		}
	}

	@Test
	fun extractionLeavesSourceBackdropUnrecycledAndUnmodified() {
		assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1)

		val expectedColor = 0xFF1A3B5C.toInt()
		val backdrop = createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
		backdrop.eraseColor(expectedColor)

		try {
			extractWallpaperColors(backdrop)

			assertFalse(backdrop.isRecycled)
			assertEquals(expectedColor, backdrop[0, 0])
			assertEquals(expectedColor, backdrop[540, 1170])
			assertEquals(expectedColor, backdrop[1079, 2339])
		} finally {
			backdrop.recycle()
		}
	}

	@Test
	fun preApi31NotifiesOnBrightNeutralToDarkNeutralTransition() {
		assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1)

		val brightNeutral = createBitmap(128, 128, Bitmap.Config.ARGB_8888)
		val darkNeutral = createBitmap(128, 128, Bitmap.Config.ARGB_8888)
		brightNeutral.eraseColor(0xFFE8E8E8.toInt())
		darkNeutral.eraseColor(0xFF101010.toInt())

		try {
			val brightColors = extractWallpaperColors(brightNeutral)
			val darkColors = extractWallpaperColors(darkNeutral)

			assertTrue(shouldNotifyExtractedWallpaperColors(previous = brightColors, next = darkColors, sdkInt = Build.VERSION_CODES.R))
			assertFalse(shouldNotifyExtractedWallpaperColors(previous = brightColors, next = brightColors, sdkInt = Build.VERSION_CODES.R))
		} finally {
			brightNeutral.recycle()
			darkNeutral.recycle()
		}
	}
}
