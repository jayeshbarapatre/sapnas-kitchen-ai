package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.AutomationEvent
import com.sapnaskitchen.aiagent.domain.model.AutomationEventStatus
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.Customer
import com.sapnaskitchen.aiagent.domain.model.CustomerAddress
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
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
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.CustomerRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRemoval
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class TestClock(var time: Long = 1_800_000_000_000L) : Clock {
    override fun now(): Long = time
    fun advanceMinutes(m: Long) { time += m * 60_000L }
}

class FakeSettingsRepository(initial: OwnerSettings = OwnerSettings(), config: IntegrationConfig = IntegrationConfig()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    val configState = MutableStateFlow(config)
    override val settings: Flow<OwnerSettings> = state
    override val integrationConfig: Flow<IntegrationConfig> = configState
    override suspend fun update(transform: (OwnerSettings) -> OwnerSettings) = state.update(transform)
    override suspend fun updateIntegrationConfig(transform: (IntegrationConfig) -> IntegrationConfig) = configState.update(transform)
    override suspend fun replaceAll(settings: OwnerSettings, config: IntegrationConfig) { state.value = settings; configState.value = config }
}

class FakeCredentials(vararg initial: Pair<CredentialKey, String>) : CredentialRepository {
    val values = MutableStateFlow(initial.toMap())
    override val configuredKeys: Flow<Set<CredentialKey>> = values.map { it.keys }
    override suspend fun get(key: CredentialKey) = values.value[key]
    override suspend fun save(key: CredentialKey, value: String) = values.update { it + (key to value) }
    override suspend fun remove(key: CredentialKey) = values.update { it - key }
}

class FakeStatusRepository : IntegrationStatusRepository {
    val state = MutableStateFlow<Map<IntegrationType, StoredTestResult>>(emptyMap())
    override val results: Flow<Map<IntegrationType, StoredTestResult>> = state
    override suspend fun record(type: IntegrationType, result: ConnectionTestResult) =
        state.update { it + (type to StoredTestResult(result.success, result.message, 1L, result.networkError)) }
    override suspend fun clear(type: IntegrationType) = state.update { it - type }
    override suspend fun clearAll() { state.value = emptyMap() }
}

class FakeAudit : AuditRepository {
    val entries = mutableListOf<Pair<AuditCategory, String>>()
    override fun observeRecent(limit: Int): Flow<List<AuditEntry>> = MutableStateFlow(emptyList())
    override suspend fun log(category: AuditCategory, action: String, details: String) { entries += category to action }
}

class FakeMenu(vararg items: MenuItem) : MenuRepository {
    val items = MutableStateFlow(items.toList())
    val referenced = mutableSetOf<Long>()
    private var nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
    override fun observeMenu(): Flow<List<MenuItem>> = items
    override suspend fun getItems(ids: Collection<Long>) = items.value.filter { it.id in ids }
    override suspend fun upsert(item: MenuItem): Long {
        val id = if (item.id == 0L) nextId++ else item.id
        items.update { l -> l.filterNot { it.id == id } + item.copy(id = id) }
        return id
    }
    override suspend fun setAvailability(id: Long, available: Boolean) =
        items.update { l -> l.map { if (it.id == id) it.copy(isAvailable = available) else it } }
    override suspend fun setArchived(id: Long, archived: Boolean) =
        items.update { l -> l.map { if (it.id == id) it.copy(isArchived = archived, isAvailable = if (archived) false else it.isAvailable) else it } }
    override suspend fun deleteOrArchive(id: Long): MenuRemoval {
        if (items.value.none { it.id == id }) return MenuRemoval.NOT_FOUND
        return if (id in referenced) { setArchived(id, true); MenuRemoval.ARCHIVED }
        else { items.update { l -> l.filterNot { it.id == id } }; MenuRemoval.DELETED }
    }
}

/** In-memory order store that mirrors the Room repository's behaviour closely enough for use-case tests. */
class FakeOrders(private val clock: Clock = TestClock()) : OrderRepository {
    val orders = MutableStateFlow<List<Order>>(emptyList())
    val events = MutableStateFlow<List<OrderEvent>>(emptyList())
    private var nextId = 1L
    private var nextBooking = 1L

