package xyz.attacktive.weatherd.ui.settings

import kotlin.math.roundToInt
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.GROUND_HAZE_INTENSITY_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.MAX_WALKER_PAUSE_SECONDS
import xyz.attacktive.weatherd.domain.model.MIN_WALKER_PAUSE_SECONDS
import xyz.attacktive.weatherd.domain.model.SCENERY_VERTICAL_OFFSET_RANGE
import xyz.attacktive.weatherd.domain.model.WALKER_PAUSE_SECONDS_STEP
import xyz.attacktive.weatherd.domain.model.normalizeGroundHazeIntensityScale
import xyz.attacktive.weatherd.domain.model.normalizeWalkerPauseSeconds
import xyz.attacktive.weatherd.domain.repository.AppearancePresetStorageState
import xyz.attacktive.weatherd.ui.rememberControlledSliderState

internal enum class AppearanceCategory(@StringRes val label: Int) {
	SCENERY(R.string.appearance_category_scenery),
	SKY(R.string.appearance_category_sky),
	CLOUDS(R.string.appearance_category_clouds),
	SUN(R.string.appearance_category_sun),
	WEATHER_EFFECTS(R.string.appearance_category_weather_effects),
	TEXT(R.string.appearance_category_text),
	READABILITY(R.string.appearance_category_readability),
	PRESETS(R.string.appearance_category_presets)
}

@Composable
internal fun AppearanceSettingsTab(viewModel: SettingsViewModel, category: AppearanceCategory?, onSelectCategory: (AppearanceCategory) -> Unit) {
	val settings by viewModel.settings.collectAsStateWithLifecycle()
	val onSave = settingsChangeCallback(settings, viewModel::applySettingsChange)
	val scrollState = rememberScrollState()

	SettingsTabContent(scrollState) {
		when (category) {
			null -> {
				val presetState by viewModel.appearancePresets.collectAsStateWithLifecycle()

				AppearanceHub(settings, presetState, onSelectCategory)
			}

			AppearanceCategory.SCENERY -> ScenerySettings(viewModel, settings, onSave)

			AppearanceCategory.SKY -> {
				val hasSkyGreetingHistory by viewModel.hasSkyGreetingHistory.collectAsStateWithLifecycle()

				SkyAppearanceSection(settings = settings, defaults = viewModel.defaults, onSave = onSave)
				Spacer(modifier = Modifier.height(24.dp))
				SkyDetailsSection(
					settings = settings,
					defaults = viewModel.defaults,
					onSave = onSave,
					hasSkyGreetingHistory = hasSkyGreetingHistory,
					onResetSkyGreetingHistory = viewModel::resetSkyGreetingHistory
				)
			}

			AppearanceCategory.CLOUDS -> CloudAppearanceSection(settings = settings, defaults = viewModel.defaults, onSave = onSave)
			AppearanceCategory.SUN -> SunEffectsSection(
				settings = settings,
				defaults = viewModel.defaults,
				onSave = onSave,
				onSunriseOffset = viewModel::setSunriseOffsetMinutes,
				onSunsetOffset = viewModel::setSunsetOffsetMinutes
			)

			AppearanceCategory.WEATHER_EFFECTS -> WeatherEffectsSection(settings = settings, defaults = viewModel.defaults, onSave = onSave)
			AppearanceCategory.TEXT -> LabelsSection(settings = settings, defaults = viewModel.defaults, onSave = onSave)
			AppearanceCategory.READABILITY -> ReadabilitySection(settings = settings, defaults = viewModel.defaults, onSave = onSave)
			AppearanceCategory.PRESETS -> PresetSettings(viewModel)
		}
	}
}

@Composable
private fun AppearanceHub(settings: AppSettings, presetState: AppearancePresetStorageState, onSelectCategory: (AppearanceCategory) -> Unit) = AppearanceCategory.entries.forEach { category ->
	ListItem(
		supportingContent = {
			Text(
				text = appearanceSummary(category, settings, presetState),
				maxLines = 2,
				overflow = TextOverflow.Ellipsis
			)
		},
		trailingContent = { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null) },
		modifier = Modifier.clickable(role = Role.Button, onClick = { onSelectCategory(category) })
	) {
		Text(stringResource(category.label))
	}
}

