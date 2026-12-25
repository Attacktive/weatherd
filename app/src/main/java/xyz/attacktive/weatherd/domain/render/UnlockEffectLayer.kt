package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.normalizeMoonOpacity
import xyz.attacktive.weatherd.domain.model.normalizeSunOpacity

internal enum class UnlockEffectStyle {
	SUNNY_BLOOM,
	CLOUDY_LIGHT_BREAK,
	RAIN_GUST,
	SNOW_FLURRY,
	NIGHT_SHIMMER
}

/** Classifies which weather-adaptive unlock flourish fits the current rendered scene. */
internal fun unlockEffectStyleFor(params: SceneParams): UnlockEffectStyle {
	val precipitation = params.precipitation
	if (precipitation != null && params.precipitationScale > 0f) {
		return when (precipitation.kind) {
			PrecipitationKind.SNOW -> UnlockEffectStyle.SNOW_FLURRY
			PrecipitationKind.RAIN, PrecipitationKind.SLEET -> UnlockEffectStyle.RAIN_GUST
		}
	}

	if (params.thunder) {
		return UnlockEffectStyle.RAIN_GUST
	}

	if (params.dayPhase == DayPhase.NIGHT) {
		return UnlockEffectStyle.NIGHT_SHIMMER
	}

	val isOvercastOrFog = params.fogDensity > UNLOCK_FOG_THRESHOLD || effectiveOpaqueCloudiness(params) >= UNLOCK_OVERCAST_THRESHOLD

	return if (isOvercastOrFog) {
		UnlockEffectStyle.CLOUDY_LIGHT_BREAK
	} else {
		UnlockEffectStyle.SUNNY_BLOOM
	}
}

/** Smooth rise-hold-fade envelope in [0, 1] over the 2.6-second unlock window. */
internal fun unlockEffectEnvelope(progress: Float): Float {
	if (!progress.isFinite() || progress <= 0f || progress >= 1f) {
		return 0f
	}

	val rise = smoothstep(0f, 0.22f, progress)
	val fade = 1f - smoothstep(0.42f, 1f, progress)

	return (rise * fade * fade).coerceIn(0f, 1f)
}

internal fun sunnyUnlockBaseDirection(anchorX: Float, viewportWidth: Float): Float {
	if (viewportWidth <= 0f) {
		return 0f
	}

	val normalizedOffset = ((anchorX / viewportWidth) - 0.5f) * 2f

	return normalizedOffset.coerceIn(-1f, 1f) * MAX_SUN_BASE_DIRECTION_DEGREES
}

internal fun sunnyUnlockAnchorX(params: SceneParams, viewportWidth: Float, sceneWidth: Float, viewportLeft: Float) =
	if (params.sunVisible && params.sunStyle == SunStyle.EDGE_RAYS) {
		viewportWidth * edgeRaySourceX(edgeRayProgress(params))
	} else {
		sceneWidth * celestialXFraction(params) - viewportLeft
	}

internal fun sunnyUnlockAnchorY(params: SceneParams, height: Float, sceneWidth: Float) =
	if (params.sunVisible && params.sunStyle == SunStyle.EDGE_RAYS) {
		height * edgeRaySourceY(edgeRayProgress(params))
	} else {
		height * celestialYFraction(params, sceneWidth, height)
	}

private const val MAX_SUN_BASE_DIRECTION_DEGREES = 28f

/**
 * Viewport-aligned behind-the-icons unlock flourish shared by live wallpaper and preview.
 * Pre-allocates all paints, paths, state holders, and unit-space shaders so active frames incur zero allocations.
 */
internal class UnlockEffectLayer {
	private class FrameContext {
		var width = 0f
		var height = 0f
		var sceneWidth = 0f
		var viewportLeft = 0f
		var progress = 0f
		var envelope = 0f
		lateinit var params: SceneParams
	}

	private class BeamSpec {
		var originX = 0f
		var originY = 0f
		var angleDegrees = 0f
		var length = 0f
		var nearHalfWidth = 0f
		var farHalfWidth = 0f
		var opacity = 0f
	}

	private val frame = FrameContext()
	private val beam = BeamSpec()

	private val screenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
		.apply {
			xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
		}

