package xyz.attacktive.weatherd.domain.render

import android.graphics.Canvas
import xyz.attacktive.weatherd.domain.model.PrecipitationKind

/** Reusable frame parameters for rendering an active unlock flourish without per-frame allocations. */
internal class UnlockEffectFrame(var progress: Float = 0f, var sceneWidth: Int = 0, var viewportLeft: Float = 0f)

/**
 * Screen-anchored weather effects that draw after any world-space translation has been restored.
 * Glass effects stay fixed to the visible viewport and the existing overlay labels remain the topmost renderer-owned content.
 */
internal class SceneScreenEffects(private val renderer: SceneRenderer) {
	private val glassDropletLayer = GlassDropletLayer()
	private val frostOnGlassLayer = FrostOnGlassLayer()
	private val unlockEffectLayer = UnlockEffectLayer()
	private val readabilityOverlayLayer = ReadabilityOverlayLayer()

	fun render(
		canvas: Canvas,
		width: Int,
		height: Int,
		params: SceneParams,
		timeSeconds: Float,
		noticeEpochSeconds: Long = System.currentTimeMillis() / 1000L,
		unlockEffect: UnlockEffectFrame? = null
	) {
		if (params.glassDropletsEnabled) {
			glassDropletLayer.draw(canvas, width.toFloat(), height.toFloat(), params, timeSeconds)
		}

		if (params.frostOnGlassEnabled && params.precipitation?.kind == PrecipitationKind.SNOW && params.precipitationScale > 0f) {
			frostOnGlassLayer.draw(canvas, width, height, timeSeconds)
		} else {
			frostOnGlassLayer.clear()
		}

		drawUnlockEffect(canvas, width, height, params, unlockEffect)
		readabilityOverlayLayer.draw(canvas, width.toFloat(), height.toFloat(), params)
		renderer.renderOverlayLabels(canvas, width, height, params, noticeEpochSeconds)
	}

	private fun drawUnlockEffect(canvas: Canvas, width: Int, height: Int, params: SceneParams, unlockEffect: UnlockEffectFrame?) {
		if (!params.unlockEffectEnabled || unlockEffect == null) {
			return
		}

		val effectiveSceneWidth = if (unlockEffect.sceneWidth > 0) { unlockEffect.sceneWidth } else { width }
		unlockEffectLayer.draw(canvas, width.toFloat(), height.toFloat(), effectiveSceneWidth.toFloat(), unlockEffect.viewportLeft, params, unlockEffect.progress)
	}
}
