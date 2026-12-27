package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal const val BENCH_CENTER_X = 674f
internal const val BENCH_SEAT_Y = 1814f
internal const val BENCH_GROUND_Y = 1830f

internal fun loneTreeBenchVisible(params: SceneParams) =
	params.woodenBenchEnabled && params.backdropScene == BackdropScene.LONE_TREE && params.treeSeason == TreeSeason.SUMMER

internal class LoneTreeBenchLayer {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

	fun draw(canvas: Canvas, height: Float, meadow: RectF, params: SceneParams, lighting: ColorFilter?) {
		if (!loneTreeBenchVisible(params) || height <= 0f || meadow.width() <= 0f) {
			return
		}

		val scale = height / 2560f
		val split = groundSplit(meadow)
		val extension = height * params.sceneryVerticalOffset.coerceAtLeast(0f) / (height - split)
		val ground = BENCH_GROUND_Y * scale
		val y = ground + (ground - split).coerceAtLeast(0f) * extension
		val save = canvas.save()
		canvas.translate(meadow.left + BENCH_CENTER_X * meadow.width() / 1440f, y)
		canvas.scale(meadow.width() / 1440f, scale)
		paint.colorFilter = lighting
		paint.color = 0x55372F21
		canvas.drawOval(-29f, -2f, 29f, 3f, paint)
		paint.color = 0xFF493424.toInt()
		paint.strokeWidth = 2.5f
		canvas.drawLine(-20f, -17f, -23f, 0f, paint)
		canvas.drawLine(-17f, -17f, -14f, 0f, paint)
		canvas.drawLine(17f, -17f, 14f, 0f, paint)
		canvas.drawLine(20f, -17f, 23f, 0f, paint)
		canvas.drawRect(-22f, -29f, -20f, -14f, paint)
		canvas.drawRect(20f, -29f, 22f, -14f, paint)
		paint.color = 0xFF705037.toInt()
		canvas.drawRect(-24f, -28f, 24f, -24f, paint)
		canvas.drawRect(-24f, -23f, 24f, -19f, paint)
		canvas.drawRect(-25f, -17f, 25f, -13f, paint)
		paint.color = 0xFFAD8054.toInt()
		canvas.drawRect(-23f, -28f, 23f, -27f, paint)
		canvas.drawRect(-23f, -23f, 23f, -22f, paint)
		canvas.drawRect(-24f, -17f, 24f, -16f, paint)
		canvas.restoreToCount(save)
	}
}
