package com.sapnaskitchen.aiagent.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class SkApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var business: com.sapnaskitchen.aiagent.data.business.BusinessRepository
    @Inject lateinit var reminderScheduler: com.sapnaskitchen.aiagent.data.business.ReminderScheduler
    @Inject lateinit var adminSync: com.sapnaskitchen.aiagent.data.business.AdminSyncManager

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            runCatching { business.ensureInitialCatalogue() }
            runCatching { reminderScheduler.rescheduleAll() }
            adminSync.startAutoSync(scope)
        }
    }
}
