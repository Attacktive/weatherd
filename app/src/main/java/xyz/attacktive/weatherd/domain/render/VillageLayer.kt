package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withTranslation
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal data class VillageWindow(
	val x0: Float,
	val y0: Float,
	val x1: Float,
	val y1: Float,
	val x2: Float,
	val y2: Float,
	val x3: Float,
	val y3: Float,
	val centerX: Float,
	val centerY: Float,
	val radius: Float,
	val weight: Float
)

internal data class VillageChimney(
	val x: Float,
	val y: Float,
	val scale: Float,
	val weight: Float,
	val phaseOffset: Float
)

internal class VillageLayer(private val resources: Resources, private val rainClip: RainCloudClip? = null) {
	private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
	private val sceneDestination = RectF()
	private val benchDestination = RectF()
	private val extensionDestination = RectF()
	private val leftExtensionSource = Rect(0, 0, 720, 960)
	private val rightExtensionSource = Rect(720, 0, 1440, 960)
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val animals = VillageAnimalsLayer()
	private val walker = LoneTreeWalkerLayer()
	private val wetPath = WetDirtPath(WetPathKind.VILLAGE)
	private val windowPath = Path()
	private val panePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFDD8A.toInt() }
	private val mullionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = 0xFF5C3E22.toInt()
		style = Paint.Style.STROKE
	}

	private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xB8FFE094.toInt(), 0x68FFC66C, 0x26FFB252, 0x00FFB252),
			floatArrayOf(0f, 0.34f, 0.68f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	private val smokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		shader = RadialGradient(
			0f,
			0f,
			1f,
			intArrayOf(0xDEFFFFFF.toInt(), 0x82FFFFFF.toInt(), 0x28FFFFFF, 0x00FFFFFF),
			floatArrayOf(0f, 0.38f, 0.74f, 1f),
			Shader.TileMode.CLAMP
		)
	}

	private var cachedWidth = 0f
	private var cachedHeight = 0f
	private var cachedSmokeTint = 0
	private var lastSmokeSeconds = Float.NaN
	private var smoothedWind = 0f

	fun isSceneReady(season: TreeSeason) = synchronized(prepared) { prepared.containsKey(concreteSeason(season)) }

	fun isTextureReady(season: TreeSeason, wetPathNeeded: Boolean = false) = isSceneReady(season) && (!wetPathNeeded || wetPath.isReady)

	fun prewarm(season: TreeSeason, wetPathNeeded: Boolean = false) {
		val selected = concreteSeason(season)
		if (!isSceneReady(selected)) {
			prewarmSeason(selected)
		}

		if (wetPathNeeded) {
			wetPath.prewarm()
		}
	}

	private fun prewarmSeason(selected: TreeSeason) {
		synchronized(prewarmLock) {
			if (isSceneReady(selected)) {
				return
			}

			val resourcesForSeason = resourcesForSeason(selected)
			val options = BitmapFactory.Options().apply { inScaled = false }
			val scene = checkNotNull(BitmapFactory.decodeResource(resources, resourcesForSeason[0], options))
			val extension = checkNotNull(BitmapFactory.decodeResource(resources, resourcesForSeason[1], options))
			val artwork = Artwork(scene, extension, grandparents)

			synchronized(prepared) {
				prepared[selected] = artwork
				if (prepared.size > 2) {
					prepared.remove(prepared.keys.iterator().next())
				}
			}
		}
	}

	private fun resourcesForSeason(season: TreeSeason) = when (season) {
		TreeSeason.AUTO, TreeSeason.SPRING -> intArrayOf(R.drawable.village_scene_spring, R.drawable.village_extension_spring)
		TreeSeason.SUMMER -> intArrayOf(R.drawable.village_scene_summer, R.drawable.village_extension_summer)
		TreeSeason.AUTUMN -> intArrayOf(R.drawable.village_scene_autumn, R.drawable.village_extension_autumn)
		TreeSeason.WINTER -> intArrayOf(R.drawable.village_scene_winter, R.drawable.village_extension_winter)
	}

	fun draw(canvas: Canvas, width: Float, height: Float, params: SceneParams, timeSeconds: Float = 0f, animationSeconds: Double = timeSeconds.toDouble()) {
		if (params.backdropScene != BackdropScene.VILLAGE || width <= 0f || height <= 0f) {
			return
		}

		val artwork = synchronized(prepared) { prepared[concreteSeason(params.treeSeason)] } ?: return
		updateDestinations(width, height)

		lighting.applyTo(paint, params)
		val visibleBottom = height + height * params.sceneryVerticalOffset
		val tileWidth = sceneDestination.width() * 0.5f
		var edge = sceneDestination.left
		var mirrored = false
		while (edge > 0f) {
			extensionDestination.set(edge - tileWidth, sceneDestination.top, edge, height)
			drawExtension(canvas, artwork.extension, leftExtensionSource, mirrored, visibleBottom)
			edge -= tileWidth
			mirrored = !mirrored
		}

		edge = sceneDestination.right
		mirrored = false
		while (edge < width) {
			extensionDestination.set(edge, sceneDestination.top, edge + tileWidth, height)
			drawExtension(canvas, artwork.extension, rightExtensionSource, mirrored, visibleBottom)
			edge += tileWidth
			mirrored = !mirrored
		}

		canvas.drawGround(artwork.scene, null, sceneDestination, paint, visibleBottom)
		if (wetPathStrength(params) > 0f) {
			wetPath.draw(canvas, sceneDestination, visibleBottom, params, paint.colorFilter, rainClip, cachedHeight)
		}

		drawChimneySmoke(canvas, params, timeSeconds)
		drawWindowLights(canvas, params)
		if (params.villageGrandparentsEnabled && params.precipitation == null && !params.thunder) {
			val daylight = customDaylightStrength(params.dayPhase, params.celestialProgress)
			val visibility = daylight * (1f - smoothStep(0.35f, 0.65f, effectiveFogDensity(params)))
			if (visibility > 0f) {
				paint.alpha = (visibility * 255f).roundToInt()
				canvas.drawBitmap(artwork.grandparents, null, benchDestination, paint)
				paint.alpha = 255
			}
		}

		if (params.loneTreeWalkerEnabled) {
			walker.prepare(height, sceneDestination, params, timeSeconds, paint.colorFilter, animationSeconds = animationSeconds)
			walker.drawFootprints(canvas, sceneDestination)
			walker.drawFigure(canvas, sceneDestination, params)
		}

		animals.draw(canvas, sceneDestination, params, timeSeconds, paint.colorFilter)
	}

	private fun drawChimneySmoke(canvas: Canvas, params: SceneParams, timeSeconds: Float) {
		if (villageChimneySmokeStrength(params, 0f) <= 0f) {
			lastSmokeSeconds = Float.NaN

			return
		}

		val targetWind = effectiveSmokeWind(params)
		// Slew smoothly during forward animation so wind changes bend plumes and adjust opacity gradually; snap when frozen or reset.
		smoothedWind = if (lastSmokeSeconds.isNaN() || timeSeconds <= lastSmokeSeconds) {
			targetWind
		} else {
			val delta = timeSeconds - lastSmokeSeconds
			smoothedWind + (targetWind - smoothedWind) * minOf(1f, delta * WIND_SLEW_RATE)
		}

		lastSmokeSeconds = timeSeconds
		val strength = villageChimneySmokeStrength(params, smoothedWind)
		if (strength <= 0f) {
			return
		}

		updateSmokeTint(smokeTintColor(params))

		val sceneLeft = sceneDestination.left
		val sceneTop = sceneDestination.top
		val scaleX = sceneDestination.width() / ART_WIDTH
		val scaleY = sceneDestination.height() / ART_HEIGHT

		for (chimney in villageChimneys) {
			drawChimneyPlume(
				canvas,
				chimney,
				sceneLeft + sceneDestination.width() * chimney.x,
				sceneTop + sceneDestination.height() * chimney.y,
				scaleX,
				scaleY,
				strength * chimney.weight,
				timeSeconds
			)
		}
	}

	private fun drawChimneyPlume(
		canvas: Canvas,
		chimney: VillageChimney,
		baseX: Float,
		baseY: Float,
		scaleX: Float,
		scaleY: Float,
		strength: Float,
		timeSeconds: Float
	) {
		val phaseOrigin = chimney.phaseOffset * TWO_PI
		val waveShift = timeSeconds * SMOKE_WAVE_SPEED
		val driftAmplitude = (SMOKE_BASE_DRIFT + SMOKE_WIND_DRIFT * smoothedWind) * chimney.scale

		for (puff in 0 until SMOKE_PUFF_COUNT) {
			val age = (timeSeconds / SMOKE_CYCLE_SECONDS + chimney.phaseOffset + puff / SMOKE_PUFF_COUNT.toFloat()).mod(1f)
			val envelope = smoothStep(0f, 0.14f, age) * (1f - smoothStep(0.26f, 1f, age))
			val alpha = (SMOKE_MAX_PUFF_ALPHA * strength * envelope).roundToInt().coerceIn(0, 255)
			if (alpha <= 0) {
				continue
			}

			val rise = SMOKE_MAX_RISE * chimney.scale * age.pow(0.84f)
			val drift = driftAmplitude * age * age
			val curl = (3.2f + 10.5f * age) * chimney.scale * sin(age * 5.4f - waveShift + phaseOrigin) * smoothStep(0.04f, 0.34f, age)
			val micro = 1.1f * chimney.scale * sin(puff * GOLDEN_ANGLE_RADIANS) * age
			val radius = (SMOKE_START_RADIUS + (SMOKE_END_RADIUS - SMOKE_START_RADIUS) * age.pow(0.9f)) * chimney.scale
			val rx = radius * (1f + 0.50f * age + 0.42f * smoothedWind * age) * scaleX
			val ry = radius * (0.88f - 0.14f * age) * scaleY

			smokePaint.alpha = alpha
			canvas.withTranslation(baseX + (drift + curl + micro) * scaleX, baseY - rise * scaleY) {
				canvas.scale(rx, ry)
				canvas.drawCircle(0f, 0f, 1f, smokePaint)
			}
		}
	}

	private fun updateSmokeTint(tint: Int) {
		if (tint == cachedSmokeTint) {
			return
		}

		smokePaint.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY)
		cachedSmokeTint = tint
	}

	private fun smokeTintColor(params: SceneParams): Int {
		val night = sceneryNightStrength(params)
		val overcast = overcastAmount(params)
		val warmth = when (params.dayPhase) {
			DayPhase.DAWN -> dawnSunriseStrength(params.celestialProgress) * (1f - dawnDaylightStrength(params.celestialProgress))
			DayPhase.DUSK -> duskWarmStrength(params.celestialProgress) * (1f - night)
			DayPhase.DAY, DayPhase.NIGHT -> 0f
		} * (1f - overcast)

		val overcastMix = overcast * 0.65f
		val dayRed = SMOKE_DAY_RED + (SMOKE_OVERCAST_RED - SMOKE_DAY_RED) * overcastMix
		val dayGreen = SMOKE_DAY_GREEN + (SMOKE_OVERCAST_GREEN - SMOKE_DAY_GREEN) * overcastMix
		val dayBlue = SMOKE_DAY_BLUE + (SMOKE_OVERCAST_BLUE - SMOKE_DAY_BLUE) * overcastMix

		val warmMix = warmth * 0.6f
		val litRed = dayRed + (SMOKE_WARM_RED - dayRed) * warmMix
		val litGreen = dayGreen + (SMOKE_WARM_GREEN - dayGreen) * warmMix
		val litBlue = dayBlue + (SMOKE_WARM_BLUE - dayBlue) * warmMix

		val nightScale = 0.35f + 0.65f * params.nightBrightnessScale.coerceIn(0f, 1f)
		val red = (litRed + (SMOKE_NIGHT_RED * nightScale - litRed) * night).roundToInt().coerceIn(0, 255)
		val green = (litGreen + (SMOKE_NIGHT_GREEN * nightScale - litGreen) * night).roundToInt().coerceIn(0, 255)
		val blue = (litBlue + (SMOKE_NIGHT_BLUE * nightScale - litBlue) * night).roundToInt().coerceIn(0, 255)

		return Color.rgb(red, green, blue)
	}

	private fun drawWindowLights(canvas: Canvas, params: SceneParams) {
		val strength = villageWindowGlowStrength(params)
		if (strength <= 0f) {
			return
		}

		val sceneLeft = sceneDestination.left
		val sceneTop = sceneDestination.top
		val sceneWidth = sceneDestination.width()
		val sceneHeight = sceneDestination.height()
		mullionPaint.strokeWidth = maxOf(1f, sceneWidth * 0.0014f)

		for (window in villageWindows) {
			val weighted = strength * window.weight
			val glowAlpha = (210f * weighted).roundToInt()
			if (glowAlpha > 0) {
				glowPaint.alpha = glowAlpha
				val cx = sceneLeft + sceneWidth * window.centerX
				val cy = sceneTop + sceneHeight * window.centerY
				val radius = maxOf(sceneWidth * window.radius * 4.5f, sceneHeight * 0.024f)
				canvas.withTranslation(cx, cy) {
					canvas.scale(radius, radius * 0.85f)
					canvas.drawCircle(0f, 0f, 1f, glowPaint)
				}
			}

			val paneAlpha = (242f * weighted).roundToInt()
			if (paneAlpha > 0) {
				val px0 = sceneLeft + sceneWidth * window.x0
				val py0 = sceneTop + sceneHeight * window.y0
				val px1 = sceneLeft + sceneWidth * window.x1
				val py1 = sceneTop + sceneHeight * window.y1
				val px2 = sceneLeft + sceneWidth * window.x2
				val py2 = sceneTop + sceneHeight * window.y2
				val px3 = sceneLeft + sceneWidth * window.x3
				val py3 = sceneTop + sceneHeight * window.y3

				windowPath.rewind()
				windowPath.moveTo(px0, py0)
				windowPath.lineTo(px1, py1)
				windowPath.lineTo(px2, py2)
				windowPath.lineTo(px3, py3)
				windowPath.close()

				panePaint.alpha = paneAlpha
				canvas.drawPath(windowPath, panePaint)

				mullionPaint.alpha = (185f * weighted).roundToInt()
				canvas.drawLine((px0 + px1) * 0.5f, (py0 + py1) * 0.5f, (px3 + px2) * 0.5f, (py3 + py2) * 0.5f, mullionPaint)
				canvas.drawLine((px0 + px3) * 0.5f, (py0 + py3) * 0.5f, (px1 + px2) * 0.5f, (py1 + py2) * 0.5f, mullionPaint)
			}
		}
	}

	private fun updateDestinations(width: Float, height: Float) {
		if (width != cachedWidth || height != cachedHeight) {
			val scale = height / 2560f
			val sceneWidth = minOf(width, ART_WIDTH * scale)
			val sceneLeft = (width - sceneWidth) * 0.5f
			sceneDestination.set(sceneLeft, 1600f * scale, sceneLeft + sceneWidth, height)
			val benchScale = minOf(sceneWidth / ART_WIDTH, scale) * 0.86f
			val center = sceneLeft + sceneWidth * 0.69f
			val bottom = sceneDestination.top + sceneDestination.height() * 0.41f
			benchDestination.set(center - 64f * benchScale, bottom - 96f * benchScale, center + 64f * benchScale, bottom)
			cachedWidth = width
			cachedHeight = height
		}
	}

	private fun drawExtension(canvas: Canvas, extension: Bitmap, source: Rect, mirrored: Boolean, visibleBottom: Float) {
		if (mirrored) {
			val saveCount = canvas.save()
			canvas.scale(-1f, 1f, extensionDestination.centerX(), 0f)
			canvas.drawGround(extension, source, extensionDestination, paint, visibleBottom)
			canvas.restoreToCount(saveCount)
		} else {
			canvas.drawGround(extension, source, extensionDestination, paint, visibleBottom)
		}
	}

	private fun smoothStep(start: Float, end: Float, value: Float): Float {
		val u = ((value - start) / (end - start)).coerceIn(0f, 1f)

		return u * u * (3f - 2f * u)
	}

	private class Artwork(val scene: Bitmap, val extension: Bitmap, val grandparents: Bitmap)

	private companion object {
		const val ART_WIDTH = 1440f
		const val ART_HEIGHT = 960f
		const val SMOKE_PUFF_COUNT = 16
		const val SMOKE_CYCLE_SECONDS = 7.6f
		const val SMOKE_WAVE_SPEED = 0.72f
		const val SMOKE_MAX_RISE = 126f
		const val SMOKE_BASE_DRIFT = 16f
		const val SMOKE_WIND_DRIFT = 66f
		const val SMOKE_START_RADIUS = 3.8f
		const val SMOKE_END_RADIUS = 19.5f
		const val SMOKE_MAX_PUFF_ALPHA = 56f
		const val WIND_SLEW_RATE = 1.5f
		const val TWO_PI = (PI * 2.0).toFloat()
		const val GOLDEN_ANGLE_RADIANS = 2.39996f
		const val SMOKE_DAY_RED = 234f
		const val SMOKE_DAY_GREEN = 238f
		const val SMOKE_DAY_BLUE = 242f
		const val SMOKE_OVERCAST_RED = 198f
		const val SMOKE_OVERCAST_GREEN = 206f
		const val SMOKE_OVERCAST_BLUE = 214f
		const val SMOKE_WARM_RED = 248f
		const val SMOKE_WARM_GREEN = 216f
		const val SMOKE_WARM_BLUE = 188f
		const val SMOKE_NIGHT_RED = 156f
		const val SMOKE_NIGHT_GREEN = 174f
		const val SMOKE_NIGHT_BLUE = 198f

		val prewarmLock = Any()
		val grandparents by lazy { villageGrandparentsSprite() }
		val prepared = LinkedHashMap<TreeSeason, Artwork>(4, 0.75f, true)

		fun concreteSeason(season: TreeSeason) = if (season == TreeSeason.AUTO) { TreeSeason.SPRING } else { season }
	}
}

