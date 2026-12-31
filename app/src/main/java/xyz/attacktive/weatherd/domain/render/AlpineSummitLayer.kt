package xyz.attacktive.weatherd.domain.render

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene

/** The summit and its drifting vapor share the same lighting and slope geometry. */
internal class AlpineSummitLayer(private val resources: Resources) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val mistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xFFFFFFFF.toInt(), 0xD8FFFFFF.toInt(), 0x00FFFFFF),
			floatArrayOf(0f, 0.35f, 1f),
			Shader.TileMode.CLAMP
		)
	}
	private val destination = RectF()
	private val extendedDestination = RectF()
	private val wispPaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val wispBounds = RectF()
	private val leftSource = Rect()
	private val rightSource = Rect()
	private val sideDestination = RectF()
	private val lighting = SceneryLighting(SceneryPlane.FAR)
	private var cachedWidth = 0f
	private var cachedHeight = 0f

	val textureReady: Boolean
		get() = prepared != null

	/** Prepares the scenery bitmap off the rendering thread; drawing never decodes. */
	fun prewarm() {
		if (textureReady) {
			return
		}

		synchronized(AlpineSummitLayer::class.java) {
			if (prepared == null) {
				val options = BitmapFactory.Options().apply { inScaled = false }
				val mountain = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.alpine_summit, options))
				prepared = Artwork(mountain, createWisp())
			}
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (params.backdropScene != BackdropScene.ALPINE_SUMMIT || width <= 0f || height <= 0f) {
			return
		}

		val textures = prepared ?: return
		val artwork = textures.mountain
		if (width != cachedWidth || height != cachedHeight) {
			// Keep the original framing and mist anchors independent of the extra snowfield below the viewport.
			val layout = alpineSummitLayout(width, height, artwork.width, ALPINE_SUMMIT_SOURCE_HEIGHT)
			destination.set(layout.left, layout.top, layout.left + layout.width, height)
			extendedDestination.set(destination)
			extendedDestination.bottom += (artwork.height - ALPINE_SUMMIT_SOURCE_HEIGHT) * layout.width / artwork.width
			val flankWidth = (artwork.width * FLANK_STRIP_FRACTION).roundToInt().coerceAtLeast(1)
			leftSource.set(0, 0, flankWidth, artwork.height)
			rightSource.set(artwork.width - flankWidth, 0, artwork.width, artwork.height)
			cachedWidth = width
			cachedHeight = height
		}

		lighting.applyTo(paint, params)
		val visibleBottom = height + height * params.sceneryVerticalOffset.coerceAtLeast(0f)
		if (destination.left > 0f) {
			drawSideExtensions(canvas, artwork, width, visibleBottom, height)
		}

		canvas.drawGround(artwork, null, extendedDestination, paint, visibleBottom, height)
		val flankAlpha = alpineSummitFlankMistAlpha(params)
		val faceAlpha = alpineSummitFaceMistAlpha(params, flankAlpha)
		drawFaceMist(canvas, textures.wisp, faceAlpha, timeSeconds)
		drawFlankMist(canvas, flankAlpha, timeSeconds)
	}

	private fun drawSideExtensions(canvas: Canvas, artwork: Bitmap, width: Float, visibleBottom: Float, split: Float) {
		val stripWidth = destination.width() * FLANK_STRIP_FRACTION
		if (stripWidth <= 0f) {
			return
		}

		val leftCount = ceil(destination.left / stripWidth).toInt()
		for (index in 0 until leftCount) {
			val right = destination.left - index * stripWidth
			sideDestination.set(right - stripWidth, destination.top, right, extendedDestination.bottom)
			canvas.drawGroundExtension(artwork, leftSource, sideDestination, paint, visibleBottom, mirrored = index % 2 == 0, split = split)
		}

		val rightSpan = width - destination.right
		val rightCount = ceil(rightSpan / stripWidth).toInt()
		for (index in 0 until rightCount) {
			val left = destination.right + index * stripWidth
			sideDestination.set(left, destination.top, left + stripWidth, extendedDestination.bottom)
			canvas.drawGroundExtension(artwork, rightSource, sideDestination, paint, visibleBottom, mirrored = index % 2 == 0, split = split)
		}
	}

	private fun drawFaceMist(canvas: Canvas, wisp: Bitmap, alpha: Int, timeSeconds: Float) {
		if (alpha <= 0) {
			return
		}

		wispPaint.colorFilter = paint.colorFilter
		drawWisp(canvas, wisp, alpha, (timeSeconds / 56f + 0.48f) % 1f, 0.4f, 0.29f, 0.092f)
		drawWisp(canvas, wisp, alpha, (timeSeconds / 43f + 0.12f) % 1f, 0.46f, 0.23f, 0.068f)
		drawWisp(canvas, wisp, alpha, (timeSeconds / 56f + 0.98f) % 1f, 0.44f, 0.32f, 0.08f)
	}

	private fun drawWisp(canvas: Canvas, wisp: Bitmap, alpha: Int, progress: Float, y: Float, radiusX: Float, radiusY: Float) {
		val x = destination.left + destination.width() * (0.23f + 0.6f * progress)
		val centerY = destination.top + destination.height() * (y + 0.018f * sin(progress * 6.28f))
		val rx = destination.width() * radiusX
		val ry = destination.height() * radiusY
		wispBounds.set(x - rx, centerY - ry, x + rx, centerY + ry)
		// Fade on the shoulders so the return trip is never visible.
		val envelope = 4f * progress * (1f - progress)
		wispPaint.alpha = (alpha * envelope * envelope).roundToInt()
		canvas.drawBitmap(wisp, null, wispBounds, wispPaint)
	}

	private fun drawFlankMist(canvas: Canvas, alpha: Int, timeSeconds: Float) {
		if (alpha <= 0) {
			return
		}

		mistPaint.colorFilter = paint.colorFilter
		mistPaint.alpha = alpha

		val drift = sin(timeSeconds * 0.032f) * 0.045f
		drawMistRibbon(canvas, 0.30f + drift, 0.56f, 0.34f, 0.055f)
		drawMistRibbon(canvas, 0.68f - drift * 0.7f, 0.63f, 0.36f, 0.06f)
		drawMistRibbon(canvas, 0.48f + drift * 0.5f, 0.74f, 0.46f, 0.07f)
	}

	private fun drawMistRibbon(canvas: Canvas, x: Float, y: Float, halfWidth: Float, halfHeight: Float) {
		val checkpoint = canvas.save()
		canvas.translate(destination.left + destination.width() * x, destination.top + destination.height() * y)
		canvas.scale(destination.width() * halfWidth, destination.height() * halfHeight)
		canvas.drawCircle(0f, 0f, 1f, mistPaint)
		canvas.restoreToCount(checkpoint)
	}

	private class Artwork(val mountain: Bitmap, val wisp: Bitmap)

	private companion object {
		const val FLANK_STRIP_FRACTION = 0.14f

		@Volatile
		var prepared: Artwork? = null

		/** Build a broken, feathered streak once during prewarm, not on the animation thread. */
		fun createWisp(): Bitmap {
			val bitmap = createBitmap(320, 96)
			val canvas = Canvas(bitmap)
			val brush = Paint().apply {
				shader = RadialGradient(0f, 0f, 1f, 0xFFFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
			}

			val random = Random(42)
			repeat(120) {
				val t = random.nextFloat()
				val x = 48f + 224f * t
				val y = 48f + 9f * sin(t * 10f) + (random.nextFloat() - 0.5f) * 24f
				val radius = 9f + 36f * random.nextFloat()
				brush.alpha = (60f * t * (1f - t) * 4f).roundToInt()
				canvas.withTranslation(x, y) {
					scale(radius, radius * 0.48f)
					drawCircle(0f, 0f, 1f, brush)
				}
			}

			return bitmap
		}
	}
}

