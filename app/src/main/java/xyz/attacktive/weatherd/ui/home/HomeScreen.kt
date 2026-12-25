package xyz.attacktive.weatherd.ui.home

import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.debugToolsEnabled
import xyz.attacktive.weatherd.domain.model.DayPhase
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.render.SCENE_PRESETS
import xyz.attacktive.weatherd.domain.render.SceneRenderer
import xyz.attacktive.weatherd.domain.render.SceneScreenEffects
import xyz.attacktive.weatherd.domain.render.UnlockEffectFrame
import xyz.attacktive.weatherd.domain.render.UnlockEffectTracker
import xyz.attacktive.weatherd.domain.render.backdropSignature
import xyz.attacktive.weatherd.domain.render.lensFlareMotionActive
import xyz.attacktive.weatherd.domain.render.renderImmutableBitmap
import xyz.attacktive.weatherd.domain.render.sceneAnimationTimeSeconds
import xyz.attacktive.weatherd.service.WeatherLiveWallpaperService
import xyz.attacktive.weatherd.service.wallpaperAnimationActive
import xyz.attacktive.weatherd.ui.rememberControlledSliderState
import xyz.attacktive.weatherd.ui.weatheroverride.WeatherOverrideActivity

private const val KO_FI_URL = "https://ko-fi.com/attacktive"

/**
 * A live preview of the current scene — the same renderer and weather source the wallpaper uses, including the persisted scene-simulator override.
 * Refreshes weather on resume, reacts to shared scene-input changes immediately, and advances clock-derived lighting once a second.
 * Honors the user's frame-rate cap and animation idle timeout so the preview follows the same motion policy as the wallpaper.
 */
