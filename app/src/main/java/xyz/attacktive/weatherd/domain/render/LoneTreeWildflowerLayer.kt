package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import java.util.IdentityHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import xyz.attacktive.weatherd.domain.model.TreeSeason

private const val REFERENCE_WIDTH = 1440f
private const val REFERENCE_HEIGHT = 2560f
private const val MEADOW_MIN_Y = 1836f
private const val MEADOW_MAX_Y = 2536f
private const val PORTRAIT_ASPECT = 0.46f
private const val CENTRAL_TARGET_COUNT = 54
private const val EXTENSION_TARGET_COUNT = 26
private const val MAX_INDIVIDUAL_MEADOWS = 16
private const val DAISY = 3
private const val POPPY = 4

internal fun loneTreeTrailHalfWidth(refY: Float) = 8f + 166f * ((refY - 1760f) / 800f).pow(1.1f)

internal data class LoneTreeWildflower(
	val u: Float,
	val refY: Float,
	val depth: Float,
	val kind: Int,
	val radius: Float,
	val stemLength: Float,
	val lean: Float,
	val phase: Float,
	val petalCount: Int,
	val autumnKeep: Boolean
)

internal object LoneTreeWildflowerField {
	fun isExcludedFromCentralMeadow(refX: Float, refY: Float): Boolean {
		if (refY < MEADOW_MIN_Y || refY > MEADOW_MAX_Y) {
			return true
		}

		// Keep the exposed root mound clear directly beneath the trunk.
		if (refX in 655f..785f && refY < 1858f) {
			return true
		}

		// Mirror paint_trail in generate-lone-tree.py, allowing for the verge and windblown stems.
		return abs(refX - loneTreeTrailCenterX(refY)) < loneTreeTrailHalfWidth(refY) * 1.18f + 18f
	}

	fun centralMeadowFlowers(): List<LoneTreeWildflower> {
		val flowers = ArrayList<LoneTreeWildflower>(CENTRAL_TARGET_COUNT)
		val state = LcgState(553)
		var attempts = 0
		while (flowers.size < CENTRAL_TARGET_COUNT && attempts < 2500) {
			attempts++
			val anchorU = 0.03f + state.nextFloat() * 0.94f
			val anchorY = MEADOW_MIN_Y + state.nextFloat().pow(0.92f) * (MEADOW_MAX_Y - MEADOW_MIN_Y)
			val clusterSize = nextClusterSize(state)
			addCluster(flowers, state, anchorU, anchorY, clusterSize, isExtension = false)
		}

		return flowers
	}

	fun extensionTileFlowers(tileIndex: Int): List<LoneTreeWildflower> {
		val flowers = ArrayList<LoneTreeWildflower>(EXTENSION_TARGET_COUNT)
		val state = LcgState(55300 + tileIndex * 7919)
		var attempts = 0
		while (flowers.size < EXTENSION_TARGET_COUNT && attempts < 1400) {
			attempts++
			val anchorU = 0.08f + state.nextFloat() * 0.84f
			val anchorY = MEADOW_MIN_Y + state.nextFloat().pow(0.92f) * (MEADOW_MAX_Y - MEADOW_MIN_Y)
			val clusterSize = nextClusterSize(state)
			addCluster(flowers, state, anchorU, anchorY, clusterSize, isExtension = true)
		}

		return flowers
	}

	fun summerFlowers(existing: List<LoneTreeWildflower>, tileIndex: Int): List<LoneTreeWildflower> {
		val extension = tileIndex != 0
		val width = if (extension) { REFERENCE_WIDTH * 0.5f } else { REFERENCE_WIDTH }
		val state = LcgState(636 + tileIndex * 7919)
		val additions = ArrayList<LoneTreeWildflower>(existing.size)
		var attempts = 0
		while (additions.size < existing.size && attempts++ < 600) {
			addSummerCluster(existing, additions, state, width, extension)
		}

		return additions
	}

