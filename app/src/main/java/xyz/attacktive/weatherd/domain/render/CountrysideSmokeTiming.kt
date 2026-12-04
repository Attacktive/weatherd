package xyz.attacktive.weatherd.domain.render

import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.DayPhase

internal fun countrysideSmokeSlotStartEpochSeconds(enabled: Boolean, backdrop: BackdropScene, nowEpochSeconds: Long): Long? {
	if (!enabled || !backdrop.supportsCountrysideSmoke) {
		return null
	}

	val secondsIntoSlot = Math.floorMod(nowEpochSeconds, 300L)
	if (secondsIntoSlot >= BURST_SECONDS) {
		return null
	}

	return nowEpochSeconds - secondsIntoSlot
}

internal fun countrysideSmokeAgeSeconds(params: SceneParams, foregroundEpochMillis: Long): Float? {
	val start = params.countrysideSmokeSlotStartEpochSeconds ?: return null
	if (!params.backdropScene.supportsCountrysideSmoke || params.dayPhase == DayPhase.NIGHT || params.precipitation != null || params.thunder) {
		return null
	}

	val elapsedMillis = foregroundEpochMillis - start * 1000L

	return if (elapsedMillis in 0L until BURST_SECONDS * 1000L) { elapsedMillis / 1000f } else { null }
}

internal fun countrysideSmokeRefreshDelayMillis(displayedSlotStartEpochSeconds: Long?, nowEpochMillis: Long, defaultDelayMillis: Long): Long {
	val start = displayedSlotStartEpochSeconds ?: return defaultDelayMillis

	val remainingMillis = (start + BURST_SECONDS) * 1000L - nowEpochMillis

	return if (remainingMillis > 0L) { minOf(remainingMillis, defaultDelayMillis) } else { defaultDelayMillis }
}

private const val BURST_SECONDS = 10L
