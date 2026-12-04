package xyz.attacktive.weatherd.service

import kotlin.math.abs

internal const val WALLPAPER_COLOR_HUE_THRESHOLD_DEGREES = 30f

private const val MIN_CHROMATIC_SATURATION = 0.15f
private const val MIN_CHROMATIC_VALUE = 0.1f

internal data class ReportedWallpaperColors(val primaryArgb: Int, val hints: Int)

internal fun argbHueDegrees(argb: Int): Float? {
	val r = ((argb shr 16) and 0xFF) / 255f
	val g = ((argb shr 8) and 0xFF) / 255f
	val b = (argb and 0xFF) / 255f
	val max = maxOf(r, g, b)
	if (max < MIN_CHROMATIC_VALUE) {
		return null
	}

	val min = minOf(r, g, b)
	val delta = max - min
	val saturation = delta / max
	if (saturation < MIN_CHROMATIC_SATURATION) {
		return null
	}

	val rawHue = when (max) {
		r -> ((g - b) / delta) * 60f
		g -> (((b - r) / delta) + 2f) * 60f
		else -> (((r - g) / delta) + 4f) * 60f
	}

	return ((rawHue % 360f) + 360f) % 360f
}

internal fun shouldNotifyWallpaperColors(previous: ReportedWallpaperColors?, next: ReportedWallpaperColors): Boolean {
	if (previous == null || previous.hints != next.hints) {
		return true
	}

	if (previous.primaryArgb == next.primaryArgb) {
		return false
	}

	val previousHue = argbHueDegrees(previous.primaryArgb)
	val nextHue = argbHueDegrees(next.primaryArgb)
	if (previousHue == null && nextHue == null) {
		return false
	}

	if (previousHue == null || nextHue == null) {
		return true
	}

	val directDelta = abs(nextHue - previousHue)
	val angularDelta = minOf(directDelta, 360f - directDelta)

	return angularDelta >= WALLPAPER_COLOR_HUE_THRESHOLD_DEGREES
}
