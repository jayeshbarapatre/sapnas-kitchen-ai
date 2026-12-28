package com.sapnaskitchen.aiagent.domain.business

import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus

/**
 * The six order statuses the owner works with. The database keeps the richer lifecycle used by the earlier
 * automation features; every stored status maps onto exactly one of these.
 */
enum class BizStatus(val label: String, val stored: OrderStatus) {
    RECEIVED("Received", OrderStatus.PENDING_OWNER_CONFIRMATION),
    CONFIRMED("Confirmed", OrderStatus.CONFIRMED),
    PREPARING("Preparing", OrderStatus.PREPARING),
    READY("Ready", OrderStatus.READY),
    DELIVERED("Delivered", OrderStatus.DELIVERED),
    CANCELLED("Cancelled", OrderStatus.CANCELLED);

    /** Confirmed or later and not cancelled: money is owed for this order. */
    val isCommitted: Boolean get() = this == CONFIRMED || this == PREPARING || this == READY || this == DELIVERED

    companion object {
        fun of(status: OrderStatus): BizStatus = when (status) {
            OrderStatus.NEW, OrderStatus.COLLECTING_DETAILS, OrderStatus.AWAITING_CONFIRMATION,
            OrderStatus.PENDING_OWNER_CONFIRMATION, OrderStatus.NEEDS_MANUAL_REVIEW -> RECEIVED
            OrderStatus.CONFIRMED, OrderStatus.SENT_TO_KITCHEN -> CONFIRMED
            OrderStatus.PREPARING -> PREPARING
            OrderStatus.READY, OrderStatus.LOCATION_VALIDATION, OrderStatus.AWAITING_BOOKING,
            OrderStatus.BOOKING_IN_PROGRESS, OrderStatus.BOOKED, OrderStatus.BOOKING_FAILED, OrderStatus.PICKED_UP -> READY
            OrderStatus.DELIVERED -> DELIVERED
            OrderStatus.CANCELLED -> CANCELLED
        }

        fun ofStored(name: String): BizStatus = of(OrderStatus.fromStored(name))
    }
}

enum class BizPaymentStatus(val label: String) {
    PAID("Paid"), PARTIALLY_PAID("Partially paid"), PENDING("Pending"), REFUNDED("Refunded");

    val stored: OrderPaymentStatus
        get() = when (this) {
            PAID -> OrderPaymentStatus.PAID_VERIFIED
            PARTIALLY_PAID -> OrderPaymentStatus.PARTIALLY_PAID
            PENDING -> OrderPaymentStatus.UNPAID
            REFUNDED -> OrderPaymentStatus.REFUNDED
        }
}

enum class BizPaymentMethod(val label: String) {
    UPI("UPI"), CASH("Cash"), CARD("Card"), BANK("Bank"), OTHER("Other");

    companion object {
        fun fromStored(v: String): BizPaymentMethod? = when (v) {
            "UPI", "UPI_QR", "GATEWAY_WEBHOOK" -> UPI
            "CASH" -> CASH
            "CARD" -> CARD
            "BANK" -> BANK
            "OTHER", "MANUAL_RECONCILED" -> OTHER
            else -> null
        }
    }
}

/**
 * Expense categories. [ingredient] categories are the ones already represented in each product's unit-cost estimate,
 * so in the default profit mode they are tracked for cash flow but not subtracted a second time.
 */
enum class ExpenseCategory(val label: String, val ingredient: Boolean) {
    RAW_CHICKEN("Chicken", true),
    MUTTON("Mutton", true),
    MATERIAL("Material", true),
    BAG("Bag", true),
    PLASTIC_CONTAINER("Plastic Container", true),
    PETROL("Petrol Expense", false),
    PACKAGING("Packaging", true),
    MASALA("Masala", true),
    OIL("Oil", true),
    GAS("Gas", true),
    ELECTRICITY("Electricity", false),
    DELIVERY_SUBSIDY("Delivery subsidy", false),
    MARKETING("Marketing", false),
    MISCELLANEOUS("Miscellaneous", false);

    companion object {
        fun fromStored(v: String): ExpenseCategory =
            entries.firstOrNull { it.name.equals(v.trim(), ignoreCase = true) || it.label.equals(v.trim(), ignoreCase = true) }
                ?: MISCELLANEOUS
    }
}

/** How product cost is measured for profit. */
enum class ProfitMode(val label: String, val detail: String) {
    ESTIMATED_COSTS(
        "Product cost estimates",
        "Product cost = each item's saved unit-cost snapshot. Ingredient purchases (chicken, packaging, masala, oil, gas) are " +
            "tracked as cash out but not subtracted again.",
    ),
    ACTUAL_PURCHASES(
        "Actual ingredient purchases",
        "Product cost = ingredient purchase expenses dated in the period. Item cost estimates are shown for reference only.",
    ),
}

