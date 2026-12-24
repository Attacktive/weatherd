package xyz.attacktive.weatherd.domain.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

internal enum class AnimalPosture {
	RESTING,
	SITTING,
	WALKING,
	STRETCHING,
	PLAYING,
	SNIFFING
}

internal class VillageAnimalPose {
	var x = 0f
	var y = 0f
	var facing = 1f
	var depthScale = 1f
	var moveDirX = 0f
	var moveDirY = 0f
	var posture = AnimalPosture.SITTING
	var sitBlend = 1f
	var restBlend = 0f
	var sniffBlend = 0f
	var bowBlend = 0f
	var strideBlend = 0f
	var tailAngle = 0f
	var stridePhase = 0f
	var headNod = 0f
	var blink = 0f
	var earTwitch = 0f
	var breath = 0f
}

/** Visibility factor in `[0, 1]` for the Village cat and dog; shelters indoors in rain, sleet, thunder, or heavy fog. */
internal fun villageAnimalsVisibility(params: SceneParams): Float {
	if (params.backdropScene != BackdropScene.VILLAGE || !params.villageAnimalsEnabled || params.thunder) {
		return 0f
	}

	val precipitation = params.precipitation
	if (precipitation != null && precipitation.kind != PrecipitationKind.SNOW) {
		return 0f
	}

	val fog = effectiveFogDensity(params).coerceIn(0f, 1f)
	if (fog >= ANIMAL_FOG_HIDE) {
		return 0f
	}

	if (fog <= ANIMAL_FOG_FADE_START) {
		return 1f
	}

	val u = (fog - ANIMAL_FOG_FADE_START) / (ANIMAL_FOG_HIDE - ANIMAL_FOG_FADE_START)

	return 1f - u * u * (3f - 2f * u)
}

/** Projected head X coordinate in 1440x960 scene art units, shared by the renderer and turn-continuity tests. */
internal fun projectedHeadArtX(pose: VillageAnimalPose, isDog: Boolean): Float {
	val sign = facingSign(pose.facing)
	val side = abs(pose.facing).coerceIn(0f, 1f)
	val localX = localHeadX(pose, side, isDog)

	return pose.x * ART_WIDTH + sign * pose.depthScale * localX
}

/** Projected paw coordinates `(x, y)` in 1440x960 scene art units, shared by the renderer and stance-contact tests. */
internal fun projectedPawArtPosition(pose: VillageAnimalPose, isDog: Boolean, isFront: Boolean, isNear: Boolean, out: FloatArray) {
	val sign = facingSign(pose.facing)
	val side = abs(pose.facing).coerceIn(0f, 1f)
	localPawPosition(pose, side, isDog, isFront, isNear, out)
	out[0] = pose.x * ART_WIDTH + sign * pose.depthScale * out[0]
	out[1] = pose.y * ART_HEIGHT + pose.depthScale * out[1]
}

/** Pure-JVM deterministic scheduler and stride-locked continuous kinematics for the Village cat and dog. */
internal class VillageAnimals {
	val cat = VillageAnimalPose()
	val dog = VillageAnimalPose()

	fun update(params: SceneParams, timeSeconds: Float) {
		val safeTime = if (timeSeconds.isFinite()) { timeSeconds } else { 0f }
		val restfulWeather = sceneryNightStrength(params) > RESTFUL_NIGHT_THRESHOLD || params.precipitation?.kind == PrecipitationKind.SNOW
		updateAnimal(cat, CAT_SPEC, safeTime, restfulWeather)
		updateAnimal(dog, DOG_SPEC, safeTime, restfulWeather)
	}

	private fun updateAnimal(pose: VillageAnimalPose, spec: AnimalSpec, timeSeconds: Float, restfulWeather: Boolean) {
		pose.breath = sin(timeSeconds * spec.breathFreq + spec.breathOffset)
		pose.blink = periodicPulse(timeSeconds + spec.blinkOffset, spec.blinkPeriod, spec.blinkDuration)

		if (restfulWeather) {
			applyRestfulPose(pose, spec, timeSeconds)

			return
		}

		val cycle = positiveMod(timeSeconds, CYCLE_SECONDS)
		val activeIndex = findBeatIndex(spec.beats, cycle)
		val active = spec.beats[activeIndex]
		val previous = spec.beats[(activeIndex - 1 + spec.beats.size) % spec.beats.size]
		val next = spec.beats[(activeIndex + 1) % spec.beats.size]
		val localTime = cycle - active.startTime

		applyPostureBlends(pose, active, previous, localTime, spec.isDog)
		applyLocomotion(pose, active, previous, next, localTime, spec.strideLength)
		if (spec.isDog) {
			updateDogExpression(pose, active.posture, timeSeconds)
		} else {
			updateCatExpression(pose, active.posture, timeSeconds)
		}
	}

	private fun applyRestfulPose(pose: VillageAnimalPose, spec: AnimalSpec, timeSeconds: Float) {
		pose.x = spec.homeX
		pose.y = spec.homeY
		pose.facing = spec.homeFacing
		pose.depthScale = depthScaleForY(spec.homeY)
		pose.moveDirX = 0f
		pose.moveDirY = 0f
		pose.posture = AnimalPosture.RESTING
		pose.sitBlend = 0f
		pose.restBlend = 1f
		pose.sniffBlend = 0f
		pose.bowBlend = 0f
		pose.strideBlend = 0f
		pose.stridePhase = 0f
		pose.headNod = 0f
		pose.earTwitch = 0f
		pose.tailAngle = spec.restTailAmp * sin(timeSeconds * spec.restTailFreq)
	}

	private fun applyPostureBlends(pose: VillageAnimalPose, active: AnimalBeat, previous: AnimalBeat, localTime: Float, isDog: Boolean) {
		val transition = smoothStep((localTime / TRANSITION_SECONDS).coerceIn(0f, 1f))
		val turnTransition = smoothStep((localTime / TURN_SECONDS).coerceIn(0f, 1f))

		pose.posture = active.posture
		pose.sitBlend = lerp(postureWeight(previous.posture, AnimalPosture.SITTING), postureWeight(active.posture, AnimalPosture.SITTING), transition)
		pose.restBlend = lerp(postureWeight(previous.posture, AnimalPosture.RESTING), postureWeight(active.posture, AnimalPosture.RESTING), transition)
		pose.sniffBlend = lerp(postureWeight(previous.posture, AnimalPosture.SNIFFING), postureWeight(active.posture, AnimalPosture.SNIFFING), transition)
		pose.facing = lerp(previous.facing, active.facing, turnTransition)
		pose.bowBlend = computeBowBlend(active, previous.posture, localTime, isDog)
	}

	private fun applyLocomotion(pose: VillageAnimalPose, active: AnimalBeat, previous: AnimalBeat, next: AnimalBeat, localTime: Float, strideLength: Float) {
		val progress = (localTime / active.duration).coerceIn(0f, 1f)
		val moving = active.isMoving
		val u = if (moving) { smoothStep(progress) } else { 0f }

		pose.x = lerp(active.startX, active.endX, u)
		pose.y = lerp(active.startY, active.endY, u)
		pose.depthScale = depthScaleForY(pose.y)
		pose.moveDirX = active.moveDirX
		pose.moveDirY = active.moveDirY
		pose.strideBlend = computeStrideBlend(active, previous, next, localTime)
		pose.stridePhase = if (moving) {
			active.startStridePhase + (active.distanceArt * u / strideLength) * TWO_PI
		} else {
			active.startStridePhase
		}
	}

