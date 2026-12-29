package com.sapnaskitchen.aiagent.data.business

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.sapnaskitchen.aiagent.R
import com.sapnaskitchen.aiagent.app.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Lightweight foreground listener that keeps checking for incoming customer orders
 * even when the app is backgrounded or the phone screen is off, ringing the phone on new orders.
 */
@AndroidEntryPoint
class OrderAlertService : Service() {
    @Inject lateinit var adminSync: AdminSyncManager
    @Inject lateinit var repo: BusinessRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForegroundChannel()
        val tapIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(this, 9001, tapIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val ongoing = NotificationCompat.Builder(this, CHANNEL_BG)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Sapna's Kitchen · Live Order Alerts")
            .setContentText("Listening for customer orders even when screen is off")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID_BG, ongoing, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID_BG, ongoing)
        }

        if (loopJob?.isActive != true) {
            loopJob = scope.launch {
                while (isActive) {
                    val enabled = repo.getSetting(SettingKeys.ADMIN_AUTO_SYNC) != "false"
                    val token = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty().trim()
                    if (enabled && token.isNotBlank()) {
                        runCatching { adminSync.syncNow() }
                    }
                    delay(20_000L)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        loopJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureForegroundChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (mgr.getNotificationChannel(CHANNEL_BG) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_BG, "Live Order Listener", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Keeps Sapna's Kitchen ready to ring when a customer places an order"
                        setShowBadge(false)
                    },
                )
            }
        }
    }

    companion object {
        private const val CHANNEL_BG = "order_listener_bg"
        private const val NOTIF_ID_BG = 9100

        fun start(context: Context) {
            val intent = Intent(context, OrderAlertService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