@Composable
private fun appearanceSummary(category: AppearanceCategory, settings: AppSettings, presetState: AppearancePresetStorageState) = when (category) {
	AppearanceCategory.SCENERY -> stringResource(
		R.string.appearance_summary_scenery,
		formatBackdrop(settings.backdropScene),
		if (settings.backdropScene.hasSeasons || settings.grassEnabled) {
			formatTreeSeason(settings.treeSeason)
		} else {
			stringResource(if (settings.treesEnabled) { R.string.appearance_summary_trees_on } else { R.string.appearance_summary_trees_off })
		}
	)

	AppearanceCategory.SKY -> stringResource(
		R.string.appearance_summary_sky,
		formatSkyColor(settings.skyColorPreset),
		(settings.skyBrightnessScale * 100f).roundToInt()
	)

	AppearanceCategory.CLOUDS -> stringResource(
		R.string.appearance_summary_clouds,
		(settings.cloudCountScale * 100f).roundToInt(),
		(settings.cloudIntensityScale * 100f).roundToInt()
	)

	AppearanceCategory.SUN -> stringResource(
		R.string.appearance_summary_sun,
		formatSunStyle(settings.sunStyle),
		stringResource(if (settings.sunVisible) { R.string.appearance_summary_sun_shown } else { R.string.appearance_summary_sun_hidden })
	)

	AppearanceCategory.WEATHER_EFFECTS -> stringResource(
		R.string.appearance_summary_weather_effects,
		(settings.precipitationIntensityScale * 100f).roundToInt(),
		(settings.windIntensityScale * 100f).roundToInt()
	)

	AppearanceCategory.TEXT -> stringResource(
		when {
			settings.showWeatherLabel && settings.showLocationLabel -> R.string.appearance_summary_text_both
			settings.showWeatherLabel -> R.string.appearance_summary_text_weather
			settings.showLocationLabel -> R.string.appearance_summary_text_location
			else -> R.string.appearance_summary_text_hidden
		}
	)

	AppearanceCategory.READABILITY -> stringResource(
		R.string.appearance_summary_readability,
		(settings.wallpaperDimmingStrength * 100f).roundToInt(),
		(settings.statusBarShadeStrength * 100f).roundToInt()
	)

	AppearanceCategory.PRESETS -> when (presetState) {
		is AppearancePresetStorageState.Ready -> pluralStringResource(R.plurals.appearance_summary_presets, presetState.presets.size, presetState.presets.size)
		is AppearancePresetStorageState.Unreadable -> stringResource(R.string.appearance_summary_presets_unavailable)
	}
}

