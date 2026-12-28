package com.sapnaskitchen.aiagent.data.repository

import androidx.room.withTransaction
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.dao.AuditDao
import com.sapnaskitchen.aiagent.database.dao.ConversationDao
import com.sapnaskitchen.aiagent.database.dao.CustomerDao
import com.sapnaskitchen.aiagent.database.dao.CustomerRow
import com.sapnaskitchen.aiagent.database.dao.EventDao
import com.sapnaskitchen.aiagent.database.dao.MenuDao
import com.sapnaskitchen.aiagent.database.dao.OrderDao
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.AutomationEventEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerAddressEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryBookingEntity
import com.sapnaskitchen.aiagent.database.entity.KitchenEventEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEventEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderWithDetails
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.AutomationEvent
import com.sapnaskitchen.aiagent.domain.model.AutomationEventStatus
import com.sapnaskitchen.aiagent.domain.model.MenuAddon
import com.sapnaskitchen.aiagent.domain.model.MenuVariant
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.Customer
import com.sapnaskitchen.aiagent.domain.model.CustomerAddress
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.DeliveryBookingMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryPaymentMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenEvent
import com.sapnaskitchen.aiagent.domain.model.KitchenEventType
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.Message
import com.sapnaskitchen.aiagent.domain.model.MessageAuthor
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderEvent
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.CustomerRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRemoval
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

internal inline fun <reified E : Enum<E>> safeEnum(name: String, fallback: E): E =
    runCatching { enumValueOf<E>(name) }.getOrDefault(fallback)

internal fun DeliveryBookingEntity.toDomain() = Delivery(
    id = id, orderId = orderId, attempt = attempt,
    mode = safeEnum(mode, DeliveryBookingMode.MANUAL),
    status = safeEnum(status, DeliveryStatus.NOT_BOOKED),
    porterReference = porterReference, driverName = driverName, driverPhone = driverPhone, farePaise = farePaise,
    updatedAt = updatedAt, bookedAt = bookedAt, pickupAddress = pickupAddress, dropAddress = dropAddress,
    dropLatitude = dropLatitude, dropLongitude = dropLongitude,
    paymentMode = safeEnum(paymentMode, DeliveryPaymentMode.NOT_RECORDED),
    failureReason = failureReason, createdAt = createdAt, trackingUrl = trackingUrl,
)

internal fun Delivery.toEntity() = DeliveryBookingEntity(
    id = id, orderId = orderId, attempt = attempt, mode = mode.name, status = status.name,
    porterReference = porterReference, driverName = driverName, driverPhone = driverPhone, farePaise = farePaise,
    pickupAddress = pickupAddress, dropAddress = dropAddress, dropLatitude = dropLatitude, dropLongitude = dropLongitude,
    paymentMode = paymentMode.name, failureReason = failureReason, createdAt = createdAt, updatedAt = updatedAt,
    bookedAt = bookedAt, trackingUrl = trackingUrl,
)

internal fun OrderWithDetails.toDomain() = Order(
    id = order.id,
    orderNumber = order.orderNumber,
    customerName = order.customerName,
    customerPhone = order.customerPhone,
    deliveryAddress = order.deliveryAddress,
    status = OrderStatus.fromStored(order.status),
    source = safeEnum(order.source, OrderSource.MANUAL),
    items = items.map { OrderItem(it.id, it.menuItemId, it.name, it.unitPricePaise, it.quantity, it.unitCostPaise) },
    subtotalPaise = order.subtotalPaise,
    deliveryFeePaise = order.deliveryFeePaise,
    totalPaise = order.totalPaise,
    notes = order.notes,
    estimatedDeliveryMinutes = order.estimatedDeliveryMinutes,
    createdAt = order.createdAt,
    updatedAt = order.updatedAt,
    deliveries = deliveries.map { it.toDomain() }.sortedBy { it.attempt },
    needsManualReview = order.needsManualReview,
    receivedWhileClosed = order.receivedWhileClosed,
    customerId = order.customerId,
    dropAddressId = order.dropAddressId,
    dropLatitude = order.dropLatitude,
    dropLongitude = order.dropLongitude,
    customerConfirmedAt = order.customerConfirmedAt,
    ownerApprovedAt = order.ownerApprovedAt,
    confirmedAt = order.confirmedAt,
    estimatedDeliveryAt = order.estimatedDeliveryAt,
    readyAt = order.readyAt,
    deliveredAt = order.deliveredAt,
    cancelledAt = order.cancelledAt,
    cancelReason = order.cancelReason,
    priorityRequested = order.priorityRequested,
    priorityNote = order.priorityNote,
    conversationId = order.conversationId,
    requestKey = order.requestKey,
    paymentStatus = safeEnum(order.paymentStatus, com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.UNPAID),
    paidAmountPaise = order.paidAmountPaise,
    paymentVerifiedAt = order.paymentVerifiedAt,
    paymentReference = order.paymentReference,
    discountPaise = order.discountPaise,
    paymentMethod = order.paymentMethod,
    area = order.area,
    orderAt = if (order.orderAt > 0) order.orderAt else order.createdAt,
)

