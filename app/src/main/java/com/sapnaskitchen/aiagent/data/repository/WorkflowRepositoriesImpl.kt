package com.sapnaskitchen.aiagent.data.repository

import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.dao.OrderDao
import com.sapnaskitchen.aiagent.database.dao.OwnerNotificationDao
import com.sapnaskitchen.aiagent.database.dao.PaymentDao
import com.sapnaskitchen.aiagent.database.dao.TakeoverDao
import com.sapnaskitchen.aiagent.database.entity.OwnerNotificationEntity
import com.sapnaskitchen.aiagent.database.entity.PaymentRecordEntity
import com.sapnaskitchen.aiagent.database.entity.TakeoverIncidentEntity
import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.NotificationCategory
import com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.NotificationPriority
import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.PaymentMethod
import com.sapnaskitchen.aiagent.domain.model.PaymentRecord
import com.sapnaskitchen.aiagent.domain.model.PaymentRecordStatus
import com.sapnaskitchen.aiagent.domain.model.TakeoverIncident
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository
import com.sapnaskitchen.aiagent.domain.repository.PaymentRepository
import com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private fun PaymentRecordEntity.toDomain() = PaymentRecord(
    id = id, orderId = orderId, orderNumber = orderNumber, customerPhone = customerPhone,
    amountPaise = amountPaise,
    method = safeEnum(method, PaymentMethod.UPI_QR),
    status = safeEnum(status, PaymentRecordStatus.PENDING),
    gatewayTransactionId = gatewayTransactionId, qrPayload = qrPayload, screenshotNote = screenshotNote,
    dedupeKey = dedupeKey, failureReason = failureReason, verifiedAt = verifiedAt, verifiedBy = verifiedBy,
    createdAt = createdAt, updatedAt = updatedAt,
)

private fun PaymentRecord.toEntity() = PaymentRecordEntity(
    id = id, orderId = orderId, orderNumber = orderNumber, customerPhone = customerPhone,
    amountPaise = amountPaise, method = method.name, status = status.name,
    gatewayTransactionId = gatewayTransactionId, qrPayload = qrPayload, screenshotNote = screenshotNote,
    dedupeKey = dedupeKey, failureReason = failureReason, verifiedAt = verifiedAt, verifiedBy = verifiedBy,
    createdAt = createdAt, updatedAt = updatedAt,
)

private fun OwnerNotificationEntity.toDomain() = OwnerNotification(
    id = id, eventKey = eventKey,
    category = safeEnum(category, NotificationCategory.ORDER),
    eventType = safeEnum(eventType, OwnerNotificationType.NEW_ORDER_RECEIVED),
    priority = safeEnum(priority, NotificationPriority.NORMAL),
    title = title, body = body, orderId = orderId, orderNumber = orderNumber,
    conversationId = conversationId, customerPhone = customerPhone, statusLabel = statusLabel,
    amountPaise = amountPaise, takeoverReason = takeoverReason,
    lastCustomerMessage = lastCustomerMessage, lastCompletedStep = lastCompletedStep,
    requiredAction = requiredAction, isRead = isRead,
    deliveryStatus = safeEnum(deliveryStatus, NotificationDeliveryStatus.LOCAL_POSTED),
    deliveryError = deliveryError, retryCount = retryCount,
    createdAt = createdAt, updatedAt = updatedAt,
)

private fun OwnerNotification.toEntity() = OwnerNotificationEntity(
    id = id, eventKey = eventKey, category = category.name, eventType = eventType.name, priority = priority.name,
    title = title, body = body, orderId = orderId, orderNumber = orderNumber,
    conversationId = conversationId, customerPhone = customerPhone, statusLabel = statusLabel,
    amountPaise = amountPaise, takeoverReason = takeoverReason,
    lastCustomerMessage = lastCustomerMessage, lastCompletedStep = lastCompletedStep,
    requiredAction = requiredAction, isRead = isRead, deliveryStatus = deliveryStatus.name,
    deliveryError = deliveryError, retryCount = retryCount,
    createdAt = createdAt, updatedAt = updatedAt,
)

private fun TakeoverIncidentEntity.toDomain() = TakeoverIncident(
    id = id, incidentKey = incidentKey, conversationId = conversationId, customerPhone = customerPhone,
    customerName = customerName, orderId = orderId, orderNumber = orderNumber,
    state = ConversationWorkflowState.fromStored(state),
    reason = TakeoverReason.fromStored(reason),
    reasonDetail = reasonDetail, lastCustomerMessage = lastCustomerMessage,
    lastCompletedStep = lastCompletedStep, requiredAction = requiredAction,
    assignedAgent = assignedAgent, takenOverBy = takenOverBy, takenOverAt = takenOverAt,
    resolvedBy = resolvedBy, resolvedAt = resolvedAt, escalatedCount = escalatedCount,
    createdAt = createdAt, updatedAt = updatedAt,
)

