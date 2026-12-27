package xyz.attacktive.weatherd.domain.render

import java.util.concurrent.atomic.AtomicReference
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.TreeSeason

internal fun loneTreeWalkerVisibility(params: SceneParams): Float {
	val supported = params.backdropScene == BackdropScene.LONE_TREE || params.backdropScene == BackdropScene.VILLAGE
	if (!supported || !params.loneTreeWalkerEnabled || params.thunder || params.precipitation?.kind == PrecipitationKind.SLEET) {
		return 0f
	}

	return inverseSmoothRange(effectiveFogDensity(params), WALKER_FOG_FADE_START, WALKER_FOG_HIDE)
}

internal fun loneTreeShowsFootprints(params: SceneParams): Boolean {
	val season = concreteWalkerSeason(params.treeSeason)

	return season == TreeSeason.WINTER || params.precipitation?.kind == PrecipitationKind.SNOW
}

/** Trail centerline X in `1440x2560` Lone tree art space; mirrors `paint_trail` in `generate-lone-tree.py`. */
internal fun loneTreeTrailCenterX(refY: Float): Float {
	val z = ((refY - TRAIL_HORIZON_Y) / TRAIL_HEIGHT).coerceIn(0f, 1f)

	return 956f - 232f * z / (z + 0.08f) - 420f * z * z
}

/** Walker path X in `1440x2560` Lone tree art space; follows the dirt trail then curves smoothly behind the tree trunk. */
internal fun loneTreeWalkerPathX(refY: Float): Float {
	val z = ((refY - TRAIL_HORIZON_Y) / TRAIL_HEIGHT).coerceIn(0f, 1f)
	val trailX = loneTreeTrailCenterX(refY)
	val branch = ((TREE_BRANCH_START_Z - z) / (TREE_BRANCH_START_Z - END_Z)).coerceIn(0f, 1f)
	val blend = branch * sqrt(branch)

	return trailX + (TREE_TRUNK_X - trailX) * blend
}

/** Horizon ridge Y in `1440x2560` Lone tree art space; mirrors `horizon` in `generate-lone-tree.py`. */
internal fun loneTreeTrailHorizonY(refX: Float) =
	TRAIL_HORIZON_Y + 4f * sin(2.8f * refX / WALKER_ART_WIDTH + 0.3f) - 5f * sin(7.6f * refX / WALKER_ART_WIDTH + 1.4f)

/** Maximum footprint semi-axis in `1440x2560` art units for normalized trail depth `z`. */
internal fun loneTreeFootprintMaxRadiusArt(z: Float) = 2.0f + 6.4f * z.coerceIn(0f, 1f)

/** Perspective figure height in `1440x2560` art units for normalized trail depth `z`. */
internal fun loneTreeWalkerHeightArt(z: Float) = WALKER_HORIZON_HEIGHT + WALKER_DEPTH_HEIGHT_GAIN * z.coerceIn(0f, 1f)

internal class LoneTreeFootprint {
	var refX = 0f
	var refY = 0f
	var depthZ = 0f
	var angleDegrees = 0f
	var alpha = 0f
}

internal enum class WalkerDestination { NONE, SWING, BENCH }

internal class LoneTreeWalkerState {
	var visible = false
	var behindTree = false
	var behindBench = false
	var destination = WalkerDestination.NONE
	var seated = 0f
	var turn = 0f
	val facingViewer get() = turn >= 0.5f || destination == WalkerDestination.BENCH && seated >= 0.5f
	var approach = 0f
	var crossing = 0f
	var refX = 0f
	var refY = 0f
	var depthZ = 0f
	var heightArt = 0f
	var alpha = 0f
	var stridePhase = 0f
	var windStrength = 0f
	var timeSeconds = 0f
	var footprintCount = 0
	val footprints = Array(MAX_VISIBLE_FOOTPRINTS) { LoneTreeFootprint() }
}

/** The figure and the last few seconds of footprints sample the same route in either direction. */
private class WalkerRoute {
	var village = false
	var destination = WalkerDestination.SWING
	var x = 0f
	var y = 0f
	var depth = 0f
	var approach = 0f

	fun pathX(refY: Float): Float {
		if (!village) {
			return loneTreeWalkerPathX(refY)
		}

		// Mirror paint_village_lane in generate-village.py, including the bend left of the well.
		val foreground = (refY - 2025f) / 535f
		val bend = (refY - 1822f) / 68f

		return 665f + 190f * foreground * foreground - 121f * exp(-bend * bend)
	}

	fun sample(time: Float) {
		val u = (time / WALK_DURATION_SECONDS).coerceIn(0f, 1f)
		val distance = D_START + (D_END - D_START) * u
		val pathDepth = (1f / distance - PACE_Z0).coerceIn(END_Z, START_Z)
		approach = smoothStep((time - WALK_DURATION_SECONDS) / CROSSING_SECONDS)
		val horizon = if (village) { VILLAGE_HORIZON_Y } else { TRAIL_HORIZON_Y }
		val targetY = if (destination == WalkerDestination.BENCH) { BENCH_GROUND_Y } else { TREE_ROOT_Y }
		val targetDepth = (targetY - horizon) / (WALKER_ART_HEIGHT - horizon)
		depth = pathDepth + (targetDepth - pathDepth) * approach
		y = horizon + depth * (WALKER_ART_HEIGHT - horizon)
		x = if (approach > 0f) {
			val targetX = if (destination == WalkerDestination.BENCH) { BENCH_CENTER_X } else { TREE_TRUNK_X - SWING_DISTANCE_FROM_TRUNK }
			TREE_TRUNK_X + (targetX - TREE_TRUNK_X) * approach
		} else {
			pathX(y)
		}
	}
}

private fun tripDuration(visit: Boolean) = if (visit) { VISIT_SECONDS } else { WALK_DURATION_SECONDS }