@Composable
private fun ScenerySettings(viewModel: SettingsViewModel, settings: AppSettings, onSave: (AppSettings) -> Unit) {
	BackdropSection(settings = settings, defaults = viewModel.defaults, onSave = onSave)

	Spacer(modifier = Modifier.height(24.dp))
	PercentageSlider(
		label = R.string.label_scenery_vertical_position,
		value = settings.sceneryVerticalOffset,
		defaultValue = viewModel.defaults.sceneryVerticalOffset,
		valueRange = SCENERY_VERTICAL_OFFSET_RANGE,
		lowLabel = R.string.sun_vertical_offset_down,
		highLabel = R.string.sun_vertical_offset_up,
		snapToWholePercent = true,
		onCommit = viewModel::setSceneryVerticalOffset
	)

	HintText(stringResource(R.string.subtitle_scenery_vertical_position))

	AnimatedVisibility(visible = settings.backdropScene == BackdropScene.PHOTO) {
		val photoBuckets by viewModel.photoBuckets.collectAsStateWithLifecycle()
		val photoThumbnails by viewModel.photoThumbnails.collectAsStateWithLifecycle()
		val photoImportFailed by viewModel.photoImportFailed.collectAsStateWithLifecycle()

		Column {
			Spacer(modifier = Modifier.height(24.dp))
			PhotoBackgroundSection(
				buckets = photoBuckets,
				thumbnails = photoThumbnails,
				importFailed = photoImportFailed,
				onChoose = viewModel::importPhoto,
				onClear = viewModel::clearPhoto,
				onDismissFailure = viewModel::dismissImportFailure
			)
		}
	}

	Spacer(modifier = Modifier.height(24.dp))
	VegetationSection(
		settings = settings,
		defaults = viewModel.defaults,
		onSave = onSave,
		onGrassHeight = viewModel::setGrassHeightScale,
		onGrassDensity = viewModel::setGrassDensityScale,
		onGrassMovement = viewModel::setGrassMovementScale
	)

	Spacer(modifier = Modifier.height(24.dp))
	ToggleSetting(
		label = stringResource(R.string.label_ground_haze),
		subtitle = stringResource(R.string.subtitle_ground_haze),
		checked = settings.groundHazeEnabled,
		onToggle = { onSave(settings.copy(groundHazeEnabled = it)) }
	)

	AnimatedVisibility(visible = settings.groundHazeEnabled) {
		Column {
			Spacer(modifier = Modifier.height(16.dp))
			PercentageSlider(
				label = R.string.label_ground_haze_intensity,
				value = normalizeGroundHazeIntensityScale(settings.groundHazeIntensityScale),
				defaultValue = viewModel.defaults.groundHazeIntensityScale,
				valueRange = GROUND_HAZE_INTENSITY_SCALE_RANGE,
				lowLabel = R.string.intensity_subtle,
				highLabel = R.string.intensity_intense,
				snapToWholePercent = true,
				onCommit = viewModel::setGroundHazeIntensityScale
			)
		}
	}

	if (settings.backdropScene == BackdropScene.LONE_TREE) {
		Spacer(modifier = Modifier.height(24.dp))
		ToggleSetting(
			label = stringResource(R.string.label_wooden_swing),
			subtitle = stringResource(R.string.subtitle_wooden_swing),
			checked = settings.woodenSwingEnabled,
			onToggle = { onSave(settings.copy(woodenSwingEnabled = it)) }
		)

		Spacer(modifier = Modifier.height(24.dp))
		ToggleSetting(
			label = stringResource(R.string.label_wooden_bench),
			subtitle = stringResource(R.string.subtitle_wooden_bench),
			checked = settings.woodenBenchEnabled,
			onToggle = { onSave(settings.copy(woodenBenchEnabled = it)) }
		)
	}

	if (settings.backdropScene == BackdropScene.LONE_TREE || settings.backdropScene == BackdropScene.VILLAGE) {
		Spacer(modifier = Modifier.height(24.dp))
		ToggleSetting(
			label = stringResource(R.string.label_lone_tree_walker),
			subtitle = stringResource(R.string.subtitle_lone_tree_walker),
			checked = settings.loneTreeWalkerEnabled,
			onToggle = { onSave(settings.copy(loneTreeWalkerEnabled = it)) }
		)

		if (settings.loneTreeWalkerEnabled) {
			Spacer(modifier = Modifier.height(16.dp))
			WalkerPauseSlider(
				value = settings.walkerPauseSeconds,
				defaultValue = viewModel.defaults.walkerPauseSeconds,
				onCommit = viewModel::setWalkerPauseSeconds
			)

			if (settings.backdropScene == BackdropScene.LONE_TREE && settings.woodenSwingEnabled) {
				Spacer(modifier = Modifier.height(24.dp))
				ToggleSetting(
					label = stringResource(R.string.label_walker_swing_visit),
					subtitle = stringResource(R.string.subtitle_walker_swing_visit),
					checked = settings.walkerSwingVisitEnabled,
					onToggle = { onSave(settings.copy(walkerSwingVisitEnabled = it)) }
				)
			}

			if (settings.backdropScene == BackdropScene.LONE_TREE && settings.woodenBenchEnabled) {
				Spacer(modifier = Modifier.height(24.dp))
				ToggleSetting(
					label = stringResource(R.string.label_walker_bench_visit),
					subtitle = stringResource(R.string.subtitle_walker_bench_visit),
					checked = settings.walkerBenchVisitEnabled,
					onToggle = { onSave(settings.copy(walkerBenchVisitEnabled = it)) }
				)
			}
		}
	}

	if (settings.backdropScene == BackdropScene.VILLAGE) {
		Spacer(modifier = Modifier.height(24.dp))
		ToggleSetting(
			label = stringResource(R.string.label_village_animals),
			subtitle = stringResource(R.string.subtitle_village_animals),
			checked = settings.villageAnimalsEnabled,
			onToggle = { onSave(settings.copy(villageAnimalsEnabled = it)) }
		)

		Spacer(modifier = Modifier.height(24.dp))
		ToggleSetting(
			label = stringResource(R.string.label_village_grandparents),
			subtitle = stringResource(R.string.subtitle_village_grandparents),
			checked = settings.villageGrandparentsEnabled,
			onToggle = { onSave(settings.copy(villageGrandparentsEnabled = it)) }
		)
	}

	if (settings.backdropScene.supportsCountrysideSmoke) {
		Spacer(modifier = Modifier.height(24.dp))
		ToggleSetting(
			label = stringResource(R.string.label_countryside_smoke),
			subtitle = stringResource(R.string.subtitle_countryside_smoke),
			checked = settings.countrysideSmokeEnabled,
			onToggle = { onSave(settings.copy(countrysideSmokeEnabled = it)) }
		)
	}
}

