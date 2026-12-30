package xyz.attacktive.weatherd.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperSurfaceCanvasSessionTest {
	@Test
	fun `skips locking before surface creation and after surface destruction`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		var hardwareLocks = 0
		var softwareLocks = 0
		var renders = 0
		var unlocks = 0

		fun attemptDraw() = session.draw(
			isSurfaceValid = { true },
			lockHardwareCanvas = {
				hardwareLocks++
				Any()
			},
			lockSoftwareCanvas = {
				softwareLocks++
				Any()
			},
			unlockCanvasAndPost = { unlocks++ },
			render = { renders++ }
		)

		assertEquals(WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE, attemptDraw())
		assertEquals(0, hardwareLocks)
		assertEquals(0, softwareLocks)
		assertEquals(0, renders)
		assertEquals(0, unlocks)

		session.onSurfaceCreated()
		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(1, hardwareLocks)
		assertEquals(0, softwareLocks)
		assertEquals(1, renders)
		assertEquals(1, unlocks)

		session.onSurfaceDestroyed()
		assertEquals(WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE, attemptDraw())
		assertEquals(1, hardwareLocks)
		assertEquals(0, softwareLocks)
		assertEquals(1, renders)
		assertEquals(1, unlocks)
	}

	@Test
	fun `skips locking when the surface reports invalid`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated()

		var hardwareLocks = 0
		var softwareLocks = 0
		var renders = 0
		var unlocks = 0

		val result = session.draw(
			isSurfaceValid = { false },
			lockHardwareCanvas = {
				hardwareLocks++
				Any()
			},
			lockSoftwareCanvas = {
				softwareLocks++
				Any()
			},
			unlockCanvasAndPost = { unlocks++ },
			render = { renders++ }
		)

		assertEquals(WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE, result)
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(0, hardwareLocks)
		assertEquals(0, softwareLocks)
		assertEquals(0, renders)
		assertEquals(0, unlocks)
	}

	@Test
	fun `failed or null hardware lock after successful hardware frames backs off without switching to software and resets after posting`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		val firstCanvas = Any()
		val recoveredCanvas = Any()
		val lockSteps = ArrayDeque<() -> Any?>(
			listOf(
				{ firstCanvas },
				{ throw IllegalStateException("transient hardware lock error") },
				{ null },
				{ null },
				{ null },
				{ null },
				{ recoveredCanvas }
			)
		)
		var hardwareLocks = 0
		var softwareLocks = 0
		val rendered = mutableListOf<Any>()
		val unlocked = mutableListOf<Any>()

		fun attemptDraw() = session.draw(
			isSurfaceValid = { true },
			lockHardwareCanvas = {
				hardwareLocks++
				lockSteps.removeFirst()()
			},
			lockSoftwareCanvas = {
				softwareLocks++
				Any()
			},
			unlockCanvasAndPost = { unlocked += it },
			render = { rendered += it }
		)

		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(0L, session.lockRetryDelayMillis())

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(250L, session.lockRetryDelayMillis())
		assertEquals(WallpaperCanvasBackend.HARDWARE, session.backend)
		assertTrue(session.surfaceAvailable)

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(500L, session.lockRetryDelayMillis())

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(1_000L, session.lockRetryDelayMillis())

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(2_000L, session.lockRetryDelayMillis())

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(2_000L, session.lockRetryDelayMillis())
		assertEquals(WallpaperCanvasBackend.HARDWARE, session.backend)
		assertTrue(session.surfaceAvailable)

		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(7, hardwareLocks)
		assertEquals(0, softwareLocks)
		assertEquals(listOf(firstCanvas, recoveredCanvas), rendered)
		assertEquals(listOf(firstCanvas, recoveredCanvas), unlocked)
	}

	@Test
	fun `initial hardware lock failure skips the frame with retry delay and keeps hardware selected`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		var failFirst = true
		var hardwareLocks = 0
		var softwareLocks = 0
		val hardwareCanvas = Any()
		var renderedCanvas: Any? = null

		fun attemptDraw() = session.draw(
			isSurfaceValid = { true },
			lockHardwareCanvas = {
				hardwareLocks++
				if (failFirst) {
					failFirst = false
					null
				} else {
					hardwareCanvas
				}
			},
			lockSoftwareCanvas = {
				softwareLocks++
				Any()
			},
			unlockCanvasAndPost = { },
			render = { renderedCanvas = it }
		)

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(250L, session.lockRetryDelayMillis())
		assertEquals(WallpaperCanvasBackend.HARDWARE, session.backend)
		assertTrue(session.surfaceAvailable)

		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(2, hardwareLocks)
		assertEquals(0, softwareLocks)
		assertSame(hardwareCanvas, renderedCanvas)
	}

	@Test
	fun `resetLockRetryBackoff clears accumulated lock-failure delay without altering backend or surface state`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		val nowNanos = 1_000_000_000L
		assertEquals(
			WallpaperSurfaceDrawResult.LOCK_FAILED,
			session.draw(
				isSurfaceValid = { true },
				lockHardwareCanvas = { null },
				lockSoftwareCanvas = { Any() },
				unlockCanvasAndPost = { },
				nowNanos = { nowNanos },
				render = { }
			)
		)

		assertEquals(250L, session.lockRetryDelayMillis())
		assertEquals(250L, session.remainingLockRetryDelayMillis(nowNanos))

		session.resetLockRetryBackoff()
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(0L, session.remainingLockRetryDelayMillis(nowNanos))
		assertTrue(session.surfaceAvailable)
		assertEquals(WallpaperCanvasBackend.HARDWARE, session.backend)
	}

	@Test
	fun `monotonic lock-retry deadline tracks remaining delay across wakeups until expiry or successful post`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		var nowNanos = 10_000_000_000L
		var nextCanvas: Any? = null

		fun attemptDraw() = session.draw(
			isSurfaceValid = { true },
			lockHardwareCanvas = { nextCanvas },
			lockSoftwareCanvas = { Any() },
			unlockCanvasAndPost = { },
			nowNanos = { nowNanos },
			render = { }
		)

		assertEquals(0L, session.remainingLockRetryDelayMillis(nowNanos))

		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(250L, session.remainingLockRetryDelayMillis(nowNanos))
		assertEquals(150L, session.remainingLockRetryDelayMillis(nowNanos + 100_000_000L))
		assertEquals(1L, session.remainingLockRetryDelayMillis(nowNanos + 249_999_999L))
		assertEquals(0L, session.remainingLockRetryDelayMillis(nowNanos + 250_000_000L))

		nowNanos += 250_000_000L
		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(500L, session.remainingLockRetryDelayMillis(nowNanos))

		nowNanos += 500_000_000L
		nextCanvas = Any()
		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(0L, session.remainingLockRetryDelayMillis(nowNanos))
	}

	@Test
	fun `upfront software backend uses software locking only and persists across failed frames`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.SOFTWARE)

		val firstCanvas = Any()
		val secondCanvas = Any()
		val lockSteps = ArrayDeque<() -> Any?>(
			listOf(
				{ firstCanvas },
				{ throw IllegalArgumentException("surface busy") },
				{ null },
				{ secondCanvas }
			)
		)
		var hardwareLocks = 0
		var softwareLocks = 0
		val rendered = mutableListOf<Any>()
		val unlocked = mutableListOf<Any>()

		fun attemptDraw() = session.draw(
			isSurfaceValid = { true },
			lockHardwareCanvas = {
				hardwareLocks++
				Any()
			},
			lockSoftwareCanvas = {
				softwareLocks++
				lockSteps.removeFirst()()
			},
			unlockCanvasAndPost = { unlocked += it },
			render = { rendered += it }
		)

		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(250L, session.lockRetryDelayMillis())
		assertEquals(WallpaperSurfaceDrawResult.LOCK_FAILED, attemptDraw())
		assertEquals(500L, session.lockRetryDelayMillis())
		assertEquals(WallpaperCanvasBackend.SOFTWARE, session.backend)
		assertTrue(session.surfaceAvailable)

		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw())
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(0, hardwareLocks)
		assertEquals(4, softwareLocks)
		assertEquals(listOf(firstCanvas, secondCanvas), rendered)
		assertEquals(listOf(firstCanvas, secondCanvas), unlocked)
	}

	@Test
	fun `recreating the surface resets backoff and can select a different backend`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.SOFTWARE)

		val softwareCanvas = Any()
		val hardwareCanvas = Any()
		val rendered = mutableListOf<Any>()

		assertEquals(
			WallpaperSurfaceDrawResult.LOCK_FAILED,
			session.draw(
				isSurfaceValid = { true },
				lockHardwareCanvas = { hardwareCanvas },
				lockSoftwareCanvas = { null },
				unlockCanvasAndPost = { },
				render = { rendered += it }
			)
		)

		assertEquals(250L, session.lockRetryDelayMillis())

		session.onSurfaceDestroyed()
		assertEquals(0L, session.lockRetryDelayMillis())

		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)
		assertEquals(WallpaperCanvasBackend.HARDWARE, session.backend)
		assertEquals(0L, session.lockRetryDelayMillis())
		assertEquals(
			WallpaperSurfaceDrawResult.POSTED,
			session.draw(
				isSurfaceValid = { true },
				lockHardwareCanvas = { hardwareCanvas },
				lockSoftwareCanvas = { softwareCanvas },
				unlockCanvasAndPost = { },
				render = { rendered += it }
			)
		)

		assertEquals(listOf(hardwareCanvas), rendered)
	}

	@Test
	fun `failed unlockCanvasAndPost reports the failure once, stops further draws, and resumes only after surface recreation`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		val firstCanvas = Any()
		val freshSurfaceCanvas = Any()
		val postError = IllegalStateException("surface released mid-frame")
		var failUnlock = true
		var posts = 0
		var hardwareLocks = 0
		val rendered = mutableListOf<Any>()
		val unlocked = mutableListOf<Any>()
		val reportedFailures = mutableListOf<Pair<WallpaperCanvasBackend, Exception>>()

		fun attemptDraw(canvas: Any) = session.draw(
			isSurfaceValid = { true },
			lockHardwareCanvas = {
				hardwareLocks++
				canvas
			},
			lockSoftwareCanvas = { throw AssertionError("unexpected software lock") },
			unlockCanvasAndPost = {
				unlocked += it
				if (failUnlock) {
					throw postError
				}
			},
			onPosted = { posts++ },
			onPostFailure = { backend, failure -> reportedFailures += backend to failure },
			render = { rendered += it }
		)

		assertEquals(WallpaperSurfaceDrawResult.POST_FAILED, attemptDraw(firstCanvas))
		assertEquals(0, posts)
		assertFalse(session.surfaceAvailable)
		assertEquals(listOf(firstCanvas), rendered)
		assertEquals(listOf(firstCanvas), unlocked)
		assertEquals(1, reportedFailures.size)
		assertEquals(WallpaperCanvasBackend.HARDWARE, reportedFailures.single().first)
		assertSame(postError, reportedFailures.single().second)

		assertEquals(WallpaperSurfaceDrawResult.SURFACE_UNAVAILABLE, attemptDraw(firstCanvas))
		assertEquals(1, hardwareLocks)
		assertEquals(1, reportedFailures.size)

		failUnlock = false
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)
		assertTrue(session.surfaceAvailable)
		assertEquals(WallpaperSurfaceDrawResult.POSTED, attemptDraw(freshSurfaceCanvas))
		assertEquals(1, posts)
		assertEquals(2, hardwareLocks)
		assertEquals(1, reportedFailures.size)
		assertEquals(listOf(firstCanvas, freshSurfaceCanvas), rendered)
		assertEquals(listOf(firstCanvas, freshSurfaceCanvas), unlocked)
	}

	@Test
	fun `a failing post observer does not invalidate a successfully posted surface`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated()
		val observerError = IllegalStateException("observer failed")

		val failure = assertThrows(IllegalStateException::class.java) {
			session.draw(
				isSurfaceValid = { true },
				lockHardwareCanvas = { Any() },
				lockSoftwareCanvas = { throw AssertionError("unexpected software lock") },
				unlockCanvasAndPost = {},
				onPosted = { throw observerError },
				onPostFailure = { _, _ -> throw AssertionError("unexpected post failure") },
				render = {}
			)
		}

		assertSame(observerError, failure)
		assertTrue(session.surfaceAvailable)
	}

	@Test
	fun `render failure still unlocks and keeps surface available when unlock succeeds`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		val canvas = Any()
		var unlockedCanvas: Any? = null
		var postFailures = 0
		var postedCanvas: Any? = null

		val failure = assertThrows(IllegalStateException::class.java) {
			session.draw(
				isSurfaceValid = { true },
				lockHardwareCanvas = { canvas },
				lockSoftwareCanvas = { throw AssertionError("unexpected software lock") },
				unlockCanvasAndPost = { unlockedCanvas = it },
				onPosted = { postedCanvas = unlockedCanvas },
				onPostFailure = { _, _ -> postFailures++ },
				render = { throw IllegalStateException("boom") }
			)
		}

		assertEquals("boom", failure.message)
		assertSame(canvas, unlockedCanvas)
		assertSame(canvas, postedCanvas)
		assertTrue(session.surfaceAvailable)
		assertEquals(0, postFailures)
		assertEquals(0, failure.suppressed.size)
	}

	@Test
	fun `render failure followed by unlock failure reports once, invalidates the surface, and preserves both exceptions`() {
		val session = WallpaperSurfaceCanvasSession<Any>()
		session.onSurfaceCreated(WallpaperCanvasBackend.HARDWARE)

		val canvas = Any()
		val unlockError = IllegalArgumentException("surface gone")
		var unlockedCanvas: Any? = null
		val reportedFailures = mutableListOf<Pair<WallpaperCanvasBackend, Exception>>()

		val failure = assertThrows(IllegalStateException::class.java) {
			session.draw(
				isSurfaceValid = { true },
				lockHardwareCanvas = { canvas },
				lockSoftwareCanvas = { throw AssertionError("unexpected software lock") },
				unlockCanvasAndPost = {
					unlockedCanvas = it
					throw unlockError
				},
				onPostFailure = { backend, error -> reportedFailures += backend to error },
				render = { throw IllegalStateException("boom") }
			)
		}

		assertEquals("boom", failure.message)
		assertSame(canvas, unlockedCanvas)
		assertFalse(session.surfaceAvailable)
		assertEquals(1, reportedFailures.size)
		assertEquals(WallpaperCanvasBackend.HARDWARE, reportedFailures.single().first)
		assertSame(unlockError, reportedFailures.single().second)
		assertEquals(1, failure.suppressed.size)
		assertSame(unlockError, failure.suppressed.single())
	}
}
