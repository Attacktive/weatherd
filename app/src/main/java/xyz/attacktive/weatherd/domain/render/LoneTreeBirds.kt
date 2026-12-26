package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.BirdFlockSize

internal data class BirdPerch(
	val branchX: Int,
	val branchY: Int,
	val footX: Float,
	val footY: Float
)

/** Well-separated branch anchor points shared across all four 470 × 345 Lone tree crowns. */
internal val loneTreeBirdPerches = listOf(
	BirdPerch(branchX = 174, branchY = 250, footX = 174f, footY = 247.3f),
	BirdPerch(branchX = 314, branchY = 250, footX = 314f, footY = 248.2f),
	BirdPerch(branchX = 282, branchY = 268, footX = 282f, footY = 264.6f),
	BirdPerch(branchX = 170, branchY = 220, footX = 170f, footY = 218.0f),
	BirdPerch(branchX = 270, branchY = 198, footX = 270f, footY = 195.6f)
)

internal val swingBirdPerches = loneTreeBirdPerches.map { perch ->
	when (perch.branchX) {
		174 -> perch.copy(branchX = 154, footX = 154f)
		170 -> perch.copy(branchX = 151, footX = 151f)
		else -> perch
	}
}

internal const val LONE_TREE_BIRD_SLOT_SECONDS = 48f

private const val OFFSCREEN_MARGIN = 28f
internal const val DEFAULT_LONE_TREE_BIRD_LEFT_EDGE = -485f - OFFSCREEN_MARGIN
internal const val DEFAULT_LONE_TREE_BIRD_RIGHT_EDGE = 470f + 485f + OFFSCREEN_MARGIN

/** Fair-weather daylight gate matching sky birds while also grounding tree-local visits during dry thunder. */
internal fun showsLoneTreeBirds(params: SceneParams) = showsBirds(params) && !params.thunder

private const val MAX_VISITORS = 3
private const val RADIANS_TO_DEGREES = (180.0 / PI).toFloat()

private val bodyPlumages = intArrayOf(0xFF5D4A3D.toInt(), 0xFF47505A.toInt(), 0xFF5A4942.toInt())
private val breastPlumages = intArrayOf(0xFFA69482.toInt(), 0xFFB7B3AA.toInt(), 0xFFAA7355.toInt())
private val wingPlumages = intArrayOf(0xFF3E3128.toInt(), 0xFF2D343B.toInt(), 0xFF3B2F2A.toInt())
private const val BEAK_COLOR = 0xFFC99B58.toInt()
private const val LEG_COLOR = 0xFF3A2F28.toInt()

/** Pure-JVM deterministic scheduler and flight/perch kinematics for Lone tree songbirds. */
internal class LoneTreeBirds {
	val visitors = Array(MAX_VISITORS) { Visitor() }

	fun update(
		params: SceneParams,
		timeSeconds: Float,
		leftEdge: Float = DEFAULT_LONE_TREE_BIRD_LEFT_EDGE,
		rightEdge: Float = DEFAULT_LONE_TREE_BIRD_RIGHT_EDGE,
		extended: Boolean = params.woodenSwingEnabled,
		bend: TreeBend? = null
	) {
		for (visitor in visitors) {
			visitor.clear()
		}

		if (!canUpdate(params, timeSeconds)) {
			return
		}

		val slot = floor(timeSeconds.toDouble() / LONE_TREE_BIRD_SLOT_SECONDS).toInt()
		val slotLocal = (timeSeconds.toDouble() - slot * LONE_TREE_BIRD_SLOT_SECONDS).toFloat()
		val slotSeed = mixSeed(slot * 7919 + 558)
		if (isQuietSlot(slot, slotSeed)) {
			return
		}

		val safeLeft = normalizeLeftEdge(leftEdge)
		val safeRight = normalizeRightEdge(rightEdge)
		val count = visitorCountFor(params.birdFlockSize, slotSeed)
		val baseStart = 4.0f + ((slotSeed ushr 6) and 15) * 0.35f
		val perches = if (extended) { swingBirdPerches } else { loneTreeBirdPerches }
		val firstPerch = (slotSeed ushr 10) % loneTreeBirdPerches.size
		val perchStep = 1 + ((slotSeed ushr 14) % (loneTreeBirdPerches.size - 1))

		for (index in 0 until count) {
			val perchIndex = (firstPerch + index * perchStep) % loneTreeBirdPerches.size
			val birdSeed = mixSeed(slotSeed xor ((index + 1) * 73_244_475))
			val start = baseStart + index * 2.2f
			val willPerch = shouldPerch(slot, index, birdSeed)
			visitors[index].update(slotLocal - start, perchIndex, perches[perchIndex], willPerch, birdSeed, safeLeft, safeRight, bend)
		}
	}