	private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG)
		.apply {
			style = Paint.Style.STROKE
			strokeCap = Paint.Cap.ROUND
		}

	private val dropletBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
		.apply {
			style = Paint.Style.FILL
		}

	private val dropletRimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
		.apply {
			style = Paint.Style.STROKE
			strokeCap = Paint.Cap.ROUND
		}

	private val dropletHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
		.apply {
			style = Paint.Style.FILL
			color = Color.WHITE
		}

	private val beamPath = Path()
	private val glintPath = Path()
	private val dropletRect = RectF()
	private val highlightRect = RectF()

	private val sunBloomShader = unitRadialShader(
		Color.argb(255, 255, 247, 214),
		Color.argb(145, 255, 212, 120),
		Color.argb(46, 255, 174, 66)
	)

	private val twilightBloomShader = unitRadialShader(
		Color.argb(255, 255, 232, 190),
		Color.argb(140, 255, 176, 102),
		Color.argb(42, 238, 126, 74)
	)

	private val cloudBloomShader = unitRadialShader(
		Color.argb(255, 246, 250, 255),
		Color.argb(140, 216, 230, 244),
		Color.argb(38, 180, 202, 224)
	)

	private val nightBloomShader = unitRadialShader(
		Color.argb(255, 232, 242, 255),
		Color.argb(122, 175, 202, 238),
		Color.argb(28, 132, 168, 216)
	)

	private val sheenShader = unitRadialShader(
		Color.argb(220, 226, 238, 252),
		Color.argb(105, 198, 218, 240),
		Color.argb(20, 170, 196, 224)
	)

	private val snowFlakeShader = unitRadialShader(
		Color.argb(255, 246, 251, 255),
		Color.argb(165, 232, 244, 255),
		Color.argb(0, 220, 236, 252)
	)

	private val sunBeamShader = unitLinearBeamShader(
		Color.argb(235, 255, 245, 206),
		Color.argb(130, 255, 220, 146),
		Color.argb(32, 255, 196, 102)
	)

	private val twilightBeamShader = unitLinearBeamShader(
		Color.argb(225, 255, 226, 180),
		Color.argb(120, 255, 178, 112),
		Color.argb(28, 240, 136, 86)
	)

	private val cloudBeamShader = unitLinearBeamShader(
		Color.argb(215, 244, 248, 255),
		Color.argb(115, 218, 230, 244),
		Color.argb(24, 188, 206, 226)
	)

	private val nightBeamShader = unitLinearBeamShader(
		Color.argb(190, 226, 238, 255),
		Color.argb(95, 180, 206, 238),
		Color.argb(18, 142, 176, 220)
	)

	fun draw(
		canvas: Canvas,
		width: Float,
		height: Float,
		sceneWidth: Float,
		viewportLeft: Float,
		params: SceneParams,
		progress: Float
	) {
		if (!params.unlockEffectEnabled || width <= 0f || height <= 0f) {
			return
		}

		val envelope = unlockEffectEnvelope(progress)
		if (envelope <= 0f) {
			return
		}

		frame.width = width
		frame.height = height
		frame.sceneWidth = sceneWidth
		frame.viewportLeft = viewportLeft
		frame.params = params
		frame.progress = progress
		frame.envelope = envelope

		drawStyle(canvas, unlockEffectStyleFor(params))
	}

	private fun drawStyle(canvas: Canvas, style: UnlockEffectStyle) {
		when (style) {
			UnlockEffectStyle.SUNNY_BLOOM -> drawSunnyBloom(canvas)
			UnlockEffectStyle.CLOUDY_LIGHT_BREAK -> drawCloudyLightBreak(canvas)
			UnlockEffectStyle.RAIN_GUST -> drawRainGust(canvas)
			UnlockEffectStyle.SNOW_FLURRY -> drawSnowFlurry(canvas)
			UnlockEffectStyle.NIGHT_SHIMMER -> drawNightShimmer(canvas)
		}
	}

	private fun drawSunnyBloom(canvas: Canvas) {
		val params = frame.params
		val anchorX = sunAnchorX()
		val anchorY = sunAnchorY()
		val isTwilight = params.dayPhase == DayPhase.DAWN || params.dayPhase == DayPhase.DUSK
		val bloomShader = if (isTwilight) { twilightBloomShader } else { sunBloomShader }
		val beamShader = if (isTwilight) { twilightBeamShader } else { sunBeamShader }
		val brightness = (0.55f + 0.45f * normalizeSunOpacity(params.sunOpacity)) * params.skyBrightnessScale.coerceIn(0.65f, 1.25f)
		val strength = frame.envelope * brightness.coerceIn(0.45f, 1.15f)
		val minSpan = minOf(frame.width, frame.height)

		val bloomScale = 0.82f + 0.44f * smoothstep(0f, 0.85f, frame.progress)
		drawRadialGlow(canvas, anchorX, anchorY, minSpan * 0.56f * bloomScale, minSpan * 0.52f * bloomScale, bloomShader, strength * 0.62f)
		drawRadialGlow(canvas, anchorX, anchorY, minSpan * 0.24f * (0.9f + 0.25f * frame.progress), minSpan * 0.24f * (0.9f + 0.25f * frame.progress), bloomShader, strength * 0.72f)

		val sweepDegrees = -5.5f + 12.5f * smoothstep(0f, 1f, frame.progress)
		val baseDirection = sunnyUnlockBaseDirection(anchorX, frame.width)
		val rayLength = maxOf(frame.width, frame.height) * 0.96f

		for (index in SUN_RAY_OFFSETS.indices) {
			val phase = sin((frame.progress * 1.4f + index * 0.23f) * PI).toFloat().coerceAtLeast(0.15f)
			beam.originX = anchorX
			beam.originY = anchorY
			beam.angleDegrees = baseDirection + SUN_RAY_OFFSETS[index] + sweepDegrees
			beam.length = rayLength * SUN_RAY_LENGTHS[index]
			beam.nearHalfWidth = minSpan * (0.014f + 0.004f * (index % 2))
			beam.farHalfWidth = minSpan * (0.075f + 0.024f * (index % 3))
			beam.opacity = strength * SUN_RAY_WEIGHTS[index] * (0.68f + 0.32f * phase)
			drawSoftBeam(canvas, beamShader)
		}

		val washOffset = ((anchorX / frame.width) - 0.5f).coerceIn(-0.5f, 0.5f)
		val washX = frame.width * (0.5f + washOffset * 0.35f)
		drawRadialGlow(canvas, washX, frame.height * 0.36f, frame.width * 0.85f, frame.height * 0.65f, bloomShader, strength * 0.16f)
	}

	private fun drawCloudyLightBreak(canvas: Canvas) {
		val params = frame.params
		val sunX = sunAnchorX()
		val breakX = (frame.width * 0.52f + (sunX - frame.width * 0.5f) * 0.42f + frame.width * 0.04f * (frame.progress - 0.5f))
			.coerceIn(frame.width * 0.24f, frame.width * 0.76f)

		val breakY = frame.height * 0.15f
		val isTwilight = params.dayPhase == DayPhase.DAWN || params.dayPhase == DayPhase.DUSK
		val bloomShader = if (isTwilight) { twilightBloomShader } else { cloudBloomShader }
		val beamShader = if (isTwilight) { twilightBeamShader } else { cloudBeamShader }
		val strength = frame.envelope * params.skyBrightnessScale.coerceIn(0.6f, 1.2f)

		val spread = 0.84f + 0.32f * smoothstep(0f, 0.8f, frame.progress)
		drawRadialGlow(canvas, breakX, breakY, frame.width * 0.48f * spread, frame.height * 0.14f * spread, bloomShader, strength * 0.54f)
		drawRadialGlow(canvas, breakX, breakY, frame.width * 0.22f * spread, frame.height * 0.055f * spread, bloomShader, strength * 0.64f)

		val driftAngle = -3.5f + 7.5f * smoothstep(0f, 1f, frame.progress)
		val shaftLength = frame.height * 0.78f
		val minSpan = minOf(frame.width, frame.height)

		for (index in CLOUD_SHAFT_OFFSETS.indices) {
			val shimmer = 0.72f + 0.28f * sin((frame.progress * 1.3f + index * 0.31f) * PI).toFloat().coerceAtLeast(0f)
			beam.originX = breakX
			beam.originY = breakY
			beam.angleDegrees = CLOUD_SHAFT_OFFSETS[index] + driftAngle
			beam.length = shaftLength * CLOUD_SHAFT_LENGTHS[index]
			beam.nearHalfWidth = minSpan * 0.018f
			beam.farHalfWidth = minSpan * (0.088f + 0.02f * (index % 2))
			beam.opacity = strength * CLOUD_SHAFT_WEIGHTS[index] * shimmer
			drawSoftBeam(canvas, beamShader)
		}

		drawRadialGlow(canvas, breakX, frame.height * 0.34f, frame.width * 0.75f, frame.height * 0.42f, bloomShader, strength * 0.15f)
	}

	private fun drawRainGust(canvas: Canvas) {
		val params = frame.params
		val nightTone = nightBrightnessFactor(params)
		val gustIntensity = (0.75f + 0.25f * params.windFactor.coerceIn(0f, 1f)) * params.precipitationScale.coerceIn(0.45f, 1.35f)
		val strength = frame.envelope * nightTone * gustIntensity.coerceIn(0.6f, 1.25f)

		val sheenTravel = smoothstep(0f, 0.82f, frame.progress)
		val sheenX = frame.width * (1.05f - 1.15f * sheenTravel)
		val sheenY = frame.height * (0.20f + 0.32f * sheenTravel)
		drawRadialGlow(canvas, sheenX, sheenY, frame.width * 0.68f, frame.height * 0.34f, sheenShader, strength * 0.28f)

		drawRainGustStreaks(canvas, strength, nightTone)
		drawRainGustDroplets(canvas, nightTone)
	}

	private fun drawRainGustStreaks(canvas: Canvas, strength: Float, nightTone: Float) {
		val params = frame.params
		val slant = 0.24f + 0.14f * params.windFactor.coerceIn(0f, 1f)
		val travel = frame.progress * frame.progress * 0.55f + frame.progress * 0.85f
		streakPaint.color = if (params.dayPhase == DayPhase.NIGHT) {
			Color.rgb(174, 198, 224)
		} else {
			Color.rgb(220, 236, 250)
		}

		val minSpan = minOf(frame.width, frame.height)

		for (index in 0 until RAIN_STREAK_COUNT) {
			val seedX = deterministicFraction(index, 17)
			val seedY = deterministicFraction(index, 43)
			val speed = 0.85f + 0.65f * deterministicFraction(index, 71)
			val length = minSpan * (0.075f + 0.065f * deterministicFraction(index, 97))
			val dy = frame.height * (seedY + travel * speed * 1.15f)
			val y = wrapPositive(dy, frame.height + length) - length
			val x = wrapPositive(frame.width * seedX - dy * slant, frame.width + length) - length * 0.5f

			val alpha = (strength * (46f + 62f * deterministicFraction(index, 113)) * nightTone).roundToInt().coerceIn(0, 155)
			if (alpha <= 0) {
				continue
			}

			streakPaint.alpha = alpha
			streakPaint.strokeWidth = maxOf(1.2f, minSpan * (0.0018f + 0.0014f * deterministicFraction(index, 131)))
			canvas.drawLine(x, y, x - length * slant, y + length, streakPaint)
		}
	}

	private fun drawRainGustDroplets(canvas: Canvas, nightTone: Float) {
		val params = frame.params
		val glassScale = if (params.glassDropletsEnabled) { 0.72f } else { 1f }
		val minSpan = minOf(frame.width, frame.height)
		dropletBodyPaint.color = if (params.dayPhase == DayPhase.NIGHT) {
			Color.rgb(168, 188, 210)
		} else {
			Color.rgb(222, 234, 245)
		}

		dropletRimPaint.color = if (params.dayPhase == DayPhase.NIGHT) {
			Color.rgb(18, 26, 36)
		} else {
			Color.rgb(34, 48, 62)
		}

		for (index in 0 until RAIN_DROPLET_COUNT) {
			val startDelay = 0.16f * deterministicFraction(index, 29)
			if (frame.progress <= startDelay) {
				continue
			}

			val localProgress = ((frame.progress - startDelay) / (1f - startDelay)).coerceIn(0f, 1f)
			val opacity = smoothstep(0f, 0.16f, localProgress) * (1f - smoothstep(0.54f, 1f, localProgress)) * glassScale * nightTone
			if (opacity <= 0.01f) {
				continue
			}

			drawSlidingDroplet(canvas, index, localProgress, opacity, minSpan)
		}
	}

	private fun drawSlidingDroplet(canvas: Canvas, index: Int, localProgress: Float, opacity: Float, minSpan: Float) {
		val radius = minSpan * (0.0085f + 0.0115f * deterministicFraction(index, 53))
		val slide = localProgress * localProgress
		val startX = frame.width * (0.08f + 0.84f * deterministicFraction(index, 61))
		val startY = frame.height * (0.09f + 0.62f * deterministicFraction(index, 83))
		val driftX = -frame.width * 0.045f * slide * (0.7f + 0.6f * deterministicFraction(index, 101))
		val dropY = frame.height * (0.14f + 0.16f * deterministicFraction(index, 107)) * slide
		val centerX = startX + driftX
		val centerY = startY + dropY
		val halfHeight = radius * (1f + 0.42f * slide)

		dropletRect.set(centerX - radius, centerY - halfHeight, centerX + radius, centerY + halfHeight)
		dropletBodyPaint.alpha = (58f * opacity).roundToInt().coerceIn(0, 255)
		dropletRimPaint.alpha = (84f * opacity).roundToInt().coerceIn(0, 255)
		dropletRimPaint.strokeWidth = maxOf(1f, radius * 0.14f)
		dropletHighlightPaint.alpha = (156f * opacity).roundToInt().coerceIn(0, 255)

		canvas.drawOval(dropletRect, dropletBodyPaint)
		canvas.drawArc(dropletRect, 20f, 140f, false, dropletRimPaint)

		val hlRx = radius * 0.24f
		val hlRy = radius * 0.14f
		val hlX = centerX - radius * 0.28f
		val hlY = centerY - halfHeight * 0.30f
		highlightRect.set(hlX - hlRx, hlY - hlRy, hlX + hlRx, hlY + hlRy)
		canvas.drawOval(highlightRect, dropletHighlightPaint)
	}

	private fun drawSnowFlurry(canvas: Canvas) {
		val params = frame.params
		val nightTone = nightBrightnessFactor(params)
		val strength = frame.envelope * nightTone * params.precipitationScale.coerceIn(0.55f, 1.3f)

		val sweepX = frame.width * (0.95f - 0.90f * smoothstep(0f, 0.85f, frame.progress))
		drawRadialGlow(canvas, sweepX, frame.height * 0.28f, frame.width * 0.72f, frame.height * 0.38f, sheenShader, strength * 0.24f)

		val minSpan = minOf(frame.width, frame.height)
		val gustTravel = frame.progress * 0.95f + frame.progress * frame.progress * 0.35f

		for (index in 0 until SNOW_FLAKE_COUNT) {
			val seedX = deterministicFraction(index, 19)
			val seedY = deterministicFraction(index, 37)
			val depth = deterministicFraction(index, 59)
			val speed = 0.55f + 0.75f * depth
			val flutter = sin(frame.progress * 4.5f + seedX * 6.28f) * minSpan * 0.025f
			val x = wrapPositive(frame.width * seedX - frame.width * 0.42f * gustTravel * speed + flutter, frame.width + minSpan * 0.08f) - minSpan * 0.04f
			val y = wrapPositive(frame.height * seedY + frame.height * 0.38f * gustTravel * speed, frame.height + minSpan * 0.08f) - minSpan * 0.04f
			val radius = minSpan * (0.0045f + 0.0115f * depth * depth)
			drawRadialGlow(canvas, x, y, radius, radius, snowFlakeShader, strength * (0.34f + 0.46f * depth))
		}
	}

	private fun drawNightShimmer(canvas: Canvas) {
		val params = frame.params
		val clearMoon = params.moonVisible && params.fogDensity <= UNLOCK_FOG_THRESHOLD && effectiveOpaqueCloudiness(params) < UNLOCK_OVERCAST_THRESHOLD
		val anchorX = if (clearMoon) {
			(frame.sceneWidth * celestialXFraction(params) - frame.viewportLeft).coerceIn(frame.width * 0.12f, frame.width * 0.88f)
		} else {
			frame.width * 0.56f
		}

		val anchorY = if (clearMoon) {
			(frame.height * celestialYFraction(params, frame.sceneWidth, frame.height)).coerceIn(frame.height * 0.08f, frame.height * 0.50f)
		} else {
			frame.height * 0.18f
		}

		val strength = frame.envelope * nightBrightnessFactor(params) * (0.60f + 0.40f * normalizeMoonOpacity(params.moonOpacity))
		val minSpan = minOf(frame.width, frame.height)

		val bloomScale = 0.86f + 0.30f * smoothstep(0f, 0.85f, frame.progress)
		drawRadialGlow(canvas, anchorX, anchorY, minSpan * 0.42f * bloomScale, minSpan * 0.38f * bloomScale, nightBloomShader, strength * 0.44f)

		val sweep = -4f + 8f * smoothstep(0f, 1f, frame.progress)
		val rayLength = maxOf(frame.width, frame.height) * 0.68f

		for (index in NIGHT_RAY_OFFSETS.indices) {
			beam.originX = anchorX
			beam.originY = anchorY
			beam.angleDegrees = NIGHT_RAY_OFFSETS[index] + sweep
			beam.length = rayLength
			beam.nearHalfWidth = minSpan * 0.012f
			beam.farHalfWidth = minSpan * 0.064f
			beam.opacity = strength * NIGHT_RAY_WEIGHTS[index]
			drawSoftBeam(canvas, nightBeamShader)
		}

		drawNightGlints(canvas, strength)
	}

	private fun drawNightGlints(canvas: Canvas, strength: Float) {
		val minSpan = minOf(frame.width, frame.height)
		screenPaint.shader = null
		screenPaint.color = Color.rgb(228, 240, 255)

		for (index in 0 until NIGHT_GLINT_COUNT) {
			val x = frame.width * (0.12f + 0.76f * deterministicFraction(index, 23))
			val y = frame.height * (0.08f + 0.42f * deterministicFraction(index, 41))
			val peakAt = 0.20f + 0.45f * deterministicFraction(index, 67)
			val wave = (1f - abs(frame.progress - peakAt) / 0.32f).coerceIn(0f, 1f)
			val alpha = (wave * wave * strength * 165f).roundToInt().coerceIn(0, 200)
			if (alpha <= 0) {
				continue
			}

			val arm = minSpan * (0.011f + 0.010f * deterministicFraction(index, 89)) * (0.6f + 0.5f * wave)
			val waist = arm * 0.22f
			glintPath.rewind()
			glintPath.moveTo(x, y - arm)
			glintPath.lineTo(x + waist, y - waist)
			glintPath.lineTo(x + arm, y)
			glintPath.lineTo(x + waist, y + waist)
			glintPath.lineTo(x, y + arm)
			glintPath.lineTo(x - waist, y + waist)
			glintPath.lineTo(x - arm, y)
			glintPath.lineTo(x - waist, y - waist)
			glintPath.close()

			screenPaint.alpha = alpha
			canvas.drawPath(glintPath, screenPaint)
		}
	}

	private fun drawRadialGlow(
		canvas: Canvas,
		centerX: Float,
		centerY: Float,
		radiusX: Float,
		radiusY: Float,
		shader: Shader,
		opacity: Float
	) {
		val alpha = (opacity.coerceIn(0f, 1f) * 255f).roundToInt()
		if (alpha <= 0 || radiusX <= 0f || radiusY <= 0f) {
			return
		}

		screenPaint.shader = shader
		screenPaint.alpha = alpha
		canvas.withSave {
			translate(centerX, centerY)
			scale(radiusX / SHADER_BASE_RADIUS, radiusY / SHADER_BASE_RADIUS)
			drawRect(-SHADER_BASE_RADIUS, -SHADER_BASE_RADIUS, SHADER_BASE_RADIUS, SHADER_BASE_RADIUS, screenPaint)
		}
	}

	private fun drawSoftBeam(canvas: Canvas, shader: Shader) {
		val outerAlpha = (beam.opacity.coerceIn(0f, 1f) * 145f).roundToInt()
		if (outerAlpha <= 0 || beam.length <= 0f) {
			return
		}

		val innerAlpha = (beam.opacity.coerceIn(0f, 1f) * 120f).roundToInt()
		screenPaint.shader = shader
		canvas.withSave {
			translate(beam.originX, beam.originY)
			rotate(beam.angleDegrees)
			scale(1f, beam.length / SHADER_BASE_RADIUS)

			drawBeamQuad(this, beam.nearHalfWidth * 1.45f, beam.farHalfWidth * 1.55f, outerAlpha)
			if (innerAlpha > 0) {
				drawBeamQuad(this, beam.nearHalfWidth * 0.70f, beam.farHalfWidth * 0.72f, innerAlpha)
			}
		}
	}

	private fun drawBeamQuad(canvas: Canvas, nearHalf: Float, farHalf: Float, alpha: Int) {
		beamPath.rewind()
		beamPath.moveTo(-nearHalf, 0f)
		beamPath.lineTo(nearHalf, 0f)
		beamPath.lineTo(farHalf, SHADER_BASE_RADIUS)
		beamPath.lineTo(-farHalf, SHADER_BASE_RADIUS)
		beamPath.close()
		screenPaint.alpha = alpha
		canvas.drawPath(beamPath, screenPaint)
	}

	private fun sunAnchorX() = sunnyUnlockAnchorX(frame.params, frame.width, frame.sceneWidth, frame.viewportLeft)

	private fun sunAnchorY() = sunnyUnlockAnchorY(frame.params, frame.height, frame.sceneWidth)

	private fun nightBrightnessFactor(params: SceneParams) = if (params.dayPhase == DayPhase.NIGHT) {
		(0.55f + 0.45f * params.nightBrightnessScale.coerceIn(0.4f, 1.5f)).coerceIn(0.45f, 1.1f)
	} else {
		params.skyBrightnessScale.coerceIn(0.70f, 1.15f)
	}

	private companion object {
		const val SHADER_BASE_RADIUS = 100f
		const val RAIN_STREAK_COUNT = 36
		const val RAIN_DROPLET_COUNT = 16
		const val SNOW_FLAKE_COUNT = 42
		const val NIGHT_GLINT_COUNT = 8

		val SUN_RAY_OFFSETS = floatArrayOf(-44f, -29f, -15f, -2f, 11f, 25f, 40f)
		val SUN_RAY_WEIGHTS = floatArrayOf(0.42f, 0.56f, 0.68f, 0.74f, 0.64f, 0.50f, 0.36f)
		val SUN_RAY_LENGTHS = floatArrayOf(0.86f, 0.96f, 1.0f, 0.98f, 0.94f, 0.88f, 0.80f)

		val CLOUD_SHAFT_OFFSETS = floatArrayOf(-28f, -17f, -6f, 5f, 16f, 27f)
		val CLOUD_SHAFT_WEIGHTS = floatArrayOf(0.36f, 0.50f, 0.62f, 0.60f, 0.48f, 0.34f)
		val CLOUD_SHAFT_LENGTHS = floatArrayOf(0.84f, 0.94f, 1.0f, 0.98f, 0.92f, 0.82f)

		val NIGHT_RAY_OFFSETS = floatArrayOf(-26f, -13f, 0f, 13f, 26f)
		val NIGHT_RAY_WEIGHTS = floatArrayOf(0.24f, 0.34f, 0.40f, 0.32f, 0.22f)

		fun unitRadialShader(centerColor: Int, midColor: Int, outerColor: Int) = RadialGradient(
			0f,
			0f,
			SHADER_BASE_RADIUS,
			intArrayOf(centerColor, midColor, outerColor, Color.TRANSPARENT),
			floatArrayOf(0f, 0.34f, 0.72f, 1f),
			Shader.TileMode.CLAMP
		)

		fun unitLinearBeamShader(coreColor: Int, midColor: Int, tailColor: Int) = LinearGradient(
			0f,
			0f,
			0f,
			SHADER_BASE_RADIUS,
			intArrayOf(coreColor, midColor, tailColor, Color.TRANSPARENT),
			floatArrayOf(0f, 0.26f, 0.72f, 1f),
			Shader.TileMode.CLAMP
		)
	}
}

private const val UNLOCK_OVERCAST_THRESHOLD = 0.75f
private const val UNLOCK_FOG_THRESHOLD = 0.35f

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
	val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)

	return t * t * (3f - 2f * t)
}

private fun deterministicFraction(index: Int, prime: Int): Float {
	val raw = sin((index + 1) * prime * 12.9898f) * 43758.547f

	return raw - floor(raw)
}

private fun wrapPositive(value: Float, period: Float): Float {
	if (period <= 0f) {
		return 0f
	}

	val remainder = value % period

	return if (remainder < 0f) { remainder + period } else { remainder }
}
