package xyz.attacktive.weatherd.ui.weatheroverride

import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.domain.model.AppSettings
import xyz.attacktive.weatherd.domain.model.weatherOverrideRemainingMillis
import xyz.attacktive.weatherd.domain.model.SceneMode
import xyz.attacktive.weatherd.domain.model.overrideClockReading
import xyz.attacktive.weatherd.domain.render.SCENE_PRESETS
import xyz.attacktive.weatherd.domain.repository.SettingsMutation
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme

@AndroidEntryPoint
class WeatherOverrideActivity: ComponentActivity() {
	@Inject lateinit var settingsRepository: SettingsRepository

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContent {
			val viewModel: WeatherOverridePickerViewModel = hiltViewModel()
			val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
			LaunchedEffect(viewModel) {
				viewModel.finished.collect {
					if (it) {
						finish()
					}
				}
			}

			WeatherdTheme {
				settings?.let { current ->
					WeatherOverridePicker(
						settings = current,
						onSelect = { index, duration -> viewModel.apply(SettingsMutation.SetWeatherOverride(index, duration)) },
						onReturnLive = { viewModel.apply(SettingsMutation.SceneModeSelection(SceneMode.LIVE)) },
						onExpire = { lifecycleScope.launch { settingsRepository.update(listOf(SettingsMutation.ExpireWeatherOverride)) } }
					)
				}
			}
		}
	}
}

@HiltViewModel
class WeatherOverridePickerViewModel @Inject constructor(private val settingsRepository: SettingsRepository): ViewModel() {
	private val _finished = MutableStateFlow(false)
	val finished = _finished.asStateFlow()
	private var applying = false

	fun apply(mutation: SettingsMutation) {
		if (applying) {
			return
		}

		applying = true
		viewModelScope.launch {
			settingsRepository.update(listOf(mutation))
			_finished.value = true
		}
	}
}

@Composable
internal fun WeatherOverridePicker(settings: AppSettings, onSelect: (Int, Int?) -> Unit, onReturnLive: () -> Unit, onExpire: () -> Unit) {
	var duration by rememberSaveable { mutableIntStateOf(60) }
	Scaffold { padding ->
		LazyColumn(
			modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
			verticalArrangement = Arrangement.spacedBy(4.dp)
		) {
			item {
				Text(stringResource(R.string.weather_override_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 16.dp))
				WeatherOverrideStatus(settings, onExpire)

				Button(onClick = onReturnLive, modifier = Modifier.padding(vertical = 12.dp)) {
					Text(stringResource(R.string.weather_override_return_live))
				}

				Text(stringResource(R.string.weather_override_duration), style = MaterialTheme.typography.titleMedium)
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
					modifier = Modifier.fillMaxWidth().clickable { onSelect(index, duration.takeIf { it != 0 }) }.padding(vertical = 16.dp),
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
		Text(stringResource(if (settings.sceneMode == SceneMode.FULL_SIMULATION) R.string.scene_mode_simulated else R.string.scene_mode_live))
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
					delay(if (untilNextMinute == 0L) 60_000L else untilNextMinute)
				}
			}
		}
	}

	return remaining
}