	private fun computeStrideBlend(active: AnimalBeat, previous: AnimalBeat, next: AnimalBeat, localTime: Float): Float {
		if (!active.isMoving) {
			return 0f
		}

		val rampIn = if (sameDirection(active, previous)) { 1f } else { smoothStep((localTime / STRIDE_RAMP_SECONDS).coerceIn(0f, 1f)) }
		val rampOut = if (sameDirection(active, next)) { 1f } else { smoothStep(((active.duration - localTime) / STRIDE_RAMP_SECONDS).coerceIn(0f, 1f)) }

		return minOf(rampIn, rampOut)
	}

	private fun sameDirection(first: AnimalBeat, second: AnimalBeat) = first.isMoving && second.isMoving && (first.moveDirX * second.moveDirX + first.moveDirY * second.moveDirY) >= 0.999f

	private fun computeBowBlend(active: AnimalBeat, previousPosture: AnimalPosture, localTime: Float, isDog: Boolean): Float {
		if (active.posture != AnimalPosture.STRETCHING && active.posture != AnimalPosture.PLAYING) {
			return 0f
		}

		val isStretch = active.posture == AnimalPosture.STRETCHING
		val delay = bowDelay(isStretch, previousPosture)
		val waves = if (!isStretch && isDog) { 2f } else { 1f }
		val span = maxOf(0.5f, active.duration - delay)
		val bowU = ((localTime - delay) / span).coerceIn(0f, 1f)

		return 0.5f * (1f - cos(bowU * waves * TWO_PI))
	}

	private fun bowDelay(isStretch: Boolean, previousPosture: AnimalPosture): Float {
		if (isStretch) {
			return if (previousPosture == AnimalPosture.SITTING || previousPosture == AnimalPosture.RESTING) { 0.55f } else { 0.15f }
		}

		return if (previousPosture == AnimalPosture.SITTING || previousPosture == AnimalPosture.SNIFFING) { 0.45f } else { 0.10f }
	}

	private fun updateDogExpression(pose: VillageAnimalPose, posture: AnimalPosture, timeSeconds: Float) {
		pose.earTwitch = 0f
		when (posture) {
			AnimalPosture.SITTING -> {
				pose.tailAngle = 0.54f * sin(timeSeconds * 4.0f) * (0.45f + 0.55f * smoothPulse(sin(timeSeconds * 0.65f)))
				pose.headNod = 0.52f * sin(timeSeconds * 0.90f + 0.4f)
			}

			AnimalPosture.WALKING -> {
				pose.tailAngle = 0.42f * sin(timeSeconds * 4.8f)
				pose.headNod = 0.32f * sin(pose.stridePhase) * pose.strideBlend
			}

			AnimalPosture.SNIFFING -> {
				pose.tailAngle = 0.52f * sin(timeSeconds * 5.2f)
				pose.headNod = 0.72f * sin(timeSeconds * 3.8f) * pose.sniffBlend
			}

			AnimalPosture.PLAYING -> {
				pose.tailAngle = 0.78f * sin(timeSeconds * 7.6f)
				pose.headNod = 0.38f * sin(timeSeconds * 3.2f)
			}

			AnimalPosture.STRETCHING, AnimalPosture.RESTING -> {
				pose.tailAngle = 0.14f * sin(timeSeconds * 1.1f)
				pose.headNod = 0.10f * sin(timeSeconds * 0.45f)
			}
		}
	}

	private fun updateCatExpression(pose: VillageAnimalPose, posture: AnimalPosture, timeSeconds: Float) {
		pose.earTwitch = catEarTwitch(posture, timeSeconds)
		when (posture) {
			AnimalPosture.SITTING -> {
				pose.tailAngle = 0.54f * sin(timeSeconds * 1.55f) + 0.16f * sin(timeSeconds * 3.1f + 0.5f)
				pose.headNod = 0.48f * sin(timeSeconds * 0.75f)
			}

			AnimalPosture.STRETCHING -> {
				pose.tailAngle = 0.24f * sin(timeSeconds * 1.8f) + 0.30f * pose.bowBlend
				pose.headNod = -0.35f * pose.bowBlend
			}

			AnimalPosture.WALKING -> {
				pose.tailAngle = 0.40f * sin(timeSeconds * 2.2f)
				pose.headNod = 0.24f * sin(pose.stridePhase) * pose.strideBlend
			}

			AnimalPosture.PLAYING -> {
				pose.tailAngle = 0.68f * sin(timeSeconds * 4.4f)
				pose.headNod = 0.32f * sin(timeSeconds * 2.8f)
			}

			AnimalPosture.SNIFFING -> {
				pose.tailAngle = 0.36f * sin(timeSeconds * 2.1f)
				pose.headNod = 0.60f * sin(timeSeconds * 3.2f) * pose.sniffBlend
			}

			AnimalPosture.RESTING -> {
				pose.tailAngle = 0.14f * sin(timeSeconds * 0.8f)
				pose.headNod = 0f
			}
		}
	}

	private fun catEarTwitch(posture: AnimalPosture, timeSeconds: Float) = when (posture) {
		AnimalPosture.SITTING, AnimalPosture.PLAYING -> periodicPulse(timeSeconds, 6.1f, 0.32f)
		AnimalPosture.WALKING -> periodicPulse(timeSeconds + 1.4f, 7.1f, 0.28f)
		else -> 0f
	}

	private fun findBeatIndex(beats: Array<AnimalBeat>, cycle: Float): Int {
		for (index in beats.indices) {
			if (cycle < beats[index].endTime) {
				return index
			}
		}

		return beats.lastIndex
	}

	private fun postureWeight(actual: AnimalPosture, target: AnimalPosture) = if (actual == target) { 1f } else { 0f }

	private fun depthScaleForY(y: Float): Float {
		val t = ((y - DEPTH_NEAR_START_Y) / (DEPTH_NEAR_END_Y - DEPTH_NEAR_START_Y)).coerceIn(0f, 1f)

		return lerp(DEPTH_MIN_SCALE, DEPTH_MAX_SCALE, t)
	}

	private fun periodicPulse(timeSeconds: Float, period: Float, duration: Float): Float {
		val local = positiveMod(timeSeconds, period)
		if (local >= duration) {
			return 0f
		}

		return sin((local / duration) * PI.toFloat())
	}

	private fun positiveMod(value: Float, modulus: Float): Float {
		val remainder = value % modulus

		return if (remainder < 0f) { remainder + modulus } else { remainder }
	}

	private fun smoothStep(t: Float): Float {
		val u = t.coerceIn(0f, 1f)

		return u * u * (3f - 2f * u)
	}

	private fun smoothPulse(wave: Float) = ((wave + 1f) * 0.5f).coerceIn(0f, 1f)
}

