package xyz.attacktive.weatherd.domain.render

import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

internal class HotAirBalloonLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val envelope = Path().apply {
		moveTo(-2f, 10f)
		cubicTo(-3f, 6f, -10f, 2f, -10f, -5f)
		cubicTo(-10f, -17f, 10f, -17f, 10f, -5f)
		cubicTo(10f, 2f, 3f, 6f, 2f, 10f)
		close()
	}

	private val stripe = Path().apply {
		moveTo(-1f, 10f)
		cubicTo(-3f, 4f, -10f, -10f, 0f, -14f)
		cubicTo(-4f, -9f, -1f, 4f, 0f, 10f)
		close()
	}

	fun draw(canvas: Canvas, width: Float, height: Float, timeSeconds: Float) {
		val clock = timeSeconds + 24f
		val elapsed = clock % PERIOD_SECONDS
		if (elapsed >= CROSSING_SECONDS) {
			return
		}

		val alternate = (clock / PERIOD_SECONDS).toInt() % 2 != 0
		val scale = minOf(width, height) * if (alternate) {
			0.0013f
		} else {
			0.0016f
		}

		val radius = 10f * scale
		val x = (width + 2f * radius) * (elapsed / CROSSING_SECONDS) - radius
		val altitude = if (alternate) {
			0.22f
		} else {
			0.31f
		}

		val y = height * (altitude + 0.012f * sin(elapsed * 0.14f))
		val save = canvas.save()
		canvas.translate(x, y)
		canvas.scale(scale, scale)
		paint.color = 0xB24B4143.toInt()
		paint.strokeWidth = 0.9f
		canvas.drawLine(-2f, 9f, -1.5f, 13f, paint)
		canvas.drawLine(2f, 9f, 1.5f, 13f, paint)
		canvas.drawRect(-2f, 13f, 2f, 16f, paint)
		paint.color = if (alternate) {
			0xC455728C.toInt()
		} else {
			0xC4B34A39.toInt()
		}

		canvas.drawPath(envelope, paint)
		paint.color = 0xD9FFE2A6.toInt()
		canvas.drawPath(stripe, paint)
		canvas.scale(-1f, 1f)
		canvas.drawPath(stripe, paint)
		canvas.restoreToCount(save)
	}

	private companion object {
		const val PERIOD_SECONDS = 180f
		const val CROSSING_SECONDS = 96f
	}
}
