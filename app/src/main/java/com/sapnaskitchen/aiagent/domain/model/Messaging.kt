package com.sapnaskitchen.aiagent.domain.model

import kotlinx.serialization.Serializable

/**
 * Automated WhatsApp messages the app PREPARES for the owner. Nothing is sent by the app: the owner opens the
 * customer's chat in WhatsApp Business (text pre-filled) and taps Send there. No Meta / Cloud API is used.
 */
enum class AutoMessageType(val label: String) {
    MENU_SENT("Menu"),
    PAYMENT_QR_SENT("Payment QR"),
    TRACKING_LINK_SENT("Tracking link"),
}

enum class AutoMessageStatus(val label: String) {
    PENDING("Pending"),
    /** Prepared; the owner has been notified and can open it in WhatsApp Business. */
    READY("Ready — tap to open in WhatsApp"),
    /** The customer's chat was opened with the message pre-filled. Whether the owner tapped Send is not known. */
    HANDED_OFF("Opened in WhatsApp"),
    /** Legacy rows only (an earlier build that used the Cloud API). Never set any more. */
    SENT("Sent"),
    FAILED("Failed"),
    RETRYING("Retrying"),
    ;

    /** Counts as "already given to this customer" for duplicate / cooldown checks. */
    val delivered: Boolean get() = this == READY || this == HANDED_OFF || this == SENT
}

/** What a message carries besides its text. Files are resolved at send time; a deleted file is never sent. */
enum class AttachmentKind { NONE, MENU_DOCUMENT, PAYMENT_QR }

/** One row of the automation history / outbox. */
data class AutoMessage(
    val id: Long = 0,
    val type: AutoMessageType,
    val customerPhone: String,
    val customerName: String,
    val orderId: Long?,
    val orderNumber: String?,
    val conversationId: Long?,
    val content: String,
    val attachmentKind: AttachmentKind,
    val attachmentId: Long?,
    /** Unique: the same trigger can never produce a second message. */
    val dedupeKey: String,
    val status: AutoMessageStatus,
    val error: String?,
    val retryCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val sentAt: Long?,
    /** Legacy: WhatsApp message id from the removed Cloud API sender. Always null for new rows. */
    val providerMessageId: String?,
    /** True when the failure was a network problem: retried automatically when the phone is online. */
    val networkError: Boolean = false,
)

enum class MenuDocumentKind { IMAGE, PDF }

/** A menu file the owner uploaded. Stored in the app's private storage; only one is active at a time. */
data class MenuDocument(
    val id: Long = 0,
    val title: String,
    val kind: MenuDocumentKind,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val active: Boolean,
    val uploadedAt: Long,
    val updatedAt: Long,
)

/** A UPI payment QR the owner uploaded. Stored privately; only an active, unexpired QR is ever sent. */
data class PaymentQr(
    val id: Long = 0,
    val label: String,
    val upiId: String,
    val payeeName: String,
    val notes: String,
    val fileName: String,
    val mimeType: String,
    val active: Boolean,
    /** Optional last valid day (epoch ms, end of day). Null = no expiry. */
    val validUntil: Long?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun isExpired(now: Long): Boolean = validUntil != null && now > validUntil
}

/** Owner switches and editable templates for the three automations. All OFF by default. */
@Serializable
data class MessagingAutomationSettings(
    val menuAutoReplyEnabled: Boolean = false,
    val paymentQrAutoSendEnabled: Boolean = false,
    val trackingLinkAutoSendEnabled: Boolean = false,
    /** When each switch was last turned on. Only events after this moment trigger messages (no back-filling old orders). */
    val menuEnabledAt: Long = 0,
    val paymentQrEnabledAt: Long = 0,
    val trackingEnabledAt: Long = 0,
    val menuTemplate: String = DEFAULT_MENU_TEMPLATE,
    val paymentQrTemplate: String = DEFAULT_QR_TEMPLATE,
    val trackingTemplate: String = DEFAULT_TRACKING_TEMPLATE,
    /** Do not send the menu to the same customer again within this many minutes. */
    val menuCooldownMinutes: Int = 30,
) {
    companion object {
        const val DEFAULT_MENU_TEMPLATE = "Hello {customer_name}! Here is today's menu from {business_name}. Reply with the dishes you'd like to order."
        const val DEFAULT_QR_TEMPLATE =
            "Hello {customer_name},\n\nThank you for your order from {business_name}.\n\nOrder ID: {order_id}\nTotal Amount: {amount}\n\n" +
                "Please scan the attached QR code to complete your payment.\n\nAfter payment, please send a screenshot for confirmation."
        const val DEFAULT_TRACKING_TEMPLATE =
            "Hello {customer_name},\n\nYour order {order_id} from {business_name} has been picked for delivery.\n\n" +
                "Track your Porter delivery here:\n{tracking_url}\n\nThank you!"
        val PLACEHOLDERS = listOf("{customer_name}", "{business_name}", "{order_id}", "{amount}", "{tracking_url}")
    }
}

object MessageTemplates {
    fun render(template: String, values: Map<String, String>): String =
        values.entries.fold(template) { acc, (k, v) -> acc.replace(k, v) }.trim()

    fun values(customerName: String, businessName: String, orderNumber: String = "", amount: String = "", trackingUrl: String = "") = mapOf(
        "{customer_name}" to customerName.ifBlank { "there" },
        "{business_name}" to businessName,
        "{order_id}" to orderNumber,
        "{amount}" to amount,
        "{tracking_url}" to trackingUrl,
    )
}
