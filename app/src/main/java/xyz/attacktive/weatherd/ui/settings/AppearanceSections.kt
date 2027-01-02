package xyz.attacktive.weatherd.ui.settings

import kotlin.math.abs
import kotlin.math.roundToInt
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.BackdropScene
import xyz.attacktive.weatherd.domain.model.CLOUD_CONTRAST_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.CLOUD_COUNT_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.CelestialPath
import xyz.attacktive.weatherd.domain.model.GRASS_DENSITY_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.GRASS_HEIGHT_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.GRASS_MOVEMENT_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.INTENSITY_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.LABEL_VERTICAL_POSITION_RANGE
import xyz.attacktive.weatherd.domain.model.MOON_OPACITY_RANGE
import xyz.attacktive.weatherd.domain.model.MOON_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.NIGHT_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.PhotoBucket
import xyz.attacktive.weatherd.domain.model.RAINBOW_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.READABILITY_STRENGTH_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_BRIGHTNESS_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_GREETING_VERTICAL_POSITION_RANGE
import xyz.attacktive.weatherd.domain.model.SKY_SATURATION_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.SOLAR_OFFSET_LIMIT_MINUTES
import xyz.attacktive.weatherd.domain.model.SOLAR_OFFSET_STEP_MINUTES
import xyz.attacktive.weatherd.domain.model.SUN_HORIZONTAL_POSITION_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_VERTICAL_OFFSET_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_OPACITY_RANGE
import xyz.attacktive.weatherd.domain.model.SUN_SIZE_SCALE_RANGE
import xyz.attacktive.weatherd.domain.model.ContrailStyle
import xyz.attacktive.weatherd.domain.model.SkyColorPreset
import xyz.attacktive.weatherd.domain.model.SunColorPreset
import xyz.attacktive.weatherd.domain.model.SunStyle
import xyz.attacktive.weatherd.domain.model.SunbeamMode
import xyz.attacktive.weatherd.domain.model.TemperatureUnit
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.TreeStyle
import xyz.attacktive.weatherd.domain.model.drawsScenery
import xyz.attacktive.weatherd.domain.model.normalizeSolarOffsetMinutes
import xyz.attacktive.weatherd.platform.lensFlareMotionSupported
import xyz.attacktive.weatherd.ui.rememberControlledSliderState

@Composable
internal fun WeatherEffectsSection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	IntensitySlider(
		label = stringResource(R.string.section_precipitation_intensity),
		value = settings.precipitationIntensityScale,
		defaultValue = defaults.precipitationIntensityScale,
		onCommit = { onSave(settings.copy(precipitationIntensityScale = it)) }
	)

	Spacer(modifier = Modifier.height(12.dp))

	ToggleSetting(
		label = stringResource(R.string.label_glass_droplets),
		subtitle = stringResource(R.string.subtitle_glass_droplets),
		checked = settings.glassDropletsEnabled,
		onToggle = { onSave(settings.copy(glassDropletsEnabled = it)) }
	)

	Spacer(modifier = Modifier.height(12.dp))

	ToggleSetting(
		label = stringResource(R.string.label_frost_on_glass),
		subtitle = stringResource(R.string.subtitle_frost_on_glass),
		checked = settings.frostOnGlassEnabled,
		onToggle = { onSave(settings.copy(frostOnGlassEnabled = it)) }
	)

	Spacer(modifier = Modifier.height(12.dp))

	IntensitySlider(
		label = stringResource(R.string.section_wind_intensity),
		value = settings.windIntensityScale,
		defaultValue = defaults.windIntensityScale,
		onCommit = { onSave(settings.copy(windIntensityScale = it)) }
	)

	HintText(stringResource(R.string.appearance_hint_weather_effects))
}

@Composable
internal fun SkyAppearanceSection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	SkyColorPicker(settings = settings, defaults = defaults, onSave = onSave)

	Spacer(modifier = Modifier.height(12.dp))

	PercentageSlider(
		label = R.string.section_sky_brightness,
		value = settings.skyBrightnessScale,
		defaultValue = defaults.skyBrightnessScale,
		valueRange = SKY_BRIGHTNESS_SCALE_RANGE,
		lowLabel = R.string.sky_brightness_darker,
		highLabel = R.string.sky_brightness_brighter,
		onCommit = { onSave(settings.copy(skyBrightnessScale = it)) }
	)

	Spacer(modifier = Modifier.height(12.dp))

	PercentageSlider(
		label = R.string.section_night_brightness,
		value = settings.nightBrightnessScale,
		defaultValue = defaults.nightBrightnessScale,
		valueRange = NIGHT_BRIGHTNESS_SCALE_RANGE,
		lowLabel = R.string.night_brightness_black,
		highLabel = R.string.night_brightness_normal,
		onCommit = { onSave(settings.copy(nightBrightnessScale = it)) }
	)

	Spacer(modifier = Modifier.height(12.dp))

	PercentageSlider(
		label = R.string.section_sky_saturation,
		value = settings.skySaturationScale,
		defaultValue = defaults.skySaturationScale,
		valueRange = SKY_SATURATION_SCALE_RANGE,
		lowLabel = R.string.sky_saturation_muted,
		highLabel = R.string.sky_saturation_vivid,
		onCommit = { onSave(settings.copy(skySaturationScale = it)) }
	)

	HintText(stringResource(R.string.hint_sky_appearance))
}

@Composable
private fun SkyGreetingDurationSlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var position by remember(settings.skyGreetingDurationSeconds) { mutableIntStateOf(settings.skyGreetingDurationSeconds) }
	val label = stringResource(R.string.label_sky_greeting_duration, position)
	ResettableSectionLabel(
		text = label,
		isDefault = position == defaults.skyGreetingDurationSeconds,
		onReset = {
			position = defaults.skyGreetingDurationSeconds
			onSave(settings.copy(skyGreetingDurationSeconds = position))
		}
	)

	Slider(
		state = rememberControlledSliderState(position.toFloat(), 2f..10f, 7),
		modifier = Modifier.semantics { stateDescription = label },
		onValueChange = { position = it.roundToInt() },
		onValueChangeFinished = { onSave(settings.copy(skyGreetingDurationSeconds = position)) }
	)
}

