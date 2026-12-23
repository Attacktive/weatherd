package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.normalizeGrassDensityScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassHeightScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassMovementScale

private const val PORTRAIT_ASPECT = 0.46f
private const val MAX_GRASS_BLADES = 4096
private const val CONTROL_RADIUS_SCALE = 0.37f

private fun fieldWidth(width: Float, span: Float) = width + span * 0.24f

internal fun grassBladeCount(width: Float, height: Float, densityScale: Float): Int {
	val span = height * PORTRAIT_ASPECT

	// Bound resize allocations before clipping without thinning ordinary scrolling worlds.
	return (250f * fieldWidth(width, span) / (span * 1.24f) * normalizeGrassDensityScale(densityScale)).roundToInt().coerceAtMost(MAX_GRASS_BLADES)
}

internal class GrassLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val spring = intArrayOf(0xFF798E3D.toInt(), 0xFF447337.toInt(), 0xFF254E29.toInt(), 0xFF99B847.toInt(), 0xFF597E28.toInt(), 0xFF305C24.toInt())
	private val summer = intArrayOf(0xFF508334.toInt(), 0xFF2A682D.toInt(), 0xFF174928.toInt(), 0xFF74AD3A.toInt(), 0xFF377825.toInt(), 0xFF1A552A.toInt())
	private val autumn = intArrayOf(0xFFC39443.toInt(), 0xFFA7662B.toInt(), 0xFF74431F.toInt(), 0xFFE7B951.toInt(), 0xFFAE802F.toInt(), 0xFF875322.toInt())
	private val winter = intArrayOf(0xFFCBBD95.toInt(), 0xFFB19E7C.toInt(), 0xFF81735F.toInt(), 0xFFE6D9AE.toInt(), 0xFFC0AB83.toInt(), 0xFF99876A.toInt())
	private val paths = Array(spring.size) { Path() }
	private val clip = Rect()
	private var blades = emptyArray<GrassBlade>()
	private var cache: GrassCache? = null
	private var rain: GrassRain? = null
	private var perch: GrassBlade? = null
	private var perchHeight = 0f
	private val frame = GrassFrame(spring)

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		if (!canvas.getClipBounds(clip)) {
			clip.setEmpty()

			return
		}

		lighting.applyTo(paint, params)
		frame.width = width
		frame.height = height
		frame.count = grassBladeCount(width, height, params.grassDensityScale)
		frame.wind = 1.3f * params.windFactor / (params.windFactor + 0.09f) * params.windScale * normalizeGrassMovementScale(params.grassMovementScale)
		frame.scaledHeight = height * normalizeGrassHeightScale(params.grassHeightScale)
		frame.colors = colorsFor(params.treeSeason)
		frame.filter = paint.colorFilter

		if (blades.size != frame.count) {
			blades = field(frame.count)
			rain = null
			perch = null
			// A stable sort keeps the original order within each software color path.
			blades.sortBy { it.shade }
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canvas.isHardwareAccelerated) {
			frame.cached = true
			val layer = cache ?: GrassCache().also { cache = it }
			layer.draw(canvas, clip, frame, frame.poseTime(timeSeconds)) { target, sampleTime ->
				drawBlades(target, sampleTime, hardware = true)
			}
		} else {
			frame.cached = false
			drawBlades(canvas, timeSeconds, hardware = false)
		}

		val precipitation = params.precipitation
		if (precipitation?.kind == PrecipitationKind.RAIN && params.precipitationScale > 0f) {
			val count = precipitationDropCount(precipitation, params.precipitationScale, 360f, 780f)
			if (count > 0) {
				val drops = rain ?: GrassRain(blades).also { rain = it }
				drops.draw(canvas, frame, count, timeSeconds)
			}
		}
	}

	fun butterflyPerch(timeSeconds: Float, target: PointF): Boolean {
		if (clip.isEmpty || blades.isEmpty()) {
			return false
		}

		// Select once in field coordinates so wind and launcher scrolling never switch blades.
		val blade = perch ?: blades.maxBy {
			it.length * it.radius - 0.005f * abs(it.position - 0.5f) - 0.001f * abs(it.lean)
		}.also {
			perch = it
			perchHeight = it.highestPointWithRadius(0.0009f)
		}

		val x = frame.rootX(blade)
		blade.withCurve(frame, x, blade.length * frame.scaledHeight, frame.poseTime(timeSeconds)) { midX, midY, tipX, tipY ->
			// Just below the tip, where the tapered blade still has visible width.
			val t = perchHeight
			val u = 1f - t
			target.set(u * u * x + 2f * u * t * midX + t * t * tipX, u * u * frame.rootY + 2f * u * t * midY + t * t * tipY)
		}

		return true
	}

	private fun drawBlades(canvas: Canvas, timeSeconds: Float, hardware: Boolean) {
		if (!hardware) {
			for (path in paths) {
				path.rewind()
			}
		}

		traceBlades(canvas, timeSeconds, hardware)
		if (!hardware) {
			for (index in paths.indices) {
				paint.color = frame.colors[index]
				canvas.drawPath(paths[index], paint)
			}
		}
	}

	private fun traceBlades(canvas: Canvas, timeSeconds: Float, hardware: Boolean) {
		for (blade in blades) {
			val x = frame.rootX(blade)
			val length = blade.length * frame.scaledHeight
			if (x + length < clip.left || x - length > clip.right) {
				continue
			}

			val path = paths[blade.shade]
			if (hardware) {
				// Avoid rasterizing a viewport-wide mask for each shade on HWUI workers.
				path.rewind()
			}

			blade.appendTo(path, frame, x, length, timeSeconds, split = hardware)
			path.close()
			if (hardware) {
				paint.color = frame.colors[blade.shade]
				canvas.drawPath(path, paint)
			}
		}
	}

	private fun colorsFor(season: TreeSeason) = when (season) {
		TreeSeason.AUTO, TreeSeason.SPRING -> spring
		TreeSeason.SUMMER -> summer
		TreeSeason.AUTUMN -> autumn
		TreeSeason.WINTER -> winter
	}

	private fun field(count: Int): Array<GrassBlade> {
		// Match the approved study's seeded sequence so recreating the renderer never reshuffles the field.
		var seed = 546
		fun sample(): Float {
			seed = seed * 1664525 + 1013904223

			return (seed ushr 8) / 16777216f
		}

		return Array(count) {
			val position = sample()
			val length = 0.085f + 0.34f * sample().pow(2.45f)
			val lean = (sample() - 0.5f) * 0.61f
			val curve = 0.31f * lean + (sample() - 0.5f) * 0.22f
			val radius = 0.0015f + sample() * 0.0045f
			val phase = sample() * 6.2831855f

			GrassBlade(position, length, lean, curve, radius, phase, (sample() * paths.size).toInt())
		}
	}
}