	private fun canUpdate(params: SceneParams, timeSeconds: Float) =
		showsLoneTreeBirds(params) && timeSeconds.isFinite() && timeSeconds >= 0f

	private fun normalizeLeftEdge(edge: Float) =
		if (edge.isFinite()) { minOf(edge, -OFFSCREEN_MARGIN) } else { DEFAULT_LONE_TREE_BIRD_LEFT_EDGE }

	private fun normalizeRightEdge(edge: Float) =
		if (edge.isFinite()) { maxOf(edge, 470f + OFFSCREEN_MARGIN) } else { DEFAULT_LONE_TREE_BIRD_RIGHT_EDGE }

	private fun isQuietSlot(slot: Int, slotSeed: Int) = slot > 0 && (slotSeed and 7) == 0

	private fun shouldPerch(slot: Int, index: Int, birdSeed: Int) = (slot == 0 && index == 0) || (birdSeed and 3) != 0

	private fun visitorCountFor(flockSize: BirdFlockSize, seed: Int) = when (flockSize) {
		BirdFlockSize.OFF -> 0
		BirdFlockSize.SMALL -> if ((seed ushr 3) % 3 == 0) { 2 } else { 1 }
		BirdFlockSize.MEDIUM -> if ((seed ushr 3) % 2 == 0) { 2 } else { 1 }
		BirdFlockSize.LARGE -> if ((seed ushr 3) % 2 == 0) { 3 } else { 2 }
	}

	private fun mixSeed(value: Int): Int {
		var mixed = value * -1_640_531_527
		mixed = (mixed xor (mixed ushr 13)) * 1_274_126_177
		mixed = mixed xor (mixed ushr 16)

		return mixed and 0x7FFFFFFF
	}

	class Visitor {
		var opacity = 0f
		var x = 0f
		var y = 0f
		var facing = 1f
		var scale = 1f
		var pitchDegrees = 0f
		var wingFlap = 0f
		var tailBobDegrees = 0f
		var headTilt = 0f
		var plumage = 0
		var perched = false
		var perchIndex = -1

		fun clear() {
			opacity = 0f
			perched = false
			perchIndex = -1
		}

		fun update(age: Float, targetPerchIndex: Int, perch: BirdPerch, willPerch: Boolean, seed: Int, leftEdge: Float, rightEdge: Float, bend: TreeBend?) {
			if (age < 0f) {
				return
			}

			facing = if (((seed ushr 26) and 1) == 0) { 1f } else { -1f }
			plumage = (seed ushr 2) % bodyPlumages.size
			scale = 0.92f + ((seed ushr 4) and 15) * 0.01f
			val phase = ((seed ushr 8) and 255) * 0.0245f

			if (!willPerch) {
				updateFlyPast(age, phase, seed, leftEdge, rightEdge)

				return
			}

			val startX = if (facing > 0f) { leftEdge } else { rightEdge }
			val endX = if (facing > 0f) { rightEdge } else { leftEdge }
			val approachSpeed = 160f + ((seed ushr 16) and 7) * 5f
			val approachDuration = (abs(perch.footX - startX) / approachSpeed).coerceIn(3.4f, 8.5f)
			val perchDuration = 6.5f + ((seed ushr 19) and 15) * 0.30f
			val departSpeed = 170f + ((seed ushr 23) and 7) * 5f
			val departDuration = (abs(endX - perch.footX) / departSpeed).coerceIn(3.2f, 8.5f)

			when {
				age < approachDuration -> updateApproach(age, approachDuration, perch, startX, phase, seed)
				age < approachDuration + perchDuration -> updatePerched(age - approachDuration, targetPerchIndex, perch, phase)
				age < approachDuration + perchDuration + departDuration -> updateDeparture(age - approachDuration - perchDuration, departDuration, perch, endX, phase, seed)
			}

			followBranch(perch, bend, age - approachDuration, perchDuration)
		}