@Composable
internal fun SkyDetailsSection(
	settings: AppSettings,
	defaults: AppSettings,
	onSave: (AppSettings) -> Unit,
	hasSkyGreetingHistory: Boolean = false,
	onResetSkyGreetingHistory: () -> Unit = {}
) {
	SectionLabel(stringResource(R.string.section_sky_details))

	ToggleSetting(
		label = stringResource(R.string.label_distant_aircraft),
		subtitle = stringResource(R.string.subtitle_distant_aircraft),
		checked = settings.distantAircraftEnabled,
		onToggle = { onSave(settings.copy(distantAircraftEnabled = it)) }
	)

	if (settings.distantAircraftEnabled) {
		Spacer(modifier = Modifier.height(12.dp))
		ContrailStylePicker(settings = settings, defaults = defaults, onSave = onSave)
	}

	Spacer(modifier = Modifier.height(16.dp))

	ToggleSetting(
		label = stringResource(R.string.label_seasonal_celebrations),
		subtitle = stringResource(R.string.subtitle_seasonal_celebrations),
		checked = settings.seasonalCelebrationsEnabled,
		onToggle = { onSave(settings.copy(seasonalCelebrationsEnabled = it)) }
	)

	Spacer(modifier = Modifier.height(16.dp))

	ToggleSetting(
		label = stringResource(R.string.label_sky_greetings),
		subtitle = stringResource(R.string.subtitle_sky_greetings),
		checked = settings.skyGreetingsEnabled,
		onToggle = { onSave(settings.copy(skyGreetingsEnabled = it)) }
	)

	if (settings.skyGreetingsEnabled) {
		Spacer(modifier = Modifier.height(12.dp))
		SkyGreetingDurationSlider(settings = settings, defaults = defaults, onSave = onSave)

		Spacer(modifier = Modifier.height(12.dp))
		PercentageSlider(
			label = R.string.label_vertical_position,
			value = settings.skyGreetingVerticalPosition,
			defaultValue = defaults.skyGreetingVerticalPosition,
			valueRange = SKY_GREETING_VERTICAL_POSITION_RANGE,
			lowLabel = R.string.label_vertical_position_top,
			highLabel = R.string.label_vertical_position_bottom,
			snapToWholePercent = true,
			onCommit = { onSave(settings.copy(skyGreetingVerticalPosition = it)) }
		)

		Spacer(modifier = Modifier.height(12.dp))
		OutlinedButton(
			onClick = onResetSkyGreetingHistory,
			enabled = hasSkyGreetingHistory,
			modifier = Modifier.fillMaxWidth()
		) {
			Text(stringResource(R.string.reset_sky_greeting_history))
		}
	}

	Spacer(modifier = Modifier.height(16.dp))
	BirdSettings(settings = settings, defaults = defaults, onSave = onSave)

	Spacer(modifier = Modifier.height(16.dp))

	ToggleSetting(
		label = stringResource(R.string.label_butterflies),
		subtitle = stringResource(R.string.subtitle_butterflies),
		checked = settings.butterfliesEnabled,
		onToggle = { onSave(settings.copy(butterfliesEnabled = it)) }
	)

	if (settings.backdropScene == BackdropScene.LONE_TREE || (settings.grassEnabled && settings.grassFlowersEnabled)) {
		Spacer(modifier = Modifier.height(16.dp))
		ToggleSetting(
			label = stringResource(R.string.label_bees),
			subtitle = stringResource(R.string.subtitle_bees),
			checked = settings.beesEnabled,
			onToggle = { onSave(settings.copy(beesEnabled = it)) }
		)
	}

	Spacer(modifier = Modifier.height(16.dp))

	ToggleSetting(
		label = stringResource(R.string.label_fireflies),
		subtitle = stringResource(R.string.subtitle_fireflies),
		checked = settings.firefliesEnabled,
		onToggle = { onSave(settings.copy(firefliesEnabled = it)) }
	)

	Spacer(modifier = Modifier.height(16.dp))

	ToggleSetting(
		label = stringResource(R.string.label_hot_air_balloons),
		subtitle = stringResource(R.string.subtitle_hot_air_balloons),
		checked = settings.hotAirBalloonsEnabled,
		onToggle = { onSave(settings.copy(hotAirBalloonsEnabled = it)) }
	)

	Spacer(modifier = Modifier.height(16.dp))

	ToggleSetting(
		label = stringResource(R.string.label_pollen),
		subtitle = stringResource(R.string.subtitle_pollen),
		checked = settings.pollenEnabled,
		onToggle = { onSave(settings.copy(pollenEnabled = it)) }
	)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContrailStylePicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	val label = stringResource(R.string.label_contrail_style)
	val currentStyle = formatContrailStyle(settings.contrailStyle)

	ResettableSectionLabel(
		text = label,
		isDefault = settings.contrailStyle == defaults.contrailStyle,
		onReset = { onSave(settings.copy(contrailStyle = defaults.contrailStyle)) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
		OutlinedTextField(
			value = currentStyle,
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
				.clearAndSetSemantics {
					contentDescription = label
					stateDescription = currentStyle
				}
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			ContrailStyle.entries.forEach { style ->
				DropdownMenuItem(
					text = { Text(formatContrailStyle(style)) },
					onClick = {
						if (style != settings.contrailStyle) {
							onSave(settings.copy(contrailStyle = style))
						}

						expanded = false
					}
				)
			}
		}
	}

	HintText(stringResource(R.string.hint_contrail_style))
}

@Composable
private fun formatContrailStyle(style: ContrailStyle) = when (style) {
	ContrailStyle.CLASSIC -> stringResource(R.string.contrail_style_classic)
	ContrailStyle.TRAILS_ONLY -> stringResource(R.string.contrail_style_trails_only)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkyColorPicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	var editorOpen by rememberSaveable { mutableStateOf(false) }

	ResettableSectionLabel(
		text = stringResource(R.string.section_sky_palette),
		isDefault = settings.skyColorPreset == defaults.skyColorPreset,
		onReset = { onSave(settings.copy(skyColorPreset = defaults.skyColorPreset)) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
		OutlinedTextField(
			value = formatSkyColor(settings.skyColorPreset),
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			SkyColorPreset.entries.forEach { preset ->
				DropdownMenuItem(
					text = { Text(formatSkyColor(preset)) },
					onClick = {
						if (preset != settings.skyColorPreset) {
							onSave(settings.copy(skyColorPreset = preset))
						}

						expanded = false
					}
				)
			}
		}
	}

	if (settings.skyColorPreset == SkyColorPreset.CUSTOM) {
		Spacer(modifier = Modifier.height(8.dp))

		OutlinedButton(
			onClick = { editorOpen = true },
			modifier = Modifier.fillMaxWidth()
		) {
			Text(stringResource(R.string.edit_custom_sky_gradient))
		}
	}

	if (editorOpen) {
		CustomSkyGradientEditor(
			initialGradient = settings.customSkyGradient,
			defaultGradient = defaults.customSkyGradient,
			onApply = { gradient ->
				onSave(
					settings.copy(
						customSkyGradient = gradient.normalized(),
						skyColorPreset = SkyColorPreset.CUSTOM
					)
				)

				editorOpen = false
			},
			onCancel = { editorOpen = false }
		)
	}
}

@Composable
internal fun CloudAppearanceSection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	CloudSizeSlider(
		value = settings.cloudSizeScale,
		defaultValue = defaults.cloudSizeScale,
		onCommit = { onSave(settings.copy(cloudSizeScale = it)) }
	)

	PercentageSlider(
		label = R.string.section_cloud_count,
		value = settings.cloudCountScale,
		defaultValue = defaults.cloudCountScale,
		valueRange = CLOUD_COUNT_SCALE_RANGE,
		lowLabel = R.string.cloud_count_fewer,
		highLabel = R.string.cloud_count_more,
		onCommit = { onSave(settings.copy(cloudCountScale = it)) }
	)

	HintText(stringResource(R.string.hint_cloud_composition))

	Spacer(modifier = Modifier.height(12.dp))

	IntensitySlider(
		label = stringResource(R.string.section_cloud_opacity),
		value = settings.cloudIntensityScale,
		defaultValue = defaults.cloudIntensityScale,
		onCommit = { onSave(settings.copy(cloudIntensityScale = it)) }
	)

	PercentageSlider(
		label = R.string.section_cloud_contrast,
		value = settings.cloudContrastScale,
		defaultValue = defaults.cloudContrastScale,
		valueRange = CLOUD_CONTRAST_SCALE_RANGE,
		lowLabel = R.string.cloud_contrast_softer,
		highLabel = R.string.cloud_contrast_stronger,
		onCommit = { onSave(settings.copy(cloudContrastScale = it)) }
	)

	HintText(stringResource(R.string.hint_cloud_contrast))
}

@Composable
internal fun PercentageSlider(label: Int, value: Float, defaultValue: Float, valueRange: ClosedFloatingPointRange<Float>, lowLabel: Int, highLabel: Int, snapToWholePercent: Boolean = false, onCommit: (Float) -> Unit) {
	var position by remember(value) { mutableFloatStateOf(value) }

	val labelText = stringResource(label, (position * 100f).roundToInt())

	ResettableSectionLabel(
		text = labelText,
		isDefault = position == defaultValue,
		onReset = {
			position = defaultValue
			onCommit(defaultValue)
		}
	)

	Slider(
		state = rememberControlledSliderState(position, valueRange),
		onValueChange = { position = it },
		onValueChangeFinished = {
			if (snapToWholePercent) {
				position = (position * 100f).roundToInt() / 100f
			}

			onCommit(position)
		}
	)

	Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
		HintText(stringResource(lowLabel))
		HintText(stringResource(highLabel))
	}
}

