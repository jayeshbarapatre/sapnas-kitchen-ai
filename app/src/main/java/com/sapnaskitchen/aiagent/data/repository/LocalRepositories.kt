package com.sapnaskitchen.aiagent.data.repository

import androidx.room.withTransaction
import com.sapnaskitchen.aiagent.core.format.startOfDay
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.dao.AuditDao
import com.sapnaskitchen.aiagent.database.dao.ConversationDao
import com.sapnaskitchen.aiagent.database.dao.CustomerDao
import com.sapnaskitchen.aiagent.database.dao.MenuDao
import com.sapnaskitchen.aiagent.database.dao.OrderDao
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderWithDetails
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.DeliveryBookingMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.Message
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

// ---------- Mapping ----------

private inline fun <reified E : Enum<E>> safeEnum(name: String, fallback: E): E =
    runCatching { enumValueOf<E>(name) }.getOrDefault(fallback)

internal fun OrderWithDetails.toDomain() = Order(
    id = order.id,
    orderNumber = order.orderNumber,
    customerName = order.customerName,
    customerPhone = order.customerPhone,
    deliveryAddress = order.deliveryAddress,
    status = safeEnum(order.status, OrderStatus.PENDING_APPROVAL),
    source = safeEnum(order.source, OrderSource.MANUAL),
    items = items.map { OrderItem(it.id, it.menuItemId, it.name, it.unitPricePaise, it.quantity) },
    subtotalPaise = order.subtotalPaise,
    deliveryFeePaise = order.deliveryFeePaise,
    totalPaise = order.totalPaise,
    notes = order.notes,
    estimatedDeliveryMinutes = order.estimatedDeliveryMinutes,
    createdAt = order.createdAt,
    updatedAt = order.updatedAt,
    delivery = delivery?.let {
        Delivery(
            orderId = it.orderId,
            mode = safeEnum(it.mode, DeliveryBookingMode.MANUAL),
            status = safeEnum(it.status, DeliveryStatus.NOT_BOOKED),
            porterReference = it.porterReference,
            driverName = it.driverName,
            driverPhone = it.driverPhone,
            farePaise = it.farePaise,
            updatedAt = it.updatedAt,
            bookedAt = it.bookedAt,
        )
    },
    needsManualReview = order.needsManualReview,
    receivedWhileClosed = order.receivedWhileClosed,
)

private fun MenuItemEntity.toDomain() =
    MenuItem(id, name, description, category, pricePaise, isVeg, isAvailable, prepTimeMinutes)

private fun ConversationEntity.toDomain() =
    Conversation(id, customerPhone, customerName, lastMessagePreview, lastMessageAt, unreadCount, createdAt, aiEnabled)

// ---------- Orders ----------

@Singleton
class OrderRepositoryImpl @Inject constructor(
    private val db: SkDatabase,
    private val orderDao: OrderDao,
    private val customerDao: CustomerDao,
    private val clock: Clock,
) : OrderRepository {

    override fun observeOrders(): Flow<List<Order>> = orderDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeOrder(id: Long): Flow<Order?> = orderDao.observe(id).map { it?.toDomain() }

    override fun observeOrdersWithStatus(statuses: List<OrderStatus>): Flow<List<Order>> =
        orderDao.observeByStatus(statuses.map { it.name }).map { list -> list.map { it.toDomain() } }

    override fun observeOrdersCreatedSince(since: Long): Flow<List<Order>> =
        orderDao.observeSince(since).map { list -> list.map { it.toDomain() } }

    override suspend fun getOrder(id: Long): Order? = orderDao.get(id)?.toDomain()

    override fun observeDashboardStats(since: Long): Flow<DashboardStats> = orderDao.observeDashboardStats(since).map {
        DashboardStats(
            enquiries = it.enquiries, ordersToday = it.ordersToday, pendingApproval = it.pendingApproval,
            confirmed = it.confirmed, preparing = it.preparing, ready = it.ready, outForDelivery = it.outForDelivery,
            porterBookings = it.porterBookings, deliveredToday = it.deliveredToday, manualReview = it.manualReview,
            revenueTodayPaise = it.revenueTodayPaise, activeOrders = it.activeOrders,
        )
    }

    override suspend fun setManualReview(id: Long, flag: Boolean) = orderDao.setManualReview(id, flag, clock.now())

    override suspend fun createOrder(
        request: NewOrderRequest,
        initialStatus: OrderStatus,
        estimatedMinutes: Int,
        receivedWhileClosed: Boolean,
    ): Long {
        val now = clock.now()
        return db.withTransaction {
            val existing = customerDao.findByPhone(request.customerPhone)
            val customerId = if (existing == null) {
                customerDao.insert(
                    CustomerEntity(
                        name = request.customerName, phone = request.customerPhone,
                        address = request.deliveryAddress, createdAt = now, updatedAt = now,
                    ),
                )
            } else {
                customerDao.update(existing.id, request.customerName, request.deliveryAddress, now)
                existing.id
            }
            val todayCount = orderDao.countSince(startOfDay(now))
            val number = "SK-" + SimpleDateFormat("yyMMdd", Locale.US).format(Date(now)) +
                "-" + (todayCount + 1).toString().padStart(3, '0')
            val subtotal = request.items.sumOf { it.lineTotalPaise }
            val orderId = orderDao.insert(
                OrderEntity(
                    orderNumber = number,
                    customerId = customerId,
                    customerName = request.customerName,
                    customerPhone = request.customerPhone,
                    deliveryAddress = request.deliveryAddress,
                    status = initialStatus.name,
                    source = OrderSource.MANUAL.name,
                    subtotalPaise = subtotal,
                    deliveryFeePaise = request.deliveryFeePaise,
                    totalPaise = subtotal + request.deliveryFeePaise,
                    notes = request.notes,
                    estimatedDeliveryMinutes = estimatedMinutes,
                    createdAt = now,
                    updatedAt = now,
                    needsManualReview = receivedWhileClosed,
                    receivedWhileClosed = receivedWhileClosed,
                ),
            )
            orderDao.insertItems(
                request.items.map {
                    OrderItemEntity(orderId = orderId, menuItemId = it.menuItemId, name = it.name,
                        unitPricePaise = it.unitPricePaise, quantity = it.quantity)
                },
            )
            orderId
        }
    }

    override suspend fun updateStatus(id: Long, status: OrderStatus) =
        orderDao.updateStatus(id, status.name, clock.now())

    override suspend fun upsertDelivery(delivery: Delivery) = orderDao.upsertDelivery(
        DeliveryEntity(
            orderId = delivery.orderId,
            mode = delivery.mode.name,
            status = delivery.status.name,
            porterReference = delivery.porterReference,
            driverName = delivery.driverName,
            driverPhone = delivery.driverPhone,
            farePaise = delivery.farePaise,
            updatedAt = delivery.updatedAt,
            bookedAt = delivery.bookedAt,
        ),
    )
}

