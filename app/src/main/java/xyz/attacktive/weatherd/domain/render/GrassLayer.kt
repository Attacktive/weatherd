package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.normalizeGrassDensityScale
import xyz.attacktive.weatherd.domain.model.normalizeGrassHeightScale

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

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float) {
		// Keep the same blade proportions across a scrollable world and a single portrait viewport.
		val span = height * PORTRAIT_ASPECT
		val fieldWidth = fieldWidth(width, span)
		val count = grassBladeCount(width, height, params.grassDensityScale)
		if (blades.size != count) {
			blades = field(count)
		}

		for (path in paths) {
			path.rewind()
		}

		// Compress strong winds before applying the slider, keeping the clear simulator breeze (0.3) at unit strength.
		val wind = 1.3f * params.windFactor / (params.windFactor + 0.09f) * params.windScale
		val rootY = height * 1.012f
		val scaledHeight = height * normalizeGrassHeightScale(params.grassHeightScale)
		canvas.getClipBounds(clip)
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

		val colors = colorsFor(params.treeSeason)
		lighting.applyTo(paint, params)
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
