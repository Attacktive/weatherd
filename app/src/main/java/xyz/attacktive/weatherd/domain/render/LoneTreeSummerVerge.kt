package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.sqrt
import kotlin.random.Random

internal class LoneTreeSummerVerge {
	private val grassColors = intArrayOf(0xFF515624.toInt(), 0xFF858237.toInt(), 0xFFADA049.toInt(), 0xFFE3CB82.toInt())
	private val lavenderColors = intArrayOf(0xFF444F2C.toInt(), 0xFF75854A.toInt(), 0xFF685094.toInt(), 0xFFB69ADD.toInt())
	private val lavender = lavenderPaths()
	private val tufts = Array(7) { grassPaths(Random(712 + it)) }
	private val patches = buildList {
		val random = Random(636)
		for (side in -1..1 step 2) {
			var y = 1840f + random.nextFloat() * 24f
			while (y < 2560f) {
				val depth = (y - 1760f) / 800f
				val size = (0.12f + depth * 0.88f) * (0.65f + random.nextFloat() * 0.5f)
				val distance = loneTreeTrailHalfWidth(y) + (18f + random.nextFloat() * 24f) * size
				val x = loneTreeTrailCenterX(y) + side * distance
				add(Patch(x, y, depth, size, random.nextFloat() * 6.28f, tufts.random(random)))
				y += (13f + random.nextFloat() * 44f) * (0.28f + depth * 0.75f)
			}
		}
	}

	fun draw(canvas: Canvas, paint: Paint, width: Float, frame: LoneTreeWildflowerLayer.FrameState) {
		val scale = width / 1440f
		val shrubX = 784f * scale
		val bend = LoneTreeWildflowerField.windBend((shrubX - width * 0.5f) / frame.span, 0f, 0f, frame.wind, frame.timeSeconds)
		drawPlant(canvas, paint, lavender, lavenderColors, shrubX, frame.groundY(1808f), scale, bend)
		for (index in patches.indices) {
			val patch = patches[index]
			val x = patch.x * scale
			val sway = LoneTreeWildflowerField.windBend((x - width * 0.5f) / frame.span, patch.depth, patch.phase, frame.wind, frame.timeSeconds)
			drawPlant(canvas, paint, patch.paths, grassColors, x, frame.groundY(patch.y), scale * patch.size, sway)
		}
	}

	// Local paths grow upward from y=0, so a shear moves the tips without sliding the roots.
	private fun drawPlant(canvas: Canvas, paint: Paint, paths: Array<Path>, colors: IntArray, x: Float, y: Float, scale: Float, bend: Float) {
		val save = canvas.save()
		canvas.translate(x, y)
		canvas.scale(scale, scale)
		canvas.skew(-bend, 0f)
		for (index in paths.indices) {
			paint.color = colors[index]
			canvas.drawPath(paths[index], paint)
		}

		canvas.restoreToCount(save)
	}

	private fun grassPaths(random: Random): Array<Path> {
		val paths = Array(grassColors.size) { Path() }
		repeat(46) {
			val root = random.nextFloat() * 36f - 18f
			val spread = random.nextFloat() * 52f - 23f
			val height = 20f + random.nextFloat() * 53f
			paths[random.nextInt(3)].blade(root, root + spread, height, 1f + random.nextFloat() * 1.5f, random.nextFloat() * 16f)
		}

		repeat(random.nextInt(2, 6)) {
			val root = random.nextFloat() * 32f - 16f
			val lean = random.nextFloat() * 30f - 11f
			val height = 61f + random.nextFloat() * 31f
			paths[1].blade(root, root + lean, height, 1.2f)
			for (grain in 0..6) {
				val x = root + lean * (1f + grain * 0.035f) + (grain % 2 - 0.5f) * 2f
				val y = -height - grain * 2f
				paths[3].addOval(x - 1.2f, y - 2.6f, x + 1.2f, y + 2.6f, Path.Direction.CW)
			}
		}

		return paths
	}

	private fun lavenderPaths(): Array<Path> {
		val paths = Array(lavenderColors.size) { Path() }
		val random = Random(784)
		paths[0].addOval(-30f, -14f, 30f, 1f, Path.Direction.CW)
		repeat(120) { index ->
			val offset = random.nextFloat() * 2f - 1f
			val x = offset * 34f
			val height = (16f + random.nextFloat() * 21f) * sqrt(1f - 0.85f * offset * offset)
			paths[index % 2].blade(x * 0.55f, x, height, 2.3f)
			if (index % 2 == 0) {
				paths[2].addOval(x - 2f, -height - 5f, x + 2f, -height + 3f, Path.Direction.CW)
				paths[3].addCircle(x, -height - 4f, 1.6f, Path.Direction.CW)
			}
		}

		return paths
	}

	private fun Path.blade(root: Float, tip: Float, height: Float, width: Float, inset: Float = 0f) {
		val middle = root + (tip - root) * 0.2f
		moveTo(root, -inset)
		quadTo(middle - width, -height * 0.6f, tip, -height)
		quadTo(middle + width, -height * 0.6f, root, -inset)
		close()
	}

	private class Patch(val x: Float, val y: Float, val depth: Float, val size: Float, val phase: Float, val paths: Array<Path>)
}
