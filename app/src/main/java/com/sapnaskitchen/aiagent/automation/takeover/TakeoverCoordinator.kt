package com.sapnaskitchen.aiagent.automation.takeover

import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.model.TakeoverIncident
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates the 10-state Human-in-the-Loop AI Takeover state machine, backend controller locking,
 * duplicate incident protection, and critical owner takeover alerts.
 */
@Singleton
class TakeoverCoordinator @Inject constructor(
    private val conversations: ConversationRepository,
    private val takeovers: TakeoverRepository,
    private val orders: OrderRepository,
    private val notifications: OwnerNotificationEngine,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    private val lockMutex = Mutex()

    /**
     * Triggers human takeover for a conversation/order incident.
     * - Prevents duplicate takeover alerts for the same unresolved [incidentKey].
     * - Immediately pauses AI replies (`manualTakeover = true`) and sets workflow state.
     * - Emits a critical Owner Notification with customer phone, Order ID, reason, last message, and last step.
     */
    suspend fun triggerTakeover(
        conversationId: Long,
        reason: TakeoverReason,
        reasonDetail: String,
        lastCustomerMessage: String,
        lastCompletedStep: String,
        requiredAction: String,
        orderId: Long? = null,
        incidentKey: String = "conv:$conversationId:${reason.name}:${orderId ?: 0L}",
        isSystemError: Boolean = false,
    ): Long? = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return null
        val order = orderId?.let { orders.getOrder(it) } ?: conv.linkedOrderId?.let { orders.getOrder(it) }
        val targetState = if (isSystemError) ConversationWorkflowState.SYSTEM_ERROR else ConversationWorkflowState.NEEDS_HUMAN
        val now = clock.now()

        // Pause AI immediately and record workflow context.
        conversations.setTakeover(conversationId, true)
        conversations.updateWorkflowState(
            conversationId = conversationId,
            state = targetState,
            reason = "${reason.label}${if (reasonDetail.isNotBlank()) ": $reasonDetail" else ""}",
            lastStep = lastCompletedStep,
            incidentKey = incidentKey,
            orderId = order?.id,
        )

        // Duplicate incident protection: if an unresolved incident with same incidentKey (or same active conversation) exists, increment counter instead of re-alerting.
        val existingByKey = takeovers.findByIncidentKey(incidentKey)
        if (existingByKey != null && existingByKey.state != ConversationWorkflowState.RESOLVED) {
            takeovers.update(existingByKey.copy(escalatedCount = existingByKey.escalatedCount + 1, updatedAt = now))
            return existingByKey.id
        }
        val activeConvIncident = takeovers.activeForConversation(conversationId)
        if (activeConvIncident != null && activeConvIncident.reason == reason) {
            takeovers.update(
                activeConvIncident.copy(
                    reasonDetail = reasonDetail,
                    lastCustomerMessage = lastCustomerMessage.ifBlank { activeConvIncident.lastCustomerMessage },
                    lastCompletedStep = lastCompletedStep.ifBlank { activeConvIncident.lastCompletedStep },
                    escalatedCount = activeConvIncident.escalatedCount + 1,
                    updatedAt = now,
                ),
            )
            return activeConvIncident.id
        }

        val uniqueIncidentKey = if (existingByKey != null) "$incidentKey:$now" else incidentKey
        val incident = TakeoverIncident(
            incidentKey = uniqueIncidentKey,
            conversationId = conversationId,
            customerPhone = conv.customerPhone,
            customerName = conv.customerName,
            orderId = order?.id,
            orderNumber = order?.orderNumber,
            state = targetState,
            reason = reason,
            reasonDetail = reasonDetail,
            lastCustomerMessage = lastCustomerMessage,
            lastCompletedStep = lastCompletedStep.ifBlank { "Message received" },
            requiredAction = requiredAction,
            createdAt = now,
            updatedAt = now,
        )
        val incidentId = takeovers.insertIfAbsent(incident) ?: return null
        audit.log(
            AuditCategory.TAKEOVER,
            "AI Takeover triggered (${conv.customerName})",
            "Reason: ${reason.label} | Order: ${order?.orderNumber ?: "N/A"} | $reasonDetail",
        )
        notifications.emitTakeoverAlert(
            incidentKey = uniqueIncidentKey,
            conversationId = conversationId,
            customerPhone = conv.customerPhone,
            customerName = conv.customerName,
            reason = reason,
            reasonDetail = reasonDetail,
            lastCustomerMessage = lastCustomerMessage,
            lastCompletedStep = lastCompletedStep,
            requiredAction = requiredAction,
            orderId = order?.id,
            orderNumber = order?.orderNumber,
        )
        incidentId
    }

    /** Marks a conversation AI_UNCERTAIN without locking out AI yet unless attempt >= 2. */
    suspend fun recordAiUncertainty(
        conversationId: Long,
        lastCustomerMessage: String,
        detail: String,
        lastCompletedStep: String,
        orderId: Long? = null,
    ): Boolean = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return false
        val attempts = conv.failedUnderstandCount + 1
        conversations.setFailedUnderstandCount(conversationId, attempts)
        conversations.setWorkflowStateOnly(conversationId, ConversationWorkflowState.AI_UNCERTAIN)
        if (attempts >= 2) {
            return@withLock false // caller invokes triggerTakeover outside mutex (mutex is non-reentrant)
        }
        audit.log(AuditCategory.AI, "AI uncertainty attempt #$attempts", "${conv.customerName}: $detail")
        true
    }

    suspend fun clearUncertainty(conversationId: Long) {
        conversations.setFailedUnderstandCount(conversationId, 0)
    }

    /** Human agent/owner explicitly takes control. Backend-enforced lock prevents AI replies. */
    suspend fun takeOver(conversationId: Long, actorName: String = "Owner"): ActionResult = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return ActionResult.Blocked("Conversation not found.")
        val now = clock.now()
        if (conv.lockHeldBy(now) == SendLockHolder.AI) {
            return ActionResult.Blocked("AI is currently processing a turn; retry in a moment.")
        }
        conversations.ownerTakeOver(conversationId, actorName, now + HUMAN_LOCK_MS)
        takeovers.activeForConversation(conversationId)?.let { inc ->
            takeovers.update(
                inc.copy(
                    state = ConversationWorkflowState.HUMAN_HANDLING,
                    takenOverBy = actorName,
                    takenOverAt = inc.takenOverAt ?: now,
                    updatedAt = now,
                ),
            )
        }
        audit.log(AuditCategory.TAKEOVER, "Human took over ${conv.customerName}", "By: $actorName")
        ActionResult.Success
    }

    suspend fun assignToAgent(conversationId: Long, agentName: String): ActionResult = lockMutex.withLock {
        val clean = agentName.trim()
        if (clean.isEmpty()) return ActionResult.Blocked("Enter an agent name.")
        val conv = conversations.getConversation(conversationId) ?: return ActionResult.Blocked("Conversation not found.")
        val now = clock.now()
        conversations.assignAgent(conversationId, clean)
        takeovers.activeForConversation(conversationId)?.let { inc ->
            takeovers.update(inc.copy(state = ConversationWorkflowState.HUMAN_ASSIGNED, assignedAgent = clean, updatedAt = now))
        }
        audit.log(AuditCategory.TAKEOVER, "Conversation assigned to $clean", "${conv.customerName} (${conv.customerPhone})")
        ActionResult.Success
    }

    suspend fun markWaitingForCustomer(conversationId: Long, actorName: String = "Owner"): ActionResult = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return ActionResult.Blocked("Conversation not found.")
        val now = clock.now()
        conversations.setWorkflowStateOnly(conversationId, ConversationWorkflowState.WAITING_FOR_CUSTOMER)
        takeovers.activeForConversation(conversationId)?.let { inc ->
            takeovers.update(inc.copy(state = ConversationWorkflowState.WAITING_FOR_CUSTOMER, updatedAt = now))
        }
        audit.log(AuditCategory.TAKEOVER, "Waiting for customer (${conv.customerName})", "By: $actorName")
        ActionResult.Success
    }

    suspend fun resolve(conversationId: Long, actorName: String = "Owner"): ActionResult = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return ActionResult.Blocked("Conversation not found.")
        val now = clock.now()
        conversations.setWorkflowStateOnly(conversationId, ConversationWorkflowState.RESOLVED)
        takeovers.activeForConversation(conversationId)?.let { inc ->
            takeovers.update(inc.copy(state = ConversationWorkflowState.RESOLVED, resolvedBy = actorName, resolvedAt = now, updatedAt = now))
        }
        audit.log(AuditCategory.TAKEOVER, "Takeover resolved for ${conv.customerName}", "Resolved by: $actorName")
        ActionResult.Success
    }

    /**
     * Explicit authorized AI handback. AI NEVER resumes on its own while in human-controlled states.
     */
    suspend fun resumeAi(conversationId: Long, authorizedBy: String = "Owner"): ActionResult = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return ActionResult.Blocked("Conversation not found.")
        val now = clock.now()
        conversations.setTakeover(conversationId, false)
        conversations.setAiEnabled(conversationId, true)
        conversations.setSendLock(conversationId, SendLockHolder.NONE, 0L)
        conversations.setFailedUnderstandCount(conversationId, 0)
        if (conv.agentState.contains("ESCALATED")) conversations.setAgentState(conversationId, "")
        conversations.updateWorkflowState(
            conversationId = conversationId,
            state = ConversationWorkflowState.AI_RESUMED,
            reason = "",
            lastStep = "AI resumed by $authorizedBy",
            incidentKey = null,
            orderId = conv.linkedOrderId,
        )
        // Resolve any open incident when AI is explicitly handed back control.
        takeovers.activeForConversation(conversationId)?.let { inc ->
            takeovers.update(
                inc.copy(
                    state = ConversationWorkflowState.RESOLVED,
                    resolvedBy = authorizedBy,
                    resolvedAt = now,
                    updatedAt = now,
                ),
            )
        }
        audit.log(AuditCategory.TAKEOVER, "AI resumed for ${conv.customerName}", "Authorized by: $authorizedBy")
        ActionResult.Success
    }

    /** Ensures AI can hold an exclusive lock only when no human controls the conversation. */
    suspend fun tryAcquireAiLock(conversationId: Long): ActionResult = lockMutex.withLock {
        val conv = conversations.getConversation(conversationId) ?: return ActionResult.Blocked("Chat not found")
        val now = clock.now()
        when {
            !conv.aiEnabled -> return ActionResult.Blocked("AI is disabled for this conversation")
            conv.manualTakeover -> return ActionResult.Blocked("Conversation is under human takeover")
            conv.workflowState.isHumanControlled -> return ActionResult.Blocked("State is ${conv.workflowState.label}")
            conv.lockHeldBy(now) == SendLockHolder.OWNER -> return ActionResult.Blocked("Human agent holds send lock")
            conv.lockHeldBy(now) == SendLockHolder.AI -> return ActionResult.Blocked("AI already processing this chat")
        }
        conversations.setSendLock(conversationId, SendLockHolder.AI, now + AI_LOCK_MS)
        conversations.setWorkflowStateOnly(conversationId, ConversationWorkflowState.AI_PROCESSING)
        ActionResult.Success
    }

    suspend fun releaseAiLock(conversationId: Long, nextState: ConversationWorkflowState? = null) {
        conversations.setSendLock(conversationId, SendLockHolder.NONE, 0L)
        nextState?.let { conversations.setWorkflowStateOnly(conversationId, it) }
    }

    companion object {
        const val AI_LOCK_MS = 60_000L
        const val HUMAN_LOCK_MS = 30 * 60_000L
    }
}