/** Preview and wallpaper share trip timing, including the first animation sample of an Auto summer. */
class WalkerTripAnchor internal constructor(
	internal val pause: Int,
	internal val nextVisit: Boolean,
	private val start: Double = -INITIAL_WALK_PHASE_SECONDS.toDouble(),
	private val currentVisit: Boolean = nextVisit,
	private val previousVisit: Boolean = nextVisit,
	private val currentOrdinal: Long = 0L,
	internal val dualOrigin: Long = 0L,
	internal val nextEligible: Boolean = nextVisit,
	private val currentEligible: Boolean = nextEligible,
	private val previousEligible: Boolean = nextEligible,
	private val previousPause: Double = pause.toDouble(),
	private val currentPause: Double = pause.toDouble(),
	private val summerActivation: AtomicReference<WalkerTripAnchor?>? = null
) {
	private val currentCycle = tripDuration(currentVisit) + currentPause
	private val nextCycle = tripDuration(nextVisit) + pause

	internal fun elapsed(clock: Double) = clock - start

	internal fun phase(elapsed: Double) = when {
		elapsed < 0.0 -> elapsed.mod(tripDuration(previousVisit) + previousPause)
		elapsed < currentCycle -> elapsed
		else -> (elapsed - currentCycle) % nextCycle
	}

	internal fun visiting(elapsed: Double) = when {
		elapsed < 0.0 -> previousVisit
		elapsed < currentCycle -> currentVisit
		else -> nextVisit
	}

	internal fun precedingVisit(elapsed: Double) = when {
		elapsed < currentCycle -> previousVisit
		elapsed < currentCycle + nextCycle -> currentVisit
		else -> nextVisit
	}

	internal fun precedingPause(elapsed: Double) = when {
		elapsed < currentCycle -> previousPause
		elapsed < currentCycle + nextCycle -> currentPause
		else -> pause.toDouble()
	}

	internal fun eligible(elapsed: Double) = when {
		elapsed < 0.0 -> previousEligible
		elapsed < currentCycle -> currentEligible
		else -> nextEligible
	}

	internal fun precedingEligible(elapsed: Double) = when {
		elapsed < currentCycle -> previousEligible
		elapsed < currentCycle + nextCycle -> currentEligible
		else -> nextEligible
	}

	internal fun ordinal(elapsed: Double) = when {
		elapsed < 0.0 -> currentOrdinal - if (previousEligible) { 1L } else { 0L }
		elapsed < currentCycle -> currentOrdinal
		else -> currentOrdinal + (if (currentEligible) { 1L } else { 0L }) + if (nextEligible) { floor((elapsed - currentCycle) / nextCycle).toLong() } else { 0L }
	}

	internal fun alternatingOrdinal(elapsed: Double) = ordinal(elapsed) - dualOrigin

	private fun withOrigin(origin: Long, activation: AtomicReference<WalkerTripAnchor?>? = null) = WalkerTripAnchor(pause, nextVisit, start, currentVisit, previousVisit, currentOrdinal, origin, nextEligible, currentEligible, previousEligible, previousPause, currentPause, activation)

	internal fun awaitingSummer() = withOrigin(dualOrigin, AtomicReference())

	internal fun activatedAt(clock: Double): WalkerTripAnchor {
		val activation = summerActivation ?: return this
		activation.get()?.let { return it }

		// Wall time can advance while animation is suspended. The first frame or weather publication sets the shared origin once.
		val trip = withDualVisits(clock, WalkerDestination.SWING)

		return if (activation.compareAndSet(null, trip)) { trip } else { checkNotNull(activation.get()) }
	}

	internal fun withDualVisits(clock: Double, previousDestination: WalkerDestination): WalkerTripAnchor {
		val elapsed = elapsed(clock)
		val phase = phase(elapsed)
		val activeVisit = visiting(elapsed) && phase < VISIT_SECONDS
		val origin = ordinal(elapsed) + when {
			!eligible(elapsed) -> 0L
			!activeVisit -> 1L
			previousDestination == WalkerDestination.BENCH && phase >= EXIT_FADE_START -> -1L
			else -> 0L
		}

		return withOrigin(origin)
	}
}

internal fun WalkerTripAnchor?.forWeather(clock: Double, pause: Int, visit: Boolean, eligible: Boolean = visit): WalkerTripAnchor {
	val trip = this?.activatedAt(clock) ?: return WalkerTripAnchor(pause, visit, nextEligible = eligible)
	if (trip.pause == pause && trip.nextVisit == visit && trip.nextEligible == eligible) {
		return trip
	}

	val elapsed = trip.elapsed(clock)
	val phase = trip.phase(elapsed)
	// Once the routes diverge, finish the chosen trip and its pause before changing course.
	val current = if (phase < EXIT_FADE_START) { visit } else { trip.visiting(elapsed) }
	val currentEligible = when {
		phase < EXIT_FADE_START -> eligible
		current && phase < TURN_START -> trip.eligible(elapsed) || eligible
		else -> trip.eligible(elapsed)
	}

	// Shortening a gap that has already elapsed starts the next trip now, not partway down the path.
	val currentPause = maxOf(pause.toDouble(), phase - tripDuration(current))

	return WalkerTripAnchor(pause, visit, clock - phase, current, trip.precedingVisit(elapsed), trip.ordinal(elapsed), trip.dualOrigin, eligible, currentEligible, trip.precedingEligible(elapsed), trip.precedingPause(elapsed), currentPause)
}

internal class LoneTreeWalker {
	val state = LoneTreeWalkerState()
	private val route = WalkerRoute()
	private var sampledTrip: WalkerTripAnchor? = null
	private var sampledSwing = false
	private var sampledBench = false
	private var sampledClock = Double.NaN
	private var footprintLifetime = FOOTPRINT_LIFETIME_SECONDS
	private var footprintClock = Double.NaN

	fun resetSnowfall() {
		footprintLifetime = FOOTPRINT_LIFETIME_SECONDS
		footprintClock = Double.NaN
	}

	fun update(params: SceneParams, timeSeconds: Float, swingReady: Boolean = true, animationSeconds: Double = timeSeconds.toDouble()) {
		val safeTime = if (timeSeconds.isFinite()) { timeSeconds } else { 0f }
		val clock = if (animationSeconds.isFinite()) { animationSeconds } else { 0.0 }
		route.village = params.backdropScene == BackdropScene.VILLAGE
		updateFootprintLifetime(params, clock)
		val swingEnabled = !route.village && params.woodenSwingEnabled && params.walkerSwingVisitEnabled
		val benchEnabled = loneTreeBenchVisible(params) && params.walkerBenchVisitEnabled
		val trip = tripFor(params, clock, swingEnabled, benchEnabled)
		val elapsed = trip.elapsed(clock)
		val time = trip.phase(elapsed).toFloat()
		val visiting = trip.visiting(elapsed)
		state.destination = destination(visiting, trip.alternatingOrdinal(elapsed), swingEnabled, benchEnabled)
		route.destination = state.destination
		state.timeSeconds = safeTime
		state.windStrength = LoneTreeWildflowerField.windStrength(params.windFactor, params.windScale)
		state.footprintCount = 0
		state.visible = time < tripDuration(visiting)
		state.alpha = 0f
		state.seated = 0f
		if (state.visible) {
			updatePose(time, visiting)
			state.behindBench = state.behindBench && loneTreeBenchVisible(params)
			if (state.destination == WalkerDestination.SWING && !swingReady && state.approach > 0f) {
				state.visible = false
			}
		}

		if (loneTreeShowsFootprints(params)) {
			populateFootprints(time, visiting)
			val timeSinceReturn = time + trip.precedingPause(elapsed).toFloat()
			if (timeSinceReturn < footprintLifetime) {
				val previousVisit = trip.precedingVisit(elapsed)
				route.destination = destination(previousVisit, trip.alternatingOrdinal(elapsed) - 1L, swingEnabled, benchEnabled)
				populateFootprints(timeSinceReturn + tripDuration(previousVisit), previousVisit)
			}
		}
	}

