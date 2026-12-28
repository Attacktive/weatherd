package xyz.attacktive.weatherd.domain.render

import java.util.Locale
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateUtils

internal const val WEATHER_NOTICE_GREETING_GAP_FRACTION = 0.015f

/** A compact viewport notice; text formatting and measurement happen only when its inputs change. */
internal class WeatherNoticeLayer(private val resources: Resources) {
	private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
		color = Color.WHITE
		textAlign = Paint.Align.CENTER
	}
	private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(205, 16, 22, 30) }
	private val bounds = RectF()
	private var title = ""
	private var updated: String? = null
	private var lastNotice: WeatherNotice? = null
	private var lastMinute = Long.MIN_VALUE
	private var lastWidth = 0
	private var lastHeight = 0
	private var lastLocale: Locale? = null
	private var lastFontScale = 0f
	private var lastOccupiedTop = Float.NaN
	private var lastOccupiedBottom = Float.NaN
	private var titleBaseline = 0f
	private var updatedBaseline = 0f
	private var radius = 0f
	private var greetingTop = 0f
	private var greetingBottom = 0f

	fun updateGreetingBounds(top: Float, bottom: Float) {
		greetingTop = top
		greetingBottom = bottom
	}

	fun draw(canvas: Canvas, width: Int, height: Int, notice: WeatherNotice?, occupiedTop: Float, occupiedBottom: Float, nowMillis: Long) {
		if (notice == null || width <= 0 || height <= 0) {
			return
		}

		prepareIfNeeded(width, height, notice, occupiedTop, occupiedBottom, nowMillis)
		val offset = greetingOffset(height, occupiedTop, occupiedBottom)
		if (offset != 0f) {
			canvas.translate(0f, offset)
		}

		canvas.drawRoundRect(bounds, radius, radius, backgroundPaint)
		canvas.drawText(title, width / 2f, titleBaseline, textPaint)
		updated?.let { canvas.drawText(it, width / 2f, updatedBaseline, textPaint) }

		if (offset != 0f) {
			canvas.translate(0f, -offset)
		}
	}

	fun measureBoxHeight(width: Int, height: Int, notice: WeatherNotice?): Float {
		if (notice == null || width <= 0 || height <= 0) {
			return 0f
		}

		val previousSize = textPaint.textSize
		val textSize = noticeTextSize(width, height, resources.configuration.fontScale)
		textPaint.textSize = textSize
		val lineHeight = textPaint.fontSpacing
		textPaint.textSize = previousSize
		val padding = textSize * 0.7f
		val lineCount = if (notice.refreshedAtEpochSeconds == null) { 1 } else { 2 }

		// Reserve 1 px beyond the measured box so float rounding never rejects a boundary slot.
		return lineHeight * lineCount + padding * 2f + 1f
	}

	fun measureLabelMargin(width: Int, height: Int, notice: WeatherNotice?) = if (notice == null || width <= 0 || height <= 0) {
		0f
	} else {
		noticeTextSize(width, height, resources.configuration.fontScale) * 0.7f
	}

	private fun greetingOffset(height: Int, occupiedTop: Float, occupiedBottom: Float): Float {
		if (greetingBottom <= greetingTop) {
			return 0f
		}

		val boxHeight = bounds.height()
		val gap = height * WEATHER_NOTICE_GREETING_GAP_FRACTION
		val screenHeight = height.toFloat()
		var resolved = preferredNoticeTop(boxHeight, screenHeight, gap, occupiedTop, occupiedBottom)
		if (resolved.isNaN()) {
			resolved = fallbackNoticeTop(boxHeight, screenHeight, gap, occupiedTop, occupiedBottom)
		}

		if (resolved.isNaN()) {
			resolved = bounds.top.coerceIn(0f, (screenHeight - boxHeight).coerceAtLeast(0f))
		}

		return resolved - bounds.top
	}

	private fun preferredNoticeTop(boxHeight: Float, screenHeight: Float, gap: Float, occupiedTop: Float, occupiedBottom: Float): Float {
		val belowGreeting = maxOf(bounds.top, greetingBottom + gap)
		val aboveGreeting = minOf(bounds.top, greetingTop - gap - boxHeight)

		return when {
			fitsSlot(bounds.top, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> bounds.top
			fitsSlot(belowGreeting, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> belowGreeting
			occupiedBottom.isFinite() && fitsSlot(occupiedBottom + radius, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> occupiedBottom + radius
			fitsSlot(aboveGreeting, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> aboveGreeting
			else -> Float.NaN
		}
	}

	private fun fallbackNoticeTop(boxHeight: Float, screenHeight: Float, gap: Float, occupiedTop: Float, occupiedBottom: Float) = when {
		occupiedTop.isFinite() && fitsSlot(occupiedTop - radius - boxHeight, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> occupiedTop - radius - boxHeight
		fitsSlot(greetingBottom + gap, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> greetingBottom + gap
		fitsSlot(greetingTop - gap - boxHeight, boxHeight, screenHeight, gap, occupiedTop, occupiedBottom) -> greetingTop - gap - boxHeight
		else -> Float.NaN
	}

	private fun fitsSlot(top: Float, boxHeight: Float, screenHeight: Float, gap: Float, occupiedTop: Float, occupiedBottom: Float) = top >= 0f && top + boxHeight <= screenHeight && (top + boxHeight <= greetingTop - gap || top >= greetingBottom + gap) && (!occupiedTop.isFinite() || top + boxHeight <= occupiedTop - radius || top >= occupiedBottom + radius)

	private fun prepareIfNeeded(width: Int, height: Int, notice: WeatherNotice, occupiedTop: Float, occupiedBottom: Float, nowMillis: Long) {
		val minute = nowMillis / DateUtils.MINUTE_IN_MILLIS
		val locale = resources.configuration.locales[0]
		val fontScale = resources.configuration.fontScale
		if (contentChanged(notice, minute, width, height) || layoutChanged(locale, fontScale, occupiedTop, occupiedBottom)) {
			prepareLayout(width, height, notice, occupiedTop, occupiedBottom, nowMillis, fontScale)
			lastNotice = notice
			lastMinute = minute
			lastWidth = width
			lastHeight = height
			lastLocale = locale
			lastFontScale = fontScale
			lastOccupiedTop = occupiedTop
			lastOccupiedBottom = occupiedBottom
		}
	}

	private fun contentChanged(notice: WeatherNotice, minute: Long, width: Int, height: Int) =
		notice != lastNotice || minute != lastMinute || width != lastWidth || height != lastHeight

	private fun layoutChanged(locale: Locale, fontScale: Float, occupiedTop: Float, occupiedBottom: Float) =
		locale != lastLocale || fontScale != lastFontScale || occupiedTop != lastOccupiedTop || occupiedBottom != lastOccupiedBottom

	private fun noticeTextSize(width: Int, height: Int, fontScale: Float) = minOf(width, height) * 0.035f * fontScale.coerceIn(1f, 2f)

	private fun prepareLayout(width: Int, height: Int, notice: WeatherNotice, occupiedTop: Float, occupiedBottom: Float, nowMillis: Long, fontScale: Float) {
		textPaint.textSize = noticeTextSize(width, height, fontScale)
		val padding = textPaint.textSize * 0.7f
		val availableWidth = (width * 0.9f - padding * 2f).coerceAtLeast(1f)
		title = TextUtils.ellipsize(weatherNoticeTitle(resources, notice), textPaint, availableWidth, TextUtils.TruncateAt.END).toString()
		updated = weatherNoticeUpdated(resources, notice, nowMillis)?.let {
			TextUtils.ellipsize(it, textPaint, availableWidth, TextUtils.TruncateAt.END).toString()
		}

		val lineHeight = textPaint.fontSpacing
		val lineCount = if (updated == null) {
			1
		} else {
			2
		}

		val boxHeight = lineHeight * lineCount + padding * 2f
		val boxWidth = maxOf(textPaint.measureText(title), updated?.let(textPaint::measureText) ?: 0f) + padding * 2f
		var top = height * 0.17f
		if (top < occupiedBottom + padding && top + boxHeight > occupiedTop - padding) {
			top = if (occupiedBottom + padding + boxHeight <= height * 0.9f) {
				occupiedBottom + padding
			} else {
				occupiedTop - padding - boxHeight
			}
		}

		bounds.set((width - boxWidth) / 2f, top, (width + boxWidth) / 2f, top + boxHeight)
		titleBaseline = top + padding - textPaint.ascent()
		updatedBaseline = titleBaseline + lineHeight
		radius = padding
	}
}