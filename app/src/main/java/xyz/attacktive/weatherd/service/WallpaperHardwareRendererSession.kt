package xyz.attacktive.weatherd.service

import android.content.ComponentCallbacks2
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.graphics.RenderNode
import android.os.Build
import android.view.Surface
import androidx.annotation.RequiresApi

/**
 * Android 10–12L (API 29–32) lack AOSP b/233388563, where `TRIM_MEMORY_COMPLETE` destroys `SkiaOpenGLPipeline`'s `EGLSurface` without clearing `CanvasContext::mNativeSurface`.
 * `Surface.lockHardwareCanvas()` hides its `HwuiContext` privately inside `Surface`, so wallpaper engines on API 29–32 use `HardwareRenderer` directly and rebind the surface on the next frame after memory trims.
 */
internal fun usesManagedHardwareRenderer(sdkInt: Int = Build.VERSION.SDK_INT) = sdkInt in Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2

internal fun shouldRebindHardwareRendererOnTrimMemory(level: Int) = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

internal interface ManagedHardwareRenderer<C : Any, S : Any> {
	fun setSurface(surface: S?)
	fun beginRecording(width: Int, height: Int): C
	fun endRecording()
	fun syncAndDraw(vsyncTimeNanos: Long): Int
	fun destroy()
}

@RequiresApi(Build.VERSION_CODES.Q)
internal class AndroidManagedHardwareRenderer : ManagedHardwareRenderer<Canvas, Surface> {
	private val renderNode = RenderNode("WeatherdWallpaper").apply {
		setClipToBounds(false)
		setForceDarkAllowed(false)
	}

	private val hardwareRenderer = HardwareRenderer().apply {
		setContentRoot(renderNode)
		setOpaque(true)
		setLightSourceAlpha(0f, 0f)
		setLightSourceGeometry(0f, 0f, 0f, 0f)
	}

	override fun setSurface(surface: Surface?) {
		hardwareRenderer.setSurface(surface)
	}

	override fun beginRecording(width: Int, height: Int): Canvas {
		renderNode.setPosition(0, 0, width, height)

		return renderNode.beginRecording(width, height)
	}

	override fun endRecording() {
		renderNode.endRecording()
	}

	override fun syncAndDraw(vsyncTimeNanos: Long) = hardwareRenderer.createRenderRequest()
		.setVsyncTime(vsyncTimeNanos)
		.syncAndDraw()

	override fun destroy() {
		hardwareRenderer.destroy()
		renderNode.discardDisplayList()
	}
}

/**
 * Owns one [ManagedHardwareRenderer] per live-wallpaper surface lifecycle on API 29–32.
 * Detaches the surface while hidden, defers post-trim rebinding until the next draw (strictly after `WindowManagerGlobal.trimMemory` enqueues its `RenderThread` teardown), and fences teardown synchronously in [onSurfaceDestroyed].
 */
