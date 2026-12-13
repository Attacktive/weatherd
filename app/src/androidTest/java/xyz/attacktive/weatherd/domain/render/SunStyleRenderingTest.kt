package xyz.attacktive.weatherd.domain.render

import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.BirdFlockSize
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.Precipitation
import xyz.attacktive.weatherd.domain.model.PrecipitationKind
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.SunStyle

@RunWith(AndroidJUnit4::class)
class SunStyleRenderingTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
	private val middayHeight = celestialHeightFraction(DayPhase.DAY, 0.5f)

	@Test
	fun starburstHasItsOwnWhiteCoreInBothOrientations() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			val params = clearParams().copy(sunColorPreset = SunColorPreset.WHITE)
			val classic = render(params, width = width, height = height)
			val radiant = render(params.copy(sunStyle = SunStyle.RADIANT), width = width, height = height)
			val starburst = render(params.copy(sunStyle = SunStyle.STARBURST), width = width, height = height)
			try {
				val core = whiteCoreBounds(starburst)
				assertFalse("Starburst must have distinct artwork from Classic", starburst.sameAs(classic))
				assertFalse("Starburst must have distinct artwork from Radiant", starburst.sameAs(radiant))
				assertTrue("The white core must stay on the solar x coordinate", abs(core.centerX - width * 0.72f) <= 2f)
				assertTrue("The white core must stay on the solar y coordinate", abs(core.centerY - height * middayHeight) <= 2f)
			} finally {
				classic.recycle()
				radiant.recycle()
				starburst.recycle()
			}
		}
	}

	@Test
	fun starburstRaysSwayTogetherAroundAStationaryCore() {
		val params = clearParams().copy(
			sunStyle = SunStyle.STARBURST,
			sunColorPreset = SunColorPreset.GOLDEN,
			sunHorizontalPosition = 0.5f,
			sunbeamMode = SunbeamMode.OFF,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val renderer = renderer()
		for (scale in listOf(1f, SUN_SIZE_SCALE_RANGE.endInclusive)) {
			val sized = params.copy(sunSizeScale = scale)
			val neutral = render(sized, renderer, timeSeconds = 0f)
			val clockwise = render(sized, renderer, timeSeconds = 1.5f)
			val counterclockwise = render(sized, renderer, timeSeconds = 4.5f)
			val repeated = render(sized, renderer, timeSeconds = 7.5f)
			try {
				assertFixedSolarCore(neutral, clockwise, radius = 10f * scale)
				assertFixedSolarCore(neutral, counterclockwise, radius = 10f * scale)
				val rayRadius = 45f * scale
				assertRaySway(neutral, clockwise, 3, rayRadius)
				assertRaySway(neutral, counterclockwise, -3, rayRadius)
				assertEquals("The rays should repeat every six seconds at Sun size $scale", 0, rayRingError(clockwise, repeated, 0, rayRadius))
			} finally {
				neutral.recycle()
				clockwise.recycle()
				counterclockwise.recycle()
				repeated.recycle()
			}
		}
	}

	@Test
	fun radiantChangesTheVisibleSunWithoutChangingTheBackdrop() {
		for (phase in listOf(DayPhase.DAY, DayPhase.DAWN, DayPhase.DUSK)) {
			val classicParams = clearParams().copy(dayPhase = phase, celestialProgress = 0.25f)
			val radiantParams = classicParams.copy(sunStyle = SunStyle.RADIANT)
			val classic = render(classicParams)
			val radiant = render(radiantParams)
			val classicBackdrop = renderBackdrop(classicParams)
			val radiantBackdrop = renderBackdrop(radiantParams)

			assertFalse("Radiant must change the visible $phase sun", classic.sameAs(radiant))
			assertTrue("Sun style must not change the cached $phase backdrop", classicBackdrop.sameAs(radiantBackdrop))

			classic.recycle()
			radiant.recycle()
			classicBackdrop.recycle()
			radiantBackdrop.recycle()
		}
	}

	@Test
	fun sunStylesNeverLeakIntoHiddenNightOrWeatherVeiledScenes() {
		val base = clearParams()
		val suppressed = listOf(
			base.copy(sunVisible = false),
			base.copy(dayPhase = DayPhase.NIGHT),
			base.copy(dayPhase = DayPhase.DUSK, celestialProgress = 1f),
			base.copy(fogDensity = 0.4f),
			base.copy(cloudiness = 0.9f),
			base.copy(precipitation = Precipitation(PrecipitationKind.RAIN, 0.7f, 0.7f)),
			base.copy(thunder = true)
		)

		for (params in suppressed) {
			val classic = render(params)
			for (style in listOf(SunStyle.RADIANT, SunStyle.STARBURST)) {
				val styled = render(params.copy(sunStyle = style))
				assertTrue("Sun style $style must not alter hidden or weather-veiled light: $params", classic.sameAs(styled))
				styled.recycle()
			}

			classic.recycle()
		}
	}

	@Test
	fun dryPartlyCloudySunRetainsDistinctStyles() {
		val params = clearParams().copy(cloudiness = 0.65f, cloudScale = 0f)
		val classic = render(params)
		try {
			for (style in listOf(SunStyle.RADIANT, SunStyle.STARBURST)) {
				val styled = render(params.copy(sunStyle = style))
				try {
					assertFalse("The direct $style sun must remain visible in a dry blue gap", classic.sameAs(styled))
				} finally {
					styled.recycle()
				}
			}
		} finally {
			classic.recycle()
		}
	}

	@Test
	fun radiantCoreMatchesClassicPositionAndCompactSizeInBothOrientations() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			val params = clearParams().copy(sunColorPreset = SunColorPreset.WHITE)
			val classic = render(params, width = width, height = height)
			val radiant = render(params.copy(sunStyle = SunStyle.RADIANT), width = width, height = height)
			val classicCore = whiteCoreBounds(classic)
			val radiantCore = whiteCoreBounds(radiant)
			val expectedX = width * 0.72f
			val expectedY = height * middayHeight

			assertTrue("Radiant must have a compact bright solar core", radiantCore.width > 0 && radiantCore.height > 0)
			assertTrue("The off-center source core must land at the solar x coordinate", abs(radiantCore.centerX - expectedX) <= 2f)
			assertTrue("The off-center source core must land at the solar y coordinate", abs(radiantCore.centerY - expectedY) <= 2f)
			assertTrue("Radiant must keep a comparable core size, not use the whole source sheet as its disc", radiantCore.width.toFloat() / classicCore.width in 0.6f..1.8f)

			classic.recycle()
			radiant.recycle()
		}
	}

	@Test
	fun imageSunStylesRespectSizeWithoutMovingTheCore() {
		for (style in listOf(SunStyle.RADIANT, SunStyle.STARBURST)) {
			// Warm rays distinguish Starburst's centered whitening mask from its asymmetric ray silhouette.
			val color = if (style == SunStyle.STARBURST) {
				SunColorPreset.GOLDEN
			} else {
				SunColorPreset.WHITE
			}

			val minimumColor = if (style == SunStyle.STARBURST) {
				Color.rgb(253, 253, 253)
			} else {
				Color.rgb(245, 245, 240)
			}

			val params = clearParams().copy(sunStyle = style, sunColorPreset = color)
			val small = render(params.copy(sunSizeScale = 0.5f))
			val large = render(params.copy(sunSizeScale = 1.5f))
			val smallCore = whiteCoreBounds(small, minimumColor)
			val largeCore = whiteCoreBounds(large, minimumColor)

			assertTrue("A larger sun size must enlarge the $style core", largeCore.width > smallCore.width * 2)
			assertTrue("Resizing must keep the core anchored horizontally", abs(largeCore.centerX - smallCore.centerX) <= 2f)
			assertTrue("Resizing must keep the core anchored vertically", abs(largeCore.centerY - smallCore.centerY) <= 2f)

			small.recycle()
			large.recycle()
		}
	}

	@Test
	fun maximumLandscapeStarburstKeepsItsBrightCenterBelowTheTopEdge() {
		val params = clearParams().copy(sunStyle = SunStyle.STARBURST, sunSizeScale = SUN_SIZE_SCALE_RANGE.endInclusive)
		val renderer = renderer()
		val image = createBitmap(780, 360)
		try {
			val canvas = Canvas(image)
			renderer.renderBackdrop(canvas, image.width, image.height, params)
			renderer.renderForeground(canvas, image.width, image.height, params, 0f)
			val core = whiteCoreBounds(image, Color.rgb(253, 253, 253))
			assertTrue("The bright center must be visible", core.width > 0 && core.height > 0)
			assertTrue("Only outer rays may reach the top edge", core.top > 0)
		} finally {
			image.recycle()
		}
	}

	@Test
	fun imageSunStylesPreserveOpacityAcrossColorPresets() {
		for (style in listOf(SunStyle.RADIANT, SunStyle.STARBURST)) {
			for (size in listOf(0.5f, 1f, 2f)) {
				for (progress in listOf(0.25f, 0.5f, 0.75f)) {
					val params = clearParams().copy(sunStyle = style, sunSizeScale = size, celestialProgress = progress)
					val white = render(params.copy(sunColorPreset = SunColorPreset.WHITE))
					val orange = render(params.copy(sunColorPreset = SunColorPreset.ORANGE))
					try {
						for (row in 0 until HEIGHT) {
							for (column in 0 until WIDTH) {
								assertEquals("Changing color must preserve $style opacity at size $size, progress $progress, pixel $column,$row", Color.alpha(white.getPixel(column, row)), Color.alpha(orange.getPixel(column, row)))
							}
						}
					} finally {
						white.recycle()
						orange.recycle()
					}
				}
			}
		}
	}

	@Test
	fun starburstKeepsItsCoreAndRaysPaleAcrossWarmColorsAndDayPhases() {
		for (color in listOf(SunColorPreset.ORANGE, SunColorPreset.GOLDEN)) {
			for (phase in listOf(DayPhase.DAY, DayPhase.DAWN, DayPhase.DUSK)) {
				val params = clearParams().copy(sunStyle = SunStyle.STARBURST, sunColorPreset = color, dayPhase = phase, celestialProgress = 0.25f)
				val bitmap = render(params)
				try {
					val x = (WIDTH * 0.72f).roundToInt()
					val y = (HEIGHT * celestialHeightFraction(phase, 0.25f)).roundToInt()
					for (offset in listOf(0, 20)) {
						val pixel = bitmap.getPixel(x, y + offset)
						assertTrue("Starburst must keep visible light at core/ray offset $offset", Color.alpha(pixel) >= 40)
						assertTrue("Starburst must retain pale warm light rather than a yellow disc for $color at $phase, offset $offset: $pixel", Color.green(pixel) >= 240 && Color.blue(pixel) >= 235 && Color.red(pixel) >= Color.blue(pixel) && Color.red(pixel) - Color.blue(pixel) <= 20)
					}
				} finally {
					bitmap.recycle()
				}
			}
		}
	}

	@Test
	fun softYellowHasAWhiteCenterAndYellowGlowInEveryDiscStyle() {
		val softYellow = SunColorPreset.SOFT_YELLOW
		val renderer = renderer()
		renderer.prewarmSunTexture(SunStyle.STARBURST, softYellow)

		val x = (WIDTH * 0.72f).roundToInt()
		val y = (HEIGHT * middayHeight).roundToInt()
		for (style in SunStyle.entries.filterNot { it == SunStyle.EDGE_RAYS }) {
			val params = clearParams().copy(sunStyle = style)
			val golden = render(params.copy(sunColorPreset = SunColorPreset.GOLDEN), renderer)
			val soft = render(params.copy(sunColorPreset = softYellow), renderer)
			try {
				assertFalse("$style must distinguish Soft yellow from Golden", soft.sameAs(golden))

				val center = soft.getPixel(x, y)
				assertTrue("$style must retain a bright white core", Color.alpha(center) >= 245 && Color.blue(center) >= 245 && Color.green(center) >= 245 && Color.red(center) >= 245)

				assertTrue(
					"$style must have a visible yellow shoulder, not an all-white halo",
					(7..36).any { offset ->
						val pixel = soft.getPixel(x, y + offset)
						Color.alpha(pixel) >= 32 && Color.green(pixel) - Color.blue(pixel) >= 18
					}
				)

				for (offset in 0..36) {
					assertEquals("$style opacity must not change with color at offset $offset", Color.alpha(golden.getPixel(x, y + offset)), Color.alpha(soft.getPixel(x, y + offset)))
				}
			} finally {
				golden.recycle()
				soft.recycle()
			}
		}
	}

	@Test
	fun classicAndRadiantRetainTheirWarmOrangeCores() {
		for (style in listOf(SunStyle.CLASSIC, SunStyle.RADIANT)) {
			val bitmap = render(clearParams().copy(sunStyle = style, sunColorPreset = SunColorPreset.ORANGE))
			try {
				val pixel = bitmap.getPixel((WIDTH * 0.72f).roundToInt(), (HEIGHT * middayHeight).roundToInt())
				assertTrue("$style must retain its existing warm Orange core", Color.red(pixel) - Color.blue(pixel) >= 35 && Color.green(pixel) - Color.blue(pixel) >= 15)
			} finally {
				bitmap.recycle()
			}
		}
	}

	@Test
	fun classicOrangeDoesNotFormABrighterWhiteRingAroundItsCore() {
		val bitmap = render(clearParams().copy(sunColorPreset = SunColorPreset.ORANGE))
		try {
			val x = (WIDTH * 0.72f).roundToInt()
			val y = (HEIGHT * middayHeight).roundToInt()
			val core = bitmap.getPixel(x, y)
			val shoulder = bitmap.getPixel(x, y + 8)
			val coreLight = Color.green(core) + Color.blue(core)
			val shoulderLight = Color.green(shoulder) + Color.blue(shoulder)

			assertTrue("The inner shoulder must not bleach into a brighter ring around the Orange core: $coreLight -> $shoulderLight", shoulderLight <= coreLight + 5)
		} finally {
			bitmap.recycle()
		}
	}

	@Test
	fun imageSunStylesFadeContinuouslyAtSunset() {
		for (style in listOf(SunStyle.RADIANT, SunStyle.STARBURST)) {
			val alphas = listOf(0.15f, 0.65f, 0.93f).map { progress ->
				val params = clearParams().copy(sunStyle = style, dayPhase = DayPhase.DUSK, celestialProgress = progress)
				val bitmap = render(params)
				val x = (WIDTH * 0.72f).roundToInt()
				val y = (HEIGHT * (0.26f + (0.58f - 0.26f) * progress)).roundToInt()
				val alpha = Color.alpha(bitmap.getPixel(x, y))
				bitmap.recycle()
				alpha
			}

			assertTrue("$style must be visible before the sunset fade", alphas[0] >= 245)
			assertTrue("$style must fade with the existing solar visibility", alphas[0] > alphas[1] && alphas[1] > alphas[2])
			assertTrue("$style must disappear by late dusk", alphas[2] <= 2)
		}
	}

	@Test
	fun switchingStylesAndColorsDoesNotLeaveStaleTextureOrPaint() {
		val switched = renderer()
		val controls = SunStyle.entries.associateWith { renderer() }

		val sequence = listOf(
			clearParams(),
			clearParams().copy(sunStyle = SunStyle.RADIANT, sunColorPreset = SunColorPreset.ORANGE),
			clearParams().copy(sunColorPreset = SunColorPreset.WHITE),
			clearParams().copy(sunStyle = SunStyle.RADIANT, sunColorPreset = SunColorPreset.WHITE),
			clearParams().copy(sunStyle = SunStyle.STARBURST, sunColorPreset = SunColorPreset.ORANGE),
			clearParams().copy(sunStyle = SunStyle.STARBURST, sunColorPreset = SunColorPreset.WHITE),
			clearParams().copy(sunStyle = SunStyle.EDGE_RAYS),
			clearParams()
		)

		for (params in sequence) {
			val actual = render(params, switched)
			for ((style, control) in controls) {
				val expected = render(params.copy(sunStyle = style), control)
				if (style == params.sunStyle) {
					assertTrue("Switching must match an isolated $style renderer with matching color/frame history", actual.sameAs(expected))
				}

				expected.recycle()
			}

			actual.recycle()
		}
	}

	@Test
	fun sunDiscStylesKeepProceduralLensFlarePreferenceAndIndependentMotion() {
		for (style in SunStyle.entries.filterNot { it == SunStyle.EDGE_RAYS }) {
			val params = clearParams().copy(sunStyle = style, lensFlareMotionEnabled = true)
			val disabled = render(params)
			val enabled = render(params.copy(lensFlareEnabled = true))
			val movedRenderer = renderer().apply {
				lensFlareOffsetX = 0.7f
				lensFlareOffsetY = -0.5f
			}

			val moved = render(params.copy(lensFlareEnabled = true), movedRenderer)
			val disabledMoved = render(params, movedRenderer)
			try {
				assertFalse("$style must keep the separate procedural lens flare preference", disabled.sameAs(enabled))
				assertFalse("Sensor offsets must still move the separate procedural reflections", enabled.sameAs(moved))
				assertTrue("Offsets must not move $style artwork when flare is disabled", disabled.sameAs(disabledMoved))
			} finally {
				disabled.recycle()
				enabled.recycle()
				moved.recycle()
				disabledMoved.recycle()
			}
		}
	}

	@Test
	fun softGlowLensFlareDrawsAScalableRainbowAndSoftReflections() {
		val renderer = renderer()
		val params = clearParams().copy(sunStyle = SunStyle.SOFT_GLOW, sunbeamMode = SunbeamMode.OFF, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)
		val withoutFlare = render(params, renderer)
		val withFlare = render(params.copy(lensFlareEnabled = true), renderer)
		val largerRainbow = render(params.copy(lensFlareEnabled = true, rainbowSizeScale = 1.4f), renderer)
		val classic = render(params.copy(sunStyle = SunStyle.CLASSIC), renderer)
		try {
			// The rainbow crosses below and to the right of the Sun; the reflections trail down and left.
			val arcXs = 260..320
			val sunY = (HEIGHT * middayHeight).roundToInt()
			val arcYs = sunY + 92..sunY + 121
			assertTrue("Lens flare must add the Soft glow rainbow", arcYs.any { y -> arcXs.any { x -> withoutFlare.getPixel(x, y) != withFlare.getPixel(x, y) } })
			assertTrue("Rainbow size must change the Soft glow arc", arcYs.any { y -> arcXs.any { x -> withFlare.getPixel(x, y) != largerRainbow.getPixel(x, y) } })

			// The reflection near the optical center lies beyond even the 140% arc.
			val reflectionXs = 175..191
			val reflectionYs = 372..388
			assertTrue("Lens flare must brighten the reflection region", reflectionYs.any { y -> reflectionXs.any { x -> Color.alpha(withFlare.getPixel(x, y)) > Color.alpha(withoutFlare.getPixel(x, y)) } })
			assertTrue("Rainbow size must not change Soft glow reflections", reflectionYs.all { y -> reflectionXs.all { x -> withFlare.getPixel(x, y) == largerRainbow.getPixel(x, y) } })
			assertFalse("Soft glow must remain distinct from Classic with Lens flare off", withoutFlare.sameAs(classic))

			if (InstrumentationRegistry.getArguments().getString("softGlowEvidence") == "true") {
				val context = InstrumentationRegistry.getInstrumentation().targetContext
				for (style in listOf(SunStyle.CLASSIC, SunStyle.SOFT_GLOW)) {
					val image = createBitmap(WIDTH, HEIGHT)
					try {
						val scene = params.copy(sunStyle = style, lensFlareEnabled = true)
						val canvas = Canvas(image)
						renderer.renderBackdrop(canvas, WIDTH, HEIGHT, scene)
						renderer.renderForeground(canvas, WIDTH, HEIGHT, scene, 0f)
						File(context.getExternalFilesDir(null), "issue-526-$style.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
					} finally {
						image.recycle()
					}
				}
			}
		} finally {
			withoutFlare.recycle()
			withFlare.recycle()
			largerRainbow.recycle()
			classic.recycle()
		}
	}

	@Test
	fun largeSoftGlowReflectionsStayVisibleAcrossTheOpticalCenter() {
		val renderer = renderer()
		val large = clearParams().copy(dayPhase = DayPhase.DAWN, sunStyle = SunStyle.SOFT_GLOW, sunSizeScale = 2f, sunbeamMode = SunbeamMode.OFF, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)
		for (progress in listOf(0.24f, 0.26f)) {
			val params = large.copy(celestialProgress = progress)
			val withoutFlare = render(params, renderer, width = HEIGHT, height = WIDTH)
			val withFlare = render(params.copy(lensFlareEnabled = true), renderer, width = HEIGHT, height = WIDTH)
			try {
				val x = 315
				val y = 180
				assertTrue("The far reflection must stay away from the Sun at dawn progress $progress", Color.alpha(withFlare.getPixel(x, y)) - Color.alpha(withoutFlare.getPixel(x, y)) >= 8)
			} finally {
				withoutFlare.recycle()
				withFlare.recycle()
			}
		}
	}

	@Test
	fun sunOpacityFadesEveryStyleWithoutChangingTwilightLighting() {
		val params = clearParams().copy(
			dayPhase = DayPhase.DAWN,
			celestialProgress = 0.65f,
			sunbeamMode = SunbeamMode.OFF,
			distantAircraftEnabled = false,
			birdFlockSize = BirdFlockSize.OFF
		)

		val renderer = renderer()
		for (style in SunStyle.entries) {
			val full = params.copy(sunStyle = style)
			val faint = full.copy(sunOpacity = 0.25f)
			val fullImage = render(full, renderer)
			val faintImage = render(faint, renderer)
			val fullBackdrop = renderBackdrop(full)
			val faintBackdrop = renderBackdrop(faint)
			try {
				val faintAlpha = alphaMass(faintImage)
				assertTrue("$style should remain visible, but substantially fainter", faintAlpha in 1 until alphaMass(fullImage) * 3 / 4)
				assertTrue("$style opacity must not dim the dawn sky", fullBackdrop.sameAs(faintBackdrop))
			} finally {
				fullImage.recycle()
				faintImage.recycle()
				fullBackdrop.recycle()
				faintBackdrop.recycle()
			}
		}
	}

	@Test
	fun enabledLensFlareAndSunbeamsFadeWithTheSun() {
		val baseline = clearParams().copy(sunbeamMode = SunbeamMode.OFF, distantAircraftEnabled = false, birdFlockSize = BirdFlockSize.OFF)
		val renderer = renderer()
		for (enabled in listOf(baseline.copy(lensFlareEnabled = true), baseline.copy(sunbeamMode = SunbeamMode.CLEAR_SKIES_TOO))) {
			fun extraAlpha(opacity: Float): Int {
				val withEffect = render(enabled.copy(sunOpacity = opacity), renderer)
				val withoutEffect = render(baseline.copy(sunOpacity = opacity), renderer)
				try {
					return alphaMass(withEffect) - alphaMass(withoutEffect)
				} finally {
					withEffect.recycle()
					withoutEffect.recycle()
				}
			}

			val full = extraAlpha(1f)
			val faint = extraAlpha(0.25f)

			assertTrue("Effect should remain enabled but fade with Sun opacity ($full → $faint)", faint in 1 until full * 3 / 4)
		}
	}

	@Test
	fun radiantGlowFadesBeforeTheTopTextureBoundary() {
		for ((width, height) in listOf(360 to 780, 780 to 360)) {
			val bitmap = render(clearParams().copy(sunStyle = SunStyle.RADIANT), width = width, height = height)
			val span = minOf(width, height)
			val centerX = width * 0.72f
			// The submitted sheet's top border lands here at the default core-matched size.
			val top = (height * middayHeight - span * 0.109f).roundToInt()
			val left = (centerX - span * 0.06f).roundToInt()
			val right = (centerX + span * 0.06f).roundToInt()

			try {
				for (y in top - 1..top + 2) {
					for (x in left..right) {
						assertTrue("The outer glow must disappear before its rectangular texture boundary at $x,$y", Color.alpha(bitmap.getPixel(x, y)) <= 2)
					}
				}
			} finally {
				bitmap.recycle()
			}
		}
	}

	@Test
	fun radiantOuterHazeAndBakedTailStaySubtleWithoutDimmingTheCore() {
		val bitmap = render(clearParams().copy(sunStyle = SunStyle.RADIANT))
		val centerX = WIDTH * 0.72f
		val centerY = HEIGHT * middayHeight
		val outerHazeX = (centerX + WIDTH * 0.08f).roundToInt()
		val tailX = (centerX + WIDTH * 0.07f).roundToInt()
		val tailY = (centerY + WIDTH * 0.135f).roundToInt()

		try {
			assertTrue("The solar core must retain its overexposed opacity", Color.alpha(bitmap.getPixel(centerX.roundToInt(), centerY.roundToInt())) >= 245)
			assertTrue("The outer haze must not form an opaque pale annulus", Color.alpha(bitmap.getPixel(outerHazeX, centerY.roundToInt())) <= 32)
			assertTrue("The distant baked reflection must not form a separate glowing blob", Color.alpha(bitmap.getPixel(tailX, tailY)) <= 2)
		} finally {
			bitmap.recycle()
		}
	}

	private fun renderer() = SceneRenderer(resources).apply {
		prewarmCloudTextures()
		SunStyle.entries.forEach { prewarmSunTexture(it) }
	}

	private fun render(params: SceneParams, renderer: SceneRenderer = renderer(), width: Int = WIDTH, height: Int = HEIGHT, timeSeconds: Float = 0f): Bitmap {
		val bitmap = createBitmap(width, height)
		renderer.renderForeground(Canvas(bitmap), width, height, params, timeSeconds)

		return bitmap
	}

	private fun renderBackdrop(params: SceneParams): Bitmap {
		val bitmap = createBitmap(WIDTH, HEIGHT)
		renderer().renderBackdrop(Canvas(bitmap), WIDTH, HEIGHT, params)

		return bitmap
	}

	private fun alphaMass(bitmap: Bitmap): Int {
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

		return pixels.sumOf { Color.alpha(it) }
	}

	private fun assertFixedSolarCore(reference: Bitmap, frame: Bitmap, radius: Float) {
		val centerX = WIDTH * 0.5f
		val centerY = HEIGHT * middayHeight
		assertTrue("The stationary white core must be visible", Color.alpha(reference.getPixel(centerX.toInt(), centerY.toInt())) >= 245)
		for (y in (centerY - radius).toInt()..(centerY + radius).toInt()) {
			for (x in (centerX - radius).toInt()..(centerX + radius).toInt()) {
				val dx = x + 0.5f - centerX
				val dy = y + 0.5f - centerY
				if (dx * dx + dy * dy <= radius * radius) {
					assertEquals("Ray sway must leave the core pixel $x,$y unchanged", reference.getPixel(x, y), frame.getPixel(x, y))
				}
			}
		}
	}

	private fun assertRaySway(neutral: Bitmap, frame: Bitmap, shiftDegrees: Int, radius: Float) {
		val expectedError = rayRingError(neutral, frame, shiftDegrees, radius)
		val staticError = rayRingError(neutral, frame, 0, radius)
		assertTrue("Expected $shiftDegrees° sway to align the rays: aligned error $expectedError, static error $staticError", expectedError < staticError * 0.55)
	}

	// This annulus is outside the fixed core and inside the independently moving dust motes.
	private fun rayRingError(reference: Bitmap, frame: Bitmap, shiftDegrees: Int, radius: Float): Int {
		fun alphaAt(bitmap: Bitmap, degrees: Int): Int {
			val angle = Math.toRadians(degrees.toDouble())
			val x = (WIDTH * 0.5 + radius * cos(angle)).roundToInt()
			val y = (HEIGHT * middayHeight + radius * sin(angle)).roundToInt()

			return Color.alpha(bitmap.getPixel(x, y))
		}

		return (0 until 360).sumOf { abs(alphaAt(reference, it) - alphaAt(frame, it + shiftDegrees)) }
	}

	private fun whiteCoreBounds(bitmap: Bitmap, minimumColor: Int = Color.rgb(245, 245, 240)): CoreBounds {
		var left = bitmap.width
		var right = -1
		var top = bitmap.height
		var bottom = -1
		for (y in 0 until bitmap.height) {
			for (x in 0 until bitmap.width) {
				val pixel = bitmap.getPixel(x, y)
				if (Color.alpha(pixel) >= 245 && Color.red(pixel) >= Color.red(minimumColor) && Color.green(pixel) >= Color.green(minimumColor) && Color.blue(pixel) >= Color.blue(minimumColor)) {
					left = minOf(left, x)
					right = maxOf(right, x)
					top = minOf(top, y)
					bottom = maxOf(bottom, y)
				}
			}
		}

		return CoreBounds(left, right, top, bottom)
	}

	private fun clearParams() = SceneParams(
		dayPhase = DayPhase.DAY,
		cloudiness = 0f,
		fogDensity = 0f,
		precipitation = null,
		thunder = false,
		windFactor = 0.2f,
		lensFlareEnabled = false,
		celestialProgress = 0.5f
	)

	private data class CoreBounds(val left: Int, val right: Int, val top: Int, val bottom: Int) {
		val width = (right - left + 1).coerceAtLeast(0)
		val height = (bottom - top + 1).coerceAtLeast(0)
		val centerX = (left + right) / 2f
		val centerY = (top + bottom) / 2f
	}

	private companion object {
		const val WIDTH = 360
		const val HEIGHT = 780
	}
}