private fun Order.toEntity(customerId: Long?) = OrderEntity(
    id = id, orderNumber = orderNumber, customerId = customerId, customerName = customerName,
    customerPhone = customerPhone, deliveryAddress = deliveryAddress, status = status.name, source = source.name,
    subtotalPaise = subtotalPaise, deliveryFeePaise = deliveryFeePaise, totalPaise = totalPaise, notes = notes,
    estimatedDeliveryMinutes = estimatedDeliveryMinutes, createdAt = createdAt, updatedAt = updatedAt,
    needsManualReview = needsManualReview, receivedWhileClosed = receivedWhileClosed, dropAddressId = dropAddressId,
    dropLatitude = dropLatitude, dropLongitude = dropLongitude, customerConfirmedAt = customerConfirmedAt,
    ownerApprovedAt = ownerApprovedAt, confirmedAt = confirmedAt, estimatedDeliveryAt = estimatedDeliveryAt,
    readyAt = readyAt, deliveredAt = deliveredAt, cancelledAt = cancelledAt, cancelReason = cancelReason,
    priorityRequested = priorityRequested, priorityNote = priorityNote, conversationId = conversationId,
    requestKey = requestKey, paymentStatus = paymentStatus.name, paidAmountPaise = paidAmountPaise,
    paymentVerifiedAt = paymentVerifiedAt, paymentReference = paymentReference,
    discountPaise = discountPaise, paymentMethod = paymentMethod, area = area, orderAt = orderAt,
)

private fun OrderEventEntity.toDomain() = OrderEvent(
    id, orderId, fromStatus?.let { OrderStatus.fromStored(it) }, OrderStatus.fromStored(toStatus), actor, note, at,
)

internal fun MenuItemEntity.toDomain(): MenuItem {
    val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    val parsedVariants = runCatching { json.decodeFromString<List<MenuVariant>>(variantsJson) }.getOrDefault(emptyList())
    val parsedAddons = runCatching { json.decodeFromString<List<MenuAddon>>(addonsJson) }.getOrDefault(emptyList())
    return MenuItem(
        id = id,
        name = name,
        description = description,
        category = category,
        pricePaise = pricePaise,
        isVeg = isVeg,
        isAvailable = isAvailable,
        prepTimeMinutes = prepTimeMinutes,
        isArchived = isArchived,
        photoUri = photoUri,
        variants = parsedVariants,
        addons = parsedAddons,
        availableUntil = availableUntil,
    )
}

private fun CustomerAddressEntity.toDomain() =
    CustomerAddress(id, customerId, label, address, latitude, longitude, isDefault, createdAt, updatedAt)

private fun CustomerRow.toDomain() = Customer(
    id = customer.id, name = customer.name, phone = customer.phone, notes = customer.notes,
    createdAt = customer.createdAt, updatedAt = customer.updatedAt,
    addresses = addresses.map { it.toDomain() }.sortedWith(compareByDescending<CustomerAddress> { it.isDefault }.thenByDescending { it.updatedAt }),
    orderCount = orderCount,
)