    override fun observeOrders(): Flow<List<Order>> = orders
    override fun observeOrder(id: Long): Flow<Order?> = orders.map { l -> l.firstOrNull { it.id == id } }
    override fun observeOrdersWithStatus(statuses: List<OrderStatus>) = orders.map { l -> l.filter { it.status in statuses } }
    override fun observeOrdersCreatedSince(since: Long) = orders.map { l -> l.filter { it.createdAt >= since } }
    override fun observeOrdersForPhone(phoneE164: String) = orders.map { l -> l.filter { it.customerPhone == phoneE164 } }
    override fun observeEvents(orderId: Long) = events.map { l -> l.filter { it.orderId == orderId } }
    override suspend fun getOrder(id: Long) = orders.value.firstOrNull { it.id == id }
    override suspend fun findByRequestKey(key: String) = orders.value.firstOrNull { it.requestKey == key }
    override suspend fun findByOrderNumber(orderNumber: String) =
        orders.value.firstOrNull { it.orderNumber.replace("-", "").equals(orderNumber.replace("-", ""), ignoreCase = true) }
    override suspend fun recentActiveForPhone(phoneE164: String, since: Long) =
        orders.value.filter { it.customerPhone == phoneE164 && it.createdAt >= since && it.status.isActive }
    override suspend fun ordersForPhoneWithStatus(phoneE164: String, statuses: Collection<OrderStatus>) =
        orders.value.filter { it.customerPhone == phoneE164 && it.status in statuses }
    override suspend fun ordersWithStatus(statuses: Collection<OrderStatus>) = orders.value.filter { it.status in statuses }

    override fun observeDashboardStats(since: Long) = orders.map { l ->
        DashboardStats(
            ordersToday = l.count { it.createdAt >= since },
            pendingApproval = l.count { it.status == OrderStatus.PENDING_OWNER_CONFIRMATION || it.status == OrderStatus.AWAITING_CONFIRMATION },
            manualReview = l.count { it.needsAttention },
            activeOrders = l.count { it.status.isActive },
        )
    }

    override suspend fun setManualReview(id: Long, flag: Boolean) =
        orders.update { l -> l.map { if (it.id == id) it.copy(needsManualReview = flag) else it } }

    override suspend fun createOrder(
        request: NewOrderRequest, initialStatus: OrderStatus, estimatedMinutes: Int, receivedWhileClosed: Boolean, actor: String,
    ): Long {
        val id = nextId++
        val now = clock.now()
        val subtotal = request.items.sumOf { it.lineTotalPaise }
        val confirmed = initialStatus == OrderStatus.CONFIRMED
        orders.update {
            it + Order(
                id, "SK-TEST-$id", request.customerName, request.customerPhone, request.deliveryAddress, initialStatus,
                request.source, request.items.mapIndexed { i, item -> item.copy(id = i + 1L) }, subtotal, request.deliveryFeePaise,
                subtotal + request.deliveryFeePaise, request.notes, estimatedMinutes, now, now,
                needsManualReview = receivedWhileClosed, receivedWhileClosed = receivedWhileClosed,
                dropLatitude = request.dropLatitude, dropLongitude = request.dropLongitude,
                customerConfirmedAt = if (request.customerConfirmed) now else null,
                confirmedAt = if (confirmed) now else null,
                estimatedDeliveryAt = if (confirmed) now + estimatedMinutes * 60_000L else null,
                priorityRequested = request.priorityRequested, priorityNote = request.priorityNote,
                conversationId = request.conversationId, requestKey = request.requestKey,
            )
        }
        events.update { it + OrderEvent(it.size + 1L, id, null, initialStatus, actor, "Order created", now) }
        return id
    }

    override suspend fun saveOrder(order: Order, replaceItems: Boolean, event: OrderEvent?) {
        orders.update { l -> l.map { if (it.id == order.id) order.copy(deliveries = it.deliveries, updatedAt = clock.now()) else it } }
        if (event != null) events.update { it + event.copy(id = it.size + 1L) }
    }

    override suspend fun addBooking(delivery: Delivery): Long {
        val id = nextBooking++
        orders.update { l -> l.map { if (it.id == delivery.orderId) it.copy(deliveries = it.deliveries + delivery.copy(id = id)) else it } }
        return id
    }

    override suspend fun updateBooking(delivery: Delivery) = orders.update { l ->
        l.map { o -> if (o.id == delivery.orderId) o.copy(deliveries = o.deliveries.map { if (it.id == delivery.id) delivery else it }) else o }
    }

    override suspend fun bookingsWithStatus(status: DeliveryStatus) = orders.value.flatMap { it.deliveries }.filter { it.status == status }
}