	private fun updateFootprintLifetime(params: SceneParams, clock: Double) {
		val rate = winterSnowRate(params)
		val target = FOOTPRINT_LIFETIME_SECONDS / (1f + rate)
		val elapsed = (clock - footprintClock).toFloat()
		footprintClock = clock
		// A longer window must never reach back past the last buried step when snowfall weakens.
		footprintLifetime = when {
			!elapsed.isFinite() || elapsed < 0f || route.village || params.treeSeason != TreeSeason.WINTER -> FOOTPRINT_LIFETIME_SECONDS
			target > footprintLifetime -> minOf(target, footprintLifetime + elapsed)
			else -> maxOf(target, footprintLifetime - rate * elapsed)
		}
	}

	private fun tripFor(params: SceneParams, clock: Double, swing: Boolean, bench: Boolean): WalkerTripAnchor {
		val sampled = if (swing == sampledSwing && bench == sampledBench && clock >= sampledClock && sampledTrip?.pause == params.walkerPauseSeconds) { sampledTrip } else { null }
		// A settled surface may redraw through several weather changes without advancing its frame.
		if (clock == sampledClock && sampled != null) {
			return sampled
		}

		val trip = params.tripAt(clock, swing || bench, sampled)
		sampledClock = clock
		sampledSwing = swing
		sampledBench = bench
		sampledTrip = trip

		return trip
	}

	private fun SceneParams.tripAt(clock: Double, enabled: Boolean, sampled: WalkerTripAnchor?): WalkerTripAnchor {
		val anchor = if (enabled) { walkerTrip ?: sampled } else { sampled }
		val visit = enabled && precipitation?.kind != PrecipitationKind.RAIN

		return anchor.forWeather(clock, walkerPauseSeconds, visit, visit && loneTreeWalkerVisibility(this) > 0f)
	}

	private fun destination(visiting: Boolean, ordinal: Long, swing: Boolean, bench: Boolean) = when {
		!visiting -> WalkerDestination.NONE
		swing && bench -> if (ordinal.mod(2L) == 0L) { WalkerDestination.SWING } else { WalkerDestination.BENCH }
		bench -> WalkerDestination.BENCH
		swing -> WalkerDestination.SWING
		else -> WalkerDestination.NONE
	}

	private fun updatePose(time: Float, visiting: Boolean) {
		val routeTime = if (visiting) { minOf(time, ARRIVAL, VISIT_SECONDS - time) } else { time }
		route.sample(routeTime)
		val entry = smoothStep(routeTime / ENTRY_FADE_SECONDS)
		val exit = if (visiting) { 1f } else { 1f - smoothStep((time - EXIT_FADE_START) / (WALK_DURATION_SECONDS - EXIT_FADE_START)) }
		state.alpha = entry * exit
		state.visible = state.alpha > 0.001f
		state.behindTree = route.approach < 0.6f && (route.y <= TREE_ROOT_Y || state.destination == WalkerDestination.BENCH && route.approach > 0f)
		state.behindBench = state.destination == WalkerDestination.SWING && route.approach > 0f && route.x >= BENCH_CENTER_X - 30f && route.x <= BENCH_CENTER_X + 30f
		state.approach = route.approach
		state.crossing = if (visiting) { smoothStep((routeTime - WALK_DURATION_SECONDS + 16f) / 16f) } else { 0f }
		state.depthZ = route.depth
		state.refY = route.y
		state.refX = route.x
		state.heightArt = loneTreeWalkerHeightArt(route.depth)
		state.turn = smoothStep((time - TURN_START) / TURN_SECONDS)
		state.seated = smoothStep(minOf(time - ARRIVAL, TURN_START - time) / SIT_SECONDS)
		val strideTime = if (time >= DEPARTURE) { time - DEPARTURE } else { routeTime }
		state.stridePhase = strideTime / STEP_DURATION_SECONDS * PI.toFloat()
	}

	private fun populateFootprints(time: Float, visiting: Boolean) {
		if (visiting && time >= DEPARTURE) {
			traceSteps(time - DEPARTURE, ARRIVAL, returning = true)
		}

		val end = if (visiting) { ARRIVAL } else { EXIT_FADE_START }
		if (time - end < footprintLifetime) {
			traceSteps(time, end, returning = false)
		}
	}

	private fun traceSteps(time: Float, end: Float, returning: Boolean) {
		var step = floor(minOf(time, end) / STEP_DURATION_SECONDS).toInt()
		while (step >= 0 && state.footprintCount < MAX_VISIBLE_FOOTPRINTS) {
			val stepTime = step * STEP_DURATION_SECONDS
			val age = time - stepTime
			if (age > footprintLifetime) {
				break
			}

			if (age >= 0.12f) {
				val routeTime = if (returning) { ARRIVAL - stepTime } else { stepTime }
				writeFootprint(step, routeTime, age, returning)
			}

			step--
		}
	}

	private fun writeFootprint(step: Int, routeTime: Float, age: Float, returning: Boolean) {
		route.sample(routeTime)
		val z = route.depth
		val refY = route.y
		val side = if ((step % 2 == 0) != returning) { -1f } else { 1f }
		val offset = side * (2.2f + 8.5f * z)
		val crossing = route.approach > 0f
		val slope = if (route.destination == WalkerDestination.BENCH) { (BENCH_GROUND_Y - (TRAIL_HORIZON_Y + END_Z * TRAIL_HEIGHT)) / (TREE_TRUNK_X - BENCH_CENTER_X) } else { CROSSING_SLOPE }
		val fx = route.x + if (crossing) { offset * slope } else { offset }
		val fy = if (crossing) { refY + offset } else { refY }
		if (!route.village && fy - loneTreeFootprintMaxRadiusArt(z) <= loneTreeTrailHorizonY(fx)) {
			return
		}

		val angle = if (crossing) {
			if (route.destination == WalkerDestination.BENCH) { Math.toDegrees(atan2(1.0, -slope.toDouble())).toFloat() - 180f } else { CROSSING_ANGLE }
		} else {
			val aheadY = maxOf(TRAIL_HORIZON_Y, refY - 8f)
			val aheadX = route.pathX(aheadY)
			Math.toDegrees(atan2((aheadY - refY).toDouble(), (aheadX - route.x).toDouble())).toFloat() + 90f
		}

		val target = state.footprints[state.footprintCount++]
		target.refX = fx
		target.refY = fy
		target.depthZ = z
		target.angleDegrees = angle
		target.alpha = (1f - smoothStep(age / footprintLifetime)) * smoothStep(routeTime / ENTRY_FADE_SECONDS) * smoothStep((age - 0.12f) / 0.35f)
	}
}

