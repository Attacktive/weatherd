package xyz.attacktive.weatherd

import kotlinx.coroutines.runBlocking
import android.app.backup.BackupAgentHelper
import xyz.attacktive.weatherd.di.StorageModule
import xyz.attacktive.weatherd.domain.repository.SettingsRepository

class WeatherdBackupAgent : BackupAgentHelper() {
	override fun onRestoreFinished() {
		super.onRestoreFinished()
		runBlocking {
			SettingsRepository(StorageModule.provideDataStore(applicationContext)).clearRestoredWeatherOverride()
		}
	}
}
