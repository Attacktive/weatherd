package xyz.attacktive.weatherd.domain.render

import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.annotation.DrawableRes
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.DayPhase

@RunWith(AndroidJUnit4::class)
class CloudLayerTest {
	private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

	@Test
	fun negativeOffsetMatchesTheSamePositionAfterAFullWrap() {
		val layer = CloudLayer(resources, R.drawable.cloud_overcast_hero)
		val before = render(layer, offset = -17.25f)
		val after = render(layer, offset = 540f * CLOUD_TEXTURE_VIEWPORTS - 17.25f)
		assertTrue("Crossing the texture boundary must not change the sampled cloud", before.sameAs(after))

		before.recycle()
		after.recycle()
	}

	@Test
	fun overcastBankDissolvesAtBothEdges() {
		for (texture in OVERCAST_TEXTURES) {
			val bitmap = decode(texture)
			val row = IntArray(bitmap.width)
			bitmap.getPixels(row, 0, bitmap.width, 0, 0, bitmap.width, 1)
			assertTrue("${name(texture)} must start effectively transparent", row.all { Color.alpha(it) <= OVERCAST_EDGE_ALPHA_MAX })

			bitmap.getPixels(row, 0, bitmap.width, 0, bitmap.height - 1, bitmap.width, 1)
			assertTrue("${name(texture)} must end effectively transparent", row.all { Color.alpha(it) <= OVERCAST_EDGE_ALPHA_MAX })

			bitmap.recycle()
		}
	}

