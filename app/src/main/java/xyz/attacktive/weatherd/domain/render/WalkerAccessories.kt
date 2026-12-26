package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.sin

internal class WalkerAccessories {
	private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
	private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
		strokeJoin = Paint.Join.ROUND
	}

	private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
	private val path = Path()
	private val lanternGlow = RadialGradient(0f, 0f, 17f, intArrayOf(0xA8FFCF78.toInt(), 0x4AFFB95C, 0x00FFB95C), null, Shader.TileMode.CLAMP)
	private val groundGlow = RadialGradient(0f, 0f, 1f, intArrayOf(0x70FFD18B, 0x35FFC477, 0x00FFC477), null, Shader.TileMode.CLAMP)

	fun prepare(lighting: ColorFilter?) {
		fill.colorFilter = lighting
		stroke.colorFilter = lighting
	}

	fun drawUmbrella(canvas: Canvas, handX: Float, handY: Float, alpha: Float) {
		if (alpha <= 0f) {
			return
		}

		canvas.save()
		canvas.translate(handX - 12f, handY)
		setStroke(0xFF343B42.toInt(), alpha, 1.7f)
		canvas.drawLine(12f, 1f, 0f, -56f, stroke)
		path.rewind()
		path.moveTo(-42f, -44f)
		path.cubicTo(-38f, -54f, -23f, -61f, 0f, -61f)
		path.cubicTo(23f, -61f, 38f, -54f, 42f, -44f)
		path.quadTo(35f, -47f, 28f, -43f)
		path.quadTo(21f, -47f, 14f, -43f)
		path.quadTo(7f, -47f, 0f, -43f)
		path.quadTo(-7f, -47f, -14f, -43f)
		path.quadTo(-21f, -47f, -28f, -43f)
		path.quadTo(-35f, -47f, -42f, -44f)
		path.close()
		setFill(0xFF394B5B.toInt(), alpha)
		canvas.drawPath(path, fill)
		setStroke(0xFF758A99.toInt(), alpha * 0.65f, 0.8f)
		path.rewind()
		path.moveTo(-38f, -47f)
		path.cubicTo(-28f, -55f, -14f, -59f, 0f, -59f)
		path.cubicTo(14f, -59f, 28f, -55f, 38f, -47f)
		canvas.drawPath(path, stroke)
		setStroke(0xFF9AABB3.toInt(), alpha * 0.36f, 0.65f)
		canvas.drawLine(0f, -59f, -14f, -44f, stroke)
		canvas.drawLine(0f, -59f, 14f, -44f, stroke)
		setStroke(0xFF263541.toInt(), alpha * 0.7f, 0.8f)
		canvas.drawLine(0f, -59f, -28f, -44f, stroke)
		canvas.drawLine(0f, -59f, 28f, -44f, stroke)
		setStroke(0xFF343B42.toInt(), alpha, 1.2f)
		canvas.drawLine(0f, -61f, 0f, -63f, stroke)
		canvas.restore()
	}

	fun drawLantern(canvas: Canvas, handX: Float, handY: Float, groundY: Float, alpha: Float) {
		if (alpha <= 0f) {
			return
		}

		canvas.save()
		canvas.translate(handX, groundY)
		canvas.scale(62f, 23f)
		glow.shader = groundGlow
		glow.alpha = (alpha * 255f).toInt()
		canvas.drawCircle(0f, 0f, 1f, glow)
		canvas.restore()

		canvas.save()
		canvas.translate(handX, handY)
		canvas.save()
		canvas.translate(0f, 13f)
		glow.shader = lanternGlow
		glow.alpha = (alpha * 255f).toInt()
		canvas.drawCircle(0f, 0f, 17f, glow)
		canvas.restore()
		setStroke(0xFF483C32.toInt(), alpha, 1.2f)
		path.rewind()
		path.moveTo(-3.5f, 8f)
		path.quadTo(-3.6f, 1f, 0f, 1f)
		path.quadTo(3.6f, 1f, 3.5f, 8f)
		canvas.drawPath(path, stroke)
		setFill(0xFF4F3C2C.toInt(), alpha)
		canvas.drawRoundRect(-4.5f, 7f, 4.5f, 18f, 1f, 1f, fill)
		glow.shader = null
		glow.color = 0xFFFFD084.toInt()
		glow.alpha = (alpha * 255f).toInt()
		canvas.drawRoundRect(-3.1f, 9f, 3.1f, 16f, 1f, 1f, glow)
		glow.color = 0xFFFFEAB7.toInt()
		glow.alpha = (alpha * 220f).toInt()
		canvas.drawOval(-1.1f, 10f, 1.1f, 15.5f, glow)
		setStroke(0xFF72543A.toInt(), alpha, 0.8f)
		canvas.drawLine(0f, 9f, 0f, 16f, stroke)
		canvas.restore()
	}

	fun drawDog(canvas: Canvas, stride: Float, waiting: Float, facingViewer: Boolean, alpha: Float) {
		if (alpha <= 0f) {
			return
		}

		val sit = waiting.coerceIn(0f, 1f)
		val step = sin(stride) * (1f - sit)

		if (facingViewer) {
			drawFrontDog(canvas, step, sit, alpha)
		} else {
			drawSideDog(canvas, step, sit, alpha)
		}
	}

	private fun drawSideDog(canvas: Canvas, step: Float, sit: Float, alpha: Float) {
		val bodyY = -12f + sit * 3f
		setStroke(0xFF40352E.toInt(), alpha, 3.3f)
		canvas.drawLine(-7f, bodyY + 2f, -8f - step * 3f, -1f, stroke)
		canvas.drawLine(6f, bodyY + 2f, 6f + step * 3f, -1f, stroke)
		path.rewind()
		path.moveTo(-11f, bodyY - 1f)
		path.quadTo(-17f, bodyY - 2f, -18f, bodyY - 8f + sit * 3f)
		canvas.drawPath(path, stroke)
		setFill(0xFF594637.toInt(), alpha)
		canvas.drawOval(-12f, bodyY - 7f, 10f, bodyY + 5f, fill)
		setFill(0xFF806149.toInt(), alpha)
		canvas.drawOval(-9f, bodyY - 6f, 5f, bodyY - 1f, fill)
		setStroke(0xFF594637.toInt(), alpha, 3.8f)
		canvas.drawLine(-7f, bodyY + 2f, -7f + step * 3f + sit * 2f, -1f, stroke)
		canvas.drawLine(6f, bodyY + 2f, 6f - step * 3f, -1f, stroke)
		setFill(0xFF594637.toInt(), alpha)
		canvas.drawOval(4f, -23f + sit * 2f, 15f, -12f + sit * 2f, fill)
		path.rewind()
		path.moveTo(6f, -21f + sit * 2f)
		path.lineTo(6f, -26f + sit * 2f)
		path.lineTo(11f, -22f + sit * 2f)
		path.close()
		setFill(0xFF40352E.toInt(), alpha)
		canvas.drawPath(path, fill)
		setFill(0xFFB58B65.toInt(), alpha)
		canvas.drawOval(11f, -18f + sit * 2f, 17f, -14f + sit * 2f, fill)
		setFill(0xFF302822.toInt(), alpha)
		canvas.drawCircle(16f, -17f + sit * 2f, 1f, fill)
	}

	private fun drawFrontDog(canvas: Canvas, step: Float, sit: Float, alpha: Float) {
		val bodyY = -11f + sit * 3f
		setStroke(0xFF40352E.toInt(), alpha, 3f)
		path.rewind()
		path.moveTo(6f, bodyY)
		path.quadTo(13f, bodyY - 1f, 12f, bodyY - 7f)
		canvas.drawPath(path, stroke)
		setFill(0xFF594637.toInt(), alpha)
		canvas.drawOval(-7f, bodyY - 8f, 7f, bodyY + 5f, fill)
		setStroke(0xFF594637.toInt(), alpha, 3.6f)
		canvas.drawLine(-4f, bodyY + 2f, -4f + step * 2f, -1f, stroke)
		canvas.drawLine(4f, bodyY + 2f, 4f - step * 2f, -1f, stroke)
		setFill(0xFFB58B65.toInt(), alpha * 0.85f)
		canvas.drawOval(-3f, bodyY - 5f, 3f, bodyY + 2f, fill)
		setFill(0xFF40352E.toInt(), alpha)
		path.rewind()
		path.moveTo(-6f, -20f + sit * 2f)
		path.lineTo(-7f, -26f + sit * 2f)
		path.lineTo(-1f, -22f + sit * 2f)
		path.lineTo(1f, -22f + sit * 2f)
		path.lineTo(7f, -26f + sit * 2f)
		path.lineTo(6f, -20f + sit * 2f)
		path.close()
		canvas.drawPath(path, fill)
		setFill(0xFF594637.toInt(), alpha)
		canvas.drawOval(-6f, -23f + sit * 2f, 6f, -13f + sit * 2f, fill)
		setFill(0xFFB58B65.toInt(), alpha)
		canvas.drawOval(-3f, -18f + sit * 2f, 3f, -14f + sit * 2f, fill)
		setFill(0xFF302822.toInt(), alpha)
		canvas.drawCircle(0f, -17f + sit * 2f, 1f, fill)
	}

	private fun setFill(color: Int, alpha: Float) {
		fill.color = color
		fill.alpha = (alpha * 255f).toInt()
	}

	private fun setStroke(color: Int, alpha: Float, width: Float) {
		stroke.color = color
		stroke.alpha = (alpha * 255f).toInt()
		stroke.strokeWidth = width
	}
}
