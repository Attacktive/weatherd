package xyz.attacktive.weatherd.domain.render

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal class LoneTreeLayer(private val resources: Resources) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val meadowDestination = RectF()
	private val crownDestination = RectF()
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private var cachedWidth = 0f
	private var cachedHeight = 0f

	fun isTextureReady(season: TreeSeason) = prepared[concreteSeason(season)] != null

	fun prewarm(season: TreeSeason) {
		val selected = concreteSeason(season)
		if (isTextureReady(selected)) {
			return
		}

		synchronized(LoneTreeLayer::class.java) {
			if (isTextureReady(selected)) {
				return
			}

			val resourcesForSeason = when (selected) {
				TreeSeason.AUTO, TreeSeason.SPRING -> R.drawable.lone_tree_meadow_spring to R.drawable.lone_tree_crown_spring
				TreeSeason.SUMMER -> R.drawable.lone_tree_meadow_summer to R.drawable.lone_tree_crown_summer
				TreeSeason.AUTUMN -> R.drawable.lone_tree_meadow_autumn to R.drawable.lone_tree_crown_autumn
				TreeSeason.WINTER -> R.drawable.lone_tree_meadow_winter to R.drawable.lone_tree_crown_winter
			}

			val options = BitmapFactory.Options().apply { inScaled = false }
			val artwork = Artwork(
				checkNotNull(BitmapFactory.decodeResource(resources, resourcesForSeason.first, options)),
				checkNotNull(BitmapFactory.decodeResource(resources, resourcesForSeason.second, options))
			)

			prepared = prepared + (selected to artwork)
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams) {
		if (params.backdropScene != BackdropScene.LONE_TREE || width <= 0f || height <= 0f) {
			return
		}

		val artwork = prepared[concreteSeason(params.treeSeason)] ?: return
		if (width != cachedWidth || height != cachedHeight) {
			val meadowScaleY = height / 2560f
			val treeScale = minOf(width / 1440f, meadowScaleY)
			meadowDestination.set(0f, 1750f * meadowScaleY, width, height)

			// Anchor the unstretched crown to the contact shadow painted into the meadow.
			val left = (width - 470f * treeScale) * 0.5f
			val top = 1804f * meadowScaleY - 340f * treeScale
			crownDestination.set(left, top, left + 470f * treeScale, top + 345f * treeScale)
			cachedWidth = width
			cachedHeight = height
		}

		lighting.applyTo(paint, params)
		canvas.drawBitmap(artwork.meadow, null, meadowDestination, paint)
		canvas.drawBitmap(artwork.crown, null, crownDestination, paint)
	}

	private class Artwork(val meadow: Bitmap, val crown: Bitmap)

	private companion object {
		@Volatile private var prepared = emptyMap<TreeSeason, Artwork>()

		fun concreteSeason(season: TreeSeason) = if (season == TreeSeason.AUTO) { TreeSeason.SPRING } else { season }
	}
}