internal class GrassFrame(var colors: IntArray) {
	val span get() = height * PORTRAIT_ASPECT
	val rootY get() = height * 1.012f
	var width = 0f
	var height = 0f
	var scaledHeight = 0f
	var count = 0
	var wind = 0f
	var filter: ColorFilter? = null
	var cached = false

	fun poseTime(timeSeconds: Float) = when {
		wind == 0f -> 0f
		cached -> (timeSeconds * 12).toLong() / 12f
		else -> timeSeconds
	}

	fun rootX(blade: GrassBlade) = blade.position * fieldWidth(width, span) - span * 0.12f
}

@RequiresApi(Build.VERSION_CODES.Q)
private class GrassCache {
	private val node = RenderNode("Grass").apply { setUseCompositingLayer(true, null) }
	private var previousWidth = 0f
	private var previousHeight = 0f
	private var previousScale = 0f
	private var previousCount = 0
	private var previousWind = 0f
	private var previousPoseTime = 0f
	private var previousColors: IntArray? = null
	private var previousFilter: ColorFilter? = null

	private fun geometryChanged(frame: GrassFrame) = frame.width != previousWidth || frame.height != previousHeight || frame.scaledHeight != previousScale || frame.count != previousCount

	private fun appearanceChanged(frame: GrassFrame) = frame.colors !== previousColors || frame.filter !== previousFilter || frame.wind != previousWind

