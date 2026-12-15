package com.sapnaskitchen.aiagent.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** v5: automation outbox + history. [dedupeKey] is unique so one trigger can never produce two messages. */
@Serializable
@Entity(
    tableName = "automation_messages",
    indices = [Index(value = ["dedupeKey"], unique = true), Index("status"), Index("orderId"), Index("createdAt")],
)
data class AutomationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val customerPhone: String,
    val customerName: String,
    val orderId: Long?,
    val orderNumber: String?,
    val conversationId: Long?,
    val content: String,
    val attachmentKind: String,
    val attachmentId: Long?,
    val dedupeKey: String,
    val status: String,
    val error: String?,
    val retryCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val sentAt: Long?,
    val providerMessageId: String?,
    val networkError: Boolean,
)

/** v5: uploaded menu files (image or PDF). Files live in the app's private storage, never in shared storage. */
@Serializable
@Entity(tableName = "menu_documents", indices = [Index("active")])
data class MenuDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val kind: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val active: Boolean,
    val uploadedAt: Long,
    val updatedAt: Long,
)

/** v5: payment QR codes. Files live in the app's private storage. */
@Serializable
@Entity(tableName = "payment_qrs", indices = [Index("active")])
data class PaymentQrEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val upiId: String,
    val payeeName: String,
    val notes: String,
    val fileName: String,
    val mimeType: String,
    val active: Boolean,
    val validUntil: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)
