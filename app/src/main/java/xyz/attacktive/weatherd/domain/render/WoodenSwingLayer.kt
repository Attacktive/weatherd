package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.sin
import kotlin.math.sqrt

internal const val SWING_DISTANCE_FROM_TRUNK = 90f
private const val SEAT_CENTER = 235f - SWING_DISTANCE_FROM_TRUNK

internal class WoodenSwingLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	var dx = 0f
		private set
	var seatY = 0f
		private set

	fun draw(canvas: Canvas, crown: RectF, params: SceneParams, time: Float, lighting: ColorFilter?, rider: Float, bend: TreeBend?) {
		val wind = LoneTreeWildflowerField.windStrength(params.windFactor, params.windScale)
		val drift = if (wind > 0f) {
			minOf(9f, 5f * wind) * (0.78f + 0.22f * sin(0.84f * time)) * sin(1.95f * time + 0.18f * sin(0.57f * time))
		} else {
			0f
		}

		// Both ropes travel with the level seat; the higher attachment defines its arc in crown pixels.
		val arc = if (rider > 0f) { drift * (1f - rider) + 7f * rider * sin(1.6f * time) } else { drift }
		val left = bend?.artworkX(131.2f, 246f) ?: 131.2f
		val right = bend?.artworkX(158.8f, 249f) ?: 158.8f
		dx = arc + ((left + right) * 0.5f - SEAT_CENTER)
		seatY = 246f + sqrt(73f * 73f - arc * arc)
		val scale = crown.width() / 470f
		val save = canvas.save()
		canvas.translate(crown.left, crown.top)
		canvas.scale(scale, scale)
		paint.colorFilter = lighting
		drawRope(canvas, left, 246f, 131.2f + dx)
		drawRope(canvas, right, 249f, 158.8f + dx)
		canvas.translate(SEAT_CENTER + dx, seatY)
		paint.color = 0xff533820.toInt()
		canvas.drawRoundRect(-18f, -2.4f, 18f, 3.9f, 1f, 1f, paint)
		paint.color = 0xff985e34.toInt()
		canvas.drawRect(-17.5f, 0f, 17.5f, 2.8f, paint)
		paint.color = 0xffe8b879.toInt()
		canvas.drawRect(-17f, -2f, 17f, -0.3f, paint)
		paint.color = 0xff654629.toInt()
		canvas.drawRect(-14.8f, -2.4f, -12.8f, 4.4f, paint)
		canvas.drawRect(12.8f, -2.4f, 14.8f, 4.4f, paint)
		canvas.restoreToCount(save)
	}

	private fun drawRope(canvas: Canvas, x: Float, y: Float, seatX: Float) {
		paint.color = 0xff503927.toInt()
		paint.strokeWidth = 1.85f
		canvas.drawLine(x, y, seatX, seatY, paint)
		paint.color = 0xffdab47c.toInt()
		paint.strokeWidth = 0.65f
		canvas.drawLine(x - 0.25f, y, seatX - 0.25f, seatY, paint)
	}
}