internal class LoneTreeWalkerLayer {
	private val walker = LoneTreeWalker()
	private val accessories = WalkerAccessories()
	val riderStrength get() = if (walker.state.visible && walker.state.destination == WalkerDestination.SWING) { walker.state.seated * frame.visibility } else { 0f }
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
		strokeJoin = Paint.Join.ROUND
	}

	private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val footprintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val coatPath = Path()
	private val scarfPath = Path()
	private val oval = RectF()
	private val frame = FrameState()
	private val pose = PoseFrame()
	private val ribbon = RibbonGeometry()

	fun resetSnowfall() = walker.resetSnowfall()

	fun prepare(height: Float, meadowDestination: RectF, params: SceneParams, timeSeconds: Float, lighting: ColorFilter?, swingReady: Boolean = false, animationSeconds: Double = timeSeconds.toDouble()) {
		val visibility = loneTreeWalkerVisibility(params)
		if (visibility <= 0f || height <= 0f || meadowDestination.width() <= 0f) {
			resetSnowfall()
			frame.visibility = 0f

			return
		}

		walker.update(params, timeSeconds, swingReady, animationSeconds)
		accessories.prepare(lighting)
		frame.scale = height / WALKER_ART_HEIGHT
		frame.split = groundSplit(meadowDestination)
		frame.extensionScale = height * params.sceneryVerticalOffset.coerceAtLeast(0f) / (height - frame.split)
		frame.visibility = visibility
		frame.deepSnow = winterSnowRate(params) > 0f

		fillPaint.colorFilter = lighting
		strokePaint.colorFilter = lighting
		footprintPaint.colorFilter = lighting
	}

	fun draw(canvas: Canvas, height: Float, meadowDestination: RectF, params: SceneParams, timeSeconds: Float, lighting: ColorFilter?) {
		prepare(height, meadowDestination, params, timeSeconds, lighting)
		drawFootprints(canvas, meadowDestination)
		drawFigure(canvas, meadowDestination, params, behindTree = null)
	}

	fun drawFootprints(canvas: Canvas, meadow: RectF) {
		val state = walker.state
		if (frame.visibility <= 0f || state.footprintCount <= 0) {
			return
		}

		val widthRatio = meadow.width() / WALKER_ART_WIDTH
		for (index in 0 until state.footprintCount) {
			val print = state.footprints[index]
			val alpha = (FOOTPRINT_MAX_ALPHA * frame.visibility * print.alpha).toInt().coerceIn(0, 255)
			if (alpha <= 2) {
				continue
			}

			val px = meadow.left + print.refX * widthRatio
			val py = stretchedY(print.refY * frame.scale)
			val rx = loneTreeFootprintMaxRadiusArt(print.depthZ) * frame.scale
			val ry = rx * 0.5f
			val save = canvas.save()
			canvas.translate(px, py)
			canvas.rotate(print.angleDegrees)
			if (frame.deepSnow) {
				// A raised lip, a shaded back wall and a lighter floor inside the same step.
				footprintPaint.color = SNOW_FOOTPRINT_RIM_COLOR
				footprintPaint.alpha = alpha * 7 / 4
				canvas.drawOval(-rx, -ry * 1.15f, rx, ry * 1.55f, footprintPaint)
				footprintPaint.color = SNOW_FOOTPRINT_WALL_COLOR
				footprintPaint.alpha = alpha * 3 / 2
				canvas.drawOval(-rx * 0.94f, -ry * 1.3f, rx * 0.94f, ry * 0.85f, footprintPaint)
				footprintPaint.color = SNOW_FOOTPRINT_FLOOR_COLOR
				footprintPaint.alpha = alpha
				canvas.drawOval(-rx * 0.64f, -ry * 0.38f, rx * 0.64f, ry * 0.85f, footprintPaint)
			} else {
				footprintPaint.color = FOOTPRINT_COLOR
				footprintPaint.alpha = alpha
				canvas.drawOval(-rx, -ry, rx, ry, footprintPaint)
				footprintPaint.color = FOOTPRINT_INNER_COLOR
				footprintPaint.alpha = (alpha * 0.55f).toInt()
				canvas.drawOval(-rx * 0.58f, -ry * 0.52f, rx * 0.58f, ry * 0.52f, footprintPaint)
			}

			canvas.restoreToCount(save)
		}
	}

	private fun LoneTreeWalkerState.visibleInPass(treePass: Boolean?, benchPass: Boolean?) = frame.visibility > 0f && visible && (treePass == null || behindTree == treePass) && (benchPass == null || behindBench == benchPass)

	fun drawFigure(canvas: Canvas, meadowDestination: RectF, params: SceneParams, behindTree: Boolean? = null, swing: WoodenSwingLayer? = null, behindBench: Boolean? = null) {
		val state = walker.state
		if (!state.visibleInPass(behindTree, behindBench)) {
			return
		}

		val treeScale = meadowDestination.width() / WALKER_ART_WIDTH
		val trailHeight = state.heightArt * frame.scale
		val figureScale = (trailHeight + (RIDER_HEIGHT * treeScale - trailHeight) * state.approach) / 100f
		val totalAlpha = frame.visibility * state.alpha
		if (totalAlpha <= 0.004f || figureScale <= 0f) {
			return
		}

		val screenX = meadowDestination.left + (state.refX / WALKER_ART_WIDTH) * meadowDestination.width()
		val screenY = stretchedY(state.refY * frame.scale)
		val outfit = outfitFor(concreteWalkerSeason(params.treeSeason))
		val save = canvas.save()
		canvas.translate(screenX, screenY)
		canvas.scale(figureScale, figureScale)
		preparePose(state, params, totalAlpha)
		drawGroundShadow(canvas, params, totalAlpha)
		if (pose.evening > 0f) {
			val light = pose.evening * totalAlpha
			if (params.backdropScene == BackdropScene.LONE_TREE) {
				drawCompanionDog(canvas, state, light)
			}

			accessories.drawLantern(canvas, pose.lampX * pose.turnScale, pose.lampY, 0f, light)
		}

		if (state.destination == WalkerDestination.BENCH) {
			canvas.translate(0f, (44f + (BENCH_SEAT_Y - BENCH_GROUND_Y) * frame.scale / figureScale) * pose.seated)
		} else {
			alignWithSeat(canvas, swing, treeScale, figureScale)
		}

		canvas.scale(pose.turnScale, 1f)
		drawWalkerFigure(canvas, state, outfit, totalAlpha)
		canvas.restoreToCount(save)
	}

	private fun alignWithSeat(canvas: Canvas, swing: WoodenSwingLayer?, treeScale: Float, figureScale: Float) {
		if (pose.seated > 0f && swing != null) {
			val pixelsToFigure = treeScale / figureScale
			canvas.translate(swing.dx * pixelsToFigure * pose.seated, ((swing.seatY - 340f) * pixelsToFigure + 44f) * pose.seated)
		}
	}

	private fun preparePose(state: LoneTreeWalkerState, params: SceneParams, alpha: Float) {
		val phi = state.stridePhase
		val walking = 1f - state.seated
		pose.leftSwing = sin(phi) * walking
		pose.swayX = -cos(phi) * 1.15f * walking
		pose.bobY = -abs(pose.leftSwing) * 1.65f
		pose.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
		pose.umbrella = params.precipitation?.kind == PrecipitationKind.RAIN && state.seated == 0f
		pose.evening = when (params.dayPhase) {
			DayPhase.NIGHT -> 1f
			DayPhase.DUSK -> smoothStep(params.celestialProgress * 2f)
			DayPhase.DAY, DayPhase.DAWN -> 0f
		}

		pose.turnScale = 1f - 0.42f * sin(PI.toFloat() * state.turn)
		pose.seated = state.seated
		pose.swingGrip = state.destination == WalkerDestination.SWING
		pose.benchSeat = state.destination == WalkerDestination.BENCH
		if (pose.evening > 0f) {
			// Set the lantern down before reaching for the ropes; undo that motion when standing up.
			val lowering = minOf(1f, 2f * state.seated)
			pose.seated = maxOf(0f, 2f * state.seated - 1f)
			pose.lampX = (pose.swayX - 22f) * (1f - lowering) - 34f * lowering
			pose.lampY = (pose.bobY - 49f) * (1f - lowering) - 18f * lowering
			pose.bobY += 24f * (lowering - pose.seated)
		}
	}

	private fun drawCompanionDog(canvas: Canvas, state: LoneTreeWalkerState, light: Float) {
		val dogX = -46f + state.crossing * (104f - 130f * state.turn)
		val dogY = (45f - 75f * state.turn) * (1f - state.crossing) + 6f * state.crossing + 30f * sin(PI.toFloat() * state.turn)
		val towardSwing = dogX > 0f
		canvas.save()
		canvas.translate(dogX, dogY)
		if (towardSwing) {
			canvas.scale(-1f, 1f)
		}

		accessories.drawDog(canvas, state.stridePhase * 1.8f + 2f * PI.toFloat() * state.turn, state.seated, state.facingViewer && state.crossing < 0.5f, light)
		canvas.restore()
	}

	private fun drawWalkerFigure(canvas: Canvas, state: LoneTreeWalkerState, outfit: OutfitPalette, alpha: Float) {
		if (pose.umbrella) {
			accessories.drawUmbrella(canvas, pose.swayX + 12f, pose.bobY - 60f, alpha)
		}

		drawPelvis(canvas, outfit)
		drawSingleLeg(canvas, outfit, side = -1f, swing = pose.leftSwing)
		drawSingleLeg(canvas, outfit, side = 1f, swing = -pose.leftSwing)
		drawSingleArm(canvas, outfit, side = -1f, swing = -pose.leftSwing)
		drawSingleArm(canvas, outfit, side = 1f, swing = pose.leftSwing)
		drawTorso(canvas, state, outfit)
		if (outfit.hasScarf) {
			drawScarf(canvas, state, outfit)
		}

		drawHeadAndHair(canvas, state)
	}

	private fun drawGroundShadow(canvas: Canvas, params: SceneParams, alpha: Float) {
		val night = sceneryNightStrength(params)
		val nightBrightness = 1f - night * (1f - params.nightBrightnessScale.coerceIn(0f, 1f))
		val shadowAlpha = (WALKER_SHADOW_ALPHA * alpha * nightBrightness * (1f - 0.35f * night)).toInt().coerceIn(0, 255)
		if (shadowAlpha <= 1) {
			return
		}

		shadowPaint.color = WALKER_SHADOW_COLOR
		shadowPaint.alpha = shadowAlpha
		oval.set(pose.swayX - 10.5f, -2.2f, pose.swayX + 10.5f, 3.0f)
		canvas.drawOval(oval, shadowPaint)
	}

	private fun drawPelvis(canvas: Canvas, outfit: OutfitPalette) {
		setFill(outfit.trousers, pose.alpha)
		oval.set(pose.swayX - 6.0f, -50.0f + pose.bobY, pose.swayX + 6.0f, -41.5f + pose.bobY)
		canvas.drawOval(oval, fillPaint)
	}

	private fun drawSingleLeg(canvas: Canvas, outfit: OutfitPalette, side: Float, swing: Float) {
		val lift = maxOf(0f, swing)
		val hipX = pose.swayX + side * 3.1f
		val hipY = -47.5f + pose.bobY
		val benchSpread = if (pose.benchSeat) { pose.seated } else { 0f }
		val ankleX = pose.swayX * 0.4f + side * (2.0f - lift * 0.45f + pose.seated * 4f + benchSpread * 4f)
		val ankleY = -3.8f - lift * 3.8f - pose.seated * 11f
		val kneeX = (hipX + ankleX) * 0.5f + side * (0.25f + 5f * pose.seated + benchSpread * 4f)
		val kneeY = (hipY + ankleY) * 0.5f - lift * 0.9f - pose.seated * 9f
		val legColor = if (lift > 0.2f) { outfit.trousersShade } else { outfit.trousers }

		setStroke(legColor, pose.alpha, 5.4f)
		canvas.drawLine(hipX, hipY, kneeX, kneeY, strokePaint)
		setStroke(legColor, pose.alpha, 3.8f)
		canvas.drawLine(kneeX, kneeY, ankleX, ankleY, strokePaint)

		setFill(outfit.boots, pose.alpha)
		oval.set(ankleX - 2.3f, ankleY - 1.2f, ankleX + 2.3f, ankleY + 3.8f - lift * 0.7f)
		canvas.drawOval(oval, fillPaint)
	}

	private fun drawSingleArm(canvas: Canvas, outfit: OutfitPalette, side: Float, swing: Float) {
		val shoulderX = pose.swayX + side * 9.6f
		val shoulderY = -74.0f + pose.bobY
		pose.placeHand(side, swing)
		val elbowX = pose.swayX + side * (12.2f + swing * 0.6f + pose.seated * 8f + pose.bend)
		val elbowY = -57.0f + pose.bobY + swing - pose.seated * 5f
		val seatedHand = if (pose.swingGrip || pose.benchSeat) { pose.seated } else { 0f }
		val restX = if (pose.swingGrip) { side * 30f } else { pose.swayX + side * 13f }
		val restY = if (pose.swingGrip) { pose.bobY - 72f } else { pose.bobY - 47f }
		val wristX = pose.handX * (1f - seatedHand) + restX * seatedHand
		val wristY = pose.handY * (1f - seatedHand) + restY * seatedHand

		setStroke(outfit.sleeve, pose.alpha, 5.0f)
		if (outfit.shortSleeves) {
			val sleeveEndX = shoulderX + (elbowX - shoulderX) * 0.62f
			val sleeveEndY = shoulderY + (elbowY - shoulderY) * 0.62f
			canvas.drawLine(shoulderX, shoulderY, sleeveEndX, sleeveEndY, strokePaint)
			setStroke(SKIN_COLOR, pose.alpha, 3.3f)
			canvas.drawLine(sleeveEndX, sleeveEndY, wristX, wristY, strokePaint)
		} else {
			canvas.drawLine(shoulderX, shoulderY, elbowX, elbowY, strokePaint)
			setStroke(outfit.sleeveShade, pose.alpha, 4.1f)
			canvas.drawLine(elbowX, elbowY, wristX, wristY, strokePaint)
		}

		setFill(SKIN_COLOR, pose.alpha)
		canvas.drawCircle(wristX + side * 0.25f, wristY + 1.5f, 1.8f, fillPaint)
	}

	private fun drawTorso(canvas: Canvas, state: LoneTreeWalkerState, outfit: OutfitPalette) {
		val swayX = pose.swayX
		val bobY = pose.bobY
		val hemY = outfit.hemY + bobY + (-43f - outfit.hemY) * pose.seated
		val hemShift = -cos(state.stridePhase) * 0.9f + minOf(1.4f, state.windStrength * 0.9f)
		val shoulderY = -76.5f + bobY
		val waistY = -57f + bobY

		coatPath.rewind()
		coatPath.moveTo(swayX - 6.8f, -81.0f + bobY)
		coatPath.quadTo(swayX - 12.2f, shoulderY, swayX - 10.6f, waistY)
		coatPath.lineTo(swayX - outfit.hemHalfWidth + hemShift * 0.45f, hemY)
		coatPath.quadTo(swayX + hemShift * 0.45f, hemY + 2.2f, swayX + outfit.hemHalfWidth + hemShift, hemY)
		coatPath.lineTo(swayX + 10.6f, waistY)
		coatPath.quadTo(swayX + 12.2f, shoulderY, swayX + 6.8f, -81.0f + bobY)
		coatPath.close()

		setFill(outfit.coat, pose.alpha)
		canvas.drawPath(coatPath, fillPaint)

		// Subtle upper-back daylight plane and hem fold so the silhouette reads three-dimensional at small scale.
		setFill(outfit.coatHighlight, (pose.alpha * 0.45f).toInt())
		oval.set(swayX - 8.4f, -78.5f + bobY, swayX + 8.4f, -63.0f + bobY)
		canvas.drawOval(oval, fillPaint)

		setStroke(outfit.coatShade, (pose.alpha * 0.72f).toInt(), 1.5f)
		canvas.drawLine(swayX - 1.0f, -61f + bobY, swayX - 1.5f + hemShift * 0.4f, hemY - 0.8f, strokePaint)
	}

	private fun drawScarf(canvas: Canvas, state: LoneTreeWalkerState, outfit: OutfitPalette) {
		val swayX = pose.swayX
		val wind = state.windStrength.coerceIn(0f, 1.5f)
		val flutter = sin(state.timeSeconds * (2.5f + wind * 2.1f)) * (1.1f + wind * 2.4f)
		val secondWave = cos(state.timeSeconds * (1.8f + wind * 1.5f) + 1.1f) * (0.8f + wind * 1.7f)
		val neckY = -80.2f + pose.bobY

		// Flowing left ribbon tail echoing the concept image's draped red scarf.
		val leftReach = 20.5f + wind * 6.5f
		ribbon.x0 = swayX - 3.5f
		ribbon.y0 = neckY + 1.8f
		ribbon.cx = swayX - 11.5f
		ribbon.cy = neckY + 3.2f + flutter * 0.5f
		ribbon.x1 = swayX - leftReach
		ribbon.y1 = neckY + 7.2f + secondWave
		ribbon.baseHalfWidth = 2.6f
		ribbon.tipHalfWidth = 1.1f
		drawScarfRibbon(canvas, outfit)

		// Diagonal back drape sweeping softly over the right shoulder blade.
		val rightReach = 13.5f + wind * 7.0f
		ribbon.x0 = swayX - 0.8f
		ribbon.y0 = neckY + 1.2f
		ribbon.cx = swayX + 6.5f
		ribbon.cy = neckY + 8.5f - flutter * 0.35f
		ribbon.x1 = swayX + rightReach
		ribbon.y1 = neckY + 13.8f + flutter * 0.65f
		ribbon.baseHalfWidth = 2.8f
		ribbon.tipHalfWidth = 1.2f
		drawScarfRibbon(canvas, outfit)

		// Snug wrapped collar around the nape.
		setFill(outfit.scarfShade, pose.alpha)
		oval.set(swayX - 7.6f, neckY - 1.4f, swayX + 7.6f, neckY + 4.4f)
		canvas.drawOval(oval, fillPaint)
		setFill(outfit.scarf, pose.alpha)
		oval.set(swayX - 7.2f, neckY - 2.0f, swayX + 7.2f, neckY + 3.4f)
		canvas.drawOval(oval, fillPaint)
		setStroke(outfit.scarfHighlight, (pose.alpha * 0.55f).toInt(), 1.3f)
		canvas.drawLine(swayX - 5.0f, neckY - 0.6f, swayX + 4.6f, neckY - 0.4f, strokePaint)
	}

	private fun drawScarfRibbon(canvas: Canvas, outfit: OutfitPalette) {
		val midHalfWidth = (ribbon.baseHalfWidth + ribbon.tipHalfWidth) * 0.55f
		scarfPath.rewind()
		scarfPath.moveTo(ribbon.x0, ribbon.y0 - ribbon.baseHalfWidth)
		scarfPath.quadTo(ribbon.cx, ribbon.cy - midHalfWidth, ribbon.x1, ribbon.y1 - ribbon.tipHalfWidth)
		scarfPath.lineTo(ribbon.x1, ribbon.y1 + ribbon.tipHalfWidth)
		scarfPath.quadTo(ribbon.cx, ribbon.cy + midHalfWidth, ribbon.x0, ribbon.y0 + ribbon.baseHalfWidth)
		scarfPath.close()
		setFill(outfit.scarfShade, pose.alpha)
		canvas.drawPath(scarfPath, fillPaint)

		val innerTopMid = (ribbon.baseHalfWidth + ribbon.tipHalfWidth) * 0.36f
		val innerBottomMid = (ribbon.baseHalfWidth + ribbon.tipHalfWidth) * 0.25f
		scarfPath.rewind()
		scarfPath.moveTo(ribbon.x0, ribbon.y0 - ribbon.baseHalfWidth * 0.72f)
		scarfPath.quadTo(ribbon.cx, ribbon.cy - innerTopMid, ribbon.x1, ribbon.y1 - ribbon.tipHalfWidth * 0.65f)
		scarfPath.lineTo(ribbon.x1, ribbon.y1 + ribbon.tipHalfWidth * 0.45f)
		scarfPath.quadTo(ribbon.cx, ribbon.cy + innerBottomMid, ribbon.x0, ribbon.y0 + ribbon.baseHalfWidth * 0.45f)
		scarfPath.close()
		setFill(outfit.scarf, pose.alpha)
		canvas.drawPath(scarfPath, fillPaint)
	}

	private fun drawHeadAndHair(canvas: Canvas, state: LoneTreeWalkerState) {
		val swayX = pose.swayX
		val headCenterY = -89.2f + pose.bobY
		val hairDrift = minOf(1.6f, state.windStrength * 1.0f) * sin(state.timeSeconds * 2.1f)

		setFill(HAIR_COLOR, pose.alpha)
		oval.set(swayX - 6.0f, headCenterY - 6.8f, swayX + 6.0f, headCenterY + 6.2f)
		canvas.drawOval(oval, fillPaint)

		coatPath.rewind()
		coatPath.moveTo(swayX - 5.6f, headCenterY + 1.0f)
		coatPath.quadTo(swayX - 6.4f, headCenterY + 7.2f, swayX - 4.6f + hairDrift * 0.4f, headCenterY + 10.6f)
		coatPath.quadTo(swayX + hairDrift * 0.5f, headCenterY + 12.2f, swayX + 4.8f + hairDrift * 0.6f, headCenterY + 10.4f)
		coatPath.quadTo(swayX + 6.4f, headCenterY + 7.0f, swayX + 5.6f, headCenterY + 1.0f)
		coatPath.close()
		canvas.drawPath(coatPath, fillPaint)

		setFill(HAIR_SHEEN_COLOR, (pose.alpha * 0.42f).toInt())
		oval.set(swayX - 3.6f, headCenterY - 5.2f, swayX + 3.2f, headCenterY - 1.2f)
		canvas.drawOval(oval, fillPaint)

		if (state.facingViewer) {
			setFill(SKIN_COLOR, pose.alpha)
			oval.set(swayX - 4.6f, headCenterY - 2.4f, swayX + 4.6f, headCenterY + 6f)
			canvas.drawOval(oval, fillPaint)
		}
	}

	private fun outfitFor(season: TreeSeason) = when (season) {
		TreeSeason.WINTER -> WINTER_OUTFIT
		TreeSeason.AUTUMN -> AUTUMN_OUTFIT
		TreeSeason.SUMMER -> SUMMER_OUTFIT
		TreeSeason.SPRING, TreeSeason.AUTO -> SPRING_OUTFIT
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

	private fun stretchedY(originalY: Float) =
		originalY + (originalY - frame.split).coerceAtLeast(0f) * frame.extensionScale

	private class FrameState {
		var deepSnow = false
		var scale = 0f
		var split = 0f
		var extensionScale = 0f
		var visibility = 0f
	}

	private class PoseFrame {
		var evening = 0f
		var turnScale = 1f
		var lampX = 0f
		var lampY = 0f
		var seated = 0f
		var umbrella = false
		var swingGrip = false
		var benchSeat = false
		var leftSwing = 0f
		var swayX = 0f
		var bobY = 0f
		var alpha = 255
		var handX = 0f
		var handY = 0f
		var bend = 0f

		fun placeHand(side: Float, swing: Float) {
			bend = 5f * (1f - seated)
			when {
				side < 0f && evening > 0f -> {
					handX = lampX
					handY = lampY
				}
				side > 0f && umbrella -> {
					handX = swayX + 12f
					handY = bobY - 60f
				}
				else -> {
					bend = 0f
					handX = swayX + side * (11.5f + swing * 1.2f)
					handY = bobY - 43f + swing * 2.1f
				}
			}
		}
	}

	private class RibbonGeometry {
		var x0 = 0f
		var y0 = 0f
		var cx = 0f
		var cy = 0f
		var x1 = 0f
		var y1 = 0f
		var baseHalfWidth = 0f
		var tipHalfWidth = 0f
	}

	private class OutfitPalette(
		val coat: Int,
		val coatHighlight: Int,
		val coatShade: Int,
		val sleeve: Int,
		val sleeveShade: Int,
		val trousers: Int,
		val trousersShade: Int,
		val boots: Int,
		val hemY: Float,
		val hemHalfWidth: Float,
		val shortSleeves: Boolean,
		val hasScarf: Boolean,
		val scarf: Int = 0,
		val scarfHighlight: Int = 0,
		val scarfShade: Int = 0
	)

	private companion object {
		val WINTER_OUTFIT = OutfitPalette(
			coat = 0xFF1D273A.toInt(),
			coatHighlight = 0xFF2D3B54.toInt(),
			coatShade = 0xFF121926.toInt(),
			sleeve = 0xFF1B2436.toInt(),
			sleeveShade = 0xFF141B29.toInt(),
			trousers = 0xFF232B38.toInt(),
			trousersShade = 0xFF19202B.toInt(),
			boots = 0xFF14161A.toInt(),
			hemY = -33f,
			hemHalfWidth = 12.6f,
			shortSleeves = false,
			hasScarf = true,
			scarf = 0xFFB82224.toInt(),
			scarfHighlight = 0xFFD83B3D.toInt(),
			scarfShade = 0xFF881618.toInt()
		)

		val AUTUMN_OUTFIT = OutfitPalette(
			coat = 0xFF8B5837.toInt(),
			coatHighlight = 0xFFA46B46.toInt(),
			coatShade = 0xFF6B4125.toInt(),
			sleeve = 0xFF825233.toInt(),
			sleeveShade = 0xFF6D4328.toInt(),
			trousers = 0xFF332D29.toInt(),
			trousersShade = 0xFF25201D.toInt(),
			boots = 0xFF2A1D16.toInt(),
			hemY = -36f,
			hemHalfWidth = 12.0f,
			shortSleeves = false,
			hasScarf = true,
			scarf = 0xFFC78F32.toInt(),
			scarfHighlight = 0xFFE0AC4F.toInt(),
			scarfShade = 0xFF96691F.toInt()
		)

		val SUMMER_OUTFIT = OutfitPalette(
			coat = 0xFFD9D2C4.toInt(),
			coatHighlight = 0xFFE8E2D5.toInt(),
			coatShade = 0xFFB9B1A0.toInt(),
			sleeve = 0xFFD2CBBB.toInt(),
			sleeveShade = 0xFFB9B1A0.toInt(),
			trousers = 0xFF475B70.toInt(),
			trousersShade = 0xFF364759.toInt(),
			boots = 0xFF4E463F.toInt(),
			hemY = -45.5f,
			hemHalfWidth = 10.6f,
			shortSleeves = true,
			hasScarf = false
		)

		val SPRING_OUTFIT = OutfitPalette(
			coat = 0xFF566B56.toInt(),
			coatHighlight = 0xFF6B826A.toInt(),
			coatShade = 0xFF405140.toInt(),
			sleeve = 0xFF506450.toInt(),
			sleeveShade = 0xFF415241.toInt(),
			trousers = 0xFF313944.toInt(),
			trousersShade = 0xFF242B34.toInt(),
			boots = 0xFF3D2E25.toInt(),
			hemY = -42f,
			hemHalfWidth = 11.4f,
			shortSleeves = false,
			hasScarf = false
		)
	}
}

