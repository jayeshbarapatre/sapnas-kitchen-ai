package com.sapnaskitchen.aiagent.domain.repository

import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.Conversation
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
    fun observeDashboardStats(since: Long): Flow<DashboardStats>
    suspend fun createOrder(
        request: NewOrderRequest,
        initialStatus: OrderStatus,
        estimatedMinutes: Int,
        receivedWhileClosed: Boolean = false,
    ): Long
    suspend fun setManualReview(id: Long, flag: Boolean)
    suspend fun getOrder(id: Long): Order?
    suspend fun updateStatus(id: Long, status: OrderStatus)
    suspend fun upsertDelivery(delivery: Delivery)
}

interface MenuRepository {
    fun observeMenu(): Flow<List<MenuItem>>
    suspend fun upsert(item: MenuItem): Long
    suspend fun setAvailability(id: Long, available: Boolean)
    suspend fun delete(id: Long)
}

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeConversation(id: Long): Flow<Conversation?>
    fun observeMessages(conversationId: Long): Flow<List<Message>>
    /** Returns existing conversation id for the phone number, or creates one. */
    suspend fun findOrCreate(phoneE164: String, name: String): Long
    suspend fun addNote(conversationId: Long, body: String)
    suspend fun markRead(conversationId: Long)
    suspend fun setAiEnabled(conversationId: Long, enabled: Boolean)
}

interface AuditRepository {
    fun observeRecent(limit: Int = 300): Flow<List<AuditEntry>>
    suspend fun log(category: AuditCategory, action: String, details: String = "")
}

interface BackupRepository {
    /** Writes an encrypted backup to [writeTo]. Credentials are never included. */
    suspend fun export(password: CharArray, writeTo: suspend (ByteArray) -> Unit): BackupStats
    suspend fun restore(encrypted: ByteArray, password: CharArray): BackupStats
}

data class BackupStats(val menuItems: Int, val orders: Int, val conversations: Int, val createdAt: Long)
