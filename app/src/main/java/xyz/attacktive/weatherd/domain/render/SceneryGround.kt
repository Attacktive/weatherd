package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.withSave

internal fun groundSplit(destination: RectF) = destination.bottom - destination.height() * 0.3f

internal fun Canvas.drawGroundExtension(bitmap: Bitmap, source: Rect, destination: RectF, paint: Paint, visibleBottom: Float, mirrored: Boolean, split: Float = groundSplit(destination)) {
	if (mirrored) {
		withSave {
			scale(-1f, 1f, destination.centerX(), 0f)
			drawGround(bitmap, source, destination, paint, visibleBottom, split)
		}
	} else {
		drawGround(bitmap, source, destination, paint, visibleBottom, split)
	}
}

/** Stretch only the lower meadow or trunk when lifting the artwork would expose its bottom edge. */
internal fun Canvas.drawGround(bitmap: Bitmap, source: Rect?, destination: RectF, paint: Paint, visibleBottom: Float, split: Float = groundSplit(destination)) {
	if (visibleBottom <= destination.bottom) {
		drawBitmap(bitmap, source, destination, paint)

		return
	}

	withSave {
		clipRect(destination.left, destination.top, destination.right, split)
		drawBitmap(bitmap, source, destination, paint)
	}

	withSave {
		clipRect(destination.left, split, destination.right, visibleBottom)
		scale(1f, (visibleBottom - split) / (destination.bottom - split), 0f, split)
		drawBitmap(bitmap, source, destination, paint)
	}
}