@Composable
internal fun WalkerPauseSlider(value: Int, defaultValue: Int, onCommit: (Int) -> Unit) {
	var committed by remember(value) { mutableIntStateOf(normalizeWalkerPauseSeconds(value)) }
	var dragging by remember { mutableIntStateOf(0) }
	val position = if (dragging > 0) { dragging } else { committed }

	val labelText = stringResource(R.string.label_walker_pause, position)
	ResettableSectionLabel(
		text = labelText,
		isDefault = position == defaultValue,
		onReset = {
			dragging = 0
			committed = defaultValue
			onCommit(defaultValue)
		}
	)

	Slider(
		state = rememberControlledSliderState(
			position.toFloat(),
			MIN_WALKER_PAUSE_SECONDS.toFloat()..MAX_WALKER_PAUSE_SECONDS.toFloat(),
			(MAX_WALKER_PAUSE_SECONDS - MIN_WALKER_PAUSE_SECONDS) / WALKER_PAUSE_SECONDS_STEP - 1
		),
		modifier = Modifier.semantics { stateDescription = labelText },
		onValueChange = { dragging = normalizeWalkerPauseSeconds(it.roundToInt()) },
		onValueChangeFinished = {
			if (dragging > 0) {
				committed = dragging
				dragging = 0
				onCommit(committed)
			}
		}
	)

	Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
		HintText(stringResource(R.string.walker_pause_seconds, MIN_WALKER_PAUSE_SECONDS))
		HintText(stringResource(R.string.walker_pause_seconds, MAX_WALKER_PAUSE_SECONDS))
	}
}

@Composable
private fun PresetSettings(viewModel: SettingsViewModel) {
	val presetState by viewModel.appearancePresets.collectAsStateWithLifecycle()
	val mutationState by viewModel.appearancePresetMutationState.collectAsStateWithLifecycle()

	PresetsSection(
		state = presetState,
		mutationState = mutationState,
		onMutationHandled = viewModel::clearAppearancePresetMutationState,
		onCreate = viewModel::createAppearancePreset,
		onReplace = viewModel::replaceAppearancePreset,
		onApply = viewModel::applyAppearancePreset,
		onRename = viewModel::renameAppearancePreset,
		onDelete = viewModel::deleteAppearancePreset
	)
}
