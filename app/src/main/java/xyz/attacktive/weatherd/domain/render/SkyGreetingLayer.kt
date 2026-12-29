package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.normalizeSkyGreetingVerticalPosition

internal class SkyGreetingLayer {
	private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 243, 207) }
	private val sidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(202, 143, 76) }
	private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 222, 157) }
	private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = Color.rgb(165, 113, 67)
		style = Paint.Style.STROKE
	}

	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = Color.rgb(43, 40, 76)
		textAlign = Paint.Align.CENTER
		typeface = Typeface.create("sans-serif", Typeface.BOLD)
	}

	private val path = Path()
	private val metrics = Paint.FontMetrics()
	private var cachedText = ""
	private var letters = CharArray(0)
	private var wordBreak = -1
	private var rows = 1
	private var size = 0f
	var top = 0f
		private set
	val bottom get() = top + size * (1.4f + (rows - 1) * 1.2f)
	private var leavesRoomForNotice = false
	private var activeLabelTop = Float.POSITIVE_INFINITY
	private var activeLabelBottom = Float.NEGATIVE_INFINITY
	private var activeNoticeHeight = 0f
	private var activeNoticeLabelMargin = 0f

	fun setNoticeClearance(height: Float, labelMargin: Float) {
		activeNoticeHeight = height
		activeNoticeLabelMargin = labelMargin
	}

	fun layout(width: Float, height: Float, params: SceneParams, labelTop: Float, labelBottom: Float, sceneWidth: Float): Boolean {
		val greeting = params.skyGreeting ?: return false
		if (cachedText != greeting.text) {
			cachedText = greeting.text
			letters = greeting.text.toCharArray()
			wordBreak = greeting.text.indexOf(' ')
		}

		val lift = height * params.sceneryVerticalOffset
		val skyline = when (params.backdropScene) {
			BackdropScene.ROLLING_HILLS -> height / 3f
			// The first 36 rows of the 697 × 430 artwork are transparent even above the highest summit.
			BackdropScene.CLOUD_MOUNTAINS -> cloudMountainArtworkTop(height, cloudMountainArtworkHeight(sceneWidth, 697, 430)) + sceneWidth * 36f / 697f
			BackdropScene.ALPINE_SUMMIT -> alpineSummitLayout(sceneWidth, height, ALPINE_SUMMIT_SOURCE_WIDTH, ALPINE_SUMMIT_SOURCE_HEIGHT).top
			else -> height * 0.43f
		}

		val skyBottom = minOf(height * 0.4f, skyline - lift)
		val skyTop = height * 0.05f
		val margin = height * 0.018f
		val preferred = height * normalizeSkyGreetingVerticalPosition(greeting.verticalPosition)
		size = 0f
		leavesRoomForNotice = false
		activeLabelTop = labelTop
		activeLabelBottom = labelBottom
		fitRow(width, height, skyTop, minOf(skyBottom, labelTop - margin), preferred)
		if (labelBottom.isFinite()) {
			fitRow(width, height, maxOf(skyTop, labelBottom + margin), skyBottom, preferred)
		}

		return size >= minOf(width, height) * 0.03f && size > 0f && (activeNoticeHeight <= 0f || leavesRoomForNotice)
	}

	private fun fitRow(width: Float, height: Float, low: Float, high: Float, preferred: Float) {
		if (low >= high || letters.isEmpty()) {
			return
		}

		val available = width * 0.76f / 1.12f
		val maxSize = height * 0.055f
		val single = minOf(maxSize, available / letters.size, (high - low) / 1.4f)
		considerLayout(height, low, high, preferred, single, 1)
		if (wordBreak > 0) {
			val double = minOf(maxSize, available / maxOf(wordBreak, letters.size - wordBreak - 1), (high - low) / 2.6f)
			considerLayout(height, low, high, preferred, double, 2)
		}
	}

	private fun considerLayout(height: Float, low: Float, high: Float, preferred: Float, candidate: Float, candidateRows: Int) {
		if (candidate <= 0f) {
			return
		}

		val greetingHeight = candidate * (1.4f + (candidateRows - 1) * 1.2f)
		val maxY = maxOf(low, high - greetingHeight)
		val y = resolveGreetingTop(height, low, maxY, greetingHeight, preferred)
		val noticeOk = activeNoticeHeight <= 0f || noticeFits(height, y, y + greetingHeight)
		if (isBetterLayout(candidate, y, preferred, noticeOk)) {
			size = candidate
			top = y
			rows = candidateRows
			leavesRoomForNotice = noticeOk
		}
	}

	private fun isBetterLayout(candidate: Float, y: Float, preferred: Float, noticeOk: Boolean) = size == 0f || (noticeOk && !leavesRoomForNotice) || (noticeOk == leavesRoomForNotice && isPreferredSizeOrPosition(candidate, y, preferred))

	private fun isPreferredSizeOrPosition(candidate: Float, y: Float, preferred: Float) = candidate > size || candidate == size && abs(y - preferred) < abs(top - preferred)

	private fun resolveGreetingTop(height: Float, minY: Float, maxY: Float, greetingHeight: Float, preferred: Float): Float {
		val y = minOf(preferred, maxY).coerceAtLeast(minY)
		if (activeNoticeHeight <= 0f || noticeFits(height, y, y + greetingHeight)) {
			return y
		}

		val gap = height * WEATHER_NOTICE_GREETING_GAP_FRACTION
		val upCandidate = noticeUpperBound(height, minY) - activeNoticeHeight - greetingHeight - gap
		val downCandidate = noticeLowerBound(maxY, greetingHeight) + activeNoticeHeight + gap
		var bestY = Float.NaN
		if (upCandidate in minY..maxY) {
			bestY = closerNoticeTop(bestY, upCandidate, height, greetingHeight, preferred)
		}

		bestY = closerNoticeTop(bestY, minY, height, greetingHeight, preferred)
		if (downCandidate in minY..maxY) {
			bestY = closerNoticeTop(bestY, downCandidate, height, greetingHeight, preferred)
		}

		bestY = closerNoticeTop(bestY, maxY, height, greetingHeight, preferred)

		return if (bestY.isNaN()) { y } else { bestY }
	}

	private fun noticeUpperBound(height: Float, minY: Float) = if (activeLabelTop.isFinite() && activeLabelTop > minY) { minOf(height, activeLabelTop - activeNoticeLabelMargin) } else { height }

	private fun noticeLowerBound(maxY: Float, greetingHeight: Float) = if (activeLabelBottom.isFinite() && activeLabelBottom < maxY + greetingHeight) { maxOf(0f, activeLabelBottom + activeNoticeLabelMargin) } else { 0f }

	private fun closerNoticeTop(bestY: Float, candidate: Float, height: Float, greetingHeight: Float, preferred: Float): Float {
		if (!noticeFits(height, candidate, candidate + greetingHeight)) {
			return bestY
		}

		return if (bestY.isNaN() || abs(candidate - preferred) < abs(bestY - preferred)) { candidate } else { bestY }
	}

	private fun noticeFits(height: Float, greetingTop: Float, greetingBottom: Float): Boolean {
		val gap = height * WEATHER_NOTICE_GREETING_GAP_FRACTION
		val greetingStart = greetingTop - gap
		val greetingEnd = greetingBottom + gap
		if (!activeLabelTop.isFinite()) {
			return minOf(height, greetingStart) >= activeNoticeHeight || height - maxOf(0f, greetingEnd) >= activeNoticeHeight
		}

		val labelStart = activeLabelTop - activeNoticeLabelMargin
		val labelEnd = activeLabelBottom + activeNoticeLabelMargin
		val firstStart = minOf(greetingStart, labelStart)
		val firstEnd = if (greetingStart <= labelStart) { greetingEnd } else { labelEnd }
		val secondStart = maxOf(greetingStart, labelStart)
		val secondEnd = if (greetingStart <= labelStart) { labelEnd } else { greetingEnd }

		return minOf(height, firstStart) >= activeNoticeHeight || minOf(height, secondStart) - maxOf(0f, firstEnd) >= activeNoticeHeight || height - maxOf(0f, firstEnd, secondEnd) >= activeNoticeHeight
	}

	fun draw(canvas: Canvas, width: Float, greeting: SkyGreeting, elapsedMillis: Long) {
		val rowStep = size * 1.2f
		val opacity = ((greeting.durationMillis - elapsedMillis).toFloat() / SKY_GREETING_FADE_MILLIS).coerceAtMost(1f)
		val alpha = (opacity * 255f).roundToInt().coerceIn(0, 255)
		facePaint.alpha = alpha
		sidePaint.alpha = alpha
		topPaint.alpha = alpha
		edgePaint.alpha = alpha
		textPaint.alpha = alpha
		edgePaint.strokeWidth = maxOf(size * 0.025f, 0.35f)
		textPaint.textSize = size * 0.67f
		textPaint.getFontMetrics(metrics)
		val baseline = -(metrics.ascent + metrics.descent) * 0.5f
		val staggerIntervals = (letters.size - rows).coerceAtLeast(1)
		var order = 0
		for (row in 0 until rows) {
			val start = if (row == 0) { 0 } else { wordBreak + 1 }
			val length = if (row == 0 && rows == 2) { wordBreak } else { letters.size - start }
			val left = width * 0.5f - (length - 1) * size * 1.12f * 0.5f
			for (index in 0 until length) {
				val character = letters[start + index]
				if (character == ' ') {
					order++
					continue
				}

				val stagger = order.toFloat() / staggerIntervals * 900f
				val progress = ((elapsedMillis - stagger) / 700f).coerceIn(0f, 1f)
				if (progress > 0f) {
					val eased = 1f - (1f - progress) * (1f - progress)
					val cx = left + index * size * 1.12f
					val cy = top + size * 0.7f + row * rowStep - size * 0.25f * (1f - eased)
					val rotation = (1f - eased) * 55f
					val squash = eased * (0.55f + 0.45f * abs(cos((1f - eased) * 3.1415927f)))
					val save = canvas.save()
					canvas.translate(cx, cy)
					canvas.rotate(rotation)
					canvas.scale(squash, squash)
					drawCube(canvas, size, start + index, baseline)
					canvas.restoreToCount(save)
				}

				order++
			}
		}
	}

	private fun drawCube(canvas: Canvas, size: Float, letter: Int, baseline: Float) {
		val half = size * 0.5f
		val depth = size * 0.12f
		path.reset()
		path.moveTo(-half, -half)
		path.lineTo(-half + depth, -half - depth)
		path.lineTo(half + depth, -half - depth)
		path.lineTo(half, -half)
		path.close()
		canvas.drawPath(path, topPaint)
		canvas.drawPath(path, edgePaint)
		path.reset()
		path.moveTo(half, -half)
		path.lineTo(half + depth, -half - depth)
		path.lineTo(half + depth, half - depth)
		path.lineTo(half, half)
		path.close()
		canvas.drawPath(path, sidePaint)
		canvas.drawPath(path, edgePaint)
		canvas.drawRect(-half, -half, half, half, facePaint)
		canvas.drawRect(-half, -half, half, half, edgePaint)
		canvas.drawText(letters, letter, 1, 0f, baseline, textPaint)
	}
}
