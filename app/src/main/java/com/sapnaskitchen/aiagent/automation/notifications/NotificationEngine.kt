package com.sapnaskitchen.aiagent.automation.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sapnaskitchen.aiagent.R
import com.sapnaskitchen.aiagent.app.MainActivity
import com.sapnaskitchen.aiagent.automation.Notifications
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.NotificationCategory
import com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.NotificationPreferences
import com.sapnaskitchen.aiagent.domain.model.NotificationPriority
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OrderWorkflowListener
import com.sapnaskitchen.aiagent.domain.usecase.PaymentEventSink
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstracted push transport for FCM. Reports honest delivery state and never fabricates confirmation.
 */
interface PushTransport {
    fun diagnostics(): FcmDiagnostics
    suspend fun send(notification: OwnerNotification): PushDispatchResult
}

data class FcmDiagnostics(
    val configured: Boolean,
    val token: String?,
    val detail: String,
)

sealed interface PushDispatchResult {
    data object NotConfigured : PushDispatchResult
    data object QueuedToTransport : PushDispatchResult
    data class Failed(val error: String) : PushDispatchResult
}

/** Local Android notification poster. Abstracted so unit tests verify channels/priorities without Android Context. */
interface LocalNotificationPoster {
    fun ensureChannels()
    fun post(notification: OwnerNotification, prefs: NotificationPreferences): Boolean
}

@Singleton
class AndroidLocalNotificationPoster @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocalNotificationPoster {
    override fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(OwnerNotificationEngine.CHANNEL_TAKEOVER_CRITICAL, "Critical AI Takeover & Errors", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "High-priority alerts when AI pauses, fails, or customer/payment/delivery needs immediate human action"
                enableVibration(true)
                setBypassDnd(true)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(OwnerNotificationEngine.CHANNEL_ORDER_EVENTS, "Order & Delivery Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New orders, chef milestones, Porter delivery updates, and payment confirmations"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(OwnerNotificationEngine.CHANNEL_OPERATIONAL_WARNINGS, "Operational & Payment Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Delayed orders, rejected orders, and payment verification failures"
                enableVibration(true)
            },
        )
    }

    @Suppress("MissingPermission")
    override fun post(notification: OwnerNotification, prefs: NotificationPreferences): Boolean {
        ensureChannels()
        if (!Notifications.canPost(context)) return false
        val channel = when {
            notification.category == NotificationCategory.TAKEOVER -> OwnerNotificationEngine.CHANNEL_TAKEOVER_CRITICAL
            notification.priority == NotificationPriority.HIGH || notification.priority == NotificationPriority.CRITICAL ->
                OwnerNotificationEngine.CHANNEL_OPERATIONAL_WARNINGS
            else -> OwnerNotificationEngine.CHANNEL_ORDER_EVENTS
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            notification.orderId?.let { putExtra(OwnerNotificationEngine.EXTRA_ORDER_ID, it) }
            notification.conversationId?.let { putExtra(OwnerNotificationEngine.EXTRA_CONVERSATION_ID, it) }
            putExtra(OwnerNotificationEngine.EXTRA_NOTIFICATION_ID, notification.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notification.eventKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_kitchen)
            .setContentTitle(notification.title)
            .setContentText(notification.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.body))
            .setAutoCancel(true)
            .setCategory(if (notification.category == NotificationCategory.TAKEOVER) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (notification.priority == NotificationPriority.NORMAL) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)

        if (!prefs.soundEnabled) builder.setSilent(true)
        if (!prefs.vibrationEnabled) builder.setVibrate(longArrayOf(0L))
        NotificationManagerCompat.from(context).notify(notification.eventKey.hashCode(), builder.build())
        return true
    }
}

/**
 * Central Real-Time Owner Notification Engine:
 * - Persists every event in Room with unique [OwnerNotification.eventKey] deduplication
 * - Enforces category enable toggles, quiet hours, and separate critical-alert policy
 * - Posts local high/normal priority Android system notifications with deep-links to Order/Conversation
 * - Attempts FCM transport (when configured) and records honest delivery status + failures for retry
 */
