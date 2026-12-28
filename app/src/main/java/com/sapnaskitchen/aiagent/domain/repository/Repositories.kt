package com.sapnaskitchen.aiagent.domain.repository

import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.AutomationEvent
import com.sapnaskitchen.aiagent.domain.model.AutomationEventStatus
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.Customer
import com.sapnaskitchen.aiagent.domain.model.CustomerAddress
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenEvent
import com.sapnaskitchen.aiagent.domain.model.KitchenEventType
import com.sapnaskitchen.aiagent.domain.model.MessageAuthor
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.OrderEvent
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.Message
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<OwnerSettings>
    val integrationConfig: Flow<IntegrationConfig>
    suspend fun update(transform: (OwnerSettings) -> OwnerSettings)
    suspend fun updateIntegrationConfig(transform: (IntegrationConfig) -> IntegrationConfig)
    suspend fun replaceAll(settings: OwnerSettings, config: IntegrationConfig)
}

/** Secrets storage. Implementations must encrypt at rest and never log values. */
interface CredentialRepository {
    /** Keys that currently hold a decryptable value. */
    val configuredKeys: Flow<Set<CredentialKey>>
    suspend fun get(key: CredentialKey): String?
    suspend fun save(key: CredentialKey, value: String)
    suspend fun remove(key: CredentialKey)
}

interface IntegrationStatusRepository {
    val results: Flow<Map<IntegrationType, StoredTestResult>>
    suspend fun record(type: IntegrationType, result: ConnectionTestResult)
    suspend fun clear(type: IntegrationType)
    suspend fun clearAll()
}

/** Performs a real network request to verify an integration. Never fabricates success. */
interface ConnectionTester {
    val type: IntegrationType
    suspend fun test(): ConnectionTestResult
}

interface OrderRepository {
    fun observeOrders(): Flow<List<Order>>
    fun observeOrder(id: Long): Flow<Order?>
    fun observeOrdersWithStatus(statuses: List<OrderStatus>): Flow<List<Order>>
    fun observeOrdersCreatedSince(since: Long): Flow<List<Order>>
    fun observeOrdersForPhone(phoneE164: String): Flow<List<Order>>
    fun observeDashboardStats(since: Long): Flow<DashboardStats>
    fun observeEvents(orderId: Long): Flow<List<OrderEvent>>

    /**
     * Creates the order, its priced item snapshot, the customer (and drop address) record and the first timeline event
     * in one transaction. [request] items must already be priced from the local menu.
     */
    suspend fun createOrder(
        request: NewOrderRequest,
        initialStatus: OrderStatus,
        estimatedMinutes: Int,
        receivedWhileClosed: Boolean = false,
        actor: String = "OWNER",
    ): Long

    suspend fun getOrder(id: Long): Order?
    suspend fun findByRequestKey(key: String): Order?
    suspend fun findByOrderNumber(orderNumber: String): Order?
    suspend fun recentActiveForPhone(phoneE164: String, since: Long): List<Order>
    suspend fun ordersForPhoneWithStatus(phoneE164: String, statuses: Collection<OrderStatus>): List<Order>
    suspend fun ordersWithStatus(statuses: Collection<OrderStatus>): List<Order>

    /** Writes the order's mutable fields (and items when [replaceItems]) plus an optional timeline event, atomically. */
    suspend fun saveOrder(order: Order, replaceItems: Boolean = false, event: OrderEvent? = null)

    suspend fun setManualReview(id: Long, flag: Boolean)

    suspend fun addBooking(delivery: Delivery): Long
    suspend fun updateBooking(delivery: Delivery)
    suspend fun bookingsWithStatus(status: DeliveryStatus): List<Delivery>
}

interface CustomerRepository {
    fun observeCustomers(query: String = ""): Flow<List<Customer>>
    fun observeCustomer(id: Long): Flow<Customer?>
    suspend fun findByPhone(phoneE164: String): Customer?

    /** Returns the customer id for [phoneE164], creating the customer when missing. */
    suspend fun ensureCustomer(phoneE164: String, name: String): Long
    suspend fun updateProfile(id: Long, name: String, notes: String)
    suspend fun getAddress(id: Long): CustomerAddress?
    suspend fun saveAddress(address: CustomerAddress): Long
    suspend fun deleteAddress(id: Long)
}

