package xyz.attacktive.weatherd.domain.render

import kotlin.math.roundToInt
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withTranslation
import xyz.attacktive.weatherd.domain.model.DayPhase

internal class DistantLights(private val anchors: FloatArray) {
	private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xFFFFD39C.toInt(), 0xD0FFD39C.toInt(), 0x30FFB96F, 0x00FFB96F),
			floatArrayOf(0f, 0.28f, 0.5f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	fun draw(canvas: Canvas, destination: RectF, params: SceneParams) {
		val night = when (params.dayPhase) {
			DayPhase.DAY -> 0f
			DayPhase.DAWN -> 1f - dawnSunriseStrength(params.celestialProgress)
			DayPhase.DUSK -> duskNightStrength(params.celestialProgress)
			DayPhase.NIGHT -> 1f
		}

		val strength = if (params.dayPhase == DayPhase.DUSK) {
			0.18f * duskWarmStrength(params.celestialProgress) + 0.82f * night
		} else {
			night
		}

		val brightness = 1f - night * (1f - params.nightBrightnessScale.coerceIn(0f, 1f))
		val alpha = (235f * strength * brightness * (1f - effectiveFogDensity(params).coerceIn(0f, 1f))).roundToInt()
		if (alpha <= 0) {
			return
		}

		lightPaint.alpha = alpha
		val radius = destination.width() * 0.0055f
		var index = 0
		while (index < anchors.size) {
			val x = destination.left + destination.width() * anchors[index]
			val y = destination.top + destination.height() * anchors[index + 1]

			canvas.withTranslation(x, y) {
				canvas.scale(radius, radius)
				canvas.drawCircle(0f, 0f, 1f, lightPaint)
			}

			index += 2
		}
	}
}
