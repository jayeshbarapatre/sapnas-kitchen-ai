package com.sapnaskitchen.aiagent.data.business

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sapnaskitchen.aiagent.R
import com.sapnaskitchen.aiagent.app.MainActivity
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.dao.BusinessDao
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

object AdvanceReminderLogic {
    val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")
    const val CHANNEL_ID = "advance_delivery_reminders"
    const val EXTRA_ORDER_ID = "advance_reminder_order_id"
    val PRESET_MINUTES = listOf(60, 120, 180, 240, 360, 720, 1440)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Advance Order Delivery Reminders",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts before scheduled advance order delivery times"
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    fun triggerAtMillis(requestedDeliveryAt: Long?, reminderMinutesBefore: Int): Long? {
        if (requestedDeliveryAt == null || reminderMinutesBefore <= 0) return null
        return requestedDeliveryAt - reminderMinutesBefore * 60_000L
    }

    fun isReminderInPast(requestedDeliveryAt: Long?, reminderMinutesBefore: Int, nowMillis: Long): Boolean {
        val trigger = triggerAtMillis(requestedDeliveryAt, reminderMinutesBefore) ?: return false
        return trigger <= nowMillis
    }

    fun formatDeliveryWhen(requestedDeliveryAt: Long, nowMillis: Long): String {
        val deliveryZdt = Instant.ofEpochMilli(requestedDeliveryAt).atZone(KOLKATA)
        val today = Instant.ofEpochMilli(nowMillis).atZone(KOLKATA).toLocalDate()
        val time = deliveryZdt.format(timeFmt)
        return when (deliveryZdt.toLocalDate()) {
            today -> "Today at $time"
            today.plusDays(1) -> "Tomorrow at $time"
            else -> "${deliveryZdt.format(dateFmt)} at $time"
        }
    }

    fun buildNotificationBody(
        customerName: String,
        customerPhone: String,
        items: List<OrderItemEntity>,
        requestedDeliveryAt: Long,
        nowMillis: Long,
    ): String {
        val itemLines = if (items.isEmpty()) {
            "- Order items"
        } else {
            items.joinToString("\n") { item ->
                val qtyUnit = if (item.quantity > 1) "${item.quantity} × ${item.unit}" else item.unit
                "- ${item.name}: $qtyUnit"
            }
        }
        val whenText = formatDeliveryWhen(requestedDeliveryAt, nowMillis)
        return buildString {
            appendLine("Upcoming Advance Order!")
            appendLine()
            appendLine("Customer: ${customerName.ifBlank { "Customer" }}")
            if (customerPhone.isNotBlank()) appendLine("Mobile: $customerPhone")
            appendLine()
            appendLine("Items:")
            appendLine(itemLines)
            appendLine()
            appendLine("Delivery scheduled: $whenText.")
            appendLine()
            append("Please prepare this order.")
        }
    }

    fun reminderLabel(minutes: Int): String = when {
        minutes <= 0 -> "Off"
        minutes == 60 -> "1 hour before"
        minutes == 120 -> "2 hours before"
        minutes == 180 -> "3 hours before"
        minutes == 240 -> "4 hours before"
        minutes == 360 -> "6 hours before"
        minutes == 720 -> "12 hours before"
        minutes == 1440 -> "1 day before"
        minutes % 60 == 0 -> "${minutes / 60} hours before"
        else -> "$minutes min before"
    }
}

interface ReminderScheduler {
    fun schedule(orderId: Long, triggerAtMillis: Long)
    fun cancel(orderId: Long)
    suspend fun rescheduleAll()
}

@Singleton
class DeliveryReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BusinessDao,
    private val clock: Clock,
) : ReminderScheduler {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun pendingIntent(orderId: Long): PendingIntent {
        val intent = Intent(context, DeliveryReminderReceiver::class.java).apply {
            action = "com.sapnaskitchen.aiagent.ACTION_DELIVERY_REMINDER"
            putExtra(AdvanceReminderLogic.EXTRA_ORDER_ID, orderId)
        }
        return PendingIntent.getBroadcast(
            context,
            orderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    override fun schedule(orderId: Long, triggerAtMillis: Long) {
        val am = alarmManager ?: return
        if (triggerAtMillis <= clock.now()) {
            cancel(orderId)
            return
        }
        val pi = pendingIntent(orderId)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    override fun cancel(orderId: Long) {
        alarmManager?.cancel(pendingIntent(orderId))
    }

    override suspend fun rescheduleAll() {
        val now = clock.now()
        val orders = dao.ordersPendingReminder()
        for (o in orders) {
            val trigger = AdvanceReminderLogic.triggerAtMillis(o.requestedDeliveryAt, o.reminderMinutesBefore)
            if (trigger != null && trigger > now) {
                schedule(o.id, trigger)
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ReminderModule {
    @Binds
    abstract fun bindReminderScheduler(impl: DeliveryReminderScheduler): ReminderScheduler
}

@AndroidEntryPoint
class DeliveryReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var dao: BusinessDao
    @Inject lateinit var clock: Clock

    override fun onReceive(context: Context, intent: Intent) {
        val orderId = intent.getLongExtra(AdvanceReminderLogic.EXTRA_ORDER_ID, -1L)
        if (orderId <= 0L) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val order = dao.order(orderId) ?: return@launch
                val status = BizStatus.ofStored(order.status)
                if (status == BizStatus.DELIVERED || status == BizStatus.CANCELLED) return@launch
                val deliveryAt = order.requestedDeliveryAt ?: return@launch
                if (order.reminderMinutesBefore <= 0 || order.reminderSentAt != null) return@launch

                val items = dao.items(orderId)
                val now = clock.now()
                dao.markReminderSent(orderId, now)

                ensureChannel(context)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    return@launch
                }

                val body = AdvanceReminderLogic.buildNotificationBody(
                    customerName = order.customerName,
                    customerPhone = order.customerPhone,
                    items = items,
                    requestedDeliveryAt = deliveryAt,
                    nowMillis = now,
                )
                val tapIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(AdvanceReminderLogic.EXTRA_ORDER_ID, orderId)
                }
                val contentPi = PendingIntent.getActivity(
                    context,
                    orderId.toInt(),
                    tapIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

                val notif = NotificationCompat.Builder(context, AdvanceReminderLogic.CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Upcoming Advance Order! · ${order.customerName}")
                    .setContentText(AdvanceReminderLogic.formatDeliveryWhen(deliveryAt, now))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setAutoCancel(true)
                    .setContentIntent(contentPi)
                    .build()

                NotificationManagerCompat.from(context).notify((10_000 + orderId).toInt(), notif)
            } finally {
                pending.finish()
            }
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                AdvanceReminderLogic.CHANNEL_ID,
                "Advance Order Delivery Reminders",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts before scheduled advance order delivery times"
            }
            mgr.createNotificationChannel(channel)
        }
    }
}

@AndroidEntryPoint
class ReminderBootReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduler: ReminderScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                scheduler.rescheduleAll()
                runCatching { OrderAlertService.start(context) }
            } finally {
                pending.finish()
            }
        }
    }
}
