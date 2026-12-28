package com.sapnaskitchen.aiagent.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.Serializable

// Entities are @Serializable so they can be written into the encrypted backup file as-is.

@Serializable
@Entity(tableName = "menu_items")
data class MenuItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val category: String,
    val pricePaise: Long,
    val isVeg: Boolean,
    val isAvailable: Boolean,
    val prepTimeMinutes: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** v3: archived instead of deleted once referenced by orders. */
    @ColumnInfo(defaultValue = "0") val isArchived: Boolean = false,
    @ColumnInfo(defaultValue = "") val photoUri: String = "",
    @ColumnInfo(defaultValue = "[]") val variantsJson: String = "[]",
    @ColumnInfo(defaultValue = "[]") val addonsJson: String = "[]",
    val availableUntil: Long? = null,
    @ColumnInfo(defaultValue = "'plate'") val unit: String = "plate",
)

@Serializable
@Entity(tableName = "customers", indices = [Index(value = ["phone"], unique = true)])
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val address: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    /** v8: locality, e.g. "Maninagar". */
    @ColumnInfo(defaultValue = "''") val area: String = "",
)

/** v3: a customer can have several drop addresses. Each belongs to exactly one customer. */
@Serializable
@Entity(
    tableName = "customer_addresses",
    foreignKeys = [ForeignKey(CustomerEntity::class, ["id"], ["customerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("customerId")],
)
data class CustomerAddressEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val label: String,
    val address: String,
    val latitude: Double?,
    val longitude: Double?,
    val isDefault: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
@Entity(
    tableName = "orders",
    indices = [
        Index("status"), Index("createdAt"), Index(value = ["orderNumber"], unique = true),
        Index("customerPhone"), Index(value = ["requestKey"], unique = true), Index("orderAt"),
        Index("requestedDeliveryAt"),
    ],
)
data class OrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderNumber: String,
    val customerId: Long?,
    val customerName: String,
    val customerPhone: String,
    val deliveryAddress: String,
    val status: String,
    val source: String,
    val subtotalPaise: Long,
    val deliveryFeePaise: Long,
    val totalPaise: Long,
    val notes: String,
    val estimatedDeliveryMinutes: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** v2: flagged for the owner to look at (e.g. received while the kitchen was closed). */
    @ColumnInfo(defaultValue = "0") val needsManualReview: Boolean = false,
    /** v2: the request arrived while the kitchen was CLOSED / not set up. */
    @ColumnInfo(defaultValue = "0") val receivedWhileClosed: Boolean = false,
    // ---- v3 (order engine) ----
    val dropAddressId: Long? = null,
    val dropLatitude: Double? = null,
    val dropLongitude: Double? = null,
    val customerConfirmedAt: Long? = null,
    val ownerApprovedAt: Long? = null,
    val confirmedAt: Long? = null,
    val estimatedDeliveryAt: Long? = null,
    val readyAt: Long? = null,
    val deliveredAt: Long? = null,
    val cancelledAt: Long? = null,
    val cancelReason: String? = null,
    @ColumnInfo(defaultValue = "0") val priorityRequested: Boolean = false,
    @ColumnInfo(defaultValue = "''") val priorityNote: String = "",
    val conversationId: Long? = null,
    /** Idempotency key for automated/AI-created orders. Unique when present. */
    val requestKey: String? = null,
    // ---- v6 (verified payments) ----
    @ColumnInfo(defaultValue = "'UNPAID'") val paymentStatus: String = "UNPAID",
    @ColumnInfo(defaultValue = "0") val paidAmountPaise: Long = 0,
    val paymentVerifiedAt: Long? = null,
    val paymentReference: String? = null,
    // ---- v8 (business manager) ----
    @ColumnInfo(defaultValue = "0") val discountPaise: Long = 0,
    /** UPI / CASH / OTHER; empty for orders created before v8. */
    @ColumnInfo(defaultValue = "''") val paymentMethod: String = "",
    @ColumnInfo(defaultValue = "''") val area: String = "",
    /** Business date/time of the order (booking time). Migrated from createdAt. */
    @ColumnInfo(defaultValue = "0") val orderAt: Long = 0,
    // ---- v10 (advance order booking & delivery reminders) ----
    val requestedDeliveryAt: Long? = null,
    @ColumnInfo(defaultValue = "180") val reminderMinutesBefore: Int = 180,
    val reminderSentAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "order_items",
    foreignKeys = [ForeignKey(OrderEntity::class, ["id"], ["orderId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("orderId")],
)
data class OrderItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val menuItemId: Long?,
    val name: String,
    val unitPricePaise: Long,
    val quantity: Int,
    /** v8: cost of one unit at the time the order was saved. Null = no cost recorded (orders before v8). */
    val unitCostPaise: Long? = null,
    @ColumnInfo(defaultValue = "'plate'") val unit: String = "plate",
)

/** v3: one row per booking attempt (replaces the single-row v1/v2 `deliveries` table). */
@Serializable
@Entity(
    tableName = "delivery_bookings",
    foreignKeys = [ForeignKey(OrderEntity::class, ["id"], ["orderId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("orderId"), Index("status"), Index("bookedAt")],
)
data class DeliveryBookingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val attempt: Int,
    val mode: String,
    val status: String,
    val porterReference: String?,
    val driverName: String?,
    val driverPhone: String?,
    val farePaise: Long?,
    val pickupAddress: String,
    val dropAddress: String,
    val dropLatitude: Double?,
    val dropLongitude: Double?,
    val paymentMode: String,
    val failureReason: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val bookedAt: Long?,
    /** v5: tracking link from the actual Porter booking (never generated by the app). */
    val trackingUrl: String? = null,
)

/** v3: status timeline of an order. */
@Serializable
@Entity(
    tableName = "order_events",
    foreignKeys = [ForeignKey(OrderEntity::class, ["id"], ["orderId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("orderId")],
)
data class OrderEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val fromStatus: String?,
    val toStatus: String,
    val actor: String,
    val note: String,
    val at: Long,
)

/** v3: kitchen open/close and READY events. */
@Serializable
@Entity(tableName = "kitchen_events", indices = [Index("at"), Index("orderId")])
data class KitchenEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val orderId: Long?,
    val source: String,
    val details: String,
    val at: Long,
)

/** v3: every automated input (captured notification, kitchen command…) with a unique key for duplicate prevention. */
@Serializable
@Entity(tableName = "automation_events", indices = [Index(value = ["dedupeKey"], unique = true), Index("at")])
data class AutomationEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val dedupeKey: String,
    val status: String,
    val summary: String,
    val orderId: Long?,
    val at: Long,
)

@Serializable
@Entity(tableName = "conversations", indices = [Index(value = ["customerPhone"], unique = true), Index("notificationTitle")])
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerPhone: String,
    val customerName: String,
    val lastMessagePreview: String,
    val lastMessageAt: Long,
    val unreadCount: Int,
    /** v2 */
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
    /** v2: per-conversation AI switch. The global AI pause always overrides it. */
    @ColumnInfo(defaultValue = "1") val aiEnabled: Boolean = true,
    /** v3: manual takeover and send lock. */
    @ColumnInfo(defaultValue = "0") val manualTakeover: Boolean = false,
    val takeoverAt: Long? = null,
    @ColumnInfo(defaultValue = "'NONE'") val sendLockHolder: String = "NONE",
    @ColumnInfo(defaultValue = "0") val sendLockUntil: Long = 0,
    val notificationTitle: String? = null,
    /** v4: serialized AI agent session (order being collected). Empty = none. */
    @ColumnInfo(defaultValue = "''") val agentState: String = "",
    // ---- v6 (human-in-the-loop workflow & locking) ----
    @ColumnInfo(defaultValue = "'AI_ACTIVE'") val workflowState: String = "AI_ACTIVE",
    @ColumnInfo(defaultValue = "0") val failedUnderstandCount: Int = 0,
    @ColumnInfo(defaultValue = "''") val takeoverReason: String = "",
    val assignedAgentName: String? = null,
    val takeoverBy: String? = null,
    @ColumnInfo(defaultValue = "''") val lastCompletedStep: String = "",
    val activeIncidentKey: String? = null,
    val linkedOrderId: Long? = null,
)

@Serializable
@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(ConversationEntity::class, ["id"], ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId"), Index(value = ["externalKey"], unique = true)],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val direction: String,
    val body: String,
    val createdAt: Long,
    /** v3 */
    @ColumnInfo(defaultValue = "'NOTE'") val author: String = "NOTE",
    @ColumnInfo(defaultValue = "'APP'") val source: String = "APP",
    @ColumnInfo(defaultValue = "'NONE'") val outgoingState: String = "NONE",
    /** Dedupe key for captured notifications. Unique when present. */
    val externalKey: String? = null,
)

@Serializable
@Entity(tableName = "audit_log", indices = [Index("timestamp")])
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val category: String,
    val action: String,
    val details: String,
)

/** Single-query dashboard counters (v2). */
data class DashboardStatsRow(
    val enquiries: Int,
    val ordersToday: Int,
    val pendingApproval: Int,
    val confirmed: Int,
    val preparing: Int,
    val ready: Int,
    val outForDelivery: Int,
    val porterBookings: Int,
    val deliveredToday: Int,
    val manualReview: Int,
    val revenueTodayPaise: Long,
    val activeOrders: Int,
    val verifiedTurnoverTodayPaise: Long,
    val totalOrdersAllTime: Int,
    val paidOrdersCount: Int,
    val unpaidOrdersCount: Int,
    val pendingOrdersCount: Int,
    val completedOrdersCount: Int,
    val averageVerifiedOrderValuePaise: Long,
)

data class OrderWithDetails(
    @Embedded val order: OrderEntity,
    @Relation(parentColumn = "id", entityColumn = "orderId") val items: List<OrderItemEntity>,
    @Relation(parentColumn = "id", entityColumn = "orderId") val deliveries: List<DeliveryBookingEntity>,
)
