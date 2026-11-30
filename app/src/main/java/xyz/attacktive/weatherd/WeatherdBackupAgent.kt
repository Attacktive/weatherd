package xyz.attacktive.weatherd

import android.app.backup.BackupAgentHelper
import kotlinx.coroutines.runBlocking
import xyz.attacktive.weatherd.di.StorageModule
import xyz.attacktive.weatherd.domain.repository.SettingsRepository

class WeatherdBackupAgent: BackupAgentHelper() {
	override fun onRestoreFinished() {
		super.onRestoreFinished()
		runBlocking {
			SettingsRepository(StorageModule.provideDataStore(applicationContext)).clearRestoredWeatherOverride()
		}
	}
}
