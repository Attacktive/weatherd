package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Paint
import xyz.attacktive.weatherd.R

/** Original offline-generated sun artwork; decoding happens only during explicit background prewarming. */
internal class StarburstSunLayer(private val resources: Resources) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val vertices by lazy(LazyThreadSafetyMode.NONE) { FloatArray(2 * (MESH_SIZE + 1) * (MESH_SIZE + 1)) }
	private var meshAngle = Float.NaN
	private var previousTint = 0
	val textureReady: Boolean
		get() = source != null

	fun prewarm() {
		if (textureReady) {
			return
		}

		synchronized(StarburstSunLayer::class.java) {
			if (source == null) {
				source = checkNotNull(
					BitmapFactory.decodeResource(
						resources,
						R.drawable.sun_starburst,
						BitmapFactory.Options().apply {
							inScaled = false
							inMutable = true
						}
					)
				)
				.also(::prepareCoreLight)
			}
		}
	}

	fun draw(canvas: Canvas, centerX: Float, centerY: Float, discRadius: Float, tint: Int, alpha: Int, timeSeconds: Float) {
		val bitmap = source ?: return

		// Rotation by at most this angle expands the square's axis-aligned extent by no more than 1 + angle.
		val reach = discRadius * 5f
		val bounds = reach * (1f + SWAY_MAX_RADIANS)
		@Suppress("DEPRECATION") // The overload without EdgeType starts at API 30.
		val outsideClip = canvas.quickReject(centerX - bounds, centerY - bounds, centerX + bounds, centerY + bounds, Canvas.EdgeType.AA)
		if (outsideClip) {
			return
		}

		if (tint != previousTint) {
			paint.colorFilter = coreWhiteningFilter(tint)
			previousTint = tint
		}

		val phase = (timeSeconds % SWAY_PERIOD_SECONDS) * (2 * PI / SWAY_PERIOD_SECONDS)
		updateMesh(SWAY_MAX_RADIANS * sin(phase).toFloat())

		paint.alpha = alpha.coerceIn(0, 255)
		val saved = canvas.save()
		canvas.translate(centerX, centerY)
		canvas.scale(reach, reach)
		canvas.drawBitmapMesh(bitmap, MESH_SIZE, MESH_SIZE, vertices, 0, null, 0, paint)
		canvas.restoreToCount(saved)
	}

	private fun updateMesh(angle: Float) {
		if (angle == meshAngle) {
			return
		}

		meshAngle = angle
		val outerCosine = cos(angle)
		val outerSine = sin(angle)
		var index = 0
		for (row in 0..MESH_SIZE) {
			val y = row * (2f / MESH_SIZE) - 1f
			for (column in 0..MESH_SIZE) {
				val x = column * (2f / MESH_SIZE) - 1f
				val radiusSquared = x * x + y * y
				// Pin whole cells covering the core; pinning just points within its circle would let triangles warp it.
				if (abs(x) <= SWAY_FIXED_RADIUS && abs(y) <= SWAY_FIXED_RADIUS) {
					vertices[index++] = x
					vertices[index++] = y
				} else if (radiusSquared >= SWAY_FULL_RADIUS * SWAY_FULL_RADIUS) {
					vertices[index++] = x * outerCosine - y * outerSine
					vertices[index++] = x * outerSine + y * outerCosine
				} else {
					val t = (sqrt(radiusSquared) - SWAY_FIXED_RADIUS) / (SWAY_FULL_RADIUS - SWAY_FIXED_RADIUS)
					val innerAngle = angle * t * t * (3f - 2f * t)
					val cosine = cos(innerAngle)
					val sine = sin(innerAngle)
					vertices[index++] = x * cosine - y * sine
					vertices[index++] = x * sine + y * cosine
				}
			}
		}
	}

	/**
	 * Prepare a white core and a restrained inner glow once, without changing the outer artwork.
	 * Keeping the lift inside the source alpha lets the single draw honor user opacity and sunset fade.
	 */
	private fun prepareCoreLight(bitmap: Bitmap) {
		val width = bitmap.width
		val height = bitmap.height
		val pixels = IntArray(width * height)
		bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

		val centerX = (width - 1) * 0.5f
		val centerY = (height - 1) * 0.5f
		val innerRadius = width * CORE_INNER_RADIUS_FRACTION
		val outerRadius = width * CORE_OUTER_RADIUS_FRACTION
		val innerRadiusSquared = innerRadius * innerRadius
		val outerRadiusSquared = outerRadius * outerRadius
		val glowRadius = width * INNER_GLOW_RADIUS_FRACTION
		val glowRadiusSquared = glowRadius * glowRadius

		for (y in 0 until height) {
			val dy = y - centerY
			for (x in 0 until width) {
				val dx = x - centerX
				val distanceSquared = dx * dx + dy * dy
				val weight = ((outerRadiusSquared - distanceSquared) / (outerRadiusSquared - innerRadiusSquared)).coerceIn(0f, 1f)
				val smoothWeight = weight * weight * (3f - 2f * weight)
				val white = (smoothWeight * 255f).roundToInt()
				val index = y * width + x
				val originalAlpha = Color.alpha(pixels[index])
				val glowWeight = (1f - distanceSquared / glowRadiusSquared).coerceIn(0f, 1f)
				val smoothGlowWeight = glowWeight * glowWeight * (3f - 2f * glowWeight)
				// Lift translucent inner light, not the saturated core; zero alpha and the outer rays stay unchanged.
				val glowLift = originalAlpha * (1f - originalAlpha / 255f) * INNER_GLOW_STRENGTH * smoothGlowWeight
				val alpha = (originalAlpha + glowLift).roundToInt().coerceIn(0, 255)
				pixels[index] = (alpha shl 24) or (white * 0x010101)
			}
		}

		bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
	}

	/** The unmodified outer RGB maps to its former tint; only the core approaches white. */
	private fun coreWhiteningFilter(tint: Int): LightingColorFilter {
		val base = paleTint(tint)
		val coreChannelLift = Color.rgb(255 - Color.red(base), 255 - Color.green(base), 255 - Color.blue(base))

		return LightingColorFilter(coreChannelLift, base)
	}

	/** Keeps the selected hue as a subtle warmth instead of tinting the whole light source yellow. */
	private fun paleTint(tint: Int) = Color.rgb(
		(255f - (255 - Color.red(tint)) * TINT_WARMTH).roundToInt(),
		(255f - (255 - Color.green(tint)) * TINT_WARMTH).roundToInt(),
		(255f - (255 - Color.blue(tint)) * TINT_WARMTH).roundToInt()
	)

	private companion object {
		const val TINT_WARMTH = 0.15f
		// The source artwork spans 800 reference units; the existing bright core is about 40.
		const val CORE_INNER_RADIUS_FRACTION = 20f / 800f
		const val CORE_OUTER_RADIUS_FRACTION = 52f / 800f
		const val INNER_GLOW_RADIUS_FRACTION = 110f / 800f
		const val INNER_GLOW_STRENGTH = 0.5f
		const val MESH_SIZE = 32
		const val SWAY_PERIOD_SECONDS = 6f
		const val SWAY_MAX_RADIANS = (3 * PI / 180).toFloat()
		// The accepted 384px study keeps the inner 12px still and reaches full sway at 42px.
		const val SWAY_FIXED_RADIUS = 12f / 192f
		const val SWAY_FULL_RADIUS = 42f / 192f

		@Volatile
		var source: Bitmap? = null
	}
}
