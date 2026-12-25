package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Sky-wide drifting sunlit pollen specks and soft optical bokeh motes for clear daylight and twilight scenes. */
internal class PollenLayer {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val clip = Rect()
	private val dest = RectF()
	private val frame = FrameState()
	private val grains = createGrains()
	private val speckSprite = buildSprite(
		intArrayOf(0xFFFFFFFF.toInt(), 0xF0FFF2AE.toInt(), 0x55FFE67A, 0x00FFE67A),
		floatArrayOf(0f, 0.25f, 0.58f, 1f)
	)

	private val bokehSprite = buildSprite(
		intArrayOf(0xCCFFF8D6.toInt(), 0xB8FFEB96.toInt(), 0x45FFE068, 0x00FFE068),
		floatArrayOf(0f, 0.52f, 0.85f, 1f)
	)

	private var lastSeconds = Float.NaN
	private var windPhase = 0.0

	fun draw(canvas: Canvas, width: Float, height: Float, sunX: Float, sunY: Float, params: SceneParams, seconds: Float) {
		val visibility = pollenVisibility(params)
		if (visibility <= 0f) {
			lastSeconds = Float.NaN

			return
		}

		if (!prepareFrame(canvas, width, height, params, seconds, visibility)) {
			return
		}

		frame.sunX = sunX
		frame.sunY = sunY
		for (index in 0 until frame.count) {
			drawGrain(canvas, grains[index])
		}
	}

	private fun prepareFrame(canvas: Canvas, width: Float, height: Float, params: SceneParams, seconds: Float, visibility: Float): Boolean {
		if (width <= 0f || height <= 0f) {
			return false
		}

		if (!canvas.getClipBounds(clip)) {
			clip.setEmpty()

			return false
		}

		val span = min(width, height)
		val pad = span * BOUNDS_PADDING_FRACTION
		advanceWindPhase(seconds, params)
		frame.span = span
		frame.pad = pad
		frame.bandWidth = width + pad * 2f
		frame.bandHeight = height + pad * 2f
		frame.count = (BASE_COUNT * (width / span)).roundToInt().coerceIn(BASE_COUNT, grains.size)
		frame.seconds = seconds
		frame.visibility = visibility
		frame.sunVisible = params.sunVisible

		return true
	}

	private fun advanceWindPhase(seconds: Float, params: SceneParams) {
		val windDrift = (BASE_WIND_DRIFT + WIND_DRIFT_SCALE * params.windFactor.coerceIn(0f, 1f)) * params.windScale.coerceIn(0f, 2f)
		windPhase = if (lastSeconds.isNaN() || seconds < lastSeconds) {
			seconds.toDouble() * windDrift.toDouble()
		} else {
			windPhase + (seconds - lastSeconds).toDouble() * windDrift.toDouble()
		}

		lastSeconds = seconds
	}

	private fun drawGrain(canvas: Canvas, grain: PollenGrain) {
		val windPixels = (windPhase * grain.depth * frame.span).mod(frame.bandWidth.toDouble()).toFloat()
		val x = (grain.seedX * frame.bandWidth + windPixels + frame.span * (frame.seconds * grain.driftX + grain.swayX * sin(frame.seconds * grain.swaySpeed + grain.phase))).mod(frame.bandWidth) - frame.pad
		val y = (grain.seedY * frame.bandHeight + frame.seconds * frame.span * grain.fallSpeed + frame.span * grain.swayY * sin(frame.seconds * grain.bobSpeed + grain.phase * 1.37f)).mod(frame.bandHeight) - frame.pad
		val radius = maxOf(MIN_RADIUS_PX, frame.span * grain.radiusScale)
		if (isOutsideClip(x, y, radius)) {
			return
		}

		val alpha = grainAlpha(grain, x, y)
		if (alpha <= 0) {
			return
		}

		paint.alpha = alpha
		dest.set(x - radius, y - radius, x + radius, y + radius)
		val sprite = if (grain.bokeh) {
			bokehSprite
		} else {
			speckSprite
		}

		canvas.drawBitmap(sprite, null, dest, paint)
	}