internal class VillageAnimalsLayer {
	private val state = VillageAnimals()
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
		strokeJoin = Paint.Join.ROUND
	}

	private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}

	private val bodyPath = Path()
	private val detailPath = Path()
	private val tailPath = Path()
	private val earPath = Path()
	private val oval = RectF()
	private val pawBuffer = FloatArray(2)
	private val anchors = RigAnchors()

	fun draw(canvas: Canvas, sceneDestination: RectF, params: SceneParams, timeSeconds: Float, lighting: ColorFilter?) {
		val visibility = villageAnimalsVisibility(params)
		if (visibility <= 0f || sceneDestination.width() <= 0f || sceneDestination.height() <= 0f) {
			return
		}

		state.update(params, timeSeconds)
		val baseScale = minOf(sceneDestination.width() / ART_WIDTH, sceneDestination.height() / ART_HEIGHT)
		val night = sceneryNightStrength(params)
		val nightBrightness = 1f - night * (1f - params.nightBrightnessScale.coerceIn(0f, 1f))
		val windowGlow = villageWindowGlowStrength(params)
		val shadowAlpha = (SHADOW_MAX_ALPHA * nightBrightness * (1f - 0.45f * night)).roundToInt().coerceIn(0, 255)

		fillPaint.colorFilter = lighting
		strokePaint.colorFilter = lighting

		if (state.cat.y <= state.dog.y) {
			drawCat(canvas, sceneDestination, baseScale, visibility, shadowAlpha, windowGlow)
			drawDog(canvas, sceneDestination, baseScale, visibility, shadowAlpha, windowGlow)
		} else {
			drawDog(canvas, sceneDestination, baseScale, visibility, shadowAlpha, windowGlow)
			drawCat(canvas, sceneDestination, baseScale, visibility, shadowAlpha, windowGlow)
		}
	}

	private fun drawCat(canvas: Canvas, scene: RectF, baseScale: Float, visibility: Float, shadowAlpha: Int, windowGlow: Float) {
		val pose = state.cat
		val x = scene.left + scene.width() * pose.x
		val y = scene.top + scene.height() * pose.y
		val scale = baseScale * pose.depthScale

		val layerSave = saveAnimalLayer(canvas, x, y, scale, CAT_LAYER_HALF_WIDTH, CAT_LAYER_TOP, CAT_LAYER_BOTTOM, visibility)
		val save = canvas.save()
		canvas.translate(x, y)
		canvas.scale(scale * facingSign(pose.facing), scale)
		drawCatRig(canvas, pose, abs(pose.facing).coerceIn(0f, 1f), shadowAlpha, windowGlow)
		canvas.restoreToCount(save)
		if (layerSave >= 0) {
			canvas.restoreToCount(layerSave)
		}
	}

	private fun drawCatRig(canvas: Canvas, pose: VillageAnimalPose, side: Float, shadowAlpha: Int, windowGlow: Float) {
		val alpha = 255
		val sit = pose.sitBlend
		val rest = pose.restBlend
		val stand = (1f - sit - rest).coerceIn(0f, 1f)
		val sniff = pose.sniffBlend * stand
		val bow = pose.bowBlend * stand
		val stride = pose.strideBlend * stand
		val breath = pose.breath * (0.45f * sit + 0.55f * rest)
		val bob = abs(sin(pose.stridePhase)) * 0.85f * stride

		anchors.side = side
		anchors.hipX = ((-9.2f) * stand + (-5.2f) * sit + (-6.6f) * rest) * side
		anchors.hipY = (-13.0f - bow * 6.0f + sniff * 0.4f) * stand + (-6.2f) * sit + (-5.4f) * rest - bob - breath * 0.5f
		anchors.chestX = ((8.4f - sniff * 0.6f) * stand + (2.6f) * sit + (4.5f) * rest) * side
		anchors.chestY = (-13.4f + bow * 7.6f + sniff * 2.4f) * stand + (-15.8f) * sit + (-5.6f) * rest - bob - breath * 0.8f
		anchors.headX = localHeadX(pose, side, isDog = false)
		anchors.headY = (-18.8f + bow * 8.4f + sniff * 10.8f) * stand + (-23.4f) * sit + (-6.6f) * rest - bob - breath * 0.5f + abs(pose.headNod) * 0.3f

		val shadowCx = (anchors.hipX + anchors.chestX) * 0.5f + bow * 1.8f * side
		val shadowRx = lerp(10.5f, 16.0f * stand + 13.5f * sit + 15.2f * rest + bow * 3.8f, side)
		drawShadow(canvas, shadowCx, 0.8f, shadowRx, 3.8f, shadowAlpha)

		val legAlpha = (alpha * (1f - rest * 0.92f)).roundToInt()
		drawCatLimbs(canvas, pose, isNear = false, alpha = legAlpha)
		drawCatTail(canvas, pose, alpha)
		drawCatTorso(canvas, pose, alpha)
		drawCatLimbs(canvas, pose, isNear = true, alpha = legAlpha)

		val closedEye = rest > 0.65f || bow > 0.55f || pose.blink > 0.55f
		drawCatHead(canvas, anchors.headX, anchors.headY, pose.earTwitch * side, closedEye, side, alpha)
		drawAnimalRim(canvas, hipOffsetY = 3.6f, midOffsetY = 6.5f, headOffsetY = 4.2f, windowGlow = windowGlow, width = 1.5f)
	}

	private fun drawCatTorso(canvas: Canvas, pose: VillageAnimalPose, alpha: Int) {
		val side = anchors.side
		val hipX = anchors.hipX
		val hipY = anchors.hipY
		val chestX = anchors.chestX
		val chestY = anchors.chestY
		val sit = pose.sitBlend
		val rest = pose.restBlend
		val stand = (1f - sit - rest).coerceIn(0f, 1f)
		val breath = pose.breath * (0.45f * sit + 0.55f * rest)
		val backDip = 2.6f * stand + 1.6f * sit + 3.4f * rest
		val bellyDrop = 5.4f * stand + 5.8f * sit + 5.6f * rest
		val midX = (hipX + chestX) * 0.5f
		val topMidY = (hipY + chestY) * 0.5f - 4.4f - backDip * 0.5f - breath * 0.4f
		val botMidY = (hipY + chestY) * 0.5f + bellyDrop
		val flankPad = lerp(6.0f, 4.6f + rest * 2.2f, side)
		val chestPad = lerp(6.0f, 3.4f + rest * 2.6f, side)

		bodyPath.rewind()
		bodyPath.moveTo(hipX - flankPad, hipY + 3.6f + sit * 2.4f + rest * 1.2f)
		bodyPath.cubicTo(hipX - flankPad - 0.6f, hipY - 5.4f - rest * 1.4f, midX - 2.0f * side, topMidY, chestX + chestPad, chestY - 2.6f - sit * 2.0f)
		bodyPath.cubicTo(chestX + chestPad + 1.2f, chestY + 4.8f + sit * 9.5f, midX + 2.5f * side, minOf(0.8f, botMidY), hipX - flankPad + 2.2f, minOf(0.8f, hipY + 5.6f + sit * 1.0f))
		bodyPath.close()
		setFill(CAT_COAT, alpha)
		canvas.drawPath(bodyPath, fillPaint)

		if (side > 0.25f) {
			val stripeAlpha = (alpha * 0.72f * ((side - 0.25f) / 0.75f)).roundToInt()
			setFill(CAT_SHADE, stripeAlpha)
			oval.set(midX - 5.8f * side, topMidY + 0.8f, midX - 1.8f * side, minOf(-0.6f, topMidY + 7.2f))
			canvas.drawOval(oval, fillPaint)
			oval.set(midX - 0.6f * side, topMidY + 0.6f, midX + 3.2f * side, minOf(-0.6f, topMidY + 6.8f))
			canvas.drawOval(oval, fillPaint)
		}

		val bibHalfW = lerp(4.2f, 3.1f, side)
		setFill(CAT_CREAM, alpha)
		oval.set(chestX - bibHalfW + 0.3f * side, chestY - 2.4f, chestX + bibHalfW + 0.3f * side, minOf(-0.4f, chestY + 6.6f))
		canvas.drawOval(oval, fillPaint)
	}

	private fun drawCatLimbs(canvas: Canvas, pose: VillageAnimalPose, isNear: Boolean, alpha: Int) {
		if (alpha <= 4) {
			return
		}

		val side = anchors.side
		val spreadSign = if (isNear) { 1f } else { -1f }
		val hindSpread = lerp(3.4f, 0.4f, side) * spreadSign
		val frontSpread = lerp(3.0f, 0.9f, side) * spreadSign
		drawCatLeg(canvas, pose, anchors.hipX + hindSpread * 0.7f, anchors.hipY + 2.3f, isFront = false, isNear = isNear, alpha = alpha)
		drawCatLeg(canvas, pose, anchors.chestX + frontSpread * 0.7f, anchors.chestY + 2.4f, isFront = true, isNear = isNear, alpha = alpha)
	}

	private fun drawCatLeg(canvas: Canvas, pose: VillageAnimalPose, rootX: Float, rootY: Float, isFront: Boolean, isNear: Boolean, alpha: Int) {
		val side = anchors.side
		val color = if (isNear) { CAT_COAT } else { CAT_SHADE }
		val width = if (isNear) { 2.9f } else { 2.7f }
		localPawPosition(pose, side, isDog = false, isFront = isFront, isNear = isNear, out = pawBuffer)
		drawLimb(canvas, rootX, rootY, pawBuffer[0], pawBuffer[1], width, color, alpha)
		if (isNear) {
			setFill(CAT_CREAM, alpha)
			canvas.drawCircle(pawBuffer[0] + 0.4f * side, pawBuffer[1] + 0.2f, if (isFront) { 1.55f } else { 1.5f }, fillPaint)
		}
	}

	private fun drawCatTail(canvas: Canvas, pose: VillageAnimalPose, alpha: Int) {
		val side = anchors.side
		val hipX = anchors.hipX
		val hipY = anchors.hipY
		val sit = pose.sitBlend
		val rest = pose.restBlend
		val stand = (1f - sit - rest).coerceIn(0f, 1f)
		val sniff = pose.sniffBlend * stand
		val bow = pose.bowBlend * stand
		val swayX = pose.tailAngle * (5.2f * stand + 6.5f * sit + 3.8f * rest) * side
		val swayY = abs(pose.tailAngle) * 2.0f * sit

		val rootX = hipX - (2.6f + rest * 2.0f) * side
		val rootY = hipY - 0.8f + sit * 2.5f + rest * 2.2f
		val c1x = ((-16.8f) * stand + (-15.5f) * sit + (-13.5f) * rest) * side + swayX * 0.4f
		val c1y = (hipY - 5.2f - bow * 2.0f) * stand + (-5.5f - swayY) * sit + 1.2f * rest
		val c2x = ((-17.2f) * stand + (-17.5f) * sit + (-3.0f) * rest) * side + swayX
		val c2y = (hipY - 13.8f - bow * 4.0f + sniff * 4.5f) * stand + (-14.5f) * sit + 2.4f * rest
		val tipX = ((-11.4f + bow * 2.2f - sniff * 4.8f) * stand + (-12.8f) * sit + 6.2f * rest) * side + swayX * 1.1f
		val tipY = (hipY - 17.0f - bow * 4.5f + sniff * 6.0f) * stand + (-21.5f + swayY * 0.6f) * sit + (-0.4f) * rest

		tailPath.rewind()
		tailPath.moveTo(rootX, rootY)
		tailPath.cubicTo(c1x, c1y, c2x, c2y, tipX, tipY)
		setStroke(if (rest > 0.5f) { CAT_HIGHLIGHT } else { CAT_COAT }, alpha, 3.2f)
		canvas.drawPath(tailPath, strokePaint)
		setFill(CAT_CREAM, alpha)
		canvas.drawCircle(tipX, tipY, 1.75f, fillPaint)
	}

	private fun drawCatHead(canvas: Canvas, headX: Float, headY: Float, earTwitch: Float, closedEye: Boolean, side: Float, alpha: Int) {
		val farEarX = headX + lerp(-4.0f, -4.3f, side)
		val nearEarX = headX + lerp(4.0f, 2.3f, side)
		drawCatEar(canvas, farEarX, headY - 3.5f, lerp(-2.2f, -2.4f, side) - earTwitch * 1.4f, -6.0f + earTwitch * 0.9f, alpha)
		drawCatEar(canvas, nearEarX, headY - 3.7f, 2.2f, -6.2f, alpha)

		setFill(CAT_COAT, alpha)
		oval.set(headX - 6.2f, headY - 5.0f, headX + 6.2f, headY + 4.8f)
		canvas.drawOval(oval, fillPaint)

		setFill(CAT_CREAM, alpha)
		oval.set(headX + lerp(-3.2f, 0.6f, side), headY - 0.5f, headX + lerp(3.2f, 6.1f, side), headY + 4.1f)
		canvas.drawOval(oval, fillPaint)

		setFill(CAT_NOSE, alpha)
		canvas.drawCircle(headX + 5.4f * side, headY + 0.8f, 1.0f, fillPaint)

		val eye1X = headX + lerp(2.2f, 2.5f, side)
		drawCatEye(canvas, eye1X, headY - 0.9f, closedEye, alpha)
		if (side < 0.72f) {
			val eye2X = headX + lerp(-2.2f, 1.0f, side)
			val eye2Alpha = (alpha * ((0.72f - side) / 0.32f).coerceIn(0f, 1f)).roundToInt()
			drawCatEye(canvas, eye2X, headY - 0.9f, closedEye, eye2Alpha)
		}
	}

	private fun drawCatEye(canvas: Canvas, x: Float, y: Float, closedEye: Boolean, alpha: Int) {
		if (alpha <= 0) {
			return
		}

		if (closedEye) {
			setStroke(CAT_EYE, alpha, 1.1f)
			canvas.drawLine(x - 1.1f, y + 0.2f, x + 1.1f, y + 0.5f, strokePaint)
		} else {
			setFill(CAT_EYE, alpha)
			canvas.drawCircle(x, y, 1.15f, fillPaint)
		}
	}

	private fun drawCatEar(canvas: Canvas, baseX: Float, baseY: Float, tipDx: Float, tipDy: Float, alpha: Int) {
		earPath.rewind()
		earPath.moveTo(baseX - 2.3f, baseY + 1.2f)
		earPath.lineTo(baseX + tipDx, baseY + tipDy)
		earPath.lineTo(baseX + 2.4f, baseY + 0.9f)
		earPath.close()
		setFill(CAT_COAT, alpha)
		canvas.drawPath(earPath, fillPaint)

		earPath.rewind()
		earPath.moveTo(baseX - 1.1f, baseY + 0.7f)
		earPath.lineTo(baseX + tipDx * 0.7f, baseY + tipDy * 0.72f)
		earPath.lineTo(baseX + 1.2f, baseY + 0.5f)
		earPath.close()
		setFill(CAT_NOSE, (alpha * 0.65f).roundToInt())
		canvas.drawPath(earPath, fillPaint)
	}

	private fun drawDog(canvas: Canvas, scene: RectF, baseScale: Float, visibility: Float, shadowAlpha: Int, windowGlow: Float) {
		val pose = state.dog
		val x = scene.left + scene.width() * pose.x
		val y = scene.top + scene.height() * pose.y
		val scale = baseScale * pose.depthScale

		val layerSave = saveAnimalLayer(canvas, x, y, scale, DOG_LAYER_HALF_WIDTH, DOG_LAYER_TOP, DOG_LAYER_BOTTOM, visibility)
		val save = canvas.save()
		canvas.translate(x, y)
		canvas.scale(scale * facingSign(pose.facing), scale)
		drawDogRig(canvas, pose, abs(pose.facing).coerceIn(0f, 1f), shadowAlpha, windowGlow)
		canvas.restoreToCount(save)
		if (layerSave >= 0) {
			canvas.restoreToCount(layerSave)
		}
	}

	private fun drawDogRig(canvas: Canvas, pose: VillageAnimalPose, side: Float, shadowAlpha: Int, windowGlow: Float) {
		val alpha = 255
		val sit = pose.sitBlend
		val rest = pose.restBlend
		val stand = (1f - sit - rest).coerceIn(0f, 1f)
		val sniff = pose.sniffBlend * stand
		val bow = pose.bowBlend * stand
		val stride = pose.strideBlend * stand
		val breath = pose.breath * (0.55f * sit + 0.65f * rest)
		val bob = abs(sin(pose.stridePhase)) * 1.35f * stride

		anchors.side = side
		anchors.hipX = ((-12.0f) * stand + (-7.2f) * sit + (-10.2f) * rest) * side
		anchors.hipY = (-17.5f - bow * 6.2f - sniff * 0.8f) * stand + (-8.2f) * sit + (-7.6f) * rest - bob - breath * 0.5f
		anchors.chestX = ((10.6f) * stand + (3.6f) * sit + (5.2f) * rest) * side
		anchors.chestY = (-17.8f + bow * 10.4f + sniff * 3.4f) * stand + (-21.4f) * sit + (-7.6f) * rest - bob - breath * 0.8f
		anchors.headX = localHeadX(pose, side, isDog = true)
		anchors.headY = (-24.8f + bow * 11.0f + sniff * 16.8f) * stand + (-31.6f) * sit + (-11.4f) * rest - bob - breath * 0.45f + abs(pose.headNod) * 0.35f

		val shadowCx = (anchors.hipX + anchors.chestX) * 0.5f + (bow * 1.5f + rest * 2.5f) * side
		val shadowRx = lerp(13.0f, 22.0f * stand + 18.5f * sit + 22.8f * rest + bow * 2.2f, side)
		drawShadow(canvas, shadowCx, 1.0f, shadowRx, 4.7f, shadowAlpha)

		val hindLegAlpha = (alpha * (1f - rest * 0.90f)).roundToInt()
		drawDogLimbs(canvas, pose, isNear = false, hindAlpha = hindLegAlpha)
		drawDogTail(canvas, pose, alpha)
		drawDogTorso(canvas, pose, alpha)
		drawDogLimbs(canvas, pose, isNear = true, hindAlpha = hindLegAlpha)

		val collarStartX = lerp(anchors.chestX - 4.6f, lerp(anchors.chestX - 1.2f, anchors.headX - 5.2f, 0.42f), side)
		val collarStartY = lerp(anchors.chestY - 2.4f, lerp(anchors.chestY - 3.6f, anchors.headY + 2.4f, 0.42f), side)
		val collarEndX = lerp(anchors.chestX + 4.6f, lerp(anchors.chestX + 4.4f, anchors.headX - 0.8f, 0.45f), side)
		val collarEndY = lerp(anchors.chestY - 2.4f, lerp(anchors.chestY - 0.4f, anchors.headY + 4.8f, 0.45f), side)
		drawDogCollar(canvas, collarStartX, collarStartY, collarEndX, collarEndY, alpha)
		drawDogHead(canvas, anchors.headX, anchors.headY, closedEye = rest > 0.65f || pose.blink > 0.55f, side = side, alpha = alpha)
		drawAnimalRim(canvas, hipOffsetY = 5.2f, midOffsetY = 8.2f, headOffsetY = 5.2f, windowGlow = windowGlow, width = 1.8f)
	}

	private fun drawDogTorso(canvas: Canvas, pose: VillageAnimalPose, alpha: Int) {
		val side = anchors.side
		val hipX = anchors.hipX
		val hipY = anchors.hipY
		val chestX = anchors.chestX
		val chestY = anchors.chestY
		val sit = pose.sitBlend
		val rest = pose.restBlend
		val breath = pose.breath * (0.55f * sit + 0.65f * rest)
		val midX = (hipX + chestX) * 0.5f
		val topMidY = (hipY + chestY) * 0.5f - 6.8f - rest * 1.2f - breath * 0.45f
		val botMidY = (hipY + chestY) * 0.5f + 6.6f + sit * 2.0f + rest * 1.8f
		val flankPad = lerp(7.4f, 4.6f + rest * 3.2f, side)
		val chestPad = lerp(7.4f, 4.0f + rest * 2.8f, side)

		bodyPath.rewind()
		bodyPath.moveTo(hipX - flankPad, hipY + 3.0f + sit * 4.0f + rest * 3.5f)
		bodyPath.cubicTo(hipX - flankPad - 0.6f, hipY - 7.0f, midX - 2.0f * side, topMidY, chestX + chestPad, chestY - 2.6f - sit * 2.5f)
		bodyPath.cubicTo(chestX + chestPad + 1.4f, chestY + 5.4f + sit * 13.0f, midX + 2.5f * side, minOf(1.0f, botMidY), hipX - flankPad + 2.8f, minOf(1.0f, hipY + 7.2f + sit * 1.0f))
		bodyPath.close()
		setFill(DOG_COAT, alpha)
		canvas.drawPath(bodyPath, fillPaint)

		if (side > 0.25f) {
			val saddleAlpha = (alpha * ((side - 0.25f) / 0.75f)).roundToInt()
			setFill(DOG_SADDLE, saddleAlpha)
			oval.set(hipX - (2.4f + rest * 1.5f) * side, topMidY + 0.6f, midX + 5.2f * side, minOf(-2.0f, topMidY + 9.2f))
			canvas.drawOval(oval, fillPaint)
		}

		val chestPatchHalfW = lerp(5.2f, 4.5f, side)
		setFill(DOG_CREAM, alpha)
		oval.set(chestX - chestPatchHalfW, chestY - 2.2f, chestX + chestPatchHalfW, minOf(-0.6f, chestY + 7.2f))
		canvas.drawOval(oval, fillPaint)
	}

	private fun drawDogLimbs(canvas: Canvas, pose: VillageAnimalPose, isNear: Boolean, hindAlpha: Int) {
		val side = anchors.side
		val spreadSign = if (isNear) { 1f } else { -1f }
		val hindSpread = lerp(4.2f, 0.8f, side) * spreadSign
		val frontSpread = lerp(3.8f, 1.0f, side) * spreadSign

		if (hindAlpha > 4) {
			drawDogLeg(canvas, pose, anchors.hipX + hindSpread * 0.6f, anchors.hipY + 3.2f, isFront = false, isNear = isNear, alpha = hindAlpha)
		}

		drawDogLeg(canvas, pose, anchors.chestX + frontSpread * 0.7f, anchors.chestY + 3.2f, isFront = true, isNear = isNear, alpha = 255)
	}

	private fun drawDogLeg(canvas: Canvas, pose: VillageAnimalPose, rootX: Float, rootY: Float, isFront: Boolean, isNear: Boolean, alpha: Int) {
		val side = anchors.side
		val color = if (isNear) { DOG_COAT } else { DOG_FAR_LEG }
		val width = if (!isNear) { 3.6f } else if (isFront) { 3.9f } else { 3.8f }
		localPawPosition(pose, side, isDog = true, isFront = isFront, isNear = isNear, out = pawBuffer)
		drawLimb(canvas, rootX, rootY, pawBuffer[0], pawBuffer[1], width, color, alpha)
		if (isNear) {
			setFill(DOG_CREAM, alpha)
			val pawOffset = if (isFront) { 0.6f } else { 0.5f }
			val pawRadius = if (isFront) { 2.0f } else { 1.9f }
			canvas.drawCircle(pawBuffer[0] + pawOffset * side, pawBuffer[1] + 0.3f, pawRadius, fillPaint)
		}
	}

	private fun drawDogTail(canvas: Canvas, pose: VillageAnimalPose, alpha: Int) {
		val side = anchors.side
		val hipX = anchors.hipX
		val hipY = anchors.hipY
		val sit = pose.sitBlend
		val rest = pose.restBlend
		val stand = (1f - sit - rest).coerceIn(0f, 1f)
		val sniff = pose.sniffBlend * stand
		val bow = pose.bowBlend * stand
		val wagX = pose.tailAngle * (4.0f * stand + 6.5f * sit + 3.2f * rest + 3.2f * bow) * side
		val wagY = pose.tailAngle * (4.8f * stand + 3.0f * sit + 3.8f * rest) + abs(pose.tailAngle) * 3.0f * bow

		tailPath.rewind()
		tailPath.moveTo(hipX - (3.6f + rest * 2.0f) * side, hipY - 0.6f + sit * 1.8f + rest * 2.6f)
		tailPath.quadTo(
			((-23.2f) * stand + (-20.5f) * sit + (-23.0f) * rest) * side + wagX * 0.48f,
			(hipY - 3.6f - bow * 3.5f - wagY * 0.8f) * stand + (-10.0f - wagY) * sit + (-3.0f - wagY) * rest,
			((-25.8f + bow * 3.8f + sniff * 2.2f) * stand + (-21.8f) * sit + (-24.6f) * rest) * side + wagX,
			(hipY - 8.6f - bow * 6.5f - sniff * 4.5f - wagY * 1.1f) * stand + (-18.0f - wagY) * sit + (-7.2f - wagY) * rest
		)
		setStroke(DOG_COAT, alpha, 4.2f)
		canvas.drawPath(tailPath, strokePaint)
	}

	private fun drawDogHead(canvas: Canvas, headX: Float, headY: Float, closedEye: Boolean, side: Float, alpha: Int) {
		// Far ear tucks behind the crown in profile and swings out symmetrically on the far cheek in front view.
		setFill(DOG_SADDLE, alpha)
		oval.set(headX + lerp(3.0f, -6.6f, side), headY - 5.6f, headX + lerp(7.6f, -1.2f, side), headY + 3.2f)
		canvas.drawOval(oval, fillPaint)

		setFill(DOG_COAT, alpha)
		oval.set(headX - 6.3f, headY - 6.0f, headX + 6.3f, headY + 5.2f)
		canvas.drawOval(oval, fillPaint)

		setFill(DOG_CREAM, alpha)
		oval.set(headX + lerp(-4.2f, 2.0f, side), headY - 1.8f, headX + lerp(4.2f, 11.8f, side), headY + 4.4f)
		canvas.drawOval(oval, fillPaint)

		setFill(DOG_SADDLE, alpha)
		oval.set(headX + lerp(-7.6f, -5.4f, side), headY - 5.6f, headX + lerp(-3.0f, 0.6f, side), headY + 3.6f)
		canvas.drawOval(oval, fillPaint)

		val noseCx = headX + 10.8f * side
		setFill(DOG_NOSE, alpha)
		oval.set(noseCx - 1.4f, headY - 1.4f, noseCx + 1.4f, headY + 1.2f)
		canvas.drawOval(oval, fillPaint)

		val eye1X = headX + lerp(2.4f, 3.5f, side)
		drawDogEye(canvas, eye1X, headY - 1.5f, closedEye, alpha)
		if (side < 0.72f) {
			val eye2X = headX + lerp(-2.4f, 1.5f, side)
			val eye2Alpha = (alpha * ((0.72f - side) / 0.32f).coerceIn(0f, 1f)).roundToInt()
			drawDogEye(canvas, eye2X, headY - 1.5f, closedEye, eye2Alpha)
		}
	}

	private fun drawDogEye(canvas: Canvas, x: Float, y: Float, closedEye: Boolean, alpha: Int) {
		if (alpha <= 0) {
			return
		}

		if (closedEye) {
			setStroke(DOG_NOSE, alpha, 1.2f)
			canvas.drawLine(x - 1.3f, y + 0.1f, x + 1.3f, y + 0.4f, strokePaint)
		} else {
			setFill(DOG_NOSE, alpha)
			canvas.drawCircle(x, y, 1.3f, fillPaint)
		}
	}

	private fun drawDogCollar(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, alpha: Int) {
		setStroke(DOG_COLLAR, alpha, 2.3f)
		canvas.drawLine(x0, y0, x1, y1, strokePaint)
	}

	private fun drawLimb(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int, alpha: Int) {
		setStroke(color, alpha, width)
		canvas.drawLine(x0, y0, x1, y1, strokePaint)
	}

	private fun drawShadow(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Int) {
		if (alpha <= 0) {
			return
		}

		shadowPaint.color = SHADOW_COLOR
		shadowPaint.alpha = alpha
		oval.set(cx - rx, cy - ry, cx + rx, cy + ry)
		canvas.drawOval(oval, shadowPaint)
	}

	private fun drawAnimalRim(canvas: Canvas, hipOffsetY: Float, midOffsetY: Float, headOffsetY: Float, windowGlow: Float, width: Float) {
		val rimAlpha = (WARM_RIM_MAX_ALPHA * windowGlow).roundToInt().coerceIn(0, 255)
		if (rimAlpha <= 0) {
			return
		}

		val side = anchors.side
		detailPath.rewind()
		detailPath.moveTo(anchors.hipX - 2.0f * side, anchors.hipY - hipOffsetY)
		detailPath.quadTo((anchors.hipX + anchors.chestX) * 0.5f, (anchors.hipY + anchors.chestY) * 0.5f - midOffsetY, anchors.headX + 2.6f * side, anchors.headY - headOffsetY)
		rimPaint.color = WARM_RIM_COLOR
		rimPaint.alpha = rimAlpha
		rimPaint.strokeWidth = width
		canvas.drawPath(detailPath, rimPaint)
	}

	private fun saveAnimalLayer(canvas: Canvas, x: Float, y: Float, scale: Float, halfWidth: Float, top: Float, bottom: Float, visibility: Float): Int {
		val layerAlpha = (255f * visibility).roundToInt().coerceIn(0, 255)
		if (layerAlpha >= 255) {
			return -1
		}

		// Isolate semi-transparent fog fades into a tight local layer so internal fills never compound into X-ray seams.
		return canvas.saveLayerAlpha(
			x - halfWidth * scale,
			y - top * scale,
			x + halfWidth * scale,
			y + bottom * scale,
			layerAlpha
		)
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

	private companion object {
		const val CAT_LAYER_HALF_WIDTH = 34f
		const val CAT_LAYER_TOP = 50f
		const val CAT_LAYER_BOTTOM = 14f
		const val DOG_LAYER_HALF_WIDTH = 42f
		const val DOG_LAYER_TOP = 52f
		const val DOG_LAYER_BOTTOM = 16f
		const val SHADOW_COLOR = 0xFF1A1E15.toInt()
		const val SHADOW_MAX_ALPHA = 84f
		const val WARM_RIM_COLOR = 0xFFFFD88A.toInt()
		const val WARM_RIM_MAX_ALPHA = 30f

		const val CAT_COAT = 0xFFBE7C4B.toInt()
		const val CAT_SHADE = 0xFF86502C.toInt()
		const val CAT_HIGHLIGHT = 0xFFCF9160.toInt()
		const val CAT_CREAM = 0xFFE8DAC4.toInt()
		const val CAT_EYE = 0xFF3A482A.toInt()
		const val CAT_NOSE = 0xFFD49280.toInt()

		const val DOG_COAT = 0xFFBA844E.toInt()
		const val DOG_SADDLE = 0xFF6B482D.toInt()
		const val DOG_FAR_LEG = 0xFF96693D.toInt()
		const val DOG_CREAM = 0xFFEADBC0.toInt()
		const val DOG_COLLAR = 0xFFA24538.toInt()
		const val DOG_NOSE = 0xFF2B221C.toInt()
	}
}

