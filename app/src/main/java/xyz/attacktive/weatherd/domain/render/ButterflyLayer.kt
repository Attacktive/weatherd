package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal class ButterflyLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val wing = Path().apply {
		moveTo(0f, -0.15f)
		cubicTo(0.32f, -0.63f, 1.12f, -1f, 0.98f, -0.38f)
		quadTo(0.91f, -0.02f, 0.54f, 0.1f)
		cubicTo(0.77f, 0.52f, 0.31f, 0.78f, 0f, 0.24f)
		close()
	}

	private val perch = PointF()
	private val veins = Path().apply {
		moveTo(0f, 0f)
		quadTo(0.38f, -0.14f, 0.84f, -0.64f)
		moveTo(0.43f, -0.27f)
		lineTo(0.42f, -0.51f)
		moveTo(0.49f, -0.32f)
		lineTo(0.91f, -0.26f)
		moveTo(0f, 0f)
		lineTo(0.54f, 0.1f)
		moveTo(0.13f, 0.03f)
		lineTo(0.4f, 0.49f)
	}

	private val antennae = Path().apply {
		moveTo(0f, -0.32f)
		quadTo(-0.04f, -0.53f, -0.19f, -0.63f)
		moveTo(0f, -0.32f)
		quadTo(0.04f, -0.53f, 0.19f, -0.63f)
	}

	private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = 0xFF76583E.toInt()
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}

	fun draw(canvas: Canvas, width: Float, height: Float, seconds: Float, season: TreeSeason, grass: GrassLayer?, flowers: MeadowFlowerTargets? = null) {
		val autumn = season == TreeSeason.AUTUMN
		val slotSeconds = if (autumn) { AUTUMN_SLOT_SECONDS } else { SLOT_SECONDS }
		val local = seconds % slotSeconds
		if (local >= CROSSING_SECONDS) {
			return
		}

		val slot = (seconds / slotSeconds).toInt()
		val progress = local / CROSSING_SECONDS
		val direction = if (slot % 2 == 0) {
			1f
		} else {
			-1f
		}

		val radius = min(width, height) * 0.014f
		val approach = landingProgress(grass, flowers, slot, local, seconds)

		val count = if (autumn) { 1 } else { 1 + slot % 2 }
		for (index in 0 until count) {
			val phase = local + index * 2.1f + (slot % 7)
			val along = progress * 1.25f - 0.1f - index * 0.045f + 0.016f * sin(phase * 1.8f)
			val x = if (direction > 0f) {
				width * along
			} else {
				width * (1f - along)
			}

			val y = height * (0.71f + index * 0.065f + 0.045f * sin(phase * 0.87f)) + radius * sin(phase * 3.2f)
			val landing = if (index == 0) {
				approach
			} else {
				0f
			}

			val flying = 1f - landing
			val size = radius * (1f + 1.3f * landing)
			val flutter = 0.18f + 0.82f * abs(sin(local * (13f + index) + index))
			val spread = flying * flutter + landing * (0.8f + 0.17f * sin(local * 2f))
			canvas.save()

			canvas.translate(x * flying + perch.x * landing, y * flying + (perch.y - size * 0.46f) * landing)
			canvas.rotate(direction * (50f + 16f * sin(phase * 1.7f)) * flying)
			canvas.scale(size, size)
			drawButterfly(canvas, spread, landing, golden = (slot + index) % 3 == 0)
			canvas.restore()
		}
	}

	private fun drawButterfly(canvas: Canvas, spread: Float, landing: Float, golden: Boolean) {
		val color = if (golden) {
			0xFFE0AC69.toInt()
		} else {
			0xFFE5D3A4.toInt()
		}

		canvas.save()
		canvas.scale(spread, 1f)
		drawWing(canvas, color, landing)
		canvas.scale(-1f, 1f)
		drawWing(canvas, color, landing)
		canvas.restore()

		paint.color = 0xFF70523C.toInt()
		canvas.drawOval(-0.085f, -0.36f, 0.085f, 0.46f, paint)
		if (landing > 0f) {
			canvas.drawCircle(0f, -0.32f, 0.096f, paint)
			canvas.drawPath(antennae, ink)
		}
	}

	private fun landingProgress(grass: GrassLayer?, flowers: MeadowFlowerTargets?, slot: Int, local: Float, seconds: Float): Float {
		val elapsed = min(local, CROSSING_SECONDS - local)
		if (elapsed <= 3f) {
			return 0f
		}

		if (slot % 3 == 2) {
			if (flowers == null || flowers.count == 0) {
				return 0f
			}

			val index = (slot / 3).mod(flowers.count)
			perch.set(flowers.x(index), flowers.y(index))
		} else if (grass == null || !grass.butterflyPerch(seconds, perch)) {
			return 0f
		}

		val t = min(1f, (elapsed - 3f) / 3f)

		return t * t * (3f - 2f * t)
	}

	private fun drawWing(canvas: Canvas, color: Int, landing: Float) {
		paint.color = color
		canvas.drawPath(wing, paint)
		if (landing > 0f) {
			ink.alpha = (190f * landing).toInt()
			ink.strokeWidth = 0.035f
			canvas.drawPath(wing, ink)
			ink.strokeWidth = 0.025f
			canvas.drawPath(veins, ink)
			paint.color = 0xFFF5E4B8.toInt()
			paint.alpha = ink.alpha
			canvas.drawCircle(0.9f, -0.43f, 0.039f, paint)
			canvas.drawCircle(0.82f, -0.32f, 0.035f, paint)
			canvas.drawCircle(0.51f, 0.31f, 0.064f, paint)
		}

		paint.color = 0xFF967148.toInt()
		canvas.drawOval(0.7f, -0.57f, 0.85f, -0.42f, paint)
	}

	private companion object {
		const val SLOT_SECONDS = 25f
		const val AUTUMN_SLOT_SECONDS = 75f
		const val CROSSING_SECONDS = 16f
	}
}