private fun concreteWalkerSeason(season: TreeSeason) = if (season == TreeSeason.AUTO) { TreeSeason.SPRING } else { season }

private fun inverseSmoothRange(value: Float, fadeStart: Float, hideAt: Float): Float {
	val clamped = value.coerceIn(0f, 1f)
	if (clamped >= hideAt) {
		return 0f
	}

	if (clamped <= fadeStart) {
		return 1f
	}

	return 1f - smoothStep((clamped - fadeStart) / (hideAt - fadeStart))
}

private fun smoothStep(t: Float): Float {
	val u = t.coerceIn(0f, 1f)

	return u * u * (3f - 2f * u)
}

private const val RIDER_HEIGHT = 46f
private const val WALKER_ART_WIDTH = 1440f
private const val WALKER_ART_HEIGHT = 2560f
private const val TRAIL_HORIZON_Y = 1760f
private const val VILLAGE_HORIZON_Y = 1795f
private const val TRAIL_HEIGHT = 800f
internal const val TREE_TRUNK_X = 720f
internal const val TREE_ROOT_Y = 1804f
private const val TREE_BRANCH_START_Z = 0.26f
private const val START_Z = 0.56f
private const val END_Z = 0.036f
private const val WALKER_HORIZON_HEIGHT = 16f
private const val WALKER_DEPTH_HEIGHT_GAIN = 230f
// Align the perspective depth pole with figure height (1 / heightArt) so world pace stays steady without accelerating near the tree.
private const val PACE_Z0 = WALKER_HORIZON_HEIGHT / WALKER_DEPTH_HEIGHT_GAIN
private const val D_START = 1f / (START_Z + PACE_Z0)
private const val D_END = 1f / (END_Z + PACE_Z0)