internal class WallpaperHardwareRendererSession<C : Any, S : Any>(
	private val createRenderer: () -> ManagedHardwareRenderer<C, S>,
	private val isSurfaceValid: (S) -> Boolean = { true },
	private val nowNanos: () -> Long = { 0L },
	private val onPosted: () -> Unit = {},
	private val onPostFailure: (WallpaperCanvasBackend, Exception) -> Unit = { _, _ -> }
) {
	var surfaceAvailable: Boolean = false
		private set
	private var renderer: ManagedHardwareRenderer<C, S>? = null
	private var surfaceBound = false
	private var surfaceNeedsRebind = false
	private var consecutiveFailures = 0
	private var nextRetryAtNanos = 0L

	fun onSurfaceCreated() {
		destroyRenderer()
		surfaceAvailable = true
		surfaceBound = false
		surfaceNeedsRebind = true
		resetLockRetryBackoff()
	}

	fun onSurfaceChanged() {
		if (surfaceAvailable) {
			surfaceNeedsRebind = true
		}
	}

	fun onSurfaceRedrawNeeded() {
		if (surfaceAvailable) {
			surfaceNeedsRebind = true
		}
	}

	fun onVisibilityChanged(visible: Boolean) {
		resetLockRetryBackoff()
		if (!visible) {
			if (surfaceBound) {
				runCatching { renderer?.setSurface(null) }
				surfaceBound = false
			}

			surfaceNeedsRebind = true
		}
	}

	/** Defers the actual `setSurface` call until the next [draw], because `ActivityThread.handleTrimMemory` invokes `Service.onTrimMemory` before `WindowManagerGlobal.trimMemory`. */
	fun onTrimMemory(level: Int) {
		if (surfaceAvailable && shouldRebindHardwareRendererOnTrimMemory(level)) {
			surfaceNeedsRebind = true
		}
	}

	fun onSurfaceDestroyed() {
		surfaceAvailable = false
		surfaceBound = false
		surfaceNeedsRebind = false
		resetLockRetryBackoff()
		destroyRenderer()
	}

	fun resetLockRetryBackoff() {
		consecutiveFailures = 0
		nextRetryAtNanos = 0L
	}

	fun lockRetryDelayMillis(): Long {
		if (consecutiveFailures <= 0) {
			return 0L
		}

		val shift = (consecutiveFailures - 1).coerceAtMost(MAX_RETRY_SHIFT)

		return (RETRY_INITIAL_DELAY_MILLIS shl shift).coerceAtMost(RETRY_MAX_DELAY_MILLIS)
	}

	fun remainingLockRetryDelayMillis(nowNanos: Long): Long {
		if (consecutiveFailures <= 0) {
			return 0L
		}

		val remainingNanos = nextRetryAtNanos - nowNanos
		if (remainingNanos <= 0L) {
			return 0L
		}

		return (remainingNanos + NANOS_PER_MILLI - 1L) / NANOS_PER_MILLI
	}

	inline fun draw(
		surface: S,
		width: Int,
		height: Int,
		vsyncTimeNanos: Long,
		render: (C) -> Unit
	): WallpaperSurfaceDrawResult {
		val activeRenderer = resolveRendererForDraw(surface, width, height)
		if (activeRenderer == null) {
			return WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE
		}

		val canvas = beginFrameRecording(activeRenderer, surface, width, height)
		if (canvas == null) {
			return WallpaperSurfaceDrawResult.LOCK_FAILED
		}

		try {
			render(canvas)
		} finally {
			activeRenderer.endRecording()
		}

		return submitFrame(activeRenderer, vsyncTimeNanos)
	}

	internal fun resolveRendererForDraw(surface: S, width: Int, height: Int): ManagedHardwareRenderer<C, S>? {
		if (!canDraw(surface, width, height)) {
			return null
		}

		return renderer ?: createRenderer().also { renderer = it }
	}

	internal fun beginFrameRecording(activeRenderer: ManagedHardwareRenderer<C, S>, surface: S, width: Int, height: Int): C? {
		if (!ensureSurfaceBound(activeRenderer, surface)) {
			return null
		}

		return try {
			activeRenderer.beginRecording(width, height)
		} catch (_: Exception) {
			recordFailure(nowNanos())
			null
		}
	}

	internal fun submitFrame(activeRenderer: ManagedHardwareRenderer<C, S>, vsyncTimeNanos: Long): WallpaperSurfaceDrawResult {
		val syncResult = try {
			activeRenderer.syncAndDraw(vsyncTimeNanos)
		} catch (failure: Exception) {
			onSurfaceDestroyed()
			onPostFailure(WallpaperCanvasBackend.HARDWARE, failure)

			return WallpaperSurfaceDrawResult.POST_FAILED
		}

		if ((syncResult and HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND) != 0) {
			surfaceBound = false
			surfaceNeedsRebind = true
			recordFailure(nowNanos())

			return WallpaperSurfaceDrawResult.LOCK_FAILED
		}

		resetLockRetryBackoff()
		onPosted()

		return WallpaperSurfaceDrawResult.POSTED
	}

	private fun canDraw(surface: S, width: Int, height: Int) = surfaceAvailable && width > 0 && height > 0 && isSurfaceValid(surface)

	private fun ensureSurfaceBound(activeRenderer: ManagedHardwareRenderer<C, S>, surface: S): Boolean {
		if (surfaceBound && !surfaceNeedsRebind) {
			return true
		}

		return try {
			activeRenderer.setSurface(surface)
			surfaceBound = true
			surfaceNeedsRebind = false
			true
		} catch (_: Exception) {
			surfaceBound = false
			surfaceNeedsRebind = true
			recordFailure(nowNanos())
			false
		}
	}

	private fun destroyRenderer() {
		val existing = renderer
		if (existing == null) {
			return
		}

		renderer = null
		existing.destroy()
	}

	internal fun recordFailure(nowNanos: Long) {
		consecutiveFailures++
		nextRetryAtNanos = nowNanos + lockRetryDelayMillis() * NANOS_PER_MILLI
	}
}

private const val RETRY_INITIAL_DELAY_MILLIS = 250L
private const val RETRY_MAX_DELAY_MILLIS = 2_000L
private const val MAX_RETRY_SHIFT = 3
private const val NANOS_PER_MILLI = 1_000_000L