private fun localHeadX(pose: VillageAnimalPose, side: Float, isDog: Boolean): Float {
	val sit = pose.sitBlend
	val rest = pose.restBlend
	val stand = (1f - sit - rest).coerceIn(0f, 1f)
	val sniff = pose.sniffBlend * stand
	val bow = pose.bowBlend * stand

	return if (isDog) {
		((16.4f + bow * 0.8f + sniff * 0.2f) * stand + 5.4f * sit + 11.4f * rest + pose.headNod * (0.85f + 0.55f * sniff)) * side
	} else {
		((12.6f + bow * 0.8f + sniff * 1.4f) * stand + 1.8f * sit + 7.4f * rest + pose.headNod * (0.65f + 0.4f * sniff)) * side
	}
}

private fun localPawPosition(pose: VillageAnimalPose, side: Float, isDog: Boolean, isFront: Boolean, isNear: Boolean, out: FloatArray) {
	val sit = pose.sitBlend
	val rest = pose.restBlend
	val stand = (1f - sit - rest).coerceIn(0f, 1f)
	val sniff = pose.sniffBlend * stand
	val bow = pose.bowBlend * stand
	val stride = pose.strideBlend * stand
	val sign = facingSign(pose.facing)

	val baseX = pawBaseX(isDog, isFront, stand, sit, rest, sniff, bow) * side + pawSpread(isDog, isFront, isNear, side)
	val baseY = if (isDog) { if (isNear) { -0.5f } else { -0.8f } } else { if (isNear) { -0.4f } else { -0.5f } }
	val limbPhase = pose.stridePhase + limbPhaseOffset(isFront, isNear)
	val strideAmp = if (isDog) { DOG_STRIDE_AMP } else { CAT_STRIDE_AMP }
	val liftHeight = if (isDog) { 2.7f } else { 2.0f }
	val sweep = sin(limbPhase) * strideAmp * stride
	val lift = maxOf(0f, cos(limbPhase)) * liftHeight * stride

	out[0] = baseX + sweep * (pose.moveDirX * sign)
	out[1] = baseY + sweep * pose.moveDirY - lift
}

