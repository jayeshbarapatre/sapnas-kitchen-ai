package com.sapnaskitchen.aiagent.automation

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sapnaskitchen.aiagent.R
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.TestIntegrationUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

object Notifications {
    const val CHANNEL_ALERTS = "integration_alerts"
    const val CHANNEL_GENERAL = "general"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Integration alerts", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Alerts when a configured integration stops working" },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_GENERAL, "General", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "General app notifications" },
        )
    }

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Returns false (and posts nothing) when permission is missing. */
    @Suppress("MissingPermission")
    fun post(context: Context, id: Int, channel: String, title: String, text: String): Boolean {
        if (!canPost(context)) return false
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_kitchen)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(
                context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                    android.app.PendingIntent.getActivity(context, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE)
                },
            )
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
        return true
    }
}

/** Re-tests every *configured* integration with real requests; notifies the owner of failures. */
@HiltWorker
class IntegrationHealthWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val observeHealth: ObserveIntegrationHealthUseCase,
    private val testIntegration: TestIntegrationUseCase,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val testable = observeHealth().first().filter { it.state != ConnectionState.NOT_CONFIGURED }
        val failures = testable.mapNotNull { health ->
            val r = testIntegration(health.type)
            if (r.success) null else health.type.displayName
        }
        if (failures.isNotEmpty()) {
            Notifications.post(
                applicationContext, 1001, Notifications.CHANNEL_ALERTS,
                "Integration check failed",
                "${failures.joinToString()} could not be verified. Open Integration Health for details.",
            )
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "integration_health_check"
    }
}

@Singleton
class HealthCheckScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    fun apply(enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(IntegrationHealthWorker.UNIQUE_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<IntegrationHealthWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(IntegrationHealthWorker.UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