class FakeEvents : EventRepository {
    val kitchen = MutableStateFlow<List<KitchenEvent>>(emptyList())
    val automation = MutableStateFlow<List<AutomationEvent>>(emptyList())
    override fun observeKitchenEvents(limit: Int): Flow<List<KitchenEvent>> = kitchen
    override fun observeAutomationEvents(limit: Int): Flow<List<AutomationEvent>> = automation
    override suspend fun logKitchenEvent(type: KitchenEventType, source: String, details: String, orderId: Long?) =
        kitchen.update { it + KitchenEvent(it.size + 1L, type, orderId, source, details, 0) }
    override suspend fun recordAutomationEvent(type: String, dedupeKey: String, summary: String): Long? {
        if (automation.value.any { it.dedupeKey == dedupeKey }) return null
        val id = automation.value.size + 1L
        automation.update { it + AutomationEvent(id, type, dedupeKey, AutomationEventStatus.RECEIVED, summary, null, 0) }
        return id
    }
    override suspend fun updateAutomationEvent(id: Long, status: AutomationEventStatus, summary: String, orderId: Long?) =
        automation.update { l -> l.map { if (it.id == id) it.copy(status = status, summary = summary, orderId = orderId) else it } }
}

class FakeConversations(private val clock: Clock = TestClock()) : ConversationRepository {
    val conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val messages = MutableStateFlow<List<Message>>(emptyList())
    private val externalKeys = mutableSetOf<String>()

    override fun observeConversations() = conversations
    override fun observeConversation(id: Long) = conversations.map { l -> l.firstOrNull { it.id == id } }
    override fun observeMessages(conversationId: Long) = messages.map { l -> l.filter { it.conversationId == conversationId } }
    override suspend fun getConversation(id: Long) = conversations.value.firstOrNull { it.id == id }
    override suspend fun getMessages(conversationId: Long) = messages.value.filter { it.conversationId == conversationId }
    override suspend fun findByPhone(phoneE164: String) = conversations.value.firstOrNull { it.customerPhone == phoneE164 }
    override suspend fun findByTitle(title: String) =
        conversations.value.filter { it.notificationTitle == title || it.customerName == title }

    override suspend fun findOrCreate(phoneE164: String, name: String): Long {
        findByPhone(phoneE164)?.let { return it.id }
        val id = conversations.value.size + 1L
        conversations.update { it + Conversation(id, phoneE164, name, "", clock.now(), 0, clock.now()) }
        return id
    }

    override suspend fun addNote(conversationId: Long, body: String) {
        addMessage(conversationId, MessageDirection.NOTE, MessageAuthor.NOTE, MessageSource.APP, body)
    }

    override suspend fun addMessage(
        conversationId: Long, direction: MessageDirection, author: MessageAuthor, source: MessageSource, body: String,
        outgoingState: OutgoingState, externalKey: String?, at: Long?,
    ): Long? {
        if (externalKey != null && !externalKeys.add(externalKey)) return null
        val id = messages.value.size + 1L
        messages.update { it + Message(id, conversationId, direction, body, at ?: clock.now(), author, source, outgoingState) }
        return id
    }

    override suspend fun setOutgoingState(messageId: Long, state: OutgoingState) =
        messages.update { l -> l.map { if (it.id == messageId) it.copy(outgoingState = state) else it } }
    override suspend fun markRead(conversationId: Long) = edit(conversationId) { it.copy(unreadCount = 0) }
    override suspend fun setAiEnabled(conversationId: Long, enabled: Boolean) = edit(conversationId) { it.copy(aiEnabled = enabled) }
    override suspend fun setTakeover(conversationId: Long, takeover: Boolean) =
        edit(conversationId) { it.copy(manualTakeover = takeover, takeoverAt = if (takeover) clock.now() else null) }
    override suspend fun setSendLock(conversationId: Long, holder: SendLockHolder, until: Long) =
        edit(conversationId) { it.copy(sendLockHolder = holder, sendLockUntil = until) }
    override suspend fun setNotificationTitle(conversationId: Long, title: String?) = edit(conversationId) { it.copy(notificationTitle = title) }
    override suspend fun setAgentState(conversationId: Long, state: String) = edit(conversationId) { it.copy(agentState = state) }
    override suspend fun updateWorkflowState(
        conversationId: Long,
        state: com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState,
        reason: String,
        lastStep: String,
        incidentKey: String?,
        orderId: Long?,
    ) = edit(conversationId) {
        it.copy(workflowState = state, takeoverReason = reason, lastCompletedStep = lastStep, activeIncidentKey = incidentKey, linkedOrderId = orderId ?: it.linkedOrderId)
    }
    override suspend fun setFailedUnderstandCount(conversationId: Long, count: Int) = edit(conversationId) { it.copy(failedUnderstandCount = count) }
    override suspend fun assignAgent(conversationId: Long, agentName: String) = edit(conversationId) {
        it.copy(assignedAgentName = agentName, workflowState = com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.HUMAN_ASSIGNED, manualTakeover = true, takeoverAt = it.takeoverAt ?: clock.now())
    }
    override suspend fun ownerTakeOver(conversationId: Long, ownerName: String, lockUntil: Long) = edit(conversationId) {
        it.copy(takeoverBy = ownerName, takeoverAt = it.takeoverAt ?: clock.now(), manualTakeover = true, workflowState = com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.HUMAN_HANDLING, sendLockHolder = SendLockHolder.OWNER, sendLockUntil = lockUntil)
    }
    override suspend fun setWorkflowStateOnly(conversationId: Long, state: com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState) = edit(conversationId) { it.copy(workflowState = state) }
    override fun observeAttention() = kotlinx.coroutines.flow.combine(messages, conversations) { m, c ->
        com.sapnaskitchen.aiagent.domain.repository.ChatAttention(
            m.count { it.direction == MessageDirection.OUTGOING && it.outgoingState == OutgoingState.DRAFT }, c.count { it.manualTakeover })
    }

