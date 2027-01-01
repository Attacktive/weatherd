package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

private const val WET_PATH_WIDTH = 480
private const val WET_PATH_HEIGHT = 320

internal fun loneTreeWetPathStrength(params: SceneParams): Float {
	val precipitation = params.precipitation
	if (params.backdropScene != BackdropScene.LONE_TREE || precipitation?.kind != PrecipitationKind.RAIN || params.precipitationScale <= 0f) {
		return 0f
	}

	val severityFactor = 0.45f + 0.55f * precipitation.severity.coerceIn(0f, 1f)
	val intensity = params.precipitationScale.coerceIn(0f, 1.5f)

	return (severityFactor * intensity).coerceIn(0f, 1.2f)
}

/** Pre-baked wet soil darkening and broken sky-lit puddle sheen mapped 1:1 onto the Lone tree meadow trail. */
internal class LoneTreeWetPath {
	private val dampPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val sheenPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

	val isReady get() = prepared != null

	fun prewarm() {
		if (prepared != null) {
			return
		}

		synchronized(LoneTreeWetPath::class.java) {
			if (prepared == null) {
				prepared = buildTextures()
			}
		}
	}

	fun draw(canvas: Canvas, meadow: RectF, visibleBottom: Float, params: SceneParams, lighting: ColorFilter?) {
		val strength = loneTreeWetPathStrength(params)
		if (strength <= 0f) {
			return
		}

		val textures = prepared ?: return
		dampPaint.alpha = (118f * strength).roundToInt().coerceIn(0, 165)
		canvas.drawGround(textures.damp, null, meadow, dampPaint, visibleBottom)

		sheenPaint.colorFilter = lighting
		sheenPaint.alpha = (182f * strength).roundToInt().coerceIn(0, 225)
		canvas.drawGround(textures.sheen, null, meadow, sheenPaint, visibleBottom)
	}

	private class Textures(val damp: Bitmap, val sheen: Bitmap)

	private companion object {
		@Volatile
		var prepared: Textures? = null

		fun buildTextures(): Textures {
			val dampPixels = IntArray(WET_PATH_WIDTH * WET_PATH_HEIGHT)
			val sheenPixels = IntArray(WET_PATH_WIDTH * WET_PATH_HEIGHT)

			for (row in 0 until WET_PATH_HEIGHT) {
				val refY = LONE_TREE_MEADOW_TOP_ART + (row + 0.5f) / WET_PATH_HEIGHT * LONE_TREE_MEADOW_HEIGHT_ART
				if (refY <= LONE_TREE_TRAIL_TOP_ART + 4f) {
					continue
				}

				val z = ((refY - LONE_TREE_TRAIL_TOP_ART) / LONE_TREE_TRAIL_SPAN_ART).coerceIn(0f, 1f)
				val center = loneTreeTrailCenterX(refY)
				val halfWidth = loneTreeTrailHalfWidth(refY)
				val horizonFade = smoothstep(0.02f, 0.16f, z)
				val foreshortenedZ = z.pow(0.68f)

				for (column in 0 until WET_PATH_WIDTH) {
					val refX = (column + 0.5f) / WET_PATH_WIDTH * LONE_TREE_ART_WIDTH
					val u = (refX - center) / halfWidth
					val absU = abs(u)
					if (absU > 1.22f) {
						continue
					}

					val edgeNoise = valueNoise(u * 2.4f + 7.1f, foreshortenedZ * 18f + 2.3f) - 0.5f
					val shiftedDist = absU + edgeNoise * 0.18f
					val trailMask = (1f - smoothstep(0.76f, 1.08f, shiftedDist)) * horizonFade
					if (trailMask <= 0f) {
						continue
					}

					val dampNoise = valueNoise(u * 4.5f + 1.7f, foreshortenedZ * 26f + 9.4f)
					val dampAlpha = (255f * trailMask * (0.68f + 0.32f * dampNoise) * (0.55f + 0.45f * z)).roundToInt().coerceIn(0, 255)
					dampPixels[row * WET_PATH_WIDTH + column] = Color.argb(dampAlpha, 34, 28, 22)

					val poolBroad = valueNoise(u * 3.2f + 13.4f, foreshortenedZ * 15f + 5.1f)
					val poolDetail = valueNoise(u * 7.8f + 4.2f, foreshortenedZ * 38f + 17.6f)
					val microGlint = valueNoise(u * 16f + 23.1f, foreshortenedZ * 72f + 11.2f)
					val poolField = poolBroad * 0.62f + poolDetail * 0.38f

					// Favor shallow puddles inside the trail ruts and stronger foreground grazing reflection.
					val innerMask = 1f - smoothstep(0.48f, 0.96f, shiftedDist)
					val depthGain = 0.28f + 0.72f * z.pow(0.85f)
					val puddle = smoothstep(0.50f, 0.72f, poolField) * innerMask
					val specular = smoothstep(0.64f, 0.86f, poolField * 0.7f + microGlint * 0.3f) * innerMask
					val baseGloss = 0.16f * trailMask * depthGain
					val sheenStrength = (baseGloss + puddle * 0.62f * depthGain + specular * 0.48f * depthGain).coerceIn(0f, 1f)
					val sheenAlpha = (255f * sheenStrength).roundToInt().coerceIn(0, 255)
					if (sheenAlpha > 0) {
						val brightness = (specular * 0.65f + puddle * 0.35f).coerceIn(0f, 1f)
						val red = (196f + 42f * brightness).roundToInt()
						val green = (210f + 35f * brightness).roundToInt()
						val blue = (224f + 28f * brightness).roundToInt()
						sheenPixels[row * WET_PATH_WIDTH + column] = Color.argb(sheenAlpha, red, green, blue)
					}
				}
			}

			val damp = Bitmap.createBitmap(dampPixels, WET_PATH_WIDTH, WET_PATH_HEIGHT, Bitmap.Config.ARGB_8888)
			val sheen = Bitmap.createBitmap(sheenPixels, WET_PATH_WIDTH, WET_PATH_HEIGHT, Bitmap.Config.ARGB_8888)

			return Textures(damp, sheen)
		}

		fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
			val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)

			return t * t * (3f - 2f * t)
		}

		fun valueNoise(x: Float, y: Float): Float {
			val x0 = floor(x).toInt()
			val y0 = floor(y).toInt()
			val fx = x - x0
			val fy = y - y0
			val ux = fx * fx * (3f - 2f * fx)
			val uy = fy * fy * (3f - 2f * fy)

			val n00 = hash2d(x0, y0)
			val n10 = hash2d(x0 + 1, y0)
			val n01 = hash2d(x0, y0 + 1)
			val n11 = hash2d(x0 + 1, y0 + 1)

			val nx0 = n00 + (n10 - n00) * ux
			val nx1 = n01 + (n11 - n01) * ux

			return nx0 + (nx1 - nx0) * uy
		}

		fun hash2d(x: Int, y: Int): Float {
			var mixed = x * 374761393 + y * 668265263 + 677
			mixed = (mixed xor (mixed ushr 13)) * 1274126177
			mixed = mixed xor (mixed ushr 16)

			return (mixed ushr 8) / 16_777_216f
		}
	}
}
