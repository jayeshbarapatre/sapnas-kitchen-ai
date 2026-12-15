package com.sapnaskitchen.aiagent.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.sapnaskitchen.aiagent.database.entity.OwnerNotificationEntity
import com.sapnaskitchen.aiagent.database.entity.PaymentRecordEntity
import com.sapnaskitchen.aiagent.database.entity.TakeoverIncidentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payment_records ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<PaymentRecordEntity>>

    @Query("SELECT * FROM payment_records WHERE orderId = :orderId ORDER BY createdAt DESC, id DESC")
    fun observeForOrder(orderId: Long): Flow<List<PaymentRecordEntity>>

    @Query("SELECT * FROM payment_records WHERE orderId = :orderId ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun latestForOrder(orderId: Long): PaymentRecordEntity?

    @Query("SELECT * FROM payment_records WHERE dedupeKey = :key LIMIT 1")
    suspend fun findByDedupeKey(key: String): PaymentRecordEntity?

    @Query("SELECT * FROM payment_records WHERE gatewayTransactionId = :txId LIMIT 1")
    suspend fun findByGatewayTxId(txId: String): PaymentRecordEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: PaymentRecordEntity): Long

    @Update
    suspend fun update(entity: PaymentRecordEntity)
}

@Dao
interface OwnerNotificationDao {
    @Query("SELECT * FROM owner_notifications ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeAll(limit: Int = 200): Flow<List<OwnerNotificationEntity>>

    @Query("SELECT COUNT(*) FROM owner_notifications WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM owner_notifications WHERE isRead = 0 AND category = 'TAKEOVER'")
    fun observeCriticalUnreadCount(): Flow<Int>

    @Query("SELECT * FROM owner_notifications WHERE eventKey = :eventKey LIMIT 1")
    suspend fun findByEventKey(eventKey: String): OwnerNotificationEntity?

    @Query("SELECT * FROM owner_notifications WHERE deliveryStatus IN ('FCM_FAILED', 'FCM_QUEUED') AND retryCount < 3")
    suspend fun retryable(): List<OwnerNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: OwnerNotificationEntity): Long

    @Query("UPDATE owner_notifications SET isRead = 1, updatedAt = :now WHERE id = :id")
    suspend fun markRead(id: Long, now: Long)

    @Query("UPDATE owner_notifications SET isRead = 1, updatedAt = :now WHERE isRead = 0")
    suspend fun markAllRead(now: Long)

    @Query("UPDATE owner_notifications SET deliveryStatus = :status, deliveryError = :error, retryCount = :retryCount, updatedAt = :now WHERE id = :id")
    suspend fun updateDelivery(id: Long, status: String, error: String?, retryCount: Int, now: Long)
}

@Dao
interface TakeoverDao {
    @Query("SELECT * FROM takeover_incidents ORDER BY CASE WHEN state != 'RESOLVED' THEN 0 ELSE 1 END, createdAt DESC, id DESC")
    fun observeAll(): Flow<List<TakeoverIncidentEntity>>

    @Query("SELECT * FROM takeover_incidents WHERE conversationId = :conversationId ORDER BY createdAt DESC LIMIT 1")
    suspend fun latestForConversation(conversationId: Long): TakeoverIncidentEntity?

    @Query("SELECT * FROM takeover_incidents WHERE incidentKey = :key LIMIT 1")
    suspend fun findByIncidentKey(key: String): TakeoverIncidentEntity?

    @Query("SELECT * FROM takeover_incidents WHERE state != 'RESOLVED' AND conversationId = :conversationId LIMIT 1")
    suspend fun activeForConversation(conversationId: Long): TakeoverIncidentEntity?

    @Query("SELECT COUNT(*) FROM takeover_incidents WHERE state NOT IN ('RESOLVED', 'AI_RESUMED', 'AI_ACTIVE')")
    fun observeActiveCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: TakeoverIncidentEntity): Long

    @Update
    suspend fun update(entity: TakeoverIncidentEntity)
}
