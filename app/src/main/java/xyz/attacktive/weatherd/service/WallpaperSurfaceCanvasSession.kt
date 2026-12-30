package xyz.attacktive.weatherd.service

internal enum class WallpaperCanvasBackend {
	HARDWARE,
	SOFTWARE
}

internal enum class WallpaperSurfaceDrawResult {
	POSTED,
	LOCK_FAILED,
	SURFACE_UNAVAILABLE,
	POST_FAILED
}

/**
 * Tracks live-wallpaper surface availability, its single canvas backend, and lock-failure retry backoff for one surface lifecycle.
 * The backend is chosen when the surface is created and never switched in-place on the same [android.view.Surface], because Android retains `mHwuiContext` across locks and `BufferQueue` cannot safely mix EGL and CPU producers.
 * If posting a locked canvas fails, the session reports the failure once and stops drawing until a new surface is created; resuming on a recreated surface is best effort and does not repair a leaked framework `BaseSurfaceHolder` lock.
 */
internal class WallpaperSurfaceCanvasSession<C: Any> {
	var surfaceAvailable: Boolean = false
		private set
	var backend: WallpaperCanvasBackend = WallpaperCanvasBackend.HARDWARE
		private set
	private var consecutiveLockFailures = 0
	private var nextLockRetryAtNanos = 0L

	fun onSurfaceCreated(backend: WallpaperCanvasBackend = WallpaperCanvasBackend.HARDWARE) {
		this.backend = backend
		surfaceAvailable = true
		consecutiveLockFailures = 0
		nextLockRetryAtNanos = 0L
	}

	fun onSurfaceDestroyed() {
		surfaceAvailable = false
		consecutiveLockFailures = 0
		nextLockRetryAtNanos = 0L
	}

	fun resetLockRetryBackoff() {
		consecutiveLockFailures = 0
		nextLockRetryAtNanos = 0L
	}

	/** Returns a delayed retry interval strictly above `BaseSurfaceHolder`'s 100 ms null-lock sleep throttle while canvas locking is failing. */
	fun lockRetryDelayMillis(): Long {
		if (consecutiveLockFailures <= 0) {
			return 0L
		}

		val shift = (consecutiveLockFailures - 1).coerceAtMost(MAX_LOCK_RETRY_SHIFT)

		return (LOCK_RETRY_INITIAL_DELAY_MILLIS shl shift).coerceAtMost(LOCK_RETRY_MAX_DELAY_MILLIS)
	}

	/** Returns the remaining wait before the next lock attempt is allowed so immediate redraw requests do not bypass backoff. */
	fun remainingLockRetryDelayMillis(nowNanos: Long): Long {
		if (consecutiveLockFailures <= 0) {
			return 0L
		}

		val remainingNanos = nextLockRetryAtNanos - nowNanos
		if (remainingNanos <= 0L) {
			return 0L
		}

		return (remainingNanos + NANOS_PER_MILLI - 1L) / NANOS_PER_MILLI
	}

	inline fun draw(
		isSurfaceValid: () -> Boolean,
		lockHardwareCanvas: () -> C?,
		lockSoftwareCanvas: () -> C?,
		unlockCanvasAndPost: (C) -> Unit,
		onPosted: () -> Unit = {},
		onPostFailure: (WallpaperCanvasBackend, Exception) -> Unit = { _, _ -> },
		nowNanos: () -> Long = { 0L },
		render: (C) -> Unit
	): WallpaperSurfaceDrawResult {
		if (!surfaceAvailable || !isSurfaceValid()) {
			return WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE
		}

		val canvas = lockCanvas(lockHardwareCanvas, lockSoftwareCanvas)
		if (canvas == null) {
			recordLockFailure(nowNanos())

			return WallpaperSurfaceDrawResult.LOCK_FAILED
		}

		var renderFailure: Throwable? = null
		try {
			render(canvas)
		} catch (failure: Throwable) {
			renderFailure = failure
		}

		val result = try {
			unlockCanvasAndPost(canvas)
			resetLockRetryBackoff()
			WallpaperSurfaceDrawResult.POSTED
		} catch (unlockFailure: Exception) {
			val failedBackend = backend
			onSurfaceDestroyed()
			onPostFailure(failedBackend, unlockFailure)
			renderFailure?.addSuppressed(unlockFailure)
			WallpaperSurfaceDrawResult.POST_FAILED
		}

		if (result == WallpaperSurfaceDrawResult.POSTED) {
			onPosted()
		}

		if (renderFailure != null) {
			throw renderFailure
		}

		return result
	}

	internal fun recordLockFailure(nowNanos: Long) {
		consecutiveLockFailures++
		nextLockRetryAtNanos = nowNanos + lockRetryDelayMillis() * NANOS_PER_MILLI
	}

	internal inline fun lockCanvas(
		lockHardwareCanvas: () -> C?,
		lockSoftwareCanvas: () -> C?
	) = try {
		when (backend) {
			WallpaperCanvasBackend.HARDWARE -> lockHardwareCanvas()
			WallpaperCanvasBackend.SOFTWARE -> lockSoftwareCanvas()
		}
	} catch (_: Exception) {
		null
	}
}

private const val LOCK_RETRY_INITIAL_DELAY_MILLIS = 250L
private const val LOCK_RETRY_MAX_DELAY_MILLIS = 2_000L
private const val MAX_LOCK_RETRY_SHIFT = 3
private const val NANOS_PER_MILLI = 1_000_000L
