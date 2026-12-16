package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.TreeSeason

@RunWith(AndroidJUnit4::class)
class GrassLayerRenderingTest {
	private val layer = GrassLayer()
	private val day = SceneParams(dayPhase = DayPhase.DAY, cloudiness = 0f, fogDensity = 0f, precipitation = null, thunder = false, windFactor = 0.3f, grassEnabled = true)

	@Test
	fun togglingGrassRestoresTheSameForeground() {
		val renderer = SceneRenderer(InstrumentationRegistry.getInstrumentation().targetContext.resources, epochDay = 1L)
		fun foreground(enabled: Boolean) = createBitmap(320, 640).also {
			renderer.renderForeground(Canvas(it), it.width, it.height, day.copy(grassEnabled = enabled), 0f, celebrationEpochMillis = 0L)
		}

		val bare = foreground(false)
		val meadow = foreground(true)
		assertFalse(bare.sameAs(meadow))
		assertTrue(bare.sameAs(foreground(false)))
	}

	@Test
	fun seasonRecolorsTheSameGrassWithoutChangingItsSilhouette() {
		val spring = render(day)
		val summer = render(day.copy(treeSeason = TreeSeason.SUMMER))
		val autumn = render(day.copy(treeSeason = TreeSeason.AUTUMN))
		val winter = render(day.copy(treeSeason = TreeSeason.WINTER))
		val samples = (0 until spring.width).filter { Color.alpha(spring.getPixel(it, 630)) == 255 }
		fun red(bitmap: Bitmap) = samples.sumOf { Color.red(bitmap.getPixel(it, 630)) }
		fun green(bitmap: Bitmap) = samples.sumOf { Color.green(bitmap.getPixel(it, 630)) }

		assertTrue(green(spring) > red(spring))
		assertTrue(red(summer) < red(spring))
		assertTrue(green(summer) > red(summer))
		assertTrue(red(autumn) > green(autumn))
		assertTrue(green(winter) > green(autumn))

		val silhouette = spring.extractAlpha()
		for (season in listOf(summer, autumn, winter)) {
			assertTrue(silhouette.sameAs(season.extractAlpha()))
		}
	}

	@Test
	fun heightChangesReachAndDensityAddsBladesWithoutMovingExistingOnes() {
		val short = render(day.copy(grassHeightScale = 0.4f))
		val tall = render(day.copy(grassHeightScale = 1.3f))
		val sparse = render(day.copy(grassDensityScale = 0.4f))
		val dense = render(day.copy(grassDensityScale = 1.8f))
		fun coverage(bitmap: Bitmap, row: Int) = (0 until bitmap.width).sumOf { Color.alpha(bitmap.getPixel(it, row)) }

		assertTrue(coverage(short, 480) == 0)
		assertTrue(coverage(short, 620) > 0)
		assertTrue(coverage(tall, 340) > 0)
		assertTrue(coverage(dense, 550) > coverage(sparse, 550))

		// Extra contours can change edge antialiasing, but the original blade interiors must stay covered.
		val interiors = (0 until sparse.width).filter { Color.alpha(sparse.getPixel(it, 550)) == 255 }
		assertTrue(interiors.isNotEmpty())
		assertTrue(interiors.all { Color.alpha(dense.getPixel(it, 550)) >= 240 })
	}

	@Test
	fun windMovesTipsMoreThanRootsAndFreezingTimeStopsMotion() {
		val breeze = day.copy(windScale = 0.1f)
		val gust = day.copy(windScale = 2f)
		val first = render(gust)
		val second = render(gust, 1f)
		val tips = 400 until 530
		val motion = alphaChange(first, second, tips)
		assertTrue(motion > alphaChange(render(breeze), render(breeze, 1f), tips))
		assertTrue(motion > alphaChange(first, second, 638 until 640))
		assertTrue(first.sameAs(render(gust)))

		val calm = day.copy(windFactor = 0f)
		assertTrue(render(calm).sameAs(render(calm, 1f)))
	}

	@Test
	fun grassMovementScalesOnlyTheWindBend() {
		val still = day.copy(grassMovementScale = 0f)
		val full = day.copy(grassMovementScale = 1f)
		assertTrue(render(still).sameAs(render(still, 1f)))
		assertTrue(render(still).sameAs(render(day.copy(windScale = 0f))))
		assertTrue(render(day).sameAs(render(full.copy(windScale = 0.5f))))
		assertFalse(render(full).sameAs(render(day)))
	}

