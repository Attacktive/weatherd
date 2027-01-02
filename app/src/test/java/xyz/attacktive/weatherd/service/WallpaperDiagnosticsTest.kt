package xyz.attacktive.weatherd.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import android.content.ComponentCallbacks2
import android.content.Context
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.attacktive.weatherd.diagnostics.DiagnosticJournal
import xyz.attacktive.weatherd.diagnostics.Diagnostics

@OptIn(ExperimentalCoroutinesApi::class)
class WallpaperDiagnosticsTest {
	@get:Rule
	val temporaryFolder = TemporaryFolder()

	@Suppress("DEPRECATION")
	@Test
	fun overlappingEnginesAndRecreatedSurfacesKeepDistinctFirstPosts() = runTest {
		val journal = DiagnosticJournal(temporaryFolder.newFolder())
		journal.setEnabled(true)
		val diagnostics = Diagnostics(mockk<Context>(), { journal }, backgroundScope, StandardTestDispatcher(testScheduler))
		val live = WallpaperDiagnostics(diagnostics, false)
		val preview = WallpaperDiagnostics(diagnostics, true)
		live.created(WallpaperCanvasBackend.HARDWARE)
		preview.created(WallpaperCanvasBackend.SOFTWARE)
		live.changed(720, 1280)
		live.visibilityChanged(true)
		repeat(100) { live.lockFailed() }
		repeat(100) { live.posted() }
		live.lockFailed()
		live.visibilityChanged(false)
		live.trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
		live.visibilityChanged(true)
		live.lockFailed()
		live.destroyed()
		live.created(WallpaperCanvasBackend.HARDWARE)
		live.lockFailed()
		live.posted()
		preview.posted()
		preview.postFailed(IllegalStateException("private details"))
		runCurrent()

		val lines = journal.report().lines()
		val posts = lines.filter { it.contains("wallpaper_surface_first_post") }
		assertEquals(3, posts.size)
		assertEquals(2, posts.map { it.substringAfter("engine=").substringBefore(' ') }.distinct().size)
		assertTrue(posts[1].contains("surface=2"))
		assertTrue(posts.last().contains("preview=true"))
		assertTrue(posts.last().contains("backend=software"))
		assertEquals(4, lines.count { it.contains("wallpaper_surface_lock_failed") })
		assertTrue(lines.any { it.contains("width=720 height=1280") })
		assertTrue(lines.any { it.contains("visible=true") })
		assertTrue(lines.any { it.contains("wallpaper_trim_memory") && it.contains("level=80") })
		assertTrue(lines.any { it.contains("wallpaper_surface_post_failed") && it.contains("exception=IllegalStateException") })
		assertFalse(lines.any { it.contains("private details") })
	}

	@Test
	fun disabledCaptureDiscardsColdStartAndLaterEvents() = runTest {
		val journal = DiagnosticJournal(temporaryFolder.newFolder())
		val diagnostics = Diagnostics(mockk<Context>(), { journal }, backgroundScope, StandardTestDispatcher(testScheduler))
		val live = WallpaperDiagnostics(diagnostics, false)
		live.created(WallpaperCanvasBackend.HARDWARE)
		runCurrent()
		live.posted()
		live.destroyed()
		runCurrent()

		assertTrue(journal.report().isBlank())
	}
}
