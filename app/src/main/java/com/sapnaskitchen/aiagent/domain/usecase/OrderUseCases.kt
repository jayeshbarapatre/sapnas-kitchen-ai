package com.sapnaskitchen.aiagent.domain.usecase

import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.startOfDay
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.core.validation.TextValidator
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.DeliveryBookingMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryPaymentMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderEdit
import com.sapnaskitchen.aiagent.domain.model.OrderEvent
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.ReportRange
import com.sapnaskitchen.aiagent.domain.model.ReportSummary
import com.sapnaskitchen.aiagent.domain.model.TopItem
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

object OrderRules {
    const val MAX_QUANTITY_PER_LINE = 50

    /** Orders from the same phone with the same items inside this window are treated as possible duplicates. */
    const val DUPLICATE_WINDOW_MS = 30 * 60_000L

    /**
     * Where a new order starts.
     * - Without explicit customer confirmation it waits in AWAITING_CONFIRMATION.
     * - Kitchen not OPEN never rejects: the request is kept for the owner (PENDING_OWNER_CONFIRMATION).
     * - Kitchen capacity reached → owner approval.
     * - Otherwise the owner's approval preferences decide.
     */
    fun initialStatus(
        totalPaise: Long,
        approvals: ApprovalPreferences,
        kitchenStatus: KitchenStatus,
        customerConfirmed: Boolean = true,
        capacityReached: Boolean = false,
    ): OrderStatus = when {
        !customerConfirmed -> OrderStatus.AWAITING_CONFIRMATION
        kitchenStatus != KitchenStatus.OPEN -> OrderStatus.PENDING_OWNER_CONFIRMATION
        capacityReached -> OrderStatus.PENDING_OWNER_CONFIRMATION
        else -> initialStatus(totalPaise, approvals)
    }

    fun initialStatus(totalPaise: Long, approvals: ApprovalPreferences): OrderStatus {
        if (approvals.approveEveryOrder) return OrderStatus.PENDING_OWNER_CONFIRMATION
        val threshold = approvals.approveOrdersAboveRupees ?: return OrderStatus.CONFIRMED
        return if (totalPaise >= threshold * 100L) OrderStatus.PENDING_OWNER_CONFIRMATION else OrderStatus.CONFIRMED
    }

    fun capacityReached(settings: OwnerSettings, activeConfirmed: Int): Boolean =
        settings.maxActiveOrders?.let { activeConfirmed >= it } ?: false

    fun validate(request: NewOrderRequest): List<String> = buildList {
        TextValidator.required(request.customerName, "Customer name").error?.let(::add)
        PhoneValidator.validate(request.customerPhone, required = true).error?.let(::add)
        TextValidator.address(request.deliveryAddress).error?.let(::add)
        addAll(validateLines(request.items))
        if (request.deliveryFeePaise < 0) add("Delivery fee cannot be negative")
        if (request.priorityRequested && request.priorityNote.length > 200) add("Priority note is too long")
    }

    fun validateLines(items: List<OrderItem>): List<String> = buildList {
        if (items.isEmpty()) add("Add at least one item")
        if (items.any { it.quantity <= 0 }) add("Item quantities must be positive")
        if (items.any { it.quantity > MAX_QUANTITY_PER_LINE }) add("Quantity per item cannot exceed $MAX_QUANTITY_PER_LINE")
    }

    /**
     * Prices lines from the local menu. The caller's name/price are ignored; unknown, archived or unavailable dishes
     * are rejected. Lines for the same dish are merged.
     */
    fun priceFromMenu(items: List<OrderItem>, menu: List<MenuItem>): Pair<List<OrderItem>, List<String>> {
        val byId = menu.associateBy { it.id }
        val errors = mutableListOf<String>()
        val priced = items.groupBy { it.menuItemId }.mapNotNull { (menuId, lines) ->
            val item = menuId?.let { byId[it] }
            when {
                item == null -> { errors += "A selected dish is not on the menu"; null }
                item.isArchived -> { errors += "${item.name} has been removed from the menu"; null }
                !item.isAvailable -> { errors += "${item.name} is not available right now"; null }
                else -> OrderItem(menuItemId = item.id, name = item.name, unitPricePaise = item.pricePaise, quantity = lines.sumOf { it.quantity })
            }
        }
        return priced to errors
    }