// ---------- Menu ----------

@Singleton
class MenuRepositoryImpl @Inject constructor(
    private val dao: MenuDao,
    private val clock: Clock,
) : MenuRepository {
    override fun observeMenu(): Flow<List<MenuItem>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun upsert(item: MenuItem): Long {
        val now = clock.now()
        val createdAt = if (item.id == 0L) now else dao.get(item.id)?.createdAt ?: now
        val rowId = dao.upsert(
            MenuItemEntity(
                id = item.id, name = item.name.trim(), description = item.description.trim(),
                category = item.category.trim(), pricePaise = item.pricePaise, isVeg = item.isVeg,
                isAvailable = item.isAvailable, prepTimeMinutes = item.prepTimeMinutes,
                createdAt = createdAt, updatedAt = now,
            ),
        )
        return if (item.id != 0L) item.id else rowId
    }

    override suspend fun setAvailability(id: Long, available: Boolean) = dao.setAvailability(id, available, clock.now())

    override suspend fun delete(id: Long) = dao.delete(id)
}

// ---------- Conversations ----------

@Singleton
class ConversationRepositoryImpl @Inject constructor(
    private val dao: ConversationDao,
    private val clock: Clock,
) : ConversationRepository {
    override fun observeConversations(): Flow<List<Conversation>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeConversation(id: Long): Flow<Conversation?> = dao.observe(id).map { it?.toDomain() }

    override fun observeMessages(conversationId: Long): Flow<List<Message>> =
        dao.observeMessages(conversationId).map { list ->
            list.map {
                Message(it.id, it.conversationId, safeEnum(it.direction, MessageDirection.NOTE), it.body, it.createdAt)
            }
        }

    override suspend fun findOrCreate(phoneE164: String, name: String): Long {
        dao.findByPhone(phoneE164)?.let { return it.id }
        return dao.insert(
            ConversationEntity(
                customerPhone = phoneE164,
                customerName = name.trim(),
                lastMessagePreview = "",
                lastMessageAt = clock.now(),
                unreadCount = 0,
                createdAt = clock.now(),
            ),
        )
    }

    override suspend fun addNote(conversationId: Long, body: String) {
        val now = clock.now()
        dao.insertMessage(MessageEntity(conversationId = conversationId, direction = MessageDirection.NOTE.name, body = body.trim(), createdAt = now))
        dao.updatePreview(conversationId, "Note: " + body.trim().take(80), now)
    }

    override suspend fun markRead(conversationId: Long) = dao.markRead(conversationId)

    override suspend fun setAiEnabled(conversationId: Long, enabled: Boolean) = dao.setAiEnabled(conversationId, enabled)
}

// ---------- Audit ----------

@Singleton
class AuditRepositoryImpl @Inject constructor(
    private val dao: AuditDao,
    private val clock: Clock,
) : AuditRepository {
    override fun observeRecent(limit: Int): Flow<List<AuditEntry>> = dao.observeRecent(limit).map { list ->
        list.map { AuditEntry(it.id, it.timestamp, safeEnum(it.category, AuditCategory.SYSTEM), it.action, it.details) }
    }

    override suspend fun log(category: AuditCategory, action: String, details: String) {
        val now = clock.now()
        dao.insert(AuditLogEntity(timestamp = now, category = category.name, action = action, details = details))
        // Keep the local log bounded: 180 days.
        dao.deleteOlderThan(now - 180L * 86_400_000L)
    }
}