/**
 * A labeled multiplier slider that shows the current percentage above qualitative endpoints.
 * The drag position is local state and only commits on release: a DataStore write per pixel would hammer the settings file and restart the scene mid-gesture.
 */
@Composable
private fun IntensitySlider(label: String, value: Float, defaultValue: Float, onCommit: (Float) -> Unit) {
	var position by remember(value) { mutableFloatStateOf(value) }

	val labelText = stringResource(R.string.setting_with_percentage, label, (position * 100f).roundToInt())

	ResettableSectionLabel(
		text = labelText,
		isDefault = position == defaultValue,
		onReset = {
			position = defaultValue
			onCommit(defaultValue)
		}
	)

	Slider(
		state = rememberControlledSliderState(position, INTENSITY_SCALE_RANGE),
		onValueChange = { position = it },
		onValueChangeFinished = { onCommit(position) }
	)

	Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
		HintText(stringResource(R.string.intensity_subtle))
		HintText(stringResource(R.string.intensity_intense))
	}
}

@Composable
internal fun SunEffectsSection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit, onSunriseOffset: (Int) -> Unit, onSunsetOffset: (Int) -> Unit) {
	SectionLabel(stringResource(R.string.section_sun_effects))

	ToggleSetting(
		label = stringResource(R.string.label_show_sun),
		subtitle = stringResource(R.string.subtitle_show_sun),
		checked = settings.sunVisible,
		onToggle = { onSave(settings.copy(sunVisible = it)) }
	)

	ToggleSetting(
		label = stringResource(R.string.label_show_moon),
		subtitle = stringResource(R.string.subtitle_show_moon),
		checked = settings.moonVisible,
		onToggle = { onSave(settings.copy(moonVisible = it)) }
	)

	Spacer(modifier = Modifier.height(12.dp))
	CelestialPathPicker(settings = settings, defaults = defaults, onSave = onSave)
	if (settings.moonVisible && settings.celestialPath == CelestialPath.TOP_EDGE_ARC) {
		Spacer(modifier = Modifier.height(12.dp))

		ToggleSetting(
			label = stringResource(R.string.label_moon_top_edge_arc),
			subtitle = stringResource(R.string.subtitle_moon_top_edge_arc),
			checked = settings.moonTopEdgeArc,
			onToggle = { onSave(settings.copy(moonTopEdgeArc = it)) }
		)
	}

	Spacer(modifier = Modifier.height(12.dp))
	SolarOffsetSlider(R.string.label_sunrise_offset, settings.sunriseOffsetMinutes, onSunriseOffset)
	SolarOffsetSlider(R.string.label_sunset_offset, settings.sunsetOffsetMinutes, onSunsetOffset)
	HintText(stringResource(R.string.hint_solar_offsets))

	AnimatedVisibility(visible = settings.moonVisible) {
		Column {
			Spacer(modifier = Modifier.height(12.dp))
			MoonSizeSlider(settings = settings, defaults = defaults, onSave = onSave)
			Spacer(modifier = Modifier.height(12.dp))
			MoonOpacitySlider(settings = settings, defaults = defaults, onSave = onSave)
		}
	}

	AnimatedVisibility(visible = settings.sunVisible) {
		Column {
			val edgeRays = settings.sunStyle == SunStyle.EDGE_RAYS

			Spacer(modifier = Modifier.height(12.dp))
			SunStylePicker(settings = settings, defaults = defaults, onSave = onSave)
			if (!edgeRays) {
				Spacer(modifier = Modifier.height(12.dp))
				SunbeamsPicker(settings = settings, defaults = defaults, onSave = onSave)
			}

			Spacer(modifier = Modifier.height(12.dp))
			SunSizeSlider(settings = settings, defaults = defaults, onSave = onSave)
			Spacer(modifier = Modifier.height(12.dp))
			SunOpacitySlider(settings = settings, defaults = defaults, onSave = onSave)
			if (!edgeRays && settings.celestialPath == CelestialPath.FIXED) {
				Spacer(modifier = Modifier.height(12.dp))
				SunHorizontalPositionSlider(settings = settings, defaults = defaults, onSave = onSave)
			}

			if (!edgeRays && settings.celestialPath != CelestialPath.TOP_EDGE_ARC) {
				Spacer(modifier = Modifier.height(12.dp))
				SunHeightSlider(settings = settings, defaults = defaults, onSave = onSave)
			}

			Spacer(modifier = Modifier.height(12.dp))
			SunColorPicker(settings = settings, defaults = defaults, onSave = onSave)
			if (!edgeRays) {
				Spacer(modifier = Modifier.height(12.dp))

				ToggleSetting(
					label = stringResource(R.string.label_lens_flare),
					subtitle = stringResource(if (settings.sunStyle == SunStyle.SOFT_GLOW || settings.sunStyle == SunStyle.BLINDING_GLARE) { R.string.subtitle_soft_glow_flare } else { R.string.subtitle_lens_flare }),
					checked = settings.lensFlareEnabled,
					onToggle = { onSave(settings.copy(lensFlareEnabled = it)) }
				)

				AnimatedVisibility(visible = settings.lensFlareEnabled) {
					Column {
						Spacer(modifier = Modifier.height(12.dp))

						PercentageSlider(
							label = R.string.label_rainbow_size,
							value = settings.rainbowSizeScale,
							defaultValue = defaults.rainbowSizeScale,
							valueRange = RAINBOW_SIZE_SCALE_RANGE,
							lowLabel = R.string.sun_size_small,
							highLabel = R.string.sun_size_large,
							onCommit = { onSave(settings.copy(rainbowSizeScale = it)) }
						)
					}
				}

				LensFlareMotionToggle(settings, onSave)
			}
		}
	}
}

