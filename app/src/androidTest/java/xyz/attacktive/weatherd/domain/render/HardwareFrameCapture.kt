package xyz.attacktive.weatherd.domain.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue

@RequiresApi(29)
internal class HardwareFrameCapture(width: Int, height: Int) : Closeable {
	private val root = RenderNode("Scenery test").also { it.setPosition(0, 0, width, height) }
	private val available = Semaphore(0)
	private val images = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
	private val renderer = HardwareRenderer()

	init {
		images.setOnImageAvailableListener({ available.release() }, Handler(Looper.getMainLooper()))
		renderer.setSurface(images.surface)
		renderer.setContentRoot(root)
		renderer.isOpaque = false
	}

	fun capture(draw: (Canvas) -> Unit): Bitmap {
		draw(root.beginRecording())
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

	override fun close() {
		renderer.destroy()
		images.close()
	}
}
