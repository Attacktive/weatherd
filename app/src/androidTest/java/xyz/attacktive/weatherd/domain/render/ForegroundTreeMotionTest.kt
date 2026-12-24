package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle

private fun village(style: TreeStyle, phase: DayPhase = DayPhase.DAY) = debugSceneParams(
	preset = SCENE_PRESETS.single { it.name == "OVERCAST" },
	dayPhase = phase,
	backdropScene = BackdropScene.VILLAGE,
	treesEnabled = true,
	treeStyle = style,
	treeSeason = TreeSeason.WINTER,
	christmasTreeEnabled = true
)

@RunWith(AndroidJUnit4::class)
class ForegroundTreeMotionTest {
	private val layer = ForegroundTreeLayer(InstrumentationRegistry.getInstrumentation().targetContext.resources)

	private fun frame(params: SceneParams, time: Float, width: Int = 360, height: Int = 780): Bitmap {
		val image = createBitmap(width, height)
		layer.prewarm(params)
		layer.draw(Canvas(image), width.toFloat(), height.toFloat(), params, time)

		return image
	}

	@Test
	fun disablingWindRestoresStillArtworkAndFrozenTimeReplaysExactly() {
		for (style in TreeStyle.entries) {
			for (phase in listOf(DayPhase.DAY, DayPhase.NIGHT)) {
				val params = village(style, phase)
				val still = frame(params.copy(windFactor = 0f), 1.5f)
				val moving = frame(params, 1.5f)
				frame(params, 5f).recycle()
				val disabled = frame(params.copy(windScale = 0f), 1.5f)
				val resumed = frame(params, 1.5f)
				assertTrue("$style $phase gust", !still.sameAs(moving))
				assertTrue("$style $phase zero intensity", still.sameAs(disabled))
				assertTrue("$style $phase frozen", moving.sameAs(resumed))

				listOf(still, moving, disabled, resumed).forEach { it.recycle() }
			}
		}
	}

	private fun center(image: Bitmap, xs: IntRange, ys: IntRange): Float {
		var area = 0L
		var moment = 0L
		for (y in ys) {
			for (x in xs) {
				val alpha = Color.alpha(image.getPixel(x, y))
				area += alpha
				moment += alpha * x
			}
		}

		check(area > 0)

		return moment.toFloat() / area
	}

	@Test
	fun visibleGroundIsFixedAndCrownTravelIsProgressive() {
		for (style in TreeStyle.entries) {
			val evergreen = style == TreeStyle.EVERGREEN
			val params = village(style).copy(christmasTreeEnabled = false)
			var ordinary = 0f
			for (wind in listOf(params.windFactor, 0.85f)) {
				val settings = params.copy(windFactor = wind)
				val crowns = FloatArray(41)
				val trunks = FloatArray(41)
				val ground = IntArray(360 * 3)
				val sample = IntArray(ground.size)
				for (i in crowns.indices) {
					val image = frame(settings, i * 0.2f)
					crowns[i] = if (evergreen) { center(image, 55..190, 360..387) } else { center(image, 10..266, 674..692) }
					trunks[i] = if (evergreen) { center(image, 42..188, 526..530) } else { center(image, 80..210, 737..743) }
					image.getPixels(sample, 0, 360, 0, 777, 360, 3)
					image.recycle()
					if (i == 0) {
						sample.copyInto(ground)
					} else {
						assertTrue("$style visible base moved", ground.contentEquals(sample))
					}
				}

				val travel = crowns.max() - crowns.min()
				val lower = trunks.max() - trunks.min()
				assertTrue("$style crown travel $travel", travel > if (evergreen) { 7f } else { 3f })
				assertTrue("$style rigid lean $lower / $travel", lower < travel * 0.46f)

				if (wind == params.windFactor) {
					ordinary = travel
				} else {
					assertTrue("$style strong wind $travel vs $ordinary", travel > ordinary * 1.55f)
				}
			}
		}
	}