/** Normalized cottage window coordinates emitted by `scripts/generate-village.py` for dusk and night glow. */
internal val villageWindows = listOf(
	VillageWindow(0.13212f, 0.21500f, 0.12322f, 0.21279f, 0.12322f, 0.22363f, 0.13212f, 0.22584f, 0.12767f, 0.21932f, 0.00530f, 0.92f),
	VillageWindow(0.52509f, 0.20174f, 0.51582f, 0.20325f, 0.51582f, 0.21904f, 0.52509f, 0.21753f, 0.52046f, 0.21039f, 0.00740f, 1.00f),
	VillageWindow(0.50908f, 0.20435f, 0.49981f, 0.20587f, 0.49981f, 0.22165f, 0.50908f, 0.22014f, 0.50444f, 0.21300f, 0.00740f, 0.85f),
	VillageWindow(0.46412f, 0.20339f, 0.45574f, 0.20190f, 0.45574f, 0.21769f, 0.46412f, 0.21918f, 0.45993f, 0.21054f, 0.00635f, 0.92f),
	VillageWindow(0.88754f, 0.21903f, 0.87652f, 0.22103f, 0.87652f, 0.23409f, 0.88754f, 0.23210f, 0.88203f, 0.22656f, 0.00745f, 1.00f),
	VillageWindow(0.84032f, 0.21915f, 0.83070f, 0.21730f, 0.83070f, 0.22891f, 0.84032f, 0.23076f, 0.83551f, 0.22403f, 0.00581f, 0.92f),
	VillageWindow(0.23413f, 0.26257f, 0.25053f, 0.26525f, 0.25053f, 0.28483f, 0.23413f, 0.28215f, 0.24233f, 0.27370f, 0.01106f, 1.00f),
	VillageWindow(0.30436f, 0.26330f, 0.31556f, 0.26149f, 0.31556f, 0.27889f, 0.30436f, 0.28070f, 0.30996f, 0.27109f, 0.00764f, 0.92f),
	VillageWindow(0.32116f, 0.26058f, 0.33096f, 0.25900f, 0.33096f, 0.27640f, 0.32116f, 0.27798f, 0.32606f, 0.26849f, 0.00720f, 0.92f),
	VillageWindow(0.72954f, 0.28002f, 0.71407f, 0.28261f, 0.71407f, 0.30088f, 0.72954f, 0.29829f, 0.72181f, 0.29045f, 0.01040f, 1.00f),
	VillageWindow(0.65601f, 0.27926f, 0.64576f, 0.27751f, 0.64576f, 0.29375f, 0.65601f, 0.29550f, 0.65089f, 0.28651f, 0.00704f, 0.92f)
)

