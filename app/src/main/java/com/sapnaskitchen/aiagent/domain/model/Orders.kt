package com.sapnaskitchen.aiagent.domain.model

/**
 * Full order lifecycle (Phase 4). Transitions are whitelisted in [allowedTargets]; anything else is rejected.
 * Stored in Room by enum name. Phase 1/2 names were migrated: PENDING_APPROVAL → PENDING_OWNER_CONFIRMATION,
 * OUT_FOR_DELIVERY → PICKED_UP.
 */
enum class OrderStatus(val label: String) {
    NEW("New enquiry"),
    COLLECTING_DETAILS("Collecting details"),
    AWAITING_CONFIRMATION("Awaiting customer confirmation"),
    PENDING_OWNER_CONFIRMATION("Awaiting owner approval"),
    CONFIRMED("Confirmed"),
    SENT_TO_KITCHEN("Sent to kitchen"),
    PREPARING("Preparing"),
    READY("Ready"),
    LOCATION_VALIDATION("Checking drop location"),
    AWAITING_BOOKING("Awaiting rider booking"),
    BOOKING_IN_PROGRESS("Booking in progress"),
    BOOKED("Rider booked"),
    PICKED_UP("Picked up"),
    DELIVERED("Delivered"),
    CANCELLED("Cancelled"),
    NEEDS_MANUAL_REVIEW("Needs manual review"),
    BOOKING_FAILED("Booking failed");

    val isTerminal: Boolean get() = this == DELIVERED || this == CANCELLED
    val isActive: Boolean get() = !isTerminal

    /** Before the order is confirmed: items, address and price may still be edited. */
    val isPreConfirmation: Boolean get() = this in preConfirmation

    /** The order has been confirmed (by customer + owner rules) at some point. */
    val isConfirmedStage: Boolean get() = this in confirmedStages

    fun allowedTargets(): Set<OrderStatus> = transitions[this].orEmpty()

    fun canTransitionTo(target: OrderStatus): Boolean = target in allowedTargets()

    /** The primary forward step offered as the main button, or null. */
    fun next(): OrderStatus? = when (this) {
        NEW -> COLLECTING_DETAILS
        COLLECTING_DETAILS -> AWAITING_CONFIRMATION
        AWAITING_CONFIRMATION -> null // requires an explicit customer-confirmation action
        PENDING_OWNER_CONFIRMATION -> CONFIRMED
        CONFIRMED -> SENT_TO_KITCHEN
        SENT_TO_KITCHEN -> PREPARING
        PREPARING -> READY
        READY -> AWAITING_BOOKING
        LOCATION_VALIDATION -> AWAITING_BOOKING
        AWAITING_BOOKING -> null // booking is recorded through the booking flow
        BOOKING_IN_PROGRESS -> null
        BOOKED -> PICKED_UP
        PICKED_UP -> DELIVERED
        BOOKING_FAILED -> AWAITING_BOOKING
        NEEDS_MANUAL_REVIEW, DELIVERED, CANCELLED -> null
    }