    fun sameItems(a: List<OrderItem>, b: List<OrderItem>): Boolean =
        a.groupBy { it.menuItemId }.mapValues { e -> e.value.sumOf { it.quantity } } ==
            b.groupBy { it.menuItemId }.mapValues { e -> e.value.sumOf { it.quantity } }

    fun findPossibleDuplicate(request: NewOrderRequest, recent: List<Order>): Order? =
        recent.firstOrNull { it.status.isActive && sameItems(it.items, request.items) }

    /** ETA is always measured from the actual confirmation time. */
    fun estimatedDeliveryAt(confirmedAt: Long, minutes: Int): Long = confirmedAt + minutes * 60_000L

    fun summarize(range: ReportRange, orders: List<Order>): ReportSummary {
        val delivered = orders.filter { it.status == OrderStatus.DELIVERED }
        val revenue = delivered.sumOf { it.totalPaise }
        val verifiedPaid = orders.filter { it.paymentStatus == com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAID_VERIFIED }
        val verifiedTurnover = verifiedPaid.sumOf { it.paidAmountPaise }
        val bookingsCount = orders.count { it.delivery?.status in setOf(DeliveryStatus.BOOKED, DeliveryStatus.PICKED_UP, DeliveryStatus.DELIVERED) }
        val top = delivered.flatMap { it.items }
            .groupBy { it.name }
            .map { (name, items) -> TopItem(name, items.sumOf { it.quantity }, items.sumOf { it.lineTotalPaise }) }
            .sortedWith(compareByDescending<TopItem> { it.quantity }.thenByDescending { it.revenuePaise })
            .take(5)
        return ReportSummary(
            range = range,
            totalOrders = orders.size,
            deliveredOrders = delivered.size,
            cancelledOrders = orders.count { it.status == OrderStatus.CANCELLED },
            activeOrders = orders.count { it.status.isActive },
            revenuePaise = revenue,
            averageOrderValuePaise = if (verifiedPaid.isEmpty()) 0 else verifiedTurnover / verifiedPaid.size,
            topItems = top,
            ordersBySource = OrderSource.entries.associateWith { s -> orders.count { it.source == s } },
            verifiedTurnoverPaise = verifiedTurnover,
            paidOrders = verifiedPaid.size,
            unpaidOrders = orders.count { it.paymentStatus != com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAID_VERIFIED && it.status != OrderStatus.CANCELLED },
            porterBookingsCount = bookingsCount,
        )
    }
}

interface OrderWorkflowListener {
    suspend fun onOrderCreated(orderId: Long)
    suspend fun onOrderTransitioned(order: Order, from: OrderStatus, to: OrderStatus, actor: String, note: String)
}

/**
 * Applies a status change with every side effect the lifecycle needs (timestamps, ETA, booking state, timeline event).
 * The single place where order status changes are written.
 */
