package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/** Prepare once per tree, then reuse the same mesh for its artwork, shadow and attachments. */
internal class TreeBend(private val artworkWidth: Float, private val artworkHeight: Float) {
	private val vertices = FloatArray((ROWS + 1) * STRIDE)
	private var left = 0f
	private var width = 0f
	private var pressure = 0f
	private var flutter = 0f

	fun prepare(bounds: RectF, ground: Float, wind: Float, time: Float, placement: TreePlacement, visibleBottom: Float = bounds.bottom) {
		val visible = ground - bounds.top
		val sustained = smooth((wind - 0.3f) / 0.55f)
		val t = time - placement.center * (0.98f - 0.38f * sustained) - placement.height * 0.3f
		val localPhase = placement.center * 14f + placement.sprite * 1.2f
		sampleGusts(t, placement, localPhase)

		val breeze = 0.024f * sin(t * 1.58f + localPhase) + 0.013f * sin(t * 3.54f + localPhase * 2f)
		val gust = pressure * (1f - 0.33f * sustained) + breeze + if (sustained > 0f) {
			sustained * (0.36f + 0.31f * sin(t * 2.08f + 0.76f * sin(0.94f * t)) + 0.17f * sin(t * 3.8f + placement.center) + 0.12f * sin(t * 5.55f + localPhase))
		} else {
			0f
		}

		val response = 0.085f * wind / (0.7f + wind) + 0.018f * wind
		val amplitude = visible * response * placement.flexibility * if (placement.mirror) { -1f } else { 1f }
		val pinned = bounds.height() / ROWS + 3f
		val inverseHeight = 1f / (visible - pinned).coerceAtLeast(1f)
		val follow = (0.08f * flutter + 0.04f * sustained) * sin(t * (4f + placement.height) + localPhase)
		val branchStrength = amplitude * (0.075f + 0.7f * flutter + 0.32f * sustained)
		val branchPhase = t * (4.2f + 0.55f * placement.sprite) + localPhase
		left = bounds.left
		width = bounds.width()
		for (row in 0..ROWS) {
			val y = if (row == ROWS && visibleBottom > bounds.bottom) {
				visibleBottom
			} else {
				bounds.top + bounds.height() * row / ROWS
			}

			// Pin an entire mesh interval above the viewport edge, not the cropped sprite bottom.
			val h = ((ground - y - pinned) * inverseHeight).coerceIn(0f, 1f)
			val trunk = amplitude * h * h * (gust + follow * h)
			val branches = branchStrength * h * (1f - h)
			val phase = branchPhase - h * 10f
			val offset = row * STRIDE
			vertices[offset] = bounds.left + trunk + branches * sin(phase)
			vertices[offset + 1] = y
			vertices[offset + 2] = bounds.centerX() + trunk
			vertices[offset + 3] = y
			vertices[offset + 4] = bounds.right + trunk + branches * sin(phase * 0.83f + 1.4f)
			vertices[offset + 5] = y
		}
	}

	fun draw(canvas: Canvas, bitmap: Bitmap, paint: Paint) = canvas.drawBitmapMesh(bitmap, 2, ROWS, vertices, 0, null, 0, paint)

	// Sample neighboring events from the scene clock so seeking, freezing and resuming never need integration state.
	private fun sampleGusts(time: Float, placement: TreePlacement, localPhase: Float) {
		pressure = 0f
		flutter = 0f
		val previous = floor((time - 0.95f) / GUST_INTERVAL).toInt()
		for (slot in previous..previous + 1) {
			val age = time - 0.95f - slot * GUST_INTERVAL - 1.08f * sin(slot * 2.42f + 0.12f)
			if (age < -1.35f || age > 3f) {
				continue
			}

			val strength = 0.98f + 0.34f * sin(slot * 1.73f + 1.36f)
			val exposure = 1f + 0.16f * sin(localPhase + slot * 2.1f)
			if (age < 0f) {
				val rise = 1.08f + 0.27f * sin(slot * 1.34f + placement.center)
				val push = strength * smooth(1f + age / rise)
				pressure += exposure * push
				flutter += push
				continue
			}

			val recovery = 1.03f + placement.height * 0.6f + 0.3f * sin(localPhase + slot * 2.87f)
			val recoil = (age - recovery * 0.65f) / (0.87f + 0.37f * placement.height)
			pressure += strength * exposure * (smooth(1f - age / recovery) - 0.16f * smooth(1f - abs(recoil - 0.5f) * 2f))
			flutter += strength * smooth(1f - age / (recovery + 1.2f))
		}
	}

	private fun smooth(value: Float): Float {
		val t = value.coerceIn(0f, 1f)

		return t * t * (3f - 2f * t)
	}

	/** Match Android's top-left to bottom-right triangle split when mapping decoration anchors. */
	fun artworkX(x: Float, y: Float): Float {
		val u = 2f * x / artworkWidth
		val v = ROWS * y / artworkHeight
		val column = u.toInt()
		val row = v.toInt()
		val dx = u - column
		val dy = v - row
		val start = row * STRIDE + column * 2
		val a = vertices[start]
		val c = vertices[start + STRIDE + 2]
		val position = if (dx > dy) {
			a * (1f - dx) + vertices[start + 2] * (dx - dy) + c * dy
		} else {
			a * (1f - dy) + vertices[start + STRIDE] * (dy - dx) + c * dx
		}

		return (position - left) * artworkWidth / width
	}

	private companion object {
		const val GUST_INTERVAL = 5.8f
		const val ROWS = TREE_MESH_ROWS
		const val STRIDE = 6
	}
}

internal const val TREE_MESH_ROWS = 16
