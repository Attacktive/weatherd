package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

internal const val LONE_TREE_ART_WIDTH = 1440f
internal const val LONE_TREE_ART_HEIGHT = 2560f
internal const val LONE_TREE_MEADOW_TOP_ART = 1600f
internal const val LONE_TREE_MEADOW_HEIGHT_ART = LONE_TREE_ART_HEIGHT - LONE_TREE_MEADOW_TOP_ART
internal const val LONE_TREE_TRAIL_TOP_ART = 1760f
internal const val LONE_TREE_TRAIL_SPAN_ART = 800f
internal const val TREESCAPE_MEADOW_ART_WIDTH = 688f
internal const val TREESCAPE_MEADOW_ART_HEIGHT = 606f
internal const val TREESCAPE_MEADOW_SOLID_TOP_ART = 48f
internal const val ROLLING_HILLS_ART_WIDTH = 845f
internal const val ROLLING_HILLS_ART_HEIGHT = 589f
private const val PHASE_STEP_FRACTION = 0.61803399f

/** Low-discrepancy phase sequence so every active prefix spans the full cycle without phase jumps as intensity changes. */
internal fun groundRainPhase(index: Int, cycleSeconds: Float, phaseOffset: Float) = ((index * PHASE_STEP_FRACTION + phaseOffset) % 1f) * cycleSeconds

/** Maps a Lone tree or Village meadow Y coordinate in `1440×2560` art space to its lifted/ground-stretched screen Y. */
internal fun loneTreeMeadowScreenY(refY: Float, height: Float, offset: Float): Float {
	val scale = height / LONE_TREE_ART_HEIGHT

	return groundScreenY(refY * scale, LONE_TREE_MEADOW_TOP_ART * scale, height, height, offset)
}

internal fun isOnLoneTreeDirtPath(screenX: Float, refY: Float, meadowLeft: Float, meadowWidth: Float, widthMargin: Float = 1.05f): Boolean {
	if (meadowWidth <= 0f || refY <= LONE_TREE_TRAIL_TOP_ART || screenX < meadowLeft || screenX > meadowLeft + meadowWidth) {
		return false
	}

	val artX = (screenX - meadowLeft) / meadowWidth * LONE_TREE_ART_WIDTH
	val center = loneTreeTrailCenterX(refY)
	val halfWidth = loneTreeTrailHalfWidth(refY)

	return abs(artX - center) <= halfWidth * widthMargin
}

internal fun isOnVillageDirtPath(screenX: Float, refY: Float, meadowLeft: Float, meadowWidth: Float, widthMargin: Float = 1.05f): Boolean {
	if (meadowWidth <= 0f || refY <= VILLAGE_LANE_TOP_ART || screenX < meadowLeft || screenX > meadowLeft + meadowWidth) {
		return false
	}

	val artX = (screenX - meadowLeft) / meadowWidth * LONE_TREE_ART_WIDTH
	val center = villageLaneCenterX(refY)
	val halfWidth = villageLaneHalfWidth(refY)

	return abs(artX - center) <= halfWidth * widthMargin
}

/** Normalized vertical start of the close-up foreground grass slope in `rolling_hills.webp`, safely below both olive trees and the distant valley. */
internal fun rollingHillsGrassTopV(u: Float): Float {
	val clamped = u.coerceIn(0f, 1f)

	return 0.68f + 0.04f * clamped + 0.14f * clamped * clamped
}