class OrderLifecycle @Inject constructor(
    private val orders: OrderRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
    private val workflowListener: OrderWorkflowListener? = null,
) {
    suspend fun transition(orderId: Long, target: OrderStatus, actor: String, note: String = ""): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        return transition(order, target, actor, note)
    }

    suspend fun transition(order: Order, target: OrderStatus, actor: String, note: String = ""): ActionResult {
        if (order.status == target) return ActionResult.Blocked("Order is already ${target.label.lowercase()}.")
        if (!order.status.canTransitionTo(target)) {
            return ActionResult.Blocked("Cannot move from ${order.status.label} to ${target.label}.")
        }
        guard(order, target)?.let { return ActionResult.Blocked(it) }
        val now = clock.now()
        var updated = order.copy(status = target)
        when (target) {
            OrderStatus.CONFIRMED -> if (order.confirmedAt == null) {
                updated = updated.copy(
                    confirmedAt = now,
                    estimatedDeliveryAt = OrderRules.estimatedDeliveryAt(now, order.estimatedDeliveryMinutes),
                    ownerApprovedAt = if (order.status == OrderStatus.PENDING_OWNER_CONFIRMATION) now else order.ownerApprovedAt,
                )
            } else if (order.status == OrderStatus.PENDING_OWNER_CONFIRMATION) {
                updated = updated.copy(ownerApprovedAt = now)
            }
            OrderStatus.READY -> updated = updated.copy(readyAt = order.readyAt ?: now)
            OrderStatus.DELIVERED -> updated = updated.copy(deliveredAt = now, needsManualReview = false)
            OrderStatus.CANCELLED -> updated = updated.copy(cancelledAt = now, cancelReason = note.ifBlank { null })
            OrderStatus.NEEDS_MANUAL_REVIEW -> updated = updated.copy(needsManualReview = true)
            else -> Unit
        }
        if (order.status == OrderStatus.NEEDS_MANUAL_REVIEW) updated = updated.copy(needsManualReview = false)
        orders.saveOrder(updated, event = OrderEvent(0, order.id, order.status, target, actor, note, now))
        syncBooking(order, target, note, now)
        audit.log(AuditCategory.ORDER, "${order.orderNumber} → ${target.label}", listOf(actor, note).filter { it.isNotBlank() }.joinToString(" · "))
        val refreshed = orders.getOrder(order.id) ?: updated
        runCatching { workflowListener?.onOrderTransitioned(refreshed, order.status, target, actor, note) }
        return ActionResult.Success
    }

    /** Business preconditions that the plain transition table cannot express. */
    private fun guard(order: Order, target: OrderStatus): String? = when (target) {
        OrderStatus.CONFIRMED -> if (order.customerConfirmedAt == null) {
            "The customer has not confirmed this order yet. Record their confirmation first."
        } else null
        OrderStatus.PENDING_OWNER_CONFIRMATION -> if (order.customerConfirmedAt == null) {
            "The customer has not confirmed this order yet."
        } else null
        OrderStatus.BOOKED -> if (order.delivery?.status != DeliveryStatus.BOOKED) {
            "Record the rider booking first."
        } else null
        OrderStatus.CANCELLED -> null
        else -> null
    }

    private suspend fun syncBooking(order: Order, target: OrderStatus, note: String, now: Long) {
        val open = order.delivery?.takeIf { it.status.isOpen } ?: return
        val status = when (target) {
            OrderStatus.PICKED_UP -> DeliveryStatus.PICKED_UP
            OrderStatus.DELIVERED -> DeliveryStatus.DELIVERED
            OrderStatus.CANCELLED -> DeliveryStatus.CANCELLED
            OrderStatus.BOOKING_FAILED -> DeliveryStatus.FAILED
            else -> return
        }
        orders.updateBooking(
            open.copy(status = status, updatedAt = now, failureReason = if (status == DeliveryStatus.FAILED) note.ifBlank { "Booking failed" } else open.failureReason),
        )
    }
}

class CreateManualOrderUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
    private val menu: MenuRepository,
    private val clock: Clock,
) {
    sealed interface Result {
        data class Created(val orderId: Long, val status: OrderStatus, val receivedWhileClosed: Boolean = false) : Result
        data class Invalid(val errors: List<String>) : Result

        /** Same request key, or same phone + same items within 30 minutes. Nothing was created. */
        data class Duplicate(val existingOrderId: Long, val orderNumber: String, val sameRequestKey: Boolean) : Result
    }

    suspend operator fun invoke(request: NewOrderRequest, actor: String = "OWNER"): Result {
        val errors = OrderRules.validate(request).toMutableList()
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        val settings = settingsRepository.settings.first()
        val phone = PhoneValidator.normalizeIndianMobile(request.customerPhone)!!

        request.requestKey?.let { key ->
            orders.findByRequestKey(key)?.let { return Result.Duplicate(it.id, it.orderNumber, sameRequestKey = true) }
        }

        // Prices always come from the local menu table.
        val (pricedItems, priceErrors) =
            OrderRules.priceFromMenu(request.items, menu.getItems(request.items.mapNotNull { it.menuItemId }.toSet()))
        if (priceErrors.isNotEmpty()) return Result.Invalid(priceErrors)

        val normalized = request.copy(
            customerName = request.customerName.trim(),
            customerPhone = phone,
            deliveryAddress = request.deliveryAddress.trim(),
            notes = request.notes.trim(),
            priorityNote = request.priorityNote.trim(),
            items = pricedItems,
        )

        if (!request.allowPossibleDuplicate) {
            val recent = orders.recentActiveForPhone(phone, clock.now() - OrderRules.DUPLICATE_WINDOW_MS)
            OrderRules.findPossibleDuplicate(normalized, recent)?.let {
                return Result.Duplicate(it.id, it.orderNumber, sameRequestKey = false)
            }
        }

        val total = normalized.items.sumOf { it.lineTotalPaise } + normalized.deliveryFeePaise
        val closed = settings.kitchenStatus != KitchenStatus.OPEN
        val activeConfirmed = if (settings.maxActiveOrders != null) {
            orders.ordersWithStatus(OrderStatus.kitchenQueue).size
        } else 0
        val capacity = OrderRules.capacityReached(settings, activeConfirmed)
        val status = OrderRules.initialStatus(total, settings.approvals, settings.kitchenStatus, normalized.customerConfirmed, capacity)
        val id = orders.createOrder(normalized, status, settings.defaultDeliveryEstimateMinutes, receivedWhileClosed = closed, actor = actor)
        audit.log(
            AuditCategory.ORDER, if (closed) "Order request received while kitchen closed" else "Order created",
            "Total ${formatRupees(total)} · ${status.label}" + if (capacity) " · kitchen capacity reached" else "",
        )
        return Result.Created(id, status, closed)
    }
}

class UpdateOrderStatusUseCase @Inject constructor(
    private val lifecycle: OrderLifecycle,
) {
    suspend operator fun invoke(orderId: Long, target: OrderStatus, note: String = "", actor: String = "OWNER"): ActionResult =
        lifecycle.transition(orderId, target, actor, note)
}

/** The customer explicitly confirmed items, total and address (owner records it, or the AI flow after a "yes"). */
class RecordCustomerConfirmationUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val settingsRepository: SettingsRepository,
    private val lifecycle: OrderLifecycle,
    private val clock: Clock,
) {
    suspend operator fun invoke(orderId: Long, actor: String = "OWNER"): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status !in setOf(OrderStatus.NEW, OrderStatus.COLLECTING_DETAILS, OrderStatus.AWAITING_CONFIRMATION) &&
            !(order.status == OrderStatus.PENDING_OWNER_CONFIRMATION && order.customerConfirmedAt == null)
        ) {
            return ActionResult.Blocked("This order is not waiting for customer confirmation.")
        }
        val errors = OrderRules.validateLines(order.items) + listOfNotNull(TextValidator.address(order.deliveryAddress).error)
        if (errors.isNotEmpty()) return ActionResult.Blocked(errors)
        val confirmed = order.copy(customerConfirmedAt = clock.now())
        if (order.status == OrderStatus.PENDING_OWNER_CONFIRMATION) {
            orders.saveOrder(confirmed, event = OrderEvent(0, order.id, order.status, OrderStatus.PENDING_OWNER_CONFIRMATION, actor, "Customer confirmed the order", clock.now()))
            return ActionResult.Success
        }
        val staged = if (order.status != OrderStatus.AWAITING_CONFIRMATION) confirmed.copy(status = OrderStatus.AWAITING_CONFIRMATION) else confirmed
        orders.saveOrder(staged, event = OrderEvent(0, order.id, order.status, OrderStatus.AWAITING_CONFIRMATION, actor, "Customer confirmed the order", clock.now()))
        val settings = settingsRepository.settings.first()
        val capacity = OrderRules.capacityReached(settings, orders.ordersWithStatus(OrderStatus.kitchenQueue).size)
        val target = OrderRules.initialStatus(order.totalPaise, settings.approvals, settings.kitchenStatus, true, capacity)
        return lifecycle.transition(staged, target, actor, "After customer confirmation")
    }
}

