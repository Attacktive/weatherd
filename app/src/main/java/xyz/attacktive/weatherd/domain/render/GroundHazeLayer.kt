package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.DayPhase

internal class GroundHazeLayer {
	private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = LinearGradient(
			0f,
			0f,
			0f,
			1f,
			intArrayOf(0x00FFFFFF, 0x2EFFFFFF, 0x9EFFFFFF.toInt(), 0xE6FFFFFF.toInt()),
			floatArrayOf(0f, 0.35f, 0.72f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	private val wispPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0x99FFFFFF.toInt(), 0x40FFFFFF, 0x00FFFFFF),
			floatArrayOf(0f, 0.5f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	private val wisps = arrayOf(
		Wisp(offset = 0.12f, verticalFraction = 0.78f, radiusX = 0.48f, radiusY = 0.34f, speedScale = 0.85f, opacity = 0.9f, phase = 0.4f),
		Wisp(offset = 0.48f, verticalFraction = 0.86f, radiusX = 0.56f, radiusY = 0.38f, speedScale = 1.15f, opacity = 1f, phase = 2.1f),
		Wisp(offset = 0.82f, verticalFraction = 0.74f, radiusX = 0.44f, radiusY = 0.30f, speedScale = 0.72f, opacity = 0.8f, phase = 4.2f),
		Wisp(offset = 0.28f, verticalFraction = 0.92f, radiusX = 0.62f, radiusY = 0.36f, speedScale = 1f, opacity = 0.85f, phase = 5.3f)
	)

	private var cachedTint = 0
	private var lastSeconds = Float.NaN
	private var driftPhase = 0f

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, seconds: Float) {
		val visibility = groundHazeVisibility(params)
		if (visibility <= 0f) {
			return
		}

		updateTint(tintColor(params))

		val bandHeight = height * BAND_HEIGHT_FRACTION
		val top = height - bandHeight

		canvas.save()
		canvas.translate(0f, top)
		canvas.scale(width, bandHeight)
		veilPaint.alpha = (255f * VEIL_MAX_ALPHA * visibility).roundToInt().coerceIn(0, 255)
		canvas.drawRect(0f, 0f, 1f, 1f, veilPaint)
		canvas.restore()

		val driftSpeed = BASE_DRIFT_SPEED + WIND_DRIFT_SPEED * params.windFactor.coerceIn(0f, 1f) * params.windScale.coerceIn(0f, 2f)
		driftPhase = if (lastSeconds.isNaN() || seconds < lastSeconds) {
			seconds * driftSpeed
		} else {
			driftPhase + (seconds - lastSeconds) * driftSpeed
		}

		lastSeconds = seconds

		for (wisp in wisps) {
			val margin = wisp.radiusX
			val span = 1f + margin * 2f
			val xFraction = (wisp.offset * span + driftPhase * wisp.speedScale).mod(span) - margin
			val breath = 0.88f + 0.12f * sin(seconds * BREATH_SPEED + wisp.phase)
			val y = top + bandHeight * (wisp.verticalFraction + 0.03f * sin(seconds * SWAY_SPEED + wisp.phase * 1.3f))
			val rx = width * wisp.radiusX
			val ry = bandHeight * wisp.radiusY

			canvas.save()
			canvas.translate(width * xFraction, y)
			canvas.scale(rx, ry)
			wispPaint.alpha = (255f * WISP_MAX_ALPHA * visibility * wisp.opacity * breath).roundToInt().coerceIn(0, 255)
			canvas.drawCircle(0f, 0f, 1f, wispPaint)
			canvas.restore()
		}
	}

	private fun updateTint(tint: Int) {
		if (tint == cachedTint) {
			return
		}

		val filter = PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY)
		veilPaint.colorFilter = filter
		wispPaint.colorFilter = filter
		cachedTint = tint
	}

	private fun tintColor(params: SceneParams): Int {
		val nightScale = NIGHT_TINT_FLOOR + (1f - NIGHT_TINT_FLOOR) * params.nightBrightnessScale.coerceIn(0f, 1f)
		val nightRed = NIGHT_RED * nightScale
		val nightGreen = NIGHT_GREEN * nightScale
		val nightBlue = NIGHT_BLUE * nightScale
		val dawnWarmth = if (params.dayPhase == DayPhase.DAWN) {
			dawnSunriseStrength(params.celestialProgress.coerceIn(0f, 1f))
		} else {
			0f
		}

		val red = (nightRed + (DAWN_RED - nightRed) * dawnWarmth).roundToInt().coerceIn(0, 255)
		val green = (nightGreen + (DAWN_GREEN - nightGreen) * dawnWarmth).roundToInt().coerceIn(0, 255)
		val blue = (nightBlue + (DAWN_BLUE - nightBlue) * dawnWarmth).roundToInt().coerceIn(0, 255)

		return Color.rgb(red, green, blue)
	}

	private class Wisp(
		val offset: Float,
		val verticalFraction: Float,
		val radiusX: Float,
		val radiusY: Float,
		val speedScale: Float,
		val opacity: Float,
		val phase: Float
	)

	private companion object {
		const val BAND_HEIGHT_FRACTION = 0.30f
		const val VEIL_MAX_ALPHA = 0.69f
		const val WISP_MAX_ALPHA = 0.39f
		const val BASE_DRIFT_SPEED = 0.004f
		const val WIND_DRIFT_SPEED = 0.012f
		const val BREATH_SPEED = (PI * 2.0 / 18.0).toFloat()
		const val SWAY_SPEED = (PI * 2.0 / 24.0).toFloat()
		const val NIGHT_TINT_FLOOR = 0.35f
		const val NIGHT_RED = 148f
		const val NIGHT_GREEN = 166f
		const val NIGHT_BLUE = 192f
		const val DAWN_RED = 248f
		const val DAWN_GREEN = 242f
		const val DAWN_BLUE = 234f
	}
}