	private fun addSummerCluster(existing: List<LoneTreeWildflower>, additions: MutableList<LoneTreeWildflower>, state: LcgState, width: Float, extension: Boolean) {
		val u = state.nextFloat()
		val y = MEADOW_MIN_Y + state.nextFloat() * (MEADOW_MAX_Y - MEADOW_MIN_Y)
		val kind = if (state.nextFloat() < 0.45f) { POPPY } else { DAISY }
		val cluster = 1 + (3f * state.nextFloat()).toInt()
		for (index in 0 until cluster) {
			val memberU = jitterCoordinate(u, index, state, 124f / width)
			val memberY = jitterCoordinate(y, index, state, 62f)
			val flower = buildCandidate(state, memberU, memberY, width, kind, extension) ?: continue
			if (!hasSpacingConflict(existing, flower, width) && !hasSpacingConflict(additions, flower, width)) {
				additions.add(flower)
			}
		}
	}

	fun windStrength(windFactor: Float, windScale: Float): Float {
		if (windFactor <= 0f || windScale <= 0f) {
			return 0f
		}

		return 1.3f * windFactor / (windFactor + 0.09f) * windScale
	}

	fun tipOffset(flower: LoneTreeWildflower, rootX: Float, centerX: Float, span: Float, stemPx: Float, wind: Float, timeSeconds: Float): Pair<Float, Float> {
		val slope = currentSlope(flower, rootX, centerX, span, wind, timeSeconds)
		val tipDx = stemPx * slope
		val tipDy = -stemPx * (1f - 0.48f * slope * slope)

		return tipDx to tipDy
	}

	fun currentSlope(flower: LoneTreeWildflower, rootX: Float, centerX: Float, span: Float, wind: Float, timeSeconds: Float) =
		flower.lean + windBend((rootX - centerX) / span, flower.depth, flower.phase, wind, timeSeconds)

	fun windBend(position: Float, depth: Float, phase: Float, wind: Float, timeSeconds: Float): Float {
		if (wind == 0f) {
			return 0f
		}

		val wave = timeSeconds * 1.8f - position * 6f
		val gust = 0.055f + 0.062f * sin(wave) + 0.036f * sin(wave * 1.73f + timeSeconds * 0.32f) + 0.017f * sin(timeSeconds * 3.2f + phase)

		return wind * gust * (0.55f + 0.45f * depth)
	}

	private fun nextClusterSize(state: LcgState) = if (state.nextFloat() < 0.36f) { 2 } else { 1 }

	private fun addCluster(flowers: MutableList<LoneTreeWildflower>, state: LcgState, anchorU: Float, anchorY: Float, clusterSize: Int, isExtension: Boolean) {
		val target = if (isExtension) { EXTENSION_TARGET_COUNT } else { CENTRAL_TARGET_COUNT }
		val widthRef = if (isExtension) { REFERENCE_WIDTH * 0.5f } else { REFERENCE_WIDTH }
		val clusterKind = pickKind(state.nextFloat())
		for (offsetIndex in 0 until clusterSize) {
			if (flowers.size >= target) {
				return
			}

			val memberU = jitterCoordinate(anchorU, offsetIndex, state, 62f / widthRef)
			val memberY = jitterCoordinate(anchorY, offsetIndex, state, 34f)
			tryAddMember(flowers, state, memberU, memberY, widthRef, clusterKind, isExtension)
		}
	}

	private fun jitterCoordinate(anchor: Float, offsetIndex: Int, state: LcgState, spread: Float) =
		if (offsetIndex == 0) {
			anchor
		} else {
			anchor + (state.nextFloat() - 0.5f) * spread
		}

	private fun tryAddMember(flowers: MutableList<LoneTreeWildflower>, state: LcgState, u: Float, refY: Float, widthRef: Float, kind: Int, isExtension: Boolean) {
		val candidate = buildCandidate(state, u, refY, widthRef, kind, isExtension) ?: return
		if (!hasSpacingConflict(flowers, candidate, widthRef)) {
			flowers.add(candidate)
		}
	}