/** Edits are only allowed before confirmation. Any edit requires the customer to confirm again. */
class EditOrderUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val menu: MenuRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(orderId: Long, edit: OrderEdit): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (!order.status.isPreConfirmation) {
            return ActionResult.Blocked("Confirmed orders cannot be edited. Cancel and create a new order instead.")
        }
        val errors = buildList {
            TextValidator.required(edit.customerName, "Customer name").error?.let(::add)
            TextValidator.address(edit.deliveryAddress).error?.let(::add)
            addAll(OrderRules.validateLines(edit.items))
            if (edit.deliveryFeePaise < 0) add("Delivery fee cannot be negative")
        }
        if (errors.isNotEmpty()) return ActionResult.Blocked(errors)
        val (priced, priceErrors) = OrderRules.priceFromMenu(edit.items, menu.getItems(edit.items.mapNotNull { it.menuItemId }.toSet()))
        if (priceErrors.isNotEmpty()) return ActionResult.Blocked(priceErrors)
        val subtotal = priced.sumOf { it.lineTotalPaise }
        val now = clock.now()
        val updated = order.copy(
            customerName = edit.customerName.trim(),
            deliveryAddress = edit.deliveryAddress.trim(),
            items = priced,
            subtotalPaise = subtotal,
            deliveryFeePaise = edit.deliveryFeePaise,
            totalPaise = subtotal + edit.deliveryFeePaise,
            notes = edit.notes.trim(),
            priorityRequested = edit.priorityRequested,
            priorityNote = edit.priorityNote.trim(),
            dropLatitude = edit.dropLatitude,
            dropLongitude = edit.dropLongitude,
            // The customer must confirm the changed order again.
            customerConfirmedAt = null,
            status = OrderStatus.AWAITING_CONFIRMATION,
        )
        orders.saveOrder(updated, replaceItems = true, event = OrderEvent(0, order.id, order.status, OrderStatus.AWAITING_CONFIRMATION, "OWNER", "Order edited — needs customer confirmation", now))
        audit.log(AuditCategory.ORDER, "${order.orderNumber} edited", "New total ${formatRupees(updated.totalPaise)}")
        return ActionResult.Success
    }
}

/** Marks or clears an early-delivery request. It is a request only and never changes the ETA. */
class SetPriorityRequestUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(orderId: Long, requested: Boolean, note: String): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (!order.status.isActive) return ActionResult.Blocked("Order is closed.")
        orders.saveOrder(
            order.copy(priorityRequested = requested, priorityNote = if (requested) note.trim() else ""),
            event = OrderEvent(0, order.id, order.status, order.status, "OWNER", if (requested) "PRIORITY_REQUESTED: ${note.trim()}" else "Priority request cleared", clock.now()),
        )
        audit.log(AuditCategory.ORDER, "${order.orderNumber} priority ${if (requested) "requested" else "cleared"}")
        return ActionResult.Success
    }
}

/**
 * After READY: validate the drop location and pickup before any booking work starts.
 * Missing coordinates or an unset pickup → LOCATION_VALIDATION (owner must check). Otherwise → AWAITING_BOOKING.
 */
class AdvanceToDeliveryUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val settingsRepository: SettingsRepository,
    private val lifecycle: OrderLifecycle,
) {
    suspend operator fun invoke(orderId: Long, actor: String = "SYSTEM"): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status != OrderStatus.READY && order.status != OrderStatus.LOCATION_VALIDATION) {
            return ActionResult.Blocked("Order is not ready for delivery.")
        }
        val settings = settingsRepository.settings.first()
        val problems = LocationRules.deliveryProblems(order, settings)
        return if (problems.isEmpty()) {
            lifecycle.transition(order, OrderStatus.AWAITING_BOOKING, actor, "Drop and pickup checked")
        } else if (order.status == OrderStatus.READY) {
            lifecycle.transition(order, OrderStatus.LOCATION_VALIDATION, actor, problems.joinToString("; "))
        } else {
            ActionResult.Blocked(problems)
        }
    }
}

