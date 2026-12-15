package com.sapnaskitchen.aiagent.integrations.whatsapp

import com.sapnaskitchen.aiagent.core.validation.PhoneValidator

/** A file that goes with the message (menu PDF/image or payment QR). Resolved again at the moment the owner opens it. */
class OutgoingMedia(val bytes: ByteArray, val mimeType: String, val fileName: String, val asDocument: Boolean)

/**
 * The app never sends WhatsApp messages itself. A prepared message is handed to the owner, who opens the customer's
 * chat in WhatsApp Business (text pre-filled) and taps Send. Works with the WhatsApp Business app on the kitchen phone;
 * no Meta Cloud API, no access token, nothing about the business number is changed.
 */
fun interface ManualSendHandoff {
    /** Tell the owner the message for [customerName] is ready (Android notification; tap opens the chat). */
    fun offer(kind: HandoffKind, id: Long, customerName: String, title: String, preview: String)
}

enum class HandoffKind { AUTO_MESSAGE, CHAT_DRAFT }

/** Posts an owner notification; tapping it opens the app, where the owner opens the chat and taps Send. Never sends. */
class NotificationManualSendHandoff @javax.inject.Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ManualSendHandoff {
    override fun offer(kind: HandoffKind, id: Long, customerName: String, title: String, preview: String) {
        val notificationId = 20_000 + (kind.ordinal * 100_000) + (id % 100_000).toInt()
        com.sapnaskitchen.aiagent.automation.Notifications.post(
            context, notificationId, com.sapnaskitchen.aiagent.automation.Notifications.CHANNEL_GENERAL, title, preview,
        )
    }
}

/** Chat identity in WhatsApp notifications: "919876543210@s.whatsapp.net" → "+919876543210". Groups (@g.us) and @lid ids give null. */
object WhatsAppJid {
    private val personal = Regex("^\\+?(\\d{10,15})@s\\.whatsapp\\.net$")

    fun phone(raw: String?): String? {
        val t = raw?.trim()?.removePrefix("tel:")?.removePrefix("whatsapp:") ?: return null
        personal.find(t)?.let { return PhoneValidator.normalizeIndianMobile(it.groupValues[1]) }
        return null
    }

    /** "tel:+91 98765 43210" (Person uri on some versions). */
    fun phoneFromTelUri(raw: String?): String? {
        val t = raw?.trim() ?: return null
        if (!t.startsWith("tel:")) return null
        return PhoneValidator.normalizeIndianMobile(t.removePrefix("tel:"))
    }

    fun forPhone(phoneE164: String): String = phoneE164.filter(Char::isDigit) + "@s.whatsapp.net"
}
