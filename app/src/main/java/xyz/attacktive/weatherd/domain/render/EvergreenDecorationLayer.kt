package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import xyz.attacktive.weatherd.domain.model.DayPhase

internal data class TreeOrnamentAnchor(val x: Float, val y: Float, val radius: Float, val colorIndex: Int)

internal data class TreeLightAnchor(val x: Float, val y: Float, val phase: Float, val rate: Float, val colorIndex: Int)

internal const val EVERGREEN_ARTWORK_WIDTH = 512f
internal const val EVERGREEN_ARTWORK_HEIGHT = 1024f
internal const val EVERGREEN_STAR_X = 256f
internal const val EVERGREEN_STAR_Y = 44f

/** Restrained ornaments tucked well inside the hero evergreen's 512 × 1024 needle envelope. */
internal val evergreenOrnamentAnchors = arrayOf(
	TreeOrnamentAnchor(246f, 204f, 6.2f, 0),
	TreeOrnamentAnchor(274f, 278f, 6.8f, 1),
	TreeOrnamentAnchor(232f, 304f, 6.6f, 2),
	TreeOrnamentAnchor(262f, 366f, 7.2f, 0),
	TreeOrnamentAnchor(294f, 396f, 7.0f, 1),
	TreeOrnamentAnchor(214f, 456f, 7.4f, 1),
	TreeOrnamentAnchor(252f, 478f, 7.6f, 2),
	TreeOrnamentAnchor(306f, 534f, 7.8f, 0),
	TreeOrnamentAnchor(204f, 566f, 7.6f, 0),
	TreeOrnamentAnchor(272f, 586f, 8.0f, 1),
	TreeOrnamentAnchor(232f, 650f, 8.2f, 2),
	TreeOrnamentAnchor(324f, 668f, 8.0f, 1),
	TreeOrnamentAnchor(186f, 686f, 8.2f, 1),
	TreeOrnamentAnchor(276f, 748f, 8.5f, 0),
	TreeOrnamentAnchor(216f, 784f, 8.6f, 0),
	TreeOrnamentAnchor(338f, 796f, 8.4f, 2),
	TreeOrnamentAnchor(176f, 846f, 8.8f, 1),
	TreeOrnamentAnchor(296f, 858f, 8.8f, 0)
)

/** Warm holiday lights distributed along the hero evergreen's bough tiers. */
internal val evergreenLightAnchors = arrayOf(
	TreeLightAnchor(256f, 152f, 0.2f, 1.8f, 0),
	TreeLightAnchor(240f, 232f, 1.1f, 2.1f, 1),
	TreeLightAnchor(272f, 244f, 2.3f, 1.6f, 0),
	TreeLightAnchor(224f, 336f, 0.7f, 2.4f, 2),
	TreeLightAnchor(258f, 326f, 3.1f, 1.7f, 0),
	TreeLightAnchor(286f, 352f, 4.2f, 2.0f, 1),
	TreeLightAnchor(206f, 424f, 1.9f, 2.3f, 0),
	TreeLightAnchor(244f, 422f, 5.0f, 1.5f, 3),
	TreeLightAnchor(282f, 442f, 2.8f, 2.2f, 0),
	TreeLightAnchor(312f, 464f, 0.4f, 1.9f, 1),
	TreeLightAnchor(194f, 520f, 3.7f, 2.1f, 1),
	TreeLightAnchor(234f, 518f, 1.4f, 1.6f, 0),
	TreeLightAnchor(274f, 528f, 4.6f, 2.5f, 2),
	TreeLightAnchor(318f, 568f, 2.0f, 1.8f, 0),
	TreeLightAnchor(182f, 622f, 5.5f, 2.0f, 0),
	TreeLightAnchor(222f, 616f, 0.9f, 1.7f, 1),
	TreeLightAnchor(264f, 634f, 3.4f, 2.3f, 0),
	TreeLightAnchor(308f, 626f, 4.9f, 1.6f, 3),
	TreeLightAnchor(170f, 730f, 1.6f, 2.2f, 1),
	TreeLightAnchor(248f, 720f, 2.9f, 1.9f, 0),
	TreeLightAnchor(322f, 742f, 4.1f, 2.4f, 2),
	TreeLightAnchor(204f, 832f, 0.5f, 1.7f, 0),
	TreeLightAnchor(262f, 826f, 3.8f, 2.1f, 1),
	TreeLightAnchor(336f, 842f, 5.2f, 1.8f, 0)
)

/** Emissive light strength for evergreen holiday lights: off in daylight, emerging smoothly at dusk and fading through dawn. */
internal fun evergreenLightStrength(params: SceneParams): Float {
	val night = when (params.dayPhase) {
		DayPhase.DAY -> 0f
		DayPhase.DAWN -> 1f - dawnSunriseStrength(params.celestialProgress)
		DayPhase.DUSK -> duskNightStrength(params.celestialProgress)
		DayPhase.NIGHT -> 1f
	}

	val phaseStrength = if (params.dayPhase == DayPhase.DUSK) {
		0.24f * duskWarmStrength(params.celestialProgress) + 0.76f * night
	} else {
		night
	}

	val nightBrightness = 1f - night * (1f - params.nightBrightnessScale.coerceIn(0f, 1f))
	val fogAttenuation = 1f - effectiveFogDensity(params).coerceIn(0f, 1f) * 0.65f

	return (phaseStrength * nightBrightness * fogAttenuation).coerceIn(0f, 1f)
}

