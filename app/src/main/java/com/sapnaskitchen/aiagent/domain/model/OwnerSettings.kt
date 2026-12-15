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
    val businessAddress: String = OFFICIAL_ADDRESS,
    val pickupSameAsBusiness: Boolean = true,
    val pickupAddress: String = "",
    val pickupLatitude: Double? = OFFICIAL_PICKUP_LATITUDE,
    val pickupLongitude: Double? = OFFICIAL_PICKUP_LONGITUDE,
    val businessWhatsAppNumber: String = DEFAULT_BUSINESS_WHATSAPP,
    val operatorNumber: String = DEFAULT_OPERATOR_NUMBER,
    /** Number Porter riders call at pickup. A contact number only: it is not a Porter API credential. */
    val porterContactNumber: String = DEFAULT_PORTER_CONTACT,
    /** Google Business Profile location ID (CID). Used only to build a Google Maps link to the listing. */
    val googleBusinessLocationId: String = DEFAULT_GOOGLE_LOCATION_ID,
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
    val kitchenCommandsEnabled: Boolean = true,
    /** Name the operator appears under in WhatsApp notifications when saved as a contact. Optional. */
    val operatorDisplayName: String = "",
    /** v2.3: automatic menu reply, payment QR and Porter tracking messages (all OFF by default). */
    val messaging: MessagingAutomationSettings = MessagingAutomationSettings(),
    /** v2.4: WhatsApp Cloud API auto-send (when configured), owner notification policy, and local test sandbox switch. */
    val whatsAppCloudAutoSendEnabled: Boolean = false,
    val sandboxSimulationEnabled: Boolean = true,
    val notifications: NotificationPreferences = NotificationPreferences(),
) {
    val effectivePickupAddress: String
        get() = if (pickupSameAsBusiness) businessAddress else pickupAddress

    /** Opens the restaurant's own Google Business listing in Maps (directions, hours, photos). Empty when no ID. */
    val googleMapsUrl: String
        get() = googleBusinessLocationId.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?.let { "https://www.google.com/maps?cid=$it" }.orEmpty()

    /** Contact for Porter pickup: the dedicated Porter number, else the business WhatsApp number. */
    val effectivePorterContact: String
        get() = porterContactNumber.ifBlank { businessWhatsAppNumber }

    val hasPickupCoordinates: Boolean
        get() = pickupLatitude != null && pickupLongitude != null

    companion object {
        const val DEFAULT_BUSINESS_NAME = "Sapna's Kitchen"
        const val DEFAULT_BUSINESS_WHATSAPP = "+918866021829"
        const val DEFAULT_OPERATOR_NUMBER = "+917490070723"
        const val DEFAULT_DELIVERY_ESTIMATE_MINUTES = 180
        const val DEFAULT_PORTER_CONTACT = "+918866021829"
        const val DEFAULT_GOOGLE_LOCATION_ID = "3110263210559690984"
        /** Restaurant address confirmed by the owner (2026-12-15). */
        const val OFFICIAL_ADDRESS = "A-32, Shivshakti Society, Opp. Ishwarkrupa Flat, Near Dhiraj Housing, Haripura, " +
            "Maninagar East, Ahmedabad, Gujarat 380008, India"
        /** Pickup coordinates confirmed by the owner (2026-12-15). */
        const val OFFICIAL_PICKUP_LATITUDE = 22.99217718623359
        const val OFFICIAL_PICKUP_LONGITUDE = 72.62476719215482
    }
}