	@Test
	@SdkSuppress(minSdkVersion = 29)
	fun hardwareGrassHoldsOnePoseButImmediatelyReflectsSettingAndLightingChanges() {
		val root = RenderNode("Grass test")
		root.setPosition(0, 0, 320, 640)
		val renderer = HardwareRenderer()
		ImageReader.newInstance(320, 640, PixelFormat.RGBA_8888, 2).use { images ->
			val available = Semaphore(0)
			images.setOnImageAvailableListener({ available.release() }, Handler(Looper.getMainLooper()))
			renderer.setSurface(images.surface)
			renderer.setContentRoot(root)
			renderer.isOpaque = false

			fun frame(params: SceneParams, time: Float, left: Int = 0): Bitmap {
				val canvas = root.beginRecording()
				canvas.translate(-left.toFloat(), 0f)
				layer.draw(canvas, 640f, 640f, params, time)
				root.endRecording()
				val status = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
				assertTrue("Image not delivered, renderer status $status", available.tryAcquire(3, TimeUnit.SECONDS))

				return requireNotNull(images.acquireLatestImage()).use { image ->
					val plane = image.planes.single()
					val padded = createBitmap(plane.rowStride / plane.pixelStride, image.height)
					padded.copyPixelsFromBuffer(plane.buffer)

					Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
				}
			}

			try {
				val first = frame(day, 0f)
				assertTrue(first.sameAs(frame(day, 0.04f)))
				assertFalse(first.sameAs(frame(day, 0.04f, 320)))
				assertTrue(first.sameAs(frame(day, 0.04f)))
				assertFalse(first.sameAs(frame(day, 0.1f)))

				val still = day.copy(grassMovementScale = 0f, grassHeightScale = 1.3f)
				val tall = frame(still, 0.1f)
				assertTrue(tall.sameAs(frame(still, 2f)))
				assertTrue((0 until tall.width).any { Color.alpha(tall.getPixel(it, 340)) > 0 })
				assertFalse(tall.sameAs(frame(still.copy(dayPhase = DayPhase.NIGHT), 2f)))
				assertFalse(tall.sameAs(frame(still.copy(treeSeason = TreeSeason.AUTUMN), 2f)))
				assertFalse(tall.sameAs(frame(still, 2f, 320)))
				assertTrue(tall.sameAs(frame(still, 2f)))
			} finally {
				renderer.destroy()
			}
		}
	}

	@Test
	fun strongWeatherStillRespondsToTheUpperHalfOfTheWindSlider() {
		val storm = day.copy(windFactor = 0.85f)
		assertFalse(render(storm).sameAs(render(storm.copy(windScale = 2f))))
	}

	@Test
	fun gustsLeaveBothSidesOfTheBladeRootAnchored() {
		val blade = GrassBlade(0.5f, 0.4f, 0.1f, 0.03f, 0.005f, 0f, 0)
		val point = FloatArray(2)
		for (time in listOf(0f, 1f)) {
			val path = Path()
			blade.appendTo(path, 100f, 200f, 400f, 180f, 1f, time)
			val contour = PathMeasure(path, false)
			assertTrue(contour.getPosTan(0f, point, null))
			assertTrue(point[0] == 99f && point[1] == 400f)
			assertTrue(contour.getPosTan(contour.length, point, null))
			assertTrue(point[0] == 101f && point[1] == 400f)
		}
	}

	@Test
	fun transientShortResizeBoundsTheFieldAndRestoresTheOriginalGrass() {
		val before = render(day)
		for (height in listOf(10, 1)) {
			assertTrue(grassBladeCount(2400f, height.toFloat(), 1.8f) in 1..4096)

			render(day.copy(grassDensityScale = 1.8f), width = 2400, height = height)
		}

		assertTrue(before.sameAs(render(day)))
	}

	@Test
	fun wideScrollingWorldKeepsBothEndsAsDenseAsPortrait() {
		fun coverage(worldWidth: Int, left: Int): Int {
			val bitmap = createBitmap(240, 540)
			val canvas = Canvas(bitmap)
			canvas.translate(-left.toFloat(), 0f)
			layer.draw(canvas, worldWidth.toFloat(), 540f, day, 0f)

			return (500 until 540).sumOf { y -> (0 until bitmap.width).sumOf { x -> Color.alpha(bitmap.getPixel(x, y)) } }
		}

		val minimum = coverage(240, 0) * 0.85
		assertTrue(coverage(2400, 0) > minimum)
		assertTrue(coverage(2400, 2160) > minimum)
	}

	@Test
	fun bothEdgesStayCoveredAndFoliageDarkensAtNight() {
		for ((width, height) in listOf(320 to 640, 640 to 320)) {
			val light = render(day, width = width, height = height)
			val dark = render(day.copy(dayPhase = DayPhase.NIGHT), width = width, height = height)
			val roots = height - 3
			val occupied = (0 until width).filter { Color.alpha(light.getPixel(it, roots)) > 200 }
			assertTrue(occupied.any { it < width / 10 })
			assertTrue(occupied.any { it > width * 9 / 10 })
			assertTrue(occupied.sumOf { Color.green(light.getPixel(it, roots)) } > occupied.sumOf { Color.green(dark.getPixel(it, roots)) })
		}
	}

	private fun render(params: SceneParams, time: Float = 0f, width: Int = 320, height: Int = 640) = createBitmap(width, height).also {
		layer.draw(Canvas(it), width.toFloat(), height.toFloat(), params, time)
	}

	private fun alphaChange(first: Bitmap, second: Bitmap, rows: IntRange): Int {
		var change = 0
		for (y in rows) {
			for (x in 0 until first.width) {
				change += kotlin.math.abs(Color.alpha(first.getPixel(x, y)) - Color.alpha(second.getPixel(x, y)))
			}
		}

		return change / rows.count()
	}
}