internal const val WALK_DURATION_SECONDS = 160f
private const val ROOT_DEPTH = (TREE_ROOT_Y - TRAIL_HORIZON_Y) / TRAIL_HEIGHT
private const val CROSSING_SECONDS = 32f
private const val CROSSING_SLOPE = (ROOT_DEPTH - END_Z) * TRAIL_HEIGHT / SWING_DISTANCE_FROM_TRUNK
private val CROSSING_ANGLE = Math.toDegrees(atan2(1.0, -CROSSING_SLOPE.toDouble())).toFloat() - 180f
private const val SIT_SECONDS = 3f
private const val SEATED_SECONDS = 20f
private const val TURN_SECONDS = 2f
private const val ARRIVAL = WALK_DURATION_SECONDS + CROSSING_SECONDS
private const val TURN_START = ARRIVAL + SIT_SECONDS * 2 + SEATED_SECONDS
private const val DEPARTURE = TURN_START + TURN_SECONDS
private const val VISIT_SECONDS = DEPARTURE + ARRIVAL
internal const val INITIAL_WALK_PHASE_SECONDS = 14f
private const val ENTRY_FADE_SECONDS = 3.5f
private const val EXIT_FADE_START = WALK_DURATION_SECONDS * 0.93f
private const val STEP_DURATION_SECONDS = 1.05f
private const val FOOTPRINT_LIFETIME_SECONDS = 32f
private const val MAX_VISIBLE_FOOTPRINTS = 32

private const val WALKER_FOG_FADE_START = 0.35f
internal const val WALKER_FOG_HIDE = 0.65f
private const val WALKER_SHADOW_ALPHA = 72f
private const val WALKER_SHADOW_COLOR = 0xFF161D24.toInt()
private const val FOOTPRINT_MAX_ALPHA = 136f
private const val FOOTPRINT_COLOR = 0xFF7A8088.toInt()
private const val FOOTPRINT_INNER_COLOR = 0xFF5D646E.toInt()
private const val SNOW_FOOTPRINT_RIM_COLOR = 0xFFFFFFFF.toInt()
private const val SNOW_FOOTPRINT_WALL_COLOR = 0xFF425977.toInt()
private const val SNOW_FOOTPRINT_FLOOR_COLOR = 0xFFA3B7CC.toInt()
private const val HAIR_COLOR = 0xFF1D1817.toInt()
private const val HAIR_SHEEN_COLOR = 0xFF3A312E.toInt()
private const val SKIN_COLOR = 0xFFE1C4B0.toInt()