@Composable
internal fun HomeScreen(
	onNavigateToSettings: () -> Unit,
	viewModel: HomeViewModel = hiltViewModel()
) {
	val context = LocalContext.current
	val renderer = remember { SceneRenderer(context.resources) }

	val screenEffects = remember(renderer) { SceneScreenEffects(renderer) }

	val motionSensor = viewModel.lensFlareMotionSensor
	val motionOwner = remember { Any() }

	var timeSeconds by remember { mutableFloatStateOf(sceneAnimationTimeSeconds(System.nanoTime())) }

	var celebrationEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

	val sceneState by viewModel.sceneState.collectAsStateWithLifecycle()
	val settings = sceneState.settings
	val unlockEffect = rememberUnlockEffectState(settings.unlockEffectEnabled)
	var sunTextureReady by remember(renderer, settings.sunStyle, settings.sunColorPreset) { mutableStateOf(renderer.isSunTextureReady(settings.sunStyle, settings.sunColorPreset)) }

	val sceneSimulatorVisible = debugToolsEnabled || settings.sceneSimulatorEnabled
	val debugEnabled = settings.sceneMode == SceneMode.FULL_SIMULATION && sceneSimulatorVisible
	val debugSceneIndex = settings.sceneSimulatorPresetIndex.coerceIn(0, SCENE_PRESETS.lastIndex)
	val debugPhaseIndex = settings.sceneSimulatorDayPhase.ordinal
	var debugCelestialProgress by remember(settings.sceneSimulatorCelestialProgress) {
		mutableFloatStateOf(settings.sceneSimulatorCelestialProgress.coerceIn(0f, 1f))
	}

	var clockSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }

	var previewResumed by remember { mutableStateOf(false) }

	var previewMotionStartedAtNanos by remember { mutableLongStateOf(System.nanoTime()) }

	var previewMotionActive by remember { mutableStateOf(false) }

	var controlsVisible by remember { mutableStateOf(true) }

	val previewInteraction = remember { MutableInteractionSource() }

	// Read inside the frame loop, which stays alive for the current motion window and has to see a cap the user changes while it runs.
	val currentCap = rememberUpdatedState(settings.frameRateCap)
	val currentUnlockEffectEnabled = rememberUpdatedState(settings.unlockEffectEnabled)

	val params = remember(sceneState, clockSeconds, debugCelestialProgress) {
		val sharedParams = viewModel.currentParams(clockSeconds, sceneState)
		if (debugEnabled && debugCelestialProgress != sharedParams.celestialProgress) {
			// Only an unfinished slider gesture is local; committing it updates both surfaces through the shared provider.
			sharedParams.copy(celestialProgress = debugCelestialProgress)
		} else {
			sharedParams
		}
	}

	var sceneryTextureReady by remember(renderer, params.backdropScene, params.treeSeason, params.woodenSwingEnabled) {
		mutableStateOf(renderer.isSceneryTextureReady(params.backdropScene, params.treeSeason, params.woodenSwingEnabled))
	}

	var treeTexturesReady by remember(renderer, params.treesEnabled, params.treeStyle, params.treeSeason, params.backdropScene) {
		mutableStateOf(renderer.isTreeTextureReady(params))
	}

	// Keep relative warning age ticking after animation settles, without invalidating the backdrop.
	val noticeEpochSeconds = if (params.weatherNotice != null) {
		clockSeconds / 60L * 60L
	} else {
		0L
	}

	val moonEnabledAtNight = params.dayPhase == DayPhase.NIGHT && params.moonVisible
	var moonPhaseReady by remember(renderer, params.moonPhase) { mutableStateOf(renderer.isMoonPhaseReady(params.moonPhase)) }

	LaunchedEffect(renderer, params.moonPhase, moonEnabledAtNight) {
		if (moonEnabledAtNight) {
			withContext(Dispatchers.Default) {
				renderer.prewarmMoonPhase(params.moonPhase)
			}

			moonPhaseReady = true
		}
	}

	val motionActive = previewMotionActive && lensFlareMotionActive(params)
	LifecycleResumeEffect(motionSensor, motionActive) {
		motionSensor.setActive(motionOwner, motionActive)
		onPauseOrDispose { motionSensor.setActive(motionOwner, false) }
	}

	LifecycleResumeEffect(Unit) {
		previewMotionStartedAtNanos = System.nanoTime()
		previewMotionActive = true
		previewResumed = true
		onPauseOrDispose {
			previewResumed = false
			previewMotionActive = false
		}
	}

	val lifecycleOwner = LocalLifecycleOwner.current
	LaunchedEffect(viewModel, lifecycleOwner) {
		lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			viewModel.refreshWhileVisible()
		}
	}

	LaunchedEffect(renderer) {
		withContext(Dispatchers.Default) {
			renderer.prewarmCloudTextures()
		}
	}

	LaunchedEffect(renderer, params.backdropScene, params.treeSeason, params.woodenSwingEnabled) {
		if (!renderer.isSceneryTextureReady(params.backdropScene, params.treeSeason, params.woodenSwingEnabled)) {
			withContext(Dispatchers.Default) {
				renderer.prewarmSceneryTexture(params.backdropScene, params.treeSeason, params.woodenSwingEnabled)
			}

			sceneryTextureReady = true
		}
	}

	LaunchedEffect(renderer, params.treesEnabled, params.treeStyle, params.treeSeason, params.backdropScene) {
		if (!renderer.isTreeTextureReady(params)) {
			withContext(Dispatchers.Default) {
				renderer.prewarmTreeTextures(params)
			}

			treeTexturesReady = true
		}
	}

	LaunchedEffect(renderer, params.sunStyle, params.sunColorPreset) {
		if (!renderer.isSunTextureReady(params.sunStyle, params.sunColorPreset)) {
			withContext(Dispatchers.Default) {
				renderer.prewarmSunTexture(params.sunStyle, params.sunColorPreset)
			}
		}

		sunTextureReady = true
	}

	LaunchedEffect(previewResumed, previewMotionStartedAtNanos, settings.animationIdleTimeout) {
		if (!previewResumed) {
			return@LaunchedEffect
		}

		var frameTimeNanos = 0L
		while (true) {
			val continueAnimating = withFrameNanos { frameNanos ->
				frameTimeNanos = frameNanos
				val unlockActive = unlockEffect.advance(currentUnlockEffectEnabled.value, frameNanos)
				val active = wallpaperAnimationActive(settings.animationIdleTimeout, previewMotionStartedAtNanos, frameNanos) || unlockActive
				previewMotionActive = active
				if (active) {
					motionSensor.advance(frameNanos)
					timeSeconds = sceneAnimationTimeSeconds(frameNanos)
					val nowMillis = System.currentTimeMillis()
					celebrationEpochMillis = nowMillis
					val currentSecond = nowMillis / 1000L
					if (clockSeconds != currentSecond) {
						clockSeconds = currentSecond
					}
				}

				active
			}

			if (!continueAnimating) {
				break
			}

			// Waiting before asking for the next frame is what idles the frame clock; gating the draw alone would still wake the compositor every vsync.
			val delayMillis = currentCap.value.remainingDelayMillis(frameTimeNanos, System.nanoTime())
			if (delayMillis > 0L) {
				delay(delayMillis.milliseconds)
			}
		}
	}

	LaunchedEffect(sceneSimulatorVisible, settings.sceneMode) {
		if (!sceneSimulatorVisible && settings.sceneMode == SceneMode.FULL_SIMULATION) {
			viewModel.setSceneSimulatorActive(false)
		}
	}

	LaunchedEffect(viewModel) {
		while (true) {
			val now = System.currentTimeMillis()
			clockSeconds = now / 1000L
			val nextSecondDelayMillis = 1000L - (now % 1000L)
			delay(nextSecondDelayMillis.milliseconds)
		}
	}

	BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
		val viewportSize = previewViewportSize(constraints)
		if (viewportSize == null) {
			return@BoxWithConstraints
		}

		val widthPx = viewportSize.width
		val heightPx = viewportSize.height

		// The backdrop cannot show the moon or the sun's arc, so keying on the whole params would rebuild it for foreground-only celestial motion.
		// Photo availability matters because a missing or corrupt stored photo falls back to the procedural dawn sky, whose late-dawn blue progression belongs in the cache key.
		val backgroundPhotoAvailable = viewModel.hasPhotoBackground(params.backdropScene, params.dayPhase)
		val backdropParams = backdropSignature(params, backgroundPhotoAvailable)

		/*
		 * The photo is decoded, lent to the renderer, rasterized into the backdrop and released inside this one block, all on the thread that composes and draws.
		 * SceneRenderer.backgroundPhoto is an unsynchronized field the sky pass dereferences mid-blit, so a LaunchedEffect or an IO dispatcher here would race the draw and could recycle the bitmap under it.
		 * Keying on the backdrop signature rather than recomposition also keeps that decode to once per backdrop change, which is exactly what the wallpaper pays.
		 * backdropParams is the cache key and only that: what is handed to the renderer is the unflattened params, exactly as the wallpaper hands them over, so a backdrop element that comes to read celestialProgress or moonPhase later cannot render at zero here while the wallpaper draws it properly.
		 */
		val backdrop = remember(widthPx, heightPx, backdropParams) {
			val photo = viewModel.loadPhotoBackground(params.backdropScene, params.dayPhase)
			renderer.backgroundPhoto = photo

			try {
				return@remember renderImmutableBitmap(widthPx, heightPx) { canvas ->
					renderer.renderBackdrop(canvas, widthPx, heightPx, params)
				}
			} finally {
				renderer.backgroundPhoto = null
				photo?.recycle()
			}
		}

		key(sceneryTextureReady, treeTexturesReady, sunTextureReady, moonPhaseReady) {
			Canvas(
				modifier = Modifier
					.fillMaxSize()
					.clickable(
						interactionSource = previewInteraction,
						indication = null,
						onClick = { controlsVisible = !controlsVisible }
					)
			) {
				drawIntoCanvas { canvas ->
					canvas.nativeCanvas.drawBitmap(backdrop, 0f, 0f, null)
					renderer.lensFlareOffsetX = motionSensor.offsetX
					renderer.lensFlareOffsetY = motionSensor.offsetY
					renderer.renderForeground(
						canvas.nativeCanvas,
						widthPx,
						heightPx,
						params,
						timeSeconds,
						includeOverlayLabels = false,
						celebrationEpochMillis = celebrationEpochMillis,
						allowNewSmokePlumes = previewMotionActive
					)

					screenEffects.render(
						canvas = canvas.nativeCanvas,
						width = widthPx,
						height = heightPx,
						params = params,
						timeSeconds = timeSeconds,
						noticeEpochSeconds = noticeEpochSeconds,
						unlockEffect = unlockEffect.frameFor(widthPx)
					)
				}
			}
		}

		PreviewActions(
			controlsVisible = controlsVisible,
			showUnlockEffectReplay = settings.unlockEffectEnabled,
			onReplayUnlockEffect = {
				val nowNanos = System.nanoTime()
				unlockEffect.trigger(nowNanos)
				previewMotionStartedAtNanos = nowNanos
				previewMotionActive = true
			},
			onNavigateToSettings = onNavigateToSettings
		) {
			TextButton(onClick = { context.startActivity(Intent(context, WeatherOverrideActivity::class.java)) }) {
				Text(stringResource(R.string.weather_override_title), color = Color.White)
			}

			if (sceneSimulatorVisible) {
				SceneSimulatorControls(
					debugEnabled = debugEnabled,
					sceneLabel = stringResource(SCENE_PRESETS[debugSceneIndex].labelRes),
					phaseLabel = stringResource(
						when (DayPhase.entries[debugPhaseIndex]) {
							DayPhase.NIGHT -> R.string.photo_bucket_night
							DayPhase.DAWN -> R.string.photo_bucket_dawn
							DayPhase.DAY -> R.string.photo_bucket_day
							DayPhase.DUSK -> R.string.photo_bucket_dusk
						}
					),
					celestialProgress = debugCelestialProgress,
					onDebugToggle = viewModel::toggleSceneSimulator,
					onScenePrevious = {
						viewModel.changeSceneSimulatorPreset(-1)
					},
					onSceneNext = {
						viewModel.changeSceneSimulatorPreset(1)
					},
					onPhasePrevious = {
						viewModel.changeSceneSimulatorDayPhase(-1)
					},
					onPhaseNext = {
						viewModel.changeSceneSimulatorDayPhase(1)
					},
					onCelestialProgressChange = { debugCelestialProgress = it },
					onCelestialProgressChangeFinished = {
						viewModel.setSceneSimulatorCelestialProgress(debugCelestialProgress)
					}
				)
			}

			Button(onClick = { setLiveWallpaper(context) }) {
				Text(stringResource(R.string.set_as_live_wallpaper))
			}
		}
	}
}

