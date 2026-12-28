package com.sapnaskitchen.aiagent.domain.model

import kotlinx.serialization.Serializable

/**
 * Payment lifecycle for an order.
 * Only [PAID_VERIFIED] counts toward financial turnover on the dashboard and reports.
 * Uploading a screenshot only sets [SCREENSHOT_SUBMITTED] — manual or gateway reconciliation is required.
 */
enum class OrderPaymentStatus(val label: String) {
    UNPAID("Unpaid"),
    QR_SENT("Payment QR sent"),
    SCREENSHOT_SUBMITTED("Screenshot under review"),
    PAID_VERIFIED("Paid (Verified)"),
    PAYMENT_FAILED("Payment failed"),
    REFUNDED("Refunded"),
    /** v8: some money received, balance still due. */
    PARTIALLY_PAID("Partially paid"),
}

enum class PaymentMethod(val label: String) {
    UPI_QR("UPI QR"),
    GATEWAY_WEBHOOK("Payment gateway webhook"),
    MANUAL_RECONCILED("Manual transaction reconciliation"),
    /** In-app sandbox only. No money moved; never produced by a real gateway. */
    SANDBOX_SIMULATED("Sandbox test payment (no real money)"),
    // v8: owner-recorded payments.
    UPI("UPI"),
    CASH("Cash"),
    OTHER("Other"),
}

enum class PaymentRecordStatus(val label: String) {
    PENDING("Pending"),
    QR_SENT("QR sent"),
    SCREENSHOT_REVIEW("Screenshot awaiting review"),
    VERIFIED("Verified"),
    FAILED("Failed"),
    /** v8: money returned to the customer (amount stored positive). */
    REFUND("Refund"),
}