	private fun isOutsideClip(x: Float, y: Float, radius: Float) = x + radius < clip.left || x - radius > clip.right || y + radius < clip.top || y - radius > clip.bottom

	private fun grainAlpha(grain: PollenGrain, x: Float, y: Float): Int {
		val shimmer = 0.62f + 0.38f * sin(frame.seconds * grain.twinkleSpeed + grain.phase)
		val dx = (x - frame.sunX) / frame.span
		val dy = (y - frame.sunY) / frame.span
		val sunBoost = if (frame.sunVisible) {
			1f + SUN_PROXIMITY_BOOST / (1f + (dx * dx + dy * dy) * SUN_FALLOFF)
		} else {
			1f
		}

		return (255f * frame.visibility * grain.baseAlpha * shimmer * sunBoost).roundToInt().coerceIn(0, 255)
	}

	private class FrameState {
		var span = 0f
		var pad = 0f
		var bandWidth = 0f
		var bandHeight = 0f
		var count = 0
		var sunX = 0f
		var sunY = 0f
		var seconds = 0f
		var visibility = 0f
		var sunVisible = false
	}

	private fun buildSprite(colors: IntArray, stops: FloatArray): Bitmap {
		val center = SPRITE_SIZE / 2f
		val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			shader = RadialGradient(center, center, center, colors, stops, Shader.TileMode.CLAMP)
		}

		return renderImmutableBitmap(SPRITE_SIZE, SPRITE_SIZE) { canvas ->
			canvas.drawCircle(center, center, center, brush)
		}
	}

	private fun createGrains(): Array<PollenGrain> {
		val random = Random(610)

		return Array(MAX_COUNT) { index ->
			val bokeh = index % 5 == 0
			val radiusScale = if (bokeh) {
				random.nextFloat(0.0075f, 0.0155f)
			} else {
				random.nextFloat(0.0022f, 0.0052f)
			}

			val baseAlpha = if (bokeh) {
				random.nextFloat(0.28f, 0.54f)
			} else {
				random.nextFloat(0.45f, 0.92f)
			}

			PollenGrain(
				seedX = random.nextFloat(),
				seedY = random.nextFloat(),
				bokeh = bokeh,
				radiusScale = radiusScale,
				baseAlpha = baseAlpha,
				depth = if (bokeh) { random.nextFloat(0.7f, 1.3f) } else { random.nextFloat(0.4f, 0.9f) },
				driftX = random.nextFloat(-0.003f, 0.007f),
				fallSpeed = random.nextFloat(0.004f, 0.014f),
				swayX = random.nextFloat(0.006f, 0.020f),
				swayY = random.nextFloat(0.004f, 0.014f),
				swaySpeed = random.nextFloat(0.25f, 0.75f),
				bobSpeed = random.nextFloat(0.20f, 0.60f),
				twinkleSpeed = random.nextFloat(0.55f, 1.65f),
				phase = random.nextFloat(0f, (2.0 * Math.PI).toFloat())
			)
		}
	}

	private class PollenGrain(
		val seedX: Float,
		val seedY: Float,
		val bokeh: Boolean,
		val radiusScale: Float,
		val baseAlpha: Float,
		val depth: Float,
		val driftX: Float,
		val fallSpeed: Float,
		val swayX: Float,
		val swayY: Float,
		val swaySpeed: Float,
		val bobSpeed: Float,
		val twinkleSpeed: Float,
		val phase: Float
	)

	private companion object {
		const val SPRITE_SIZE = 32
		const val BASE_COUNT = 96
		const val MAX_COUNT = 320
		const val MIN_RADIUS_PX = 1.4f
		const val BOUNDS_PADDING_FRACTION = 0.04f
		const val BASE_WIND_DRIFT = 0.008f
		const val WIND_DRIFT_SCALE = 0.030f
		const val SUN_PROXIMITY_BOOST = 0.45f
		const val SUN_FALLOFF = 3.5f
	}
}