@Composable
private fun BoxScope.PreviewActions(
	controlsVisible: Boolean,
	showUnlockEffectReplay: Boolean,
	onReplayUnlockEffect: () -> Unit,
	onNavigateToSettings: () -> Unit,
	bottomContent: @Composable ColumnScope.() -> Unit
) {
	Row(
		modifier = Modifier
			.align(Alignment.TopEnd)
			.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
			.padding(top = 16.dp, end = 4.dp)
	) {
		if (controlsVisible) {
			if (showUnlockEffectReplay) {
				IconButton(onClick = onReplayUnlockEffect) {
					Icon(Icons.Filled.LockOpen, contentDescription = stringResource(R.string.content_description_preview_unlock_effect), tint = Color.White)
				}
			}

			val context = LocalContext.current
			IconButton(onClick = { openCoffeeLink(context) }) {
				Icon(Icons.Filled.LocalCafe, contentDescription = stringResource(R.string.content_description_buy_coffee), tint = Color.White)
			}
		}

		IconButton(onClick = onNavigateToSettings) {
			Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.content_description_settings), tint = Color.White)
		}
	}

	if (controlsVisible) {
		Column(
			modifier = Modifier
				.align(Alignment.BottomCenter)
				.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
				.padding(horizontal = 16.dp, vertical = 24.dp),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(8.dp),
			content = bottomContent
		)
	}
}

