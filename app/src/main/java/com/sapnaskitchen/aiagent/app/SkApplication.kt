package com.sapnaskitchen.aiagent.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.sapnaskitchen.aiagent.automation.Notifications
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltAndroidApp
class SkApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var recovery: com.sapnaskitchen.aiagent.automation.StartupRecovery
    @Inject lateinit var messagingWatcher: com.sapnaskitchen.aiagent.automation.messaging.OrderAutomationWatcher
    @Inject lateinit var notificationEngine: com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
    @Inject lateinit var watchdogScheduler: com.sapnaskitchen.aiagent.automation.notifications.WatchdogScheduler
    @Inject lateinit var backendSync: com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        notificationEngine.ensureChannels()
        // Process restart (crash, update, OS kill): flag uncertain bookings. AI state is left alone here.
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        scope.launch {
            runCatching { recovery.run(afterReboot = false) }
        }
        // Payment QR / tracking link automations (each OFF until the owner turns it on).
        messagingWatcher.start(scope)
        watchdogScheduler.ensureScheduled()
        scope.launch {
            runCatching { backendSync.syncIfConfigured() }
        }
    }
}
