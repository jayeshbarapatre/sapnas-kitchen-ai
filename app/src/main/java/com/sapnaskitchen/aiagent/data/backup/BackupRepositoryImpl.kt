package com.sapnaskitchen.aiagent.data.backup

import androidx.room.withTransaction
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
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

@Serializable
data class BackupPayload(
    val formatVersion: Int = 1,
    val createdAt: Long,
    val settings: OwnerSettings,
    val integrationConfig: IntegrationConfig,
    val menu: List<MenuItemEntity>,
    val customers: List<CustomerEntity>,
    val orders: List<OrderEntity>,
    val orderItems: List<OrderItemEntity>,
    val deliveries: List<DeliveryEntity>,
    val conversations: List<ConversationEntity>,
    val messages: List<MessageEntity>,
    val auditLog: List<AuditLogEntity>,
)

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
                    deliveries = db.orderDao().allDeliveries(),
                    conversations = db.conversationDao().all(),
                    messages = db.conversationDao().allMessages(),
                    auditLog = db.auditDao().all(),
                )
            }
        }
        val encrypted = withContext(Dispatchers.Default) {
            BackupCrypto.encrypt(json.encodeToString(BackupPayload.serializer(), payload).toByteArray(), password)
        }
        withContext(Dispatchers.IO) { writeTo(encrypted) }
        audit.log(AuditCategory.BACKUP, "Encrypted backup exported", "${payload.orders.size} orders, ${payload.menu.size} menu items")
        return BackupStats(payload.menu.size, payload.orders.size, payload.conversations.size, payload.createdAt)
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
                db.menuDao().insertAll(payload.menu)
                db.customerDao().insertAll(payload.customers)
                db.orderDao().insertOrders(payload.orders)
                db.orderDao().insertAllItems(payload.orderItems)
                db.orderDao().insertDeliveries(payload.deliveries)
                db.conversationDao().insertAll(payload.conversations)
                db.conversationDao().insertAllMessages(payload.messages)
                db.auditDao().insertAll(payload.auditLog)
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
        return BackupStats(payload.menu.size, payload.orders.size, payload.conversations.size, payload.createdAt)
    }
}
