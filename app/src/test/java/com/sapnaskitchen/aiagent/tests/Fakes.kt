package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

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
        state.update { it + (type to StoredTestResult(result.success, result.message, 1L)) }
    override suspend fun clear(type: IntegrationType) = state.update { it - type }
    override suspend fun clearAll() { state.value = emptyMap() }
}

class FakeAudit : AuditRepository {
    val entries = mutableListOf<Pair<AuditCategory, String>>()
    override fun observeRecent(limit: Int): Flow<List<AuditEntry>> = MutableStateFlow(emptyList())
    override suspend fun log(category: AuditCategory, action: String, details: String) { entries += category to action }
}

class FakeOrders : OrderRepository {
    val orders = MutableStateFlow<List<Order>>(emptyList())
    private var nextId = 1L

    override fun observeOrders(): Flow<List<Order>> = orders
    override fun observeOrder(id: Long): Flow<Order?> = orders.map { l -> l.firstOrNull { it.id == id } }
    override fun observeOrdersWithStatus(statuses: List<OrderStatus>) = orders.map { l -> l.filter { it.status in statuses } }
    override fun observeOrdersCreatedSince(since: Long) = orders.map { l -> l.filter { it.createdAt >= since } }
    override suspend fun getOrder(id: Long) = orders.value.firstOrNull { it.id == id }

    override fun observeDashboardStats(since: Long) = orders.map { l ->
        DashboardStats(
            ordersToday = l.count { it.createdAt >= since },
            pendingApproval = l.count { it.status == OrderStatus.PENDING_APPROVAL },
            manualReview = l.count { it.needsManualReview && it.status.isActive },
            activeOrders = l.count { it.status.isActive },
        )
    }

    override suspend fun setManualReview(id: Long, flag: Boolean) =
        orders.update { l -> l.map { if (it.id == id) it.copy(needsManualReview = flag) else it } }

    override suspend fun createOrder(request: NewOrderRequest, initialStatus: OrderStatus, estimatedMinutes: Int, receivedWhileClosed: Boolean): Long {
        val id = nextId++
        val subtotal = request.items.sumOf { it.lineTotalPaise }
        orders.update {
            it + Order(id, "SK-TEST-$id", request.customerName, request.customerPhone, request.deliveryAddress, initialStatus,
                OrderSource.MANUAL, request.items, subtotal, request.deliveryFeePaise, subtotal + request.deliveryFeePaise,
                request.notes, estimatedMinutes, 0, 0, null,
                needsManualReview = receivedWhileClosed, receivedWhileClosed = receivedWhileClosed)
        }
        return id
    }

    override suspend fun updateStatus(id: Long, status: OrderStatus) =
        orders.update { l -> l.map { if (it.id == id) it.copy(status = status) else it } }

    override suspend fun upsertDelivery(delivery: Delivery) =
        orders.update { l -> l.map { if (it.id == delivery.orderId) it.copy(delivery = delivery) else it } }
}