internal fun ConversationEntity.toDomain() = Conversation(
    id = id, customerPhone = customerPhone, customerName = customerName, lastMessagePreview = lastMessagePreview,
    lastMessageAt = lastMessageAt, unreadCount = unreadCount, createdAt = createdAt, aiEnabled = aiEnabled,
    manualTakeover = manualTakeover, takeoverAt = takeoverAt,
    sendLockHolder = safeEnum(sendLockHolder, SendLockHolder.NONE), sendLockUntil = sendLockUntil,
    notificationTitle = notificationTitle, agentState = agentState,
    workflowState = com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.fromStored(workflowState),
    failedUnderstandCount = failedUnderstandCount,
    takeoverReason = takeoverReason,
    assignedAgentName = assignedAgentName,
    takeoverBy = takeoverBy,
    lastCompletedStep = lastCompletedStep,
    activeIncidentKey = activeIncidentKey,
    linkedOrderId = linkedOrderId,
)

private fun MessageEntity.toDomain() = Message(
    id = id, conversationId = conversationId,
    direction = safeEnum(direction, MessageDirection.NOTE), body = body, createdAt = createdAt,
    author = safeEnum(author, MessageAuthor.NOTE), source = safeEnum(source, MessageSource.APP),
    outgoingState = safeEnum(outgoingState, OutgoingState.NONE),
)

// ---------- Orders ----------

