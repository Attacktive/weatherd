package xyz.attacktive.weatherd.service

import java.util.concurrent.atomic.AtomicLong
import xyz.attacktive.weatherd.diagnostics.Diagnostics

internal class WallpaperDiagnostics(private val diagnostics: Diagnostics, preview: Boolean) {
	private companion object {
		val nextEngineId = AtomicLong()
	}

	private val engine = nextEngineId.incrementAndGet().toString()
	private val preview = preview.toString()
	private var surface = 0
	private var backend = "none"
	private var awaitingFirstPost = false
	private var lockFailing = false

	fun created(backend: WallpaperCanvasBackend) {
		surface++
		this.backend = backend.name.lowercase()
		awaitingFirstPost = true
		lockFailing = false
		record("wallpaper_surface_created")
	}

	fun changed(width: Int, height: Int) = record("wallpaper_surface_changed", "width" to width.toString(), "height" to height.toString())

	fun visibilityChanged(visible: Boolean) {
		lockFailing = false
		record("wallpaper_visibility_changed", "visible" to visible.toString())
	}

	fun trimMemory(level: Int) = record("wallpaper_trim_memory", "level" to level.toString())

	fun destroyed() {
		record("wallpaper_surface_destroyed")
		backend = "none"
	}

	fun lockFailed() {
		if (!lockFailing) {
			lockFailing = true
			record("wallpaper_surface_lock_failed")
		}
	}

	fun posted() {
		lockFailing = false
		if (awaitingFirstPost) {
			awaitingFirstPost = false
			record("wallpaper_surface_first_post")
		}
	}

	fun postFailed(failure: Exception) = record("wallpaper_surface_post_failed", "exception" to failure.javaClass.simpleName)

	private fun record(event: String, vararg fields: Pair<String, String>) = diagnostics.record(
		event,
		"engine" to engine,
		"surface" to surface.toString(),
		"preview" to preview,
		"backend" to backend,
		*fields
	)
}