	@Test
	fun ordinaryWindHasQuietIntervalsAndGustsTravelBetweenCrowns() {
		val params = village(TreeStyle.EVERGREEN).copy(christmasTreeEnabled = false)
		val hero = FloatArray(301)
		val companion = FloatArray(hero.size)
		val quiet = IntArray(2)
		val image = createBitmap(1080, 110)
		val canvas = Canvas(image).apply { translate(0f, -355f) }
		layer.prewarm(params)
		for ((index, wind) in listOf(params.windFactor, 0.85f).withIndex()) {
			val settings = params.copy(windFactor = wind)
			for (i in hero.indices) {
				image.eraseColor(Color.TRANSPARENT)
				layer.draw(canvas, 1080f, 780f, settings, i / 10f)
				hero[i] = center(image, 270..420, 5..32)
				companion[i] = center(image, 1000..1079, 93..105)
			}

			val travel = hero.max() - hero.min()
			val shifts = (0 until 30).map { second ->
				val band = hero.slice(second * 10..second * 10 + 10)

				band.max() - band.min()
			}

			quiet[index] = shifts.count { it < travel * 0.055f }
			val mean = hero.average()
			val other = companion.average()
			val correlations = (-10..10).associateWith { lag ->
				(10..290).sumOf { i -> (hero[i] - mean) * (companion[i + lag] - other) }
			}

			val lag = correlations.maxBy { it.value }.key
			assertTrue("A gust must reach the companion later than the hero: $lag", lag in 1..9)
			assertTrue("Both trees should respond to the same gusts", correlations.getValue(lag) > 0.0)
		}

		image.recycle()
		assertTrue("Ordinary wind never rests: ${quiet[0]}", quiet[0] >= 4)
		assertTrue("Strong wind should sustain motion: ${quiet.toList()}", quiet[1] < quiet[0] / 2)
	}

	// At 1000 x 1600 the hero is exactly source size at (64, 704).
	// Match the underlying needles independently of the decoration difference image.
	private fun samples(params: SceneParams, time: Float): Array<IntArray> {
		val layers = Array(2) { IntArray(1000 * 896) }
		for (index in layers.indices) {
			val image = frame(params.copy(christmasTreeEnabled = index == 1), time, width = 1000, height = 1600)
			image.getPixels(layers[index], 0, 1000, 0, 704, 1000, 896)
			image.recycle()
		}

		for (i in layers[0].indices) {
			val plain = layers[0][i]
			val festive = layers[1][i]
			layers[0][i] = Color.green(plain) + Color.alpha(plain)
			layers[1][i] = abs(Color.red(festive) - Color.red(plain)) + abs(Color.green(festive) - Color.green(plain)) + abs(Color.blue(festive) - Color.blue(plain))
		}

		return layers
	}

	private fun displacement(before: IntArray, after: IntArray, x: Int, y: Int, radius: Int): Int {
		var best = Long.MAX_VALUE
		var shift = 0
		var energy = 0L
		for (dx in -90..120) {
			var error = 0L
			for (row in y - radius..y + radius) {
				val center = row * 1000 + x + 64
				for (pixel in center - radius..center + radius) {
					val difference = before[pixel] - after[pixel + dx]
					error += difference * difference
					if (dx == 0) {
						energy += before[pixel]
					}
				}
			}

			if (error < best) {
				best = error
				shift = dx
			}
		}

		check(energy > 0)

		return shift
	}

	@Test
	fun decorationDetailsTrackLocalNeedlesDuringGusts() {
		for (phase in listOf(DayPhase.DAY, DayPhase.NIGHT)) {
			val params = village(TreeStyle.EVERGREEN, phase).copy(windFactor = 0.85f)
			for (time in listOf(0.75f, 1.5f, 2.4f, 4.5f, 6f, 12f, 16f, 19.8f, 24.2f)) {
				val still = samples(params.copy(windScale = 0f), time)
				val gust = samples(params, time)
				fun checkAnchor(name: String, x: Int, y: Int, r: Int) {
					val needles = displacement(still[0], gust[0], x, y, r)
					val detail = displacement(still[1], gust[1], x, y, r)
					assertTrue("$name $phase t=$time detail $detail vs needles $needles", abs(needles - detail) <= 2)
				}

				checkAnchor("star", 256, 44, 20)
				checkAnchor("ornament", 246, 204, 12)
				checkAnchor("garland", 258, 451, 14)
				checkAnchor("low ornament", 324, 668, 12)

				if (phase == DayPhase.NIGHT) {
					checkAnchor("light", 256, 152, 10)
				}
			}
		}
	}
}