@Singleton
class OwnerNotificationEngine @Inject constructor(
    private val localPoster: LocalNotificationPoster,
    private val repo: OwnerNotificationRepository,
    private val settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
    private val pushTransport: PushTransport,
) : OrderWorkflowListener, PaymentEventSink {

    fun ensureChannels() = localPoster.ensureChannels()

    suspend fun emit(
        eventKey: String,
        type: OwnerNotificationType,
        title: String,
        body: String,
        order: Order? = null,
        conversationId: Long? = null,
        customerPhone: String? = order?.customerPhone,
        statusLabel: String? = order?.status?.label,
        amountPaise: Long? = order?.totalPaise,
        takeoverReason: String? = null,
        lastCustomerMessage: String? = null,
        lastCompletedStep: String? = null,
        requiredAction: String? = null,
    ): Long? {
        val now = clock.now()
        val prefs = settingsRepository.settings.first().notifications
        val priority = computePriority(type)
        val initialDelivery = if (!shouldNotifyCategory(type, prefs)) {
            NotificationDeliveryStatus.LOCAL_SUPPRESSED_QUIET
        } else if (isMutedByQuietHours(priority, prefs, now)) {
            NotificationDeliveryStatus.LOCAL_SUPPRESSED_QUIET
        } else {
            NotificationDeliveryStatus.LOCAL_POSTED
        }

        val entity = OwnerNotification(
            eventKey = eventKey,
            category = type.category,
            eventType = type,
            priority = priority,
            title = title,
            body = body,
            orderId = order?.id,
            orderNumber = order?.orderNumber,
            conversationId = conversationId ?: order?.conversationId,
            customerPhone = customerPhone,
            statusLabel = statusLabel,
            amountPaise = amountPaise,
            takeoverReason = takeoverReason,
            lastCustomerMessage = lastCustomerMessage,
            lastCompletedStep = lastCompletedStep,
            requiredAction = requiredAction,
            isRead = false,
            deliveryStatus = initialDelivery,
            createdAt = now,
            updatedAt = now,
        )

        val rowId = repo.insertIfAbsent(entity) ?: return null // Deduplicated: same eventKey already stored.
        val saved = entity.copy(id = rowId)

        if (initialDelivery == NotificationDeliveryStatus.LOCAL_SUPPRESSED_QUIET) {
            audit.log(AuditCategory.NOTIFICATION, "Alert recorded quietly: ${type.label}", eventKey)
            return rowId
        }

        val localPosted = localPoster.post(saved, prefs)
        val fcmResult = if (prefs.fcmEnabled) pushTransport.send(saved) else PushDispatchResult.NotConfigured

        val (finalStatus, finalError) = when {
            !localPosted -> NotificationDeliveryStatus.LOCAL_FAILED_PERMISSION to "POST_NOTIFICATIONS permission not granted on device"
            fcmResult is PushDispatchResult.Failed -> NotificationDeliveryStatus.FCM_FAILED to fcmResult.error
            fcmResult is PushDispatchResult.QueuedToTransport -> NotificationDeliveryStatus.FCM_QUEUED to null
            else -> NotificationDeliveryStatus.LOCAL_POSTED to "Local alert shown; FCM push requires Firebase config"
        }
        repo.updateDelivery(rowId, finalStatus, finalError, retryCount = if (fcmResult is PushDispatchResult.Failed) 1 else 0)
        if (finalStatus == NotificationDeliveryStatus.FCM_FAILED || finalStatus == NotificationDeliveryStatus.LOCAL_FAILED_PERMISSION) {
            audit.log(AuditCategory.NOTIFICATION, "Notification delivery issue (${type.label})", finalError ?: finalStatus.label)
        }
        return rowId
    }

    suspend fun emitOrderNotification(
        type: OwnerNotificationType,
        order: Order,
        detail: String,
        eventKey: String = "order:${order.id}:${type.name}:${order.updatedAt}",
    ): Long? {
        val amountText = formatRupees(order.totalPaise)
        val title = "${type.label} · ${order.orderNumber}"
        val body = buildString {
            append("${order.customerPhone} · ${order.status.label} · $amountText")
            if (detail.isNotBlank()) append("\n$detail")
        }
        return emit(
            eventKey = eventKey,
            type = type,
            title = title,
            body = body,
            order = order,
            statusLabel = order.status.label,
            amountPaise = order.totalPaise,
        )
    }

    suspend fun emitTakeoverAlert(
        incidentKey: String,
        conversationId: Long,
        customerPhone: String,
        customerName: String,
        reason: TakeoverReason,
        reasonDetail: String,
        lastCustomerMessage: String,
        lastCompletedStep: String,
        requiredAction: String,
        orderId: Long? = null,
        orderNumber: String? = null,
    ): Long? {
        val title = "AI Takeover Required · ${customerName.ifBlank { customerPhone }}"
        val body = buildString {
            append("Reason: ${reason.label}")
            if (reasonDetail.isNotBlank()) append(" ($reasonDetail)")
            append("\nPhone: $customerPhone")
            if (!orderNumber.isNullOrBlank()) append(" · Order: $orderNumber")
            if (lastCustomerMessage.isNotBlank()) append("\nLast msg: \"${lastCustomerMessage.take(80)}\"")
            append("\nLast step: ${lastCompletedStep.ifBlank { "Conversation started" }}")
            append("\nAction: $requiredAction")
        }
        return emit(
            eventKey = "takeover:$incidentKey",
            type = OwnerNotificationType.AI_TAKEOVER_ALERT,
            title = title,
            body = body,
            conversationId = conversationId,
            customerPhone = customerPhone,
            statusLabel = "NEEDS_HUMAN",
            takeoverReason = "${reason.label}${if (reasonDetail.isNotBlank()) ": $reasonDetail" else ""}",
            lastCustomerMessage = lastCustomerMessage,
            lastCompletedStep = lastCompletedStep,
            requiredAction = requiredAction,
        )
    }

    suspend fun retryFailedFcmDeliveries(): Int {
        val retryable = repo.retryable()
        var retried = 0
        for (n in retryable) {
            retried++
            when (val res = pushTransport.send(n)) {
                is PushDispatchResult.QueuedToTransport -> repo.updateDelivery(n.id, NotificationDeliveryStatus.FCM_QUEUED, null, n.retryCount + 1)
                is PushDispatchResult.Failed -> repo.updateDelivery(n.id, NotificationDeliveryStatus.FCM_FAILED, res.error, n.retryCount + 1)
                PushDispatchResult.NotConfigured -> repo.updateDelivery(n.id, NotificationDeliveryStatus.FCM_NOT_CONFIGURED, "FCM not configured", n.retryCount + 1)
            }
        }
        return retried
    }

    override suspend fun onOrderCreated(orderId: Long) {
        // Handled by caller or observer with full Order snapshot via emitOrderNotification; fallback key reserved.
    }

    override suspend fun onOrderTransitioned(order: Order, from: OrderStatus, to: OrderStatus, actor: String, note: String) {
        val type = when (to) {
            OrderStatus.CONFIRMED -> if (actor.equals("CHEF", ignoreCase = true) || actor.equals("OPERATOR", ignoreCase = true)) {
                OwnerNotificationType.ORDER_ACCEPTED_BY_CHEF
            } else null
            OrderStatus.SENT_TO_KITCHEN -> if (actor.equals("OPERATOR", ignoreCase = true) || actor.equals("CHEF", ignoreCase = true)) {
                OwnerNotificationType.ORDER_ACCEPTED_BY_CHEF
            } else null
            OrderStatus.PREPARING -> OwnerNotificationType.ORDER_PREPARATION_STARTED
            OrderStatus.READY -> OwnerNotificationType.ORDER_READY
            OrderStatus.BOOKING_IN_PROGRESS -> OwnerNotificationType.PORTER_BOOKING_REQUESTED
            OrderStatus.BOOKED -> OwnerNotificationType.PORTER_BOOKING_CONFIRMED
            OrderStatus.BOOKING_FAILED -> OwnerNotificationType.PORTER_BOOKING_FAILED
            OrderStatus.PICKED_UP -> OwnerNotificationType.DELIVERY_PICKED_UP
            OrderStatus.DELIVERED -> OwnerNotificationType.DELIVERY_COMPLETED
            OrderStatus.CANCELLED -> if (actor.equals("CHEF", ignoreCase = true) || actor.equals("OPERATOR", ignoreCase = true)) {
                OwnerNotificationType.ORDER_REJECTED
            } else {
                OwnerNotificationType.ORDER_CANCELLED
            }
            else -> null
        } ?: return

        val detail = buildString {
            append("${from.label} → ${to.label} by $actor")
            order.delivery?.porterReference?.let { append(" · Porter: $it") }
            if (note.isNotBlank()) append(" · $note")
        }
        emitOrderNotification(type, order, detail, eventKey = "transition:${order.id}:${to.name}:${order.updatedAt}")
    }

    override suspend fun onPaymentQrSent(order: Order, qrPayload: String) {
        emitOrderNotification(
            type = OwnerNotificationType.PAYMENT_QR_SENT,
            order = order,
            detail = "Payment QR generated & queued for ${order.customerPhone}",
            eventKey = "payqr:${order.id}:${order.totalPaise}",
        )
    }

    override suspend fun onPaymentVerified(order: Order, transactionId: String, amountPaise: Long) {
        emitOrderNotification(
            type = OwnerNotificationType.PAYMENT_RECEIVED_VERIFIED,
            order = order.copy(totalPaise = amountPaise),
            detail = "Verified TX $transactionId · ${formatRupees(amountPaise)}",
            eventKey = "payok:${order.id}:$transactionId",
        )
    }

    override suspend fun onPaymentFailed(order: Order, reason: String) {
        emitOrderNotification(
            type = OwnerNotificationType.PAYMENT_FAILED,
            order = order,
            detail = "Payment failure: $reason",
            eventKey = "payfail:${order.id}:${clock.now() / 60_000L}:$reason",
        )
    }

    private fun computePriority(type: OwnerNotificationType): NotificationPriority = type.defaultPriority

    private fun shouldNotifyCategory(type: OwnerNotificationType, prefs: NotificationPreferences): Boolean = when (type) {
        OwnerNotificationType.AI_TAKEOVER_ALERT -> prefs.criticalTakeoverEnabled
        OwnerNotificationType.PAYMENT_FAILED -> prefs.criticalPaymentFailureEnabled
        OwnerNotificationType.OPERATIONAL_ERROR -> prefs.criticalSystemErrorEnabled
        OwnerNotificationType.ORDER_ACCEPTED_BY_CHEF,
        OwnerNotificationType.ORDER_PREPARATION_STARTED,
        OwnerNotificationType.ORDER_READY,
        OwnerNotificationType.ORDER_REJECTED -> prefs.chefUpdatesEnabled
        OwnerNotificationType.PORTER_BOOKING_REQUESTED,
        OwnerNotificationType.PORTER_BOOKING_CONFIRMED,
        OwnerNotificationType.PORTER_BOOKING_FAILED,
        OwnerNotificationType.DELIVERY_PICKED_UP,
        OwnerNotificationType.DELIVERY_COMPLETED -> prefs.deliveryUpdatesEnabled
        OwnerNotificationType.PAYMENT_QR_SENT,
        OwnerNotificationType.PAYMENT_RECEIVED_VERIFIED -> prefs.paymentUpdatesEnabled
        OwnerNotificationType.NEW_ORDER_RECEIVED,
        OwnerNotificationType.ORDER_PENDING_DELAYED,
        OwnerNotificationType.ORDER_CANCELLED -> prefs.orderLifecycleEnabled
    }

    private fun isMutedByQuietHours(priority: NotificationPriority, prefs: NotificationPreferences, nowMs: Long): Boolean {
        if (!prefs.quietHoursEnabled) return false
        if (priority == NotificationPriority.CRITICAL && prefs.criticalBypassesQuietHours) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val start = prefs.quietStartHour.coerceIn(0, 23)
        val end = prefs.quietEndHour.coerceIn(0, 23)
        return if (start <= end) hour in start until end else (hour >= start || hour < end)
    }

    companion object {
        const val CHANNEL_TAKEOVER_CRITICAL = "sk_takeover_critical"
        const val CHANNEL_ORDER_EVENTS = "sk_order_events"
        const val CHANNEL_OPERATIONAL_WARNINGS = "sk_operational_warnings"

        const val EXTRA_ORDER_ID = "sk_extra_order_id"
        const val EXTRA_CONVERSATION_ID = "sk_extra_conversation_id"
        const val EXTRA_NOTIFICATION_ID = "sk_extra_notification_id"
    }
}
