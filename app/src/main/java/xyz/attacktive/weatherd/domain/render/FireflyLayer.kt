package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

internal class FireflyLayer {
	private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xFFF6FFA8.toInt(), 0x80D9F25E.toInt(), 0x00C4E04A),
			floatArrayOf(0f, 0.35f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = 0xFFFFFFE6.toInt()
	}

	private val fireflies = Array(COUNT) { Firefly(it) }

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, seconds: Float, flowers: MeadowFlowerTargets? = null) {
		val visibility = fireflyVisibility(params)
		if (visibility <= 0f) {
			return
		}

		val baseRadius = min(width, height) * 0.009f
		for (index in fireflies.indices) {
			val firefly = fireflies[index]
			val alpha = visibility * firefly.brightness(seconds)
			if (alpha <= 0.01f) {
				continue
			}

			val x: Float
			val y: Float
			if (flowers != null && flowers.count > 0 && index % 3 == 0) {
				val flowerIndex = (index / 3).mod(flowers.count)
				x = flowers.x(flowerIndex) + width * 0.025f * sin(seconds * 0.21f + index)
				y = flowers.y(flowerIndex) - height * (0.025f + 0.012f * sin(seconds * 0.27f + index))
			} else {
				x = width * firefly.x(seconds)
				y = height * firefly.y(seconds)
			}

			val radius = baseRadius * firefly.size
			canvas.save()
			canvas.translate(x, y)
			canvas.scale(radius, radius)
			glowPaint.alpha = (255f * alpha).toInt()
			canvas.drawCircle(0f, 0f, 1f, glowPaint)
			corePaint.alpha = (255f * alpha).toInt()
			canvas.drawCircle(0f, 0f, 0.2f, corePaint)
			canvas.restore()
		}
	}

	private class Firefly(index: Int) {
		private val homeX = 0.08f + 0.84f * fraction(index * GOLDEN_RATIO + 0.13f)
		private val homeY = 0.66f + 0.24f * fraction(index * 0.7548777f + 0.41f)
		private val wanderX = 0.35f + 0.3f * fraction(index * 0.5698403f)
		private val wanderY = 0.27f + 0.25f * fraction(index * 0.8191725f + 0.2f)
		private val phase = index * 2.399963f
		private val pulsePeriod = 3f + 4f * fraction(index * 0.4142136f + 0.07f)
		private val pulseOffset = pulsePeriod * fraction(index * 0.3247180f + 0.5f)
		val size = 0.8f + 0.4f * fraction(index * 0.6180340f + 0.33f)

		fun x(seconds: Float) = homeX + 0.07f * sin(seconds * wanderX * 0.3f + phase) + 0.03f * sin(seconds * wanderX * 0.91f + phase * 1.7f)

		fun y(seconds: Float) = homeY + 0.03f * sin(seconds * wanderY * 0.37f + phase * 0.6f) + 0.015f * sin(seconds * wanderY * 1.13f + phase * 2.3f)

		fun brightness(seconds: Float): Float {
			val local = (seconds + pulseOffset).mod(pulsePeriod)
			val flash = if (local < FLASH_SECONDS) {
				val wave = sin(PI.toFloat() * local / FLASH_SECONDS)
				wave * wave
			} else {
				0f
			}

			return EMBER + (1f - EMBER) * flash
		}
	}

	private companion object {
		const val COUNT = 8
		const val FLASH_SECONDS = 0.9f
		const val EMBER = 0.12f
		const val GOLDEN_RATIO = 0.618034f

		fun fraction(value: Float) = value - floor(value)
	}
}
