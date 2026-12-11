package com.sapnaskitchen.aiagent.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DashboardStatsRow
import com.sapnaskitchen.aiagent.database.entity.DeliveryEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface MenuDao {
    @Query("SELECT * FROM menu_items ORDER BY category COLLATE NOCASE, name COLLATE NOCASE")
    fun observeAll(): Flow<List<MenuItemEntity>>

    @Query("SELECT * FROM menu_items WHERE id = :id")
    suspend fun get(id: Long): MenuItemEntity?

    @Upsert
    suspend fun upsert(item: MenuItemEntity): Long

    @Query("UPDATE menu_items SET isAvailable = :available, updatedAt = :now WHERE id = :id")
    suspend fun setAvailability(id: Long, available: Boolean, now: Long)

    @Query("DELETE FROM menu_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM menu_items")
    suspend fun all(): List<MenuItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MenuItemEntity>)

    @Query("DELETE FROM menu_items")
    suspend fun clear()
}

@Dao
interface CustomerDao {
    @Query("SELECT * FROM customers WHERE phone = :phone")
    suspend fun findByPhone(phone: String): CustomerEntity?

    @Insert
    suspend fun insert(customer: CustomerEntity): Long

    @Query("UPDATE customers SET name = :name, address = :address, updatedAt = :now WHERE id = :id")
    suspend fun update(id: Long, name: String, address: String, now: Long)

    @Query("SELECT * FROM customers")
    suspend fun all(): List<CustomerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CustomerEntity>)

    @Query("DELETE FROM customers")
    suspend fun clear()
}

@Dao
interface OrderDao {
    @Transaction
    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<OrderWithDetails>>

    @Transaction
    @Query("SELECT * FROM orders WHERE id = :id")
    fun observe(id: Long): Flow<OrderWithDetails?>

    @Transaction
    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun get(id: Long): OrderWithDetails?

    @Transaction
    @Query("SELECT * FROM orders WHERE status IN (:statuses) ORDER BY createdAt ASC")
    fun observeByStatus(statuses: List<String>): Flow<List<OrderWithDetails>>

    @Transaction
    @Query("SELECT * FROM orders WHERE createdAt >= :since ORDER BY createdAt DESC")
    fun observeSince(since: Long): Flow<List<OrderWithDetails>>

    @Query("SELECT COUNT(*) FROM orders WHERE createdAt >= :since")
    suspend fun countSince(since: Long): Int

    @Insert
    suspend fun insert(order: OrderEntity): Long

    @Insert
    suspend fun insertItems(items: List<OrderItemEntity>)

    @Query("UPDATE orders SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, now: Long)

    @Query("UPDATE orders SET needsManualReview = :flag, updatedAt = :now WHERE id = :id")
    suspend fun setManualReview(id: Long, flag: Boolean, now: Long)

    /** All dashboard counters in one query, re-emitted whenever orders, deliveries or conversations change. */
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM conversations WHERE createdAt >= :since OR lastMessageAt >= :since) AS enquiries,
          (SELECT COUNT(*) FROM orders WHERE createdAt >= :since) AS ordersToday,
          (SELECT COUNT(*) FROM orders WHERE status = 'PENDING_APPROVAL') AS pendingApproval,
          (SELECT COUNT(*) FROM orders WHERE status = 'CONFIRMED') AS confirmed,
          (SELECT COUNT(*) FROM orders WHERE status = 'PREPARING') AS preparing,
          (SELECT COUNT(*) FROM orders WHERE status = 'READY') AS ready,
          (SELECT COUNT(*) FROM orders WHERE status = 'OUT_FOR_DELIVERY') AS outForDelivery,
          (SELECT COUNT(*) FROM deliveries WHERE bookedAt >= :since) AS porterBookings,
          (SELECT COUNT(*) FROM orders WHERE status = 'DELIVERED' AND updatedAt >= :since) AS deliveredToday,
          (SELECT COUNT(*) FROM orders WHERE needsManualReview = 1 AND status NOT IN ('DELIVERED', 'CANCELLED')) AS manualReview,
          (SELECT COALESCE(SUM(totalPaise), 0) FROM orders WHERE status = 'DELIVERED' AND updatedAt >= :since) AS revenueTodayPaise,
          (SELECT COUNT(*) FROM orders WHERE status NOT IN ('DELIVERED', 'CANCELLED')) AS activeOrders
        """
    )
    fun observeDashboardStats(since: Long): Flow<DashboardStatsRow>

    @Upsert
    suspend fun upsertDelivery(delivery: DeliveryEntity)

    @Query("SELECT * FROM orders")
    suspend fun allOrders(): List<OrderEntity>

    @Query("SELECT * FROM order_items")
    suspend fun allItems(): List<OrderItemEntity>

    @Query("SELECT * FROM deliveries")
    suspend fun allDeliveries(): List<DeliveryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrders(items: List<OrderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllItems(items: List<OrderItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeliveries(items: List<DeliveryEntity>)

    @Query("DELETE FROM orders")
    suspend fun clear()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY lastMessageAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observe(id: Long): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE customerPhone = :phone")
    suspend fun findByPhone(phone: String): ConversationEntity?

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Insert
    suspend fun insert(conversation: ConversationEntity): Long

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("UPDATE conversations SET lastMessagePreview = :preview, lastMessageAt = :at WHERE id = :id")
    suspend fun updatePreview(id: Long, preview: String, at: Long)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE conversations SET aiEnabled = :enabled WHERE id = :id")
    suspend fun setAiEnabled(id: Long, enabled: Boolean)

    @Query("SELECT * FROM conversations")
    suspend fun all(): List<ConversationEntity>

    @Query("SELECT * FROM messages")
    suspend fun allMessages(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ConversationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllMessages(items: List<MessageEntity>)

    @Query("DELETE FROM conversations")
    suspend fun clear()
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_log ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AuditLogEntity>>

    @Insert
    suspend fun insert(entry: AuditLogEntity)

    @Query("DELETE FROM audit_log WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("SELECT * FROM audit_log")
    suspend fun all(): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<AuditLogEntity>)

    @Query("DELETE FROM audit_log")
    suspend fun clear()
}
