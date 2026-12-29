package xyz.attacktive.weatherd.domain.render

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene

/**
 * Matterhorn-style alpine peak anchored beneath the live sky and weather.
 * Decoded once off the frame loop, it preserves its summit across aspect ratios,
 * extends its snowy flanks horizontally on wide screens, adopts far-plane alpenglow
 * and weather lighting, and adds soft drifting flank mist when low clouds or fog roll in.
 */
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
				prepared = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.alpine_summit, options))
			}
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (params.backdropScene != BackdropScene.ALPINE_SUMMIT || width <= 0f || height <= 0f) {
			return
		}

		val artwork = prepared ?: return
		if (width != cachedWidth || height != cachedHeight) {
			val layout = alpineSummitLayout(width, height, artwork.width, artwork.height)
			destination.set(layout.left, layout.top, layout.left + layout.width, layout.top + layout.height)
			val flankWidth = (artwork.width * FLANK_STRIP_FRACTION).roundToInt().coerceAtLeast(1)
			leftSource.set(0, 0, flankWidth, artwork.height)
			rightSource.set(artwork.width - flankWidth, 0, artwork.width, artwork.height)
			cachedWidth = width
			cachedHeight = height
		}

		lighting.applyTo(paint, params)
		val visibleBottom = height + height * params.sceneryVerticalOffset
		if (destination.left > 0f) {
			drawSideExtensions(canvas, artwork, width, visibleBottom)
		}

		canvas.drawGround(artwork, null, destination, paint, visibleBottom)
		drawFlankMist(canvas, params, timeSeconds)
	}

	private fun drawSideExtensions(canvas: Canvas, artwork: Bitmap, width: Float, visibleBottom: Float) {
		val stripWidth = destination.width() * FLANK_STRIP_FRACTION
		if (stripWidth <= 0f) {
			return
		}

		val leftCount = ceil(destination.left / stripWidth).toInt()
		for (index in 0 until leftCount) {
			val right = destination.left - index * stripWidth
			sideDestination.set(right - stripWidth, destination.top, right, destination.bottom)
			canvas.drawGroundExtension(artwork, leftSource, sideDestination, paint, visibleBottom, mirrored = index % 2 == 0)
		}

		val rightSpan = width - destination.right
		val rightCount = ceil(rightSpan / stripWidth).toInt()
		for (index in 0 until rightCount) {
			val left = destination.right + index * stripWidth
			sideDestination.set(left, destination.top, left + stripWidth, destination.bottom)
			canvas.drawGroundExtension(artwork, rightSource, sideDestination, paint, visibleBottom, mirrored = index % 2 == 0)
		}
	}

	/** Soft horizontal cloud-mist ribbons drift across the lower flanks when low clouds or fog are present. */
	private fun drawFlankMist(canvas: Canvas, params: SceneParams, timeSeconds: Float) {
		val alpha = alpineSummitFlankMistAlpha(params)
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

	private companion object {
		const val FLANK_STRIP_FRACTION = 0.14f

		@Volatile
		var prepared: Bitmap? = null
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

/** Low clouds and fog drive soft mist across the mountain flanks while leaving clear-sky views crisp. */
internal fun alpineSummitFlankMistAlpha(params: SceneParams): Int {
	val lowCover = (params.cloudLayers?.low ?: params.cloudiness).coerceIn(0f, 1f)
	val fog = effectiveFogDensity(params).coerceIn(0f, 1f)
	val coverStrength = ((lowCover - 0.25f) / 0.75f).coerceIn(0f, 1f)
	val combined = maxOf(coverStrength * 0.72f, fog * 0.85f)
	return (135f * combined).roundToInt()
}
