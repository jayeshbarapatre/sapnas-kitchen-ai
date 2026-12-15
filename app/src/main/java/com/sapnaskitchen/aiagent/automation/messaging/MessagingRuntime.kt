package com.sapnaskitchen.aiagent.automation.messaging

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Retries pending WhatsApp messages once the phone has internet again. */
@HiltWorker
class MessageRetryWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val automation: MessagingAutomation,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        automation.retryPending()
        return Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "whatsapp_message_retry"
    }
}

class WorkManagerRetryScheduler @Inject constructor(@ApplicationContext private val context: Context) : RetryScheduler {
    override fun scheduleNetworkRetry() {
        val request = OneTimeWorkRequestBuilder<MessageRetryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(30, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(MessageRetryWorker.UNIQUE_NAME, ExistingWorkPolicy.KEEP, request)
    }
}

/**
 * Watches the local order database and fires the payment-QR and tracking automations. Because it watches stored
 * state (not UI buttons), it catches confirmations and bookings from every path (AI chat, manual order, order screen,
 * Porter screen) and survives app restarts. Duplicates are impossible: each trigger has a unique dedupe key.
 */
@Singleton
class OrderAutomationWatcher @Inject constructor(
    private val orders: OrderRepository,
    private val settings: SettingsRepository,
    private val automation: MessagingAutomation,
    private val chefDispatcher: ChefDispatcher? = null,
) {
    private var started = false

    fun start(scope: CoroutineScope) {
        if (started) return
        started = true
        scope.launch {
            combine(orders.observeOrders(), settings.settings.map { it.messaging }.distinctUntilChanged()) { list, cfg -> list to cfg }
                .collect { (list, cfg) ->
                    list.filter { chefCandidate(it) }.forEach { runCatching { chefDispatcher?.onOrderConfirmed(it) } }
                    if (cfg.paymentQrAutoSendEnabled) {
                        list.filter { qrCandidate(it, cfg.paymentQrEnabledAt) }.forEach { runCatching { automation.onOrderConfirmed(it) } }
                    }
                    if (cfg.trackingLinkAutoSendEnabled) {
                        list.filter { trackingCandidate(it, cfg.trackingEnabledAt) }.forEach { runCatching { automation.onBookingUpdated(it) } }
                    }
                }
        }
        // Anything left pending from before (e.g. app was killed while offline).
        scope.launch { runCatching { automation.retryPending() } }
    }

    companion object {
        fun chefCandidate(o: Order) =
            o.confirmedAt != null && o.status in setOf(OrderStatus.CONFIRMED, OrderStatus.SENT_TO_KITCHEN, OrderStatus.PREPARING)

        fun qrCandidate(o: Order, since: Long) =
            o.confirmedAt != null && o.confirmedAt >= since && o.customerConfirmedAt != null && o.status != OrderStatus.CANCELLED

        fun trackingCandidate(o: Order, since: Long): Boolean {
            val d = o.delivery ?: return false
            return (d.status == DeliveryStatus.BOOKED || d.status == DeliveryStatus.PICKED_UP) && (d.bookedAt ?: d.updatedAt) >= since
        }
    }
}
