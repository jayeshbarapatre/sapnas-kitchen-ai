package com.sapnaskitchen.aiagent.domain.repository

import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.model.PaymentRecord
import com.sapnaskitchen.aiagent.domain.model.TakeoverIncident
import kotlinx.coroutines.flow.Flow

interface PaymentRepository {
    fun observeAll(): Flow<List<PaymentRecord>>
    fun observeForOrder(orderId: Long): Flow<List<PaymentRecord>>
    suspend fun latestForOrder(orderId: Long): PaymentRecord?
    suspend fun findByDedupeKey(key: String): PaymentRecord?
    suspend fun findByGatewayTxId(txId: String): PaymentRecord?
    suspend fun insert(record: PaymentRecord): Long
    suspend fun update(record: PaymentRecord)
    suspend fun updateOrderPayment(
        orderId: Long,
        paymentStatus: OrderPaymentStatus,
        paidAmountPaise: Long,
        verifiedAt: Long?,
        reference: String?,
    )
}

interface OwnerNotificationRepository {
    fun observeAll(limit: Int = 200): Flow<List<OwnerNotification>>
    fun observeUnreadCount(): Flow<Int>
    fun observeCriticalUnreadCount(): Flow<Int>
    suspend fun findByEventKey(eventKey: String): OwnerNotification?
    suspend fun retryable(): List<OwnerNotification>
    /** Returns inserted row id, or null if [notification.eventKey] already exists (deduplicated). */
    suspend fun insertIfAbsent(notification: OwnerNotification): Long?
    suspend fun markRead(id: Long)
    suspend fun markAllRead()
    suspend fun updateDelivery(id: Long, status: NotificationDeliveryStatus, error: String?, retryCount: Int)
}

interface TakeoverRepository {
    fun observeAll(): Flow<List<TakeoverIncident>>
    fun observeActiveCount(): Flow<Int>
    suspend fun activeForConversation(conversationId: Long): TakeoverIncident?
    suspend fun latestForConversation(conversationId: Long): TakeoverIncident?
    suspend fun findByIncidentKey(key: String): TakeoverIncident?
    /** Returns inserted row id, or null if [incident.incidentKey] already exists. */
    suspend fun insertIfAbsent(incident: TakeoverIncident): Long?
    suspend fun update(incident: TakeoverIncident)
}
