package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

internal class ButterflyLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val wing = Path().apply {
		moveTo(0f, -0.15f)
		cubicTo(0.32f, -0.63f, 1.12f, -1f, 0.98f, -0.38f)
		quadTo(0.91f, -0.02f, 0.54f, 0.1f)
		cubicTo(0.77f, 0.52f, 0.31f, 0.78f, 0f, 0.24f)
		close()
	}

	fun draw(canvas: Canvas, width: Float, height: Float, seconds: Float) {
		val local = seconds % SLOT_SECONDS
		if (local >= CROSSING_SECONDS) {
			return
		}

		val slot = (seconds / SLOT_SECONDS).toInt()
		val progress = local / CROSSING_SECONDS
		val direction = if (slot % 2 == 0) {
			1f
		} else {
			-1f
		}

		val radius = min(width, height) * 0.014f
		for (index in 0..(slot % 2)) {
			val phase = local + index * 2.1f + (slot % 7)
			val along = progress * 1.25f - 0.1f - index * 0.045f + 0.016f * sin(phase * 1.8f)
			val x = if (direction > 0f) {
				width * along
			} else {
				width * (1f - along)
			}

			val y = height * (0.71f + index * 0.065f + 0.045f * sin(phase * 0.87f)) + radius * sin(phase * 3.2f)
			canvas.save()

			canvas.translate(x, y)
			canvas.rotate(direction * (50f + 16f * sin(phase * 1.7f)))
			canvas.scale(radius, radius)
			val spread = 0.18f + 0.82f * abs(sin(local * (13f + index) + index))
			canvas.save()

			canvas.scale(spread, 1f)
			val color = if ((slot + index) % 3 == 0) {
				0xFFECA447.toInt()
			} else {
				0xFFF1DDA0.toInt()
			}

			drawWing(canvas, color)
			canvas.scale(-1f, 1f)
			drawWing(canvas, color)
			canvas.restore()

			paint.color = 0xFF513729.toInt()
			canvas.drawOval(-0.085f, -0.36f, 0.085f, 0.46f, paint)
			canvas.restore()
		}
	}

	private fun drawWing(canvas: Canvas, color: Int) {
		paint.color = color
		canvas.drawPath(wing, paint)
		paint.color = 0xFF694A32.toInt()
		canvas.drawOval(0.7f, -0.57f, 0.85f, -0.42f, paint)
	}

	private companion object {
		const val SLOT_SECONDS = 53f
		const val CROSSING_SECONDS = 16f
	}
}
