package xyz.attacktive.weatherd.service

import android.content.ComponentCallbacks2
import android.graphics.HardwareRenderer
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperHardwareRendererSessionTest {
	@Test
	fun `managed hardware renderer policy targets API 29 through 32 only`() {
		assertFalse(usesManagedHardwareRenderer(Build.VERSION_CODES.O))
		assertFalse(usesManagedHardwareRenderer(Build.VERSION_CODES.O_MR1))
		assertFalse(usesManagedHardwareRenderer(Build.VERSION_CODES.P))
		assertTrue(usesManagedHardwareRenderer(Build.VERSION_CODES.Q))
		assertTrue(usesManagedHardwareRenderer(Build.VERSION_CODES.R))
		assertTrue(usesManagedHardwareRenderer(Build.VERSION_CODES.S))
		assertTrue(usesManagedHardwareRenderer(Build.VERSION_CODES.S_V2))
		assertFalse(usesManagedHardwareRenderer(Build.VERSION_CODES.TIRAMISU))
		assertFalse(usesManagedHardwareRenderer(Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
	}

	@Suppress("DEPRECATION")
	@Test
	fun `trim-memory rebind policy covers background, moderate, and complete trims`() {
		assertFalse(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
		assertFalse(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
		assertFalse(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
		assertFalse(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
		assertTrue(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
		assertTrue(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE))
		assertTrue(shouldRebindHardwareRendererOnTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
	}

	@Test
	fun `skips drawing before surface creation, on invalid surface or size, and after destruction`() {
		val createdRenderers = mutableListOf<FakeManagedHardwareRenderer>()
		var surfaceValid = true
		val session = WallpaperHardwareRendererSession(
			createRenderer = { FakeManagedHardwareRenderer().also { createdRenderers += it } },
			isSurfaceValid = { surfaceValid }
		)

		val surface = Any()

		assertEquals(
			WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE,
			session.draw(surface, 1080, 1920, 100L) {}
		)

		assertTrue(createdRenderers.isEmpty())

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE,
			session.draw(surface, 0, 1920, 100L) {}
		)

		surfaceValid = false
		assertEquals(
			WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE,
			session.draw(surface, 1080, 1920, 100L) {}
		)

		assertTrue(createdRenderers.isEmpty())

		surfaceValid = true
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 100L) {}
		)

		assertEquals(1, createdRenderers.size)

		session.onSurfaceDestroyed()
		assertTrue(createdRenderers.single().destroyed)
		assertEquals(
			WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE,
			session.draw(surface, 1080, 1920, 200L) {}
		)

		assertEquals(1, createdRenderers.size)
	}

	@Test
	fun `binds surface once on first valid frame and reuses it across steady-state frames`() {
		val renderer = FakeManagedHardwareRenderer()
		var posts = 0
		val session = WallpaperHardwareRendererSession(
			createRenderer = { renderer },
			onPosted = { posts++ }
		)

		val surface = Any()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertEquals(listOf<Any?>(surface), renderer.boundSurfaces)
		assertEquals(listOf(1_000L, 2_000L), renderer.syncedVsyncs)
		assertEquals(2, posts)
	}

	@Suppress("DEPRECATION")
	@Test
	fun `onTrimMemory defers surface rebind until the next draw after framework trim executes`() {
		val renderer = FakeManagedHardwareRenderer()
		val session = WallpaperHardwareRendererSession(createRenderer = { renderer })
		val surface = Any()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		assertEquals(listOf<Any?>(surface), renderer.boundSurfaces)

		session.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertEquals(listOf<Any?>(surface), renderer.boundSurfaces)

		// Must not rebind synchronously inside onTrimMemory because WindowManagerGlobal.trimMemory runs immediately after Service.onTrimMemory.
		session.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
		assertEquals(listOf<Any?>(surface), renderer.boundSurfaces)

		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 3_000L) {}
		)

		assertEquals(listOf<Any?>(surface, surface), renderer.boundSurfaces)
		assertEquals(listOf("setSurface", "beginRecording", "endRecording", "syncAndDraw"), renderer.events.takeLast(4))
	}

	@Test
	fun `hiding detaches the surface and showing rebinds on the next frame`() {
		val renderer = FakeManagedHardwareRenderer()
		val session = WallpaperHardwareRendererSession(createRenderer = { renderer })
		val surface = Any()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		session.onVisibilityChanged(false)
		assertEquals(listOf<Any?>(surface, null), renderer.boundSurfaces)

		session.onVisibilityChanged(true)
		assertEquals(listOf<Any?>(surface, null), renderer.boundSurfaces)

		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertEquals(listOf<Any?>(surface, null, surface), renderer.boundSurfaces)
	}

	@Test
	fun `surface change and redraw requests trigger rebind before the next draw`() {
		val renderer = FakeManagedHardwareRenderer()
		val session = WallpaperHardwareRendererSession(createRenderer = { renderer })
		val firstSurface = Any()
		val updatedSurface = Any()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(firstSurface, 1080, 1920, 1_000L) {}
		)

		session.onSurfaceChanged()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(updatedSurface, 1920, 1080, 2_000L) {}
		)

		session.onSurfaceRedrawNeeded()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(updatedSurface, 1920, 1080, 3_000L) {}
		)

		assertEquals(listOf<Any?>(firstSurface, updatedSurface, updatedSurface), renderer.boundSurfaces)
	}

	@Test
	fun `redraw-only callback while settled cancels delayed tick, schedules an immediate frame, and rebinds when drawn`() {
		val renderer = FakeManagedHardwareRenderer()
		val session = WallpaperHardwareRendererSession(createRenderer = { renderer })
		val surface = Any()
		val scheduledActions = mutableListOf<String>()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		// Wallpaper is visible and settled with a 60s refresh timer pending; redraw-only callback must schedule immediately.
		handleSurfaceRedrawNeeded(session) {
			requestImmediateWallpaperFrame(
				visible = true,
				surfaceAvailable = session.surfaceAvailable,
				remainingRetryDelayMillis = session.remainingLockRetryDelayMillis(1_000L),
				removeCallback = { scheduledActions += "remove" },
				postFrame = { scheduledActions += "postImmediate" },
				postFrameDelayed = { scheduledActions += "postDelayed:$it" }
			)
		}

		assertEquals(listOf("remove", "postImmediate"), scheduledActions)

		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertEquals(listOf<Any?>(surface, surface), renderer.boundSurfaces)
	}

	@Test
	fun `redraw-only callback respects visibility and retry backoff guards`() {
		val renderer = FakeManagedHardwareRenderer()
		renderer.syncResults.add(HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND)
		var nowNanos = 10_000_000_000L
		val session = WallpaperHardwareRendererSession(
			createRenderer = { renderer },
			nowNanos = { nowNanos }
		)

		val surface = Any()
		val scheduledActions = mutableListOf<String>()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.LOCK_FAILED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		// Hidden engine must not schedule a frame on redraw request.
		handleSurfaceRedrawNeeded(session) {
			requestImmediateWallpaperFrame(
				visible = false,
				surfaceAvailable = session.surfaceAvailable,
				remainingRetryDelayMillis = session.remainingLockRetryDelayMillis(nowNanos),
				removeCallback = { scheduledActions += "remove" },
				postFrame = { scheduledActions += "postImmediate" },
				postFrameDelayed = { scheduledActions += "postDelayed:$it" }
			)
		}

		assertTrue(scheduledActions.isEmpty())

		// Visible engine in retry backoff must honor the remaining backoff delay.
		nowNanos += 100_000_000L
		handleSurfaceRedrawNeeded(session) {
			requestImmediateWallpaperFrame(
				visible = true,
				surfaceAvailable = session.surfaceAvailable,
				remainingRetryDelayMillis = session.remainingLockRetryDelayMillis(nowNanos),
				removeCallback = { scheduledActions += "remove" },
				postFrame = { scheduledActions += "postImmediate" },
				postFrameDelayed = { scheduledActions += "postDelayed:$it" }
			)
		}

		assertEquals(listOf("remove", "postDelayed:150"), scheduledActions)
	}

	@Test
	fun `lost surface sync result backs off monotonically and rebinds on retry`() {
		val renderer = FakeManagedHardwareRenderer()
		renderer.syncResults.addAll(
			listOf(
				HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND,
				HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND,
				HardwareRenderer.SYNC_OK
			)
		)

		var nowNanos = 10_000_000_000L
		val session = WallpaperHardwareRendererSession(
			createRenderer = { renderer },
			nowNanos = { nowNanos }
		)

		val surface = Any()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.LOCK_FAILED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		assertEquals(250L, session.lockRetryDelayMillis())
		assertEquals(250L, session.remainingLockRetryDelayMillis(nowNanos))

		nowNanos += 250_000_000L
		assertEquals(
			WallpaperSurfaceDrawResult.LOCK_FAILED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertEquals(500L, session.lockRetryDelayMillis())

		nowNanos += 500_000_000L
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 3_000L) {}
		)

		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(listOf<Any?>(surface, surface, surface), renderer.boundSurfaces)
	}

	@Test
	fun `setSurface exception backs off without destroying session and recovers once valid`() {
		val renderer = FakeManagedHardwareRenderer()
		renderer.failNextSetSurface = IllegalArgumentException("surface invalid")
		val session = WallpaperHardwareRendererSession(createRenderer = { renderer })
		val surface = Any()

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.LOCK_FAILED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		assertEquals(250L, session.lockRetryDelayMillis())
		assertTrue(session.surfaceAvailable)

		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(listOf<Any?>(surface), renderer.boundSurfaces)
	}

	@Test
	fun `syncAndDraw exception destroys renderer, reports failure once, and stops drawing until recreated`() {
		val createdRenderers = mutableListOf<FakeManagedHardwareRenderer>()
		val postError = IllegalStateException("sync failed")
		val reportedFailures = mutableListOf<Pair<WallpaperCanvasBackend, Exception>>()
		val session = WallpaperHardwareRendererSession(
			createRenderer = { FakeManagedHardwareRenderer().also { createdRenderers += it } },
			onPostFailure = { backend, failure -> reportedFailures += backend to failure }
		)

		val surface = Any()
		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 1_000L) {}
		)

		createdRenderers.first().syncException = postError
		assertEquals(
			WallpaperSurfaceDrawResult.POST_FAILED,
			session.draw(surface, 1080, 1920, 2_000L) {}
		)

		assertFalse(session.surfaceAvailable)
		assertTrue(createdRenderers.first().destroyed)
		assertEquals(1, reportedFailures.size)
		assertEquals(WallpaperCanvasBackend.HARDWARE, reportedFailures.single().first)
		assertSame(postError, reportedFailures.single().second)

		assertEquals(
			WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE,
			session.draw(surface, 1080, 1920, 3_000L) {}
		)

		session.onSurfaceCreated()
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(surface, 1080, 1920, 4_000L) {}
		)

		assertEquals(2, createdRenderers.size)
		assertFalse(createdRenderers.last().destroyed)
	}

	@Test
	fun `render failure ends recording without submitting a frame and keeps surface available`() {
		val renderer = FakeManagedHardwareRenderer()
		val session = WallpaperHardwareRendererSession(createRenderer = { renderer })
		val surface = Any()
		val boom = IllegalStateException("render boom")

		session.onSurfaceCreated()
		val thrown = assertThrows(IllegalStateException::class.java) {
			session.draw(surface, 1080, 1920, 1_000L) { throw boom }
		}

		assertSame(boom, thrown)
		assertTrue(session.surfaceAvailable)
		assertEquals(listOf("setSurface", "beginRecording", "endRecording"), renderer.events)
		assertTrue(renderer.syncedVsyncs.isEmpty())
	}

	private class FakeManagedHardwareRenderer : ManagedHardwareRenderer<Any, Any> {
		val boundSurfaces = mutableListOf<Any?>()
		val syncedVsyncs = mutableListOf<Long>()
		val events = mutableListOf<String>()
		val syncResults = ArrayDeque<Int>()
		var failNextSetSurface: Exception? = null
		var syncException: Exception? = null
		var destroyed = false
			private set

		override fun setSurface(surface: Any?) {
			val failure = failNextSetSurface
			if (failure != null) {
				failNextSetSurface = null
				throw failure
			}

			events += "setSurface"
			boundSurfaces += surface
		}

		override fun beginRecording(width: Int, height: Int): Any {
			events += "beginRecording"

			return Any()
		}

		override fun endRecording() {
			events += "endRecording"
		}

		override fun syncAndDraw(vsyncTimeNanos: Long): Int {
			val failure = syncException
			if (failure != null) {
				throw failure
			}

			events += "syncAndDraw"
			syncedVsyncs += vsyncTimeNanos

			return if (syncResults.isEmpty()) {
				HardwareRenderer.SYNC_OK
			} else {
				syncResults.removeFirst()
			}
		}

		override fun destroy() {
			events += "destroy"
			destroyed = true
		}
	}
}
