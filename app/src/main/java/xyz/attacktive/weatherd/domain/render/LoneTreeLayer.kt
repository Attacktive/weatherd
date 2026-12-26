package xyz.attacktive.weatherd.domain.render

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal class LoneTreeLayer(private val resources: Resources, private val smoke: Lazy<CountrysideSmokeLayer>) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val meadowDestination = RectF()
	private val extensionDestination = RectF()
	private val leftExtensionSource = Rect(0, 0, 720, 960)
	private val rightExtensionSource = Rect(720, 0, 1440, 960)
	private val crownDestination = RectF()
	private val motion = LoneTreeMotion(crownDestination)
	private val shadow = LoneTreeShadow()
	private val shadowPaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val wildflowers = LoneTreeWildflowerLayer()
	private val birds = LoneTreeBirdLayer()
	private val foliage = LoneTreeFoliageLayer()
	private val swing = WoodenSwingLayer()
	private val walker = LoneTreeWalkerLayer()
	private val snow = LoneTreeSnow()
	private var cachedWidth = 0f
	private var cachedHeight = 0f
	private var smokeOriginY = 0f

	fun resetSnowfall() {
		snow.reset()
		walker.resetSnowfall()
	}

	fun isMeadowReady(season: TreeSeason) = synchronized(prepared) { prepared.containsKey(concreteSeason(season)) }

	fun isTextureReady(season: TreeSeason, woodenSwingEnabled: Boolean = false) = synchronized(prepared) {
		prepared[concreteSeason(season)]?.tree(woodenSwingEnabled) != null
	}

	fun prewarm(season: TreeSeason, woodenSwingEnabled: Boolean = false) {
		val selected = concreteSeason(season)
		if (isTextureReady(selected, woodenSwingEnabled)) {
			return
		}

		synchronized(prewarmLock) {
			if (isTextureReady(selected, woodenSwingEnabled)) {
				return
			}

			val resourcesForSeason = resourcesForSeason(selected)
			val options = BitmapFactory.Options().apply { inScaled = false }
			fun decode(index: Int) = checkNotNull(BitmapFactory.decodeResource(resources, resourcesForSeason[index], options))

			val winter = selected == TreeSeason.WINTER
			val cached = synchronized(prepared) { prepared[selected] }
			val crown = decode(if (woodenSwingEnabled) { 4 } else { 1 })
			val shadow = decode(if (woodenSwingEnabled) { 5 } else { 3 })
			val tree = Tree(crown, shadow, if (winter) { winterBranchSnow(crown) } else { null })
			val artwork = Artwork(
				cached?.meadow ?: decode(0),
				cached?.extension ?: decode(2),
				if (woodenSwingEnabled) { cached?.original } else { tree },
				if (woodenSwingEnabled) { tree } else { cached?.extended },
				if (winter) { cached?.snowField ?: winterSnowField() } else { null }
			)

			synchronized(prepared) {
				prepared[selected] = artwork
				if (prepared.size > 2) {
					prepared.remove(prepared.keys.iterator().next())
				}
			}
		}
	}

	private fun resourcesForSeason(season: TreeSeason) = when (season) {
		TreeSeason.AUTO, TreeSeason.SPRING -> intArrayOf(R.drawable.lone_tree_meadow_spring, R.drawable.lone_tree_crown_spring, R.drawable.lone_tree_extension_spring, R.drawable.lone_tree_shadow_spring, R.drawable.lone_tree_swing_spring, R.drawable.lone_tree_swing_shadow_spring)
		TreeSeason.SUMMER -> intArrayOf(R.drawable.lone_tree_meadow_summer, R.drawable.lone_tree_crown_summer, R.drawable.lone_tree_extension_summer, R.drawable.lone_tree_shadow_summer, R.drawable.lone_tree_swing_summer, R.drawable.lone_tree_swing_shadow_summer)
		TreeSeason.AUTUMN -> intArrayOf(R.drawable.lone_tree_meadow_autumn, R.drawable.lone_tree_crown_autumn, R.drawable.lone_tree_extension_autumn, R.drawable.lone_tree_shadow_autumn, R.drawable.lone_tree_swing_autumn, R.drawable.lone_tree_swing_shadow_autumn)
		TreeSeason.WINTER -> intArrayOf(R.drawable.lone_tree_meadow_winter, R.drawable.lone_tree_crown_winter, R.drawable.lone_tree_extension_winter, R.drawable.lone_tree_shadow_winter, R.drawable.lone_tree_swing_winter, R.drawable.lone_tree_swing_shadow_winter)
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, smokeAge: Float?, animationTimeNanos: Long = 0L, transmission: Float = 1f, lightX: Float = params.shadowSourceX(width)) {
		if (params.backdropScene != BackdropScene.LONE_TREE || width <= 0f || height <= 0f) {
			resetSnowfall()

			return
		}

		val snowAlpha = snow.update(params, animationTimeNanos)
		val artwork = synchronized(prepared) { prepared[concreteSeason(params.treeSeason)] } ?: return
		// Keep the prepared scene intact while the other variant decodes off-thread.
		val tree = artwork.tree(params.woodenSwingEnabled) ?: checkNotNull(artwork.tree(!params.woodenSwingEnabled))
		val extended = tree === artwork.extended
		updateDestinations(width, height)

		if (smokeAge != null) {
			val sourceX = width * 0.5f + minOf(width * 0.22f, height * 0.28f)
			smoke.value.draw(canvas, sourceX, smokeOriginY, minOf(width / 540f, height / 854f), smokeAge)
		}

		lighting.applyTo(paint, params)
		val visibleBottom = height + height * params.sceneryVerticalOffset
		val tileWidth = meadowDestination.width() * 0.5f
		var edge = meadowDestination.left
		var mirrored = false
		while (edge > 0f) {
			extensionDestination.set(edge - tileWidth, meadowDestination.top, edge, height)
			drawExtension(canvas, artwork.extension, leftExtensionSource, mirrored, visibleBottom)
			edge -= tileWidth
			mirrored = !mirrored
		}

		edge = meadowDestination.right
		mirrored = false
		while (edge < width) {
			extensionDestination.set(edge, meadowDestination.top, edge + tileWidth, height)
			drawExtension(canvas, artwork.extension, rightExtensionSource, mirrored, visibleBottom)
			edge += tileWidth
			mirrored = !mirrored
		}

		canvas.drawGround(artwork.meadow, null, meadowDestination, paint, visibleBottom)
		val timeSeconds = sceneAnimationTimeSeconds(animationTimeNanos)
		if (snowAlpha > 0 && artwork.snowField != null) {
			paint.alpha = snowAlpha
			snow.drawField(canvas, artwork.snowField, paint, meadowDestination, width, visibleBottom, timeSeconds)
			paint.alpha = 255
		}

		wildflowers.draw(canvas, width, height, meadowDestination, params, timeSeconds)
		val bend = motion.prepare(params, timeSeconds)
		shadow.update(params, width, height, transmission, lightX)
		drawShadow(canvas, tree.shadow, bend)
		walker.prepare(height, meadowDestination, params, timeSeconds, paint.colorFilter, extended, animationTimeNanos / 1e9)
		walker.drawFootprints(canvas, meadowDestination)
		walker.drawFigure(canvas, meadowDestination, params, behindTree = true)
		if (extended) {
			swing.draw(canvas, crownDestination, params, timeSeconds, paint.colorFilter, walker.riderStrength, bend)
		}

		drawTree(canvas, tree.crown, paint, bend)
		if (snowAlpha > 0 && tree.snow != null) {
			paint.alpha = snowAlpha
			drawTree(canvas, tree.snow, paint, bend)
			paint.alpha = 255
		}

		walker.drawFigure(canvas, meadowDestination, params, behindTree = false, swing = swing)
		birds.draw(canvas, width, crownDestination, params, timeSeconds, paint.colorFilter, extended, bend)
		foliage.draw(canvas, crownDestination, params, timeSeconds, paint.colorFilter, extended, motion)
	}

	private fun drawTree(canvas: Canvas, bitmap: Bitmap, paint: Paint, bend: TreeBend?) {
		if (bend == null) {
			canvas.drawBitmap(bitmap, null, crownDestination, paint)
		} else {
			bend.draw(canvas, bitmap, paint)
		}
	}

	private fun drawShadow(canvas: Canvas, mask: Bitmap, bend: TreeBend?) {
		if (shadow.opacity <= 0f) {
			return
		}

		val rootY = motion.rootY
		val save = canvas.save()
		canvas.translate(crownDestination.centerX(), rootY)
		canvas.skew(shadow.horizontal / shadow.depth, 0f)
		canvas.scale(1f, -shadow.depth)
		canvas.translate(-crownDestination.centerX(), -rootY)
		shadowPaint.alpha = (shadow.opacity * 100f).toInt()
		drawTree(canvas, mask, shadowPaint, bend)
		canvas.restoreToCount(save)
	}

	private fun updateDestinations(width: Float, height: Float) {
		if (width != cachedWidth || height != cachedHeight) {
			val scale = height / 2560f
			val treeScale = minOf(width / 1440f, scale)
			val meadowWidth = minOf(width, 1440f * scale)
			val meadowLeft = (width - meadowWidth) * 0.5f
			meadowDestination.set(meadowLeft, 1600f * scale, meadowLeft + meadowWidth, height)
			smokeOriginY = 1750f * scale + height * 0.011f

			// Anchor the unstretched crown to the contact shadow painted into the meadow.
			val left = (width - 470f * treeScale) * 0.5f
			val top = 1804f * scale - 340f * treeScale
			crownDestination.set(left, top, left + 470f * treeScale, top + 345f * treeScale)
			cachedWidth = width
			cachedHeight = height
		}
	}

	private fun drawExtension(canvas: Canvas, extension: Bitmap, source: Rect, mirrored: Boolean, visibleBottom: Float) {
		if (mirrored) {
			val saveCount = canvas.save()
			canvas.scale(-1f, 1f, extensionDestination.centerX(), 0f)
			canvas.drawGround(extension, source, extensionDestination, paint, visibleBottom)
			canvas.restoreToCount(saveCount)
		} else {
			canvas.drawGround(extension, source, extensionDestination, paint, visibleBottom)
		}
	}

	private class Tree(val crown: Bitmap, val shadow: Bitmap, val snow: Bitmap?)

	private class Artwork(val meadow: Bitmap, val extension: Bitmap, val original: Tree?, val extended: Tree?, val snowField: Bitmap?) {
		fun tree(swing: Boolean) = if (swing) { extended } else { original }
	}

	private companion object {
		val prewarmLock = Any()
		val prepared = LinkedHashMap<TreeSeason, Artwork>(4, 0.75f, true)

		fun concreteSeason(season: TreeSeason) = if (season == TreeSeason.AUTO) { TreeSeason.SPRING } else { season }
	}
}

internal class LoneTreeMotion(private val crown: RectF) {
	private val bend = TreeBend(470f, 345f)
	private val release = TreeBend(470f, 345f)
	private val placement = TreePlacement(sprite = 0, center = 0.5f, height = 340f / 2560f, bottom = 1804f / 2560f, flexibility = 1.25f)
	private var wind = 0f

	val rootY get() = crown.top + crown.height() * (340f / 345f)

	fun prepare(params: SceneParams, time: Float): TreeBend? {
		wind = (params.windFactor * params.windScale).coerceIn(0f, 2f)
		if (wind <= 0f) {
			return null
		}

		bend.prepare(crown, rootY, wind, time, placement)

		return bend
	}

	// A skipped frame can reveal a leaf mid-flight. Sample its branch at release, not at first draw.
	fun releaseOffset(origin: FoliageOrigin, time: Float): Float {
		if (wind <= 0f) {
			return 0f
		}

		release.prepare(crown, rootY, wind, time, placement)

		return release.artworkX(origin.x.toFloat(), origin.y.toFloat()) - origin.x
	}
}
