package xyz.attacktive.weatherd.ui.home

import android.Manifest
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import xyz.attacktive.weatherd.MainActivity
import xyz.attacktive.weatherd.R
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme

@RunWith(AndroidJUnit4::class)
class HomeScreenZeroSizeTest {
	@get:Rule
	val compose = createEmptyComposeRule()

	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private val automation = instrumentation.uiAutomation

	@Before
	fun prepareDevice() {
		shell("input keyevent KEYCODE_WAKEUP")
		shell("wm dismiss-keyguard")
		val packageName = instrumentation.targetContext.packageName
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			automation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
		} else {
			shell("pm grant $packageName ${Manifest.permission.ACCESS_COARSE_LOCATION}")
		}
	}

	@Test
	fun zeroSizedConstraintsSkipPreviewUntilPositiveDimensionsArrive() {
		val settingsDescription = instrumentation.targetContext.getString(R.string.content_description_settings)
		var previewWidth by mutableStateOf(0.dp)
		var previewHeight by mutableStateOf(0.dp)
		compose.mainClock.autoAdvance = false

		ActivityScenario.launch(MainActivity::class.java).use { scenario ->
			scenario.onActivity { activity ->
				activity.setContent {
					WeatherdTheme {
						Box(modifier = Modifier.size(width = previewWidth, height = previewHeight)) {
							HomeScreen(onNavigateToSettings = {})
						}
					}
				}
			}

			compose.mainClock.advanceTimeByFrame()
			compose.waitForIdle()
			compose.onNodeWithContentDescription(settingsDescription).assertDoesNotExist()

			compose.runOnUiThread {
				previewWidth = 0.dp
				previewHeight = 240.dp
			}

			compose.mainClock.advanceTimeByFrame()
			compose.waitForIdle()
			compose.onNodeWithContentDescription(settingsDescription).assertDoesNotExist()

			compose.runOnUiThread {
				previewWidth = 240.dp
				previewHeight = 0.dp
			}

			compose.mainClock.advanceTimeByFrame()
			compose.waitForIdle()
			compose.onNodeWithContentDescription(settingsDescription).assertDoesNotExist()

			compose.runOnUiThread {
				previewWidth = 240.dp
				previewHeight = 360.dp
			}

			compose.mainClock.advanceTimeByFrame()
			compose.waitForIdle()
			compose.onNodeWithContentDescription(settingsDescription).assertIsDisplayed()
		}
	}

	@Test
	fun unboundedConstraintsDoNotCrashPreview() {
		val settingsDescription = instrumentation.targetContext.getString(R.string.content_description_settings)
		compose.mainClock.autoAdvance = false

		ActivityScenario.launch(MainActivity::class.java).use { scenario ->
			scenario.onActivity { activity ->
				activity.setContent {
					WeatherdTheme {
						Layout(content = { HomeScreen(onNavigateToSettings = {}) }) { measurables, _ ->
							val placeables = measurables.map { it.measure(Constraints()) }
							layout(0, 0) {
								placeables.forEach { it.place(0, 0) }
							}
						}
					}
				}
			}

			compose.mainClock.advanceTimeByFrame()
			compose.waitForIdle()
			compose.onNodeWithContentDescription(settingsDescription).assertDoesNotExist()
		}
	}

	private fun shell(command: String) {
		automation.executeShellCommand(command).use { descriptor ->
			ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
		}
	}
}