    companion object {
        val preConfirmation = setOf(NEW, COLLECTING_DETAILS, AWAITING_CONFIRMATION, PENDING_OWNER_CONFIRMATION)
        val confirmedStages = setOf(
            CONFIRMED, SENT_TO_KITCHEN, PREPARING, READY, LOCATION_VALIDATION, AWAITING_BOOKING,
            BOOKING_IN_PROGRESS, BOOKED, PICKED_UP, DELIVERED, BOOKING_FAILED,
        )
        val kitchenQueue = listOf(CONFIRMED, SENT_TO_KITCHEN, PREPARING, READY)

        /** Orders a kitchen READY command may legitimately target. */
        val readyEligible = setOf(CONFIRMED, SENT_TO_KITCHEN, PREPARING)
        val deliveryQueue = listOf(READY, LOCATION_VALIDATION, AWAITING_BOOKING, BOOKING_IN_PROGRESS, BOOKING_FAILED, BOOKED, PICKED_UP)

        /** States from which a delivery booking may be recorded. */
        val bookable = setOf(READY, LOCATION_VALIDATION, AWAITING_BOOKING, BOOKING_FAILED, BOOKING_IN_PROGRESS)

        /** Statuses an owner may return an order to after a manual review. */
        val reviewExits = setOf(
            COLLECTING_DETAILS, AWAITING_CONFIRMATION, PENDING_OWNER_CONFIRMATION, CONFIRMED, SENT_TO_KITCHEN, PREPARING,
            READY, AWAITING_BOOKING, BOOKED, PICKED_UP, DELIVERED, CANCELLED,
        )

        private val transitions: Map<OrderStatus, Set<OrderStatus>> = mapOf(
            NEW to setOf(COLLECTING_DETAILS, AWAITING_CONFIRMATION, CANCELLED, NEEDS_MANUAL_REVIEW),
            COLLECTING_DETAILS to setOf(AWAITING_CONFIRMATION, CANCELLED, NEEDS_MANUAL_REVIEW),
            AWAITING_CONFIRMATION to setOf(COLLECTING_DETAILS, PENDING_OWNER_CONFIRMATION, CONFIRMED, CANCELLED, NEEDS_MANUAL_REVIEW),
            PENDING_OWNER_CONFIRMATION to setOf(CONFIRMED, COLLECTING_DETAILS, CANCELLED, NEEDS_MANUAL_REVIEW),
            CONFIRMED to setOf(SENT_TO_KITCHEN, PREPARING, CANCELLED, NEEDS_MANUAL_REVIEW),
            SENT_TO_KITCHEN to setOf(PREPARING, READY, CANCELLED, NEEDS_MANUAL_REVIEW),
            PREPARING to setOf(READY, CANCELLED, NEEDS_MANUAL_REVIEW),
            READY to setOf(LOCATION_VALIDATION, AWAITING_BOOKING, BOOKED, CANCELLED, NEEDS_MANUAL_REVIEW),
            LOCATION_VALIDATION to setOf(AWAITING_BOOKING, BOOKED, CANCELLED, NEEDS_MANUAL_REVIEW),
            AWAITING_BOOKING to setOf(BOOKING_IN_PROGRESS, BOOKED, CANCELLED, NEEDS_MANUAL_REVIEW),
            BOOKING_IN_PROGRESS to setOf(BOOKED, BOOKING_FAILED, NEEDS_MANUAL_REVIEW),
            BOOKED to setOf(PICKED_UP, BOOKING_FAILED, CANCELLED, NEEDS_MANUAL_REVIEW),
            BOOKING_FAILED to setOf(AWAITING_BOOKING, BOOKING_IN_PROGRESS, BOOKED, CANCELLED, NEEDS_MANUAL_REVIEW),
            PICKED_UP to setOf(DELIVERED, NEEDS_MANUAL_REVIEW),
            NEEDS_MANUAL_REVIEW to reviewExits,
            DELIVERED to emptySet(),
            CANCELLED to emptySet(),
        )

        /** Reads stored names, including Phase 1/2 names. Unknown values fall back to manual review. */
        fun fromStored(name: String): OrderStatus = when (name) {
            "PENDING_APPROVAL" -> PENDING_OWNER_CONFIRMATION
            "OUT_FOR_DELIVERY" -> PICKED_UP
            else -> entries.firstOrNull { it.name == name } ?: NEEDS_MANUAL_REVIEW
        }
    }
}

enum class OrderSource(val label: String) { MANUAL("Manual"), WHATSAPP("WhatsApp"), SIMULATION("AI simulation") }

data class OrderItem(
    val id: Long = 0,
    val menuItemId: Long?,
    /** Name and price are snapshots taken when the order was created/edited; menu changes never alter them. */
    val name: String,
    val unitPricePaise: Long,
    val quantity: Int,
    /** v8: unit cost snapshot taken when the order was saved. Null = no cost recorded. Never re-read from the product. */
    val unitCostPaise: Long? = null,
) {
    val lineTotalPaise: Long get() = unitPricePaise * quantity
}

/** A requested line before pricing: prices always come from the local menu table. */
data class OrderLine(val menuItemId: Long, val quantity: Int)