    private fun edit(id: Long, f: (Conversation) -> Conversation) = conversations.update { l -> l.map { if (it.id == id) f(it) else it } }
}

class FakeCustomers : CustomerRepository {
    val customers = MutableStateFlow<List<Customer>>(emptyList())
    override fun observeCustomers(query: String) = customers
    override fun observeCustomer(id: Long) = customers.map { l -> l.firstOrNull { it.id == id } }
    override suspend fun findByPhone(phoneE164: String) = customers.value.firstOrNull { it.phone == phoneE164 }
    override suspend fun ensureCustomer(phoneE164: String, name: String): Long {
        findByPhone(phoneE164)?.let { return it.id }
        val id = customers.value.size + 1L
        customers.update { it + Customer(id, name, phoneE164, "", 0, 0) }
        return id
    }
    override suspend fun updateProfile(id: Long, name: String, notes: String) =
        customers.update { l -> l.map { if (it.id == id) it.copy(name = name, notes = notes) else it } }
    override suspend fun getAddress(id: Long) = customers.value.flatMap { it.addresses }.firstOrNull { it.id == id }
    override suspend fun saveAddress(address: CustomerAddress): Long {
        val id = if (address.id == 0L) (customers.value.flatMap { it.addresses }.maxOfOrNull { it.id } ?: 0L) + 1 else address.id
        customers.update { l ->
            l.map { c ->
                if (c.id != address.customerId) c else c.copy(addresses = c.addresses.filterNot { it.id == id } + address.copy(id = id))
            }
        }
        return id
    }
    override suspend fun deleteAddress(id: Long) =
        customers.update { l -> l.map { c -> c.copy(addresses = c.addresses.filterNot { it.id == id }) } }
}

val THALI = MenuItem(1, "Gujarati Thali", "", "Thali", 25_000, isVeg = true, isAvailable = true, prepTimeMinutes = 30)
val KHICHDI = MenuItem(2, "Masala Khichdi", "", "Rice", 18_000, isVeg = true, isAvailable = true, prepTimeMinutes = 25)
val DHOKLA = MenuItem(3, "Khaman Dhokla", "", "Snacks", 8_000, isVeg = true, isAvailable = false, prepTimeMinutes = 20)

fun line(item: MenuItem, qty: Int, fakePrice: Long = item.pricePaise) =
    OrderItem(menuItemId = item.id, name = item.name, unitPricePaise = fakePrice, quantity = qty)

fun createOrderUseCase(
    orders: OrderRepository,
    settings: SettingsRepository,
    audit: AuditRepository = FakeAudit(),
    menu: MenuRepository = FakeMenu(THALI, KHICHDI, DHOKLA),
    clock: Clock = TestClock(),
) = com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase(orders, settings, audit, menu, clock)

