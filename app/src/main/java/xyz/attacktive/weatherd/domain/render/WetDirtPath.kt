package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.withSave
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

private const val WET_PATH_WIDTH = 480
private const val WET_PATH_HEIGHT = 320
private const val VILLAGE_WET_FADE_SPAN_ART = 75f

internal const val VILLAGE_LANE_TOP_ART = 1795f
internal const val VILLAGE_LANE_SPAN_ART = LONE_TREE_ART_HEIGHT - VILLAGE_LANE_TOP_ART

/** Keep Village wet sheen (including bilinear filtering) strictly below the baked front fences (`y <= 1920`), bushes (`<= 1914`), and well (`1893`). */
internal const val VILLAGE_WET_LANE_START_ART = 1926f

/** Mirrors `paint_village_lane` in `scripts/generate-village.py`, including the bend left of the well. */
internal fun villageLaneCenterX(refY: Float): Float {
	val foreground = (refY - 2025f) / 535f
	val bend = (refY - 1822f) / 68f

	return 665f + 190f * foreground * foreground - 121f * exp(-bend * bend)
}

/** Mirrors `paint_village_lane`'s half-width in `scripts/generate-village.py`. */
internal fun villageLaneHalfWidth(refY: Float): Float {
	val z = ((refY - VILLAGE_LANE_TOP_ART) / VILLAGE_LANE_SPAN_ART).coerceIn(0f, 1f)

	return 5f + 135f * z
}

internal enum class WetPathKind(val scene: BackdropScene, val seed: Int) {
	LONE_TREE(BackdropScene.LONE_TREE, 677),
	VILLAGE(BackdropScene.VILLAGE, 5779)
}

internal fun wetPathStrength(params: SceneParams): Float {
	val precipitation = params.precipitation
	val supported = params.backdropScene == BackdropScene.LONE_TREE || params.backdropScene == BackdropScene.VILLAGE
	if (!supported || precipitation?.kind != PrecipitationKind.RAIN || params.precipitationScale <= 0f) {
		return 0f
	}

	val severityFactor = 0.45f + 0.55f * precipitation.severity.coerceIn(0f, 1f)
	val intensity = params.precipitationScale.coerceIn(0f, 1.5f)

	return (severityFactor * intensity).coerceIn(0f, 1.2f)
}

/** Pre-baked wet soil darkening and broken sky-lit puddle sheen mapped 1:1 onto a dirt trail or village lane. */
internal class WetDirtPath(private val kind: WetPathKind) {
	private val dampPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val sheenPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

	val isReady get() = prepared[kind] != null

	fun prewarm() {
		if (prepared[kind] != null) {
			return
		}

		synchronized(WetDirtPath::class.java) {
			if (prepared[kind] == null) {
				prepared = prepared + (kind to buildTextures(kind))
			}
		}
	}

	fun draw(canvas: Canvas, ground: RectF, visibleBottom: Float, params: SceneParams, lighting: ColorFilter?, rainClip: RainCloudClip? = null, surfaceHeight: Float = 0f) {
		if (params.backdropScene != kind.scene) {
			return
		}

		val strength = wetPathStrength(params)
		if (strength <= 0f) {
			return
		}

		val textures = prepared[kind] ?: return
		if (rainClip == null) {
			drawTextures(canvas, ground, visibleBottom, textures, strength, lighting)

			return
		}

		// Shift the clip 1 px downward so filtered bitmap edges never bleed a fractional pixel above the sloped cloud boundary.
		val clipShift = surfaceHeight * params.sceneryVerticalOffset + 1f
		canvas.withSave {
			translate(0f, clipShift)
			rainClip.clip(this)
			translate(0f, -clipShift)
			drawTextures(this, ground, visibleBottom, textures, strength, lighting)
		}
	}

	private fun drawTextures(canvas: Canvas, ground: RectF, visibleBottom: Float, textures: Textures, strength: Float, lighting: ColorFilter?) {
		dampPaint.alpha = (118f * strength).roundToInt().coerceIn(0, 165)
		canvas.drawGround(textures.damp, null, ground, dampPaint, visibleBottom)

		sheenPaint.colorFilter = lighting
		sheenPaint.alpha = (182f * strength).roundToInt().coerceIn(0, 225)
		canvas.drawGround(textures.sheen, null, ground, sheenPaint, visibleBottom)
	}

	private class Textures(val damp: Bitmap, val sheen: Bitmap)

