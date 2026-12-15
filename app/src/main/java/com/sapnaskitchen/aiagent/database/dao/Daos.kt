package com.sapnaskitchen.aiagent.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.AutomationEventEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerAddressEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DashboardStatsRow
import com.sapnaskitchen.aiagent.database.entity.DeliveryBookingEntity
import com.sapnaskitchen.aiagent.database.entity.KitchenEventEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEventEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface MenuDao {
    @Query("SELECT * FROM menu_items ORDER BY isArchived ASC, category COLLATE NOCASE, name COLLATE NOCASE")
    fun observeAll(): Flow<List<MenuItemEntity>>

    @Query("SELECT * FROM menu_items WHERE id = :id")
    suspend fun get(id: Long): MenuItemEntity?

    @Query("SELECT * FROM menu_items WHERE id IN (:ids)")
    suspend fun getMany(ids: List<Long>): List<MenuItemEntity>

    @Upsert
    suspend fun upsert(item: MenuItemEntity): Long

    @Query("UPDATE menu_items SET isAvailable = :available, updatedAt = :now WHERE id = :id")
    suspend fun setAvailability(id: Long, available: Boolean, now: Long)

    @Query("UPDATE menu_items SET isArchived = :archived, isAvailable = CASE WHEN :archived THEN 0 ELSE isAvailable END, updatedAt = :now WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean, now: Long)

    @Query("SELECT COUNT(*) FROM order_items WHERE menuItemId = :id")
    suspend fun orderReferences(id: Long): Int

    @Query("DELETE FROM menu_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM menu_items")
    suspend fun all(): List<MenuItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MenuItemEntity>)

    @Query("DELETE FROM menu_items")
    suspend fun clear()
}

data class CustomerRow(
    @Embedded val customer: CustomerEntity,
    val orderCount: Int,
    @Relation(parentColumn = "id", entityColumn = "customerId") val addresses: List<CustomerAddressEntity>,
)

@Dao
interface CustomerDao {
    @Transaction
    @Query(
        """
        SELECT c.*, (SELECT COUNT(*) FROM orders o WHERE o.customerId = c.id) AS orderCount
        FROM customers c
        WHERE :query = '' OR c.name LIKE '%' || :query || '%' OR c.phone LIKE '%' || :query || '%'
        ORDER BY c.updatedAt DESC
        """
    )
    fun observe(query: String): Flow<List<CustomerRow>>

    @Transaction
    @Query("SELECT c.*, (SELECT COUNT(*) FROM orders o WHERE o.customerId = c.id) AS orderCount FROM customers c WHERE c.id = :id")
    fun observeOne(id: Long): Flow<CustomerRow?>

    @Transaction
    @Query("SELECT c.*, (SELECT COUNT(*) FROM orders o WHERE o.customerId = c.id) AS orderCount FROM customers c WHERE c.phone = :phone")
    suspend fun findRowByPhone(phone: String): CustomerRow?