class FakePaymentRepository(private val orders: FakeOrders, private val clock: Clock) : com.sapnaskitchen.aiagent.domain.repository.PaymentRepository {
    val records = MutableStateFlow<List<com.sapnaskitchen.aiagent.domain.model.PaymentRecord>>(emptyList())
    private var nextId = 1L
    override fun observeAll() = records
    override fun observeForOrder(orderId: Long) = records.map { l -> l.filter { it.orderId == orderId } }
    override suspend fun latestForOrder(orderId: Long) = records.value.filter { it.orderId == orderId }.maxByOrNull { it.createdAt }
    override suspend fun findByDedupeKey(key: String) = records.value.firstOrNull { it.dedupeKey == key }
    override suspend fun findByGatewayTxId(txId: String) = records.value.firstOrNull { it.gatewayTransactionId == txId }
    override suspend fun insert(record: com.sapnaskitchen.aiagent.domain.model.PaymentRecord): Long {
        if (records.value.any { it.dedupeKey == record.dedupeKey }) return -1L
        val id = nextId++
        records.update { it + record.copy(id = id) }
        return id
    }
    override suspend fun update(record: com.sapnaskitchen.aiagent.domain.model.PaymentRecord) =
        records.update { l -> l.map { if (it.id == record.id) record else it } }
    override suspend fun updateOrderPayment(
        orderId: Long,
        paymentStatus: com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus,
        paidAmountPaise: Long,
        verifiedAt: Long?,
        reference: String?,
    ) = orders.orders.update { l ->
        l.map {
            if (it.id == orderId) it.copy(paymentStatus = paymentStatus, paidAmountPaise = paidAmountPaise, paymentVerifiedAt = verifiedAt, paymentReference = reference, updatedAt = clock.now())
            else it
        }
    }
}

class FakeNotificationRepository(private val clock: Clock) : com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository {
    val items = MutableStateFlow<List<com.sapnaskitchen.aiagent.domain.model.OwnerNotification>>(emptyList())
    private var nextId = 1L
    override fun observeAll(limit: Int) = items
    override fun observeUnreadCount() = items.map { l -> l.count { !it.isRead } }
    override fun observeCriticalUnreadCount() = items.map { l -> l.count { !it.isRead && it.category == com.sapnaskitchen.aiagent.domain.model.NotificationCategory.TAKEOVER } }
    override suspend fun findByEventKey(eventKey: String) = items.value.firstOrNull { it.eventKey == eventKey }
    override suspend fun retryable() = items.value.filter {
        (it.deliveryStatus == com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus.FCM_FAILED ||
            it.deliveryStatus == com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus.FCM_QUEUED) && it.retryCount < 3
    }
    override suspend fun insertIfAbsent(notification: com.sapnaskitchen.aiagent.domain.model.OwnerNotification): Long? {
        if (items.value.any { it.eventKey == notification.eventKey }) return null
        val id = nextId++
        items.update { it + notification.copy(id = id) }
        return id
    }
    override suspend fun markRead(id: Long) = items.update { l -> l.map { if (it.id == id) it.copy(isRead = true, updatedAt = clock.now()) else it } }
    override suspend fun markAllRead() = items.update { l -> l.map { it.copy(isRead = true, updatedAt = clock.now()) } }
    override suspend fun updateDelivery(id: Long, status: com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus, error: String?, retryCount: Int) =
        items.update { l -> l.map { if (it.id == id) it.copy(deliveryStatus = status, deliveryError = error, retryCount = retryCount, updatedAt = clock.now()) else it } }
}

class FakeTakeoverRepository : com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository {
    val items = MutableStateFlow<List<com.sapnaskitchen.aiagent.domain.model.TakeoverIncident>>(emptyList())
    private var nextId = 1L
    override fun observeAll() = items
    override fun observeActiveCount() = items.map { l ->
        l.count {
            it.state !in setOf(
                com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.RESOLVED,
                com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.AI_RESUMED,
                com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.AI_ACTIVE,
            )
        }
    }
    override suspend fun activeForConversation(conversationId: Long) =
        items.value.firstOrNull { it.conversationId == conversationId && it.state != com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState.RESOLVED }
    override suspend fun latestForConversation(conversationId: Long) =
        items.value.filter { it.conversationId == conversationId }.maxByOrNull { it.createdAt }
    override suspend fun findByIncidentKey(key: String) = items.value.firstOrNull { it.incidentKey == key }
    override suspend fun insertIfAbsent(incident: com.sapnaskitchen.aiagent.domain.model.TakeoverIncident): Long? {
        if (items.value.any { it.incidentKey == incident.incidentKey }) return null
        val id = nextId++
        items.update { it + incident.copy(id = id) }
        return id
    }
    override suspend fun update(incident: com.sapnaskitchen.aiagent.domain.model.TakeoverIncident) =
        items.update { l -> l.map { if (it.id == incident.id) incident else it } }
}
