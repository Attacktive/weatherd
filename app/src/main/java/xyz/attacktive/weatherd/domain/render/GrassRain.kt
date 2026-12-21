package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.createBitmap

private const val ANCHOR_COUNT = 32
private const val WET_SECONDS = 2.8f

internal class GrassRain(blades: Array<GrassBlade>) {
	private val anchors = arrayOfNulls<GrassBlade>(ANCHOR_COUNT)
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val bounds = RectF()

	init {
		// Choose in world space, not clip space, so scrolling never moves water to another blade.
		for (blade in blades) {
			val index = (blade.position * ANCHOR_COUNT).toInt()
			if (blade.length > (anchors[index]?.length ?: 0f)) {
				anchors[index] = blade
			}
		}
	}

	fun draw(canvas: Canvas, frame: GrassFrame, count: Int, timeSeconds: Float) {
		val cycle = 3.5f + 96f / count
		paint.colorFilter = frame.filter
		for (index in anchors.indices) {
			val blade = anchors[index] ?: continue
			val age = ((timeSeconds % cycle + cycle) / cycle + blade.position * 17f) % 1f * cycle
			if (age >= WET_SECONDS) {
				continue
			}

			val x = frame.rootX(blade)
			val length = blade.length * frame.scaledHeight
			val slide = ((age - 1.1f) / 1.7f).coerceAtLeast(0f)
			val radius = frame.span * (0.00455f + 0.0052f * blade.length) * minOf(1f, age * 2f)
			val releases = index % 5 == 0
			val fall = if (releases) {
				(age - 2.45f).coerceAtLeast(0f)
			} else {
				0f
			}

			val t = if (releases) {
				0.98f
			} else {
				val start = 0.68f + 0.26f * (blade.position * 53f % 1f)

				start - 0.48f * slide * slide
			}

			val u = 1f - t
			val sampleTime = frame.poseTime(timeSeconds - fall)
			blade.withCurve(frame, x, length, sampleTime) { midX, midY, tipX, tipY ->
				val centerX = u * u * x + 2f * u * t * midX + t * t * tipX
				val centerY = u * u * frame.rootY + 2f * u * t * midY + t * t * tipY + fall * fall * frame.height
				val vertical = radius * (1.08f + 0.45f * slide)
				bounds.set(centerX - radius, centerY - vertical, centerX + radius, centerY + vertical)
				paint.alpha = (minOf(1f, (WET_SECONDS - age) * 4f) * 255).toInt()
				canvas.drawBitmap(drop, null, bounds, paint)
			}
		}
	}

	private companion object {
		val drop = createBitmap(32, 40).also { bitmap ->
			val canvas = Canvas(bitmap)
			val body = Path().apply {
				moveTo(14f, 1f)
				cubicTo(24f, 1f, 32f, 15f, 31f, 25f)
				cubicTo(29f, 43f, 3f, 44f, 1f, 24f)
				cubicTo(0f, 14f, 7f, 2f, 14f, 1f)
			}

			val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
			val colors = intArrayOf(0xECF4FBFF.toInt(), 0x45578D91, 0x50082224, 0x82DDEDB7.toInt(), 0xD0061C25.toInt())
			highlight.shader = LinearGradient(8f, 1f, 24f, 39f, colors, null, Shader.TileMode.CLAMP)
			canvas.drawPath(body, highlight)
			highlight.shader = null
			highlight.color = Color.WHITE
			canvas.drawOval(5f, 4f, 24f, 16f, highlight)
			highlight.color = 0xA4F4FFD5.toInt()
			canvas.drawOval(14f, 27f, 25f, 33f, highlight)
		}
	}
}