private fun pawBaseX(isDog: Boolean, isFront: Boolean, stand: Float, sit: Float, rest: Float, sniff: Float, bow: Float): Float {
	if (isDog) {
		return if (isFront) {
			(11.0f + bow * 8.0f - sniff * 2.0f) * stand + 7.8f * sit + 20.2f * rest
		} else {
			(-11.5f - bow * 1.2f) * stand + (-7.2f) * sit + (-11.5f) * rest
		}
	}

	return if (isFront) {
		(8.2f + bow * 9.2f - sniff * 1.0f) * stand + 5.2f * sit + 5.8f * rest
	} else {
		(-9.2f - bow * 1.2f) * stand + (-5.8f) * sit + (-7.5f) * rest
	}
}

private fun pawSpread(isDog: Boolean, isFront: Boolean, isNear: Boolean, side: Float): Float {
	val front = if (isDog) { lerp(3.8f, 1.0f, side) } else { lerp(3.0f, 0.9f, side) }
	val hind = if (isDog) { lerp(4.2f, 0.8f, side) } else { lerp(3.4f, 0.4f, side) }
	val magnitude = if (isFront) { front } else { hind }

	return if (isNear) { magnitude } else { -magnitude }
}

private fun limbPhaseOffset(isFront: Boolean, isNear: Boolean): Float {
	if (isFront) {
		return if (isNear) { 1.55f * PI.toFloat() } else { 0.55f * PI.toFloat() }
	}

	return if (isNear) { 0f } else { PI.toFloat() }
}

