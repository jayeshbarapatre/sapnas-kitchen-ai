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
)

@Serializable
@Entity(
    tableName = "orders",
    indices = [Index("status"), Index("createdAt"), Index(value = ["orderNumber"], unique = true)],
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
)

@Serializable
@Entity(
    tableName = "deliveries",
    foreignKeys = [ForeignKey(OrderEntity::class, ["id"], ["orderId"], onDelete = ForeignKey.CASCADE)],
)
data class DeliveryEntity(
    @PrimaryKey val orderId: Long,
    val mode: String,
    val status: String,
    val porterReference: String?,
    val driverName: String?,
    val driverPhone: String?,
    val farePaise: Long?,
    val updatedAt: Long,
    /** v2: when the rider was first booked. */
    val bookedAt: Long? = null,
)

@Serializable
@Entity(tableName = "conversations", indices = [Index(value = ["customerPhone"], unique = true)])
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
)

@Serializable
@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(ConversationEntity::class, ["id"], ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId")],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val direction: String,
    val body: String,
    val createdAt: Long,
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
)

data class OrderWithDetails(
    @Embedded val order: OrderEntity,
    @Relation(parentColumn = "id", entityColumn = "orderId") val items: List<OrderItemEntity>,
    @Relation(parentColumn = "id", entityColumn = "orderId") val delivery: DeliveryEntity?,
)