		// Keep flight timing independent of moving branches and blend into contact at landing and takeoff.
		private fun followBranch(perch: BirdPerch, bend: TreeBend?, perchAge: Float, perchDuration: Float) {
			if (bend == null || opacity <= 0f) {
				return
			}

			val airborne = maxOf(0f, -perchAge, perchAge - perchDuration)
			val follow = (1f - airborne * 2f).coerceAtLeast(0f)
			if (follow > 0f) {
				x += (bend.artworkX(perch.footX, perch.footY) - perch.footX) * follow * follow * (3f - 2f * follow)
			}
		}

		private fun updateApproach(age: Float, duration: Float, perch: BirdPerch, startX: Float, phase: Float, seed: Int) {
			val raw = (age / duration).coerceIn(0f, 1f)
			val u = 1f - (1f - raw).pow(1.45f)
			val startY = perch.footY - 125f - ((seed ushr 12) and 15) * 5.5f
			val p1x = startX + (perch.footX - startX) * 0.34f
			val p1y = startY + (perch.footY - startY) * 0.62f
			val p2x = perch.footX - facing * 55f
			val p2y = perch.footY + 14f

			x = cubic(startX, p1x, p2x, perch.footX, u)
			y = cubic(startY, p1y, p2y, perch.footY, u)
			val dx = cubicDerivative(startX, p1x, p2x, perch.footX, u)
			val dy = cubicDerivative(startY, p1y, p2y, perch.footY, u)
			val rawPitch = atan2(dy, dx * facing) * RADIANS_TO_DEGREES
			val pitchFade = if (raw > 0.85f) { 1f - (raw - 0.85f) / 0.15f } else { 1f }
			pitchDegrees = rawPitch.coerceIn(-38f, 32f) * pitchFade

			val cruiseFlap = sin(age * 16.5f + phase)
			val flare = ((raw - 0.72f) / 0.24f).coerceIn(0f, 1f)
			wingFlap = cruiseFlap * (1f - flare) + 0.85f * flare
			perched = false
			perchIndex = -1
			opacity = 1f
		}

		private fun updatePerched(perchAge: Float, targetPerchIndex: Int, perch: BirdPerch, phase: Float) {
			x = perch.footX
			y = perch.footY
			perchIndex = targetPerchIndex
			perched = true
			pitchDegrees = 0f
			wingFlap = 0f
			tailBobDegrees = sin(perchAge * 2.3f + phase) * 3.5f
			val lookWave = sin(perchAge * 0.95f + phase * 1.3f)
			headTilt = if (lookWave > 0.35f) { ((lookWave - 0.35f) / 0.65f).coerceIn(0f, 1f) } else { 0f }
			opacity = 1f
		}

		private fun updateDeparture(age: Float, duration: Float, perch: BirdPerch, endX: Float, phase: Float, seed: Int) {
			val raw = (age / duration).coerceIn(0f, 1f)
			val u = raw.pow(1.35f)
			val endY = perch.footY - 140f - ((seed ushr 14) and 15) * 6f
			val p1x = perch.footX + facing * 42f
			val p1y = perch.footY - 22f
			val p2x = perch.footX + (endX - perch.footX) * 0.66f
			val p2y = perch.footY + (endY - perch.footY) * 0.80f

			x = cubic(perch.footX, p1x, p2x, endX, u)
			y = cubic(perch.footY, p1y, p2y, endY, u)
			val dx = cubicDerivative(perch.footX, p1x, p2x, endX, u)
			val dy = cubicDerivative(perch.footY, p1y, p2y, endY, u)
			val rawPitch = atan2(dy, dx * facing) * RADIANS_TO_DEGREES
			val pitchBlend = (raw / 0.12f).coerceIn(0f, 1f)
			pitchDegrees = rawPitch.coerceIn(-40f, 30f) * pitchBlend
			wingFlap = sin(age * 20.5f + phase)
			perched = false
			perchIndex = -1
			opacity = 1f
		}

