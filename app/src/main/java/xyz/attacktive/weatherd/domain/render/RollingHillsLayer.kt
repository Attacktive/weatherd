package xyz.attacktive.weatherd.domain.render

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene

internal class RollingHillsLayer(private val resources: Resources, private val smoke: Lazy<CountrysideSmokeLayer>) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val destination = RectF()
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val lights = DistantLights(LIGHT_ANCHORS)
	private var cachedWidth = 0f
	private var cachedHeight = 0f

	val textureReady get() = prepared != null

	fun prewarm() {
		if (textureReady) {
			return
		}

		synchronized(RollingHillsLayer::class.java) {
			if (!textureReady) {
				val options = BitmapFactory.Options().apply { inScaled = false }
				prepared = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.rolling_hills, options))
			}
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, smokeAge: Float?) {
		if (params.backdropScene != BackdropScene.ROLLING_HILLS || width <= 0f || height <= 0f) {
			return
		}

		val artwork = prepared ?: return
		if (width != cachedWidth || height != cachedHeight) {
			val scale = maxOf(width / artwork.width, height * 0.28f / artwork.height)
			val artworkWidth = artwork.width * scale
			val artworkHeight = artwork.height * scale
			val left = (width - artworkWidth) * 0.5f
			val top = height - minOf(artworkHeight, height * 2f / 3f)
			destination.set(left, top, left + artworkWidth, top + artworkHeight)
			cachedWidth = width
			cachedHeight = height
		}

		lighting.applyTo(paint, params)
		canvas.drawGround(artwork, null, destination, paint, height + height * params.sceneryVerticalOffset)
		lights.draw(canvas, destination, params)

		if (smokeAge != null) {
			val terrainWidth = destination.width()
			val sourceX = destination.left + terrainWidth * 0.83f
			val sourceY = destination.top + destination.height() * 0.326f
			smoke.value.draw(canvas, sourceX, sourceY, minOf(terrainWidth / 540f, height / 650f), smokeAge)
		}
	}

	private companion object {
		// Hilltop farmhouse, lower ridge and valley, in artwork coordinates.
		val LIGHT_ANCHORS = floatArrayOf(
			0.667f,
			0.123f,
			0.674f,
			0.122f,
			0.701f,
			0.133f,
			0.518f,
			0.226f,
			0.526f,
			0.228f,
			0.816f,
			0.328f
		)

		@Volatile private var prepared: Bitmap? = null
	}
}
