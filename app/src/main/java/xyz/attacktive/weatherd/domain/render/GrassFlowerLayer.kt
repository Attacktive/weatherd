package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal class GrassFlowerLayer {
	val targets = MeadowFlowerTargets()
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val stem = Path()
	private val daisy = petals(15, 0.17f)
	private val buttercup = petals(5, 0.48f)
	private val poppy = Path().apply {
		moveTo(-0.96f, 0.08f)
		cubicTo(-1.1f, -0.48f, -0.68f, -0.81f, -0.39f, -0.65f)
		cubicTo(-0.15f, -0.97f, 0.34f, -0.89f, 0.48f, -0.58f)
		cubicTo(0.91f, -0.76f, 1.16f, -0.22f, 0.93f, 0.19f)
		quadTo(0f, 0.88f, -0.96f, 0.08f)
	}

	private val lip = Path().apply {
		moveTo(-0.96f, -0.13f)
		quadTo(-0.6f, 0.23f, -0.18f, 0.12f)
		quadTo(0.25f, 0.39f, 0.97f, -0.12f)
		cubicTo(0.83f, 0.79f, -0.74f, 0.86f, -0.96f, -0.13f)
	}

	private var flowers = emptyArray<Flower>()

	fun draw(canvas: Canvas, frame: GrassFrame, clip: Rect, seconds: Float) {
		targets.clear()
		val count = (7f * frame.width / frame.span).roundToInt().coerceIn(3, 96)
		if (flowers.size != count * 2) {
			flowers = field(count)
		}

		paint.colorFilter = frame.filter
		val size = frame.span * 0.026f * sqrt(frame.scaledHeight / frame.height)
		for (flower in flowers) {
			val blade = flower.stalk
			val root = blade.position * frame.width
			val length = blade.length * frame.scaledHeight
			val radius = size * flower.scale
			blade.withCurve(frame, root, length, seconds) { midX, midY, x, y ->
				// Reserve in field order, even outside the clip, so scrolling never redirects a bee.
				if (flower.kind != Kind.BUTTERCUP && targets.reserve(root, frame.width, length * 0.35f)) {
					targets.add(x, y)
				}

				if (root + length >= clip.left && root - length <= clip.right) {
					stem.rewind()
					stem.moveTo(root, frame.rootY)
					stem.quadTo(midX, midY, x, y)
					paint.style = Paint.Style.STROKE
					paint.strokeWidth = maxOf(0.8f, radius * 0.105f)
					paint.color = 0xFF527127.toInt()
					canvas.drawPath(stem, paint)
					paint.style = Paint.Style.FILL
					val save = canvas.save()
					canvas.translate(x, y)
					canvas.rotate(flower.tilt + 24f * (x - root) / length)
					canvas.scale(radius, radius)
					when (flower.kind) {
						Kind.DAISY -> drawDaisy(canvas, flower.opening)
						Kind.POPPY -> drawPoppy(canvas)
						Kind.BUTTERCUP -> drawButtercups(canvas)
					}

					canvas.restoreToCount(save)
				}
			}
		}
	}

	private fun drawDaisy(canvas: Canvas, opening: Float) {
		canvas.scale(1f, opening)
		paint.color = 0xFFDBE1D9.toInt()
		canvas.drawPath(daisy, paint)
		canvas.rotate(12f)
		paint.color = 0xFFFFFCF0.toInt()
		canvas.drawPath(daisy, paint)
		paint.color = 0xFFD28517.toInt()
		canvas.drawOval(-0.39f, -0.41f, 0.39f, 0.36f, paint)
		paint.color = 0xFFFFCE35.toInt()
		canvas.drawOval(-0.36f, -0.48f, 0.34f, 0.21f, paint)
		paint.color = 0xFFFFEB83.toInt()
		canvas.drawOval(-0.25f, -0.39f, 0.1f, -0.19f, paint)
	}

	private fun drawPoppy(canvas: Canvas) {
		paint.color = 0xFFE3321A.toInt()
		canvas.drawPath(poppy, paint)
		paint.color = 0xFFFF5330.toInt()
		canvas.drawOval(-0.47f, -0.74f, 0.35f, -0.09f, paint)
		paint.color = 0xFF54211E.toInt()
		canvas.drawOval(-0.37f, -0.17f, 0.37f, 0.23f, paint)
		paint.color = 0xFFCC201B.toInt()
		canvas.drawPath(lip, paint)
	}

	private fun drawButtercups(canvas: Canvas) {
		paint.color = 0xFFFFD833.toInt()
		canvas.drawPath(buttercup, paint)
		paint.color = 0xFFFFA615.toInt()
		canvas.drawCircle(0f, 0f, 0.32f, paint)
		canvas.translate(1.35f, 0.58f)
		canvas.scale(0.68f, 0.68f)
		paint.color = 0xFFFFE652.toInt()
		canvas.drawPath(buttercup, paint)
	}

	private fun petals(count: Int, spread: Float) = Path().apply {
		for (index in 0 until count) {
			val angle = index * (2f * PI.toFloat() / count)
			val x = cos(angle)
			val y = sin(angle)
			moveTo(0f, 0f)
			cubicTo(1.33f * x - y * spread, 1.33f * y + x * spread, 1.33f * x + y * spread, 1.33f * y - x * spread, 0f, 0f)
		}
	}

	private fun field(count: Int): Array<Flower> {
		val random = Random(661)

		return Array(count * 2) { index ->
			val small = index >= count
			val kind = when {
				small -> Kind.BUTTERCUP
				index % 3 == 0 -> Kind.POPPY
				else -> Kind.DAISY
			}

			val x = (index % count + 0.22f + 0.56f * random.nextFloat()) / count
			val length = if (small) { 0.059f + 0.068f * random.nextFloat() } else { 0.087f + 0.094f * random.nextFloat() }
			val lean = (random.nextFloat() - 0.5f) * 0.26f
			val stalk = GrassBlade(x, length, lean, -0.16f * lean, 0f, random.nextFloat() * 6.2831855f, 0)
			val scale = if (small) { 0.28f } else { 0.81f + 0.27f * random.nextFloat() }

			Flower(stalk, kind, scale, random.nextFloat() * 26f - 13f, 0.42f + random.nextFloat() * 0.34f)
		}
	}

	private enum class Kind { DAISY, POPPY, BUTTERCUP }
	private class Flower(val stalk: GrassBlade, val kind: Kind, val scale: Float, val tilt: Float, val opening: Float)
}