private fun facingSign(facing: Float) = if (facing >= 0f) { 1f } else { -1f }

private fun lerp(start: Float, end: Float, t: Float) = start + (end - start) * t

private class AnimalSpec(
	val beats: Array<AnimalBeat>,
	val strideLength: Float,
	val homeX: Float,
	val homeY: Float,
	val homeFacing: Float,
	val breathFreq: Float,
	val breathOffset: Float,
	val blinkPeriod: Float,
	val blinkDuration: Float,
	val blinkOffset: Float,
	val restTailAmp: Float,
	val restTailFreq: Float,
	val isDog: Boolean
)

private class AnimalBeat(
	val duration: Float,
	val posture: AnimalPosture,
	val startX: Float,
	val startY: Float,
	val endX: Float,
	val endY: Float,
	val facing: Float,
	var startTime: Float = 0f,
	var endTime: Float = 0f,
	var startStridePhase: Float = 0f
) {
	val dxArt = (endX - startX) * ART_WIDTH
	val dyArt = (endY - startY) * ART_HEIGHT
	val distanceArt = hypot(dxArt, dyArt)
	val isMoving = distanceArt > 0.01f
	val moveDirX = if (isMoving) { dxArt / distanceArt } else { 0f }
	val moveDirY = if (isMoving) { dyArt / distanceArt } else { 0f }
}

