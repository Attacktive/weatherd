package xyz.attacktive.weatherd.domain.render

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.withSave
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import xyz.attacktive.weatherd.R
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
	val active get() = previousNanos != Long.MIN_VALUE
	val buildupAlpha get() = (255f * depth).toInt()
	private val extension = RectF()
	private val center = Rect(0, 0, FIELD_WIDTH, FIELD_HEIGHT)
	private val leftTile = Rect(FIELD_WIDTH, 0, FIELD_WIDTH * 3 / 2, FIELD_HEIGHT)
	private val rightTile = Rect(FIELD_WIDTH * 3 / 2, 0, FIELD_WIDTH * 2, FIELD_HEIGHT)
	private val crystal = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

	fun reset() {
		previousNanos = Long.MIN_VALUE
		depth = 0f
	}

	fun update(params: SceneParams, nanos: Long) {
		val rate = winterSnowRate(params)
		if (rate <= 0f || nanos < previousNanos) {
			depth = 0f
		} else if (previousNanos != Long.MIN_VALUE && depth < 1f) {
			depth = (depth + (nanos - previousNanos) / 30_000_000_000f * rate).coerceAtMost(1f)
		}

		previousNanos = if (rate > 0f) { nanos } else { Long.MIN_VALUE }
	}

	private fun drawBlanket(canvas: Canvas, field: Bitmap, paint: Paint, meadow: RectF, width: Float, bottom: Float) {
		canvas.drawGround(field, center, meadow, paint, bottom)
		if (meadow.left <= 0f) {
			return
		}

		val tileWidth = meadow.width() * 0.5f
		var edge = meadow.left
		var mirrored = false
		while (edge > 0f) {
			extension.set(edge - tileWidth, meadow.top, edge, meadow.bottom)
			canvas.drawGroundExtension(field, leftTile, extension, paint, bottom, mirrored)
			extension.set(width - edge, meadow.top, width - edge + tileWidth, meadow.bottom)
			canvas.drawGroundExtension(field, rightTile, extension, paint, bottom, mirrored)
			mirrored = !mirrored
			edge -= tileWidth
		}
	}

	fun drawField(canvas: Canvas, field: WinterSnowField, paint: Paint, meadow: RectF, width: Float, bottom: Float, time: Float) {
		val alpha = buildupAlpha
		if (alpha < 255) {
			drawBlanket(canvas, field.settled, paint, meadow, width, bottom)
		} else {
			// Only the feathered horizon still shows the lower blanket at full depth.
			canvas.withSave {
				clipRect(0f, meadow.top, width, meadow.top + meadow.height() * 0.2f)
				drawBlanket(canvas, field.settled, paint, meadow, width, bottom)
			}
		}

		if (alpha == 0) {
			return
		}

		paint.alpha = alpha
		drawBlanket(canvas, field.deep, paint, meadow, width, bottom)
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

private const val FIELD_WIDTH = 1440
private const val FIELD_HEIGHT = 960
private const val MEADOW_START = 150

/** Both depths share the same wind-carved ridges so they stay fixed as the banks fill in. */
internal class WinterSnowField(resources: Resources) {
	val settled = Bitmap.createBitmap(FIELD_WIDTH * 2, FIELD_HEIGHT, Bitmap.Config.ARGB_8888)
	val deep = Bitmap.createBitmap(FIELD_WIDTH * 2, FIELD_HEIGHT, Bitmap.Config.ARGB_8888)

	init {
		prepareBlankets()
		val options = BitmapFactory.Options().apply { inScaled = false }
		val details = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.lone_tree_winter_details, options))
		try {
			Canvas(settled).drawBitmap(details, 0f, 0f, null)
			Canvas(deep).drawBitmap(details, 0f, -FIELD_HEIGHT.toFloat(), null)
		} finally {
			details.recycle()
		}
	}

	// Keep the relief grid out of scope while the full-resolution atlas is decoded.
	private fun prepareBlankets() {
		val random = Random(602)
		val relief = FloatArray(FIELD_WIDTH * FIELD_HEIGHT)
		addDrifts(relief, random, 110, 315, 54, 18f)
		addDrifts(relief, random, 640, 114, 18, 11f)
		addDrifts(relief, random, 2300, 42, 6, 6f)
		val pixels = IntArray(FIELD_WIDTH * 2)
		val horizon = FloatArray(FIELD_WIDTH) { loneTreeTrailHorizonY(it.toFloat()) }
		fillBlanket(settled, pixels, relief, horizon, deep = false)
		fillBlanket(deep, pixels, relief, horizon, deep = true)
	}

	/** Taper each curved crest at both ends and shade its leeward slope. */
	private fun addDrifts(relief: FloatArray, random: Random, count: Int, length: Int, height: Int, strength: Float) {
		repeat(count) {
			val x = random.nextInt(FIELD_WIDTH)
			val y = random.nextInt(MEADOW_START + 6, FIELD_HEIGHT)
			val perspective = 0.35f + 0.65f * y / FIELD_HEIGHT
			val radius = (length * perspective * (0.55f + random.nextFloat())).toInt()
			val rise = height * perspective * (0.65f + random.nextFloat())
			val slant = (random.nextFloat() - 0.65f) * rise
			val curve = (random.nextFloat() - 0.5f) * rise
			for (dx in -radius..radius) {
				val u = dx.toFloat() / radius
				val taper = 1f - u * u
				val weight = strength * taper * taper * 3.5f
				val ridge = y + slant * u + curve * u * u
				val column = (x + dx + FIELD_WIDTH) % FIELD_WIDTH
				val start = maxOf(0, (ridge - rise).toInt())
				val end = minOf(FIELD_HEIGHT - 1, (ridge + rise).toInt())
				for (row in start..end) {
					val v = (row - ridge) / rise
					val slope = (1f - v * v).coerceAtLeast(0f)
					relief[row * FIELD_WIDTH + column] += weight * v * slope * slope
				}
			}
		}
	}

	private fun fillBlanket(field: Bitmap, pixels: IntArray, relief: FloatArray, horizon: FloatArray, deep: Boolean) {
		val grain = Random(1701)
		val trailWidth = if (deep) { 0.38f } else { 0.68f }
		val base = if (deep) { 11f } else { 19f }
		val contrast = if (deep) { 1.2f } else { 0.85f }
		for (row in MEADOW_START until FIELD_HEIGHT) {
			val y = 1600f + row
			val z = ((y - 1760f) / 800f).coerceAtLeast(0f)
			val center = loneTreeTrailCenterX(y)
			val halfWidth = 7f + 166f * z.pow(1.1f) * trailWidth
			val perspective = 0.25f + 0.75f * z
			val root = (y - TREE_ROOT_Y) / 9f
			for (column in 0 until FIELD_WIDTH) {
				val index = row * FIELD_WIDTH + column
				val x = column.toFloat()
				val fade = ((y - horizon[column]) / 15f).coerceIn(0f, 1f)
				val drift = relief[index]
				val fleck = grain.nextFloat() - 0.5f
				val distance = abs(x - center) / halfWidth + drift * 0.008f + fleck * 0.16f
				val packed = ((1.1f - distance) * 3f).coerceIn(0f, 1f)
				val wall = (1f - abs(distance - 0.82f) * 4f).coerceAtLeast(0f)
				val lip = (1f - abs(distance - 1.18f) * 3f).coerceAtLeast(0f)
				val contact = (x - TREE_TRUNK_X) / 52f
				val shadow = (1f - contact * contact - root * root).coerceAtLeast(0f)
				val surface = drift * contrast * (1f - packed * 0.55f) + fleck * (12f + packed * 16f)
				val trail = packed * 26f + wall * 24f - lip * 21f
				val shade = (base + surface * perspective + trail * (0.5f + z * 0.5f) + shadow * 60f).toInt().coerceIn(0, 100)
				pixels[column] = Color.argb((255f * fade).toInt(), 255 - shade, 255 - shade * 3 / 4, 255 - shade * 2 / 5)
			}

			mirrorSideDrifts(pixels)
			field.setPixels(pixels, 0, field.width, 0, row, field.width, 1)
		}
	}

	// Mirror only the pathless outer quarter before adding each tile's own winter details.
	private fun mirrorSideDrifts(pixels: IntArray) {
		for (distance in 0 until FIELD_WIDTH / 4) {
			val color = pixels[FIELD_WIDTH - 1 - distance]
			for (tile in 0..1) {
				val offset = FIELD_WIDTH + tile * FIELD_WIDTH / 2
				pixels[offset + distance] = color
				pixels[offset + FIELD_WIDTH / 2 - 1 - distance] = color
			}
		}
	}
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
