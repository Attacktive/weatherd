package xyz.attacktive.weatherd.ui

import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal fun rememberControlledSliderState(value: Float, trackRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0): SliderState {
	val state = remember(trackRange, steps) { SliderState(value = value, trackRange = trackRange, steps = steps) }

	state.value = value

	return state
}
