package com.sapnaskitchen.aiagent.domain.usecase

import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Pickup/drop validation and the straight-line serviceability check. */
object LocationRules {
    private const val EARTH_RADIUS_KM = 6371.0

    fun isValidCoordinate(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

    /** Great-circle ("as the crow flies") distance. Road distance is always longer; this is only a coarse filter. */
    fun straightLineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(a))
    }

    sealed interface Serviceability {
        data class Inside(val km: Double) : Serviceability
        data class Outside(val km: Double, val radiusKm: Double) : Serviceability

        /** Cannot be decided: missing coordinates or no service radius set. */
        data class Unknown(val reason: String) : Serviceability
    }

    fun serviceability(settings: OwnerSettings, dropLat: Double?, dropLng: Double?): Serviceability {
        val radius = settings.serviceRadiusKm ?: return Serviceability.Unknown("No service radius set")
        if (!isValidCoordinate(settings.pickupLatitude, settings.pickupLongitude)) return Serviceability.Unknown("Pickup coordinates not set")
        if (!isValidCoordinate(dropLat, dropLng)) return Serviceability.Unknown("Drop coordinates not set")
        val km = straightLineKm(settings.pickupLatitude!!, settings.pickupLongitude!!, dropLat!!, dropLng!!)
        return if (km <= radius) Serviceability.Inside(km) else Serviceability.Outside(km, radius)
    }

    /** Problems that must be fixed before a rider can be booked. */
    fun blockingProblems(order: Order, settings: OwnerSettings): List<String> = buildList {
        if (settings.effectivePickupAddress.isBlank()) add("Set the kitchen pickup address in Business profile")
        if (order.deliveryAddress.isBlank()) add("The order has no drop address")
        val s = serviceability(settings, order.dropLatitude, order.dropLongitude)
        if (s is Serviceability.Outside) add("Drop is ${"%.1f".format(s.km)} km away (straight line), outside the ${"%.1f".format(s.radiusKm)} km service radius")
    }

    /** Everything worth checking, including non-blocking items like missing drop coordinates. */
    fun deliveryProblems(order: Order, settings: OwnerSettings): List<String> = blockingProblems(order, settings) +
        listOfNotNull(if (!isValidCoordinate(order.dropLatitude, order.dropLongitude)) "Drop location has no map coordinates — verify the address with the customer" else null)
}

/** Owner confirms the drop location after checking it (e.g. with the customer). */
class ConfirmDropLocationUseCase @Inject constructor(
    private val orders: OrderRepository,
    private val settingsRepository: SettingsRepository,
    private val lifecycle: OrderLifecycle,
) {
    suspend operator fun invoke(orderId: Long, latitude: Double?, longitude: Double?): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status != OrderStatus.LOCATION_VALIDATION) return ActionResult.Blocked("Order is not waiting for location checks.")
        if ((latitude == null) != (longitude == null) || (latitude != null && !LocationRules.isValidCoordinate(latitude, longitude))) {
            return ActionResult.Blocked("Enter both latitude and longitude, or leave both empty.")
        }
        val updated = if (latitude != null) order.copy(dropLatitude = latitude, dropLongitude = longitude) else order
        val blocking = LocationRules.blockingProblems(updated, settingsRepository.settings.first())
        if (blocking.isNotEmpty()) return ActionResult.Blocked(blocking)
        if (latitude != null) orders.saveOrder(updated)
        return lifecycle.transition(updated, OrderStatus.AWAITING_BOOKING, "OWNER", "Drop location checked by owner")
    }
}
