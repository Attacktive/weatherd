package xyz.attacktive.weatherd.widget

import javax.inject.Inject
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import kotlin.math.roundToInt
import xyz.attacktive.weatherd.R

@AndroidEntryPoint
class ClockWidgetConfigurationActivity: ComponentActivity() {
	@Inject lateinit var updates: ClockWidgetUpdates

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setResult(Activity.RESULT_CANCELED)
		val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
		if (AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider != ComponentName(this, WeatherClockWidgetProvider::class.java)) {
			finish()

			return
		}

		setContent {
			var opacity by rememberSaveable { mutableIntStateOf(clockOpacity(this, id)) }
			Surface {
				Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 64.dp)) {
					Text(stringResource(R.string.weather_clock), style = MaterialTheme.typography.titleLarge)
					val pattern = clockPattern(resources.configuration.locales[0], DateFormat.is24HourFormat(this@ClockWidgetConfigurationActivity))
					val example = DateFormat.format(pattern, System.currentTimeMillis()).toString()
					Text(example, Modifier.alpha(opacity / 100f), style = MaterialTheme.typography.displayLarge)
					Text("${stringResource(R.string.clock_opacity)} · $opacity%")
					Slider(value = opacity.toFloat(), onValueChange = { opacity = it.roundToInt() }, valueRange = 0f..100f)
					Row {
						TextButton(onClick = { finish() }) { Text(stringResource(R.string.cancel)) }
						Button(onClick = {
							if (AppWidgetManager.getInstance(this@ClockWidgetConfigurationActivity).getAppWidgetInfo(id)?.provider == ComponentName(this@ClockWidgetConfigurationActivity, WeatherClockWidgetProvider::class.java)) {
								clockPreferences(this@ClockWidgetConfigurationActivity).edit().putInt(id.toString(), opacity).apply()
								updates.startIfInstalled()
								sendBroadcast(Intent(this@ClockWidgetConfigurationActivity, WeatherClockWidgetProvider::class.java).setAction(ACTION_CLOCK_APPEARANCE_CHANGED))
								setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
							}

							finish()
						}) { Text(stringResource(R.string.save)) }
					}
				}
			}
		}
	}
}