    @Query("SELECT * FROM customers WHERE phone = :phone")
    suspend fun findByPhone(phone: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun get(id: Long): CustomerEntity?

    @Insert
    suspend fun insert(customer: CustomerEntity): Long

    @Query("UPDATE customers SET name = :name, address = :address, updatedAt = :now WHERE id = :id")
    suspend fun update(id: Long, name: String, address: String, now: Long)

    @Query("UPDATE customers SET name = :name, notes = :notes, updatedAt = :now WHERE id = :id")
    suspend fun updateProfile(id: Long, name: String, notes: String, now: Long)

    @Query("SELECT * FROM customer_addresses WHERE customerId = :customerId ORDER BY isDefault DESC, updatedAt DESC")
    suspend fun addresses(customerId: Long): List<CustomerAddressEntity>

    @Query("SELECT * FROM customer_addresses WHERE id = :id")
    suspend fun address(id: Long): CustomerAddressEntity?

    @Insert
    suspend fun insertAddress(address: CustomerAddressEntity): Long

    @Update
    suspend fun updateAddress(address: CustomerAddressEntity)

    @Query("DELETE FROM customer_addresses WHERE id = :id")
    suspend fun deleteAddress(id: Long)

    @Query("UPDATE customer_addresses SET isDefault = 0 WHERE customerId = :customerId")
    suspend fun clearDefault(customerId: Long)

    @Query("SELECT * FROM customers")
    suspend fun all(): List<CustomerEntity>

    @Query("SELECT * FROM customer_addresses")
    suspend fun allAddresses(): List<CustomerAddressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CustomerEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllAddresses(items: List<CustomerAddressEntity>)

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
    @Query("SELECT * FROM orders WHERE status IN (:statuses) ORDER BY createdAt ASC")
    suspend fun byStatus(statuses: List<String>): List<OrderWithDetails>

    @Transaction
    @Query("SELECT * FROM orders WHERE createdAt >= :since ORDER BY createdAt DESC")
    fun observeSince(since: Long): Flow<List<OrderWithDetails>>

    @Transaction
    @Query("SELECT * FROM orders WHERE customerPhone = :phone ORDER BY createdAt DESC")
    fun observeForPhone(phone: String): Flow<List<OrderWithDetails>>

    @Transaction
    @Query("SELECT * FROM orders WHERE customerPhone = :phone AND status IN (:statuses) ORDER BY createdAt DESC")
    suspend fun forPhoneWithStatus(phone: String, statuses: List<String>): List<OrderWithDetails>

    @Transaction
    @Query("SELECT * FROM orders WHERE customerPhone = :phone AND createdAt >= :since AND status NOT IN ('DELIVERED', 'CANCELLED')")
    suspend fun recentActiveForPhone(phone: String, since: Long): List<OrderWithDetails>

    @Query("SELECT * FROM orders WHERE requestKey = :key")
    suspend fun findByRequestKey(key: String): OrderEntity?

    @Query("SELECT * FROM orders WHERE UPPER(REPLACE(orderNumber, '-', '')) = UPPER(REPLACE(:orderNumber, '-', '')) LIMIT 1")
    suspend fun findByOrderNumber(orderNumber: String): OrderEntity?

    @Query("UPDATE orders SET paymentStatus = :paymentStatus, paidAmountPaise = :paidAmountPaise, paymentVerifiedAt = :verifiedAt, paymentReference = :reference, updatedAt = :now WHERE id = :orderId")
    suspend fun updatePayment(orderId: Long, paymentStatus: String, paidAmountPaise: Long, verifiedAt: Long?, reference: String?, now: Long)

    @Query("SELECT COUNT(*) FROM orders WHERE createdAt >= :since")
    suspend fun countSince(since: Long): Int

    @Query("SELECT COUNT(*) FROM orders WHERE orderNumber LIKE :prefix || '%'")
    suspend fun countWithPrefix(prefix: String): Int

    @Insert
    suspend fun insert(order: OrderEntity): Long

    @Update
    suspend fun update(order: OrderEntity)

    @Insert
    suspend fun insertItems(items: List<OrderItemEntity>)

    @Query("DELETE FROM order_items WHERE orderId = :orderId")
    suspend fun deleteItems(orderId: Long)

    @Query("UPDATE orders SET needsManualReview = :flag, updatedAt = :now WHERE id = :id")
    suspend fun setManualReview(id: Long, flag: Boolean, now: Long)

    // ---- Booking attempts ----
    @Insert
    suspend fun insertBooking(booking: DeliveryBookingEntity): Long

    @Update
    suspend fun updateBooking(booking: DeliveryBookingEntity)

    @Query("SELECT * FROM delivery_bookings WHERE orderId = :orderId ORDER BY attempt ASC")
    suspend fun bookingsFor(orderId: Long): List<DeliveryBookingEntity>

    @Query("SELECT * FROM delivery_bookings WHERE status = :status")
    suspend fun bookingsWithStatus(status: String): List<DeliveryBookingEntity>

    // ---- Timeline ----
    @Insert
    suspend fun insertEvent(event: OrderEventEntity): Long

    @Query("SELECT * FROM order_events WHERE orderId = :orderId ORDER BY at ASC, id ASC")
    fun observeEvents(orderId: Long): Flow<List<OrderEventEntity>>

    /** All dashboard counters in one query, re-emitted whenever orders, bookings or conversations change. */
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM conversations WHERE createdAt >= :since OR lastMessageAt >= :since) AS enquiries,
          (SELECT COUNT(*) FROM orders WHERE createdAt >= :since) AS ordersToday,
          (SELECT COUNT(*) FROM orders WHERE status IN ('PENDING_OWNER_CONFIRMATION', 'AWAITING_CONFIRMATION')) AS pendingApproval,
          (SELECT COUNT(*) FROM orders WHERE status IN ('CONFIRMED', 'SENT_TO_KITCHEN')) AS confirmed,
          (SELECT COUNT(*) FROM orders WHERE status = 'PREPARING') AS preparing,
          (SELECT COUNT(*) FROM orders WHERE status IN ('READY', 'LOCATION_VALIDATION', 'AWAITING_BOOKING', 'BOOKING_IN_PROGRESS', 'BOOKING_FAILED')) AS ready,
          (SELECT COUNT(*) FROM orders WHERE status IN ('BOOKED', 'PICKED_UP')) AS outForDelivery,
          (SELECT COUNT(*) FROM delivery_bookings WHERE bookedAt >= :since) AS porterBookings,
          (SELECT COUNT(*) FROM orders WHERE status = 'DELIVERED' AND COALESCE(deliveredAt, updatedAt) >= :since) AS deliveredToday,
          (SELECT COUNT(*) FROM orders WHERE (needsManualReview = 1 OR status = 'NEEDS_MANUAL_REVIEW') AND status NOT IN ('DELIVERED', 'CANCELLED')) AS manualReview,
          (SELECT COALESCE(SUM(totalPaise), 0) FROM orders WHERE status = 'DELIVERED' AND COALESCE(deliveredAt, updatedAt) >= :since) AS revenueTodayPaise,
          (SELECT COUNT(*) FROM orders WHERE status NOT IN ('DELIVERED', 'CANCELLED')) AS activeOrders,
          (SELECT COALESCE(SUM(paidAmountPaise), 0) FROM orders WHERE paymentStatus = 'PAID_VERIFIED' AND COALESCE(paymentVerifiedAt, updatedAt) >= :since) AS verifiedTurnoverTodayPaise,
          (SELECT COUNT(*) FROM orders) AS totalOrdersAllTime,
          (SELECT COUNT(*) FROM orders WHERE paymentStatus = 'PAID_VERIFIED') AS paidOrdersCount,
          (SELECT COUNT(*) FROM orders WHERE paymentStatus != 'PAID_VERIFIED' AND status != 'CANCELLED') AS unpaidOrdersCount,
          (SELECT COUNT(*) FROM orders WHERE status IN ('NEW', 'COLLECTING_DETAILS', 'AWAITING_CONFIRMATION', 'PENDING_OWNER_CONFIRMATION', 'CONFIRMED', 'SENT_TO_KITCHEN', 'PREPARING', 'READY', 'LOCATION_VALIDATION', 'AWAITING_BOOKING', 'BOOKING_IN_PROGRESS', 'NEEDS_MANUAL_REVIEW', 'BOOKING_FAILED')) AS pendingOrdersCount,
          (SELECT COUNT(*) FROM orders WHERE status = 'DELIVERED') AS completedOrdersCount,
          (SELECT COALESCE(AVG(paidAmountPaise), 0) FROM orders WHERE paymentStatus = 'PAID_VERIFIED' AND paidAmountPaise > 0) AS averageVerifiedOrderValuePaise
        """
    )
    fun observeDashboardStats(since: Long): Flow<DashboardStatsRow>

    // ---- Backup ----
    @Query("SELECT * FROM orders")
    suspend fun allOrders(): List<OrderEntity>

    @Query("SELECT * FROM order_items")
    suspend fun allItems(): List<OrderItemEntity>

    @Query("SELECT * FROM delivery_bookings")
    suspend fun allBookings(): List<DeliveryBookingEntity>

    @Query("SELECT * FROM order_events")
    suspend fun allEvents(): List<OrderEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrders(items: List<OrderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllItems(items: List<OrderItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookings(items: List<DeliveryBookingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(items: List<OrderEventEntity>)

    @Query("DELETE FROM orders")
    suspend fun clear()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY lastMessageAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observe(id: Long): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun get(id: Long): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE customerPhone = :phone")
    suspend fun findByPhone(phone: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE notificationTitle = :title OR customerName = :title")
    suspend fun findByTitle(title: String): List<ConversationEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, id ASC")
    suspend fun messages(conversationId: Long): List<MessageEntity>

    @Insert
    suspend fun insert(conversation: ConversationEntity): Long

    /** Returns -1 when a message with the same externalKey already exists (duplicate notification). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("UPDATE messages SET outgoingState = :state WHERE id = :id")
    suspend fun setOutgoingState(id: Long, state: String)

    @Query("UPDATE conversations SET lastMessagePreview = :preview, lastMessageAt = :at WHERE id = :id")
    suspend fun updatePreview(id: Long, preview: String, at: Long)

    @Query("UPDATE conversations SET unreadCount = unreadCount + 1 WHERE id = :id")
    suspend fun incrementUnread(id: Long)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE conversations SET aiEnabled = :enabled WHERE id = :id")
    suspend fun setAiEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE conversations SET manualTakeover = :takeover, takeoverAt = :at WHERE id = :id")
    suspend fun setTakeover(id: Long, takeover: Boolean, at: Long?)

    @Query("UPDATE conversations SET sendLockHolder = :holder, sendLockUntil = :until WHERE id = :id")
    suspend fun setSendLock(id: Long, holder: String, until: Long)

    @Query("SELECT COUNT(*) FROM messages WHERE direction = 'OUTGOING' AND outgoingState = 'DRAFT'")
    fun observeDraftCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM conversations WHERE manualTakeover = 1")
    fun observeTakeoverCount(): Flow<Int>

    @Query("UPDATE conversations SET agentState = :state WHERE id = :id")
    suspend fun setAgentState(id: Long, state: String)

    @Query("UPDATE conversations SET notificationTitle = :title WHERE id = :id")
    suspend fun setNotificationTitle(id: Long, title: String?)

    @Query("UPDATE conversations SET workflowState = :state, takeoverReason = :reason, lastCompletedStep = :lastStep, activeIncidentKey = :incidentKey, linkedOrderId = COALESCE(:orderId, linkedOrderId) WHERE id = :id")
    suspend fun updateWorkflowState(id: Long, state: String, reason: String, lastStep: String, incidentKey: String?, orderId: Long?)

    @Query("UPDATE conversations SET failedUnderstandCount = :count WHERE id = :id")
    suspend fun setFailedUnderstandCount(id: Long, count: Int)

    @Query("UPDATE conversations SET assignedAgentName = :agent, workflowState = 'HUMAN_ASSIGNED', manualTakeover = 1, takeoverAt = COALESCE(takeoverAt, :now) WHERE id = :id")
    suspend fun assignAgent(id: Long, agent: String, now: Long)

    @Query("UPDATE conversations SET takeoverBy = :by, takeoverAt = COALESCE(takeoverAt, :now), manualTakeover = 1, workflowState = 'HUMAN_HANDLING', sendLockHolder = 'OWNER', sendLockUntil = :lockUntil WHERE id = :id")
    suspend fun ownerTakeOver(id: Long, by: String, now: Long, lockUntil: Long)

    @Query("UPDATE conversations SET workflowState = :state WHERE id = :id")
    suspend fun setWorkflowStateOnly(id: Long, state: String)

    @Query("SELECT * FROM conversations WHERE workflowState IN ('AI_PROCESSING', 'NEEDS_HUMAN', 'HUMAN_ASSIGNED', 'HUMAN_HANDLING', 'WAITING_FOR_CUSTOMER', 'AI_UNCERTAIN', 'SYSTEM_ERROR')")
    suspend fun attentionQueue(): List<ConversationEntity>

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
interface EventDao {
    @Insert
    suspend fun insertKitchenEvent(event: KitchenEventEntity): Long

    @Query("SELECT * FROM kitchen_events ORDER BY at DESC, id DESC LIMIT :limit")
    fun observeKitchenEvents(limit: Int): Flow<List<KitchenEventEntity>>

    /** Returns -1 if [AutomationEventEntity.dedupeKey] was already recorded. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAutomationEvent(event: AutomationEventEntity): Long

    @Query("UPDATE automation_events SET status = :status, summary = :summary, orderId = :orderId WHERE id = :id")
    suspend fun updateAutomationEvent(id: Long, status: String, summary: String, orderId: Long?)

    @Query("SELECT * FROM automation_events ORDER BY at DESC, id DESC LIMIT :limit")
    fun observeAutomationEvents(limit: Int): Flow<List<AutomationEventEntity>>

    @Query("DELETE FROM automation_events WHERE at < :before")
    suspend fun deleteAutomationOlderThan(before: Long)

    @Query("SELECT * FROM kitchen_events")
    suspend fun allKitchenEvents(): List<KitchenEventEntity>

    @Query("SELECT * FROM automation_events")
    suspend fun allAutomationEvents(): List<AutomationEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKitchenEvents(items: List<KitchenEventEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAutomationEvents(items: List<AutomationEventEntity>)

    @Query("DELETE FROM kitchen_events")
    suspend fun clearKitchenEvents()

    @Query("DELETE FROM automation_events")
    suspend fun clearAutomationEvents()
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