/** Gentle deterministic twinkle factor driven solely by the shared animation clock. */
internal fun evergreenLightTwinkle(timeSeconds: Float, phase: Float, rate: Float): Float {
	if (!timeSeconds.isFinite()) {
		return 1f
	}

	return 0.78f + 0.22f * sin(timeSeconds * rate + phase)
}

/** Draws optional festive decorations (star topper, garlands, ornaments, and warm twinkling lights) directly in the dominant foreground evergreen's coordinate space with zero per-frame allocations. */
internal class EvergreenDecorationLayer {
	private val ornamentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = 0x88FFFFFF.toInt()
	}

	private val garlandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}

	private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val starGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xFFFFE8A6.toInt(), 0x90FFD066.toInt(), 0x00FFD066),
			floatArrayOf(0f, 0.36f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	private val lightGlowPaints = Array(LIGHT_COLORS.size) { index ->
		val color = LIGHT_COLORS[index]
		val rgb = color and 0x00FFFFFF
		Paint(Paint.ANTI_ALIAS_FLAG).apply {
			shader = RadialGradient(
				0f,
				0f,
				1f,
				intArrayOf(color, 0x96000000.toInt() or rgb, 0x24000000 or rgb, rgb),
				floatArrayOf(0f, 0.28f, 0.62f, 1f),
				Shader.TileMode.CLAMP
			)
		}
	}

	private val lightCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val starPath = Path()
	private val garlandPath = Path()
	private val movingGarlands = Path()

	init {
		buildStarPath(starPath)
		buildGarlandPath(garlandPath)
	}

	fun draw(canvas: Canvas, destination: RectF, params: SceneParams, timeSeconds: Float, colorFilter: ColorFilter?, bend: TreeBend?) {
		if (destination.width() <= 0f || destination.height() <= 0f) {
			return
		}

		val scaleX = destination.width() / EVERGREEN_ARTWORK_WIDTH
		val scaleY = destination.height() / EVERGREEN_ARTWORK_HEIGHT
		val lightStrength = evergreenLightStrength(params)

		canvas.withSave {
			translate(destination.left, destination.top)
			scale(scaleX, scaleY)
			drawGarlands(this, colorFilter, bend)
			drawOrnaments(this, colorFilter, bend)
			drawLights(this, lightStrength, timeSeconds, bend)
			drawStarTopper(this, colorFilter, lightStrength, timeSeconds, bend)
		}
	}

	private fun drawGarlands(canvas: Canvas, colorFilter: ColorFilter?, bend: TreeBend?) {
		val path = if (bend == null) {
			garlandPath
		} else {
			buildGarlandPath(movingGarlands, bend)
			movingGarlands
		}

		garlandPaint.colorFilter = colorFilter
		garlandPaint.color = GARLAND_SHADOW_COLOR
		garlandPaint.strokeWidth = 5.4f
		canvas.drawPath(path, garlandPaint)
		garlandPaint.color = GARLAND_GOLD_COLOR
		garlandPaint.strokeWidth = 2.6f
		canvas.drawPath(path, garlandPaint)
	}

	private fun drawOrnaments(canvas: Canvas, colorFilter: ColorFilter?, bend: TreeBend?) {
		ornamentPaint.colorFilter = colorFilter
		highlightPaint.colorFilter = colorFilter
		for (ornament in evergreenOrnamentAnchors) {
			val x = bend?.artworkX(ornament.x, ornament.y) ?: ornament.x
			ornamentPaint.color = ORNAMENT_CAP_COLOR
			canvas.drawCircle(x, ornament.y - ornament.radius * 0.92f, 1.8f, ornamentPaint)
			ornamentPaint.color = ORNAMENT_COLORS[ornament.colorIndex]
			canvas.drawCircle(x, ornament.y, ornament.radius, ornamentPaint)
			canvas.drawCircle(
				x - ornament.radius * 0.28f,
				ornament.y - ornament.radius * 0.28f,
				ornament.radius * 0.34f,
				highlightPaint
			)
		}
	}

	private fun drawLights(canvas: Canvas, lightStrength: Float, timeSeconds: Float, bend: TreeBend?) {
		if (lightStrength <= LIGHT_VISIBILITY_FLOOR) {
			return
		}

		for (light in evergreenLightAnchors) {
			val twinkle = evergreenLightTwinkle(timeSeconds, light.phase, light.rate)
			val glowAlpha = (185f * lightStrength * twinkle).roundToInt().coerceIn(0, 255)
			val coreAlpha = (245f * lightStrength * twinkle).roundToInt().coerceIn(0, 255)
			val glowPaint = lightGlowPaints[light.colorIndex]
			glowPaint.alpha = glowAlpha
			val x = bend?.artworkX(light.x, light.y) ?: light.x
			canvas.withTranslation(x, light.y) {
				scale(LIGHT_GLOW_RADIUS, LIGHT_GLOW_RADIUS)
				drawCircle(0f, 0f, 1f, glowPaint)
			}

			lightCorePaint.color = Color.argb(coreAlpha, 255, 250, 232)
			canvas.drawCircle(x, light.y, LIGHT_CORE_RADIUS, lightCorePaint)
		}
	}

	private fun drawStarTopper(canvas: Canvas, colorFilter: ColorFilter?, lightStrength: Float, timeSeconds: Float, bend: TreeBend?) {
		val pulse = evergreenLightTwinkle(timeSeconds, 0.4f, 1.4f)
		val x = bend?.artworkX(EVERGREEN_STAR_X, EVERGREEN_STAR_Y) ?: EVERGREEN_STAR_X
		canvas.withTranslation(x, EVERGREEN_STAR_Y) {
			if (lightStrength > LIGHT_VISIBILITY_FLOOR) {
				starGlowPaint.alpha = (210f * lightStrength * pulse).roundToInt().coerceIn(0, 255)
				withSave {
					scale(STAR_GLOW_RADIUS, STAR_GLOW_RADIUS)
					drawCircle(0f, 0f, 1f, starGlowPaint)
				}
			}

			starPaint.colorFilter = colorFilter
			starPaint.color = STAR_BASE_COLOR
			drawPath(starPath, starPaint)

			if (lightStrength > LIGHT_VISIBILITY_FLOOR) {
				starPaint.colorFilter = null
				starPaint.color = STAR_GLOW_CORE_COLOR
				starPaint.alpha = (235f * lightStrength * pulse).roundToInt().coerceIn(0, 255)
				drawPath(starPath, starPaint)
				starPaint.alpha = 255
			}
		}
	}

	private fun buildStarPath(path: Path) {
		path.reset()
		val points = 5
		val step = (PI / points).toFloat()
		for (vertex in 0 until points * 2) {
			val radius = if (vertex % 2 == 0) { STAR_OUTER_RADIUS } else { STAR_INNER_RADIUS }
			val angle = -PI.toFloat() * 0.5f + vertex * step
			val x = cos(angle) * radius
			val y = sin(angle) * radius
			if (vertex == 0) {
				path.moveTo(x, y)
			} else {
				path.lineTo(x, y)
			}
		}

		path.close()
	}

	private fun buildGarlandPath(path: Path, bend: TreeBend? = null) {
		path.rewind()
		strand(path, bend, 224f, 252f, 258f, 294f, 288f, 266f)
		strand(path, bend, 200f, 418f, 258f, 476f, 312f, 434f)
		strand(path, bend, 176f, 598f, 256f, 672f, 336f, 616f)
		strand(path, bend, 156f, 782f, 258f, 862f, 354f, 800f)
	}

	private fun strand(path: Path, bend: TreeBend?, x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float) {
		if (bend == null) {
			path.moveTo(x0, y0)
			path.quadTo(cx, cy, x1, y1)

			return
		}

		path.moveTo(bend.artworkX(x0, y0), y0)
		for (i in 1..16) {
			val t = i / 16f
			val s = 1f - t
			val x = s * s * x0 + 2f * s * t * cx + t * t * x1
			val y = s * s * y0 + 2f * s * t * cy + t * t * y1
			path.lineTo(bend.artworkX(x, y), y)
		}
	}

	private companion object {
		const val LIGHT_VISIBILITY_FLOOR = 0.01f
		const val LIGHT_GLOW_RADIUS = 17f
		const val LIGHT_CORE_RADIUS = 2.9f
		const val STAR_OUTER_RADIUS = 18f
		const val STAR_INNER_RADIUS = 7.5f
		const val STAR_GLOW_RADIUS = 42f
		const val GARLAND_SHADOW_COLOR = 0xB8876424.toInt()
		const val GARLAND_GOLD_COLOR = 0xDCE8C66B.toInt()
		const val ORNAMENT_CAP_COLOR = 0xFFD9B65B.toInt()
		const val STAR_BASE_COLOR = 0xFFF0C65B.toInt()
		const val STAR_GLOW_CORE_COLOR = 0xFFFFEA9E.toInt()

		val ORNAMENT_COLORS = intArrayOf(
			0xFFC4343B.toInt(),
			0xFFE4B44B.toInt(),
			0xFFBFD4E6.toInt()
		)

		val LIGHT_COLORS = intArrayOf(
			0xFFFFE7B0.toInt(),
			0xFFFFC86A.toInt(),
			0xFFFF7A6B.toInt(),
			0xFF7BE0A8.toInt()
		)
	}
}
