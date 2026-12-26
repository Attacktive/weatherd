package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal fun winterSnowRate(params: SceneParams): Float {
	val snow = params.precipitation
	if (params.backdropScene != BackdropScene.LONE_TREE || params.treeSeason != TreeSeason.WINTER || snow?.kind != PrecipitationKind.SNOW) {
		return 0f
	}

	return ((0.4f + 0.6f * snow.severity) * params.precipitationScale).coerceIn(0f, 2f)
}

internal class LoneTreeSnow {
	private var previousNanos = Long.MIN_VALUE
	private var depth = 0f
	private val extension = RectF()
	private val untrackedSnow = Rect(360, 0, 480, 320)
	private val crystal = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

	fun reset() {
		previousNanos = Long.MIN_VALUE
		depth = 0f
	}

	fun update(params: SceneParams, nanos: Long): Int {
		val rate = winterSnowRate(params)
		if (rate <= 0f || nanos < previousNanos) {
			depth = 0f
		} else if (previousNanos != Long.MIN_VALUE && depth < 1f) {
			depth = (depth + (nanos - previousNanos) / 30_000_000_000f * rate).coerceAtMost(1f)
		}

		previousNanos = if (rate > 0f) { nanos } else { Long.MIN_VALUE }

		return (255f * depth).toInt()
	}

	fun drawField(canvas: Canvas, field: Bitmap, paint: Paint, meadow: RectF, width: Float, bottom: Float, time: Float) {
		canvas.drawGround(field, null, meadow, paint, bottom)
		if (meadow.left > 0f) {
			// Extend only the open field; the winding trail must never repeat in wide views.
			extension.set(0f, meadow.top, meadow.left, meadow.bottom)
			canvas.drawGround(field, untrackedSnow, extension, paint, bottom)
			extension.set(meadow.right, meadow.top, width, meadow.bottom)
			canvas.drawGround(field, untrackedSnow, extension, paint, bottom)
		}

		crystal.colorFilter = paint.colorFilter
		val top = meadow.top + meadow.height() * 0.24f
		val scale = meadow.height() / 480f
		for (index in 1..72) {
			val phase = (time * 0.17f + index * 0.618034f) % 1f
			if (phase >= 0.12f) {
				continue
			}

			val glint = 1f - abs(phase / 0.06f - 1f)
			val x = width * (index * 0.414214f % 1f)
			val z = index * 0.732051f % 1f
			crystal.alpha = (paint.alpha * glint * 0.85f).toInt()
			canvas.drawCircle(x, top + z * (bottom - top), scale * (0.6f + z * glint), crystal)
		}
	}
}

/** Prewarm a wind-sculpted blanket at one third of meadow resolution, leaving the compressed trail visible. */
internal fun winterSnowField(): Bitmap {
	val random = Random(602)
	val pixels = IntArray(480 * 320)
	for (row in 56 until 320) {
		val y = 1600f + row * 3f
		val z = (y - 1760f) / 800f
		val center = loneTreeTrailCenterX(y)
		val halfWidth = 8f + 166f * z.pow(1.1f)
		val fade = (z * 12f).coerceAtMost(1f)
		var ripple = 0f
		for (column in 0 until 480) {
			ripple = ripple * 0.91f + (random.nextFloat() - 0.5f) * 6f
			val distance = abs(column * 3f - center) / halfWidth + ripple * 0.012f
			val verge = (1f - abs(distance - 0.95f) * 3f).coerceAtLeast(0f)
			val shade = (11f + ripple - verge * 10f + random.nextFloat() * 5f).toInt().coerceIn(0, 36)
			val blanket = if (distance < 0.9f) { 85f } else { 165f }
			val alpha = ((blanket + verge * 80f) * fade).toInt()
			pixels[row * 480 + column] = Color.argb(alpha, 255 - shade, 255 - shade * 3 / 4, 255 - shade / 3)
		}
	}

	return Bitmap.createBitmap(pixels, 480, 320, Bitmap.Config.ARGB_8888)
}

/** Trace just the upward-facing edges of the selected crown during prewarm, before the wind mesh bends it. */
internal fun winterBranchSnow(crown: Bitmap): Bitmap {
	val width = crown.width
	val pixels = IntArray(width * crown.height)
	crown.getPixels(pixels, 0, width, 0, 0, width, crown.height)
	for (index in 0 until pixels.size - width * 2) {
		val below = Color.alpha(pixels[index + width])
		val deeper = Color.alpha(pixels[index + width * 2])
		val alpha = (maxOf(below, deeper / 2) - Color.alpha(pixels[index])).coerceAtLeast(0)
		pixels[index] = Color.argb(alpha, 245, 249, 255)
	}

	pixels.fill(0, pixels.size - width * 2)

	return Bitmap.createBitmap(pixels, width, crown.height, Bitmap.Config.ARGB_8888)
}
