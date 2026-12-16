package xyz.attacktive.weatherd.domain.render

import kotlin.math.sqrt
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SunStyle

internal fun SceneParams.shadowSourceX(viewportWidth: Float, viewportLeft: Float = 0f, discX: Float = viewportWidth * celestialXFraction(this)) = if (sunStyle == SunStyle.EDGE_RAYS) {
	viewportLeft + viewportWidth * edgeRaySourceX(edgeRayProgress(this))
} else {
	discX
}

internal class LoneTreeShadow {
	var horizontal = 0f
		private set
	var depth = 0f
		private set
	var opacity = 0f
		private set

	fun update(params: SceneParams, width: Float, height: Float, transmission: Float, sourceX: Float) {
		opacity = 0f
		if (!showsDirectSun(params)) {
			return
		}

		val rays = params.sunStyle == SunStyle.EDGE_RAYS
		val progress = if (rays) { params.edgeRayPhaseProgress ?: params.celestialProgress } else { params.celestialProgress }
		val visibility = if (params.dayPhase == DayPhase.DAWN) { dawnSunriseStrength(progress) } else { sunVisibility(params.dayPhase, progress) }
		val direct = if (rays) { 1f } else { transmission }
		opacity = visibility * params.sunOpacity * directSunCloudFade(params) * direct
		if (opacity <= 0f) {
			return
		}

		val sourceY = if (rays) {
			// Map the off-screen fan's elevation to the disc's horizon and zenith.
			0.58f - 0.46f * edgeRayElevation(edgeRayProgress(params))
		} else {
			celestialYFraction(params, width, height)
		}

		// Foreshorten ground depth more than lateral reach and limit grazing light without a hard stop.
		val lowSun = (sourceY - 0.12f).coerceAtLeast(0f)
		val reach = 0.46f + 1.65f * lowSun / (lowSun + 0.26f)
		val lateral = (width * 0.5f - sourceX) / height
		val elevation = (0.70f - sourceY).coerceAtLeast(0.05f)
		val direction = lateral / sqrt(lateral * lateral + elevation * elevation * 0.36f)
		horizontal = reach * direction
		depth = reach * (0.36f - 0.15f * direction * direction)
	}
}