internal class GroundRainContacts {
	private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}

	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.FILL
	}

	private val oval = RectF()
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val frame = ContactFrame()

	private val pathProgress = FloatArray(PATH_RIPPLE_COUNT)
	private val pathOffsetU = FloatArray(PATH_RIPPLE_COUNT)
	private val pathPhases = FloatArray(PATH_RIPPLE_COUNT)
	private val pathStrengths = FloatArray(PATH_RIPPLE_COUNT)

	private val grassX = FloatArray(GRASS_SPLASH_COUNT)
	private val grassDepth = FloatArray(GRASS_SPLASH_COUNT)
	private val grassPhases = FloatArray(GRASS_SPLASH_COUNT)
	private val grassStrengths = FloatArray(GRASS_SPLASH_COUNT)

	private val backdropHandlers = mapOf(
		BackdropScene.LONE_TREE to BackdropRainHandler { canvas, baseCount ->
			drawPathRipples(canvas, (baseCount * 3 / 4).coerceIn(1, PATH_RIPPLE_COUNT), LONE_TREE_SPEC)
			drawMeadowGrassSplashes(canvas, baseCount.coerceIn(1, GRASS_SPLASH_COUNT), LONE_TREE_SPEC)
		},
		BackdropScene.VILLAGE to BackdropRainHandler { canvas, baseCount ->
			drawPathRipples(canvas, (baseCount * 3 / 4).coerceIn(1, PATH_RIPPLE_COUNT), VILLAGE_SPEC)
			drawMeadowGrassSplashes(canvas, baseCount.coerceIn(1, GRASS_SPLASH_COUNT), VILLAGE_SPEC)
		},
		BackdropScene.TREESCAPE to BackdropRainHandler { canvas, baseCount ->
			drawTreescapeGrassSplashes(canvas, baseCount.coerceIn(1, GRASS_SPLASH_COUNT))
		},
		BackdropScene.ROLLING_HILLS to BackdropRainHandler { canvas, baseCount ->
			drawRollingHillsGrassSplashes(canvas, (baseCount * 2 / 3).coerceIn(1, GRASS_SPLASH_COUNT))
		}
	)

	init {
		val pathRandom = Random(677)
		for (index in 0 until PATH_RIPPLE_COUNT) {
			pathProgress[index] = pathRandom.nextFloat().pow(0.75f)
			pathOffsetU[index] = (pathRandom.nextFloat() * 2f - 1f) * 0.78f
			pathPhases[index] = groundRainPhase(index, RIPPLE_CYCLE_SECONDS, PATH_PHASE_OFFSET)
			pathStrengths[index] = 0.68f + pathRandom.nextFloat() * 0.50f
		}

		val grassRandom = Random(626)
		for (index in 0 until GRASS_SPLASH_COUNT) {
			grassX[index] = 0.02f + grassRandom.nextFloat() * 0.96f
			grassDepth[index] = grassRandom.nextFloat()
			grassPhases[index] = groundRainPhase(index, SPLASH_CYCLE_SECONDS, GRASS_PHASE_OFFSET)
			grassStrengths[index] = 0.65f + grassRandom.nextFloat() * 0.50f
		}
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		val precipitation = params.precipitation
		if (precipitation?.kind != PrecipitationKind.RAIN || params.precipitationScale <= 0f || width <= 0f || height <= 0f) {
			return
		}

		val handler = backdropHandlers[params.backdropScene] ?: return
		val baseCount = precipitationDropCount(precipitation, params.precipitationScale, 360f, 780f)
		if (baseCount <= 0) {
			return
		}

		frame.configure(width, height, params, precipitation.observed, timeSeconds)
		lighting.applyTo(strokePaint, params)
		fillPaint.colorFilter = strokePaint.colorFilter
		handler.draw(canvas, baseCount)
	}

	private fun drawPathRipples(canvas: Canvas, count: Int, spec: MeadowSpec) {
		val time = ((frame.timeSeconds % RIPPLE_CYCLE_SECONDS) + RIPPLE_CYCLE_SECONDS) % RIPPLE_CYCLE_SECONDS
		val strokeBase = maxOf(0.85f, frame.scale * 0.85f)

		for (index in 0 until count) {
			val age = (time - pathPhases[index] + RIPPLE_CYCLE_SECONDS) % RIPPLE_CYCLE_SECONDS
			if (age >= APPROACH_SECONDS + RIPPLE_SECONDS) {
				continue
			}

			val refY = spec.rippleMinArt + spec.rippleSpanArt * pathProgress[index]
			val refX = spec.centerX(refY) + pathOffsetU[index] * spec.halfWidth(refY)
			val x = frame.meadowLeft + refX / LONE_TREE_ART_WIDTH * frame.meadowWidth
			val y = loneTreeMeadowScreenY(refY, frame.height, frame.offset)
			if (y > frame.height + 8f || x < -12f || x > frame.width + 12f) {
				continue
			}

			val depth = ((refY - spec.topArt) / spec.spanArt).coerceIn(0f, 1f)
			val size = frame.scale * (0.55f + 1.05f * depth) * pathStrengths[index]
			if (age < APPROACH_SECONDS) {
				drawApproachDrop(canvas, x, y, size, strokeBase, age)
			} else {
				val progress = (age - APPROACH_SECONDS) / RIPPLE_SECONDS
				drawPuddleRipple(canvas, x, y, depth, size, strokeBase, progress)
			}
		}
	}

	private fun drawPuddleRipple(canvas: Canvas, x: Float, y: Float, depth: Float, size: Float, strokeBase: Float, progress: Float) {
		val fade = (1f - progress).pow(1.15f)
		val rx = size * (2.2f + 11f * progress.pow(0.72f))
		val ry = rx * (0.24f + 0.11f * depth)

		strokePaint.strokeWidth = strokeBase * (0.85f + 0.35f * (1f - progress))
		strokePaint.color = Color.argb((110f * fade).toInt(), 24, 34, 44)
		oval.set(x - rx, y - ry + size * 0.45f, x + rx, y + ry + size * 0.45f)
		canvas.drawOval(oval, strokePaint)

		strokePaint.color = Color.argb((220f * fade).toInt(), 234, 243, 252)
		oval.set(x - rx, y - ry, x + rx, y + ry)
		canvas.drawOval(oval, strokePaint)

		strokePaint.strokeWidth = maxOf(0.7f, strokeBase * 0.7f)
		strokePaint.color = Color.argb((105f * fade).toInt(), 214, 228, 242)
		oval.set(x - rx * 0.58f, y - ry * 0.58f, x + rx * 0.58f, y + ry * 0.58f)
		canvas.drawOval(oval, strokePaint)

		if (progress < 0.38f) {
			val rebound = 1f - progress / 0.38f
			val crownSpread = size * (0.7f + progress * 4.5f)
			val crownRise = size * rebound * 3.1f
			strokePaint.strokeWidth = maxOf(0.75f, strokeBase * 0.8f)
			strokePaint.color = Color.argb((195f * rebound).toInt(), 242, 249, 255)
			canvas.drawLine(x, y, x - crownSpread, y - crownRise, strokePaint)
			canvas.drawLine(x, y, x + crownSpread, y - crownRise * 0.8f, strokePaint)
			fillPaint.color = Color.argb((210f * rebound).toInt(), 245, 251, 255)
			canvas.drawCircle(x, y - crownRise * 0.72f, maxOf(0.7f, size * 0.52f), fillPaint)
		}
	}

	private fun drawMeadowGrassSplashes(canvas: Canvas, count: Int, spec: MeadowSpec) {
		val time = ((frame.timeSeconds % SPLASH_CYCLE_SECONDS) + SPLASH_CYCLE_SECONDS) % SPLASH_CYCLE_SECONDS
		val strokeBase = maxOf(0.8f, frame.scale * 0.8f)

		for (index in 0 until count) {
			val age = (time - grassPhases[index] + SPLASH_CYCLE_SECONDS) % SPLASH_CYCLE_SECONDS
			if (age >= APPROACH_SECONDS + GRASS_SPLASH_SECONDS) {
				continue
			}

			val refY = spec.grassMinArt + spec.grassSpanArt * grassDepth[index]
			val x = grassX[index] * frame.width
			if (spec.isOnPath(x, refY, frame.meadowLeft, frame.meadowWidth)) {
				continue
			}

			val y = loneTreeMeadowScreenY(refY, frame.height, frame.offset)
			if (y > frame.height + 8f) {
				continue
			}

			val depth = ((refY - spec.topArt) / spec.spanArt).coerceIn(0f, 1f)
			val size = frame.scale * (0.52f + 0.82f * depth) * grassStrengths[index]
			drawSplashOrApproach(canvas, x, y, size, strokeBase, age)
		}
	}

	private fun drawTreescapeGrassSplashes(canvas: Canvas, count: Int) {
		val meadowScale = frame.width / TREESCAPE_MEADOW_ART_WIDTH
		val meadowHeight = TREESCAPE_MEADOW_ART_HEIGHT * meadowScale
		val meadowTop = frame.height - minOf(meadowHeight, frame.height * 0.34f)
		val meadowBottom = meadowTop + meadowHeight
		val bandTop = meadowTop + maxOf(TREESCAPE_MEADOW_SOLID_TOP_ART * meadowScale, (frame.height - meadowTop) * 0.14f)
		val bandBottom = minOf(meadowBottom, frame.height + maxOf(0f, frame.height * frame.offset))
		if (bandBottom <= bandTop) {
			return
		}

		val time = ((frame.timeSeconds % SPLASH_CYCLE_SECONDS) + SPLASH_CYCLE_SECONDS) % SPLASH_CYCLE_SECONDS
		val strokeBase = maxOf(0.8f, frame.scale * 0.8f)

		for (index in 0 until count) {
			val age = (time - grassPhases[index] + SPLASH_CYCLE_SECONDS) % SPLASH_CYCLE_SECONDS
			if (age >= APPROACH_SECONDS + GRASS_SPLASH_SECONDS) {
				continue
			}

			val depth = grassDepth[index]
			val unshiftedY = bandTop + (bandBottom - bandTop) * depth
			val y = groundScreenY(unshiftedY, meadowTop, meadowBottom, frame.height, frame.offset)
			if (y > frame.height + 8f || y < -8f) {
				continue
			}

			val x = grassX[index] * frame.width
			val size = frame.scale * (0.58f + 0.78f * depth) * grassStrengths[index]
			drawSplashOrApproach(canvas, x, y, size, strokeBase, age)
		}
	}

	private fun drawRollingHillsGrassSplashes(canvas: Canvas, count: Int) {
		val artScale = maxOf(frame.width / ROLLING_HILLS_ART_WIDTH, frame.height * 0.28f / ROLLING_HILLS_ART_HEIGHT)
		val artWidth = ROLLING_HILLS_ART_WIDTH * artScale
		val artHeight = ROLLING_HILLS_ART_HEIGHT * artScale
		val artLeft = (frame.width - artWidth) * 0.5f
		val artTop = frame.height - minOf(artHeight, frame.height * 2f / 3f)
		val artBottom = artTop + artHeight
		val time = ((frame.timeSeconds % SPLASH_CYCLE_SECONDS) + SPLASH_CYCLE_SECONDS) % SPLASH_CYCLE_SECONDS
		val strokeBase = maxOf(0.8f, frame.scale * 0.8f)

		for (index in 0 until count) {
			val age = (time - grassPhases[index] + SPLASH_CYCLE_SECONDS) % SPLASH_CYCLE_SECONDS
			if (age >= APPROACH_SECONDS + GRASS_SPLASH_SECONDS) {
				continue
			}

			val u = grassX[index]
			val x = artLeft + u * artWidth
			if (x < -12f || x > frame.width + 12f) {
				continue
			}

			val depth = grassDepth[index]
			val topV = rollingHillsGrassTopV(u)
			val v = topV + (0.985f - topV) * depth
			val unshiftedY = artTop + v * artHeight
			val y = groundScreenY(unshiftedY, artTop, artBottom, frame.height, frame.offset)
			if (y > frame.height + 8f || y < -8f) {
				continue
			}

			val size = frame.scale * (0.48f + 0.68f * depth) * grassStrengths[index]
			drawSplashOrApproach(canvas, x, y, size, strokeBase, age)
		}
	}

	private fun drawSplashOrApproach(canvas: Canvas, x: Float, y: Float, size: Float, strokeBase: Float, age: Float) {
		if (age < APPROACH_SECONDS) {
			drawApproachDrop(canvas, x, y, size, strokeBase, age)
		} else {
			val progress = (age - APPROACH_SECONDS) / GRASS_SPLASH_SECONDS
			drawGrassSplash(canvas, x, y, size, strokeBase, progress)
		}
	}

	private fun drawGrassSplash(canvas: Canvas, x: Float, y: Float, size: Float, strokeBase: Float, progress: Float) {
		val fade = 1f - progress
		val spread = size * (0.9f + progress * 3.4f)
		val rise = size * fade * 3.0f

		strokePaint.strokeWidth = strokeBase
		strokePaint.color = Color.argb((90f * fade).toInt(), 30, 44, 52)
		canvas.drawLine(x - spread * 0.85f, y + size * 0.6f, x + spread * 0.85f, y + size * 0.6f, strokePaint)

		strokePaint.color = Color.argb((195f * fade).toInt(), 240, 249, 255)
		canvas.drawLine(x, y, x - spread, y - rise, strokePaint)
		canvas.drawLine(x, y, x + spread, y - rise * 0.72f, strokePaint)
		canvas.drawLine(x, y, x - spread * 0.15f, y - rise * 1.15f, strokePaint)

		fillPaint.color = Color.argb((175f * fade).toInt(), 244, 251, 255)
		canvas.drawCircle(x - spread * 1.1f, y - rise * 1.05f, maxOf(0.65f, size * 0.42f), fillPaint)
		canvas.drawCircle(x + spread * 1.05f, y - rise * 0.82f, maxOf(0.6f, size * 0.36f), fillPaint)
	}

	private fun drawApproachDrop(canvas: Canvas, x: Float, y: Float, size: Float, strokeBase: Float, age: Float) {
		val distance = frame.height * 0.016f * (1f - age / APPROACH_SECONDS)
		val tail = distance + size * 3.8f
		strokePaint.strokeWidth = strokeBase
		strokePaint.color = Color.argb(145, 232, 243, 254)
		canvas.drawLine(x - tail * frame.slant, y - tail, x - distance * frame.slant, y - distance, strokePaint)
	}

	private class ContactFrame {
		var width = 0f
		var height = 0f
		var scale = 1f
		var slant = 0f
		var meadowLeft = 0f
		var meadowWidth = 0f
		var offset = 0f
		var timeSeconds = 0f

		fun configure(width: Float, height: Float, params: SceneParams, observed: Float, timeSeconds: Float) {
			this.width = width
			this.height = height
			scale = minOf(width / 360f, height / 780f)
			slant = rainSlant(params.windFactor, params.windScale, observed)
			val meadowScale = height / LONE_TREE_ART_HEIGHT
			meadowWidth = minOf(width, LONE_TREE_ART_WIDTH * meadowScale)
			meadowLeft = (width - meadowWidth) * 0.5f
			offset = params.sceneryVerticalOffset
			this.timeSeconds = timeSeconds
		}
	}

	private fun interface BackdropRainHandler {
		fun draw(canvas: Canvas, baseCount: Int)
	}

	private class MeadowSpec(
		val rippleMinArt: Float,
		val rippleSpanArt: Float,
		val grassMinArt: Float,
		val grassSpanArt: Float,
		val topArt: Float,
		val spanArt: Float,
		val centerX: (Float) -> Float,
		val halfWidth: (Float) -> Float,
		val isOnPath: (Float, Float, Float, Float) -> Boolean
	)

	private companion object {
		const val PATH_RIPPLE_COUNT = 44
		const val GRASS_SPLASH_COUNT = 64
		const val RIPPLE_CYCLE_SECONDS = 1.45f
		const val SPLASH_CYCLE_SECONDS = 1.25f
		const val APPROACH_SECONDS = 0.09f
		const val RIPPLE_SECONDS = 0.52f
		const val GRASS_SPLASH_SECONDS = 0.30f
		const val PATH_PHASE_OFFSET = 0.17f
		const val GRASS_PHASE_OFFSET = 0.41f

		val LONE_TREE_SPEC = MeadowSpec(
			rippleMinArt = 1890f,
			rippleSpanArt = 645f,
			grassMinArt = 1900f,
			grassSpanArt = 640f,
			topArt = LONE_TREE_TRAIL_TOP_ART,
			spanArt = LONE_TREE_TRAIL_SPAN_ART,
			centerX = ::loneTreeTrailCenterX,
			halfWidth = ::loneTreeTrailHalfWidth,
			isOnPath = { x, refY, left, width -> isOnLoneTreeDirtPath(x, refY, left, width) }
		)

		val VILLAGE_SPEC = MeadowSpec(
			rippleMinArt = 1945f,
			rippleSpanArt = 590f,
			grassMinArt = 1950f,
			grassSpanArt = 595f,
			topArt = VILLAGE_LANE_TOP_ART,
			spanArt = VILLAGE_LANE_SPAN_ART,
			centerX = ::villageLaneCenterX,
			halfWidth = ::villageLaneHalfWidth,
			isOnPath = { x, refY, left, width -> isOnVillageDirtPath(x, refY, left, width) }
		)
	}
}