@Singleton
class OrderRepositoryImpl @Inject constructor(
    private val db: SkDatabase,
    private val orderDao: OrderDao,
    private val customerDao: CustomerDao,
    private val clock: Clock,
) : OrderRepository {

    private fun Flow<List<OrderWithDetails>>.domain() = map { list -> list.map { it.toDomain() } }

    override fun observeOrders(): Flow<List<Order>> = orderDao.observeAll().domain()
    override fun observeOrder(id: Long): Flow<Order?> = orderDao.observe(id).map { it?.toDomain() }
    override fun observeOrdersWithStatus(statuses: List<OrderStatus>): Flow<List<Order>> =
        orderDao.observeByStatus(statuses.map { it.name }).domain()
    override fun observeOrdersCreatedSince(since: Long): Flow<List<Order>> = orderDao.observeSince(since).domain()
    override fun observeOrdersForPhone(phoneE164: String): Flow<List<Order>> = orderDao.observeForPhone(phoneE164).domain()
    override fun observeEvents(orderId: Long): Flow<List<OrderEvent>> =
        orderDao.observeEvents(orderId).map { list -> list.map { it.toDomain() } }

    override suspend fun getOrder(id: Long): Order? = orderDao.get(id)?.toDomain()
    override suspend fun findByRequestKey(key: String): Order? =
        orderDao.findByRequestKey(key)?.let { orderDao.get(it.id)?.toDomain() }
    override suspend fun findByOrderNumber(orderNumber: String): Order? =
        orderDao.findByOrderNumber(orderNumber)?.let { orderDao.get(it.id)?.toDomain() }
    override suspend fun recentActiveForPhone(phoneE164: String, since: Long): List<Order> =
        orderDao.recentActiveForPhone(phoneE164, since).map { it.toDomain() }
    override suspend fun ordersForPhoneWithStatus(phoneE164: String, statuses: Collection<OrderStatus>): List<Order> =
        orderDao.forPhoneWithStatus(phoneE164, statuses.map { it.name }).map { it.toDomain() }
    override suspend fun ordersWithStatus(statuses: Collection<OrderStatus>): List<Order> =
        orderDao.byStatus(statuses.map { it.name }).map { it.toDomain() }

    override fun observeDashboardStats(since: Long): Flow<DashboardStats> = orderDao.observeDashboardStats(since).map {
        DashboardStats(
            enquiries = it.enquiries, ordersToday = it.ordersToday, pendingApproval = it.pendingApproval,
            confirmed = it.confirmed, preparing = it.preparing, ready = it.ready, outForDelivery = it.outForDelivery,
            porterBookings = it.porterBookings, deliveredToday = it.deliveredToday, manualReview = it.manualReview,
            revenueTodayPaise = it.revenueTodayPaise, activeOrders = it.activeOrders,
            verifiedTurnoverTodayPaise = it.verifiedTurnoverTodayPaise,
            totalOrdersAllTime = it.totalOrdersAllTime,
            paidOrdersCount = it.paidOrdersCount,
            unpaidOrdersCount = it.unpaidOrdersCount,
            pendingOrdersCount = it.pendingOrdersCount,
            completedOrdersCount = it.completedOrdersCount,
            averageVerifiedOrderValuePaise = it.averageVerifiedOrderValuePaise,
        )
    }

    override suspend fun setManualReview(id: Long, flag: Boolean) = orderDao.setManualReview(id, flag, clock.now())

    override suspend fun createOrder(
        request: NewOrderRequest,
        initialStatus: OrderStatus,
        estimatedMinutes: Int,
        receivedWhileClosed: Boolean,
        actor: String,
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
            // The drop address is always stored against THIS customer. An address id belonging to someone else is ignored.
            val dropAddressId = resolveDropAddress(customerId, request, now)

            val prefix = "SK-" + SimpleDateFormat("yyMMdd", Locale.US).format(Date(now)) + "-"
            val number = prefix + (orderDao.countWithPrefix(prefix) + 1).toString().padStart(3, '0')
            val subtotal = request.items.sumOf { it.lineTotalPaise }
            val confirmedNow = initialStatus == OrderStatus.CONFIRMED
            val customerConfirmedAt = if (request.customerConfirmed) now else null
            val orderId = orderDao.insert(
                OrderEntity(
                    orderNumber = number,
                    customerId = customerId,
                    customerName = request.customerName,
                    customerPhone = request.customerPhone,
                    deliveryAddress = request.deliveryAddress,
                    status = initialStatus.name,
                    source = request.source.name,
                    subtotalPaise = subtotal,
                    deliveryFeePaise = request.deliveryFeePaise,
                    totalPaise = subtotal + request.deliveryFeePaise,
                    notes = request.notes,
                    estimatedDeliveryMinutes = estimatedMinutes,
                    createdAt = now,
                    updatedAt = now,
                    needsManualReview = receivedWhileClosed,
                    receivedWhileClosed = receivedWhileClosed,
                    dropAddressId = dropAddressId,
                    dropLatitude = request.dropLatitude,
                    dropLongitude = request.dropLongitude,
                    customerConfirmedAt = customerConfirmedAt,
                    confirmedAt = if (confirmedNow) now else null,
                    estimatedDeliveryAt = if (confirmedNow) now + estimatedMinutes * 60_000L else null,
                    priorityRequested = request.priorityRequested,
                    priorityNote = request.priorityNote,
                    conversationId = request.conversationId,
                    requestKey = request.requestKey,
                    orderAt = now,
                ),
            )
            val costs = costSnapshot()
            orderDao.insertItems(
                request.items.map {
                    OrderItemEntity(
                        orderId = orderId, menuItemId = it.menuItemId, name = it.name,
                        unitPricePaise = it.unitPricePaise, quantity = it.quantity,
                        unitCostPaise = it.unitCostPaise ?: it.menuItemId?.let(costs::get),
                    )
                },
            )
            orderDao.insertEvent(
                OrderEventEntity(
                    orderId = orderId, fromStatus = null, toStatus = initialStatus.name, actor = actor,
                    note = if (receivedWhileClosed) "Received while the kitchen was closed" else "Order created", at = now,
                ),
            )
            orderId
        }
    }

    /** Current unit cost per product id (v8 costing). */
    private suspend fun costSnapshot(): Map<Long, Long> = db.businessDao().costs().associate { it.productId to it.unitCostPaise }

    private suspend fun resolveDropAddress(customerId: Long, request: NewOrderRequest, now: Long): Long {
        request.dropAddressId?.let { id ->
            val address = customerDao.address(id)
            if (address != null && address.customerId == customerId) {
                customerDao.updateAddress(
                    address.copy(
                        address = request.deliveryAddress,
                        latitude = request.dropLatitude ?: address.latitude,
                        longitude = request.dropLongitude ?: address.longitude,
                        updatedAt = now,
                    ),
                )
                return id
            }
        }
        val existing = customerDao.addresses(customerId)
        existing.firstOrNull { it.address.equals(request.deliveryAddress.trim(), ignoreCase = true) }?.let { match ->
            if (request.dropLatitude != null && request.dropLongitude != null) {
                customerDao.updateAddress(match.copy(latitude = request.dropLatitude, longitude = request.dropLongitude, updatedAt = now))
            }
            return match.id
        }
        return customerDao.insertAddress(
            CustomerAddressEntity(
                customerId = customerId,
                label = if (existing.isEmpty()) "Home" else "Address ${existing.size + 1}",
                address = request.deliveryAddress,
                latitude = request.dropLatitude,
                longitude = request.dropLongitude,
                isDefault = existing.isEmpty(),
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    override suspend fun saveOrder(order: Order, replaceItems: Boolean, event: OrderEvent?) {
        db.withTransaction {
            val current = orderDao.get(order.id) ?: return@withTransaction
            orderDao.update(order.copy(updatedAt = clock.now()).toEntity(current.order.customerId))
            if (replaceItems) {
                // Keep each line's cost snapshot; a line without one gets today's cost (the moment it was added).
                val previous = current.items.associate { it.menuItemId to it.unitCostPaise }
                val costs = costSnapshot()
                orderDao.deleteItems(order.id)
                orderDao.insertItems(
                    order.items.map {
                        OrderItemEntity(orderId = order.id, menuItemId = it.menuItemId, name = it.name,
                            unitPricePaise = it.unitPricePaise, quantity = it.quantity,
                            unitCostPaise = it.unitCostPaise ?: previous[it.menuItemId] ?: it.menuItemId?.let(costs::get))
                    },
                )
            }
            if (event != null) {
                orderDao.insertEvent(
                    OrderEventEntity(
                        orderId = order.id, fromStatus = event.fromStatus?.name, toStatus = event.toStatus.name,
                        actor = event.actor, note = event.note, at = event.at,
                    ),
                )
            }
        }
    }

    override suspend fun addBooking(delivery: Delivery): Long = orderDao.insertBooking(delivery.copy(id = 0).toEntity())
    override suspend fun updateBooking(delivery: Delivery) = orderDao.updateBooking(delivery.toEntity())
    override suspend fun bookingsWithStatus(status: DeliveryStatus): List<Delivery> =
        orderDao.bookingsWithStatus(status.name).map { it.toDomain() }
}

// ---------- Customers ----------

@Singleton
class CustomerRepositoryImpl @Inject constructor(
    private val db: SkDatabase,
    private val dao: CustomerDao,
    private val clock: Clock,
) : CustomerRepository {
    override fun observeCustomers(query: String): Flow<List<Customer>> =
        dao.observe(query.trim()).map { list -> list.map { it.toDomain() } }

    override fun observeCustomer(id: Long): Flow<Customer?> = dao.observeOne(id).map { it?.toDomain() }

    override suspend fun findByPhone(phoneE164: String): Customer? = dao.findRowByPhone(phoneE164)?.toDomain()

    override suspend fun ensureCustomer(phoneE164: String, name: String): Long {
        dao.findByPhone(phoneE164)?.let { return it.id }
        val now = clock.now()
        return dao.insert(CustomerEntity(name = name.trim(), phone = phoneE164, address = "", createdAt = now, updatedAt = now))
    }

    override suspend fun updateProfile(id: Long, name: String, notes: String) =
        dao.updateProfile(id, name.trim(), notes.trim(), clock.now())

    override suspend fun getAddress(id: Long): CustomerAddress? = dao.address(id)?.toDomain()

    override suspend fun saveAddress(address: CustomerAddress): Long = db.withTransaction {
        val now = clock.now()
        val siblings = dao.addresses(address.customerId)
        val makeDefault = address.isDefault || siblings.none { it.id != address.id }
        if (makeDefault) dao.clearDefault(address.customerId)
        val entity = CustomerAddressEntity(
            id = address.id, customerId = address.customerId, label = address.label.trim().ifBlank { "Address" },
            address = address.address.trim(), latitude = address.latitude, longitude = address.longitude,
            isDefault = makeDefault, createdAt = if (address.id == 0L) now else address.createdAt, updatedAt = now,
        )
        if (address.id == 0L) dao.insertAddress(entity) else { dao.updateAddress(entity); address.id }
    }

    override suspend fun deleteAddress(id: Long) {
        db.withTransaction {
            val address = dao.address(id) ?: return@withTransaction
            dao.deleteAddress(id)
            if (address.isDefault) {
                dao.addresses(address.customerId).firstOrNull()?.let { dao.updateAddress(it.copy(isDefault = true)) }
            }
        }
    }
}

// ---------- Menu ----------

@Singleton
class MenuRepositoryImpl @Inject constructor(
    private val db: SkDatabase,
    private val dao: MenuDao,
    private val clock: Clock,
) : MenuRepository {
    override fun observeMenu(): Flow<List<MenuItem>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getItems(ids: Collection<Long>): List<MenuItem> =
        if (ids.isEmpty()) emptyList() else dao.getMany(ids.toList()).map { it.toDomain() }

    override suspend fun upsert(item: MenuItem): Long {
        val now = clock.now()
        val existing = if (item.id == 0L) null else dao.get(item.id)
        val json = kotlinx.serialization.json.Json
        val rowId = dao.upsert(
            MenuItemEntity(
                id = item.id, name = item.name.trim(), description = item.description.trim(),
                category = item.category.trim(), pricePaise = item.pricePaise, isVeg = item.isVeg,
                isAvailable = item.isAvailable && !item.isArchived, prepTimeMinutes = item.prepTimeMinutes,
                createdAt = existing?.createdAt ?: now, updatedAt = now, isArchived = item.isArchived,
                photoUri = item.photoUri,
                variantsJson = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(MenuVariant.serializer()), item.variants),
                addonsJson = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(MenuAddon.serializer()), item.addons),
                availableUntil = item.availableUntil,
            ),
        )
        return if (item.id != 0L) item.id else rowId
    }

    override suspend fun setAvailability(id: Long, available: Boolean) = dao.setAvailability(id, available, clock.now())

    override suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived, clock.now())

    override suspend fun deleteOrArchive(id: Long): MenuRemoval = db.withTransaction {
        if (dao.get(id) == null) return@withTransaction MenuRemoval.NOT_FOUND
        if (dao.orderReferences(id) > 0) {
            dao.setArchived(id, true, clock.now())
            MenuRemoval.ARCHIVED
        } else {
            dao.delete(id)
            MenuRemoval.DELETED
        }
    }
}

