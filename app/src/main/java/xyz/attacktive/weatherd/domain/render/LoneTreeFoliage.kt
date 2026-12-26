package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal data class FoliageOrigin(val x: Int, val y: Int)

/** Points inside leafy clusters shared by the three 470 × 345 crowns. */
internal val loneTreeFoliageOrigins = listOf(
	FoliageOrigin(94, 227),
	FoliageOrigin(117, 245),
	FoliageOrigin(149, 255),
	FoliageOrigin(175, 218),
	FoliageOrigin(196, 247),
	FoliageOrigin(263, 222),
	FoliageOrigin(284, 253),
	FoliageOrigin(321, 224),
	FoliageOrigin(342, 227),
	FoliageOrigin(364, 196),
	FoliageOrigin(388, 208)
)

internal val swingFoliageOrigins = loneTreeFoliageOrigins.map { origin ->
	when (origin.x) {
		94 -> origin.copy(x = 69)
		117 -> origin.copy(x = 91)
		149 -> origin.copy(x = 123)
		175 -> origin.copy(x = 159)
		196 -> origin.copy(x = 192)
		else -> origin
	}
}

private val autumnColors = intArrayOf(0xffbe4220.toInt(), 0xffed9b22.toInt(), 0xffd86619.toInt())

internal class LoneTreeFoliage {
	val flights = arrayOf(Flight(7.7f, 0.12f), Flight(8.9f, 0.37f), Flight(9.4f, 0.64f), Flight(10.3f, 0.89f))

	fun update(season: TreeSeason, timeSeconds: Float, wind: Float, origins: List<FoliageOrigin> = loneTreeFoliageOrigins, motion: LoneTreeMotion? = null) {
		val spacing = when (season) {
			TreeSeason.AUTUMN -> 1f
			TreeSeason.SPRING, TreeSeason.AUTO -> 2.5f
			TreeSeason.SUMMER -> 6f
			TreeSeason.WINTER -> 0f
		}

		for (flight in flights) {
			flight.update(season, timeSeconds, spacing, wind, origins, motion)
		}
	}

	class Flight(private val interval: Float, private val offset: Float) {
		var opacity = 0f
		var x = 0f
		var y = 0f
		var angle = 0f
		var tilt = 0f
		var color = 0
		private var launchTime = Double.NaN
		private var launchWind = 0f
		private var launchX = 0f
		private var launchY = 0f

		fun update(season: TreeSeason, time: Float, spacing: Float, wind: Float, origins: List<FoliageOrigin>, motion: LoneTreeMotion?) {
			opacity = 0f
			if (spacing == 0f) {
				return
			}

			val period = interval * spacing
			val clock = time.toDouble() + offset * period
			val cycle = floor(clock / period)
			val age = (clock - cycle * period).toFloat()
			if (age >= 5f) {
				return
			}

			// Derive every flight from its start, so skipped frames never trigger catch-up bursts.
			val seed = ((cycle.toInt() + (offset * 100f).toInt()) * -1640531527) ushr 1
			val phase = (seed and 255) * 0.0245f
			val progress = age / (4f + (seed ushr 24) / 128f)
			if (progress >= 1f) {
				return
			}

			// Neither a weather refresh nor switching swing artwork should move an airborne leaf.
			val start = (cycle - offset) * period
			if (start != launchTime) {
				val origin = origins[(seed ushr 10) % origins.size]
				launchTime = start
				launchWind = wind
				launchX = origin.x + (motion?.releaseOffset(origin, start.toFloat()) ?: 0f)
				launchY = origin.y.toFloat()
			}

			val flutter = phase + age * 2.7f
			val sway = 13f * (sin(flutter) - sin(phase))
			x = launchX + sway + progress * (launchWind * (155f + 16f * sin(flutter * 0.6f)) + 20f * cos(phase))
			y = launchY + (343f - launchY) * progress + 3f * (cos(phase) - cos(flutter))
			angle = phase * 57f + 38f * sin(flutter) + age * 54f
			tilt = 0.64f + 0.36f * cos(flutter)
			opacity = minOf(1f, progress * 9f, (1f - progress) * 6f)
			color = when (season) {
				TreeSeason.AUTUMN -> autumnColors[seed % autumnColors.size]
				TreeSeason.SUMMER -> 0xff719337.toInt()
				else -> 0xffffb8cc.toInt()
			}
		}
	}
}

internal class LoneTreeFoliageLayer {
	private val foliage = LoneTreeFoliage()
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val leaf = Path().apply {
		moveTo(-6f, 0f)
		quadTo(-1f, -7f, 6f, 0f)
		quadTo(1f, 6f, -6f, 0f)
		close()
	}

	fun draw(canvas: Canvas, crown: RectF, params: SceneParams, timeSeconds: Float, colorFilter: ColorFilter?, extended: Boolean = params.woodenSwingEnabled, motion: LoneTreeMotion? = null) {
		if (params.treeSeason == TreeSeason.WINTER) {
			return
		}

		val wind = LoneTreeWildflowerField.windStrength(params.windFactor, params.windScale)
		val origins = if (extended) { swingFoliageOrigins } else { loneTreeFoliageOrigins }
		foliage.update(params.treeSeason, timeSeconds, wind, origins, motion)
		paint.colorFilter = colorFilter
		val scale = crown.width() / 470f
		for (flight in foliage.flights) {
			if (flight.opacity <= 0f) {
				continue
			}

			paint.color = flight.color
			paint.alpha = (flight.opacity * 225f).toInt()
			val save = canvas.save()
			canvas.translate(crown.left + flight.x * scale, crown.top + flight.y * scale)
			canvas.rotate(flight.angle)
			canvas.scale(scale, scale * flight.tilt)
			if (params.treeSeason == TreeSeason.SPRING || params.treeSeason == TreeSeason.AUTO) {
				canvas.drawOval(-4f, -3f, 4f, 3f, paint)
			} else {
				canvas.drawPath(leaf, paint)
			}

			canvas.restoreToCount(save)
		}
	}
}