enum class DeliveryStatus(val label: String) {
    NOT_BOOKED("Not booked"),
    BOOKING_IN_PROGRESS("Booking in progress"),
    BOOKED("Booked"),
    PICKED_UP("Picked up"),
    DELIVERED("Delivered"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    val isOpen: Boolean get() = this == BOOKING_IN_PROGRESS || this == BOOKED || this == PICKED_UP
}

enum class DeliveryBookingMode(val label: String) { MANUAL("Booked manually in Porter app"), API("Booked via Porter API") }

/**
 * Who pays the rider. The intended workflow is the customer paying at the drop location, but this app never selects a
 * payment option inside Porter: the owner does so in the Porter app, and records what was chosen here.
 */
enum class DeliveryPaymentMode(val label: String) {
    NOT_RECORDED("Not recorded"),
    CUSTOMER_AT_DROP("Customer pays rider at drop (set by owner in Porter app)"),
    OWNER_PAID("Owner paid (set by owner in Porter app)"),
}

/** One booking attempt. An order may have several (e.g. a failed booking followed by a new one). */
data class Delivery(
    val id: Long = 0,
    val orderId: Long,
    val attempt: Int = 1,
    val mode: DeliveryBookingMode,
    val status: DeliveryStatus,
    val porterReference: String?,
    val driverName: String?,
    val driverPhone: String?,
    val farePaise: Long?,
    val updatedAt: Long,
    val bookedAt: Long? = null,
    /** Snapshots of pickup and drop at booking time. Drop always comes from this order, never another customer. */
    val pickupAddress: String = "",
    val dropAddress: String = "",
    val dropLatitude: Double? = null,
    val dropLongitude: Double? = null,
    val paymentMode: DeliveryPaymentMode = DeliveryPaymentMode.NOT_RECORDED,
    val failureReason: String? = null,
    val createdAt: Long = updatedAt,
    /** Tracking URL taken from the real booking (Porter app share link or API response). Never invented. */
    val trackingUrl: String? = null,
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
    val deliveries: List<Delivery> = emptyList(),
    val needsManualReview: Boolean = false,
    val receivedWhileClosed: Boolean = false,
    val customerId: Long? = null,
    val dropAddressId: Long? = null,
    val dropLatitude: Double? = null,
    val dropLongitude: Double? = null,
    val customerConfirmedAt: Long? = null,
    val ownerApprovedAt: Long? = null,
    val confirmedAt: Long? = null,
    /** confirmedAt + estimate. Null until confirmed — never computed from the enquiry time. */
    val estimatedDeliveryAt: Long? = null,
    val readyAt: Long? = null,
    val deliveredAt: Long? = null,
    val cancelledAt: Long? = null,
    val cancelReason: String? = null,
    /** Customer asked for earlier delivery. A request only — never a guarantee. */
    val priorityRequested: Boolean = false,
    val priorityNote: String = "",
    val conversationId: Long? = null,
    val requestKey: String? = null,
    val paymentStatus: OrderPaymentStatus = OrderPaymentStatus.UNPAID,
    val paidAmountPaise: Long = 0,
    val paymentVerifiedAt: Long? = null,
    val paymentReference: String? = null,
    // ---- v8 business fields ----
    val discountPaise: Long = 0,
    val paymentMethod: String = "",
    val area: String = "",
    /** Business date of the order; equals createdAt unless the owner back-dated a late entry. */
    val orderAt: Long = createdAt,
) {
    val itemCount: Int get() = items.sumOf { it.quantity }

    /** The latest booking attempt, if any. */
    val delivery: Delivery? get() = deliveries.maxByOrNull { it.attempt }

    val needsAttention: Boolean get() = status.isActive && (needsManualReview || status == OrderStatus.NEEDS_MANUAL_REVIEW)
}

data class OrderEvent(
    val id: Long,
    val orderId: Long,
    val fromStatus: OrderStatus?,
    val toStatus: OrderStatus,
    val actor: String,
    val note: String,
    val at: Long,
)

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
    /** Only PAID_VERIFIED payments are counted here. */
    val verifiedTurnoverTodayPaise: Long = 0,
    val totalOrdersAllTime: Int = 0,
    val paidOrdersCount: Int = 0,
    val unpaidOrdersCount: Int = 0,
    val pendingOrdersCount: Int = 0,
    val completedOrdersCount: Int = 0,
    val averageVerifiedOrderValuePaise: Long = 0,
) {
    val isEmpty: Boolean get() = ordersToday == 0 && activeOrders == 0 && enquiries == 0 && deliveredToday == 0
}

data class NewOrderRequest(
    val customerName: String,
    val customerPhone: String,
    val deliveryAddress: String,
    /** Item lines. Only menuItemId and quantity are trusted; name and price are re-read from the menu table. */
    val items: List<OrderItem>,
    val deliveryFeePaise: Long,
    val notes: String,
    /** The customer has explicitly confirmed items, total and address. Without it the order waits for confirmation. */
    val customerConfirmed: Boolean = true,
    val priorityRequested: Boolean = false,
    val priorityNote: String = "",
    val dropLatitude: Double? = null,
    val dropLongitude: Double? = null,
    val dropAddressId: Long? = null,
    val source: OrderSource = OrderSource.MANUAL,
    val conversationId: Long? = null,
    /** Idempotency key: the same key never creates a second order. */
    val requestKey: String? = null,
    /** Owner explicitly accepted a possible duplicate. */
    val allowPossibleDuplicate: Boolean = false,
)

/** Changes to an order that has not been confirmed yet. */
data class OrderEdit(
    val customerName: String,
    val deliveryAddress: String,
    val items: List<OrderItem>,
    val deliveryFeePaise: Long,
    val notes: String,
    val priorityRequested: Boolean,
    val priorityNote: String,
    val dropLatitude: Double? = null,
    val dropLongitude: Double? = null,
)
