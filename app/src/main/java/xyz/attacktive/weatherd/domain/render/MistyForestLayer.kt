package xyz.attacktive.weatherd.domain.render

import kotlin.math.roundToInt
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal class MistyForestLayer(private val resources: Resources) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val drift = ForestDrift()
	@Volatile private var prepared = emptyMap<TreeSeason, Artwork<BitmapShader>>()

	fun isTextureReady(season: TreeSeason) = prepared.containsKey(concreteSeason(season))

	fun prewarm(season: TreeSeason) {
		val selected = concreteSeason(season)
		if (prepared.containsKey(selected)) {
			return
		}

		synchronized(this) {
			if (prepared.containsKey(selected)) {
				return
			}

			val source = bitmapsFor(selected)
			val mist = prepared.values.firstOrNull()?.mist ?: shader(source.mist)
			prepared = prepared + (selected to Artwork(shader(source.far), shader(source.middle), shader(source.near), mist))
		}
	}

	private fun shader(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.CLAMP)

	private fun bitmapsFor(selected: TreeSeason): Artwork<Bitmap> {
		synchronized(MistyForestLayer::class.java) {
			bitmaps[selected]?.let { return it }

			val options = BitmapFactory.Options().apply { inScaled = false }
			fun texture(id: Int) = checkNotNull(BitmapFactory.decodeResource(resources, id, options))

			val mist = bitmaps.values.firstOrNull()?.mist ?: texture(R.drawable.misty_forest_mist)
			val artwork = when (selected) {
				TreeSeason.AUTO, TreeSeason.SPRING -> Artwork(texture(R.drawable.misty_forest_far_spring), texture(R.drawable.misty_forest_middle_spring), texture(R.drawable.misty_forest_near_spring), mist)
				TreeSeason.SUMMER -> Artwork(texture(R.drawable.misty_forest_far_summer), texture(R.drawable.misty_forest_middle_summer), texture(R.drawable.misty_forest_near_summer), mist)
				TreeSeason.AUTUMN -> Artwork(texture(R.drawable.misty_forest_far_autumn), texture(R.drawable.misty_forest_middle_autumn), texture(R.drawable.misty_forest_near_autumn), mist)
				TreeSeason.WINTER -> Artwork(texture(R.drawable.misty_forest_far_winter), texture(R.drawable.misty_forest_middle_winter), texture(R.drawable.misty_forest_near_winter), mist)
			}

			bitmaps[selected] = artwork

			return artwork
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (params.backdropScene != BackdropScene.MISTY_FOREST || width <= 0f || height <= 0f) {
			return
		}

		val artwork = prepared[concreteSeason(params.treeSeason)] ?: return
		lighting.applyTo(paint, params)
		val shift = drift.advance(timeSeconds, params)
		val alpha = forestMistAlpha(params)
		// Keep the original 640 px framing; the nearest ridge continues another 240 px for the maximum lift.
		val scale = height * 0.4f / 640f
		val left = 500f - width / (2f * scale)
		val right = 1000f - left
		val bottom = 640f + height * params.sceneryVerticalOffset / scale
		val save = canvas.save()
		canvas.translate(-left * scale, height * 0.6f)
		canvas.scale(scale, scale)
		paint.shader = artwork.far
		canvas.drawRect(left, 0f, right, bottom, paint)
		paint.shader = artwork.mist
		paint.alpha = alpha
		drawMist(canvas, left, right, 204f, shift)
		paint.alpha = 255
		paint.shader = artwork.middle
		canvas.drawRect(left, 0f, right, bottom, paint)
		paint.shader = artwork.mist
		paint.alpha = alpha * 3 / 4
		drawMist(canvas, left, right, 360f, shift * 2f + 317f)
		paint.alpha = 255
		paint.shader = artwork.near
		canvas.drawRect(left, 0f, right, bottom, paint)
		canvas.restoreToCount(save)
	}

	private fun drawMist(canvas: Canvas, left: Float, right: Float, center: Float, shift: Float) {
		if (paint.alpha == 0) {
			return
		}

		val save = canvas.save()
		canvas.translate(shift, center - 80f)
		canvas.drawRect(left - shift, 0f, right - shift, 160f, paint)
		canvas.restoreToCount(save)
	}

	private class Artwork<T>(val far: T, val middle: T, val near: T, val mist: T)

	private companion object {
		val bitmaps = mutableMapOf<TreeSeason, Artwork<Bitmap>>()

		fun concreteSeason(season: TreeSeason) = if (season == TreeSeason.AUTO) { TreeSeason.SPRING } else { season }
	}
}

/** Integrate wind changes rather than multiplying the entire clock by the latest speed. */
internal class ForestDrift {
	private var previous = Float.NaN
	private var distance = 0.0

	fun advance(seconds: Float, params: SceneParams): Float {
		val elapsed = if (previous.isNaN()) { seconds } else { sceneAnimationElapsedSeconds(previous, seconds) }
		previous = seconds
		val wind = (params.windFactor * params.windScale).coerceIn(0f, 2f)
		// A mirrored 512 px tile repeats after 1024 px.
		distance = (distance + elapsed * (3.0 + wind * 2.0)) % 1024.0

		return distance.toFloat()
	}
}

internal fun forestMistAlpha(params: SceneParams): Int {
	val cover = (params.cloudLayers?.low ?: params.cloudiness).coerceIn(0f, 1f)

	return ((204f + 51f * cover) * (1f - effectiveFogDensity(params))).roundToInt()
}
