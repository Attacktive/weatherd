package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.normalizeGrassDensityScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassHeightScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassMovementScale

private const val PORTRAIT_ASPECT = 0.46f
private const val MAX_GRASS_BLADES = 4096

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

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		// Keep the same blade proportions across a scrollable world and a single portrait viewport.
		val span = height * PORTRAIT_ASPECT
		val fieldWidth = fieldWidth(width, span)
		val count = grassBladeCount(width, height, params.grassDensityScale)
		val wind = 1.3f * params.windFactor / (params.windFactor + 0.09f) * params.windScale * normalizeGrassMovementScale(params.grassMovementScale)
		val scaledHeight = height * normalizeGrassHeightScale(params.grassHeightScale)
		val colors = colorsFor(params.treeSeason)
		lighting.applyTo(paint, params)
		if (!canvas.getClipBounds(clip)) {
			return
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canvas.isHardwareAccelerated) {
			val layer = cache ?: GrassCache().also { cache = it }
			layer.draw(canvas, clip, width, height, scaledHeight, count, wind, timeSeconds, colors, paint.colorFilter) { target, sampleTime ->
				drawBlades(target, count, span, fieldWidth, height, scaledHeight, wind, sampleTime, colors)
			}
		} else {
			drawBlades(canvas, count, span, fieldWidth, height, scaledHeight, wind, timeSeconds, colors)
		}
	}

	private fun drawBlades(canvas: Canvas, count: Int, span: Float, fieldWidth: Float, height: Float, scaledHeight: Float, wind: Float, timeSeconds: Float, colors: IntArray) {
		if (blades.size != count) {
			blades = field(count)
		}

		for (path in paths) {
			path.rewind()
		}

		val rootY = height * 1.012f
		for (blade in blades) {
			val x = blade.position * fieldWidth - span * 0.12f
			val length = blade.length * scaledHeight
			if (x + length < clip.left || x - length > clip.right) {
				continue
			}

			val path = paths[blade.shade]
			blade.appendTo(path, x, span, rootY, length, wind, timeSeconds)
			path.close()
		}

		for (index in paths.indices) {
			paint.color = colors[index]
			canvas.drawPath(paths[index], paint)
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

@RequiresApi(Build.VERSION_CODES.Q)
private class GrassCache {
	private val node = RenderNode("Grass").apply { setUseCompositingLayer(true, null) }
	private var previousWidth = 0f
	private var previousHeight = 0f
	private var previousScale = 0f
	private var previousCount = 0
	private var previousWind = 0f
	private var previousTick = 0L
	private var previousColors: IntArray? = null
	private var previousFilter: ColorFilter? = null

	inline fun draw(canvas: Canvas, clip: Rect, width: Float, height: Float, scaledHeight: Float, count: Int, wind: Float, timeSeconds: Float, colors: IntArray, filter: ColorFilter?, record: (Canvas, Float) -> Unit) {
		// Bound the layer to the visible world and the tallest possible blade, including a pixel for antialiasing.
		val top = maxOf(clip.top, (height * 1.012f - scaledHeight * 0.425f).toInt() - 1)
		if (top >= clip.bottom) {
			return
		}

		val tick = if (wind == 0f) 0L else (timeSeconds * 12).toLong()
		val moved = node.setPosition(clip.left, top, clip.right, clip.bottom)
		val geometryChanged = width != previousWidth || height != previousHeight || scaledHeight != previousScale || count != previousCount
		val appearanceChanged = colors !== previousColors || filter !== previousFilter
		if (moved || geometryChanged || appearanceChanged || wind != previousWind || tick != previousTick || !node.hasDisplayList()) {
			val target = node.beginRecording()
			target.translate(-clip.left.toFloat(), -top.toFloat())
			record(target, tick / 12f)
			node.endRecording()
			previousWidth = width
			previousHeight = height
			previousScale = scaledHeight
			previousCount = count
			previousWind = wind
			previousTick = tick
			previousColors = colors
			previousFilter = filter
		}

		canvas.drawRenderNode(node)
	}
}

internal class GrassBlade(val position: Float, val length: Float, private val lean: Float, private val curve: Float, private val radius: Float, private val phase: Float, val shade: Int) {
	fun appendTo(path: Path, x: Float, span: Float, rootY: Float, bladeLength: Float, wind: Float, timeSeconds: Float) {
		val halfWidth = radius * span
		val wave = timeSeconds * 1.8f - x / span * 6f
		val gust = 0.055f + 0.062f * sin(wave) + 0.036f * sin(wave * 1.73f + timeSeconds * 0.32f) + 0.017f * sin(timeSeconds * 3.2f + phase)
		val bend = wind * gust * (0.65f + length)
		val slope = lean + bend
		val tipX = x + bladeLength * slope
		val tipY = rootY - bladeLength * (1f - 0.48f * slope * slope)
		val midX = x + bladeLength * (curve + 0.08f * bend)
		val midY = rootY - bladeLength * 0.54f
		path.moveTo(x - halfWidth, rootY)
		path.quadTo(midX - halfWidth * 0.37f, midY, tipX, tipY)
		path.quadTo(midX + halfWidth * 0.37f, midY, x + halfWidth, rootY)
	}
}