		private fun updateFlyPast(age: Float, phase: Float, seed: Int, leftEdge: Float, rightEdge: Float) {
			val startX = if (facing > 0f) { leftEdge } else { rightEdge }
			val endX = if (facing > 0f) { rightEdge } else { leftEdge }
			val speed = 195f + ((seed ushr 16) and 7) * 6f
			val duration = (abs(endX - startX) / speed).coerceIn(4.8f, 14.0f)
			if (age >= duration) {
				return
			}

			val raw = (age / duration).coerceIn(0f, 1f)
			val startY = 30f + ((seed ushr 12) and 15) * 6.5f
			val endY = 20f + ((seed ushr 18) and 15) * 6f
			val dipY = maxOf(startY, endY) + 34f
			val p1x = startX + (endX - startX) * 0.34f
			val p2x = startX + (endX - startX) * 0.66f

			x = cubic(startX, p1x, p2x, endX, raw)
			y = cubic(startY, dipY, dipY - 14f, endY, raw)
			val dx = cubicDerivative(startX, p1x, p2x, endX, raw)
			val dy = cubicDerivative(startY, dipY, dipY - 14f, endY, raw)
			pitchDegrees = (atan2(dy, dx * facing) * RADIANS_TO_DEGREES).coerceIn(-35f, 35f)
			wingFlap = sin(age * 15.5f + phase)
			perched = false
			perchIndex = -1
			opacity = 1f
		}

		private fun cubic(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
			val u = 1f - t

			return u * u * u * p0 + 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t * p3
		}

		private fun cubicDerivative(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
			val u = 1f - t

			return 3f * u * u * (p1 - p0) + 6f * u * t * (p2 - p1) + 3f * t * t * (p3 - p2)
		}
	}
}

