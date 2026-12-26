package xyz.attacktive.weatherd.domain.render

import kotlin.math.roundToInt
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import xyz.attacktive.weatherd.BuildConfig
import xyz.attacktive.weatherd.domain.model.CLOUD_CONTRAST_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

/** Shared #405 renderer, enabled only when packaged artwork is available. */
internal class StormCloudPrototype(
	private val resources: Resources,
	private val enabled: Boolean = BuildConfig.STORM_CLOUD_PROTOTYPE,
	private val decode: (Resources, StormCloudPlane) -> Bitmap = ::decodeStormCloud
) {
	@Volatile private var sprites: List<StormCloudSprite>? = null

	fun isReady() = !enabled || sprites != null

	/** Invoked by the existing off-thread cloud prewarm, never from a draw callback. */
	@Synchronized
	fun prewarm() {
		if (!enabled || sprites != null) {
			return
		}

		val prepared = mutableListOf<StormCloudSprite>()
		try {
			for (plane in StormCloudPlane.entries) {
				prepared.add(StormCloudSprite(plane, decode(resources, plane)))
			}

			sprites = prepared.toList()
		} catch (exception: Exception) {
			prepared.forEach { it.bitmap.recycle() }

			throw IllegalStateException("Prepare the #405 artwork with scripts/prepare-storm-cloud-prototype.py before enabling the renderer.", exception)
		}
	}

	/** Returns false when the caller must retain the existing cloud-deck path. */
	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, tint: Int, grade: CloudColorGrade, precipitationBoundary: CloudRainBoundary? = null): Boolean {
		if (!enabled) {
			return false
		}

		val ready = sprites ?: return false
		for (sprite in ready) {
			sprite.draw(canvas, width, height, params, timeSeconds, tint, grade, precipitationBoundary)
		}

		return true
	}
}

private fun decodeStormCloud(resources: Resources, plane: StormCloudPlane) = resources.assets.open("storm-clouds/${plane.name.lowercase()}.png").use {
	checkNotNull(BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }))
}

private class StormCloudSprite(private val plane: StormCloudPlane, val bitmap: Bitmap) {
	private val geometry = StormCloudGeometry()
	private val rainProfile = bitmap.rainCloudProfile()
	private val cloudShader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
	private val shaderTransform = Matrix()
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = cloudShader }
	private val matrix = FloatArray(20)
	private var previousTint: Int? = null
	private var previousContrast = Float.NaN
	private var previousGrade = CloudColorGrade.IDENTITY

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float, tint: Int, grade: CloudColorGrade, precipitationBoundary: CloudRainBoundary?) {
		if (!geometry.configure(width, height, bitmap.width, bitmap.height, plane, timeSeconds, params.windFactor, params.windScale, params.cloudSizeScale, snow = params.precipitation?.kind == PrecipitationKind.SNOW)) {
			return
		}

		val opacity = if (params.cloudScale.isFinite()) {
			params.cloudScale.coerceAtLeast(0f)
		} else {
			0f
		}

		paint.alpha = (255f * opacity * plane.opacity).roundToInt().coerceIn(0, 255)
		if (paint.alpha == 0) {
			return
		}

		if (plane == StormCloudPlane.UPPER) {
			geometry.coverTopEdge(rainProfile)
		}

		if (plane != StormCloudPlane.VEIL) {
			precipitationBoundary?.include(rainProfile, geometry.left, geometry.top, geometry.width, geometry.height, paint.alpha)
		}

		updateColorFilter(params.cloudContrastScale, tint, grade)

		shaderTransform.setScale(geometry.width / bitmap.width, geometry.height / bitmap.height)
		shaderTransform.postTranslate(geometry.left, geometry.top)
		cloudShader.setLocalMatrix(shaderTransform)
		canvas.drawRect(0f, geometry.top, width, geometry.top + geometry.height, paint)
	}

	private fun updateColorFilter(cloudContrastScale: Float, tint: Int, grade: CloudColorGrade) {
		val contrast = if (cloudContrastScale.isFinite()) {
			cloudContrastScale.coerceIn(CLOUD_CONTRAST_SCALE_RANGE.start, CLOUD_CONTRAST_SCALE_RANGE.endInclusive)
		} else {
			1f
		}

		if (previousTint != tint || previousContrast != contrast || previousGrade != grade) {
			writeCloudColorMatrix(matrix, tint, contrast, grade)
			paint.colorFilter = ColorMatrixColorFilter(matrix)
			previousTint = tint
			previousContrast = contrast
			previousGrade = grade
		}
	}
}