data class PaymentRecord(
    val id: Long = 0,
    val orderId: Long,
    val orderNumber: String,
    val customerPhone: String,
    val amountPaise: Long,
    val method: PaymentMethod,
    val status: PaymentRecordStatus,
    val gatewayTransactionId: String? = null,
    val qrPayload: String? = null,
    val screenshotNote: String? = null,
    val dedupeKey: String,
    val failureReason: String? = null,
    val verifiedAt: Long? = null,
    val verifiedBy: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Complete Human-in-the-Loop conversation states.
 * AI replies are strictly blocked whenever state is in [humanControlledStates].
 */
enum class ConversationWorkflowState(val label: String) {
    AI_ACTIVE("AI active"),
    AI_PROCESSING("AI processing"),
    AI_UNCERTAIN("AI uncertain"),
    NEEDS_HUMAN("Needs human"),
    HUMAN_ASSIGNED("Assigned to agent"),
    HUMAN_HANDLING("Human handling"),
    WAITING_FOR_CUSTOMER("Waiting for customer"),
    RESOLVED("Resolved"),
    AI_RESUMED("AI resumed"),
    SYSTEM_ERROR("System error");

    val isHumanControlled: Boolean get() = this in humanControlledStates
    val requiresAttention: Boolean get() = this in attentionStates

    companion object {
        val humanControlledStates = setOf(
            NEEDS_HUMAN, HUMAN_ASSIGNED, HUMAN_HANDLING, WAITING_FOR_CUSTOMER, SYSTEM_ERROR,
        )
        val attentionStates = setOf(
            AI_UNCERTAIN, NEEDS_HUMAN, HUMAN_ASSIGNED, HUMAN_HANDLING, WAITING_FOR_CUSTOMER, SYSTEM_ERROR,
        )
        val aiAllowedStates = setOf(AI_ACTIVE, AI_RESUMED, RESOLVED)

        fun fromStored(name: String): ConversationWorkflowState =
            runCatching { valueOf(name) }.getOrDefault(NEEDS_HUMAN)
    }
}

enum class TakeoverReason(val label: String) {
    CUSTOMER_REQUESTED_HUMAN("Customer requested human assistance"),
    AI_UNDERSTANDING_FAILED_TWICE("AI failed to understand customer after two attempts"),
    LOW_CONFIDENCE("AI confidence below configured threshold"),
    MENU_PRICE_UNVERIFIED("Menu item, price, or customization could not be verified"),
    ORDER_CONFIRMATION_FAILED("Order confirmation failed"),
    CHEF_RESPONSE_TIMEOUT("Chef response exceeded timeout"),
    PORTER_BOOKING_FAILED("Porter delivery booking failed"),
    PAYMENT_VERIFICATION_FAILED("Payment verification failed"),
    WHATSAPP_API_FAILURE("WhatsApp API error"),
    AI_SERVICE_FAILURE("AI service error"),
    WORKFLOW_TIMEOUT("Workflow timeout or interruption"),
    COMPLAINT("Customer complaint"),
    OTHER("Manual escalation");

    companion object {
        fun fromStored(name: String): TakeoverReason =
            runCatching { valueOf(name) }.getOrDefault(OTHER)
    }
}

data class TakeoverIncident(
    val id: Long = 0,
    val incidentKey: String,
    val conversationId: Long,
    val customerPhone: String,
    val customerName: String,
    val orderId: Long? = null,
    val orderNumber: String? = null,
    val state: ConversationWorkflowState,
    val reason: TakeoverReason,
    val reasonDetail: String,
    val lastCustomerMessage: String,
    val lastCompletedStep: String,
    val requiredAction: String,
    val assignedAgent: String? = null,
    val takenOverBy: String? = null,
    val takenOverAt: Long? = null,
    val resolvedBy: String? = null,
    val resolvedAt: Long? = null,
    val escalatedCount: Int = 1,
    val createdAt: Long,
    val updatedAt: Long,
)

enum class NotificationCategory(val label: String) {
    ORDER("Orders & Delivery"),
    TAKEOVER("Critical AI Takeover"),
    PAYMENT("Payments"),
    SYSTEM("Operational & API"),
}

enum class NotificationPriority(val label: String) {
    NORMAL("Normal"),
    HIGH("High"),
    CRITICAL("Critical"),
}

enum class NotificationDeliveryStatus(val label: String) {
    LOCAL_POSTED("Delivered on device"),
    LOCAL_SUPPRESSED_QUIET("Suppressed by quiet hours / category setting"),
    LOCAL_FAILED_PERMISSION("Blocked: Android notification permission off"),
    FCM_NOT_CONFIGURED("FCM push not configured (local notification only)"),
    FCM_QUEUED("Submitted to FCM transport"),
    FCM_DELIVERED("Confirmed by FCM client receipt"),
    FCM_FAILED("FCM delivery failed"),
}

enum class OwnerNotificationType(
    val label: String,
    val category: NotificationCategory,
    val defaultPriority: NotificationPriority,
) {
    // 15 Order Notification Types
    NEW_ORDER_RECEIVED("New Order Received", NotificationCategory.ORDER, NotificationPriority.HIGH),
    ORDER_ACCEPTED_BY_CHEF("Order Accepted by Chef", NotificationCategory.ORDER, NotificationPriority.NORMAL),
    ORDER_REJECTED("Order Rejected", NotificationCategory.ORDER, NotificationPriority.HIGH),
    ORDER_PREPARATION_STARTED("Order Preparation Started", NotificationCategory.ORDER, NotificationPriority.NORMAL),
    ORDER_READY("Order Ready", NotificationCategory.ORDER, NotificationPriority.HIGH),
    ORDER_PENDING_DELAYED("Order Pending / Delayed", NotificationCategory.ORDER, NotificationPriority.CRITICAL),
    PORTER_BOOKING_REQUESTED("Porter Booking Requested", NotificationCategory.ORDER, NotificationPriority.NORMAL),
    PORTER_BOOKING_CONFIRMED("Porter Booking Confirmed", NotificationCategory.ORDER, NotificationPriority.NORMAL),
    PORTER_BOOKING_FAILED("Porter Booking Failed", NotificationCategory.ORDER, NotificationPriority.CRITICAL),
    DELIVERY_PICKED_UP("Delivery Picked Up", NotificationCategory.ORDER, NotificationPriority.NORMAL),
    DELIVERY_COMPLETED("Delivery Completed", NotificationCategory.ORDER, NotificationPriority.NORMAL),
    PAYMENT_QR_SENT("Payment QR Sent", NotificationCategory.PAYMENT, NotificationPriority.NORMAL),
    PAYMENT_RECEIVED_VERIFIED("Payment Received & Verified", NotificationCategory.PAYMENT, NotificationPriority.HIGH),
    PAYMENT_FAILED("Payment Failed", NotificationCategory.PAYMENT, NotificationPriority.CRITICAL),
    ORDER_CANCELLED("Order Cancelled", NotificationCategory.ORDER, NotificationPriority.HIGH),

    // Critical Takeover & System Alerts
    AI_TAKEOVER_ALERT("AI Takeover Required", NotificationCategory.TAKEOVER, NotificationPriority.CRITICAL),
    OPERATIONAL_ERROR("Operational / API Failure", NotificationCategory.SYSTEM, NotificationPriority.CRITICAL),
}

data class OwnerNotification(
    val id: Long = 0,
    val eventKey: String,
    val category: NotificationCategory,
    val eventType: OwnerNotificationType,
    val priority: NotificationPriority,
    val title: String,
    val body: String,
    val orderId: Long? = null,
    val orderNumber: String? = null,
    val conversationId: Long? = null,
    val customerPhone: String? = null,
    val statusLabel: String? = null,
    val amountPaise: Long? = null,
    val takeoverReason: String? = null,
    val lastCustomerMessage: String? = null,
    val lastCompletedStep: String? = null,
    val requiredAction: String? = null,
    val isRead: Boolean = false,
    val deliveryStatus: NotificationDeliveryStatus = NotificationDeliveryStatus.LOCAL_POSTED,
    val deliveryError: String? = null,
    val retryCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

enum class NotificationSoundPreset(val label: String) {
    DEFAULT("Device default"),
    URGENT_CHIME("Kitchen alert tone"),
    SUBTLE("Soft ping"),
}

@Serializable
data class NotificationPreferences(
    val orderLifecycleEnabled: Boolean = true,
    val chefUpdatesEnabled: Boolean = true,
    val deliveryUpdatesEnabled: Boolean = true,
    val paymentUpdatesEnabled: Boolean = true,
    /** Separate critical-alert policy — cannot be muted by ordinary quiet hours. */
    val criticalTakeoverEnabled: Boolean = true,
    val criticalPaymentFailureEnabled: Boolean = true,
    val criticalSystemErrorEnabled: Boolean = true,
    val criticalBypassesQuietHours: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val soundPreset: NotificationSoundPreset = NotificationSoundPreset.DEFAULT,
    val whatsAppOwnerAlertsEnabled: Boolean = false,
    val ownerAlertPhone: String = OwnerSettings.DEFAULT_BUSINESS_WHATSAPP,
    val chefTimeoutMinutes: Int = 15,
    val aiConfidenceThreshold: Double = 0.55,
    val fcmEnabled: Boolean = true,
    val fcmLastToken: String? = null,
    val fcmStatusDetail: String = "FCM not initialized (requires Firebase project / google-services.json)",
)
