package xyz.attacktive.weatherd.domain.render

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE

internal class SunEdgeRayLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val colors = IntArray(361)
	private var lastProgress = -1f
	private var lastTint = 0
	private var lastSize = -1f
	private var sourceX = 0f
	private var sourceY = 0f
	private var angular: Shader? = null
	private var radial: Shader? = null

	fun draw(canvas: Canvas, width: Float, height: Float, viewportLeft: Float, params: SceneParams, tint: Int, visibility: Float, timeSeconds: Float) {
		val alpha = (255f * visibility).roundToInt()
		if (alpha <= 0) {
			return
		}

		val progress = edgeRayProgress(params)
		val size = params.sunSizeScale.coerceIn(SUN_SIZE_SCALE_RANGE.start, SUN_SIZE_SCALE_RANGE.endInclusive)
		if (progress != lastProgress || tint != lastTint || size != lastSize) {
			prepare(progress, tint, size)
		}

		paint.alpha = alpha
		val save = canvas.save()
		if (viewportLeft != 0f) {
			canvas.translate(viewportLeft, 0f)
		}

		canvas.clipRect(0f, 0f, width, height)
		canvas.translate(width * sourceX, height * sourceY)
		canvas.scale(width, height)
		// Rotate in shader space so the radial falloff and the viewport clip stay fixed.
		val phase = timeSeconds % SWAY_PERIOD_SECONDS * SWAY_RADIANS_PER_SECOND
		canvas.rotate(SWAY_DEGREES * sin(phase).toFloat())
		canvas.drawPaint(paint)
		canvas.restoreToCount(save)
	}

	private fun prepare(progress: Float, tint: Int, size: Float) {
		if (progress != lastProgress || tint != lastTint) {
			sourceX = edgeRaySourceX(progress)
			sourceY = -0.053f - 0.165f * edgeRayElevation(progress)
			val aim = 34f + 110f * progress + 11f * sin((2.0 * Math.PI * progress).toFloat())
			val spread = 0.99f - 0.47f * bell((progress - 0.435f) / 0.103f) + 0.40f * bell((progress - 0.55f) / 0.10f)
			val softness = spread.pow(0.58f)
			val rgb = tint and 0x00ffffff
			for (degree in colors.indices) {
				val angle = (degree - aim + 540f) % 360f - 180f
				var luminance = 0.11f + 0.095f * bell(angle / (44f * spread))
				for (ray in RAYS) {
					val delta = (angle - ray.offset * spread) / (ray.width * softness)
					luminance += ray.strength * (0.72f * bell(delta * 0.7071f) + 0.28f * bell(delta * 0.4472f))
				}

				val opacity = (255f * (1f - exp(-0.92f * luminance))).roundToInt()
				colors[degree] = rgb or (opacity shl 24)
			}

			angular = SweepGradient(0f, 0f, colors, null)
		}

		if (size != lastSize) {
			radial = RadialGradient(0f, 0f, 1.65f * size, FALLOFF_COLORS, FALLOFF_STOPS, Shader.TileMode.CLAMP)
		}

		paint.shader = ComposeShader(checkNotNull(angular), checkNotNull(radial), PorterDuff.Mode.DST_IN)
		lastProgress = progress
		lastTint = tint
		lastSize = size
	}
}

private const val SWAY_DEGREES = 3f
private const val SWAY_PERIOD_SECONDS = 6f
private const val SWAY_RADIANS_PER_SECOND = 2.0 * Math.PI / SWAY_PERIOD_SECONDS

private fun bell(value: Float) = exp(-value * value)

private data class Ray(val offset: Float, val width: Float, val strength: Float)

private val RAYS = arrayOf(
	Ray(-52f, 5.8f, 0.27f),
	Ray(-36f, 4.5f, 0.36f),
	Ray(-20f, 4.0f, 0.43f),
	Ray(-5f, 4.8f, 0.47f),
	Ray(11f, 4.0f, 0.44f),
	Ray(27f, 4.6f, 0.36f),
	Ray(43f, 5.7f, 0.28f)
)

private val FALLOFF_COLORS = intArrayOf(Color.WHITE, 0xdfFFFFFF.toInt(), 0x91FFFFFF.toInt(), 0x47FFFFFF, 0x1cFFFFFF, Color.TRANSPARENT)
private val FALLOFF_STOPS = floatArrayOf(0f, 0.13f, 0.31f, 0.50f, 0.74f, 1f)
