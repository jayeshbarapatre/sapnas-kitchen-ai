package com.sapnaskitchen.aiagent.automation

import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.DeliveryBookingMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryPaymentMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.AdvanceToDeliveryUseCase
import com.sapnaskitchen.aiagent.domain.usecase.LocationRules
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult
import com.sapnaskitchen.aiagent.integrations.maps.GeocodingClient
import com.sapnaskitchen.aiagent.integrations.porter.PorterBookResult
import com.sapnaskitchen.aiagent.integrations.porter.PorterBookingClient
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AutoBookOutcome {
    data class Skipped(val reason: String) : AutoBookOutcome
    data class NeedsManual(val reason: String) : AutoBookOutcome
    data class Booked(val reference: String) : AutoBookOutcome
    data class Failed(val reason: String) : AutoBookOutcome
}

/**
 * Triggered when the chef marks an order READY and Porter Automation is ON.
 * Resolves drop coordinates via Google Geocoding if needed, validates serviceability,
 * and books a Porter rider via [PorterBookingClient].
 */
@Singleton
class AutoPorterBooker @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val orders: OrderRepository,
    private val advanceToDelivery: AdvanceToDeliveryUseCase,
    private val geocoder: GeocodingClient,
    private val porterClient: PorterBookingClient,
    private val lifecycle: OrderLifecycle,
    private val audit: AuditRepository,
    private val notifier: OwnerNotifier,
    private val clock: Clock,
    private val takeover: com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator? = null,
    private val paymentWorkflow: com.sapnaskitchen.aiagent.domain.usecase.PaymentWorkflowUseCases? = null,
) {
    suspend fun bookOnReady(orderId: Long): AutoBookOutcome {
        val settings = settingsRepository.settings.first()
        if (!settings.porterAutomationEnabled) {
            return AutoBookOutcome.Skipped("Porter automation is OFF")
        }
        var order = orders.getOrder(orderId) ?: return AutoBookOutcome.Failed("Order not found")
        if (order.status != OrderStatus.READY && order.status != OrderStatus.LOCATION_VALIDATION && order.status != OrderStatus.AWAITING_BOOKING) {
            return AutoBookOutcome.Skipped("Order is ${order.status.label}")
        }

        // Fill missing drop coordinates via Google Geocoding if available.
        if (!LocationRules.isValidCoordinate(order.dropLatitude, order.dropLongitude) && order.deliveryAddress.isNotBlank()) {
            when (val geo = geocoder.geocode(order.deliveryAddress)) {
                is GeocodeResult.Found -> {
                    order = order.copy(dropLatitude = geo.latitude, dropLongitude = geo.longitude)
                    orders.saveOrder(order)
                }
                else -> Unit
            }
        }

        if (order.status == OrderStatus.READY || order.status == OrderStatus.LOCATION_VALIDATION) {
            advanceToDelivery(orderId, actor = "PORTER_AUTO")
            order = orders.getOrder(orderId) ?: return AutoBookOutcome.Failed("Order not found")
        }

        if (order.status != OrderStatus.AWAITING_BOOKING) {
            val reason = "Confirm drop location for ${order.orderNumber} to book Porter."
            notifier.alert("Order #${order.orderNumber} READY — check drop location", reason)
            return AutoBookOutcome.NeedsManual(reason)
        }
        if (settings.approvals.approvePorterBooking) {
            // The owner asked to confirm every rider booking (it costs money): never book on their behalf.
            val reason = "Approve the Porter booking for ${order.orderNumber} (approval setting is on)."
            notifier.alert("Order #${order.orderNumber} READY — approve Porter booking", reason)
            return AutoBookOutcome.NeedsManual(reason)
        }

        if (lifecycle.transition(order, OrderStatus.BOOKING_IN_PROGRESS, "PORTER_AUTO", "Chef marked READY — booking Porter") !is ActionResult.Success) {
            return AutoBookOutcome.NeedsManual("Could not start Porter booking for ${order.orderNumber}")
        }

        val attempt = (order.deliveries.maxOfOrNull { it.attempt } ?: 0) + 1
        val now = clock.now()
        val pickup = settings.effectivePickupAddress
        return when (val result = porterClient.createOrder(order, settings, attempt)) {
            is PorterBookResult.Booked -> {
                val booking = Delivery(
                    orderId = orderId,
                    attempt = attempt,
                    mode = DeliveryBookingMode.API,
                    status = DeliveryStatus.BOOKED,
                    porterReference = result.reference,
                    driverName = result.driverName,
                    driverPhone = result.driverPhone,
                    farePaise = result.farePaise,
                    paymentMode = DeliveryPaymentMode.NOT_RECORDED,
                    updatedAt = now,
                    bookedAt = now,
                    createdAt = now,
                    pickupAddress = pickup,
                    dropAddress = order.deliveryAddress,
                    dropLatitude = order.dropLatitude,
                    dropLongitude = order.dropLongitude,
                    trackingUrl = result.trackingUrl,
                )
                orders.addBooking(booking)
                val refreshed = orders.getOrder(orderId)
                if (refreshed != null) {
                    lifecycle.transition(refreshed, OrderStatus.BOOKED, "PORTER_AUTO", "Porter booked automatically (${result.reference})")
                }
                audit.log(AuditCategory.DELIVERY, "Auto Porter booked for ${order.orderNumber}", "Ref ${result.reference}")
                notifier.alert("Porter booked for #${order.orderNumber}", "Ref: ${result.reference}. Tracking will be ready for customer.")
                runCatching { paymentWorkflow?.generatePaymentQrForOrder(orderId, actor = "PORTER_AUTO") }
                AutoBookOutcome.Booked(result.reference)
            }
            is PorterBookResult.Failed -> {
                val failedBooking = Delivery(
                    orderId = orderId,
                    attempt = attempt,
                    mode = DeliveryBookingMode.API,
                    status = DeliveryStatus.FAILED,
                    porterReference = null,
                    driverName = null,
                    driverPhone = null,
                    farePaise = null,
                    failureReason = result.reason,
                    updatedAt = now,
                    createdAt = now,
                    pickupAddress = pickup,
                    dropAddress = order.deliveryAddress,
                    dropLatitude = order.dropLatitude,
                    dropLongitude = order.dropLongitude,
                )
                orders.addBooking(failedBooking)
                lifecycle.transition(orderId, OrderStatus.BOOKING_FAILED, "PORTER_AUTO", result.reason)
                audit.log(AuditCategory.DELIVERY, "Auto Porter failed for ${order.orderNumber}", result.reason)
                notifier.alert("Auto Porter failed for #${order.orderNumber}", "${result.reason} Open Delivery to book manually.")
                order.conversationId?.let { cid ->
                    runCatching {
                        takeover?.triggerTakeover(
                            conversationId = cid,
                            reason = com.sapnaskitchen.aiagent.domain.model.TakeoverReason.PORTER_BOOKING_FAILED,
                            reasonDetail = result.reason,
                            lastCustomerMessage = "",
                            lastCompletedStep = "Order ${order.orderNumber} ready for delivery",
                            requiredAction = "Book Porter manually or verify drop address for ${order.orderNumber}",
                            orderId = orderId,
                            incidentKey = "porter-fail:$orderId",
                        )
                    }
                }
                AutoBookOutcome.Failed(result.reason)
            }
        }
    }
}