private fun buildSchedule(beats: Array<AnimalBeat>, strideLength: Float): Array<AnimalBeat> {
	var timeCursor = 0f
	var strideCursor = 0f
	for (beat in beats) {
		beat.startTime = timeCursor
		timeCursor += beat.duration
		beat.endTime = timeCursor
		beat.startStridePhase = strideCursor
		if (beat.isMoving) {
			strideCursor += (beat.distanceArt / strideLength) * TWO_PI
		}
	}

	return beats
}

private const val ART_WIDTH = 1440f
private const val ART_HEIGHT = 960f
private const val TWO_PI = (PI * 2.0).toFloat()

private const val ANIMAL_FOG_FADE_START = 0.35f
private const val ANIMAL_FOG_HIDE = 0.65f
private const val RESTFUL_NIGHT_THRESHOLD = 0.4f

private const val CYCLE_SECONDS = 60f
private const val TRANSITION_SECONDS = 0.75f
private const val TURN_SECONDS = 0.60f
private const val STRIDE_RAMP_SECONDS = 0.55f
private const val DEPTH_NEAR_START_Y = 0.40f
private const val DEPTH_NEAR_END_Y = 0.68f
private const val DEPTH_MIN_SCALE = 0.88f
private const val DEPTH_MAX_SCALE = 1.16f