// ---------- Conversations ----------

@Singleton
class ConversationRepositoryImpl @Inject constructor(
    private val db: SkDatabase,
    private val dao: ConversationDao,
    private val clock: Clock,
) : ConversationRepository {
    override fun observeConversations(): Flow<List<Conversation>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeConversation(id: Long): Flow<Conversation?> = dao.observe(id).map { it?.toDomain() }

    override fun observeMessages(conversationId: Long): Flow<List<Message>> =
        dao.observeMessages(conversationId).map { list -> list.map { it.toDomain() } }

    override suspend fun getConversation(id: Long): Conversation? = dao.get(id)?.toDomain()
    override suspend fun getMessages(conversationId: Long): List<Message> = dao.messages(conversationId).map { it.toDomain() }
    override suspend fun findByPhone(phoneE164: String): Conversation? = dao.findByPhone(phoneE164)?.toDomain()
    override suspend fun findByTitle(title: String): List<Conversation> = dao.findByTitle(title).map { it.toDomain() }

    override suspend fun findOrCreate(phoneE164: String, name: String): Long {
        dao.findByPhone(phoneE164)?.let { return it.id }
        val now = clock.now()
        return dao.insert(
            ConversationEntity(
                customerPhone = phoneE164, customerName = name.trim(), lastMessagePreview = "",
                lastMessageAt = now, unreadCount = 0, createdAt = now,
            ),
        )
    }

    override suspend fun addNote(conversationId: Long, body: String) {
        addMessage(conversationId, MessageDirection.NOTE, MessageAuthor.NOTE, MessageSource.APP, body)
    }

    override suspend fun addMessage(
        conversationId: Long,
        direction: MessageDirection,
        author: MessageAuthor,
        source: MessageSource,
        body: String,
        outgoingState: OutgoingState,
        externalKey: String?,
        at: Long?,
    ): Long? = db.withTransaction {
        val now = at ?: clock.now()
        val id = dao.insertMessage(
            MessageEntity(
                conversationId = conversationId, direction = direction.name, body = body.trim(), createdAt = now,
                author = author.name, source = source.name, outgoingState = outgoingState.name, externalKey = externalKey,
            ),
        )
        if (id == -1L) return@withTransaction null
        val prefix = when (author) {
            MessageAuthor.NOTE -> "Note: "
            MessageAuthor.AI -> "AI: "
            MessageAuthor.OWNER -> "You: "
            MessageAuthor.SYSTEM -> ""
            MessageAuthor.CUSTOMER -> ""
        }
        dao.updatePreview(conversationId, prefix + body.trim().take(80), now)
        if (direction == MessageDirection.INCOMING) dao.incrementUnread(conversationId)
        id
    }

    override suspend fun setOutgoingState(messageId: Long, state: OutgoingState) = dao.setOutgoingState(messageId, state.name)
    override suspend fun markRead(conversationId: Long) = dao.markRead(conversationId)
    override suspend fun setAiEnabled(conversationId: Long, enabled: Boolean) = dao.setAiEnabled(conversationId, enabled)
    override suspend fun setTakeover(conversationId: Long, takeover: Boolean) =
        dao.setTakeover(conversationId, takeover, if (takeover) clock.now() else null)
    override suspend fun setSendLock(conversationId: Long, holder: SendLockHolder, until: Long) =
        dao.setSendLock(conversationId, holder.name, until)
    override suspend fun setNotificationTitle(conversationId: Long, title: String?) = dao.setNotificationTitle(conversationId, title)
    override suspend fun setAgentState(conversationId: Long, state: String) = dao.setAgentState(conversationId, state)
    override suspend fun updateWorkflowState(
        conversationId: Long,
        state: com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState,
        reason: String,
        lastStep: String,
        incidentKey: String?,
        orderId: Long?,
    ) = dao.updateWorkflowState(conversationId, state.name, reason, lastStep, incidentKey, orderId)

    override suspend fun setFailedUnderstandCount(conversationId: Long, count: Int) = dao.setFailedUnderstandCount(conversationId, count)
    override suspend fun assignAgent(conversationId: Long, agentName: String) =
        dao.assignAgent(conversationId, agentName.trim(), clock.now())
    override suspend fun ownerTakeOver(conversationId: Long, ownerName: String, lockUntil: Long) =
        dao.ownerTakeOver(conversationId, ownerName.trim(), clock.now(), lockUntil)
    override suspend fun setWorkflowStateOnly(conversationId: Long, state: com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState) =
        dao.setWorkflowStateOnly(conversationId, state.name)
    override fun observeAttention() = kotlinx.coroutines.flow.combine(dao.observeDraftCount(), dao.observeTakeoverCount()) { d, t ->
        com.sapnaskitchen.aiagent.domain.repository.ChatAttention(d, t)
    }
}

