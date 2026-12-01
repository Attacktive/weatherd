package xyz.attacktive.weatherd.widget

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.attacktive.weatherd.domain.repository.SettingsRepository
import xyz.attacktive.weatherd.domain.repository.WeatherCacheRepository
import xyz.attacktive.weatherd.util.LogcatLogger

class ClockWidgetUpdatesTest {
	@Test
	fun startupAndRefreshCompleteWithoutAppWidgetService() = runBlocking {
		val base = InstrumentationRegistry.getInstrumentation().targetContext
		val context = object: ContextWrapper(base) {
			override fun getSystemService(name: String): Any? {
				if (name == Context.APPWIDGET_SERVICE) {
					return null
				}

				return super.getSystemService(name)
			}
		}
		val store = object: DataStore<Preferences> {
			override val data = flowOf(emptyPreferences())
			override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = error("Unexpected write")
		}
		val updates = ClockWidgetUpdates(context, this, WeatherCacheRepository(store, Json, LogcatLogger()), SettingsRepository(store, context))
		updates.startIfInstalled()
		var finished = false
		updates.refresh { finished = true }.join()
		assertTrue(finished)
		updates.stop()
	}
}