	private fun buildCandidate(state: LcgState, u: Float, refY: Float, widthRef: Float, kind: Int, isExtension: Boolean): LoneTreeWildflower? {
		val minU = if (isExtension) { 0.08f } else { 0.03f }
		val maxU = 1f - minU
		if (u !in minU..maxU || refY !in MEADOW_MIN_Y..MEADOW_MAX_Y) {
			return null
		}

		val refX = u * widthRef
		if (!isExtension && isExcludedFromCentralMeadow(refX, refY)) {
			return null
		}

		val depth = ((refY - MEADOW_MIN_Y) / (MEADOW_MAX_Y - MEADOW_MIN_Y)).coerceIn(0f, 1f)
		val size = if (kind == POPPY || kind == DAISY) { 1.45f } else { 1f }
		val radius = (3.4f + depth * 5.2f) * (0.82f + state.nextFloat() * 0.36f) * size
		val stemLength = (11f + depth * 28f) * (0.84f + state.nextFloat() * 0.34f) * size
		val lean = (state.nextFloat() - 0.5f) * 0.42f
		val phase = state.nextFloat() * (2f * PI.toFloat())
		val petalCount = when (kind) {
			DAISY -> 12
			POPPY -> 5
			else -> if (state.nextFloat() < 0.55f) { 5 } else { 4 }
		}

		val autumnKeep = kind < 2 && state.nextFloat() < 0.38f

		return LoneTreeWildflower(u, refY, depth, kind, radius, stemLength, lean, phase, petalCount, autumnKeep)
	}

	private fun hasSpacingConflict(flowers: List<LoneTreeWildflower>, candidate: LoneTreeWildflower, widthRef: Float): Boolean {
		val minDistance = if (candidate.kind == DAISY || candidate.kind == POPPY) { 18f + candidate.depth * 18f } else { 28f + candidate.depth * 30f }
		val candidateX = candidate.u * widthRef
		for (existing in flowers) {
			val dx = existing.u * widthRef - candidateX
			val dy = (existing.refY - candidate.refY) * 1.45f
			if (hypot(dx, dy) < minDistance) {
				return true
			}
		}

		return false
	}

	private fun pickKind(roll: Float) = when {
		roll < 0.42f -> 0
		roll < 0.76f -> 1
		else -> 2
	}

	private class LcgState(private var seed: Int) {
		fun nextFloat(): Float {
			seed = seed * 1664525 + 1013904223

			return (seed ushr 8) / 16777216f
		}
	}
}

/** World-space tips for the insect pass, after the scenery translation is restored. */
internal class MeadowFlowerTargets {
	private val xs = FloatArray(8)
	private val ys = FloatArray(xs.size)
	private var occupied = 0
	var count = 0
		private set

	fun x(index: Int) = xs[index]
	fun y(index: Int) = ys[index]

	fun clear() {
		count = 0
		occupied = 0
	}

	fun add(x: Float, y: Float) {
		xs[count] = x
		ys[count] = y
		count++
	}

	// Neither a gust nor a launcher swipe may reorder a flight.
	fun reserve(rootX: Float, width: Float, stem: Float): Boolean {
		if (count == xs.size || rootX < stem || rootX >= width - stem) {
			return false
		}

		val slot = 1 shl (rootX * xs.size / width).toInt()
		if (occupied and slot != 0) {
			return false
		}

		occupied = occupied or slot

		return true
	}
}

