package xyz.attacktive.weatherd.domain.render

import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class PollenRenderingTest {
	private val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources)
	private val sunlitDay = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0.05f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0.25f,
		skyColorPreset = SkyColorPreset.SUNLIT_BLUE,
		sunVisible = true,
		moonVisible = false,
		distantAircraftEnabled = false,
		birdFlockSize = BirdFlockSize.OFF,
		grassEnabled = true,
		goldenUndergrassEnabled = true,
		treeSeason = TreeSeason.SPRING
	)

	@Test
	fun sunlitDaytimePollenIsVisibleAcrossBackdropsAndAllSeasons() {
		val photo = createBitmap(32, 32).apply { eraseColor(0xff1f5a96.toInt()) }
		renderer.backgroundPhoto = photo

		for (scene in listOf(BackdropScene.NONE, BackdropScene.LONE_TREE, BackdropScene.PHOTO)) {
			renderer.prewarmSceneryTexture(scene, TreeSeason.SPRING)
			val base = sunlitDay.copy(backdropScene = scene)
			val off = render(base, 8f)
			val on = render(base.copy(pollenEnabled = true), 8f)
			assertFalse(scene.name, on.sameAs(off))

			on.recycle()
			off.recycle()
		}

		renderer.backgroundPhoto = null
		photo.recycle()

		for (season in TreeSeason.entries) {
			val base = sunlitDay.copy(treeSeason = season)
			val off = render(base, 8f)
			val on = render(base.copy(pollenEnabled = true), 8f)
			assertFalse(season.name, on.sameAs(off))

			on.recycle()
			off.recycle()
		}
	}

	@Test
	fun nightRainFogOvercastAndZeroSunOpacitySuppressOrDimPollen() {
		val hidden = listOf(
			sunlitDay.copy(dayPhase = DayPhase.NIGHT),
			sunlitDay.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.5f, 0.5f), cloudiness = 0.75f),
			sunlitDay.copy(fogDensity = 1f, cloudiness = 0.85f),
			sunlitDay.copy(cloudiness = 0.85f)
		)

		for (params in hidden) {
			val off = render(params, 8f)
			val on = render(params.copy(pollenEnabled = true), 8f)
			assertTrue(off.sameAs(on))

			off.recycle()
			on.recycle()
		}

		val full = deltaSum(sunlitDay.copy(pollenEnabled = true), 8f)
		val dimmed = deltaSum(sunlitDay.copy(pollenEnabled = true, sunOpacity = 0.25f), 8f)
		assertTrue("Lower sun opacity must soften pollen glow ($dimmed < $full)", dimmed < full)
	}

	@Test
	fun pollenMovesDeterministicallyAcrossSceneTime() {
		val enabled = sunlitDay.copy(pollenEnabled = true)
		val first = render(enabled, 8f)
		val repeat = render(enabled, 8f)
		val later = render(enabled, 10f)
		assertTrue(first.sameAs(repeat))
		assertFalse(first.sameAs(later))
		assertNotEquals(changedPixels(enabled, 8f), changedPixels(enabled, 10f))

		first.recycle()
		repeat.recycle()
		later.recycle()

		captureIssue610EvidenceIfRequested()
	}

	@Test
	fun windChangeAtLargeClockValueChangesSpeedWithoutTeleporting() {
		val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
		val calm = sunlitDay.copy(pollenEnabled = true, grassEnabled = false, windFactor = 0.1f, windScale = 0.5f)
		val strong = calm.copy(windFactor = 1f, windScale = 2f)

		val continuous = SceneRenderer(resources)
		val initial = renderWith(continuous, calm, 3600f)
		val sameInstant = renderWith(continuous, strong, 3600f)
		val nextStep = renderWith(continuous, strong, 3600.05f)
		val freshJump = renderWith(SceneRenderer(resources), strong, 3600.05f)

		val calmRunner = SceneRenderer(resources)
		renderWith(calmRunner, calm, 3600f).recycle()
		val calmLater = renderWith(calmRunner, calm, 3602f)

		val strongRunner = SceneRenderer(resources)
		renderWith(strongRunner, calm, 3600f).recycle()
		val strongLater = renderWith(strongRunner, strong, 3602f)

		try {
			assertTrue("Wind change at the same timestamp must not teleport grains", initial.sameAs(sameInstant))

			val stepDiff = bitmapRgbDiff(initial, nextStep)
			val jumpDiff = bitmapRgbDiff(initial, freshJump)
			assertTrue("Grains must continue moving after a wind change (stepDiff=$stepDiff)", stepDiff > 0L)
			assertTrue("Short step after wind change ($stepDiff) must stay far smaller than a full field reshuffle ($jumpDiff)", stepDiff * 2L < jumpDiff)

			assertFalse("Stronger wind must change pollen motion over elapsed time", strongLater.sameAs(calmLater))

			val calmTravel = bitmapRgbDiff(initial, calmLater)
			val strongTravel = bitmapRgbDiff(initial, strongLater)
			assertTrue("Stronger wind must move pollen farther over 2s ($strongTravel > $calmTravel)", strongTravel > calmTravel)
		} finally {
			initial.recycle()
			sameInstant.recycle()
			nextStep.recycle()
			freshJump.recycle()
			calmLater.recycle()
			strongLater.recycle()
		}
	}

	private fun captureIssue610EvidenceIfRequested() {
		val tag = InstrumentationRegistry.getArguments().getString("issue610Evidence") ?: return
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val conditions = issue610Conditions()
		savePreviewBitmaps(context, tag, conditions)

		val report = StringBuilder()
		benchmarkSoftwareForeground(context, conditions, report)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			benchmarkHardwareFrames(context, conditions, report)
		}

		val reportFile = File(context.getExternalFilesDir(null), "issue610_${tag}_benchmark.txt")
		reportFile.writeText(report.toString())
		InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString("issue610Benchmark", report.toString()) })
	}

	private fun issue610Conditions(): Map<String, SceneParams> {
		val base = sunlitDay.copy(
			skyColorPreset = SkyColorPreset.NATURAL,
			sunStyle = SunStyle.SOFT_GLOW,
			sunHorizontalPosition = 0.22f,
			sunVerticalOffset = 0.05f,
			goldenUndergrassEnabled = false,
			pollenEnabled = false
		)

		return linkedMapOf(
			"baseline" to base,
			"undergrass_only" to base.copy(goldenUndergrassEnabled = true),
			"pollen_only" to base.copy(pollenEnabled = true),
			"sunlit_all" to base.copy(skyColorPreset = SkyColorPreset.SUNLIT_BLUE, goldenUndergrassEnabled = true, pollenEnabled = true)
		)
	}

	private fun savePreviewBitmaps(context: Context, tag: String, conditions: Map<String, SceneParams>) {
		val previewRenderer = SceneRenderer(context.resources, epochDay = 20_000L).apply {
			prewarmCloudTextures()
		}

		for (name in listOf("baseline", "sunlit_all")) {
			val preview = createBitmap(EVIDENCE_WIDTH, EVIDENCE_HEIGHT)
			try {
				previewRenderer.render(Canvas(preview), EVIDENCE_WIDTH, EVIDENCE_HEIGHT, conditions.getValue(name), 8f)
				val outFile = File(context.getExternalFilesDir(null), "issue610_${tag}_${name}.png")
				FileOutputStream(outFile).use { preview.compress(Bitmap.CompressFormat.PNG, 100, it) }
			} finally {
				preview.recycle()
			}
		}
	}

	private fun benchmarkSoftwareForeground(context: Context, conditions: Map<String, SceneParams>, report: StringBuilder) {
		val swBitmap = createBitmap(EVIDENCE_WIDTH, EVIDENCE_HEIGHT)
		val swCanvas = Canvas(swBitmap)
		val swRenderers = conditions.mapValues { SceneRenderer(context.resources, epochDay = 20_000L).apply { renderBackdrop(swCanvas, EVIDENCE_WIDTH, EVIDENCE_HEIGHT, it.value) } }
		val swSamples = conditions.keys.associateWith { ArrayList<Double>(BENCHMARK_MEASURED_ROUNDS) }

		try {
			runInterleavedRounds(conditions, swSamples) { name, params, round ->
				swRenderers.getValue(name).renderForeground(swCanvas, EVIDENCE_WIDTH, EVIDENCE_HEIGHT, params, round * 0.05f, includeOverlayLabels = false)
			}

			appendStats(report, "Software renderForeground (1008x2224, 60 frames after 10 warmup):", swSamples)
		} finally {
			swBitmap.recycle()
		}
	}

	private fun benchmarkHardwareFrames(context: Context, conditions: Map<String, SceneParams>, report: StringBuilder) {
		HardwareFrameCapture(EVIDENCE_WIDTH, EVIDENCE_HEIGHT).use { capture ->
			val hwRenderers = conditions.mapValues { SceneRenderer(context.resources, epochDay = 20_000L) }
			val hwSamples = conditions.keys.associateWith { ArrayList<Double>(BENCHMARK_MEASURED_ROUNDS) }
			runInterleavedRounds(conditions, hwSamples) { name, params, round ->
				capture.capture { canvas ->
					hwRenderers.getValue(name).render(canvas, EVIDENCE_WIDTH, EVIDENCE_HEIGHT, params, round * 0.05f)
				}.recycle()
			}

			appendStats(report, "Hardware full frame (1008x2224, 60 frames after 10 warmup):", hwSamples)
		}
	}

	private fun runInterleavedRounds(
		conditions: Map<String, SceneParams>,
		samples: Map<String, ArrayList<Double>>,
		renderFrame: (String, SceneParams, Int) -> Unit
	) {
		val entries = conditions.entries.toList()
		val reversed = entries.reversed()
		for (round in 0 until BENCHMARK_TOTAL_ROUNDS) {
			val ordered = if (round % 2 == 0) {
				entries
			} else {
				reversed
			}

			for ((name, params) in ordered) {
				val start = System.nanoTime()
				renderFrame(name, params, round)
				val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
				if (round >= BENCHMARK_WARMUP_ROUNDS) {
					samples.getValue(name).add(elapsedMs)
				}
			}
		}
	}

	private fun appendStats(report: StringBuilder, header: String, samples: Map<String, List<Double>>) {
		report.appendLine(header)
		for ((name, values) in samples) {
			report.appendLine(formatStats(name, values))
		}
	}

	private fun formatStats(name: String, samples: List<Double>): String {
		val sorted = samples.sorted()
		val median = sorted[sorted.size / 2]
		val p95 = sorted[((sorted.size - 1) * 0.95).roundToInt()]
		val mean = sorted.sum() / sorted.size

		return "$name: median=${"%.2f".format(median)}ms p95=${"%.2f".format(p95)}ms mean=${"%.2f".format(mean)}ms"
	}

	private fun deltaSum(enabled: SceneParams, seconds: Float): Long {
		val on = render(enabled, seconds)
		val off = render(enabled.copy(pollenEnabled = false), seconds)
		try {
			return bitmapRgbDiff(on, off)
		} finally {
			on.recycle()
			off.recycle()
		}
	}

	private fun bitmapRgbDiff(first: Bitmap, second: Bitmap): Long {
		var sum = 0L
		for (y in 0 until first.height) {
			for (x in 0 until first.width) {
				val firstPixel = first.getPixel(x, y)
				val secondPixel = second.getPixel(x, y)
				if (firstPixel != secondPixel) {
					sum += abs(Color.red(firstPixel) - Color.red(secondPixel)) + abs(Color.green(firstPixel) - Color.green(secondPixel)) + abs(Color.blue(firstPixel) - Color.blue(secondPixel))
				}
			}
		}

		return sum
	}

	private fun changedPixels(enabled: SceneParams, seconds: Float): List<Int> {
		val on = render(enabled, seconds)
		val off = render(enabled.copy(pollenEnabled = false), seconds)
		val indices = mutableListOf<Int>()
		for (y in 0 until on.height) {
			for (x in 0 until on.width) {
				if (on.getPixel(x, y) != off.getPixel(x, y)) {
					indices.add(y * on.width + x)
				}
			}
		}

		on.recycle()
		off.recycle()

		return indices
	}

	private fun render(params: SceneParams, seconds: Float) = renderWith(renderer, params, seconds)

	private fun renderWith(sceneRenderer: SceneRenderer, params: SceneParams, seconds: Float) = createBitmap(320, 480).also { bitmap ->
		sceneRenderer.render(Canvas(bitmap), bitmap.width, bitmap.height, params, seconds)
	}

	private companion object {
		const val EVIDENCE_WIDTH = 1008
		const val EVIDENCE_HEIGHT = 2224
		const val BENCHMARK_WARMUP_ROUNDS = 10
		const val BENCHMARK_MEASURED_ROUNDS = 60
		const val BENCHMARK_TOTAL_ROUNDS = BENCHMARK_WARMUP_ROUNDS + BENCHMARK_MEASURED_ROUNDS
	}
}