	@Test
	fun rearBankCastsShadowsFromOutsideBothViewportEdges() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_rear_bank)
		val geometry = CloudDrawGeometry().configure(640f, 420f, 0f, viewports = 1f)
		val expected = layer.textureOpacityAt(320f, 240f, geometry, 180)
		assertTrue("Probe must land inside the bank", expected > 0.4f)

		for (offset in listOf(-640f, 640f)) {
			val shadow = CloudLayer.CumulusShadow(null, null, offset, 0f, 1f, layer, geometry, 180)
			assertEquals(expected, shadow.opacityAt(320f, 240f), 0.001f)
			assertEquals(0f, layer.textureOpacityAt(320f + offset, 240f, geometry, 180), 0f)
		}
	}

	@Test
	fun rearCumulusBankHasNoVisibleTileCut() {
		val bitmap = decode(R.drawable.cloud_cumulus_rear_bank)
		try {
			for (x in 0 until bitmap.width) {
				assertEquals("Rear bank must dissolve at its top edge", 0, Color.alpha(bitmap.getPixel(x, 0)))
				assertEquals("Rear bank must dissolve at its bottom edge", 0, Color.alpha(bitmap.getPixel(x, bitmap.height - 1)))
			}

			for (y in 0 until bitmap.height) {
				assertEquals("Rear bank must dissolve at its left edge", 0, Color.alpha(bitmap.getPixel(0, y)))
				assertEquals("Rear bank must dissolve at its right edge", 0, Color.alpha(bitmap.getPixel(bitmap.width - 1, y)))
			}
		} finally {
			bitmap.recycle()
		}
	}

	@Test
	fun cirrusPopulationsFeatherSmoothlyWithProgressiveWispStructure() {
		var previousPeakAlpha = 0
		for (texture in CIRRUS_TEXTURES) {
			val bitmap = decode(texture)
			try {
				val width = bitmap.width
				val height = bitmap.height
				val pixels = IntArray(width * height)
				bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

				var peakAlpha = 0
				var maxJoinDelta = 0
				var veiledPixels = 0
				var structuredCorePixels = 0

				for (y in 0 until height) {
					val leftEdgeAlpha = Color.alpha(pixels[y * width])
					val rightEdgeAlpha = Color.alpha(pixels[y * width + width - 1])
					maxJoinDelta = maxOf(maxJoinDelta, abs(leftEdgeAlpha - rightEdgeAlpha))

					for (x in 0 until width) {
						val alpha = Color.alpha(pixels[y * width + x])
						peakAlpha = maxOf(peakAlpha, alpha)
						if (y == 0 || y == height - 1) {
							assertEquals("${name(texture)} must dissolve to zero alpha at vertical edge y=$y", 0, alpha)
						}

						if (alpha in 1..20) {
							veiledPixels++
						} else if (alpha >= 32) {
							structuredCorePixels++
						}
					}
				}

				assertTrue("${name(texture)} must keep recognizable wisp highlights while remaining translucent, saw peak alpha $peakAlpha", peakAlpha in 48..80)
				assertTrue("${name(texture)} must wrap smoothly across horizontal tile seam, saw max edge delta $maxJoinDelta", maxJoinDelta <= 5)
				assertTrue("${name(texture)} must surround core wisps ($structuredCorePixels) with a broader feathered veil ($veiledPixels)", veiledPixels > structuredCorePixels * 3)
				assertTrue("${name(texture)} must build stronger structure across sparse -> scattered -> broken ($previousPeakAlpha -> $peakAlpha)", peakAlpha > previousPeakAlpha)

				previousPeakAlpha = peakAlpha
			} finally {
				bitmap.recycle()
			}
		}
	}

	@Test
	fun overcastBanksKeepBroadInternalShading() {
		for (texture in OVERCAST_TEXTURES) {
			val layer = CloudLayer(resources, texture)
			var darkest = 255
			var lightest = 0
			for (viewport in 0 until CLOUD_TEXTURE_VIEWPORTS.toInt()) {
				val bitmap = render(layer, offset = -540f * viewport)
				val pixels = IntArray(bitmap.width * bitmap.height)
				bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

				for (pixel in pixels) {
					if (Color.alpha(pixel) < 64) {
						continue
					}

					val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
					darkest = minOf(darkest, brightness)
					lightest = maxOf(lightest, brightness)
				}

				bitmap.recycle()
			}

			assertTrue("${name(texture)} must render visible self-shading, saw brightness $darkest..$lightest", lightest - darkest >= 30)
		}
	}

	@Test
	fun tintAndOpacityReturnToTheirPreviousAppearanceAfterAWeatherChange() {
		val layer = CloudLayer(resources, R.drawable.cloud_overcast_hero)
		val day = render(layer, tint = Color.WHITE, alpha = 180)
		val night = render(layer, tint = Color.rgb(64, 72, 90), alpha = 70)
		val dayAgain = render(layer, tint = Color.WHITE, alpha = 180)
		assertFalse("Night should not retain the daylight tint", day.sameAs(night))
		assertTrue("Returning to daylight must restore the cloud appearance", day.sameAs(dayAgain))

		day.recycle()
		night.recycle()
		dayAgain.recycle()
	}

	@Test
	fun contrastChangesCloudRgbWithoutChangingItsAlphaMask() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_sparse)
		val soft = render(layer, contrast = 0.5f)
		val strong = render(layer, contrast = 1.5f)
		val before = IntArray(soft.width * soft.height)
		val after = IntArray(strong.width * strong.height)
		soft.getPixels(before, 0, soft.width, 0, 0, soft.width, soft.height)
		strong.getPixels(after, 0, strong.width, 0, 0, strong.width, strong.height)

		var changedCloudPixels = 0
		for (index in before.indices) {
			assertEquals("Cloud contrast must preserve alpha exactly", Color.alpha(before[index]), Color.alpha(after[index]))
			if (Color.alpha(before[index]) > 0 && before[index] != after[index]) {
				changedCloudPixels++
			}
		}

		assertTrue("Cloud contrast must change visible cloud shading", changedCloudPixels > 0)
		assertTrue("Higher contrast must widen the visible RGB range", luminanceSpread(strong) > luminanceSpread(soft))

		soft.recycle()
		strong.recycle()
	}

	@Test
	fun aDeckWrapsOnItsOwnRepeatSpan() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_far, epochDay = 20_000L)
		val before = render(layer, offset = -17.25f, viewports = 2f, top = -240f)
		val after = render(layer, offset = 540f * 2f - 17.25f, viewports = 2f, top = -240f)
		val shifted = render(layer, offset = 540f - 17.25f, viewports = 2f, top = -240f)

		assertTrue("The far-cloud deck must be visible", opaqueArea(before) > 0)
		assertTrue("A two-viewport deck must repeat every two viewport widths", before.sameAs(after))
		assertFalse("Half a repeat must reveal a different visible population", before.sameAs(shifted))

		before.recycle()
		after.recycle()
		shifted.recycle()
	}

	@Test
	fun farCumulusOpacitySamplingHonorsItsCustomRepeatSpan() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_far, epochDay = 20_000L)
		val bitmap = render(layer, offset = -17.25f, viewports = 2f, top = -240f)
		val sampler = checkNotNull(layer.opacitySampler(540f, 320f, -17.25f, -240f, 255, viewports = 2f))
		var totalDifference = 0f
		var samples = 0
		var visibleSamples = 0

		for (y in 8 until bitmap.height step 16) {
			for (x in 8 until bitmap.width step 16) {
				val renderedAlpha = Color.alpha(bitmap.getPixel(x, y)) / 255f
				val sampledAlpha = sampler.opacityAt(x.toFloat(), y.toFloat())
				totalDifference += abs(renderedAlpha - sampledAlpha)
				samples++
				if (renderedAlpha > 0.1f) {
					visibleSamples++
				}
			}
		}

		assertTrue("The rendered far-cloud deck must have visible samples", visibleSamples > 0)
		assertTrue("Far-cloud opacity samples must follow the actual two-viewport repeat span, mean alpha difference was ${totalDifference / samples}", totalDifference / samples < 0.08f)

		bitmap.recycle()
	}

	@Test
	fun supportBankTextureOpacityMatchesRenderedCloudAlpha() {
		val layer = CloudLayer(resources, R.drawable.cloud_overcast_hero)
		val bitmap = createBitmap(540, 320)
		val geometry = CloudDrawGeometry().configure(540f, 320f, -17.25f, viewports = 1.72f)
		val alpha = 180
		layer.draw(Canvas(bitmap), geometry, Color.WHITE, alpha, CloudColorGrade.IDENTITY)
		var totalDifference = 0f
		var samples = 0
		var visibleSamples = 0

		for (y in 16 until bitmap.height step 32) {
			for (x in 16 until bitmap.width step 32) {
				val renderedAlpha = Color.alpha(bitmap.getPixel(x, y)) / 255f
				val sampledAlpha = layer.textureOpacityAt(x.toFloat(), y.toFloat(), geometry, alpha)
				totalDifference += abs(renderedAlpha - sampledAlpha)
				samples++
				if (renderedAlpha > 0.1f) {
					visibleSamples++
				}
			}
		}

		assertTrue("The rendered support bank must have visible samples", visibleSamples > 0)
		assertTrue("Bank opacity samples must match the actual texture, mean alpha difference was ${totalDifference / samples}", totalDifference / samples < 0.08f)

		bitmap.recycle()
	}

	@Test
	fun largerCumulusScaleOccupiesMorePixels() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_sparse)
		val small = render(layer, sizeScale = 0.5f)
		val large = render(layer, sizeScale = 2f)

		assertTrue("Larger cloud bodies must cover more pixels", opaqueArea(large) > opaqueArea(small))

		small.recycle()
		large.recycle()
	}

	@Test
	fun partlyCumulusRemainsVisibleAtHalfOpacity() {
		val layer = CloudLayer.partlyCumulus(resources, epochDay = 20_000L)
		val bitmap = render(layer, alpha = 124, viewports = 1f)
		val sampler = checkNotNull(layer.opacitySampler(540f, 320f, 0f, 0f, 124, viewports = 1f))
		var visibleSamples = 0
		var difference = 0f
		for (y in 4 until bitmap.height step 8) {
			for (x in 4 until bitmap.width step 8) {
				val rendered = Color.alpha(bitmap.getPixel(x, y)) / 255f
				val sampled = sampler.opacityAt(x.toFloat(), y.toFloat())
				if (rendered > 0.05f) {
					visibleSamples++
				}

				difference += abs(rendered - sampled)
			}
		}

		assertTrue("Half opacity must retain visible partly-cloudy masses", visibleSamples > 20)
		assertTrue("Opacity sampling must follow the drawn masses", difference / (68 * 40) < 0.05f)

		bitmap.recycle()
	}

	@Test
	fun cumulusShadowDarkensCloudsWithoutChangingTheirAlphaMask() {
		val destination = CloudLayer(resources, R.drawable.cloud_cumulus_far)
		val blocker = CloudLayer(resources, R.drawable.cloud_cumulus_far)
		val baseline = render(destination, top = -240f)
		val blockerSampler = checkNotNull(
			blocker.opacitySampler(
				540f,
				320f,
				0f,
				-240f,
				255
			)
		)

		val shadowed = render(
			destination,
			shadow = CloudLayer.CumulusShadow(
				lower = blockerSampler,
				upper = null,
				sourceOffsetX = 0f,
				sourceOffsetY = 0f,
				strength = 0.35f
			),
			top = -240f
		)

		val before = IntArray(baseline.width * baseline.height)
		val after = IntArray(shadowed.width * shadowed.height)
		baseline.getPixels(before, 0, baseline.width, 0, 0, baseline.width, baseline.height)
		shadowed.getPixels(after, 0, shadowed.width, 0, 0, shadowed.width, shadowed.height)
		var changedCloudPixels = 0
		for (index in before.indices) {
			assertEquals("A cast shadow must not change the far cloud alpha mask", Color.alpha(before[index]), Color.alpha(after[index]))
			if (Color.alpha(before[index]) > 0 && before[index] != after[index]) {
				changedCloudPixels++
			}
		}

		assertTrue("The projected blocker must darken at least part of the far cloud deck", changedCloudPixels > 0)

		baseline.recycle()
		shadowed.recycle()
	}

	@Test
	fun gradePreservesAlphaAcrossNearFarAndBankSourcesAndOpacityContrastExtremes() {
		val sources = listOf(
			CloudLayer(resources, R.drawable.cloud_cumulus_sparse, epochDay = 20_000L) to 0f,
			CloudLayer(resources, R.drawable.cloud_cumulus_far, epochDay = 20_000L) to -240f,
			CloudLayer(resources, R.drawable.cloud_overcast_hero) to 0f
		)

		val testGrades = listOf(
			cloudColorGradeFor(DayPhase.DAWN, 0.5f),
			cloudColorGradeFor(DayPhase.DUSK, 0.5f)
		)

		for ((layer, top) in sources) {
			for (alpha in listOf(64, 255)) {
				for (contrast in listOf(0.5f, 1.5f)) {
					val ungraded = render(layer, alpha = alpha, contrast = contrast, grade = CloudColorGrade.IDENTITY, top = top)
					val ungradedPixels = IntArray(ungraded.width * ungraded.height)
					ungraded.getPixels(ungradedPixels, 0, ungraded.width, 0, 0, ungraded.width, ungraded.height)
					assertTrue("The source must have visible material before comparing grade masks", ungradedPixels.any { Color.alpha(it) > 0 })

					for (grade in testGrades) {
						val graded = render(layer, alpha = alpha, contrast = contrast, grade = grade, top = top)
						val gradedPixels = IntArray(graded.width * graded.height)
						graded.getPixels(gradedPixels, 0, graded.width, 0, 0, graded.width, graded.height)

						for (index in ungradedPixels.indices) {
							val unA = Color.alpha(ungradedPixels[index])
							val grA = Color.alpha(gradedPixels[index])
							assertEquals("Alpha must be preserved identically at index $index", unA, grA)
						}

						graded.recycle()
					}

					ungraded.recycle()
				}
			}
		}
	}

	@Test
	fun heroCumulusSpritesKeepSolidHighlightsAndSoftEdges() {
		for (texture in HERO_CUMULUS_TEXTURES) {
			val alpha = alphaHistogram(texture)
			assertTrue("${name(texture)} must keep near-opaque highlights", alpha.drop(250).sum() > 0)
			assertTrue("${name(texture)} must keep a transparent background", alpha[0] > 0)
			assertTrue("${name(texture)} must keep many partial alpha levels for soft edges", alpha.count { it > 0 } > 32)
		}
	}

	@Test
	fun lowSunGradingProducesWarmerHighlightsAndCoolerShadows() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_sparse, epochDay = 20_000L)
		val grade = cloudColorGradeFor(DayPhase.DAWN, 0.5f)
		val day = render(layer)
		val material = IntArray(day.width * day.height)
		day.getPixels(material, 0, day.width, 0, 0, day.width, day.height)
		day.recycle()

		val bitmap = render(layer, tint = cumulusTint(DayPhase.DAWN, 0.5f), grade = grade)
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

		var highlightChecked = false
		var shadowChecked = false

		for ((index, pixel) in pixels.withIndex()) {
			val a = Color.alpha(pixel)
			if (a < 128) {
				continue
			}

			val r = Color.red(pixel)
			val source = material[index]
			val b = Color.blue(pixel)
			val sourceLuma = (2126 * Color.red(source) + 7152 * Color.green(source) + 722 * Color.blue(source)) / 10_000
			if (sourceLuma >= 232) {
				assertTrue("Bright crowns must warm at dawn: r=$r, b=$b", r > b && r - b > Color.red(source) - Color.blue(source))
				highlightChecked = true
			} else if (sourceLuma <= 172) {
				assertTrue("Shaded cloud bases must remain cool at dawn: r=$r, b=$b", b > r)
				shadowChecked = true
			}
		}

		assertTrue("Must have verified at least one highlight pixel", highlightChecked)
		assertTrue("Must have verified at least one shadow pixel", shadowChecked)

		bitmap.recycle()
	}

	@Test
	fun returningToSamePhaseTintAndContrastRestoresIdenticalCloudPixels() {
		val layer = CloudLayer(resources, R.drawable.cloud_cumulus_sparse)
		val dawnGrade = cloudColorGradeFor(DayPhase.DAWN, 0.5f)
		val dayGrade = cloudColorGradeFor(DayPhase.DAY, 0.5f)

		val first = render(layer, tint = Color.WHITE, contrast = 1.2f, grade = dawnGrade)
		val firstPixels = IntArray(first.width * first.height)
		first.getPixels(firstPixels, 0, first.width, 0, 0, first.width, first.height)

		val intermediate = render(layer, tint = Color.rgb(86, 96, 120), contrast = 0.8f, grade = dayGrade)
		intermediate.recycle()

		val second = render(layer, tint = Color.WHITE, contrast = 1.2f, grade = dawnGrade)
		val secondPixels = IntArray(second.width * second.height)
		second.getPixels(secondPixels, 0, second.width, 0, 0, second.width, second.height)

		for (index in firstPixels.indices) {
			assertEquals("Pixels must be identical upon returning to same params", firstPixels[index], secondPixels[index])
		}

		first.recycle()
		second.recycle()
	}

	private fun opaqueArea(bitmap: Bitmap): Int {
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

		return pixels.count { Color.alpha(it) > 0 }
	}

	private fun alphaHistogram(@DrawableRes texture: Int): IntArray {
		val bitmap = decode(texture)
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
		val histogram = IntArray(256)
		for (pixel in pixels) {
			histogram[Color.alpha(pixel)]++
		}

		bitmap.recycle()

		return histogram
	}

	private fun decode(@DrawableRes texture: Int) =
		checkNotNull(BitmapFactory.decodeResource(resources, texture, BitmapFactory.Options().apply { inScaled = false }))

	private fun name(@DrawableRes texture: Int) = resources.getResourceEntryName(texture)

	/** Mean absolute difference between horizontally adjacent pixels: higher means the deck is resolving smaller features. */
	private fun luminanceSpread(bitmap: Bitmap): Int {
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
		var minimum = 255
		var maximum = 0
		var found = false
		for (pixel in pixels) {
			if (Color.alpha(pixel) < 64) {
				continue
			}

			val luminance = (Color.red(pixel) * 2126 + Color.green(pixel) * 7152 + Color.blue(pixel) * 722) / 10_000
			minimum = minOf(minimum, luminance)
			maximum = maxOf(maximum, luminance)
			found = true
		}

		return if (found) {
			maximum - minimum
		} else {
			0
		}
	}

	private fun render(
		layer: CloudLayer,
		offset: Float = 0f,
		tint: Int = Color.WHITE,
		alpha: Int = 255,
		grade: CloudColorGrade = CloudColorGrade.IDENTITY,
		viewports: Float = CLOUD_TEXTURE_VIEWPORTS,
		shadow: CloudLayer.CumulusShadow? = null,
		sizeScale: Float = 1f,
		contrast: Float = 1f,
		top: Float = 0f
	): Bitmap {
		val bitmap = createBitmap(540, 320)
		val geometry = CloudDrawGeometry().configure(bitmap.width.toFloat(), bitmap.height.toFloat(), offset, top = top, viewports = viewports, sizeScale = sizeScale)
		layer.draw(Canvas(bitmap), geometry, tint, alpha, grade, shadow, contrast)

		return bitmap
	}

	private companion object {
		const val OVERCAST_EDGE_ALPHA_MAX = 8

		val OVERCAST_TEXTURES = listOf(
			R.drawable.cloud_overcast_hero,
			R.drawable.cloud_overcast_support,
			R.drawable.cloud_overcast_veil
		)

		val CIRRUS_TEXTURES = listOf(
			R.drawable.cloud_cirrus_sparse,
			R.drawable.cloud_cirrus_scattered,
			R.drawable.cloud_cirrus_broken
		)

		val HERO_CUMULUS_TEXTURES = listOf(
			R.drawable.cloud_cumulus_hero_broad,
			R.drawable.cloud_cumulus_hero_broad_alt,
			R.drawable.cloud_cumulus_hero_soft_broad,
			R.drawable.cloud_cumulus_hero_soft_broad_alt
		)
	}
}
