package com.sapnaskitchen.aiagent.automation.notifications

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Monitors operational SLAs & stuck workflows:
 * - Orders pending customer/owner/chef action beyond `chefTimeoutMinutes` -> ORDER_PENDING_DELAYED + Takeover alert
 * - Conversations stuck in AI_PROCESSING beyond 2 minutes -> WORKFLOW_TIMEOUT + SYSTEM_ERROR takeover
 * - Retries failed FCM notification deliveries when network returns
 */
@Singleton
class WorkflowWatchdogRunner @Inject constructor(
    private val orders: OrderRepository,
    private val conversations: ConversationRepository,
    private val settingsRepository: SettingsRepository,
    private val notifications: OwnerNotificationEngine,
    private val takeover: TakeoverCoordinator,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    data class WatchdogSummary(
        val delayedOrdersFlagged: Int,
        val timedOutWorkflowsFlagged: Int,
        val retriedNotifications: Int,
    )

    suspend fun runOnce(nowOverride: Long? = null): WatchdogSummary {
        val now = nowOverride ?: clock.now()
        val settings = settingsRepository.settings.first()
        val timeoutMs = settings.notifications.chefTimeoutMinutes.coerceAtLeast(1) * 60_000L

        // Snapshot before order checks: a chef-timeout takeover below changes the chat state, and a stuck
        // AI_PROCESSING lock must still be detected and released.
        val convs = conversations.observeConversations().first()

        var delayedCount = 0
        val waitingOrders = orders.ordersWithStatus(
            listOf(
                OrderStatus.PENDING_OWNER_CONFIRMATION,
                OrderStatus.CONFIRMED,
                OrderStatus.SENT_TO_KITCHEN,
                OrderStatus.PREPARING,
            ),
        )
        for (order in waitingOrders) {
            val ageMs = now - order.updatedAt
            if (ageMs >= timeoutMs) {
                delayedCount++
                val mins = (ageMs / 60_000L).coerceAtLeast(1)
                notifications.emitOrderNotification(
                    type = OwnerNotificationType.ORDER_PENDING_DELAYED,
                    order = order,
                    detail = "Order stuck in ${order.status.label} for ${mins}m (threshold ${settings.notifications.chefTimeoutMinutes}m)",
                    eventKey = "delay:${order.id}:${order.status.name}:${now / timeoutMs}",
                )
                order.conversationId?.let { cid ->
                    takeover.triggerTakeover(
                        conversationId = cid,
                        reason = TakeoverReason.CHEF_RESPONSE_TIMEOUT,
                        reasonDetail = "Pending in ${order.status.label} for ${mins}m",
                        lastCustomerMessage = "",
                        lastCompletedStep = "Order ${order.orderNumber} (${order.status.label})",
                        requiredAction = "Follow up with kitchen/customer for ${order.orderNumber}",
                        orderId = order.id,
                        incidentKey = "chef-timeout:${order.id}",
                    )
                }
            }
        }

        var workflowTimeouts = 0
        for (conv in convs) {
            if (conv.workflowState == ConversationWorkflowState.AI_PROCESSING && now - conv.lastMessageAt > AI_PROCESSING_TIMEOUT_MS) {
                workflowTimeouts++
                takeover.releaseAiLock(conv.id, ConversationWorkflowState.SYSTEM_ERROR)
                takeover.triggerTakeover(
                    conversationId = conv.id,
                    reason = TakeoverReason.WORKFLOW_TIMEOUT,
                    reasonDetail = "AI processing lock exceeded timeout",
                    lastCustomerMessage = conv.lastMessagePreview,
                    lastCompletedStep = conv.lastCompletedStep.ifBlank { "AI processing" },
                    requiredAction = "Review chat and reply manually on WhatsApp",
                    orderId = conv.linkedOrderId,
                    incidentKey = "ai-timeout:${conv.id}",
                    isSystemError = true,
                )
            }
        }

        val retried = notifications.retryFailedFcmDeliveries()
        if (delayedCount > 0 || workflowTimeouts > 0) {
            audit.log(
                AuditCategory.SYSTEM,
                "Watchdog check completed",
                "Delayed orders: $delayedCount, Workflow timeouts: $workflowTimeouts, Notification retries: $retried",
            )
        }
        return WatchdogSummary(delayedCount, workflowTimeouts, retried)
    }

    companion object {
        const val AI_PROCESSING_TIMEOUT_MS = 120_000L
    }
}

@HiltWorker
class WorkflowWatchdogWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val runner: WorkflowWatchdogRunner,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runner.runOnce()
        return Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "sk_workflow_watchdog"
    }
}

@Singleton
class WatchdogScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    fun ensureScheduled() {
        val req = PeriodicWorkRequestBuilder<WorkflowWatchdogWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WorkflowWatchdogWorker.UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
    }
}
