package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunColorPreset

internal enum class BlindingGlarePaletteKey {
	NATURAL_DAY,
	NATURAL_DAWN,
	NATURAL_DUSK,
	WHITE,
	GOLDEN,
	SOFT_YELLOW,
	ORANGE
}

internal data class BlindingGlarePalette(
	val skyWash: Int,
	val innerHalo: Int,
	val rays: Int,
	val coreCenter: Int,
	val coreRim: Int
)

internal class BlindingGlareAlphaMasks(
	val size: Int,
	val skyWash: ByteArray,
	val innerHalo: ByteArray,
	val coreAlpha: ByteArray,
	val coreRimMix: ByteArray,
	val majorRays: ByteArray,
	val minorRays: ByteArray
)

private data class BlindingGlareRayShaft(
	val angle: Float,
	val length: Float,
	val halfWidth: Float,
	val weight: Float
)

internal fun blindingGlareMajorSwayDegrees(timeSeconds: Float): Float {
	val phase = (timeSeconds % MAJOR_SWAY_PERIOD_SECONDS) * (2.0 * PI / MAJOR_SWAY_PERIOD_SECONDS)

	return (MAJOR_SWAY_MAX_DEGREES * sin(phase)).toFloat()
}

internal fun blindingGlareMinorSwayDegrees(timeSeconds: Float): Float {
	val phase = (timeSeconds % MINOR_SWAY_PERIOD_SECONDS) * (2.0 * PI / MINOR_SWAY_PERIOD_SECONDS)

	return (-MINOR_SWAY_MAX_DEGREES * sin(phase)).toFloat()
}

internal fun blindingGlareRayEnvelope(u: Float, innerRadiusFraction: Float, innerFadeSpan: Float, length: Float, decayRate: Float = MAJOR_RAY_DECAY_RATE): Float {
	if (u <= innerRadiusFraction || u >= length || length <= 0f) {
		return 0f
	}

	val inner = ((u - innerRadiusFraction) / innerFadeSpan).coerceIn(0f, 1f)
	val normalized = (u / length).coerceIn(0f, 1f)
	val radial = exp(-decayRate * normalized.pow(RAY_DECAY_EXPONENT)) * (1f - normalized).pow(RAY_EDGE_EXPONENT)

	return inner * radial
}

internal fun blindingGlarePaletteKey(dayPhase: DayPhase, colorPreset: SunColorPreset) = when (colorPreset) {
	SunColorPreset.NATURAL -> when (dayPhase) {
		DayPhase.DAWN -> BlindingGlarePaletteKey.NATURAL_DAWN
		DayPhase.DUSK -> BlindingGlarePaletteKey.NATURAL_DUSK
		else -> BlindingGlarePaletteKey.NATURAL_DAY
	}

	SunColorPreset.WHITE -> BlindingGlarePaletteKey.WHITE
	SunColorPreset.GOLDEN -> BlindingGlarePaletteKey.GOLDEN
	SunColorPreset.SOFT_YELLOW -> BlindingGlarePaletteKey.SOFT_YELLOW
	SunColorPreset.ORANGE -> BlindingGlarePaletteKey.ORANGE
}

internal fun blindingGlarePalette(key: BlindingGlarePaletteKey) = PRECOMPUTED_PALETTES[key.ordinal]

internal fun blindingGlarePalette(dayPhase: DayPhase, colorPreset: SunColorPreset) = blindingGlarePalette(blindingGlarePaletteKey(dayPhase, colorPreset))

