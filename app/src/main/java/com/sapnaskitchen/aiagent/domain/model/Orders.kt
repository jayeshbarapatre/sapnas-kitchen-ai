package com.sapnaskitchen.aiagent.domain.model

enum class OrderStatus(val label: String) {
    PENDING_APPROVAL("Awaiting approval"),
    CONFIRMED("Confirmed"),
    PREPARING("Preparing"),
    READY("Ready for pickup"),
    OUT_FOR_DELIVERY("Out for delivery"),
    DELIVERED("Delivered"),
    CANCELLED("Cancelled");

    val isActive: Boolean get() = this != DELIVERED && this != CANCELLED

    /** The next forward step in the normal flow, or null when final. */
    fun next(): OrderStatus? = when (this) {
        PENDING_APPROVAL -> CONFIRMED
        CONFIRMED -> PREPARING
        PREPARING -> READY
        READY -> OUT_FOR_DELIVERY
        OUT_FOR_DELIVERY -> DELIVERED
        DELIVERED, CANCELLED -> null
    }

    fun canTransitionTo(target: OrderStatus): Boolean =
        target == next() || (target == CANCELLED && isActive)

    companion object {
        val kitchenQueue = listOf(CONFIRMED, PREPARING, READY)
        val deliveryQueue = listOf(READY, OUT_FOR_DELIVERY)
    }
}

enum class OrderSource(val label: String) { MANUAL("Manual"), WHATSAPP("WhatsApp") }

data class OrderItem(
    val id: Long = 0,
    val menuItemId: Long?,
    val name: String,
    val unitPricePaise: Long,
    val quantity: Int,
) {
    val lineTotalPaise: Long get() = unitPricePaise * quantity
}

enum class DeliveryStatus(val label: String) {
    NOT_BOOKED("Not booked"),
    BOOKED("Booked"),
    PICKED_UP("Picked up"),
    DELIVERED("Delivered"),
    CANCELLED("Cancelled"),
}

enum class DeliveryBookingMode(val label: String) { MANUAL("Booked manually in Porter app"), API("Booked via Porter API") }

data class Delivery(
    val orderId: Long,
    val mode: DeliveryBookingMode,
    val status: DeliveryStatus,
    val porterReference: String?,
    val driverName: String?,
    val driverPhone: String?,
    val farePaise: Long?,
    val updatedAt: Long,
    val bookedAt: Long? = null,
)

data class Order(
    val id: Long,
    val orderNumber: String,
    val customerName: String,
    val customerPhone: String,
    val deliveryAddress: String,
    val status: OrderStatus,
    val source: OrderSource,
    val items: List<OrderItem>,
    val subtotalPaise: Long,
    val deliveryFeePaise: Long,
    val totalPaise: Long,
    val notes: String,
    val estimatedDeliveryMinutes: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val delivery: Delivery?,
    val needsManualReview: Boolean = false,
    val receivedWhileClosed: Boolean = false,
) {
    val itemCount: Int get() = items.sumOf { it.quantity }
}

/** Locally calculated dashboard counters (all from Room). */
data class DashboardStats(
    val enquiries: Int = 0,
    val ordersToday: Int = 0,
    val pendingApproval: Int = 0,
    val confirmed: Int = 0,
    val preparing: Int = 0,
    val ready: Int = 0,
    val outForDelivery: Int = 0,
    val porterBookings: Int = 0,
    val deliveredToday: Int = 0,
    val manualReview: Int = 0,
    val revenueTodayPaise: Long = 0,
    val activeOrders: Int = 0,
) {
    val isEmpty: Boolean get() = ordersToday == 0 && activeOrders == 0 && enquiries == 0 && deliveredToday == 0
}

data class NewOrderRequest(
    val customerName: String,
    val customerPhone: String,
    val deliveryAddress: String,
    val items: List<OrderItem>,
    val deliveryFeePaise: Long,
    val notes: String,
)