/** Normalized chimney flue coordinates emitted by `scripts/generate-village.py` for built-in wisps. */
internal val villageChimneys = listOf(
	VillageChimney(0.49389f, 0.12589f, 0.74f, 0.72f, 0.37f),
	VillageChimney(0.28734f, 0.16960f, 0.90f, 1.00f, 0.00f),
	VillageChimney(0.68326f, 0.19283f, 0.87f, 0.88f, 0.64f)
)

/** Continuous twilight and night intensity for cottage window lights, attenuated by night brightness and fog. */
internal fun villageWindowGlowStrength(params: SceneParams): Float {
	val night = sceneryNightStrength(params)
	val strength = if (params.dayPhase == DayPhase.DUSK) {
		0.22f * duskWarmStrength(params.celestialProgress) + 0.78f * night
	} else {
		night
	}

	val brightness = 1f - night * (1f - params.nightBrightnessScale.coerceIn(0f, 1f))

	return (strength * brightness * (1f - effectiveFogDensity(params).coerceIn(0f, 1f))).coerceIn(0f, 1f)
}

internal fun effectiveSmokeWind(params: SceneParams) =
	(params.windFactor.coerceIn(0f, 1f) * params.windScale.coerceIn(0f, 2f)).coerceIn(0f, 2f)

