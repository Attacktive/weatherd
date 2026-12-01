package xyz.attacktive.weatherd.widget

import javax.inject.Inject
import kotlin.math.roundToInt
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import xyz.attacktive.weatherd.R

@AndroidEntryPoint
class ClockWidgetConfigurationActivity : ComponentActivity() {
	@Inject lateinit var updates: ClockWidgetUpdates

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setResult(Activity.RESULT_CANCELED)
		val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
		val manager: AppWidgetManager? = AppWidgetManager.getInstance(this)
		if (manager == null || manager.getAppWidgetInfo(id)?.provider != ComponentName(this, WeatherClockWidgetProvider::class.java)) {
			finish()

			return
		}

		setContent {
			var opacity by rememberSaveable { mutableIntStateOf(clockOpacity(this, id)) }

			val now = System.currentTimeMillis()
			val locale = resources.configuration.locales[0]
			val pattern = clockPattern(locale, DateFormat.is24HourFormat(this@ClockWidgetConfigurationActivity))
			val exampleTime = DateFormat.format(pattern, now).toString()
			val exampleDate = DateFormat.format(DateFormat.getBestDateTimePattern(locale, "MMMEd"), now).toString()
			ClockWidgetConfigurationContent(
				opacity = opacity,
				onOpacityChange = { opacity = it },
				exampleDate = exampleDate,
				exampleTime = exampleTime,
				onCancel = { finish() },
				onSave = {
					if (manager.getAppWidgetInfo(id)?.provider == ComponentName(this@ClockWidgetConfigurationActivity, WeatherClockWidgetProvider::class.java)) {
						clockPreferences(this@ClockWidgetConfigurationActivity).edit().putInt(id.toString(), opacity).apply()
						updates.startIfInstalled()
						sendBroadcast(Intent(this@ClockWidgetConfigurationActivity, WeatherClockWidgetProvider::class.java).setAction(ACTION_CLOCK_APPEARANCE_CHANGED))
						setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
					}

					finish()
				}
			)
		}
	}
}

@Composable
internal fun ClockWidgetConfigurationContent(opacity: Int, onOpacityChange: (Int) -> Unit, exampleDate: String, exampleTime: String, onCancel: () -> Unit, onSave: () -> Unit) = Surface {
	Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 64.dp)) {
		Text(stringResource(R.string.weather_clock), style = MaterialTheme.typography.titleLarge)
		Text(stringResource(R.string.clock_widget_preview), style = MaterialTheme.typography.labelMedium)
		Column(Modifier.fillMaxWidth().alpha(opacity / 100f)) {
			Row(Modifier.fillMaxWidth()) {
				Text(exampleDate, Modifier.weight(1f).testTag("clock_preview_date"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
				Text("☀︎ 20°", Modifier.testTag("clock_preview_weather"), maxLines = 1, style = MaterialTheme.typography.bodyMedium)
			}

			Text(exampleTime, Modifier.fillMaxWidth().testTag("clock_preview_time"), maxLines = 1, textAlign = TextAlign.Center, style = MaterialTheme.typography.displayLarge)
		}

		Text("${stringResource(R.string.clock_opacity)} · $opacity%")
		Slider(value = opacity.toFloat(), onValueChange = { onOpacityChange(it.roundToInt()) }, valueRange = 0f..100f)
		Row {
			TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }

			Button(onClick = onSave) { Text(stringResource(R.string.save)) }
		}
	}
}