internal class LoneTreeBirdLayer {
	private val birds = LoneTreeBirds()
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}
	private val tailPath = Path()
	private val wingPath = Path()
	private val beakPath = Path()
	private val torsoRect = RectF()

	fun draw(canvas: Canvas, sceneWidth: Float, crown: RectF, params: SceneParams, timeSeconds: Float, colorFilter: ColorFilter?, extended: Boolean, bend: TreeBend?) {
		if (!showsLoneTreeBirds(params) || sceneWidth <= 0f || crown.width() <= 0f) {
			return
		}

		val scale = crown.width() / 470f
		val leftEdge = minOf(-crown.left / scale, 0f) - OFFSCREEN_MARGIN
		val rightEdge = maxOf((sceneWidth - crown.left) / scale, 470f) + OFFSCREEN_MARGIN
		birds.update(params, timeSeconds, leftEdge, rightEdge, extended, bend)
		fillPaint.colorFilter = colorFilter
		strokePaint.colorFilter = colorFilter
		for (visitor in birds.visitors) {
			if (visitor.opacity <= 0f) {
				continue
			}

			val alpha = (visitor.opacity * 245f).roundToInt().coerceIn(0, 255)
			canvas.withSave {
				translate(crown.left + visitor.x * scale, crown.top + visitor.y * scale)
				scale(scale * visitor.facing * visitor.scale, scale * visitor.scale)
				if (visitor.perched) {
					drawPerched(this, visitor, alpha)
				} else {
					drawFlying(this, visitor, alpha)
				}
			}
		}
	}

	private fun drawPerched(canvas: Canvas, visitor: LoneTreeBirds.Visitor, alpha: Int) {
		val bodyColor = bodyPlumages[visitor.plumage]
		val breastColor = breastPlumages[visitor.plumage]
		val wingColor = wingPlumages[visitor.plumage]

		setStroke(LEG_COLOR, alpha, 0.85f)
		canvas.drawLine(-0.6f, 0f, -1.1f, -2.8f, strokePaint)
		canvas.drawLine(1.0f, 0f, 0.7f, -2.7f, strokePaint)

		canvas.withRotation(visitor.tailBobDegrees, -3.2f, -3.7f) {
			tailPath.rewind()
			tailPath.moveTo(-2.6f, -4.4f)
			tailPath.lineTo(-9.2f, -1.5f)
			tailPath.lineTo(-8.6f, -0.3f)
			tailPath.lineTo(-2.4f, -2.8f)
			tailPath.close()
			setFill(wingColor, alpha)
			drawPath(tailPath, fillPaint)
		}

		canvas.withRotation(-18f, 0f, -5.0f) {
			torsoRect.set(-4.6f, -7.8f, 4.4f, -2.2f)
			setFill(bodyColor, alpha)
			drawOval(torsoRect, fillPaint)
			torsoRect.set(-1.4f, -6.8f, 4.1f, -2.5f)
			setFill(breastColor, alpha)
			drawOval(torsoRect, fillPaint)

			wingPath.rewind()
			wingPath.moveTo(-3.8f, -5.8f)
			wingPath.quadTo(-0.4f, -6.9f, 1.8f, -5.6f)
			wingPath.quadTo(-0.8f, -3.4f, -3.6f, -4.4f)
			wingPath.close()
			setFill(wingColor, alpha)
			drawPath(wingPath, fillPaint)
		}

		val headLift = visitor.headTilt * 0.45f
		setFill(bodyColor, alpha)
		canvas.drawCircle(3.6f, -7.9f - headLift, 2.35f, fillPaint)

		beakPath.rewind()
		beakPath.moveTo(5.6f, -8.3f - headLift)
		beakPath.lineTo(8.0f, -7.7f - headLift * 1.4f)
		beakPath.lineTo(5.5f, -7.1f - headLift)
		beakPath.close()
		setFill(BEAK_COLOR, alpha)
		canvas.drawPath(beakPath, fillPaint)
	}

	private fun drawFlying(canvas: Canvas, visitor: LoneTreeBirds.Visitor, alpha: Int) {
		val bodyColor = bodyPlumages[visitor.plumage]
		val breastColor = breastPlumages[visitor.plumage]
		val wingColor = wingPlumages[visitor.plumage]

		canvas.translate(0f, -5.0f)
		canvas.rotate(visitor.pitchDegrees)

		val farLift = visitor.wingFlap * 8.2f
		wingPath.rewind()
		wingPath.moveTo(-1.0f, -0.6f)
		wingPath.quadTo(1.2f, -2.2f - farLift * 0.65f, 2.8f, -1.5f - farLift)
		wingPath.quadTo(0.2f, -1.2f - farLift * 0.4f, -2.8f, -0.4f)
		wingPath.close()
		setFill(wingColor, alpha)
		canvas.drawPath(wingPath, fillPaint)

		tailPath.rewind()
		tailPath.moveTo(-4.4f, -0.4f)
		tailPath.lineTo(-10.0f, -2.1f)
		tailPath.lineTo(-9.5f, 1.3f)
		tailPath.lineTo(-4.4f, 0.8f)
		tailPath.close()
		canvas.drawPath(tailPath, fillPaint)

		torsoRect.set(-5.0f, -2.1f, 4.6f, 2.0f)
		setFill(bodyColor, alpha)
		canvas.drawOval(torsoRect, fillPaint)
		torsoRect.set(-1.8f, -0.6f, 4.1f, 1.8f)
		setFill(breastColor, alpha)
		canvas.drawOval(torsoRect, fillPaint)
		setFill(bodyColor, alpha)
		canvas.drawCircle(4.8f, -0.8f, 1.95f, fillPaint)

		beakPath.rewind()
		beakPath.moveTo(6.4f, -1.2f)
		beakPath.lineTo(8.4f, -0.7f)
		beakPath.lineTo(6.4f, -0.2f)
		beakPath.close()
		setFill(BEAK_COLOR, alpha)
		canvas.drawPath(beakPath, fillPaint)

		val nearLift = visitor.wingFlap * 9.5f
		wingPath.rewind()
		wingPath.moveTo(1.6f, 0.1f)
		wingPath.quadTo(-1.0f, -1.4f - nearLift * 0.72f, -4.4f, -0.8f - nearLift)
		wingPath.quadTo(-3.4f, 0.6f - nearLift * 0.35f, -1.8f, 0.9f)
		wingPath.close()
		setFill(wingColor, alpha)
		canvas.drawPath(wingPath, fillPaint)
	}

	private fun setFill(color: Int, alpha: Int) {
		fillPaint.color = color
		fillPaint.alpha = alpha
	}

	private fun setStroke(color: Int, alpha: Int, width: Float) {
		strokePaint.color = color
		strokePaint.alpha = alpha
		strokePaint.strokeWidth = width
	}
}