/** Records a booking the owner made by hand in the Porter app. Nothing is sent to Porter. */
class RecordManualPorterBookingUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
    private val settingsRepository: SettingsRepository,
    private val lifecycle: OrderLifecycle,
) {
    suspend operator fun invoke(
        orderId: Long,
        reference: String,
        driverName: String,
        driverPhone: String,
        farePaise: Long?,
        paymentMode: DeliveryPaymentMode = DeliveryPaymentMode.NOT_RECORDED,
        /** Tracking link copied from the Porter booking. Blank keeps the saved one. Never generated by the app. */
        trackingUrl: String = "",
    ): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        val tracking = if (trackingUrl.isBlank()) null else {
            com.sapnaskitchen.aiagent.automation.messaging.TrackingUrls.extract(trackingUrl)
                ?: com.sapnaskitchen.aiagent.automation.messaging.TrackingUrls.normalize(trackingUrl)
                ?: return ActionResult.Blocked("Tracking link must be the https:// link from the Porter booking.")
        }
        val editingExisting = order.status in setOf(OrderStatus.BOOKED, OrderStatus.PICKED_UP) && order.delivery?.status?.isOpen == true
        if (order.status !in OrderStatus.bookable && !editingExisting) {
            return ActionResult.Blocked("Only orders that are ready can be booked.")
        }
        if (driverPhone.isNotBlank() && PhoneValidator.normalizeIndianMobile(driverPhone) == null) {
            return ActionResult.Blocked("Driver phone number is not valid.")
        }
        val pickup = settingsRepository.settings.first().effectivePickupAddress
        val now = clock.now()
        val open = order.delivery?.takeIf { it.status.isOpen }
        val base = open ?: Delivery(
            orderId = orderId,
            attempt = (order.deliveries.maxOfOrNull { it.attempt } ?: 0) + 1,
            mode = DeliveryBookingMode.MANUAL,
            status = DeliveryStatus.BOOKED,
            porterReference = null, driverName = null, driverPhone = null, farePaise = null,
            updatedAt = now, bookedAt = now, createdAt = now,
            // Snapshots: pickup is always the kitchen; drop is always THIS order's address.
            pickupAddress = pickup,
            dropAddress = order.deliveryAddress,
            dropLatitude = order.dropLatitude,
            dropLongitude = order.dropLongitude,
        )
        val booking = base.copy(
            status = if (open == null) DeliveryStatus.BOOKED else open.status,
            porterReference = reference.trim().ifBlank { null },
            driverName = driverName.trim().ifBlank { null },
            driverPhone = PhoneValidator.normalizeIndianMobile(driverPhone),
            farePaise = farePaise,
            paymentMode = paymentMode,
            updatedAt = now,
            bookedAt = base.bookedAt ?: now,
            trackingUrl = tracking ?: base.trackingUrl,
        )
        if (open == null) orders.addBooking(booking) else orders.updateBooking(booking)
        audit.log(AuditCategory.DELIVERY, "Manual Porter booking recorded for ${order.orderNumber}", "Attempt ${booking.attempt}")
        if (order.status != OrderStatus.BOOKED && order.status != OrderStatus.PICKED_UP) {
            val refreshed = orders.getOrder(orderId) ?: return ActionResult.Success
            return lifecycle.transition(refreshed, OrderStatus.BOOKED, "OWNER", "Booked manually in Porter app")
        }
        return ActionResult.Success
    }
}

/** The rider cancelled or the booking could not be completed. A new attempt can be recorded afterwards. */
class MarkBookingFailedUseCase @Inject constructor(
    private val lifecycle: OrderLifecycle,
) {
    suspend operator fun invoke(orderId: Long, reason: String): ActionResult {
        if (reason.isBlank()) return ActionResult.Blocked("Enter what happened with the booking.")
        return lifecycle.transition(orderId, OrderStatus.BOOKING_FAILED, "OWNER", reason.trim())
    }
}

class SetManualReviewUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val audit: AuditRepository,
) {
    suspend operator fun invoke(orderId: Long, flag: Boolean): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        orders.setManualReview(orderId, flag)
        audit.log(AuditCategory.ORDER, "${order.orderNumber} ${if (flag) "flagged for" else "cleared from"} manual review")
        return ActionResult.Success
    }
}

class ObserveReportUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val clock: Clock,
) {
    operator fun invoke(range: ReportRange): Flow<ReportSummary> {
        val since = startOfDay(clock.now()) - (range.days - 1) * 86_400_000L
        return orders.observeOrdersCreatedSince(since).map { OrderRules.summarize(range, it) }
    }
}