@Composable
private fun SceneSimulatorControls(
	debugEnabled: Boolean,
	sceneLabel: String,
	phaseLabel: String,
	celestialProgress: Float,
	onDebugToggle: () -> Unit,
	onScenePrevious: () -> Unit,
	onSceneNext: () -> Unit,
	onPhasePrevious: () -> Unit,
	onPhaseNext: () -> Unit,
	onCelestialProgressChange: (Float) -> Unit,
	onCelestialProgressChangeFinished: () -> Unit
) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
			.padding(horizontal = 12.dp, vertical = 8.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp)
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.SpaceBetween,
			verticalAlignment = Alignment.CenterVertically
		) {
			Text(stringResource(R.string.scene_preview), color = Color.White, style = MaterialTheme.typography.labelLarge)
			TextButton(onClick = onDebugToggle) {
				val text = if (debugEnabled) {
					stringResource(R.string.scene_mode_live)
				} else {
					stringResource(R.string.scene_mode_simulated)
				}

				Text(text, color = Color.White)
			}
		}

		if (debugEnabled) {
			DebugCycleRow(label = sceneLabel, onPrevious = onScenePrevious, onNext = onSceneNext)
			DebugCycleRow(label = phaseLabel, onPrevious = onPhasePrevious, onNext = onPhaseNext)
			Text(
				stringResource(R.string.scene_phase_progress, (celestialProgress * 100f).roundToInt()),
				color = Color.White,
				style = MaterialTheme.typography.labelMedium
			)

			Slider(
				state = rememberControlledSliderState(celestialProgress),
				onValueChange = onCelestialProgressChange,
				onValueChangeFinished = onCelestialProgressChangeFinished
			)
		}
	}
}

