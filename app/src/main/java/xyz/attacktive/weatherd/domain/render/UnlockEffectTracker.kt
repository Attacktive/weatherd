package xyz.attacktive.weatherd.domain.render

/** Duration of one behind-the-icons unlock flourish before returning seamlessly to steady motion. */
internal const val UNLOCK_EFFECT_DURATION_SECONDS = 2.6f

internal const val UNLOCK_EFFECT_DURATION_NANOS = 2_600_000_000L

/** Maximum delay between ACTION_USER_PRESENT and onVisibilityChanged(true) for Home-only wallpapers. */
internal const val PENDING_UNLOCK_WINDOW_NANOS = 1_500_000_000L

/**
 * Tracks an active behind-the-icons unlock flourish and bridges Android's Home-only wallpaper race
 * where ACTION_USER_PRESENT can arrive slightly before the surface reports visible.
 */
internal class UnlockEffectTracker {
	private var activeStartNanos: Long? = null
	private var pendingUnlockNanos: Long? = null

	fun onDeviceUnlock(nowNanos: Long, visible: Boolean) {
		if (visible) {
			activeStartNanos = nowNanos
			pendingUnlockNanos = null
		} else {
			pendingUnlockNanos = nowNanos
		}
	}

	/** Updates visibility and promotes a recent pending unlock when the surface becomes visible. */
	fun onVisibilityChanged(visible: Boolean, nowNanos: Long): Boolean {
		if (!visible) {
			activeStartNanos = null
			pendingUnlockNanos = null

			return false
		}

		val pending = pendingUnlockNanos
		pendingUnlockNanos = null
		if (pending != null) {
			val delay = nowNanos - pending
			if (delay in 0L..PENDING_UNLOCK_WINDOW_NANOS) {
				activeStartNanos = nowNanos

				return true
			}
		}

		return false
	}

	fun triggerImmediate(nowNanos: Long) {
		activeStartNanos = nowNanos
		pendingUnlockNanos = null
	}

	fun reset() {
		activeStartNanos = null
		pendingUnlockNanos = null
	}

	/** Returns normalized flourish progress in [0, 1], or null when idle or completed. */
	fun progress(nowNanos: Long): Float? {
		val start = activeStartNanos ?: return null
		val elapsed = nowNanos - start
		if (elapsed < -VSYNC_TIMESTAMP_TOLERANCE_NANOS || elapsed >= UNLOCK_EFFECT_DURATION_NANOS) {
			activeStartNanos = null

			return null
		}

		// Choreographer vsync timestamps can trail System.nanoTime() by a few milliseconds on the first frame after an event.
		return (elapsed.coerceAtLeast(0L).toFloat() / UNLOCK_EFFECT_DURATION_NANOS.toFloat()).coerceIn(0f, 1f)
	}
}

private const val VSYNC_TIMESTAMP_TOLERANCE_NANOS = 250_000_000L