interface MenuRepository {
    /** All items, including archived ones (sorted last). */
    fun observeMenu(): Flow<List<MenuItem>>
    suspend fun getItems(ids: Collection<Long>): List<MenuItem>
    suspend fun upsert(item: MenuItem): Long
    suspend fun setAvailability(id: Long, available: Boolean)
    suspend fun setArchived(id: Long, archived: Boolean)

    /** Deletes an item never used in an order; otherwise archives it so order history keeps its meaning. */
    suspend fun deleteOrArchive(id: Long): MenuRemoval
}

enum class MenuRemoval { DELETED, ARCHIVED, NOT_FOUND }

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeConversation(id: Long): Flow<Conversation?>
    fun observeMessages(conversationId: Long): Flow<List<Message>>
    suspend fun getConversation(id: Long): Conversation?
    suspend fun getMessages(conversationId: Long): List<Message>
    suspend fun findByPhone(phoneE164: String): Conversation?
    suspend fun findByTitle(title: String): List<Conversation>

    /** Returns existing conversation id for the phone number, or creates one. */
    suspend fun findOrCreate(phoneE164: String, name: String): Long
    suspend fun addNote(conversationId: Long, body: String)

    /**
     * Stores a message. Returns null when [externalKey] was already stored (duplicate notification) — nothing is written.
     */
    suspend fun addMessage(
        conversationId: Long,
        direction: MessageDirection,
        author: MessageAuthor,
        source: MessageSource,
        body: String,
        outgoingState: OutgoingState = OutgoingState.NONE,
        externalKey: String? = null,
        at: Long? = null,
    ): Long?

    suspend fun setOutgoingState(messageId: Long, state: OutgoingState)
    suspend fun markRead(conversationId: Long)
    suspend fun setAiEnabled(conversationId: Long, enabled: Boolean)
    suspend fun setTakeover(conversationId: Long, takeover: Boolean)
    suspend fun setSendLock(conversationId: Long, holder: SendLockHolder, until: Long)
    suspend fun setNotificationTitle(conversationId: Long, title: String?)
    suspend fun setAgentState(conversationId: Long, state: String)
    suspend fun updateWorkflowState(
        conversationId: Long,
        state: com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState,
        reason: String,
        lastStep: String,
        incidentKey: String?,
        orderId: Long? = null,
    )
    suspend fun setFailedUnderstandCount(conversationId: Long, count: Int)
    suspend fun assignAgent(conversationId: Long, agentName: String)
    suspend fun ownerTakeOver(conversationId: Long, ownerName: String, lockUntil: Long)
    suspend fun setWorkflowStateOnly(conversationId: Long, state: com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState)

    /** Unsent reply drafts and chats the owner has taken over. */
    fun observeAttention(): Flow<ChatAttention>
}

data class ChatAttention(val drafts: Int = 0, val takenOver: Int = 0)

interface EventRepository {
    fun observeKitchenEvents(limit: Int = 100): Flow<List<KitchenEvent>>
    fun observeAutomationEvents(limit: Int = 200): Flow<List<AutomationEvent>>
    suspend fun logKitchenEvent(type: KitchenEventType, source: String, details: String, orderId: Long? = null)

    /** Records an automated input once. Returns its id, or null if [dedupeKey] was seen before (duplicate). */
    suspend fun recordAutomationEvent(type: String, dedupeKey: String, summary: String): Long?
    suspend fun updateAutomationEvent(id: Long, status: AutomationEventStatus, summary: String, orderId: Long? = null)
}

interface AuditRepository {
    fun observeRecent(limit: Int = 300): Flow<List<AuditEntry>>
    suspend fun log(category: AuditCategory, action: String, details: String = "")
}

interface BackupRepository {
    /** Writes an encrypted backup to [writeTo]. Credentials are never included. */
    suspend fun export(password: CharArray, writeTo: suspend (ByteArray) -> Unit): BackupStats
    suspend fun restore(encrypted: ByteArray, password: CharArray): BackupStats

    /** Decrypts and validates a backup without changing anything. */
    suspend fun inspect(encrypted: ByteArray, password: CharArray): BackupStats
}

data class BackupStats(
    val menuItems: Int,
    val orders: Int,
    val conversations: Int,
    val createdAt: Long,
    val customers: Int = 0,
    val expenses: Int = 0,
    val payments: Int = 0,
    val formatVersion: Int = 0,
    val schemaVersion: Int = 0,
)