/** Built-in cottage chimney wisp intensity: strongest in winter and calm or snowy weather, suppressed in rain or storms. */
internal fun villageChimneySmokeStrength(params: SceneParams, effectiveWind: Float = effectiveSmokeWind(params)): Float {
	if (params.thunder) {
		return 0f
	}

	val precipitation = params.precipitation
	if (precipitation != null && precipitation.kind != PrecipitationKind.SNOW) {
		return 0f
	}

	val season = when (params.treeSeason) {
		TreeSeason.WINTER -> 1f
		TreeSeason.AUTUMN -> 0.78f
		TreeSeason.AUTO, TreeSeason.SPRING -> 0.58f
		TreeSeason.SUMMER -> 0.38f
	}

	val night = sceneryNightStrength(params)
	val nightBrightness = 1f - night * (1f - params.nightBrightnessScale.coerceIn(0f, 1f))
	val nightSoftening = 1f - 0.20f * night
	val snowAttenuation = if (precipitation != null) { 1f - 0.25f * precipitation.severity.coerceIn(0f, 1f) } else { 1f }
	val fogAttenuation = 1f - effectiveFogDensity(params).coerceIn(0f, 1f)
	val windAttenuation = 1f - 0.42f * (effectiveWind.coerceIn(0f, 2f) * 0.5f)

	return (season * nightBrightness * nightSoftening * snowAttenuation * fogAttenuation * windAttenuation).coerceIn(0f, 1f)
}
