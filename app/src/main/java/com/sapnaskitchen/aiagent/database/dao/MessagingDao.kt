package com.sapnaskitchen.aiagent.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.sapnaskitchen.aiagent.database.entity.AutomationMessageEntity
import com.sapnaskitchen.aiagent.database.entity.MenuDocumentEntity
import com.sapnaskitchen.aiagent.database.entity.PaymentQrEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessagingDao {
    // ---- outbox / history ----
    /** Returns -1 when the dedupe key already exists (duplicate trigger): nothing is written. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: AutomationMessageEntity): Long

    @Update suspend fun updateMessage(m: AutomationMessageEntity)

    @Query("SELECT * FROM automation_messages WHERE id = :id")
    suspend fun message(id: Long): AutomationMessageEntity?

    @Query("SELECT * FROM automation_messages WHERE dedupeKey = :key")
    suspend fun messageByKey(key: String): AutomationMessageEntity?

    @Query("SELECT * FROM automation_messages ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeMessages(limit: Int): Flow<List<AutomationMessageEntity>>

    @Query("SELECT * FROM automation_messages WHERE orderId = :orderId ORDER BY createdAt DESC, id DESC")
    fun observeForOrder(orderId: Long): Flow<List<AutomationMessageEntity>>

    @Query("SELECT * FROM automation_messages WHERE status IN ('PENDING','RETRYING') OR (status = 'FAILED' AND networkError = 1) ORDER BY createdAt")
    suspend fun retryable(): List<AutomationMessageEntity>

    @Query("SELECT * FROM automation_messages WHERE type = :type AND customerPhone = :phone AND status IN ('READY','HANDED_OFF','SENT') ORDER BY createdAt DESC LIMIT 1")
    suspend fun lastSent(type: String, phone: String): AutomationMessageEntity?

    @Query("SELECT * FROM automation_messages WHERE type = :type AND orderId = :orderId ORDER BY createdAt DESC")
    suspend fun forOrder(type: String, orderId: Long): List<AutomationMessageEntity>

    // ---- menu documents ----
    @Insert suspend fun insertMenuDocument(d: MenuDocumentEntity): Long
    @Update suspend fun updateMenuDocument(d: MenuDocumentEntity)
    @Query("DELETE FROM menu_documents WHERE id = :id") suspend fun deleteMenuDocument(id: Long)
    @Query("SELECT * FROM menu_documents WHERE id = :id") suspend fun menuDocument(id: Long): MenuDocumentEntity?
    @Query("SELECT * FROM menu_documents WHERE active = 1 ORDER BY updatedAt DESC LIMIT 1") suspend fun activeMenuDocument(): MenuDocumentEntity?
    @Query("SELECT * FROM menu_documents ORDER BY active DESC, updatedAt DESC") fun observeMenuDocuments(): Flow<List<MenuDocumentEntity>>
    @Query("UPDATE menu_documents SET active = 0") suspend fun clearActiveMenu()

    @Transaction
    suspend fun activateMenuDocument(id: Long, now: Long) {
        clearActiveMenu()
        menuDocument(id)?.let { updateMenuDocument(it.copy(active = true, updatedAt = now)) }
    }

    // ---- payment QR ----
    @Insert suspend fun insertQr(q: PaymentQrEntity): Long
    @Update suspend fun updateQr(q: PaymentQrEntity)
    @Query("DELETE FROM payment_qrs WHERE id = :id") suspend fun deleteQr(id: Long)
    @Query("SELECT * FROM payment_qrs WHERE id = :id") suspend fun qr(id: Long): PaymentQrEntity?
    @Query("SELECT * FROM payment_qrs WHERE active = 1 ORDER BY updatedAt DESC LIMIT 1") suspend fun activeQr(): PaymentQrEntity?
    @Query("SELECT * FROM payment_qrs ORDER BY active DESC, updatedAt DESC") fun observeQrs(): Flow<List<PaymentQrEntity>>
    @Query("UPDATE payment_qrs SET active = 0") suspend fun clearActiveQr()

    @Transaction
    suspend fun activateQr(id: Long, now: Long) {
        clearActiveQr()
        qr(id)?.let { updateQr(it.copy(active = true, updatedAt = now)) }
    }
}
