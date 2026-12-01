package xyz.attacktive.weatherd.domain.render

import xyz.attacktive.weatherd.domain.model.DayPhase

private const val NIGHT_ARC_START_X = 0.10f
private const val NIGHT_ARC_WIDTH = 0.80f

internal fun nightArcProgressAtX(x: Float) = ((x - NIGHT_ARC_START_X) / NIGHT_ARC_WIDTH).coerceIn(0f, 1f)

internal fun nightArcYFraction(progress: Float) = 0.58f - 0.34f * (4f * progress * (1f - progress))

internal fun celestialXFraction(params: SceneParams): Float {
	if (!params.celestialArcEnabled) {
		return if (params.dayPhase == DayPhase.NIGHT) { 0.72f } else { params.sunHorizontalPosition }
	}

	val progress = params.celestialProgress.coerceIn(0f, 1f)

	return when (params.dayPhase) {
		DayPhase.DAWN -> 0.10f + 0.15f * progress
		DayPhase.DAY -> 0.25f + 0.50f * progress
		DayPhase.DUSK -> 0.75f + 0.15f * progress
		DayPhase.NIGHT -> NIGHT_ARC_START_X + NIGHT_ARC_WIDTH * progress
	}
}

internal fun celestialYFraction(params: SceneParams): Float {
	if (!params.celestialArcEnabled || params.dayPhase != DayPhase.NIGHT) {
		return celestialHeightFraction(params.dayPhase, params.celestialProgress)
	}

	val progress = params.celestialProgress.coerceIn(0f, 1f)

	return nightArcYFraction(progress)
}