// ---------- Events ----------

@Singleton
class EventRepositoryImpl @Inject constructor(
    private val dao: EventDao,
    private val clock: Clock,
) : EventRepository {
    override fun observeKitchenEvents(limit: Int): Flow<List<KitchenEvent>> = dao.observeKitchenEvents(limit).map { list ->
        list.map { KitchenEvent(it.id, safeEnum(it.type, KitchenEventType.NOTE), it.orderId, it.source, it.details, it.at) }
    }

    override fun observeAutomationEvents(limit: Int): Flow<List<AutomationEvent>> = dao.observeAutomationEvents(limit).map { list ->
        list.map { AutomationEvent(it.id, it.type, it.dedupeKey, safeEnum(it.status, AutomationEventStatus.RECEIVED), it.summary, it.orderId, it.at) }
    }

    override suspend fun logKitchenEvent(type: KitchenEventType, source: String, details: String, orderId: Long?) {
        dao.insertKitchenEvent(KitchenEventEntity(type = type.name, orderId = orderId, source = source, details = details, at = clock.now()))
    }

    override suspend fun recordAutomationEvent(type: String, dedupeKey: String, summary: String): Long? {
        val now = clock.now()
        dao.deleteAutomationOlderThan(now - 90L * 86_400_000L)
        val id = dao.insertAutomationEvent(
            AutomationEventEntity(type = type, dedupeKey = dedupeKey, status = AutomationEventStatus.RECEIVED.name,
                summary = summary, orderId = null, at = now),
        )
        return id.takeIf { it != -1L }
    }

    override suspend fun updateAutomationEvent(id: Long, status: AutomationEventStatus, summary: String, orderId: Long?) =
        dao.updateAutomationEvent(id, status.name, summary, orderId)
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
