package com.sapnaskitchen.aiagent.domain.model

import kotlinx.serialization.Serializable

enum class KitchenStatus(val label: String) {
    NEEDS_OWNER_SETUP("Needs owner setup"),
    OPEN("Open"),
    CLOSED("Closed"),
}

enum class AiStatus(val label: String) { PAUSED("Paused"), ACTIVE("Active") }

enum class ThemeMode(val label: String) { SYSTEM("System default"), LIGHT("Light"), DARK("Dark") }

@Serializable
data class ApprovalPreferences(
    /** Every incoming order waits for the owner before the kitchen starts. */
    val approveEveryOrder: Boolean = true,
    /** When [approveEveryOrder] is off, orders at or above this amount (in rupees) still need approval. */
    val approveOrdersAboveRupees: Int? = null,
    /** Porter bookings must be confirmed by the owner. */
    val approvePorterBooking: Boolean = true,
    /** AI-drafted WhatsApp replies must be approved before sending. */
    val approveAiReplies: Boolean = true,
    /** Cancellations must be confirmed by the owner. */
    val approveCancellations: Boolean = true,
)

/** All owner-editable local settings. Stored in DataStore; never contains secrets. */
@Serializable
data class OwnerSettings(
    val setupCompleted: Boolean = false,
    val setupDeferred: Boolean = false,
    val businessName: String = DEFAULT_BUSINESS_NAME,
    val businessAddress: String = "",
    val pickupSameAsBusiness: Boolean = true,
    val pickupAddress: String = "",
    val pickupLatitude: Double? = null,
    val pickupLongitude: Double? = null,
    val businessWhatsAppNumber: String = DEFAULT_BUSINESS_WHATSAPP,
    val operatorNumber: String = "",
    val defaultDeliveryEstimateMinutes: Int = DEFAULT_DELIVERY_ESTIMATE_MINUTES,
    val serviceRadiusKm: Double? = null,
    val serviceAreaNotes: String = "",
    val approvals: ApprovalPreferences = ApprovalPreferences(),
    val kitchenStatus: KitchenStatus = KitchenStatus.NEEDS_OWNER_SETUP,
    val aiStatus: AiStatus = AiStatus.PAUSED,
    val porterAutomationEnabled: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val healthChecksEnabled: Boolean = false,
    /** Kitchen capacity: active confirmed orders above this go to owner approval instead of auto-confirming. Null = no limit. */
    val maxActiveOrders: Int? = null,
    /** Opt-in: read incoming WhatsApp notifications (requires Notification Access granted by the owner). */
    val whatsAppCaptureEnabled: Boolean = false,
    /** Opt-in: accept "<phone> READY" commands from the authorized operator (captured notifications). */
    val kitchenCommandsEnabled: Boolean = false,
    /** Name the operator appears under in WhatsApp notifications when saved as a contact. Optional. */
    val operatorDisplayName: String = "",
) {
    val effectivePickupAddress: String
        get() = if (pickupSameAsBusiness) businessAddress else pickupAddress

    val hasPickupCoordinates: Boolean
        get() = pickupLatitude != null && pickupLongitude != null

    companion object {
        const val DEFAULT_BUSINESS_NAME = "Sapna's Kitchen"
        const val DEFAULT_BUSINESS_WHATSAPP = "+918866021829"
        const val DEFAULT_DELIVERY_ESTIMATE_MINUTES = 180
    }
}