/** When an order starts counting as a sale. Cancelled orders never count. */
enum class SaleRecognition(val label: String) {
    CONFIRMED_ONWARD("Confirmed, preparing, ready and delivered orders"),
    DELIVERED_ONLY("Delivered orders only"),
    ;

    fun counts(status: BizStatus): Boolean = when (this) {
        CONFIRMED_ONWARD -> status.isCommitted
        DELIVERED_ONLY -> status == BizStatus.DELIVERED
    }
}

enum class CostMode(val label: String) {
    TOTAL("Estimated total (breakdown already included)"),
    COMPONENTS("Sum of cost components"),
}

data class BizSettings(
    val monthlyTarget: Int = DEFAULT_MONTHLY_TARGET,
    val profitMode: ProfitMode = ProfitMode.ESTIMATED_COSTS,
    val recognition: SaleRecognition = SaleRecognition.CONFIRMED_ONWARD,
) {
    companion object { const val DEFAULT_MONTHLY_TARGET = 150 }
}

/** Packaging reference prices supplied by the owner (₹). Used as a helper, never added automatically. */
object PackagingReference {
    const val CONTAINER_PAISE = 750L
    const val SMALL_BAG_PAISE = 100L
    const val LARGE_BAG_MIN_PAISE = 100L
    const val LARGE_BAG_MAX_PAISE = 150L
    /** Container + small bag: the usual single-portion pack. */
    const val STANDARD_PACK_PAISE = CONTAINER_PAISE + SMALL_BAG_PAISE
}

// ------------------------------------------------------------------------------------------------- Analytics inputs

data class FinItem(
    val productId: Long?,
    val name: String,
    val quantity: Int,
    val unitPricePaise: Long,
    val unitCostPaise: Long?,
) {
    val linePaise: Long get() = unitPricePaise * quantity
    val lineCostPaise: Long get() = (unitCostPaise ?: 0L) * quantity
}

data class FinOrder(
    val id: Long,
    val orderNumber: String,
    val customerKey: String,
    val customerName: String,
    val status: BizStatus,
    val orderAt: Long,
    val subtotalPaise: Long,
    val discountPaise: Long,
    val deliveryFeePaise: Long,
    val totalPaise: Long,
    /** Net money received (payments minus refunds). */
    val paidPaise: Long,
    val refunded: Boolean,
    val items: List<FinItem>,
    val paymentMethod: BizPaymentMethod? = null,
) {
    /** Product sales after discount; delivery charges are excluded. */
    val productRevenuePaise: Long get() = (subtotalPaise - discountPaise).coerceAtLeast(0)
    val productCostPaise: Long get() = items.sumOf { it.lineCostPaise }
    val itemsWithoutCost: Int get() = items.count { it.unitCostPaise == null }
    val balancePaise: Long get() = (totalPaise - paidPaise).coerceAtLeast(0)
    val paymentStatus: BizPaymentStatus get() = Money.paymentStatus(totalPaise, paidPaise, refunded)
}

data class FinExpense(
    val id: Long,
    val amountPaise: Long,
    val at: Long,
    val category: ExpenseCategory,
    val orderId: Long?,
)

/** A received payment (positive) or a refund (negative), dated when it happened. */
data class FinPayment(val orderId: Long, val amountPaise: Long, val at: Long, val method: BizPaymentMethod?)

object Money {
    fun orderTotal(subtotalPaise: Long, discountPaise: Long, deliveryPaise: Long): Long =
        (subtotalPaise - discountPaise).coerceAtLeast(0) + deliveryPaise.coerceAtLeast(0)

    fun paymentStatus(totalPaise: Long, netPaidPaise: Long, refunded: Boolean): BizPaymentStatus = when {
        refunded && netPaidPaise <= 0 -> BizPaymentStatus.REFUNDED
        netPaidPaise >= totalPaise && (totalPaise > 0 || netPaidPaise > 0) -> BizPaymentStatus.PAID
        totalPaise == 0L -> BizPaymentStatus.PAID
        netPaidPaise > 0 -> BizPaymentStatus.PARTIALLY_PAID
        else -> BizPaymentStatus.PENDING
    }

    /** Percentage with one decimal; 0 when the base is 0. */
    fun percent(part: Long, whole: Long): Double = if (whole == 0L) 0.0 else Math.round(part * 1000.0 / whole) / 10.0
}
