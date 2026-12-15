package com.sapnaskitchen.aiagent.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** v6: Verified payment & QR tracking per order. Unique [dedupeKey] & [gatewayTransactionId] prevent duplicates. */
@Serializable
@Entity(
    tableName = "payment_records",
    foreignKeys = [ForeignKey(OrderEntity::class, ["id"], ["orderId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("orderId"),
        Index("status"),
        Index("createdAt"),
        Index(value = ["dedupeKey"], unique = true),
        Index(value = ["gatewayTransactionId"], unique = true),
    ],
)
data class PaymentRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val orderNumber: String,
    val customerPhone: String,
    val amountPaise: Long,
    val method: String,
    val status: String,
    val gatewayTransactionId: String? = null,
    val qrPayload: String? = null,
    val screenshotNote: String? = null,
    val dedupeKey: String,
    val failureReason: String? = null,
    val verifiedAt: Long? = null,
    val verifiedBy: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** v6: Persistent owner notifications (Order, Takeover, Payment, System) with unique [eventKey] dedupe. */
@Serializable
@Entity(
    tableName = "owner_notifications",
    indices = [
        Index(value = ["eventKey"], unique = true),
        Index("category"),
        Index("isRead"),
        Index("createdAt"),
        Index("orderId"),
        Index("conversationId"),
    ],
)
data class OwnerNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventKey: String,
    val category: String,
    val eventType: String,
    val priority: String,
    val title: String,
    val body: String,
    val orderId: Long? = null,
    val orderNumber: String? = null,
    val conversationId: Long? = null,
    val customerPhone: String? = null,
    val statusLabel: String? = null,
    val amountPaise: Long? = null,
    val takeoverReason: String? = null,
    val lastCustomerMessage: String? = null,
    val lastCompletedStep: String? = null,
    val requiredAction: String? = null,
    val isRead: Boolean = false,
    val deliveryStatus: String,
    val deliveryError: String? = null,
    val retryCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

/** v6: Human-in-the-loop AI takeover incidents with unique unresolved [incidentKey] protection. */
@Serializable
@Entity(
    tableName = "takeover_incidents",
    foreignKeys = [ForeignKey(ConversationEntity::class, ["id"], ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["incidentKey"], unique = true),
        Index("conversationId"),
        Index("state"),
        Index("orderId"),
        Index("createdAt"),
    ],
)
data class TakeoverIncidentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val incidentKey: String,
    val conversationId: Long,
    val customerPhone: String,
    val customerName: String,
    val orderId: Long? = null,
    val orderNumber: String? = null,
    val state: String,
    val reason: String,
    val reasonDetail: String,
    val lastCustomerMessage: String,
    val lastCompletedStep: String,
    val requiredAction: String,
    val assignedAgent: String? = null,
    val takenOverBy: String? = null,
    val takenOverAt: Long? = null,
    val resolvedBy: String? = null,
    val resolvedAt: Long? = null,
    val escalatedCount: Int = 1,
    val createdAt: Long,
    val updatedAt: Long,
)