@Composable
private fun LensFlareMotionToggle(settings: AppSettings, onSave: (AppSettings) -> Unit) {
	val context = LocalContext.current
	val motionSupported = remember(context) { lensFlareMotionSupported(context) }
	val subtitle = if (motionSupported) {
		stringResource(R.string.subtitle_lens_flare_motion)
	} else {
		stringResource(R.string.subtitle_lens_flare_motion_unsupported)
	}

	ToggleSetting(
		label = stringResource(R.string.label_lens_flare_motion),
		subtitle = subtitle,
		checked = settings.lensFlareMotionEnabled,
		onToggle = { onSave(settings.copy(lensFlareMotionEnabled = it)) },
		enabled = motionSupported && settings.lensFlareEnabled
	)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CelestialPathPicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	fun label(path: CelestialPath) = when (path) {
		CelestialPath.FIXED -> R.string.celestial_path_fixed
		CelestialPath.ARC -> R.string.celestial_path_arc
		CelestialPath.TOP_EDGE_ARC -> R.string.celestial_path_top_edge_arc
	}

	ResettableSectionLabel(
		text = stringResource(R.string.label_celestial_path),
		isDefault = settings.celestialPath == defaults.celestialPath,
		onReset = { onSave(settings.copy(celestialPath = defaults.celestialPath)) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
		OutlinedTextField(
			value = stringResource(label(settings.celestialPath)),
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			CelestialPath.entries.forEach { path ->
				DropdownMenuItem(
					text = { Text(stringResource(label(path))) },
					onClick = {
						if (path != settings.celestialPath) {
							onSave(settings.copy(celestialPath = path))
						}

						expanded = false
					}
				)
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SunStylePicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	ResettableSectionLabel(
		text = stringResource(R.string.label_sun_style),
		isDefault = settings.sunStyle == defaults.sunStyle,
		onReset = { onSave(settings.copy(sunStyle = defaults.sunStyle)) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
		OutlinedTextField(
			value = formatSunStyle(settings.sunStyle),
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			SunStyle.entries.forEach { style ->
				DropdownMenuItem(
					text = { Text(formatSunStyle(style)) },
					onClick = {
						if (style != settings.sunStyle) {
							onSave(settings.copy(sunStyle = style))
						}

						expanded = false
					}
				)
			}
		}
	}

	when (settings.sunStyle) {
		SunStyle.RADIANT -> HintText(stringResource(R.string.hint_radiant_sun))
		SunStyle.EDGE_RAYS -> HintText(stringResource(R.string.hint_edge_rays))
		else -> Unit
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SunbeamsPicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	ResettableSectionLabel(
		text = stringResource(R.string.label_sunbeams),
		isDefault = settings.sunbeamMode == defaults.sunbeamMode,
		onReset = { onSave(settings.copy(sunbeamMode = defaults.sunbeamMode)) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
		OutlinedTextField(
			value = formatSunbeamMode(settings.sunbeamMode),
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			SunbeamMode.entries.forEach { mode ->
				DropdownMenuItem(
					text = { Text(formatSunbeamMode(mode)) },
					onClick = {
						if (mode != settings.sunbeamMode) {
							onSave(settings.copy(sunbeamMode = mode))
						}

						expanded = false
					}
				)
			}
		}
	}
}

private val solarOffsetRange = -SOLAR_OFFSET_LIMIT_MINUTES.toFloat()..SOLAR_OFFSET_LIMIT_MINUTES.toFloat()
private const val SOLAR_OFFSET_STEPS = 2 * SOLAR_OFFSET_LIMIT_MINUTES / SOLAR_OFFSET_STEP_MINUTES - 1

@Composable
private fun SolarOffsetSlider(label: Int, minutes: Int, onCommit: (Int) -> Unit) {
	var position by remember(minutes) { mutableIntStateOf(minutes) }

	val adjustment = when {
		position < 0 -> stringResource(R.string.solar_time_earlier, abs(position))
		position > 0 -> stringResource(R.string.solar_time_later, position)
		else -> stringResource(R.string.solar_time_automatic)
	}

	val labelText = stringResource(label, adjustment)
	ResettableSectionLabel(
		text = labelText,
		isDefault = position == 0,
		onReset = {
			position = 0
			onCommit(0)
		}
	)

	Slider(
		state = rememberControlledSliderState(position.toFloat(), solarOffsetRange, SOLAR_OFFSET_STEPS),
		modifier = Modifier.semantics { stateDescription = labelText },
		onValueChange = { position = normalizeSolarOffsetMinutes(it.roundToInt()) },
		onValueChangeFinished = { onCommit(position) }
	)

	Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
		HintText(stringResource(R.string.solar_time_earlier, SOLAR_OFFSET_LIMIT_MINUTES))
		HintText(stringResource(R.string.solar_time_later, SOLAR_OFFSET_LIMIT_MINUTES))
	}
}

@Composable
private fun SunSizeSlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) = PercentageSlider(
	label = R.string.label_sun_size,
	value = settings.sunSizeScale,
	defaultValue = defaults.sunSizeScale,
	valueRange = SUN_SIZE_SCALE_RANGE,
	lowLabel = R.string.sun_size_small,
	highLabel = R.string.sun_size_large,
	onCommit = { onSave(settings.copy(sunSizeScale = it)) }
)

@Composable
private fun SunOpacitySlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) = PercentageSlider(
	label = R.string.label_sun_opacity,
	value = settings.sunOpacity,
	defaultValue = defaults.sunOpacity,
	valueRange = SUN_OPACITY_RANGE,
	lowLabel = R.string.sun_opacity_transparent,
	highLabel = R.string.sun_opacity_opaque,
	onCommit = { onSave(settings.copy(sunOpacity = it)) }
)

@Composable
private fun SunHorizontalPositionSlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) = PercentageSlider(
	label = R.string.label_sun_horizontal_position,
	value = settings.sunHorizontalPosition,
	defaultValue = defaults.sunHorizontalPosition,
	valueRange = SUN_HORIZONTAL_POSITION_RANGE,
	lowLabel = R.string.sun_horizontal_position_left,
	highLabel = R.string.sun_horizontal_position_right,
	onCommit = { onSave(settings.copy(sunHorizontalPosition = it)) }
)

private val sunHeightRange = -SUN_VERTICAL_OFFSET_RANGE.endInclusive..-SUN_VERTICAL_OFFSET_RANGE.start

@Composable
private fun SunHeightSlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) = PercentageSlider(
	label = R.string.label_sun_height,
	value = -settings.sunVerticalOffset,
	defaultValue = -defaults.sunVerticalOffset,
	valueRange = sunHeightRange,
	lowLabel = R.string.sun_vertical_offset_down,
	highLabel = R.string.sun_vertical_offset_up,
	onCommit = { onSave(settings.copy(sunVerticalOffset = -it)) }
)

@Composable
private fun MoonSizeSlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) = PercentageSlider(
	label = R.string.label_moon_size,
	value = settings.moonSizeScale,
	defaultValue = defaults.moonSizeScale,
	valueRange = MOON_SIZE_SCALE_RANGE,
	lowLabel = R.string.sun_size_small,
	highLabel = R.string.sun_size_large,
	onCommit = { onSave(settings.copy(moonSizeScale = it)) }
)

@Composable
private fun MoonOpacitySlider(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) = PercentageSlider(
	label = R.string.label_moon_opacity,
	value = settings.moonOpacity,
	defaultValue = defaults.moonOpacity,
	valueRange = MOON_OPACITY_RANGE,
	lowLabel = R.string.moon_opacity_transparent,
	highLabel = R.string.moon_opacity_opaque,
	onCommit = { onSave(settings.copy(moonOpacity = it)) }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SunColorPicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	ResettableSectionLabel(
		text = stringResource(R.string.label_sun_color),
		isDefault = settings.sunColorPreset == defaults.sunColorPreset,
		onReset = { onSave(settings.copy(sunColorPreset = defaults.sunColorPreset)) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
		OutlinedTextField(
			value = formatSunColor(settings.sunColorPreset),
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			SunColorPreset.entries.forEach { preset ->
				DropdownMenuItem(
					text = { Text(formatSunColor(preset)) },
					onClick = {
						if (preset != settings.sunColorPreset) {
							onSave(settings.copy(sunColorPreset = preset))
						}

						expanded = false
					}
				)
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackdropSection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	var classicsExpanded by remember { mutableStateOf(false) }

	ResettableSectionLabel(
		text = stringResource(R.string.section_backdrop),
		isDefault = settings.backdropScene == defaults.backdropScene,
		onReset = { onSave(settings.copy(backdropScene = defaults.backdropScene)) }
	)

	ExposedDropdownMenuBox(
		expanded = expanded,
		onExpandedChange = { opening ->
			if (opening) {
				classicsExpanded = settings.backdropScene.drawsScenery
			}

			expanded = opening
		}
	) {
		OutlinedTextField(
			value = formatBackdrop(settings.backdropScene),
			onValueChange = {},
			readOnly = true,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			val selectScene: (BackdropScene) -> Unit = { scene ->
				if (scene != settings.backdropScene) {
					onSave(settings.copy(backdropScene = scene))
				}

				expanded = false
			}

			featuredBackdropScenes.forEach { scene ->
				BackdropMenuItem(scene, settings.backdropScene, selectScene)
			}

			val groupState = stringResource(if (classicsExpanded) { R.string.group_expanded } else { R.string.group_collapsed })
			DropdownMenuItem(
				text = { Text(stringResource(R.string.backdrop_classic_scenes)) },
				onClick = { classicsExpanded = !classicsExpanded },
				modifier = Modifier.semantics { stateDescription = groupState },
				trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = classicsExpanded) }
			)

			if (classicsExpanded) {
				classicBackdropScenes.forEach { scene ->
					BackdropMenuItem(scene, settings.backdropScene, selectScene)
				}
			}
		}
	}
}

@Composable
private fun BackdropMenuItem(scene: BackdropScene, currentScene: BackdropScene, onSelect: (BackdropScene) -> Unit) {
	val isSelected = scene == currentScene
	DropdownMenuItem(
		text = { Text(formatBackdrop(scene), Modifier.padding(start = if (scene.drawsScenery) { 16.dp } else { 0.dp })) },
		onClick = { onSelect(scene) },
		modifier = Modifier.semantics { selected = isSelected },
		trailingIcon = {
			if (isSelected) {
				Icon(Icons.Filled.Check, contentDescription = null)
			}
		}
	)
}

/**
 * The four photo slots, shown only while [BackdropScene.PHOTO] is the chosen backdrop.
 * [buckets] comes straight from the repository rather than from anything this screen remembers, so a row can only claim a photo the store actually holds.
 * [thumbnails] carries downsampled preview bitmaps for each filled slot, decoded off the main thread.
 */
@Composable
internal fun PhotoBackgroundSection(
	buckets: Set<PhotoBucket>,
	thumbnails: Map<PhotoBucket, Bitmap>,
	importFailed: Boolean,
	onChoose: (PhotoBucket, Uri) -> Unit,
	onClear: (PhotoBucket) -> Unit,
	onDismissFailure: () -> Unit
) {
	DisposableEffect(Unit) {
		onDispose(onDismissFailure)
	}

	SectionLabel(stringResource(R.string.section_photo_backgrounds))

	PhotoBucket.entries.forEach { bucket ->
		PhotoBucketRow(
			bucket = bucket,
			isSet = bucket in buckets,
			thumbnail = thumbnails[bucket],
			onChoose = { onChoose(bucket, it) },
			onClear = { onClear(bucket) }
		)
	}

	if (importFailed) {
		ErrorText(stringResource(R.string.photo_import_failed))
	}

	HintText(stringResource(R.string.hint_photo_backgrounds))

	if (PhotoBucket.DAY !in buckets && PhotoBucket.NIGHT !in buckets) {
		HintText(stringResource(R.string.hint_photo_incomplete))
	}
}

@Composable
private fun PhotoBucketRow(bucket: PhotoBucket, isSet: Boolean, thumbnail: Bitmap?, onChoose: (Uri) -> Unit, onClear: () -> Unit) {
	val contract = remember { ChoosableGetContent() }

	val picker = rememberLauncherForActivityResult(contract) { picked ->
		if (picked != null) {
			onChoose(picked)
		}
	}

	Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		PhotoBucketPreview(thumbnail)

		Spacer(modifier = Modifier.width(16.dp))

		Column(modifier = Modifier.weight(1f)) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(formatPhotoBucket(bucket))

				if (bucket.parent != null) {
					Spacer(modifier = Modifier.width(8.dp))

					Text(stringResource(R.string.photo_optional), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}

			Text(formatPhotoState(isSet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}

		TextButton(onClick = { picker.launch("image/*") }) {
			Text(formatPhotoAction(isSet))
		}

		if (isSet) {
			val clearDescription = "${formatPhotoBucket(bucket)}, ${stringResource(R.string.photo_clear)}"

			IconButton(onClick = onClear) {
				Icon(Icons.Filled.Clear, contentDescription = clearDescription)
			}
		}
	}
}

@Composable
private fun PhotoBucketPreview(thumbnail: Bitmap?) = if (thumbnail != null) {
	Image(
		bitmap = thumbnail.asImageBitmap(),
		contentDescription = null,
		contentScale = ContentScale.Crop,
		modifier = Modifier
			.size(48.dp)
			.clip(MaterialTheme.shapes.small)
	)
} else {
	Box(
		modifier = Modifier
			.size(48.dp)
			.clip(MaterialTheme.shapes.small)
			.background(MaterialTheme.colorScheme.surfaceVariant),
		contentAlignment = Alignment.Center
	) {
		Icon(
			imageVector = Icons.Outlined.Image,
			contentDescription = null,
			tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
			modifier = Modifier.size(24.dp)
		)
	}
}

@Composable
internal fun VegetationSection(
	settings: AppSettings,
	defaults: AppSettings,
	onSave: (AppSettings) -> Unit,
	onGrassHeight: (Float) -> Unit,
	onGrassDensity: (Float) -> Unit,
	onGrassMovement: (Float) -> Unit
) {
	val ownsTrees = settings.backdropScene.ownsTrees
	val subtitle = when (settings.backdropScene) {
		BackdropScene.TREESCAPE -> R.string.subtitle_trees_treescape
		BackdropScene.MISTY_FOREST -> R.string.subtitle_trees_misty_forest
		BackdropScene.LONE_TREE -> R.string.subtitle_trees_lone_tree
		else -> R.string.subtitle_trees
	}

	ToggleSetting(
		label = stringResource(R.string.label_trees),
		subtitle = stringResource(subtitle),
		checked = settings.treesEnabled && !ownsTrees,
		onToggle = { onSave(settings.copy(treesEnabled = it)) },
		enabled = !ownsTrees
	)

	AnimatedVisibility(visible = settings.treesEnabled) {
		Column {
			Spacer(modifier = Modifier.height(16.dp))
			TreeStylePicker(settings = settings, defaults = defaults, onSave = onSave, enabled = !ownsTrees)
		}
	}

	Spacer(modifier = Modifier.height(24.dp))
	ToggleSetting(
		label = stringResource(R.string.label_grass),
		subtitle = stringResource(R.string.subtitle_grass),
		checked = settings.grassEnabled,
		onToggle = { onSave(settings.copy(grassEnabled = it)) }
	)

	AnimatedVisibility(visible = settings.grassEnabled) {
		Column {
			Spacer(modifier = Modifier.height(16.dp))
			PercentageSlider(
				label = R.string.label_grass_height,
				value = settings.grassHeightScale,
				defaultValue = defaults.grassHeightScale,
				valueRange = GRASS_HEIGHT_SCALE_RANGE,
				lowLabel = R.string.grass_shorter,
				highLabel = R.string.grass_taller,
				onCommit = onGrassHeight
			)

			Spacer(modifier = Modifier.height(16.dp))
			PercentageSlider(
				label = R.string.label_grass_density,
				value = settings.grassDensityScale,
				defaultValue = defaults.grassDensityScale,
				valueRange = GRASS_DENSITY_SCALE_RANGE,
				lowLabel = R.string.grass_sparser,
				highLabel = R.string.grass_denser,
				onCommit = onGrassDensity
			)

			Spacer(modifier = Modifier.height(16.dp))
			PercentageSlider(
				label = R.string.label_grass_movement,
				value = settings.grassMovementScale,
				defaultValue = defaults.grassMovementScale,
				valueRange = GRASS_MOVEMENT_SCALE_RANGE,
				lowLabel = R.string.grass_still,
				highLabel = R.string.grass_full_movement,
				snapToWholePercent = true,
				onCommit = onGrassMovement
			)

			Spacer(modifier = Modifier.height(16.dp))
			ToggleSetting(
				label = stringResource(R.string.label_golden_undergrass),
				subtitle = stringResource(R.string.subtitle_golden_undergrass),
				checked = settings.goldenUndergrassEnabled,
				onToggle = { onSave(settings.copy(goldenUndergrassEnabled = it)) }
			)

			Spacer(modifier = Modifier.height(16.dp))
			ToggleSetting(
				label = stringResource(R.string.label_grass_flowers),
				subtitle = stringResource(R.string.subtitle_grass_flowers),
				checked = settings.grassFlowersEnabled,
				onToggle = { onSave(settings.copy(grassFlowersEnabled = it)) }
			)
		}
	}

	AnimatedVisibility(visible = settings.treesEnabled || settings.backdropScene.hasSeasons || settings.grassEnabled || settings.butterfliesEnabled || settings.firefliesEnabled) {
		Column {
			Spacer(modifier = Modifier.height(24.dp))
			SeasonPicker(settings.treeSeason, defaults.treeSeason) { onSave(settings.copy(treeSeason = it)) }

			val seasonHint = when (settings.backdropScene) {
				BackdropScene.LONE_TREE -> R.string.hint_lone_tree_season
				BackdropScene.TREESCAPE -> R.string.hint_treescape_season
				BackdropScene.MISTY_FOREST -> R.string.hint_misty_forest_season
				BackdropScene.VILLAGE -> R.string.hint_village_season
				else -> null
			}

			if (seasonHint != null) {
				HintText(stringResource(seasonHint))
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TreeStylePicker(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit, enabled: Boolean) {
	var expanded by remember { mutableStateOf(false) }

	val menuExpanded = expanded && enabled

	ResettableSectionLabel(
		text = stringResource(R.string.section_tree_style),
		isDefault = !enabled || settings.treeStyle == defaults.treeStyle,
		onReset = { onSave(settings.copy(treeStyle = defaults.treeStyle)) }
	)

	ExposedDropdownMenuBox(expanded = menuExpanded, onExpandedChange = { expanded = it && enabled }) {
		OutlinedTextField(
			value = formatTreeStyle(settings.treeStyle),
			onValueChange = {},
			readOnly = true,
			enabled = enabled,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = menuExpanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled)
		)

		ExposedDropdownMenu(expanded = menuExpanded, onDismissRequest = { expanded = false }) {
			TreeStyle.entries.forEach { style ->
				DropdownMenuItem(
					text = { Text(formatTreeStyle(style)) },
					onClick = {
						if (style != settings.treeStyle) {
							onSave(settings.copy(treeStyle = style))
						}

						expanded = false
					}
				)
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeasonPicker(selected: TreeSeason, defaultSeason: TreeSeason, enabled: Boolean = true, onSelect: (TreeSeason) -> Unit) {
	var expanded by remember { mutableStateOf(false) }

	ResettableSectionLabel(
		text = stringResource(R.string.section_tree_season),
		isDefault = !enabled || selected == defaultSeason,
		onReset = { onSelect(defaultSeason) }
	)

	ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it && enabled }) {
		OutlinedTextField(
			value = formatTreeSeason(selected),
			onValueChange = {},
			readOnly = true,
			enabled = enabled,
			trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
			modifier = Modifier
				.fillMaxWidth()
				.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled)
		)

		ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
			TreeSeason.entries.forEach { season ->
				DropdownMenuItem(
					text = { Text(formatTreeSeason(season)) },
					onClick = {
						if (season != selected) {
							onSelect(season)
						}

						expanded = false
					}
				)
			}
		}
	}
}

@Composable
internal fun ReadabilitySection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	PercentageSlider(
		label = R.string.section_wallpaper_dimming,
		value = settings.wallpaperDimmingStrength,
		defaultValue = defaults.wallpaperDimmingStrength,
		valueRange = READABILITY_STRENGTH_RANGE,
		lowLabel = R.string.readability_off,
		highLabel = R.string.readability_stronger,
		onCommit = { onSave(settings.copy(wallpaperDimmingStrength = it)) }
	)

	HintText(stringResource(R.string.hint_wallpaper_dimming))
	Spacer(modifier = Modifier.height(24.dp))

	PercentageSlider(
		label = R.string.section_status_bar_shade,
		value = settings.statusBarShadeStrength,
		defaultValue = defaults.statusBarShadeStrength,
		valueRange = READABILITY_STRENGTH_RANGE,
		lowLabel = R.string.readability_off,
		highLabel = R.string.readability_stronger,
		onCommit = { onSave(settings.copy(statusBarShadeStrength = it)) }
	)

	HintText(stringResource(R.string.hint_status_bar_shade))
	Spacer(modifier = Modifier.height(16.dp))
	HintText(stringResource(R.string.hint_readability_surfaces))
}

@Composable
internal fun LabelsSection(settings: AppSettings, defaults: AppSettings, onSave: (AppSettings) -> Unit) {
	SectionLabel(stringResource(R.string.section_labels))

	ToggleSetting(
		label = stringResource(R.string.label_show_weather),
		subtitle = stringResource(R.string.subtitle_show_weather),
		checked = settings.showWeatherLabel,
		onToggle = { onSave(settings.copy(showWeatherLabel = it)) }
	)

	AnimatedVisibility(visible = settings.showWeatherLabel) {
		Column {
			Spacer(modifier = Modifier.height(8.dp))

			ResettableSectionLabel(
				text = stringResource(R.string.section_temperature_unit),
				isDefault = settings.temperatureUnit == defaults.temperatureUnit,
				onReset = { onSave(settings.copy(temperatureUnit = defaults.temperatureUnit)) }
			)

			SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
				TemperatureUnit.entries.forEachIndexed { index, unit ->
					SegmentedButton(
						selected = settings.temperatureUnit == unit,
						onClick = {
							if (unit != settings.temperatureUnit) {
								onSave(settings.copy(temperatureUnit = unit))
							}
						},
						shape = SegmentedButtonDefaults.itemShape(index = index, count = TemperatureUnit.entries.size)
					) {
						Text(formatUnit(unit))
					}
				}
			}

			Spacer(modifier = Modifier.height(4.dp))
		}
	}

	ToggleSetting(
		label = stringResource(R.string.label_show_location),
		subtitle = stringResource(R.string.subtitle_show_location),
		checked = settings.showLocationLabel,
		onToggle = { onSave(settings.copy(showLocationLabel = it)) }
	)

	AnimatedVisibility(visible = settings.showWeatherLabel || settings.showLocationLabel) {
		Column {
			Spacer(modifier = Modifier.height(12.dp))

			PercentageSlider(
				label = R.string.label_vertical_position,
				value = settings.labelVerticalPosition,
				defaultValue = defaults.labelVerticalPosition,
				valueRange = LABEL_VERTICAL_POSITION_RANGE,
				lowLabel = R.string.label_vertical_position_top,
				highLabel = R.string.label_vertical_position_bottom,
				onCommit = { onSave(settings.copy(labelVerticalPosition = it)) }
			)
		}
	}
}

@Composable
internal fun formatSkyColor(preset: SkyColorPreset) = when (preset) {
	SkyColorPreset.NATURAL -> stringResource(R.string.sky_color_natural)
	SkyColorPreset.WARM -> stringResource(R.string.sky_color_warm)
	SkyColorPreset.PASTEL -> stringResource(R.string.sky_color_pastel)
	SkyColorPreset.CYBERPUNK -> stringResource(R.string.sky_color_cyberpunk)
	SkyColorPreset.CLEAR_BLUE -> stringResource(R.string.sky_color_clear_blue)
	SkyColorPreset.SUNLIT_BLUE -> stringResource(R.string.sky_color_sunlit_blue)
	SkyColorPreset.CUSTOM -> stringResource(R.string.sky_color_custom)
}

@Composable
internal fun formatSunStyle(style: SunStyle) = when (style) {
	SunStyle.CLASSIC -> stringResource(R.string.sun_style_classic)
	SunStyle.RADIANT -> stringResource(R.string.sun_style_radiant)
	SunStyle.STARBURST -> stringResource(R.string.sun_style_starburst)
	SunStyle.EDGE_RAYS -> stringResource(R.string.sun_style_edge_rays)
	SunStyle.SOFT_GLOW -> stringResource(R.string.sun_style_soft_glow)
	SunStyle.BLINDING_GLARE -> stringResource(R.string.sun_style_blinding_glare)
}

@Composable
internal fun formatTreeSeason(season: TreeSeason) = when (season) {
	TreeSeason.AUTO -> stringResource(R.string.tree_season_auto)
	TreeSeason.SPRING -> stringResource(R.string.tree_season_spring)
	TreeSeason.SUMMER -> stringResource(R.string.tree_season_summer)
	TreeSeason.AUTUMN -> stringResource(R.string.tree_season_autumn)
	TreeSeason.WINTER -> stringResource(R.string.tree_season_winter)
}

@Composable
internal fun formatTreeStyle(style: TreeStyle) = when (style) {
	TreeStyle.EVERGREEN -> stringResource(R.string.tree_style_evergreen)
	TreeStyle.BROADLEAF -> stringResource(R.string.tree_style_broadleaf)
}

@Composable
internal fun formatSunbeamMode(mode: SunbeamMode) = when (mode) {
	SunbeamMode.OFF -> stringResource(R.string.sunbeams_off)
	SunbeamMode.THROUGH_CLOUDS -> stringResource(R.string.sunbeams_through_clouds)
	SunbeamMode.CLEAR_SKIES_TOO -> stringResource(R.string.sunbeams_clear_skies_too)
}

@Composable
private fun formatSunColor(preset: SunColorPreset) = when (preset) {
	SunColorPreset.NATURAL -> stringResource(R.string.sun_color_natural)
	SunColorPreset.WHITE -> stringResource(R.string.sun_color_white)
	SunColorPreset.GOLDEN -> stringResource(R.string.sun_color_golden)
	SunColorPreset.SOFT_YELLOW -> stringResource(R.string.sun_color_soft_yellow)
	SunColorPreset.ORANGE -> stringResource(R.string.sun_color_orange)
}

private val backdropLabels = mapOf(
	BackdropScene.NONE to R.string.backdrop_none,
	BackdropScene.CLOUD_MOUNTAINS to R.string.backdrop_cloud_mountains,
	BackdropScene.TREESCAPE to R.string.backdrop_treescape,
	BackdropScene.LAKE to R.string.backdrop_lake,
	BackdropScene.ROLLING_HILLS to R.string.backdrop_rolling_hills,
	BackdropScene.LONE_TREE to R.string.backdrop_lone_tree,
	BackdropScene.VILLAGE to R.string.backdrop_village,
	BackdropScene.ALPINE_SUMMIT to R.string.backdrop_alpine_summit,
	BackdropScene.MISTY_FOREST to R.string.backdrop_misty_forest,
	BackdropScene.PHOTO to R.string.backdrop_photo,
	BackdropScene.METROPOLIS to R.string.backdrop_metropolis,
	BackdropScene.BEACH to R.string.backdrop_beach,
	BackdropScene.MOUNTAINS to R.string.backdrop_mountains,
	BackdropScene.COUNTRYSIDE to R.string.backdrop_countryside
)

internal val featuredBackdropScenes = backdropLabels.keys.filterNot { it.drawsScenery }
internal val classicBackdropScenes = backdropLabels.keys.filter { it.drawsScenery }

@Composable
internal fun formatBackdrop(scene: BackdropScene) = stringResource(backdropLabels.getValue(scene))

@Composable
private fun formatPhotoBucket(bucket: PhotoBucket) = when (bucket) {
	PhotoBucket.DAY -> stringResource(R.string.photo_bucket_day)
	PhotoBucket.NIGHT -> stringResource(R.string.photo_bucket_night)
	PhotoBucket.DAWN -> stringResource(R.string.photo_bucket_dawn)
	PhotoBucket.DUSK -> stringResource(R.string.photo_bucket_dusk)
}

@Composable
private fun formatPhotoState(isSet: Boolean) = if (isSet) {
	stringResource(R.string.photo_set)
} else {
	stringResource(R.string.photo_unset)
}

@Composable
private fun formatPhotoAction(isSet: Boolean) = if (isSet) {
	stringResource(R.string.photo_replace)
} else {
	stringResource(R.string.photo_choose)
}

@Composable
internal fun formatUnit(unit: TemperatureUnit) = when (unit) {
	TemperatureUnit.CELSIUS -> stringResource(R.string.unit_celsius)
	TemperatureUnit.FAHRENHEIT -> stringResource(R.string.unit_fahrenheit)
}

private class ChoosableGetContent : ActivityResultContract<String, Uri?>() {
	override fun createIntent(context: Context, input: String): Intent {
		val content = Intent(Intent.ACTION_GET_CONTENT).apply {
			type = input
			addCategory(Intent.CATEGORY_OPENABLE)
		}

		return Intent.createChooser(content, null)
	}

	override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
		if (resultCode != Activity.RESULT_OK || intent == null) {
			return null
		}

		return intent.data ?: intent.clipData?.firstUriOrNull()
	}
}

private fun ClipData.firstUriOrNull(): Uri? = if (itemCount > 0) {
	getItemAt(0).uri
} else {
	null
}