	private companion object {
		@Volatile
		var prepared = emptyMap<WetPathKind, Textures>()

		fun buildTextures(kind: WetPathKind): Textures {
			val dampPixels = IntArray(WET_PATH_WIDTH * WET_PATH_HEIGHT)
			val sheenPixels = IntArray(WET_PATH_WIDTH * WET_PATH_HEIGHT)

			for (row in 0 until WET_PATH_HEIGHT) {
				val refY = LONE_TREE_MEADOW_TOP_ART + (row + 0.5f) / WET_PATH_HEIGHT * LONE_TREE_MEADOW_HEIGHT_ART
				val rowGeometry = rowGeometry(kind, refY) ?: continue
				val z = rowGeometry.z
				val center = rowGeometry.center
				val halfWidth = rowGeometry.halfWidth
				val horizonFade = rowGeometry.fade
				val foreshortenedZ = z.pow(0.68f)

				for (column in 0 until WET_PATH_WIDTH) {
					val refX = (column + 0.5f) / WET_PATH_WIDTH * LONE_TREE_ART_WIDTH
					val u = (refX - center) / halfWidth
					val absU = abs(u)
					if (absU > 1.22f) {
						continue
					}

					val edgeNoise = valueNoise(u * 2.4f + 7.1f, foreshortenedZ * 18f + 2.3f, kind.seed) - 0.5f
					val shiftedDist = absU + edgeNoise * 0.18f
					val trailMask = (1f - smoothstep(0.76f, 1.08f, shiftedDist)) * horizonFade
					if (trailMask <= 0f) {
						continue
					}

					val dampNoise = valueNoise(u * 4.5f + 1.7f, foreshortenedZ * 26f + 9.4f, kind.seed)
					val dampAlpha = (255f * trailMask * (0.68f + 0.32f * dampNoise) * (0.55f + 0.45f * z)).roundToInt().coerceIn(0, 255)
					dampPixels[row * WET_PATH_WIDTH + column] = Color.argb(dampAlpha, 34, 28, 22)

					val poolBroad = valueNoise(u * 3.2f + 13.4f, foreshortenedZ * 15f + 5.1f, kind.seed)
					val poolDetail = valueNoise(u * 7.8f + 4.2f, foreshortenedZ * 38f + 17.6f, kind.seed)
					val microGlint = valueNoise(u * 16f + 23.1f, foreshortenedZ * 72f + 11.2f, kind.seed)
					val poolField = poolBroad * 0.62f + poolDetail * 0.38f

					// Favor shallow puddles inside the trail ruts and stronger foreground grazing reflection.
					val innerMask = (1f - smoothstep(0.48f, 0.96f, shiftedDist)) * horizonFade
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

		fun rowGeometry(kind: WetPathKind, refY: Float) = when (kind) {
			WetPathKind.LONE_TREE -> {
				if (refY <= LONE_TREE_TRAIL_TOP_ART + 4f) {
					null
				} else {
					val z = ((refY - LONE_TREE_TRAIL_TOP_ART) / LONE_TREE_TRAIL_SPAN_ART).coerceIn(0f, 1f)

					RowGeometry(z, loneTreeTrailCenterX(refY), loneTreeTrailHalfWidth(refY), smoothstep(0.02f, 0.16f, z))
				}
			}

			WetPathKind.VILLAGE -> {
				if (refY <= VILLAGE_WET_LANE_START_ART) {
					null
				} else {
					val z = ((refY - VILLAGE_LANE_TOP_ART) / VILLAGE_LANE_SPAN_ART).coerceIn(0f, 1f)
					val fade = smoothstep(0f, VILLAGE_WET_FADE_SPAN_ART, refY - VILLAGE_WET_LANE_START_ART)

					RowGeometry(z, villageLaneCenterX(refY), villageLaneHalfWidth(refY), fade)
				}
			}
		}

		fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
			val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)

			return t * t * (3f - 2f * t)
		}

		fun valueNoise(x: Float, y: Float, seed: Int): Float {
			val x0 = floor(x).toInt()
			val y0 = floor(y).toInt()
			val fx = x - x0
			val fy = y - y0
			val ux = fx * fx * (3f - 2f * fx)
			val uy = fy * fy * (3f - 2f * fy)

			val n00 = hash2d(x0, y0, seed)
			val n10 = hash2d(x0 + 1, y0, seed)
			val n01 = hash2d(x0, y0 + 1, seed)
			val n11 = hash2d(x0 + 1, y0 + 1, seed)

			val nx0 = n00 + (n10 - n00) * ux
			val nx1 = n01 + (n11 - n01) * ux

			return nx0 + (nx1 - nx0) * uy
		}

		fun hash2d(x: Int, y: Int, seed: Int): Float {
			var mixed = x * 374761393 + y * 668265263 + seed
			mixed = (mixed xor (mixed ushr 13)) * 1274126177
			mixed = mixed xor (mixed ushr 16)

			return (mixed ushr 8) / 16_777_216f
		}
	}

	private class RowGeometry(val z: Float, val center: Float, val halfWidth: Float, val fade: Float)
}
