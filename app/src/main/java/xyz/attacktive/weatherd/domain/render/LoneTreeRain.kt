package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.random.Random
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

internal class LoneTreeRain {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		strokeCap = Paint.Cap.ROUND
	}

	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val xPositions = FloatArray(CONTACT_COUNT)
	private val depths = FloatArray(CONTACT_COUNT)
	private val phases = FloatArray(CONTACT_COUNT)

	init {
		val random = Random(626)
		for (index in 0 until CONTACT_COUNT) {
			xPositions[index] = 0.03f + random.nextFloat() * 0.94f
			depths[index] = random.nextFloat()
			phases[index] = random.nextFloat() * 0.5f
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		val precipitation = params.precipitation
		if (precipitation?.kind != PrecipitationKind.RAIN || params.precipitationScale <= 0f || width <= 0f || height <= 0f) {
			return
		}

		val count = precipitationDropCount(precipitation, params.precipitationScale, 360f, 780f).coerceAtMost(CONTACT_COUNT)
		val time = ((timeSeconds % CYCLE_SECONDS) + CYCLE_SECONDS) % CYCLE_SECONDS
		val groundTop = height * (0.75f - params.sceneryVerticalOffset)
		val scale = minOf(width / 360f, height / 780f)
		val slant = rainSlant(params.windFactor, params.windScale, precipitation.observed)
		lighting.applyTo(paint, params)
		paint.strokeWidth = maxOf(1f, scale * 0.9f)

		for (index in 0 until count) {
			val phase = (index + phases[index]) * CYCLE_SECONDS / count
			val age = (time - phase + CYCLE_SECONDS) % CYCLE_SECONDS
			if (age >= APPROACH_SECONDS + SPLASH_SECONDS) {
				continue
			}

			val x = xPositions[index] * width
			val y = groundTop + depths[index] * (height - groundTop)
			val size = scale * (0.75f + 0.65f * depths[index])
			if (age < APPROACH_SECONDS) {
				val distance = height * 0.022f * (1f - age / APPROACH_SECONDS)
				val tail = distance + size * 5f
				paint.color = Color.argb(155, 235, 245, 255)
				canvas.drawLine(x - tail * slant, y - tail, x - distance * slant, y - distance, paint)
			} else {
				val progress = (age - APPROACH_SECONDS) / SPLASH_SECONDS
				val spread = size * (1f + progress * 3.5f)
				val rise = size * (1f - progress) * 3.2f
				paint.color = Color.argb((105f * (1f - progress)).toInt(), 35, 49, 62)
				canvas.drawLine(x - spread, y + size, x + spread, y + size, paint)
				paint.color = Color.argb((200f * (1f - progress)).toInt(), 244, 251, 255)
				canvas.drawLine(x, y, x - spread, y - rise, paint)
				canvas.drawLine(x, y, x + spread, y - rise * 0.7f, paint)
			}
		}
	}

	private companion object {
		const val CONTACT_COUNT = 48
		const val CYCLE_SECONDS = 1.4f
		const val APPROACH_SECONDS = 0.12f
		const val SPLASH_SECONDS = 0.26f
	}
}
