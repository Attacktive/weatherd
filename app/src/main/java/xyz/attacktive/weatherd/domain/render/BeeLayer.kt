package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

internal class BeeLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

	fun draw(canvas: Canvas, width: Float, height: Float, seconds: Float, flowers: MeadowFlowerTargets) {
		val count = flowers.count
		if (count == 0) {
			return
		}

		val size = min(width, height) * 0.009f
		val population = min(count, 3)
		for (index in 0 until population) {
			val time = seconds + index * 2.7f
			val trip = floor(time / TRIP_SECONDS).toInt()
			val phase = (time / TRIP_SECONDS).mod(1f)
			val from = (trip + index).mod(count)
			val to = (trip + index + 1).mod(count)
			val transfer = ((phase - 0.45f) / 0.4f).coerceIn(0f, 1f)
			val smooth = transfer * transfer * (3f - 2f * transfer)
			val flight = sin(PI.toFloat() * smooth)
			val x = flowers.x(from) + (flowers.x(to) - flowers.x(from)) * smooth + flight * size * sin(time * 3f)
			val hover = sin(PI.toFloat() * (phase / 0.45f).coerceIn(0f, 1f))
			val y = flowers.y(from) + (flowers.y(to) - flowers.y(from)) * smooth - size * (0.38f + 4f * flight + hover)
			val wings = 0.35f + 0.65f * abs(sin(time * 15f))
			canvas.save()
			canvas.translate(x, y)
			val direction = if (flowers.x(to) < flowers.x(from)) { -1f } else { 1f }
			canvas.scale(size * direction, size)
			paint.color = 0xBDE3F4F4.toInt()
			canvas.drawOval(-0.75f, -0.9f * wings - 0.25f, -0.05f, -0.1f, paint)
			canvas.drawOval(0.05f, -0.9f * wings - 0.25f, 0.75f, -0.1f, paint)
			paint.color = 0xFFF2B936.toInt()
			canvas.drawOval(-0.85f, -0.38f, 0.85f, 0.38f, paint)
			paint.color = 0xFF483522.toInt()
			canvas.drawRect(-0.4f, -0.34f, -0.18f, 0.34f, paint)
			canvas.drawRect(0.13f, -0.36f, 0.35f, 0.36f, paint)
			canvas.drawCircle(0.72f, 0f, 0.25f, paint)
			canvas.restore()
		}
	}

	private companion object {
		const val TRIP_SECONDS = 8f
	}
}