internal fun buildBlindingGlareAlphaMasks(): BlindingGlareAlphaMasks {
	val pixelCount = SPRITE_SIZE * SPRITE_SIZE
	val skyWash = ByteArray(pixelCount)
	val innerHalo = ByteArray(pixelCount)
	val coreAlpha = ByteArray(pixelCount)
	val coreRimMix = ByteArray(pixelCount)
	val center = (SPRITE_SIZE - 1) * 0.5f
	val invCenter = 1f / center
	for (y in 0 until SPRITE_SIZE) {
		val dy = (y - center) * invCenter
		val rowOffset = y * SPRITE_SIZE
		for (x in 0 until SPRITE_SIZE) {
			val dx = (x - center) * invCenter
			val u = hypot(dx, dy)
			if (u >= 1f) {
				continue
			}

			val index = rowOffset + x
			skyWash[index] = ((1f - u).pow(SKY_WASH_EXPONENT) * 255f).roundToInt().coerceIn(0, 255).toByte()

			val edgeFade = ((1f - u) / 0.12f).coerceIn(0f, 1f)
			innerHalo[index] = (exp(-INNER_HALO_DECAY * u.pow(INNER_HALO_EXPONENT)) * edgeFade * 255f).roundToInt().coerceIn(0, 255).toByte()

			coreAlpha[index] = interpolateStops(u, CORE_STOPS, CORE_ALPHAS).roundToInt().coerceIn(0, 255).toByte()
			coreRimMix[index] = (((u - CORE_FLAT_STOP) / (1f - CORE_FLAT_STOP)).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte()
		}
	}

	val (majorShafts, minorShafts) = createRayShafts()

	return BlindingGlareAlphaMasks(
		size = SPRITE_SIZE,
		skyWash = skyWash,
		innerHalo = innerHalo,
		coreAlpha = coreAlpha,
		coreRimMix = coreRimMix,
		majorRays = buildRayAlphaMask(majorShafts, MAJOR_INNER_FRACTION, MAJOR_INNER_FADE, MAJOR_RAY_DECAY_RATE),
		minorRays = buildRayAlphaMask(minorShafts, MINOR_INNER_FRACTION, MINOR_INNER_FADE, MINOR_RAY_DECAY_RATE)
	)
}

/**
 * Procedural high-intensity Sun with stationary blinding core/halos and slowly swaying soft rays.
 * Sprites are prepared only during explicit off-thread prewarming; foreground draws read only a matching immutable snapshot.
 */
internal class BlindingGlareSunLayer {
	private class PreparedSprites(
		val key: BlindingGlarePaletteKey,
		val skyWash: Bitmap,
		val innerHalo: Bitmap,
		val core: Bitmap,
		val majorRays: Bitmap,
		val minorRays: Bitmap
	)

	private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val screenPaint = Paint(Paint.FILTER_BITMAP_FLAG)
		.apply {
			xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
		}

	private val dest = RectF()
	private val stateLock = Any()
	private val preparationLock = Any()
	@Volatile private var prepared: PreparedSprites? = null
	private var selectionVersion = 0L
	private var requestedKey: BlindingGlarePaletteKey? = null

	fun isTextureReady(dayPhase: DayPhase, colorPreset: SunColorPreset) = dayPhase == DayPhase.NIGHT || prepared?.key == blindingGlarePaletteKey(dayPhase, colorPreset)

	/** Registers the active selection so an in-flight prewarm for an earlier preset cannot overwrite a cache hit. */
	fun select(dayPhase: DayPhase, colorPreset: SunColorPreset): Long {
		val key = if (dayPhase == DayPhase.NIGHT) {
			null
		} else {
			blindingGlarePaletteKey(dayPhase, colorPreset)
		}

		return synchronized(stateLock) {
			selectionVersion += 1L
			requestedKey = key
			selectionVersion
		}
	}

	fun clearSelection() {
		synchronized(stateLock) {
			selectionVersion += 1L
			requestedKey = null
		}
	}

	/** Prepares immutable tinted sprites off the render thread, reusing shared geometry masks across palette changes. */
	fun prewarm(dayPhase: DayPhase, colorPreset: SunColorPreset, expectedVersion: Long? = null, beforePublish: () -> Unit = {}) {
		if (dayPhase == DayPhase.NIGHT) {
			return
		}

		val key = blindingGlarePaletteKey(dayPhase, colorPreset)
		val targetVersion = claimPrewarmVersion(key, expectedVersion) ?: return
		synchronized(preparationLock) {
			if (!isCurrentRequest(targetVersion, key)) {
				return
			}

			val masks = loadAlphaMasks()
			if (!isCurrentRequest(targetVersion, key)) {
				return
			}

			val palette = blindingGlarePalette(key)
			val built = PreparedSprites(
				key = key,
				skyWash = tintSprite(palette.skyWash, masks.skyWash, masks.size),
				innerHalo = tintSprite(palette.innerHalo, masks.innerHalo, masks.size),
				core = tintCoreSprite(palette.coreCenter, palette.coreRim, masks.coreAlpha, masks.coreRimMix, masks.size),
				majorRays = tintSprite(palette.rays, masks.majorRays, masks.size),
				minorRays = tintSprite(palette.rays, masks.minorRays, masks.size)
			)

			beforePublish()

			synchronized(stateLock) {
				if (selectionVersion == targetVersion && requestedKey == key) {
					prepared = built
				}
			}
		}
	}

	private fun claimPrewarmVersion(key: BlindingGlarePaletteKey, expectedVersion: Long?): Long? = synchronized(stateLock) {
		if (expectedVersion != null) {
			if (selectionVersion != expectedVersion || requestedKey != key || prepared?.key == key) {
				return null
			}

			return expectedVersion
		}

		selectionVersion += 1L
		requestedKey = key
		if (prepared?.key == key) {
			return null
		}

		return selectionVersion
	}

	private fun isCurrentRequest(targetVersion: Long, key: BlindingGlarePaletteKey) = synchronized(stateLock) {
		selectionVersion == targetVersion && requestedKey == key && prepared?.key != key
	}

	fun draw(
		canvas: Canvas,
		centerX: Float,
		centerY: Float,
		radius: Float,
		dayPhase: DayPhase,
		colorPreset: SunColorPreset,
		visibility: Float,
		timeSeconds: Float
	) {
		if (visibility <= 0f || radius <= 0f || dayPhase == DayPhase.NIGHT) {
			return
		}

		val sprites = prepared
		if (sprites == null || sprites.key != blindingGlarePaletteKey(dayPhase, colorPreset)) {
			return
		}

		val outerReach = radius * SKY_WASH_REACH
		@Suppress("DEPRECATION") // The overload without EdgeType starts at API 30.
		val outsideClip = canvas.quickReject(centerX - outerReach, centerY - outerReach, centerX + outerReach, centerY + outerReach, Canvas.EdgeType.AA)
		if (outsideClip) {
			return
		}

		blit(canvas, sprites.skyWash, centerX, centerY, outerReach, scaledAlpha(SKY_WASH_SCREEN_ALPHA, visibility), screenPaint)
		blit(canvas, sprites.skyWash, centerX, centerY, outerReach, scaledAlpha(SKY_WASH_OVER_ALPHA, visibility), spritePaint)

		val innerReach = radius * INNER_HALO_REACH
		blit(canvas, sprites.innerHalo, centerX, centerY, innerReach, scaledAlpha(INNER_HALO_SCREEN_ALPHA, visibility), screenPaint)
		blit(canvas, sprites.innerHalo, centerX, centerY, innerReach, scaledAlpha(INNER_HALO_OVER_ALPHA, visibility), spritePaint)

		val rayReach = radius * RAY_REACH
		blitRotated(canvas, sprites.majorRays, centerX, centerY, rayReach, blindingGlareMajorSwayDegrees(timeSeconds), visibility)
		blitRotated(canvas, sprites.minorRays, centerX, centerY, rayReach, blindingGlareMinorSwayDegrees(timeSeconds), visibility)

		val coreReach = radius * CORE_REACH
		blit(canvas, sprites.core, centerX, centerY, coreReach, scaledAlpha(255f, visibility), spritePaint)
	}

	private fun blit(canvas: Canvas, sprite: Bitmap, centerX: Float, centerY: Float, reach: Float, alpha: Int, paint: Paint) {
		if (alpha <= 0) {
			return
		}

		paint.alpha = alpha
		dest.set(centerX - reach, centerY - reach, centerX + reach, centerY + reach)
		canvas.drawBitmap(sprite, null, dest, paint)
		paint.alpha = 255
	}

	private fun blitRotated(canvas: Canvas, sprite: Bitmap, centerX: Float, centerY: Float, reach: Float, angleDegrees: Float, visibility: Float) {
		val screenAlpha = scaledAlpha(RAY_SCREEN_ALPHA, visibility)
		val overAlpha = scaledAlpha(RAY_OVER_ALPHA, visibility)
		if (screenAlpha <= 0 && overAlpha <= 0) {
			return
		}

		val saved = canvas.save()
		canvas.translate(centerX, centerY)
		canvas.rotate(angleDegrees)
		dest.set(-reach, -reach, reach, reach)
		if (screenAlpha > 0) {
			screenPaint.alpha = screenAlpha
			canvas.drawBitmap(sprite, null, dest, screenPaint)
			screenPaint.alpha = 255
		}

		if (overAlpha > 0) {
			spritePaint.alpha = overAlpha
			canvas.drawBitmap(sprite, null, dest, spritePaint)
			spritePaint.alpha = 255
		}

		canvas.restoreToCount(saved)
	}

	private fun tintSprite(rgb: Int, alphaMask: ByteArray, size: Int): Bitmap {
		val pixels = IntArray(alphaMask.size)
		val rgbMask = rgb and 0x00FFFFFF
		for (index in alphaMask.indices) {
			val alpha = alphaMask[index].toInt() and 0xFF
			if (alpha > 0) {
				pixels[index] = (alpha shl 24) or rgbMask
			}
		}

		return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
	}

	private fun tintCoreSprite(centerRgb: Int, rimRgb: Int, alphaMask: ByteArray, rimMixMask: ByteArray, size: Int): Bitmap {
		if (centerRgb == rimRgb) {
			return tintSprite(centerRgb, alphaMask, size)
		}

		val pixels = IntArray(alphaMask.size)
		val fromR = (centerRgb shr 16) and 0xFF
		val fromG = (centerRgb shr 8) and 0xFF
		val fromB = centerRgb and 0xFF
		val deltaR = ((rimRgb shr 16) and 0xFF) - fromR
		val deltaG = ((rimRgb shr 8) and 0xFF) - fromG
		val deltaB = (rimRgb and 0xFF) - fromB
		for (index in alphaMask.indices) {
			val alpha = alphaMask[index].toInt() and 0xFF
			if (alpha > 0) {
				val mix = rimMixMask[index].toInt() and 0xFF
				val red = (fromR + (deltaR * mix + 127) / 255).coerceIn(0, 255)
				val green = (fromG + (deltaG * mix + 127) / 255).coerceIn(0, 255)
				val blue = (fromB + (deltaB * mix + 127) / 255).coerceIn(0, 255)
				pixels[index] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
			}
		}

		return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
	}

	private fun scaledAlpha(baseAlpha: Float, visibility: Float) = (baseAlpha * visibility).roundToInt().coerceIn(0, 255)

	private companion object {
		val masksLock = Any()
		@Volatile var sharedMasks: BlindingGlareAlphaMasks? = null

		fun loadAlphaMasks(): BlindingGlareAlphaMasks {
			val existing = sharedMasks
			if (existing != null) {
				return existing
			}

			return synchronized(masksLock) {
				sharedMasks ?: buildBlindingGlareAlphaMasks().also { sharedMasks = it }
			}
		}
	}
}

private fun buildRayAlphaMask(shafts: List<BlindingGlareRayShaft>, innerFraction: Float, innerFade: Float, decayRate: Float): ByteArray {
	val alphas = ByteArray(SPRITE_SIZE * SPRITE_SIZE)
	val center = (SPRITE_SIZE - 1) * 0.5f
	val invCenter = 1f / center
	for (y in 0 until SPRITE_SIZE) {
		val dy = (y - center) * invCenter
		val rowOffset = y * SPRITE_SIZE
		for (x in 0 until SPRITE_SIZE) {
			val dx = (x - center) * invCenter
			val u = hypot(dx, dy)
			if (u <= innerFraction || u >= 1f) {
				continue
			}

			val energy = rayEnergyAt(u, atan2(dy, dx), shafts, innerFraction, innerFade, decayRate)
			val alpha = ((energy * RAY_STRENGTH).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
			if (alpha > 0) {
				alphas[rowOffset + x] = alpha.toByte()
			}
		}
	}

	return alphas
}

private fun rayEnergyAt(u: Float, theta: Float, shafts: List<BlindingGlareRayShaft>, innerFraction: Float, innerFade: Float, decayRate: Float): Float {
	var energy = 0f
	for (shaft in shafts) {
		if (u >= shaft.length) {
			continue
		}

		val delta = atan2(sin(theta - shaft.angle), cos(theta - shaft.angle))
		val ratio = delta / shaft.halfWidth
		if (ratio * ratio > 18f) {
			continue
		}

		val envelope = blindingGlareRayEnvelope(u, innerFraction, innerFade, shaft.length, decayRate)
		if (envelope > 0f) {
			energy += exp(-0.5f * ratio * ratio) * envelope * shaft.weight
		}
	}

	return energy
}

private fun interpolateStops(u: Float, stops: FloatArray, values: FloatArray): Float {
	if (u <= stops[0]) {
		return values[0]
	}

	for (index in 1 until stops.size) {
		val stop = stops[index]
		if (u <= stop) {
			val previous = stops[index - 1]
			val fraction = (u - previous) / (stop - previous)

			return values[index - 1] + (values[index] - values[index - 1]) * fraction
		}
	}

	return values.last()
}

private const val SPRITE_SIZE = 256
private const val SKY_WASH_REACH = 5.4f
private const val RAY_REACH = 4.1f
private const val INNER_HALO_REACH = 2.8f
private const val CORE_REACH = 1.18f

private const val SKY_WASH_EXPONENT = 2.1f
private const val SKY_WASH_SCREEN_ALPHA = 178f
private const val SKY_WASH_OVER_ALPHA = 68f

private const val RAY_STRENGTH = 0.90f
private const val RAY_SCREEN_ALPHA = 255f
private const val RAY_OVER_ALPHA = 115f

private const val INNER_HALO_DECAY = 3.8f
private const val INNER_HALO_EXPONENT = 1.5f
private const val INNER_HALO_SCREEN_ALPHA = 205f
private const val INNER_HALO_OVER_ALPHA = 98f

private const val CORE_FLAT_STOP = 0.36f
private val CORE_STOPS = floatArrayOf(0f, 0.36f, 0.50f, 0.66f, 0.84f, 1f)
private val CORE_ALPHAS = floatArrayOf(255f, 255f, 230f, 138f, 46f, 0f)

private const val MAJOR_INNER_FRACTION = 0.18f / RAY_REACH
private const val MAJOR_INNER_FADE = 0.50f / RAY_REACH
private const val MINOR_INNER_FRACTION = 0.24f / RAY_REACH
private const val MINOR_INNER_FADE = 0.45f / RAY_REACH

private fun createRayShafts(): Pair<List<BlindingGlareRayShaft>, List<BlindingGlareRayShaft>> {
	val random = Random(17)
	val baseOffset = (18.0 * PI / 180.0).toFloat()
	val major = List(6) { index ->
		val base = index * (2.0 * PI / 6.0).toFloat() + baseOffset
		BlindingGlareRayShaft(
			angle = base + randomRange(random, -0.10f, 0.10f),
			length = randomRange(random, 0.80f, 0.99f),
			halfWidth = randomRange(random, 0.055f, 0.095f),
			weight = randomRange(random, 0.72f, 1.0f) * 0.64f
		)
	}

	val minor = List(16) {
		BlindingGlareRayShaft(
			angle = randomRange(random, 0f, (2.0 * PI).toFloat()),
			length = randomRange(random, 0.52f, 0.96f),
			halfWidth = randomRange(random, 0.020f, 0.042f),
			weight = randomRange(random, 0.36f, 0.82f) * 0.52f
		)
	}

	return major to minor
}

private fun randomRange(random: Random, min: Float, max: Float) = min + random.nextFloat() * (max - min)

private const val MAJOR_SWAY_PERIOD_SECONDS = 10f
private const val MAJOR_SWAY_MAX_DEGREES = 3.5f
private const val MINOR_SWAY_PERIOD_SECONDS = 14f
private const val MINOR_SWAY_MAX_DEGREES = 4.5f
private const val MAJOR_RAY_DECAY_RATE = 1.9f
private const val MINOR_RAY_DECAY_RATE = 2.1f
private const val RAY_DECAY_EXPONENT = 1.15f
private const val RAY_EDGE_EXPONENT = 0.9f

private const val WHITE_RGB = 0xFFFFFFFF.toInt()
private const val NATURAL_DAWN_TINT = 0xFFFFE0BE.toInt()
private const val NATURAL_DUSK_TINT = 0xFFFFD0B2.toInt()
private const val ORANGE_SUN_TINT = 0xFFFFE7CA.toInt()

private const val NATURAL_SKY_WASH = 0xFFFFE49B.toInt()
private const val NATURAL_INNER_HALO = 0xFFFFF4CA.toInt()
private const val NATURAL_RAYS = 0xFFFFF6D6.toInt()
private const val NATURAL_CORE_RIM = 0xFFFFFBE8.toInt()
private const val WHITE_SKY_WASH = 0xFFF4F8FF.toInt()
private const val WHITE_INNER_HALO = 0xFFFCFDFE.toInt()
private const val WHITE_RAYS = 0xFFFAFCFF.toInt()
private const val GOLDEN_WARM_DEEP = 0xFFFFCE66.toInt()
private const val ORANGE_WARM_DEEP = 0xFFFFB870.toInt()

private val PRECOMPUTED_PALETTES = Array(BlindingGlarePaletteKey.entries.size) { index ->
	when (BlindingGlarePaletteKey.entries[index]) {
		BlindingGlarePaletteKey.NATURAL_DAY -> BlindingGlarePalette(
			skyWash = NATURAL_SKY_WASH,
			innerHalo = NATURAL_INNER_HALO,
			rays = NATURAL_RAYS,
			coreCenter = WHITE_RGB,
			coreRim = NATURAL_CORE_RIM
		)

		BlindingGlarePaletteKey.NATURAL_DAWN -> BlindingGlarePalette(
			skyWash = lerpRgb(NATURAL_SKY_WASH, NATURAL_DAWN_TINT, 0.55f),
			innerHalo = lerpRgb(NATURAL_INNER_HALO, NATURAL_DAWN_TINT, 0.50f),
			rays = lerpRgb(NATURAL_RAYS, NATURAL_DAWN_TINT, 0.40f),
			coreCenter = WHITE_RGB,
			coreRim = lerpRgb(NATURAL_CORE_RIM, NATURAL_DAWN_TINT, 0.45f)
		)

		BlindingGlarePaletteKey.NATURAL_DUSK -> BlindingGlarePalette(
			skyWash = lerpRgb(NATURAL_SKY_WASH, NATURAL_DUSK_TINT, 0.55f),
			innerHalo = lerpRgb(NATURAL_INNER_HALO, NATURAL_DUSK_TINT, 0.50f),
			rays = lerpRgb(NATURAL_RAYS, NATURAL_DUSK_TINT, 0.40f),
			coreCenter = WHITE_RGB,
			coreRim = lerpRgb(NATURAL_CORE_RIM, NATURAL_DUSK_TINT, 0.45f)
		)

		BlindingGlarePaletteKey.WHITE -> BlindingGlarePalette(
			skyWash = WHITE_SKY_WASH,
			innerHalo = WHITE_INNER_HALO,
			rays = WHITE_RAYS,
			coreCenter = WHITE_RGB,
			coreRim = WHITE_RGB
		)

		BlindingGlarePaletteKey.GOLDEN -> BlindingGlarePalette(
			skyWash = lerpRgb(GOLDEN_SUN_TINT, GOLDEN_WARM_DEEP, 0.35f),
			innerHalo = GOLDEN_SUN_TINT,
			rays = lightenRgb(GOLDEN_SUN_TINT, 0.35f),
			coreCenter = WHITE_RGB,
			coreRim = lightenRgb(GOLDEN_SUN_TINT, 0.25f)
		)

		BlindingGlarePaletteKey.SOFT_YELLOW -> BlindingGlarePalette(
			skyWash = SOFT_YELLOW_SUN_TINT,
			innerHalo = SOFT_YELLOW_SUN_TINT,
			rays = lightenRgb(SOFT_YELLOW_SUN_TINT, 0.30f),
			coreCenter = WHITE_RGB,
			coreRim = SOFT_YELLOW_SUN_TINT
		)

		BlindingGlarePaletteKey.ORANGE -> BlindingGlarePalette(
			skyWash = lerpRgb(ORANGE_SUN_TINT, ORANGE_WARM_DEEP, 0.35f),
			innerHalo = ORANGE_SUN_TINT,
			rays = lightenRgb(ORANGE_SUN_TINT, 0.25f),
			coreCenter = ORANGE_SUN_TINT,
			coreRim = ORANGE_SUN_TINT
		)
	}
}

private fun lightenRgb(rgb: Int, factor: Float) = lerpRgb(rgb, WHITE_RGB, factor)

private fun lerpRgb(from: Int, to: Int, fraction: Float): Int {
	val clamped = fraction.coerceIn(0f, 1f)
	val fromR = (from shr 16) and 0xFF
	val fromG = (from shr 8) and 0xFF
	val fromB = from and 0xFF
	val toR = (to shr 16) and 0xFF
	val toG = (to shr 8) and 0xFF
	val toB = to and 0xFF
	val red = (fromR + (toR - fromR) * clamped).roundToInt().coerceIn(0, 255)
	val green = (fromG + (toG - fromG) * clamped).roundToInt().coerceIn(0, 255)
	val blue = (fromB + (toB - fromB) * clamped).roundToInt().coerceIn(0, 255)

	return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
}
