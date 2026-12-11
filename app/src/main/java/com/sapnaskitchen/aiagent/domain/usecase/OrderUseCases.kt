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
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.ReportRange
import com.sapnaskitchen.aiagent.domain.model.ReportSummary
import com.sapnaskitchen.aiagent.domain.model.TopItem
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

object OrderRules {
    /**
     * Kitchen CLOSED never rejects a request: it is collected and kept PENDING_APPROVAL with a
     * manual-review flag. When the kitchen is OPEN, the owner's approval preferences decide.
     */
    fun initialStatus(totalPaise: Long, approvals: ApprovalPreferences, kitchenStatus: KitchenStatus): OrderStatus =
        if (kitchenStatus != KitchenStatus.OPEN) OrderStatus.PENDING_APPROVAL else initialStatus(totalPaise, approvals)

    fun initialStatus(totalPaise: Long, approvals: ApprovalPreferences): OrderStatus {
        if (approvals.approveEveryOrder) return OrderStatus.PENDING_APPROVAL
        val threshold = approvals.approveOrdersAboveRupees ?: return OrderStatus.CONFIRMED
        return if (totalPaise >= threshold * 100L) OrderStatus.PENDING_APPROVAL else OrderStatus.CONFIRMED
    }

    fun validate(request: NewOrderRequest): List<String> = buildList {
        TextValidator.required(request.customerName, "Customer name").error?.let(::add)
        PhoneValidator.validate(request.customerPhone, required = true).error?.let(::add)
        TextValidator.address(request.deliveryAddress).error?.let(::add)
        if (request.items.isEmpty()) add("Add at least one item")
        if (request.items.any { it.quantity <= 0 }) add("Item quantities must be positive")
        if (request.deliveryFeePaise < 0) add("Delivery fee cannot be negative")
    }

    fun summarize(range: ReportRange, orders: List<Order>): ReportSummary {
        val delivered = orders.filter { it.status == OrderStatus.DELIVERED }
        val revenue = delivered.sumOf { it.totalPaise }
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
            averageOrderValuePaise = if (delivered.isEmpty()) 0 else revenue / delivered.size,
            topItems = top,
            ordersBySource = OrderSource.entries.associateWith { s -> orders.count { it.source == s } },
        )
    }
}

class CreateManualOrderUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
) {
    sealed interface Result {
        data class Created(val orderId: Long, val status: OrderStatus, val receivedWhileClosed: Boolean = false) : Result
        data class Invalid(val errors: List<String>) : Result
    }

    suspend operator fun invoke(request: NewOrderRequest): Result {
        val errors = OrderRules.validate(request)
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        val settings = settingsRepository.settings.first()
        val normalized = request.copy(
            customerName = request.customerName.trim(),
            customerPhone = PhoneValidator.normalizeIndianMobile(request.customerPhone)!!,
            deliveryAddress = request.deliveryAddress.trim(),
            notes = request.notes.trim(),
        )
        val total = normalized.items.sumOf { it.lineTotalPaise } + normalized.deliveryFeePaise
        val closed = settings.kitchenStatus != KitchenStatus.OPEN
        val status = OrderRules.initialStatus(total, settings.approvals, settings.kitchenStatus)
        val id = orders.createOrder(normalized, status, settings.defaultDeliveryEstimateMinutes, receivedWhileClosed = closed)
        audit.log(
            AuditCategory.ORDER, if (closed) "Order request received while kitchen closed" else "Manual order created",
            "Total ${formatRupees(total)} · ${status.label}",
        )
        return Result.Created(id, status, closed)
    }
}

class UpdateOrderStatusUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(orderId: Long, target: OrderStatus): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (!order.status.canTransitionTo(target)) {
            return ActionResult.Blocked("Cannot move from ${order.status.label} to ${target.label}.")
        }
        orders.updateStatus(orderId, target)
        order.delivery?.let { d ->
            val newDeliveryStatus = when (target) {
                OrderStatus.DELIVERED -> DeliveryStatus.DELIVERED
                OrderStatus.CANCELLED -> DeliveryStatus.CANCELLED
                OrderStatus.OUT_FOR_DELIVERY -> DeliveryStatus.PICKED_UP
                else -> null
            }
            if (newDeliveryStatus != null) orders.upsertDelivery(d.copy(status = newDeliveryStatus, updatedAt = clock.now()))
        }
        audit.log(AuditCategory.ORDER, "${order.orderNumber} → ${target.label}")
        return ActionResult.Success
    }
}

/** Records a booking the owner made by hand in the Porter app. Nothing is sent to Porter. */
class RecordManualPorterBookingUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(
        orderId: Long,
        reference: String,
        driverName: String,
        driverPhone: String,
        farePaise: Long?,
    ): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status !in OrderStatus.deliveryQueue) {
            return ActionResult.Blocked("Only orders that are ready or out for delivery can be booked.")
        }
        if (driverPhone.isNotBlank() && PhoneValidator.normalizeIndianMobile(driverPhone) == null) {
            return ActionResult.Blocked("Driver phone number is not valid.")
        }
        val now = clock.now()
        orders.upsertDelivery(
            Delivery(
                orderId = orderId,
                bookedAt = order.delivery?.bookedAt ?: now,
                mode = DeliveryBookingMode.MANUAL,
                status = order.delivery?.status?.takeIf { it != DeliveryStatus.NOT_BOOKED } ?: DeliveryStatus.BOOKED,
                porterReference = reference.trim().ifBlank { null },
                driverName = driverName.trim().ifBlank { null },
                driverPhone = PhoneValidator.normalizeIndianMobile(driverPhone),
                farePaise = farePaise,
                updatedAt = now,
            ),
        )
        audit.log(AuditCategory.DELIVERY, "Manual Porter booking recorded for ${order.orderNumber}", reference.trim())
        return ActionResult.Success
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