private fun TakeoverIncident.toEntity() = TakeoverIncidentEntity(
    id = id, incidentKey = incidentKey, conversationId = conversationId, customerPhone = customerPhone,
    customerName = customerName, orderId = orderId, orderNumber = orderNumber,
    state = state.name, reason = reason.name, reasonDetail = reasonDetail,
    lastCustomerMessage = lastCustomerMessage, lastCompletedStep = lastCompletedStep,
    requiredAction = requiredAction, assignedAgent = assignedAgent, takenOverBy = takenOverBy,
    takenOverAt = takenOverAt, resolvedBy = resolvedBy, resolvedAt = resolvedAt,
    escalatedCount = escalatedCount, createdAt = createdAt, updatedAt = updatedAt,
)

@Singleton
class PaymentRepositoryImpl @Inject constructor(
    private val dao: PaymentDao,
    private val orderDao: OrderDao,
    private val clock: Clock,
) : PaymentRepository {
    override fun observeAll(): Flow<List<PaymentRecord>> = dao.observeAll().map { it.map(PaymentRecordEntity::toDomain) }
    override fun observeForOrder(orderId: Long): Flow<List<PaymentRecord>> = dao.observeForOrder(orderId).map { it.map(PaymentRecordEntity::toDomain) }
    override suspend fun latestForOrder(orderId: Long): PaymentRecord? = dao.latestForOrder(orderId)?.toDomain()
    override suspend fun findByDedupeKey(key: String): PaymentRecord? = dao.findByDedupeKey(key)?.toDomain()
    override suspend fun findByGatewayTxId(txId: String): PaymentRecord? = dao.findByGatewayTxId(txId)?.toDomain()
    override suspend fun insert(record: PaymentRecord): Long = dao.insert(record.toEntity())
    override suspend fun update(record: PaymentRecord) = dao.update(record.toEntity())
    override suspend fun updateOrderPayment(
        orderId: Long,
        paymentStatus: OrderPaymentStatus,
        paidAmountPaise: Long,
        verifiedAt: Long?,
        reference: String?,
    ) = orderDao.updatePayment(orderId, paymentStatus.name, paidAmountPaise, verifiedAt, reference, clock.now())
}

@Singleton
class OwnerNotificationRepositoryImpl @Inject constructor(
    private val dao: OwnerNotificationDao,
    private val clock: Clock,
) : OwnerNotificationRepository {
    override fun observeAll(limit: Int): Flow<List<OwnerNotification>> = dao.observeAll(limit).map { it.map(OwnerNotificationEntity::toDomain) }
    override fun observeUnreadCount(): Flow<Int> = dao.observeUnreadCount()
    override fun observeCriticalUnreadCount(): Flow<Int> = dao.observeCriticalUnreadCount()
    override suspend fun findByEventKey(eventKey: String): OwnerNotification? = dao.findByEventKey(eventKey)?.toDomain()
    override suspend fun retryable(): List<OwnerNotification> = dao.retryable().map { it.toDomain() }
    override suspend fun insertIfAbsent(notification: OwnerNotification): Long? {
        val id = dao.insert(notification.toEntity())
        return id.takeIf { it != -1L }
    }
    override suspend fun markRead(id: Long) = dao.markRead(id, clock.now())
    override suspend fun markAllRead() = dao.markAllRead(clock.now())
    override suspend fun updateDelivery(id: Long, status: NotificationDeliveryStatus, error: String?, retryCount: Int) =
        dao.updateDelivery(id, status.name, error, retryCount, clock.now())
}

@Singleton
class TakeoverRepositoryImpl @Inject constructor(
    private val dao: TakeoverDao,
) : TakeoverRepository {
    override fun observeAll(): Flow<List<TakeoverIncident>> = dao.observeAll().map { it.map(TakeoverIncidentEntity::toDomain) }
    override fun observeActiveCount(): Flow<Int> = dao.observeActiveCount()
    override suspend fun activeForConversation(conversationId: Long): TakeoverIncident? = dao.activeForConversation(conversationId)?.toDomain()
    override suspend fun latestForConversation(conversationId: Long): TakeoverIncident? = dao.latestForConversation(conversationId)?.toDomain()
    override suspend fun findByIncidentKey(key: String): TakeoverIncident? = dao.findByIncidentKey(key)?.toDomain()
    override suspend fun insertIfAbsent(incident: TakeoverIncident): Long? {
        val id = dao.insert(incident.toEntity())
        return id.takeIf { it != -1L }
    }
    override suspend fun update(incident: TakeoverIncident) = dao.update(incident.toEntity())
}