internal class LoneTreeWildflowerLayer {
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}
	private val lighting = SceneryLighting(SceneryPlane.NEAR)
	private val clip = Rect()
	private val ovalRect = RectF()
	private val stemPath = Path()
	private val petalPaths = Array(POPPY + 1) { Path() }
	private val centerPaths = Array(POPPY + 1) { Path() }
	private val centralFlowers = LoneTreeWildflowerField.centralMeadowFlowers()
	private val summerFlowers by lazy { LoneTreeWildflowerField.summerFlowers(centralFlowers, 0) }
	private val summerExtensions = HashMap<Int, List<LoneTreeWildflower>>()
	private val summerVerge by lazy { LoneTreeSummerVerge() }
	private val extensionCache = HashMap<Int, List<LoneTreeWildflower>>()
	private val petalCache = IdentityHashMap<LoneTreeWildflower, Blossom>()
	private val visibleFlowers = ArrayList<Blossom>()
	private var petalScale = Float.NaN
	private val frame = FrameState()
	val flowerTargets = MeadowFlowerTargets()
	private var targetWidth = 0f
	private var targetOffsetX = 0f
	private var targetOffsetY = 0f

	private val springPetals = intArrayOf(0xFFF6F2E8.toInt(), 0xFFF2CD46.toInt(), 0xFFB88CE0.toInt())
	private val summerPetals = intArrayOf(0xFFFAF6EC.toInt(), 0xFFEBC030.toInt(), 0xFFA272CE.toInt(), 0xFFFFFBEF.toInt(), 0xFFE43B23.toInt())
	private val autumnPetals = intArrayOf(0xFFE0D5C1.toInt(), 0xFFD0A03B.toInt(), 0xFFD0A03B.toInt())

	private val springCenters = intArrayOf(0xFFE5B735.toInt(), 0xFFC7841E.toInt(), 0xFFE8C654.toInt())
	private val summerCenters = intArrayOf(0xFFE5B735.toInt(), 0xFFC7841E.toInt(), 0xFFE8C654.toInt(), 0xFFF7BA28.toInt(), 0xFF43221A.toInt())
	private val autumnCenters = intArrayOf(0xFFB58C35.toInt(), 0xFF996824.toInt(), 0xFF996824.toInt())

	fun draw(canvas: Canvas, width: Float, height: Float, meadowDestination: RectF, params: SceneParams, timeSeconds: Float) {
		flowerTargets.clear()
		if (params.treeSeason == TreeSeason.WINTER || width <= 0f || height <= 0f) {
			return
		}

		frame.scale = height / REFERENCE_HEIGHT
		frame.split = groundSplit(meadowDestination)
		frame.extensionScale = height * params.sceneryVerticalOffset.coerceAtLeast(0f) / (height - frame.split)
		frame.span = height * PORTRAIT_ASPECT
		frame.wind = LoneTreeWildflowerField.windStrength(params.windFactor, params.windScale)
		frame.season = params.treeSeason
		frame.timeSeconds = timeSeconds
		targetWidth = if (frame.season == TreeSeason.SUMMER && (showsBees(params) || showsButterflies(params) || fireflyVisibility(params) > 0f)) { width } else { 0f }
		targetOffsetX = 0f
		targetOffsetY = -height * params.sceneryVerticalOffset
		val centerX = width * 0.5f
		canvas.getClipBounds(clip)
		// During short resizes the world can span thousands of meadow tiles; keep those draws batched.
		frame.individual = canvas.isHardwareAccelerated && width <= meadowDestination.width() * MAX_INDIVIDUAL_MEADOWS
		if (petalScale != frame.scale) {
			petalCache.clear()
			petalScale = frame.scale
		}

		preparePaints(params)

		if (meadowDestination.left > 0f || meadowDestination.right < width) {
			rewindPaths()
			appendExtensionTiles(canvas, width, meadowDestination, centerX)
			renderFlowers(canvas, params)
		}

		// Render central meadow flowers relative to meadowDestination.left so portrait pixels remain identical in wide layouts.
		rewindPaths()
		val saveCount = canvas.save()
		canvas.translate(meadowDestination.left, 0f)
		targetOffsetX = meadowDestination.left
		clip.offset(-meadowDestination.left.toInt(), 0)
		if (frame.season == TreeSeason.SUMMER) {
			summerVerge.draw(canvas, fillPaint, meadowDestination.width(), frame)
			appendFlowers(canvas, summerFlowers, 0f, meadowDestination.width(), meadowDestination.width() * 0.5f)
		}

		appendFlowers(canvas, centralFlowers, 0f, meadowDestination.width(), meadowDestination.width() * 0.5f)
		renderFlowers(canvas, params)
		canvas.restoreToCount(saveCount)
	}

	private fun appendExtensionTiles(canvas: Canvas, width: Float, meadowDestination: RectF, centerX: Float) {
		val tileWidth = meadowDestination.width() * 0.5f
		if (tileWidth <= 0f) {
			return
		}

		var leftEdge = meadowDestination.left
		var leftIndex = -1
		while (leftEdge > 0f) {
			val tileLeft = leftEdge - tileWidth
			appendExtension(canvas, leftIndex, tileLeft, tileWidth, centerX)
			leftEdge = tileLeft
			leftIndex--
		}

		var rightEdge = meadowDestination.right
		var rightIndex = 1
		while (rightEdge < width) {
			appendExtension(canvas, rightIndex, rightEdge, tileWidth, centerX)
			rightEdge += tileWidth
			rightIndex++
		}
	}

	private fun appendExtension(canvas: Canvas, index: Int, left: Float, width: Float, centerX: Float) {
		val flowers = extensionFlowers(index)
		appendFlowers(canvas, flowers, left, width, centerX)
		if (frame.season == TreeSeason.SUMMER) {
			val extra = summerExtensions.getOrPut(index) { LoneTreeWildflowerField.summerFlowers(flowers, index) }
			appendFlowers(canvas, extra, left, width, centerX)
		}
	}

	private fun appendFlowers(canvas: Canvas, flowers: List<LoneTreeWildflower>, tileLeft: Float, tileWidth: Float, centerX: Float) {
		val autumnOnly = frame.season == TreeSeason.AUTUMN
		for (index in flowers.indices) {
			val flower = flowers[index]
			if (autumnOnly && !flower.autumnKeep) {
				continue
			}

			val rootX = tileLeft + flower.u * tileWidth
			val stemPx = flower.stemLength * frame.scale
			val radiusPx = flower.radius * frame.scale
			val reach = stemPx + radiusPx * 2f
			val visible = rootX + reach >= clip.left && rootX - reach <= clip.right
			val rootY = frame.groundY(flower.refY)
			val target = targetWidth > 0f && flower.kind >= DAISY && rootY < clip.bottom && rootY - stemPx >= clip.top && flowerTargets.reserve(rootX + targetOffsetX, targetWidth, stemPx)
			if (!visible && !target) {
				continue
			}

			val slope = LoneTreeWildflowerField.currentSlope(flower, rootX, centerX, frame.span, frame.wind, frame.timeSeconds)
			val tipX = rootX + stemPx * slope
			val tipY = rootY - stemPx * (1f - 0.48f * slope * slope)
			if (target) {
				flowerTargets.add(tipX + targetOffsetX, tipY + targetOffsetY)
				if (!visible) {
					continue
				}
			}

			val midX = rootX + stemPx * slope * 0.34f
			val midY = rootY - stemPx * 0.55f

			stemPath.moveTo(rootX, rootY)
			stemPath.quadTo(midX, midY, tipX, tipY)
			if (frame.individual) {
				canvas.drawPath(stemPath, stemPaint)
				stemPath.rewind()
				rememberFlower(flower, tipX, tipY, radiusPx)
			} else {
				appendBlossom(flower, tipX, tipY, radiusPx)
			}
		}
	}

	private fun appendBlossom(flower: LoneTreeWildflower, tipX: Float, tipY: Float, radiusPx: Float) {
		appendPetals(petalPaths[flower.kind], flower, tipX, tipY, radiusPx)
		val centerRx = radiusPx * 0.34f
		val centerRy = centerRx * 0.85f
		ovalRect.set(tipX - centerRx, tipY - centerRy, tipX + centerRx, tipY + centerRy)
		centerPaths[flower.kind].addOval(ovalRect, Path.Direction.CW)
	}

	private fun appendPetals(petalPath: Path, flower: LoneTreeWildflower, tipX: Float, tipY: Float, radiusPx: Float) {
		val ringRadius = radiusPx * 0.54f
		val petalRx = radiusPx * 0.48f
		val petalRy = petalRx * 0.86f
		val stepAngle = (2f * PI.toFloat()) / flower.petalCount
		for (index in 0 until flower.petalCount) {
			val angle = flower.phase + index * stepAngle
			val dx = cos(angle)
			val dy = sin(angle)
			if (flower.kind == DAISY) {
				val x = tipX + dx * radiusPx * 1.33f
				val y = tipY + dy * radiusPx * 1.09f
				val spread = radiusPx * 0.34f
				petalPath.moveTo(tipX, tipY)
				petalPath.cubicTo(x - dy * spread, y + dx * spread, x + dy * spread, y - dx * spread, tipX, tipY)
				continue
			}

			val cx = tipX + dx * ringRadius
			val cy = tipY + dy * ringRadius * 0.82f
			ovalRect.set(cx - petalRx, cy - petalRy, cx + petalRx, cy + petalRy)
			petalPath.addOval(ovalRect, Path.Direction.CW)
		}
	}

	private fun preparePaints(params: SceneParams) {
		lighting.applyTo(stemPaint, params)
		fillPaint.colorFilter = stemPaint.colorFilter
		stemPaint.color = stemColorFor(params.treeSeason)
		stemPaint.strokeWidth = maxOf(0.85f, 1.5f * frame.scale)
	}

	private fun renderFlowers(canvas: Canvas, params: SceneParams) {
		if (frame.individual) {
			renderHardwareFlowers(canvas, params)
		} else {
			renderPaths(canvas, params)
		}
	}

	private fun renderPaths(canvas: Canvas, params: SceneParams) {
		canvas.drawPath(stemPath, stemPaint)

		val petals = petalColorsFor(params.treeSeason)
		val centers = centerColorsFor(params.treeSeason)
		for (kind in petals.indices) {
			if (!petalPaths[kind].isEmpty) {
				fillPaint.color = petals[kind]
				canvas.drawPath(petalPaths[kind], fillPaint)
				fillPaint.color = centers[kind]
				canvas.drawPath(centerPaths[kind], fillPaint)
			}
		}
	}

	private fun rememberFlower(flower: LoneTreeWildflower, tipX: Float, tipY: Float, radiusPx: Float) {
		// Wind translates the whole blossom without changing its local petal geometry.
		val blossom = petalCache.getOrPut(flower) {
			Blossom(flower.kind, radiusPx).also { appendPetals(it.petals, flower, 0f, 0f, radiusPx) }
		}

		blossom.tipX = tipX
		blossom.tipY = tipY
		visibleFlowers.add(blossom)
	}

	private fun renderHardwareFlowers(canvas: Canvas, params: SceneParams) {
		val petals = petalColorsFor(params.treeSeason)
		val centers = centerColorsFor(params.treeSeason)
		for (kind in petals.indices) {
			fillPaint.color = petals[kind]
			for (index in visibleFlowers.indices) {
				val flower = visibleFlowers[index]
				if (flower.kind != kind) {
					continue
				}

				val saveCount = canvas.save()
				canvas.translate(flower.tipX, flower.tipY)
				canvas.drawPath(flower.petals, fillPaint)
				canvas.restoreToCount(saveCount)
			}

			fillPaint.color = centers[kind]
			for (index in visibleFlowers.indices) {
				val flower = visibleFlowers[index]
				if (flower.kind != kind) {
					continue
				}

				val centerRx = flower.radius * 0.34f
				val centerRy = centerRx * 0.85f
				canvas.drawOval(flower.tipX - centerRx, flower.tipY - centerRy, flower.tipX + centerRx, flower.tipY + centerRy, fillPaint)
			}
		}
	}

	private class Blossom(val kind: Int, val radius: Float) {
		val petals = Path()
		var tipX = 0f
		var tipY = 0f
	}

	internal class FrameState {
		var individual = false
		var scale = 0f
		var split = 0f
		var extensionScale = 0f
		var span = 0f
		var wind = 0f
		var season = TreeSeason.SPRING
		var timeSeconds = 0f

		fun groundY(refY: Float): Float {
			val original = refY * scale

			return original + (original - split).coerceAtLeast(0f) * extensionScale
		}
	}

	private fun rewindPaths() {
		visibleFlowers.clear()
		stemPath.rewind()
		for (kind in petalPaths.indices) {
			petalPaths[kind].rewind()
			centerPaths[kind].rewind()
		}
	}

	private fun extensionFlowers(tileIndex: Int) = extensionCache.getOrPut(tileIndex) {
		LoneTreeWildflowerField.extensionTileFlowers(tileIndex)
	}

	private fun stemColorFor(season: TreeSeason) = when (season) {
		TreeSeason.AUTO, TreeSeason.SPRING -> 0xFF536E31.toInt()
		TreeSeason.SUMMER -> 0xFF425F29.toInt()
		TreeSeason.AUTUMN -> 0xFF7D6F42.toInt()
		TreeSeason.WINTER -> 0xFF7D6F42.toInt()
	}

	private fun petalColorsFor(season: TreeSeason) = when (season) {
		TreeSeason.AUTO, TreeSeason.SPRING -> springPetals
		TreeSeason.SUMMER -> summerPetals
		TreeSeason.AUTUMN -> autumnPetals
		TreeSeason.WINTER -> autumnPetals
	}

	private fun centerColorsFor(season: TreeSeason) = when (season) {
		TreeSeason.SUMMER -> summerCenters
		TreeSeason.AUTUMN, TreeSeason.WINTER -> autumnCenters
		else -> springCenters
	}
}