private class RigAnchors {
	var side = 1f
	var hipX = 0f
	var hipY = 0f
	var chestX = 0f
	var chestY = 0f
	var headX = 0f
	var headY = 0f
}

private const val CAT_HOME_X = 0.305f
private const val CAT_HOME_Y = 0.435f
private const val CAT_STRIDE_LENGTH = 26f
private const val CAT_STRIDE_AMP = 4.7f

private const val DOG_HOME_X = 0.655f
private const val DOG_HOME_Y = 0.445f
private const val DOG_STRIDE_LENGTH = 34f
private const val DOG_STRIDE_AMP = 6.2f

private val CAT_BEATS = buildSchedule(
	arrayOf(
		AnimalBeat(3.5f, AnimalPosture.SITTING, CAT_HOME_X, CAT_HOME_Y, CAT_HOME_X, CAT_HOME_Y, 1f),
		AnimalBeat(3.0f, AnimalPosture.STRETCHING, CAT_HOME_X, CAT_HOME_Y, CAT_HOME_X, CAT_HOME_Y, 1f),
		AnimalBeat(5.0f, AnimalPosture.WALKING, CAT_HOME_X, CAT_HOME_Y, 0.240f, 0.525f, -1f),
		AnimalBeat(5.0f, AnimalPosture.WALKING, 0.240f, 0.525f, 0.448f, 0.540f, 1f),
		AnimalBeat(3.0f, AnimalPosture.SNIFFING, 0.448f, 0.540f, 0.448f, 0.540f, 1f),
		AnimalBeat(2.5f, AnimalPosture.SITTING, 0.448f, 0.540f, 0.448f, 0.540f, 1f),
		AnimalBeat(2.5f, AnimalPosture.PLAYING, 0.448f, 0.540f, 0.448f, 0.540f, 1f),
		AnimalBeat(4.5f, AnimalPosture.WALKING, 0.448f, 0.540f, 0.225f, 0.565f, -1f),
		AnimalBeat(2.0f, AnimalPosture.WALKING, 0.225f, 0.565f, 0.245f, 0.660f, 1f),
		AnimalBeat(7.5f, AnimalPosture.WALKING, 0.245f, 0.660f, 0.585f, 0.640f, 1f),
		AnimalBeat(2.5f, AnimalPosture.SITTING, 0.585f, 0.640f, 0.585f, 0.640f, -1f),
		AnimalBeat(8.0f, AnimalPosture.RESTING, 0.585f, 0.640f, 0.585f, 0.640f, -1f),
		AnimalBeat(2.8f, AnimalPosture.STRETCHING, 0.585f, 0.640f, 0.585f, 0.640f, -1f),
		AnimalBeat(6.2f, AnimalPosture.WALKING, 0.585f, 0.640f, CAT_HOME_X, CAT_HOME_Y, -1f),
		AnimalBeat(2.0f, AnimalPosture.SITTING, CAT_HOME_X, CAT_HOME_Y, CAT_HOME_X, CAT_HOME_Y, 1f)
	),
	CAT_STRIDE_LENGTH
)

private val DOG_BEATS = buildSchedule(
	arrayOf(
		AnimalBeat(3.0f, AnimalPosture.SITTING, DOG_HOME_X, DOG_HOME_Y, DOG_HOME_X, DOG_HOME_Y, -1f),
		AnimalBeat(4.5f, AnimalPosture.WALKING, DOG_HOME_X, DOG_HOME_Y, 0.745f, 0.565f, 1f),
		AnimalBeat(4.0f, AnimalPosture.SNIFFING, 0.745f, 0.565f, 0.695f, 0.575f, -1f),
		AnimalBeat(5.0f, AnimalPosture.WALKING, 0.695f, 0.575f, 0.487f, 0.542f, -1f),
		AnimalBeat(3.0f, AnimalPosture.SNIFFING, 0.487f, 0.542f, 0.487f, 0.542f, -1f),
		AnimalBeat(6.2f, AnimalPosture.PLAYING, 0.487f, 0.542f, 0.487f, 0.542f, -1f),
		AnimalBeat(5.2f, AnimalPosture.WALKING, 0.487f, 0.542f, 0.240f, 0.562f, -1f),
		AnimalBeat(2.2f, AnimalPosture.WALKING, 0.240f, 0.562f, 0.240f, 0.652f, 1f),
		AnimalBeat(6.8f, AnimalPosture.WALKING, 0.240f, 0.652f, 0.530f, 0.642f, 1f),
		AnimalBeat(2.0f, AnimalPosture.SITTING, 0.530f, 0.642f, 0.530f, 0.642f, 1f),
		AnimalBeat(7.5f, AnimalPosture.RESTING, 0.530f, 0.642f, 0.530f, 0.642f, 1f),
		AnimalBeat(6.5f, AnimalPosture.WALKING, 0.530f, 0.642f, DOG_HOME_X, DOG_HOME_Y, 1f),
		AnimalBeat(4.1f, AnimalPosture.SITTING, DOG_HOME_X, DOG_HOME_Y, DOG_HOME_X, DOG_HOME_Y, -1f)
	),
	DOG_STRIDE_LENGTH
)

private val CAT_SPEC = AnimalSpec(
	beats = CAT_BEATS,
	strideLength = CAT_STRIDE_LENGTH,
	homeX = CAT_HOME_X,
	homeY = CAT_HOME_Y,
	homeFacing = 1f,
	breathFreq = 1.45f,
	breathOffset = 0f,
	blinkPeriod = 5.4f,
	blinkDuration = 0.24f,
	blinkOffset = 0f,
	restTailAmp = 0.12f,
	restTailFreq = 0.7f,
	isDog = false
)

private val DOG_SPEC = AnimalSpec(
	beats = DOG_BEATS,
	strideLength = DOG_STRIDE_LENGTH,
	homeX = DOG_HOME_X,
	homeY = DOG_HOME_Y,
	homeFacing = -1f,
	breathFreq = 1.25f,
	breathOffset = 1.1f,
	blinkPeriod = 6.2f,
	blinkDuration = 0.22f,
	blinkOffset = 2.3f,
	restTailAmp = 0.10f,
	restTailFreq = 0.85f,
	isDog = true
)
