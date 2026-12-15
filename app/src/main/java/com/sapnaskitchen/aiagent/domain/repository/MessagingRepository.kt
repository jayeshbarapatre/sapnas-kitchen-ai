package com.sapnaskitchen.aiagent.domain.repository

import com.sapnaskitchen.aiagent.domain.model.AutoMessage
import com.sapnaskitchen.aiagent.domain.model.AutoMessageType
import com.sapnaskitchen.aiagent.domain.model.MenuDocument
import com.sapnaskitchen.aiagent.domain.model.PaymentQr
import kotlinx.coroutines.flow.Flow

/** Automation history, menu documents and payment QRs. Files are kept in app-private storage only. */
interface MessagingRepository {
    fun observeMessages(limit: Int = 300): Flow<List<AutoMessage>>
    fun observeMessagesForOrder(orderId: Long): Flow<List<AutoMessage>>

    /** Inserts once per dedupe key. Returns the new id, or null when the key already exists (duplicate). */
    suspend fun insertMessage(m: AutoMessage): Long?
    suspend fun updateMessage(m: AutoMessage)
    suspend fun getMessage(id: Long): AutoMessage?
    suspend fun findByKey(key: String): AutoMessage?
    suspend fun retryable(): List<AutoMessage>
    suspend fun lastSent(type: AutoMessageType, phone: String): AutoMessage?
    suspend fun messagesForOrder(type: AutoMessageType, orderId: Long): List<AutoMessage>

    fun observeMenuDocuments(): Flow<List<MenuDocument>>
    suspend fun getMenuDocument(id: Long): MenuDocument?
    suspend fun activeMenuDocument(): MenuDocument?

    /** Stores the bytes privately and records the document. [activate] makes it the only active menu. */
    suspend fun addMenuDocument(title: String, mimeType: String, bytes: ByteArray, activate: Boolean): Long
    suspend fun replaceMenuDocumentFile(id: Long, mimeType: String, bytes: ByteArray)
    suspend fun renameMenuDocument(id: Long, title: String)
    suspend fun activateMenuDocument(id: Long)
    suspend fun deleteMenuDocument(id: Long)

    fun observeQrs(): Flow<List<PaymentQr>>
    suspend fun getQr(id: Long): PaymentQr?
    suspend fun activeQr(): PaymentQr?
    suspend fun addQr(label: String, upiId: String, payeeName: String, notes: String, validUntil: Long?, mimeType: String, bytes: ByteArray, activate: Boolean): Long
    suspend fun updateQrDetails(id: Long, label: String, upiId: String, payeeName: String, notes: String, validUntil: Long?)
    suspend fun replaceQrImage(id: Long, mimeType: String, bytes: ByteArray)
    suspend fun activateQr(id: Long)
    suspend fun deactivateQr(id: Long)
    suspend fun deleteQr(id: Long)

    /** Reads a stored file. Null if it is missing on disk. */
    suspend fun readMenuFile(doc: MenuDocument): ByteArray?
    suspend fun readQrFile(qr: PaymentQr): ByteArray?
}
