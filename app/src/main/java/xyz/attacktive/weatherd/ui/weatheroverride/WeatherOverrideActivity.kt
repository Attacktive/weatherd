package xyz.attacktive.weatherd.ui.weatheroverride

import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.TreeSeason
import xyz.attacktive.weatherd.domain.model.overrideClockReading
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis
import xyz.attacktive.weatherd.domain.render.SCENE_PRESETS
import xyz.attacktive.weatherd.domain.repository.SettingsMutation
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.expireWeatherOverride
import xyz.attacktive.weatherd.ui.settings.SeasonPicker
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme

@AndroidEntryPoint
class WeatherOverrideActivity : ComponentActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContent { WeatherOverrideScreen(hiltViewModel(), ::finish) }
	}
}

@Composable
internal fun WeatherOverrideScreen(viewModel: WeatherOverridePickerViewModel, onFinished: () -> Unit) {
	val settings by viewModel.settings.collectAsStateWithLifecycle(initialValue = null)
	val writeState by viewModel.writeState.collectAsStateWithLifecycle()
	LaunchedEffect(writeState) {
		if (writeState == PickerWriteState.Saved) {
			onFinished()
		}
	}

	WeatherdTheme {
		settings?.let { current ->
			WeatherOverridePicker(
				settings = current,
				enabled = writeState == PickerWriteState.Idle,
				onApply = viewModel::apply,
				onExpire = viewModel::expire
			)
		}

		(writeState as? PickerWriteState.Failed)?.let { failed ->
			AlertDialog(
				onDismissRequest = viewModel::dismissFailure,
				text = { Text(stringResource(R.string.weather_override_save_failed)) },
				confirmButton = { TextButton(onClick = { viewModel.apply(failed.mutation) }) { Text(stringResource(R.string.weather_override_retry)) } },
				dismissButton = { TextButton(onClick = viewModel::dismissFailure) { Text(stringResource(R.string.cancel)) } }
			)
		}
	}
}

internal sealed interface PickerWriteState {
	data object Idle : PickerWriteState
	data object Saving : PickerWriteState
	data object Saved : PickerWriteState
	data class Failed(val mutation: SettingsMutation) : PickerWriteState
}

@HiltViewModel
class WeatherOverridePickerViewModel @Inject constructor(private val settingsRepository: SettingsRepository) : ViewModel() {
	val settings = settingsRepository.settings
	private val _writeState = MutableStateFlow<PickerWriteState>(PickerWriteState.Idle)
	internal val writeState = _writeState.asStateFlow()

	fun expire() {
		viewModelScope.launch { settingsRepository.expireWeatherOverride() }
	}

	fun dismissFailure() {
		if (_writeState.value is PickerWriteState.Failed) {
			_writeState.value = PickerWriteState.Idle
		}
	}

	fun apply(mutation: SettingsMutation) {
		if (_writeState.value == PickerWriteState.Saving || _writeState.value == PickerWriteState.Saved) {
			return
		}

		_writeState.value = PickerWriteState.Saving
		viewModelScope.launch {
			_writeState.value = try {
				settingsRepository.update(listOf(mutation))
				if (mutation is SettingsMutation.TreeSeason) {
					PickerWriteState.Idle
				} else {
					PickerWriteState.Saved
				}
			} catch (_: IOException) {
				PickerWriteState.Failed(mutation)
			}
		}
	}
}

@Composable
private fun WeatherOverridePicker(settings: AppSettings, enabled: Boolean, onApply: (SettingsMutation) -> Unit, onExpire: () -> Unit) {
	var duration by rememberSaveable { mutableIntStateOf(60) }

	Scaffold { padding ->
		LazyColumn(
			modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
			verticalArrangement = Arrangement.spacedBy(4.dp)
		) {
			item {
				Text(stringResource(R.string.weather_override_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 16.dp))
				WeatherOverrideStatus(settings, onExpire)

				Button(onClick = { onApply(SettingsMutation.SceneModeSelection(SceneMode.LIVE)) }, enabled = enabled, modifier = Modifier.padding(vertical = 12.dp)) {
					Text(stringResource(R.string.weather_override_return_live))
				}

				SeasonPicker(settings.treeSeason, TreeSeason.AUTO, enabled) { onApply(SettingsMutation.TreeSeason(it)) }
				Text(stringResource(R.string.weather_override_duration), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
			}

			itemsIndexed(listOf(30 to R.string.weather_override_duration_30, 60 to R.string.weather_override_duration_60, 180 to R.string.weather_override_duration_180, 0 to R.string.weather_override_duration_indefinite)) { _, option ->
				Row(
					modifier = Modifier.fillMaxWidth().selectable(selected = duration == option.first, role = Role.RadioButton) { duration = option.first },
					verticalAlignment = Alignment.CenterVertically
				) {
					RadioButton(selected = duration == option.first, onClick = null)
					Text(stringResource(option.second))
				}
			}

			item {
				Text(stringResource(R.string.weather_override_choose_condition), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
			}

			itemsIndexed(SCENE_PRESETS) { index, preset ->
				Text(
					text = stringResource(preset.labelRes),
					modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { onApply(SettingsMutation.SetWeatherOverride(index, duration.takeIf { it != 0 })) }.padding(vertical = 16.dp),
					color = if (enabled) { MaterialTheme.colorScheme.onSurface } else { MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) },
					style = MaterialTheme.typography.bodyLarge
				)
			}
		}
	}
}

@Composable
internal fun WeatherOverrideStatus(settings: AppSettings, onExpire: () -> Unit) {
	val remaining = rememberWeatherOverrideRemaining(settings, onExpire)
	if (settings.sceneMode != SceneMode.WEATHER_OVERRIDE || (remaining != null && remaining <= 0L)) {
		Text(stringResource(if (settings.sceneMode == SceneMode.FULL_SIMULATION) { R.string.scene_mode_simulated } else { R.string.scene_mode_live }))

		return
	}

	val condition = stringResource(SCENE_PRESETS[settings.sceneSimulatorPresetIndex.coerceIn(0, SCENE_PRESETS.lastIndex)].labelRes)
	Text(stringResource(R.string.weather_override_manual_condition, condition))
	if (settings.weatherOverrideTiming == null) {
		Text(stringResource(R.string.weather_override_duration_indefinite))
	} else if (remaining != null) {
		val minutes = ((remaining + 59_999L) / 60_000L).toInt()
		Text(pluralStringResource(R.plurals.weather_override_remaining_minutes, minutes, minutes))
	}
}

@Composable
private fun rememberWeatherOverrideRemaining(settings: AppSettings, onExpire: () -> Unit): Long? {
	val context = LocalContext.current
	val lifecycleOwner = LocalLifecycleOwner.current
	var remaining by remember(settings) { mutableStateOf<Long?>(null) }

	LaunchedEffect(settings, lifecycleOwner) {
		if (settings.sceneMode == SceneMode.WEATHER_OVERRIDE && settings.weatherOverrideTiming != null) {
			lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
				while (true) {
					val current = settings.weatherOverrideRemainingMillis(overrideClockReading(context)) ?: break
					remaining = current
					if (current <= 0L) {
						onExpire()
						break
					}

					val untilNextMinute = current % 60_000L
					delay(if (untilNextMinute == 0L) { 60_000L } else { untilNextMinute })
				}
			}
		}
	}

	return remaining
}