@Composable
private fun DebugCycleRow(label: String, onPrevious: () -> Unit, onNext: () -> Unit) {
	Row(
		modifier = Modifier.fillMaxWidth(),
		horizontalArrangement = Arrangement.SpaceBetween,
		verticalAlignment = Alignment.CenterVertically
	) {
		TextButton(onClick = onPrevious) { Text("<", color = Color.White) }

		Text(
			text = label,
			modifier = Modifier.weight(1f),
			color = Color.White,
			fontFamily = FontFamily.Monospace,
			textAlign = TextAlign.Center,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)

		TextButton(onClick = onNext) { Text(">", color = Color.White) }
	}
}

private fun openCoffeeLink(context: Context) {
	try {
		context.startActivity(Intent(Intent.ACTION_VIEW, KO_FI_URL.toUri()))
	} catch (_: ActivityNotFoundException) {
		Toast.makeText(context, R.string.coffee_link_unavailable, Toast.LENGTH_SHORT).show()
	} catch (_: SecurityException) {
		Toast.makeText(context, R.string.coffee_link_unavailable, Toast.LENGTH_SHORT).show()
	}
}

private fun setLiveWallpaper(context: Context) {
	val intents = listOf(
		Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
			.putExtra(
				WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
				ComponentName(context, WeatherLiveWallpaperService::class.java)
			),
		Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
	)

	for (intent in intents) {
		try {
			context.startActivity(intent)

			return
		} catch (_: ActivityNotFoundException) {
			// Fall through to the next intent.
		} catch (_: SecurityException) {
			// Fall through to the next intent.
		}
	}

	Toast.makeText(context, context.getString(R.string.wallpaper_chooser_unavailable), Toast.LENGTH_SHORT)
		.show()
}

private fun previewViewportSize(constraints: Constraints) = if (constraints.hasBoundedWidth && constraints.hasBoundedHeight && constraints.maxWidth > 0 && constraints.maxHeight > 0) {
	IntSize(constraints.maxWidth, constraints.maxHeight)
} else {
	null
}

private class UnlockEffectPreviewState {
	private val tracker = UnlockEffectTracker()
	private val renderFrame = UnlockEffectFrame()
	var progress by mutableStateOf<Float?>(null)
		private set

	fun frameFor(sceneWidth: Int): UnlockEffectFrame? {
		val current = progress ?: return null
		renderFrame.progress = current
		renderFrame.sceneWidth = sceneWidth
		renderFrame.viewportLeft = 0f

		return renderFrame
	}

	fun trigger(nowNanos: Long) {
		tracker.triggerImmediate(nowNanos)
		progress = 0f
	}

	fun advance(enabled: Boolean, frameNanos: Long): Boolean {
		val current = if (enabled) {
			tracker.progress(frameNanos)
		} else {
			null
		}

		progress = current

		return current != null
	}

	fun reset() {
		tracker.reset()
		progress = null
	}
}

@Composable
private fun rememberUnlockEffectState(enabled: Boolean): UnlockEffectPreviewState {
	val state = remember { UnlockEffectPreviewState() }
	LaunchedEffect(enabled) {
		if (!enabled) {
			state.reset()
		}
	}

	return state
}
