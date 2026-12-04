package xyz.attacktive.weatherd.domain.render

import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

internal class CountrysideSmokeLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xff646664.toInt(), 0x95646664.toInt(), 0x28646664, 0x00646664),
			floatArrayOf(0f, 0.43f, 0.76f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	fun draw(canvas: Canvas, sourceX: Float, sourceY: Float, scale: Float, ageSeconds: Float) {
		val batch = canvas.save()
		canvas.translate(sourceX, sourceY)
		canvas.scale(scale, scale)
		for (puff in 31 downTo 0) {
			val age = ageSeconds - (0.65f + puff * 0.18f)
			if (age > 0f && age < 3.5f) {
				drawPuff(canvas, puff, age)
			}
		}

		canvas.restoreToCount(batch)
	}

	private fun drawPuff(canvas: Canvas, puff: Int, age: Float) {
		val progress = age / 3.5f
		val phase = puff * 2.39996f
		val radius = 4.5f + progress * 20f
		val centerX = 47f * progress * progress + (2f + 9f * progress) * sin(phase + 4.4f * progress) * progress
		val centerY = -111f * progress
		val opacity = fade(0f, 0.32f, age) * (1f - fade(0.24f, 1f, progress))
		paint.alpha = ((75 + puff % 5 * 5) * opacity).toInt()
		val stamp = canvas.save()
		canvas.translate(centerX, centerY)
		canvas.scale(radius, radius * 0.85f)
		canvas.drawCircle(0f, 0f, 1f, paint)
		canvas.restoreToCount(stamp)
	}

	private fun fade(start: Float, end: Float, value: Float): Float {
		val u = ((value - start) / (end - start)).coerceIn(0f, 1f)

		return u * u * (3f - 2f * u)
	}
}
