package com.sapnaskitchen.aiagent.data.backup

import androidx.room.withTransaction
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.AutomationEventEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerAddressEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryBookingEntity
import com.sapnaskitchen.aiagent.database.entity.KitchenEventEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEventEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.BackupRepository
import com.sapnaskitchen.aiagent.domain.repository.BackupStats
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.security.BackupCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** Single-row delivery record from backup format 1 (app versions before schema v3). */
@Serializable
data class LegacyDelivery(
    val orderId: Long,
    val mode: String,
    val status: String,
    val porterReference: String? = null,
    val driverName: String? = null,
    val driverPhone: String? = null,
    val farePaise: Long? = null,
    val updatedAt: Long,
    val bookedAt: Long? = null,
)

@Serializable
data class BackupPayload(
    val formatVersion: Int = CURRENT_FORMAT,
    val createdAt: Long,
    val settings: OwnerSettings,
    val integrationConfig: IntegrationConfig,
    val menu: List<MenuItemEntity>,
    val customers: List<CustomerEntity>,
    val orders: List<OrderEntity>,
    val orderItems: List<OrderItemEntity>,
    /** Format 1 only. */
    val deliveries: List<LegacyDelivery> = emptyList(),
    val conversations: List<ConversationEntity>,
    val messages: List<MessageEntity>,
    val auditLog: List<AuditLogEntity>,
    // ---- format 2 ----
    val customerAddresses: List<CustomerAddressEntity> = emptyList(),
    val deliveryBookings: List<DeliveryBookingEntity> = emptyList(),
    val orderEvents: List<OrderEventEntity> = emptyList(),
    val kitchenEvents: List<KitchenEventEntity> = emptyList(),
    val automationEvents: List<AutomationEventEntity> = emptyList(),
) {
    companion object { const val CURRENT_FORMAT = 2 }
}

/**
 * Backups contain business data and non-secret settings only. API keys and tokens are bound to
 * this device's Keystore and are deliberately excluded; they must be re-entered after a restore.
 */
@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val db: SkDatabase,
    private val settingsRepository: SettingsRepository,
    private val statusRepository: IntegrationStatusRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
) : BackupRepository {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun export(password: CharArray, writeTo: suspend (ByteArray) -> Unit): BackupStats {
        val settings = settingsRepository.settings.first()
        val config = settingsRepository.integrationConfig.first()
        val payload = withContext(Dispatchers.IO) {
            db.withTransaction {
                BackupPayload(
                    createdAt = clock.now(),
                    settings = settings,
                    integrationConfig = config,
                    menu = db.menuDao().all(),
                    customers = db.customerDao().all(),
                    orders = db.orderDao().allOrders(),
                    orderItems = db.orderDao().allItems(),
                    conversations = db.conversationDao().all(),
                    messages = db.conversationDao().allMessages(),
                    auditLog = db.auditDao().all(),
                    customerAddresses = db.customerDao().allAddresses(),
                    deliveryBookings = db.orderDao().allBookings(),
                    orderEvents = db.orderDao().allEvents(),
                    kitchenEvents = db.eventDao().allKitchenEvents(),
                    automationEvents = db.eventDao().allAutomationEvents(),
                )
            }
        }
        val encrypted = withContext(Dispatchers.Default) {
            BackupCrypto.encrypt(json.encodeToString(BackupPayload.serializer(), payload).toByteArray(), password)
        }
        withContext(Dispatchers.IO) { writeTo(encrypted) }
        audit.log(AuditCategory.BACKUP, "Encrypted backup exported", "${payload.orders.size} orders, ${payload.menu.size} menu items")
        return BackupStats(payload.menu.size, payload.orders.size, payload.conversations.size, payload.createdAt, payload.customers.size)
    }

    override suspend fun restore(encrypted: ByteArray, password: CharArray): BackupStats {
        val payload = withContext(Dispatchers.Default) {
            val plain = BackupCrypto.decrypt(encrypted, password)
            try {
                json.decodeFromString(BackupPayload.serializer(), plain.decodeToString())
            } catch (e: Exception) {
                throw BackupCrypto.InvalidBackupException("Backup content could not be read")
            }
        }
        withContext(Dispatchers.IO) {
            db.withTransaction {
                db.orderDao().clear()
                db.conversationDao().clear()
                db.customerDao().clear()
                db.menuDao().clear()
                db.auditDao().clear()
                db.eventDao().clearKitchenEvents()
                db.eventDao().clearAutomationEvents()
                db.menuDao().insertAll(payload.menu)
                db.customerDao().insertAll(payload.customers)
                db.customerDao().insertAllAddresses(payload.customerAddresses)
                // Older backups use the previous status names; store them under the current lifecycle names.
                db.orderDao().insertOrders(payload.orders.map { it.copy(status = OrderStatus.fromStored(it.status).name) })
                db.orderDao().insertAllItems(payload.orderItems)
                db.orderDao().insertBookings(payload.deliveryBookings + payload.legacyBookings())
                db.orderDao().insertEvents(payload.orderEvents)
                db.conversationDao().insertAll(payload.conversations)
                db.conversationDao().insertAllMessages(payload.messages)
                db.auditDao().insertAll(payload.auditLog)
                db.eventDao().insertKitchenEvents(payload.kitchenEvents)
                db.eventDao().insertAutomationEvents(payload.automationEvents)
            }
        }
        // Safety: a restore never re-opens the kitchen or re-enables automation.
        val safeSettings = payload.settings.copy(
            kitchenStatus = if (payload.settings.setupCompleted) KitchenStatus.CLOSED else KitchenStatus.NEEDS_OWNER_SETUP,
            aiStatus = AiStatus.PAUSED,
            porterAutomationEnabled = false,
        )
        settingsRepository.replaceAll(safeSettings, payload.integrationConfig)
        statusRepository.clearAll()
        audit.log(
            AuditCategory.BACKUP, "Backup restored",
            "Kitchen CLOSED, AI PAUSED, Porter automation OFF. Re-enter API credentials.",
        )
        return BackupStats(payload.menu.size, payload.orders.size, payload.conversations.size, payload.createdAt, payload.customers.size)
    }

    private fun BackupPayload.legacyBookings(): List<DeliveryBookingEntity> {
        val addresses = orders.associate { it.id to it.deliveryAddress }
        return deliveries.map {
            DeliveryBookingEntity(
                orderId = it.orderId, attempt = 1, mode = it.mode, status = it.status, porterReference = it.porterReference,
                driverName = it.driverName, driverPhone = it.driverPhone, farePaise = it.farePaise, pickupAddress = "",
                dropAddress = addresses[it.orderId].orEmpty(), dropLatitude = null, dropLongitude = null,
                paymentMode = "NOT_RECORDED", failureReason = null, createdAt = it.bookedAt ?: it.updatedAt,
                updatedAt = it.updatedAt, bookedAt = it.bookedAt,
            )
        }
    }
}