internal const val ALPINE_SUMMIT_SOURCE_WIDTH = 1080
internal const val ALPINE_SUMMIT_SOURCE_HEIGHT = 1109
private const val MAX_VISIBLE_HEIGHT_FRACTION = 0.78f

internal data class AlpineSummitLayout(
	val left: Float,
	val top: Float,
	val width: Float,
	val height: Float
)

/**
 * Scale to the viewport width on portrait displays, and cap height at 78% on wider viewports so the summit
 * remains centered and uncropped while mirrored flank tiles extend the snow ridges to the viewport edges.
 */
internal fun alpineSummitLayout(viewWidth: Float, viewHeight: Float, sourceWidth: Int, sourceHeight: Int): AlpineSummitLayout {
	if (viewWidth <= 0f || viewHeight <= 0f || sourceWidth <= 0 || sourceHeight <= 0) {
		return AlpineSummitLayout(0f, 0f, 0f, 0f)
	}

	val scale = minOf(viewWidth / sourceWidth, viewHeight * MAX_VISIBLE_HEIGHT_FRACTION / sourceHeight)
	val artworkWidth = sourceWidth * scale
	val artworkHeight = sourceHeight * scale
	val left = (viewWidth - artworkWidth) * 0.5f
	val top = viewHeight - artworkHeight
	return AlpineSummitLayout(left, top, artworkWidth, artworkHeight)
}

internal fun alpineSummitFaceMistAlpha(params: SceneParams, flankAlpha: Int = alpineSummitFlankMistAlpha(params)) =
	((82f + flankAlpha) * (1f - params.fogDensity.coerceIn(0f, 1f))).roundToInt()

/** Only weather-driven mist reaches the lower flanks. */
internal fun alpineSummitFlankMistAlpha(params: SceneParams): Int {
	val lowCover = (params.cloudLayers?.low ?: params.cloudiness).coerceIn(0f, 1f)
	val fog = effectiveFogDensity(params).coerceIn(0f, 1f)
	val coverStrength = ((lowCover - 0.25f) / 0.75f).coerceIn(0f, 1f)
	val combined = maxOf(coverStrength * 0.72f, fog * 0.85f)

	return (135f * combined).roundToInt()
}