	inline fun draw(canvas: Canvas, clip: Rect, frame: GrassFrame, poseTime: Float, record: (Canvas, Float) -> Unit) {
		// Bound the layer to the visible world and the tallest possible blade, including a pixel for antialiasing.
		val top = maxOf(clip.top, (frame.rootY - frame.scaledHeight * 0.425f).toInt() - 1)
		if (top >= clip.bottom) {
			return
		}

		val moved = node.setPosition(clip.left, top, clip.right, clip.bottom)
		if (moved || geometryChanged(frame) || appearanceChanged(frame) || poseTime != previousPoseTime || !node.hasDisplayList()) {
			val target = node.beginRecording()
			target.translate(-clip.left.toFloat(), -top.toFloat())
			record(target, poseTime)
			node.endRecording()
			previousWidth = frame.width
			previousHeight = frame.height
			previousScale = frame.scaledHeight
			previousCount = frame.count
			previousWind = frame.wind
			previousPoseTime = poseTime
			previousColors = frame.colors
			previousFilter = frame.filter
		}

		canvas.drawRenderNode(node)
	}
}

internal class GrassBlade(val position: Float, val length: Float, val lean: Float, private val curve: Float, val radius: Float, private val phase: Float, val shade: Int) {
	fun highestPointWithRadius(minimumRadius: Float): Float {
		// Invert the outline's quadratic taper: radius(t) / radius = u² + 2 * controlScale * u * (1 - u), where u = 1 - t.
		val ratio = minimumRadius / radius
		val root = sqrt(CONTROL_RADIUS_SCALE * CONTROL_RADIUS_SCALE + (1f - 2f * CONTROL_RADIUS_SCALE) * ratio)

		return 1f - ratio / (CONTROL_RADIUS_SCALE + root)
	}

	inline fun withCurve(frame: GrassFrame, x: Float, bladeLength: Float, timeSeconds: Float, draw: (Float, Float, Float, Float) -> Unit) {
		val wave = timeSeconds * 1.8f - x / frame.span * 6f
		val gust = 0.055f + 0.062f * sin(wave) + 0.036f * sin(wave * 1.73f + timeSeconds * 0.32f) + 0.017f * sin(timeSeconds * 3.2f + phase)
		val bend = frame.wind * gust * (0.65f + length)
		val slope = lean + bend
		val tipX = x + bladeLength * slope
		val tipY = frame.rootY - bladeLength * (1f - 0.48f * slope * slope)
		val midX = x + bladeLength * (curve + 0.08f * bend)
		val midY = frame.rootY - bladeLength * 0.54f
		draw(midX, midY, tipX, tipY)
	}

	fun appendTo(path: Path, frame: GrassFrame, x: Float, bladeLength: Float, timeSeconds: Float, split: Boolean = false) = withCurve(frame, x, bladeLength, timeSeconds) { midX, midY, tipX, tipY ->
		val rootY = frame.rootY
		val halfWidth = radius * frame.span
		val leftX = x - halfWidth
		val rightX = x + halfWidth
		val leftControlX = midX - halfWidth * CONTROL_RADIUS_SCALE
		val rightControlX = midX + halfWidth * CONTROL_RADIUS_SCALE
		path.moveTo(leftX, rootY)
		if (split) {
			splitQuadratic(path, leftX, rootY, leftControlX, midY, tipX, tipY)
			splitQuadratic(path, tipX, tipY, rightControlX, midY, rightX, rootY)
		} else {
			path.quadTo(leftControlX, midY, tipX, tipY)
			path.quadTo(rightControlX, midY, rightX, rootY)
		}
	}

	// Exact midpoint subdivision preserves thin tips that HWUI can drop on a single long curve.
	private fun splitQuadratic(path: Path, startX: Float, startY: Float, controlX: Float, controlY: Float, endX: Float, endY: Float) {
		val firstX = (startX + controlX) * 0.5f
		val firstY = (startY + controlY) * 0.5f
		val secondX = (controlX + endX) * 0.5f
		val secondY = (controlY + endY) * 0.5f
		val middleX = (firstX + secondX) * 0.5f
		val middleY = (firstY + secondY) * 0.5f
		path.quadTo(firstX, firstY, middleX, middleY)
		path.quadTo(secondX, secondY, endX, endY)
	}
}
