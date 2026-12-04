package xyz.attacktive.weatherd.service

import kotlin.math.sqrt
import android.app.WallpaperColors
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.scale

private const val WALLPAPER_COLOR_SAMPLE_AREA = 112 * 112

@RequiresApi(Build.VERSION_CODES.O_MR1)
internal fun extractWallpaperColors(backdrop: Bitmap): WallpaperColors {
	val area = backdrop.width.toLong() * backdrop.height.toLong()
	val sample = if (area > WALLPAPER_COLOR_SAMPLE_AREA) {
		val scale = sqrt(WALLPAPER_COLOR_SAMPLE_AREA.toDouble() / area.toDouble())
		val targetWidth = (backdrop.width * scale).toInt().coerceAtLeast(1)
		val targetHeight = (backdrop.height * scale).toInt().coerceAtLeast(1)

		backdrop.scale(targetWidth, targetHeight)
	} else {
		backdrop
	}

	return try {
		WallpaperColors.fromBitmap(sample)
	} finally {
		if (sample !== backdrop) {
			sample.recycle()
		}
	}
}

@RequiresApi(Build.VERSION_CODES.S)
internal fun WallpaperColors.toReported() = ReportedWallpaperColors(primaryColor.toArgb(), colorHints)

/** Compares full [WallpaperColors] equality on API 27–30 so hidden contrast-hint changes still notify, and applies the hue/hint throttle on API 31+ to limit Material You churn. */
@RequiresApi(Build.VERSION_CODES.O_MR1)
internal fun shouldNotifyExtractedWallpaperColors(previous: WallpaperColors?, next: WallpaperColors, sdkInt: Int = Build.VERSION.SDK_INT) = if (sdkInt >= Build.VERSION_CODES.S && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
	shouldNotifyWallpaperColors(previous?.toReported(), next.toReported())
} else {
	previous != next
}
